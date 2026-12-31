package dev.voicedelete;

import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiConsumer;
import java.util.stream.Stream;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.locale.Language;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.block.Block;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class VoiceDeleteMod implements ModInitializer {
	private static final Logger LOG = LoggerFactory.getLogger("voicedelete");

	/** Holds null until the models are loaded and after a failed load. */
	static volatile CompletableFuture<Speech> speech = CompletableFuture.completedFuture(null);

	/** Player positions, written on the server thread and read by the voice chat thread. */
	static final Map<UUID, Speech.Spot> spots = new ConcurrentHashMap<>();

	@Override
	public void onInitialize() {
		ServerLifecycleEvents.SERVER_STARTED.register(VoiceDeleteMod::start);
		ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
			speech.thenAccept(s -> {
				if (s != null) {
					s.close();
				}
			});
			speech = CompletableFuture.completedFuture(null);
			Eraser.clear();
			spots.clear();
		});
		ServerTickEvents.END_SERVER_TICK.register(server -> {
			for (ServerPlayer p : server.getPlayerList().getPlayers()) {
				spots.put(p.getUUID(), new Speech.Spot(p.getUUID(), p.level(), p.chunkPosition()));
			}
			Eraser.tick();
		});
		ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> spots.remove(handler.getPlayer().getUUID()));
	}

	private static void start(MinecraftServer server) {
		Path dir = FabricLoader.getInstance().getConfigDir().resolve("voicedelete");
		speech = CompletableFuture.supplyAsync(() -> load(dir, server.getServerVersion(),
				(spot, ids) -> server.execute(() -> {
					// a player who left mid-phrase erases nothing
					if (server.getPlayerList().getPlayer(spot.player()) != null) {
						Eraser.erase(spot.level(), spot.chunk(), ids);
					}
				}))).exceptionally(e -> {
			LOG.error("VoiceDelete is off", e);
			return null;
		});
	}

	/** Slow: network and speech models. */
	static Speech load(Path dir, String mcVersion, BiConsumer<Speech.Spot, Set<String>> onIds) {
		Catalog catalog = new Catalog();
		try (InputStream in = Language.class.getResourceAsStream("/assets/minecraft/lang/en_us.json")) {
			Map<String, String> english = new HashMap<>();
			Language.loadFromJson(in, english::put);
			addNames(catalog, english);
		} catch (IOException | RuntimeException e) {
			LOG.warn("Cannot read English names", e);
		}
		try {
			addNames(catalog, Names.readJson(Names.russian(dir, mcVersion)));
		} catch (IOException | RuntimeException e) {
			LOG.warn("No Russian names, put ru_ru.json at {}", dir.resolve("ru_ru.json").toAbsolutePath(), e);
		}
		Path familiesFile = dir.resolve("families.json");
		try {
			if (Files.notExists(familiesFile)) {
				Files.createDirectories(dir);
				Files.writeString(familiesFile, defaultFamilies());
			}
			addFamilies(catalog, families(Files.readString(familiesFile)));
		} catch (IOException | RuntimeException e) {
			LOG.warn("Cannot read {}", familiesFile.toAbsolutePath(), e);
		}
		Path aliases = dir.resolve("aliases.json");
		try {
			if (Files.notExists(aliases)) {
				Files.createDirectories(dir);
				Files.writeString(aliases, 
						"{\"коренная порода\":[\"minecraft:bedrock\"],\"коренные породы\":[\"minecraft:bedrock\"],\"зелёный монстр\":[\"minecraft:creeper\"]}\n");
			}
			new Gson().fromJson(Files.readString(aliases), new TypeToken<Map<String, List<String>>>() {})
					.forEach((phrase, ids) -> ids.forEach(id -> catalog.add(phrase, id)));
		} catch (IOException | RuntimeException e) {
			LOG.warn("Cannot read {}", aliases.toAbsolutePath(), e);
		}
		Models.download(dir.resolve("models"));
		Speech loaded = new Speech(dir.resolve("models"), catalog, onIds);
		LOG.info("VoiceDelete knows {} phrases", catalog.size());
		return loaded;
	}

	/** One material: any of the words erases every block and entity whose id has any of the tokens. */
	record Family(List<String> words, List<String> tokens) {}

	static String defaultFamilies() throws IOException {
		try (InputStream in = VoiceDeleteMod.class.getResourceAsStream("/voicedelete-families.json")) {
			return new String(in.readAllBytes(), StandardCharsets.UTF_8);
		}
	}

	static Map<String, Family> families(String json) {
		return new Gson().fromJson(json, new TypeToken<Map<String, Family>>() {});
	}

	/** A token is a whole "_" separated part of the id ("stone" is not in redstone_ore) or the whole id path. */
	static void addFamilies(Catalog catalog, Map<String, Family> families) {
		Stream.concat(
				BuiltInRegistries.BLOCK.stream().filter(b -> !b.defaultBlockState().isAir()).map(BuiltInRegistries.BLOCK::getKey),
				BuiltInRegistries.ENTITY_TYPE.stream().filter(VoiceDeleteMod::erasable).map(EntityType::getKey))
				.forEach(id -> {
					List<String> parts = List.of(id.getPath().split("_"));
					for (Family family : families.values()) {
						if (family.tokens().stream().anyMatch(parts::contains) || family.tokens().contains(id.getPath())) {
							family.words().forEach(word -> catalog.add(word, id.toString()));
						}
					}
				});
	}

	/** Players and dropped items always stay. */
	static boolean erasable(EntityType<?> type) {
		return type != EntityType.PLAYER && type != EntityType.ITEM;
	}

	/** Key by key: several blocks share one translation, e.g. torch and wall_torch. */
	static void addNames(Catalog catalog, Map<String, String> lang) {
		for (Block block : BuiltInRegistries.BLOCK) {
			if (!block.defaultBlockState().isAir()) {
				Names.load(catalog, Map.of(block.getDescriptionId(), BuiltInRegistries.BLOCK.getKey(block).toString()), lang);
			}
		}
		for (EntityType<?> type : BuiltInRegistries.ENTITY_TYPE) {
			if (erasable(type)) {
				Names.load(catalog, Map.of(type.getDescriptionId(), EntityType.getKey(type).toString()), lang);
			}
		}
	}
}
