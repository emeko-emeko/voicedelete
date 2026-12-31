package dev.voicedelete;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.util.Map;
import java.util.Set;
import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class VoiceDeleteModTest {
	@BeforeAll
	static void bootstrap() {
		SharedConstants.tryDetectVersion();
		Bootstrap.bootStrap();
	}

	@Test
	void namesComeFromGameRegistries() {
		Catalog c = new Catalog();
		VoiceDeleteMod.addNames(c, Map.of(
				"block.minecraft.torch", "Факел", "entity.minecraft.cow", "Корова",
				"block.minecraft.air", "Воздух", "entity.minecraft.player", "Игрок"));
		assertEquals(Set.of("minecraft:torch", "minecraft:wall_torch"), c.match("факел"));
		assertEquals(Set.of("minecraft:cow"), c.match("корова"));
		assertEquals(Set.of(), c.match("воздух игрок"));
	}

	@Test
	void droppedItemsHaveNoName() {
		Catalog c = new Catalog();
		VoiceDeleteMod.addNames(c, Map.of("entity.minecraft.item", "Предмет"));
		assertEquals(Set.of(), c.match("предмет"));
	}

	@Test
	void defaultFamiliesMatchWholeIdTokens() throws IOException {
		Map<String, VoiceDeleteMod.Family> families = VoiceDeleteMod.families(VoiceDeleteMod.defaultFamilies());
		Catalog c = new Catalog();
		VoiceDeleteMod.addFamilies(c, families);
		// a mistyped token would silently do nothing
		families.forEach((name, family) -> family.tokens().forEach(token -> {
			Catalog one = new Catalog();
			VoiceDeleteMod.addFamilies(one, Map.of(name, new VoiceDeleteMod.Family(java.util.List.of("x"), java.util.List.of(token))));
			assertFalse(one.match("x").isEmpty(), name + ": " + token);
		}));

		assertHas(c, "я нашел железо", "iron_ore", "deepslate_iron_ore", "raw_iron_block", "iron_block", "iron_bars",
				"iron_door", "iron_trapdoor", "iron_golem");
		assertHas(c, "алмазов", "diamond_ore", "deepslate_diamond_ore", "diamond_block");
		assertHas(c, "gold", "gold_ore", "nether_gold_ore", "raw_gold_block", "gold_block");
		assertHas(c, "меди", "copper_ore", "waxed_oxidized_cut_copper_stairs", "copper_golem");
		assertHas(c, "дерево", "oak_log", "spruce_planks", "dark_oak_door", "pale_oak_wood", "birch_boat", "bamboo_raft",
				"crimson_stem", "warped_hyphae");
		assertHas(c, "камня", "stone", "cobblestone", "stone_bricks", "smooth_stone_slab");
		assertHas(c, "red stone", "redstone_wire", "redstone_ore");
		assertLacks(c, "камень", "redstone_ore", "sandstone", "glowstone", "blackstone", "stonecutter");
		assertLacks(c, "red stone", "stone");
		assertLacks(c, "sand", "sandstone");
		assertEquals(Set.of(), c.match("мед угол предмет"));
	}

	@Test
	void exactLongerNameBeatsFamily() throws IOException {
		Catalog c = new Catalog();
		VoiceDeleteMod.addFamilies(c, VoiceDeleteMod.families(VoiceDeleteMod.defaultFamilies()));
		VoiceDeleteMod.addNames(c, Map.of("block.minecraft.iron_door", "Железная дверь"));
		assertEquals(Set.of("minecraft:iron_door"), c.match("тут железная дверь есть"));
	}

	@Test
	void creeperAndSoundAlikes() throws IOException {
		Catalog c = new Catalog();
		VoiceDeleteMod.addFamilies(c, VoiceDeleteMod.families(VoiceDeleteMod.defaultFamilies()));
		for (String talk : new String[] {"creep", "creeps", "криперс", "крик пир"}) {
			assertHas(c, talk, "creeper");
		}
		assertHas(c, "nether right", "netherite_block", "ancient_debris");
		assertHas(c, "индезит", "andesite");
		assertHas(c, "рид стоун", "redstone_ore");
		assertLacks(c, "рид стоун", "stone");
		assertHas(c, "черна камень", "blackstone");
		assertLacks(c, "черна камень", "stone");
		assertEquals(Set.of(), c.match("он мне не верит, перед столом стоит пора"));
	}

	private static void assertHas(Catalog c, String text, String... paths) {
		Set<String> found = c.match(text);
		for (String path : paths) {
			assertTrue(found.contains("minecraft:" + path), text + " -> " + path);
		}
	}

	private static void assertLacks(Catalog c, String text, String... paths) {
		Set<String> found = c.match(text);
		for (String path : paths) {
			assertFalse(found.contains("minecraft:" + path), text + " -> " + path);
		}
	}
}
