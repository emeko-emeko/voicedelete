package dev.voicedelete;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.function.BiConsumer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.vosk.LibVosk;
import org.vosk.Model;
import org.vosk.Recognizer;

/** Turns 48 kHz mono audio into game ids. Vosk objects live on one worker thread. */
final class Speech implements AutoCloseable {
	private static final Logger LOG = LoggerFactory.getLogger("voicedelete");

	private record Session(List<Recognizer> recognizers, Set<String> found) {}

	private final Catalog catalog;
	private final BiConsumer<UUID, Set<String>> onIds;
	private final String grammar;
	private final List<Model> models = new ArrayList<>();
	private final Map<UUID, Session> sessions = new HashMap<>();
	private final Utterances utterances = new Utterances(600);
	// DiscardPolicy: packets arriving after close() are dropped silently
	private final ScheduledThreadPoolExecutor worker = new ScheduledThreadPoolExecutor(1,
			Thread.ofPlatform().name("voicedelete-speech").daemon().factory(), new ThreadPoolExecutor.DiscardPolicy());

	Speech(Path modelsDir, Catalog c, BiConsumer<UUID, Set<String>> onIds) {
		this.catalog = c;
		this.onIds = onIds;
		List<String> words = new ArrayList<>(c.phrases());
		words.add("[unk]");
		this.grammar = new Gson().toJson(words);
		try {
			initVosk();
		} catch (LinkageError e) {
			LOG.warn("Cannot load the Vosk library, speech recognition is off", e);
		}
		for (String language : List.of("ru", "en")) {
			Path dir = modelsDir.resolve(language).toAbsolutePath();
			if (!Files.isDirectory(dir)) {
				LOG.warn("No speech model, expected at {}", dir);
				continue;
			}
			try {
				models.add(new Model(nativePath(dir)));
			} catch (IOException | LinkageError e) {
				LOG.warn("Cannot load speech model at {}", dir, e);
			}
		}
		worker.scheduleWithFixedDelay(this::finishSilent, 100, 100, TimeUnit.MILLISECONDS);
	}

	/** JNA would pass Cyrillic as the ANSI code page, Vosk expects UTF-8. The encoding is fixed on first load. */
	private static void initVosk() {
		String before = System.getProperty("jna.encoding");
		System.setProperty("jna.encoding", "UTF-8");
		try {
			// errors only: otherwise every new recognizer logs each word missing from the model
			LibVosk.vosk_set_log_level(-2);
		} finally {
			if (before == null) {
				System.clearProperty("jna.encoding");
			} else {
				System.setProperty("jna.encoding", before);
			}
		}
	}

	// shortcut: Vosk opens files by ANSI path, so a relative path hides a Cyrillic user folder;
	// models outside the game directory still need an ASCII path
	private static String nativePath(Path dir) {
		Path cwd = Path.of("").toAbsolutePath();
		return dir.startsWith(cwd) ? cwd.relativize(dir).toString() : dir.toString();
	}

	void audio(UUID id, short[] pcm) {
		worker.execute(() -> {
			Session session = sessions.computeIfAbsent(id, k -> open());
			utterances.heard(id, now());
			for (Recognizer r : session.recognizers()) {
				if (r.acceptWaveForm(pcm, pcm.length)) {
					collect(session, r.getResult());
				}
			}
		});
	}

	void forget(UUID id) {
		worker.execute(() -> {
			utterances.forget(id);
			close(sessions.remove(id));
		});
	}

	@Override
	public void close() {
		worker.execute(() -> {
			sessions.values().forEach(Speech::close);
			sessions.clear();
			models.forEach(Model::close);
			models.clear();
		});
		worker.shutdown();
		try {
			if (!worker.awaitTermination(10, TimeUnit.SECONDS)) {
				LOG.warn("Speech thread did not stop in time");
			}
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
		}
	}

	private Session open() {
		return new Session(models.stream().map(m -> new Recognizer(m, 48000f, grammar)).toList(), new LinkedHashSet<>());
	}

	private void finishSilent() {
		// an escaping exception would stop the periodic task for good
		try {
			for (UUID id : utterances.finished(now())) {
				Session session = sessions.get(id);
				if (session == null) {
					continue;
				}
				session.recognizers().forEach(r -> collect(session, r.getFinalResult()));
				if (!session.found().isEmpty()) {
					Set<String> ids = Set.copyOf(session.found());
					session.found().clear();
					onIds.accept(id, ids);
				}
			}
		} catch (RuntimeException e) {
			LOG.error("Speech recognition failed", e);
		}
	}

	private void collect(Session session, String result) {
		JsonObject json = new Gson().fromJson(result, JsonObject.class);
		session.found().addAll(catalog.match(json.get("text").getAsString()));
	}

	private static void close(Session session) {
		if (session != null) {
			session.recognizers().forEach(Recognizer::close);
		}
	}

	private static long now() {
		return TimeUnit.NANOSECONDS.toMillis(System.nanoTime());
	}
}
