package dev.voicedelete;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.ArrayList;
import java.util.List;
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

	@Test
	void confidentOrdinaryWordInTheOtherModelDiscardsTheMatch() {
		Catalog c = new Catalog();
		c.add("warden", "warden");
		assertEquals(Set.of(), c.match(List.of(said("сегодня", 1.0, 1.77, 2.46), said("warden", 0.52, 1.98, 2.28))));
		// an unsure other model changes nothing
		assertEquals(Set.of("warden"), c.match(List.of(said("сегодня", 0.5, 1.77, 2.46), said("warden", 0.52, 1.98, 2.28))));
		// equally sure: both might be right
		assertEquals(Set.of("warden"), c.match(List.of(said("сегодня", 1.0, 1.77, 2.46), said("warden", 1.0, 1.98, 2.28))));
	}

	@Test
	void neighbourWordsAreNotTheSameTimeSpan() {
		Catalog c = new Catalog();
		c.add("алмаз", "d");
		List<Catalog.Word> ru = said("алмазы", 0.6, 0.87, 1.5);
		List<Catalog.Word> en = new ArrayList<>(said("yeah", 1.0, 0.09, 0.95));
		en.addAll(said("national", 1.0, 1.42, 2.0));
		assertEquals(Set.of("d"), c.match(List.of(ru, en)));
	}

	@Test
	void namesHeardByBothModelsAreBothKept() {
		Catalog c = new Catalog();
		c.add("вода", "water");
		c.add("lava", "lava");
		assertEquals(Set.of("water", "lava"), c.match(List.of(said("вода", 0.5, 0, 0.5), said("lava", 1.0, 0, 0.5))));
	}

	@Test
	void longerPhraseBeatsAShortNameOfTheOtherModel() {
		Catalog c = new Catalog();
		c.add("stone", "stone");
		c.add("рид стоун", "redstone");
		assertEquals(Set.of("redstone"), c.match(List.of(said("рид стоун", 1.0, 0.8, 1.56), said("stone", 1.0, 1.05, 1.56))));
		// elsewhere in the phrase the short name still counts
		assertEquals(Set.of("redstone", "stone"),
				c.match(List.of(said("рид стоун", 1.0, 0.8, 1.56), said("stone", 1.0, 3.0, 3.5))));
	}

	/** Words of the text share the time span evenly. */
	private static List<Catalog.Word> said(String text, double conf, double start, double end) {
		String[] words = text.split(" ");
		List<Catalog.Word> out = new ArrayList<>();
		double step = (end - start) / words.length;
		for (int i = 0; i < words.length; i++) {
			out.add(new Catalog.Word(words[i], start + i * step, start + (i + 1) * step, conf));
		}
		return out;
	}
}
