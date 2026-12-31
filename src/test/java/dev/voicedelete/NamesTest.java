package dev.voicedelete;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class NamesTest {
	@Test
	void loadsOnlyKnownKeys() {
		Catalog c = new Catalog();
		Names.load(c,
				Map.of("block.minecraft.stone", "minecraft:stone", "entity.minecraft.cow", "minecraft:cow"),
				Map.of("block.minecraft.stone", "Камень", "item.minecraft.stick", "Палка"));
		assertEquals(Set.of("minecraft:stone"), c.match("камень"));
		assertEquals(Set.of(), c.match("палка"));
		assertEquals(1, c.size());
	}

	@Test
	void usesExistingRussianFileWithoutNetwork(@TempDir Path dir) throws IOException {
		Path file = Files.writeString(dir.resolve("ru_ru.json"), "{\"block.minecraft.stone\":\"Камень\"}");
		// a version that does not exist: any network lookup would fail
		assertEquals(file, Names.russian(dir, "no-such-version"));
		assertEquals(Map.of("block.minecraft.stone", "Камень"), Names.readJson(file));
	}
}
