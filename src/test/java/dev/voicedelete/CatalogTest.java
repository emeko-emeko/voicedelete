package dev.voicedelete;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.Set;
import org.junit.jupiter.api.Test;

class CatalogTest {
	@Test
	void phrasesKeepYoForSpeechVocabulary() {
		Catalog c = new Catalog();
		c.add("Чёрный  камень!", "minecraft:blackstone");
		assertEquals(Set.of("чёрный камень"), Set.copyOf(c.phrases()));
		assertEquals(Set.of("minecraft:blackstone"), c.match("черный камень"));
	}

	@Test
	void matchesWholeWordsAndLongestPhrase() {
		Catalog c = new Catalog();
		c.add("Камень", "minecraft:stone");
		c.add("Stone", "minecraft:stone");
		c.add("Stone Bricks", "minecraft:stone_bricks");
		c.add("Взрывун", "minecraft:creeper");
		assertEquals(Set.of("minecraft:stone"), c.match("ну камень же"));
		assertEquals(Set.of("minecraft:stone_bricks"), c.match("stone bricks"));
		assertEquals(Set.of("minecraft:stone"), c.match("stone stone"));
		assertEquals(Set.of("minecraft:creeper"), c.match("взрывун"));
		assertEquals(Set.of(), c.match("камень2 [unk]"));
		assertEquals("черный камень", Catalog.normalize("Чёрный  камень!"));
	}
}
