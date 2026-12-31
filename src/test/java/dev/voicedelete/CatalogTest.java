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
	void namesAreFoundInsideOrdinaryTalk() {
		Catalog c = new Catalog();
		c.add("Камень", "minecraft:stone");
		c.add("Stone", "minecraft:stone");
		c.add("Stone Bricks", "minecraft:stone_bricks");
		c.add("Взрывун", "minecraft:creeper");
		assertEquals(Set.of("minecraft:stone"), c.match("ну камень же"));
		assertEquals(Set.of("minecraft:stone_bricks"), c.match("i love stone bricks a lot"));
		assertEquals(Set.of("minecraft:stone", "minecraft:creeper"), c.match("там камень и взрывун"));
		assertEquals(Set.of(), c.match("ничего особенного [unk]"));
		assertEquals(Set.of(), c.match(""));
		assertEquals("черный камень", Catalog.normalize("Чёрный  камень!"));
	}

	@Test
	void wordFormsAreTheSameWord() {
		Catalog c = new Catalog();
		c.add("алмаз", "d");
		c.add("diamond", "d");
		c.add("корова", "cow");
		c.add("кот", "cat");
		c.add("torch", "t");
		c.add("Железная дверь", "door");
		for (String form : new String[] {"алмаз", "алмазы", "алмазов", "алмазами", "diamond", "diamonds"}) {
			assertEquals(Set.of("d"), c.match("я нашел " + form), form);
		}
		assertEquals(Set.of("cow"), c.match("коровы"));
		assertEquals(Set.of("cow"), c.match("много коров"));
		assertEquals(Set.of("cat"), c.match("коты"));
		assertEquals(Set.of("cat"), c.match("котов"));
		assertEquals(Set.of("t"), c.match("torches"));
		// only single words change form
		assertEquals(Set.of(), c.match("железные двери"));
	}

	@Test
	void shortStemsDoNotCollide() {
		Catalog c = new Catalog();
		for (String word : new String[] {"медь", "меди", "лед", "уголь", "угля", "ель", "кора", "камень", "какао", "лава", "glass"}) {
			c.add(word, word);
		}
		for (String talk : new String[] {"мёд", "мёда", "мёдом", "леди", "угол", "в углу", "мы ели", "корова", "камин", "какая", "а лав ю", "my glasses"}) {
			assertEquals(Set.of(), c.match(talk), talk);
		}
	}
}
