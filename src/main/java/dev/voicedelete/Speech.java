package dev.voicedelete;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.function.BiConsumer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.vosk.LibVosk;
import org.vosk.Model;
import org.vosk.Recognizer;

/** Turns 48 kHz mono audio into game ids. Vosk objects live on one worker thread. */
final class Speech implements AutoCloseable {
	private static final Logger LOG = LoggerFactory.getLogger("voicedelete");
	/** -Dvoicedelete.log=true writes what was heard; off by default, it is other people's talk. */
	private static final boolean LOG_HEARD = Boolean.getBoolean("voicedelete.log");

	/** Where the speaker was; level and chunk are read on the server thread. */
	record Spot(UUID player, ServerLevel level, ChunkPos chunk) {}

	/** One phrase being spoken: heard[i] collects what recognizers[i] has heard. */
	private static final class Session {
		final List<Recognizer> recognizers;
		final List<List<Catalog.Word>> heard;
		/** Where the phrase started, null between phrases. */
		Spot spot;

		Session(List<Recognizer> recognizers) {
			this.recognizers = recognizers;
			this.heard = recognizers.stream().<List<Catalog.Word>>map(r -> new ArrayList<>()).toList();
		}
	}

	private final Catalog catalog;
	private final BiConsumer<Spot, Set<String>> onIds;
	private final List<Model> models = new ArrayList<>();
	private final Map<UUID, Session> sessions = new HashMap<>();
	private final Utterances utterances = new Utterances(350);
	// DiscardPolicy: packets arriving after close() are dropped silently
	private final ScheduledThreadPoolExecutor worker = new ScheduledThreadPoolExecutor(1,
			Thread.ofPlatform().name("voicedelete-speech").daemon().factory(), new ThreadPoolExecutor.DiscardPolicy());

	Speech(Path modelsDir, Catalog c, BiConsumer<Spot, Set<String>> onIds) {
		this.catalog = c;
		this.onIds = onIds;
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
			// errors only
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

	void audio(Spot spot, short[] pcm) {
		worker.execute(() -> {
			// an exception left in the task's future would be lost silently
			try {
				Session session = sessions.computeIfAbsent(spot.player(), k -> open());
				if (session.spot == null) {
					session.spot = spot;
				}
				utterances.heard(spot.player(), now());
				for (int i = 0; i < session.recognizers.size(); i++) {
					Recognizer r = session.recognizers.get(i);
					if (r.acceptWaveForm(pcm, pcm.length)) {
						collect(session.heard.get(i), r.getResult());
					}
				}
			} catch (RuntimeException e) {
				LOG.error("Speech recognition failed", e);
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
		// full vocabulary: with a grammar of names, ordinary talk is forced into the closest name
		return new Session(models.stream().map(m -> {
			try {
				Recognizer r = new Recognizer(m, 48000f);
				// per-word times and confidence, for checking one model against the other
				r.setWords(true);
				return r;
			} catch (IOException e) {
				throw new UncheckedIOException(e);
			}
		}).toList());
	}

	private void finishSilent() {
		// an escaping exception would stop the periodic task for good
		try {
			for (UUID id : utterances.finished(now())) {
				Session session = sessions.get(id);
				if (session == null) {
					continue;
				}
				for (int i = 0; i < session.recognizers.size(); i++) {
					collect(session.heard.get(i), session.recognizers.get(i).getFinalResult());
				}
				Set<String> found = catalog.match(session.heard);
				if (LOG_HEARD) {
					// one list per model, in the order ru, en
					LOG.info("heard {} -> {}", session.heard, found);
				}
				session.heard.forEach(List::clear);
				Spot spot = session.spot;
				session.spot = null;
				if (!found.isEmpty()) {
					onIds.accept(spot, found);
				}
			}
		} catch (RuntimeException e) {
			LOG.error("Speech recognition failed", e);
		}
	}

	/** A result with nothing heard has no "result" array. */
	private static void collect(List<Catalog.Word> heard, String result) {
		JsonArray words = new Gson().fromJson(result, JsonObject.class).getAsJsonArray("result");
		if (words == null) {
			return;
		}
		for (JsonElement element : words) {
			JsonObject word = element.getAsJsonObject();
			heard.add(new Catalog.Word(word.get("word").getAsString(), word.get("start").getAsDouble(),
					word.get("end").getAsDouble(), word.get("conf").getAsDouble()));
		}
	}

	private static void close(Session session) {
		if (session != null) {
			session.recognizers.forEach(Recognizer::close);
		}
	}

	private static long now() {
		return TimeUnit.NANOSECONDS.toMillis(System.nanoTime());
	}
}
