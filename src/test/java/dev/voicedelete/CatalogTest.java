package dev.voicedelete;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.Set;
import org.junit.jupiter.api.Test;

class CatalogTest {
	@Test
	void yoAndPunctuationDoNotMatter() {
		Catalog c = new Catalog();
		c.add("Чёрный  камень!", "minecraft:blackstone");
		assertEquals(Set.of("minecraft:blackstone"), c.match("черный камень"));
		assertEquals(Set.of("minecraft:blackstone"), c.match("чёрный камень"));
	}

	@Test
	void wholeUtteranceMustBeNames() {
		Catalog c = new Catalog();
		c.add("Камень", "minecraft:stone");
		c.add("Stone", "minecraft:stone");
		c.add("Stone Bricks", "minecraft:stone_bricks");
		c.add("Взрывун", "minecraft:creeper");
		assertEquals(Set.of("minecraft:stone"), c.match("камень"));
		assertEquals(Set.of("minecraft:stone_bricks"), c.match("stone bricks"));
		assertEquals(Set.of("minecraft:stone"), c.match("stone stone"));
		assertEquals(Set.of("minecraft:stone", "minecraft:creeper"), c.match("камень взрывун"));
		assertEquals(Set.of(), c.match("ну камень же"));
		assertEquals(Set.of(), c.match("ну камень"));
		assertEquals(Set.of(), c.match("камень же"));
		assertEquals(Set.of(), c.match("stone bricks please"));
		assertEquals(Set.of(), c.match("камень2 [unk]"));
		assertEquals(Set.of(), c.match(""));
		assertEquals("черный камень", Catalog.normalize("Чёрный  камень!"));
	}
}
