package dev.voicedelete;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Downloads the speech models that are not there yet. */
final class Models {
	private static final Logger LOG = LoggerFactory.getLogger("voicedelete");
	private static final String BASE = "https://alphacephei.com/vosk/models/";

	private record Source(String language, String name, String sha256) {}

	private static final List<Source> SOURCES = List.of(
			new Source("ru", "vosk-model-small-ru-0.22", "961d5ff98a17f4aa6de69864d0aa71fa5bac682301d2b5d17a3f24c5c99a46d4"),
			new Source("en", "vosk-model-small-en-us-0.15", "30f26242c4eb449f948e42cb302dd7a686cb29a3423a8367f99ff41780942498"));

	/** Blocks: call off the game thread. A language that fails is logged and left out. */
	static void download(Path modelsDir) {
		for (Source source : SOURCES) {
			Path target = modelsDir.resolve(source.language());
			// "am" is in every model: a model put there by hand stays
			if (Files.isDirectory(target.resolve("am"))) {
				continue;
			}
			try {
				fetch(source, modelsDir, target);
			} catch (IOException e) {
				LOG.warn("Cannot download {}, unpack it into {} by hand", BASE + source.name() + ".zip",
						target.toAbsolutePath(), e);
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
				return;
			}
		}
	}

	private static void fetch(Source source, Path modelsDir, Path target) throws IOException, InterruptedException {
		Files.createDirectories(modelsDir);
		Path temp = Files.createTempDirectory(modelsDir, "download");
		try (HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15))
				.followRedirects(HttpClient.Redirect.NORMAL).build()) {
			Path zip = temp.resolve("model.zip");
			LOG.info("Downloading the speech model {}", source.name());
			HttpRequest request = HttpRequest.newBuilder(URI.create(BASE + source.name() + ".zip"))
					.timeout(Duration.ofSeconds(60)).build();
			int status = http.send(request, HttpResponse.BodyHandlers.ofFile(zip)).statusCode();
			if (status != 200) {
				throw new IOException("HTTP " + status);
			}
			String sha256 = sha256(zip);
			if (!sha256.equals(source.sha256())) {
				throw new IOException("Wrong checksum " + sha256);
			}
			Path unpacked = temp.resolve("model");
			try (InputStream in = Files.newInputStream(zip)) {
				unzip(in, unpacked);
			}
			// fails on a folder with files in it, so nothing of the player's is overwritten
			Files.deleteIfExists(target);
			// the whole model appears at once: an interrupted download is retried on the next start
			Files.move(unpacked, target, StandardCopyOption.ATOMIC_MOVE);
			LOG.info("Speech model {} is ready", source.name());
		} finally {
			delete(temp);
		}
	}

	/** Unpacks into dir, dropping the archive's top folder. */
	static void unzip(InputStream zip, Path dir) throws IOException {
		Path root = dir.toAbsolutePath().normalize();
		try (ZipInputStream in = new ZipInputStream(zip)) {
			for (ZipEntry entry; (entry = in.getNextEntry()) != null;) {
				String name = entry.getName().substring(entry.getName().indexOf('/') + 1);
				if (name.isEmpty() || entry.isDirectory()) {
					continue;
				}
				Path file = root.resolve(name).normalize();
				if (!file.startsWith(root)) {
					throw new IOException("Path outside the model folder: " + entry.getName());
				}
				Files.createDirectories(file.getParent());
				Files.copy(in, file);
			}
		}
	}

	private static String sha256(Path file) throws IOException {
		try {
			MessageDigest digest = MessageDigest.getInstance("SHA-256");
			try (InputStream in = new DigestInputStream(Files.newInputStream(file), digest)) {
				in.transferTo(OutputStream.nullOutputStream());
			}
			return HexFormat.of().formatHex(digest.digest());
		} catch (NoSuchAlgorithmException e) {
			throw new IllegalStateException(e);
		}
	}

	private static void delete(Path dir) {
		try (Stream<Path> files = Files.walk(dir)) {
			for (Path file : files.sorted(Comparator.reverseOrder()).toList()) {
				Files.delete(file);
			}
		} catch (IOException e) {
			LOG.warn("Cannot delete {}", dir, e);
		}
	}
}
