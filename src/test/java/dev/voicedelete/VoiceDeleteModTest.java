package dev.voicedelete;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.Map;
import java.util.Set;
import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import org.junit.jupiter.api.Test;

class VoiceDeleteModTest {
	@Test
	void namesComeFromGameRegistries() {
		SharedConstants.tryDetectVersion();
		Bootstrap.bootStrap();
		Catalog c = new Catalog();
		VoiceDeleteMod.addNames(c, Map.of(
				"block.minecraft.torch", "Факел", "entity.minecraft.cow", "Корова",
				"block.minecraft.air", "Воздух", "entity.minecraft.player", "Игрок"));
		assertEquals(Set.of("minecraft:torch", "minecraft:wall_torch"), c.match("факел"));
		assertEquals(Set.of("minecraft:cow"), c.match("корова"));
		assertEquals(Set.of(), c.match("воздух игрок"));
	}
}
