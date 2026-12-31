package dev.voicedelete;

import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/** Spoken phrase to game ids. Fill it completely before sharing between threads. */
final class Catalog {
	private final Map<String, Set<String>> ids = new HashMap<>();
	private int longest;

	/** Words whose stem would be another everyday word: мед/медь, угол/уголь, лед/леди, glass/glasses. */
	private static final Set<String> KEEP = Set.of("меди", "меда", "меду", "медом", "угля", "углем", "какая", "леди", "glasses");
	// "ь" is never stripped: уголь is not угол, медь is not мед
	private static final Pattern RU_ENDING = Pattern.compile("(?<=.{3})(ами|ями|ов|ев|ей|ом|ем|ам|ям|ах|ях|[ыиаяуюое])$");
	private static final Pattern EN_ENDING = Pattern.compile("(?<=ch|sh|x|ss)es$|(?<=..[^s])s$");

	/** Single words as given, before stemming. */
	private final Set<String> originals = new HashSet<>();

	void add(String phrase, String id) {
		String key = normalize(phrase);
		if (key.isEmpty()) {
			return;
		}
		int words = key.split(" ").length;
		if (words == 1) {
			originals.add(key);
		}
		ids.computeIfAbsent(words == 1 ? stem(key) : key, k -> new HashSet<>()).add(id);
		longest = Math.max(longest, words);
	}

	/**
	 * Names are found anywhere in the talk. Left to right, the longest known phrase wins and is consumed whole.
	 * A single word may be in another form, a longer phrase must be exact.
	 */
	Set<String> match(String text) {
		String[] words = normalize(text).split(" ");
		Set<String> found = new LinkedHashSet<>();
		for (int i = 0; i < words.length; ) {
			int step = 1;
			for (int n = Math.min(longest, words.length - i); n > 1; n--) {
				Set<String> hit = ids.get(String.join(" ", Arrays.copyOfRange(words, i, i + n)));
				if (hit != null) {
					found.addAll(hit);
					step = n;
					break;
				}
			}
			if (step == 1) {
				// the word itself covers a bare form that looks like it has an ending: "коров" of "корова"
				// a short leftover such as "лав" is not "лава"
				if (words[i].length() > 3 || originals.contains(words[i]) || !stem(words[i]).equals(words[i])) {
					found.addAll(ids.getOrDefault(words[i], Set.of()));
				}
				if (!stem(words[i]).equals(words[i])) {
					found.addAll(ids.getOrDefault(stem(words[i]), Set.of()));
				}
			}
			i += step;
		}
		return found;
	}

	// shortcut: one ending, no fleeting vowels (камень/камни); list such forms in families.json
	private static String stem(String word) {
		if (KEEP.contains(word)) {
			return word;
		}
		return (word.matches("\\p{IsCyrillic}+") ? RU_ENDING : EN_ENDING).matcher(word).replaceFirst("");
	}

	int size() {
		return ids.size();
	}

	static String normalize(String s) {
		return s.toLowerCase(Locale.ROOT).replace('ё', 'е').replaceAll("[^\\p{L}\\p{Nd}]+", " ").trim();
	}
}
