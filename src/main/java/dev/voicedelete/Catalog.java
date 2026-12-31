package dev.voicedelete;

import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** Spoken phrase to game ids. Fill it completely before sharing between threads. */
final class Catalog {
	private final Map<String, Set<String>> ids = new HashMap<>();
	private int longest;

	void add(String phrase, String id) {
		String key = normalize(phrase);
		if (key.isEmpty()) {
			return;
		}
		ids.computeIfAbsent(key, k -> new HashSet<>()).add(id);
		longest = Math.max(longest, key.split(" ").length);
	}

	/** Left to right, the longest known phrase wins and is consumed whole. */
	Set<String> match(String text) {
		String[] words = normalize(text).split(" ");
		Set<String> found = new LinkedHashSet<>();
		for (int i = 0; i < words.length; ) {
			int step = 1;
			for (int n = Math.min(longest, words.length - i); n > 0; n--) {
				Set<String> hit = ids.get(String.join(" ", Arrays.copyOfRange(words, i, i + n)));
				if (hit != null) {
					found.addAll(hit);
					step = n;
					break;
				}
			}
			i += step;
		}
		return found;
	}

	Collection<String> phrases() {
		return ids.keySet();
	}

	static String normalize(String s) {
		return s.toLowerCase(Locale.ROOT).replace('ё', 'е').replaceAll("[^\\p{L}\\p{Nd}]+", " ").trim();
	}
}
