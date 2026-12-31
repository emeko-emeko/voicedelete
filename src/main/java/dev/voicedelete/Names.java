package dev.voicedelete;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.google.gson.reflect.TypeToken;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.util.Map;

/** Fills the catalog from the game translations. */
final class Names {
	private static final String MANIFEST = "https://piston-meta.mojang.com/mc/game/version_manifest_v2.json";
	private static final String ASSETS = "https://resources.download.minecraft.net/";

	static void load(Catalog c, Map<String, String> keyToId, Map<String, String> lang) {
		keyToId.forEach((key, id) -> {
			String name = lang.get(key);
			if (name != null) {
				c.add(name, id);
			}
		});
	}

	static Map<String, String> readJson(Path p) throws IOException {
		return new Gson().fromJson(Files.readString(p), new TypeToken<Map<String, String>>() {});
	}

	/** Returns configDir/ru_ru.json, downloading it from Mojang if absent. Blocks: call off the game thread. */
	static Path russian(Path configDir, String mcVersion) throws IOException {
		Path target = configDir.resolve("ru_ru.json");
		if (Files.exists(target)) {
			return target;
		}
		try (HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15)).build()) {
			String versionUrl = null;
			for (var v : json(http, MANIFEST).getAsJsonArray("versions")) {
				if (v.getAsJsonObject().get("id").getAsString().equals(mcVersion)) {
					versionUrl = v.getAsJsonObject().get("url").getAsString();
				}
			}
			if (versionUrl == null) {
				throw new IOException("Version not found in Mojang manifest: " + mcVersion);
			}
			String indexUrl = json(http, versionUrl).getAsJsonObject("assetIndex").get("url").getAsString();
			String hash = json(http, indexUrl).getAsJsonObject("objects")
					.getAsJsonObject("minecraft/lang/ru_ru.json").get("hash").getAsString();
			String body = get(http, ASSETS + hash.substring(0, 2) + "/" + hash);

			Files.createDirectories(configDir);
			Path temp = Files.createTempFile(configDir, "ru_ru", ".tmp");
			Files.writeString(temp, body);
			return Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING);
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			throw new IOException("Interrupted while downloading ru_ru.json", e);
		}
	}

	private static JsonObject json(HttpClient http, String url) throws IOException, InterruptedException {
		return new Gson().fromJson(get(http, url), JsonObject.class);
	}

	private static String get(HttpClient http, String url) throws IOException, InterruptedException {
		HttpRequest request = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(60)).build();
		HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
		if (response.statusCode() != 200) {
			throw new IOException("HTTP " + response.statusCode() + " for " + url);
		}
		return response.body();
	}
}
