package dev.voicedelete;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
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

	/** One recognized word, times in seconds on the timeline the models share. */
	record Word(String text, double start, double end, double conf) {}

	/** Words [from, to) of one model named these ids. */
	private record Hit(int from, int to, Set<String> ids) {}

	/** Word overlap that counts as the same time span: less is a neighbour bleeding over. */
	private static final double SLACK = 0.1;
	/** Measured: "confidently heard" means the model had practically no doubt. */
	private static final double SURE = 0.99;

	/**
	 * Names are found anywhere in the talk. Left to right, the longest known phrase wins and is consumed whole.
	 * A single word may be in another form, a longer phrase must be exact.
	 */
	Set<String> match(String text) {
		Set<String> found = new LinkedHashSet<>();
		find(normalize(text).split(" ")).forEach(hit -> found.addAll(hit.ids()));
		return found;
	}

	/**
	 * What several models heard in the same audio. A name is discarded if another model heard, at the same time,
	 * a longer phrase, or ordinary words with more confidence.
	 */
	Set<String> match(List<List<Word>> heard) {
		List<List<Word>> models = heard.stream().map(Catalog::split).toList();
		List<List<Hit>> hits = models.stream()
				.map(words -> find(words.stream().map(Word::text).toArray(String[]::new))).toList();
		Set<String> found = new LinkedHashSet<>();
		for (int m = 0; m < models.size(); m++) {
			for (Hit hit : hits.get(m)) {
				List<Word> said = models.get(m).subList(hit.from(), hit.to());
				boolean kept = true;
				for (int other = 0; other < models.size(); other++) {
					kept &= other == m || !overruled(said, models.get(other), hits.get(other));
				}
				if (kept) {
					found.addAll(hit.ids());
				}
			}
		}
		return found;
	}

	private static boolean overruled(List<Word> said, List<Word> other, List<Hit> otherHits) {
		double start = said.getFirst().start();
		double end = said.getLast().end();
		boolean named = false;
		double time = 0;
		double sure = 0;
		for (int i = 0; i < other.size(); i++) {
			Word word = other.get(i);
			double overlap = Math.min(end, word.end()) - Math.max(start, word.start());
			if (overlap <= SLACK) {
				continue;
			}
			time += overlap;
			sure += overlap * word.conf();
			for (Hit hit : otherHits) {
				if (i >= hit.from() && i < hit.to()) {
					named = true;
					if (hit.to() - hit.from() > 1 && said.size() == 1) {
						return true;
					}
				}
			}
		}
		if (named || time == 0) {
			return false;
		}
		double own = said.stream().mapToDouble(Word::conf).average().orElse(0);
		return sure / time >= SURE && sure / time > own;
	}

	/** One entry per normalized word: "кто-нибудь" is two. */
	private static List<Word> split(List<Word> words) {
		return words.stream().flatMap(w -> Arrays.stream(normalize(w.text()).split(" "))
				.filter(text -> !text.isEmpty())
				.map(text -> new Word(text, w.start(), w.end(), w.conf()))).toList();
	}

	private List<Hit> find(String[] words) {
		List<Hit> found = new ArrayList<>();
		for (int i = 0; i < words.length; ) {
			int step = 1;
			for (int n = Math.min(longest, words.length - i); n > 1; n--) {
				Set<String> hit = ids.get(String.join(" ", Arrays.copyOfRange(words, i, i + n)));
				if (hit != null) {
					found.add(new Hit(i, i + n, hit));
					step = n;
					break;
				}
			}
			if (step == 1) {
				Set<String> named = new LinkedHashSet<>();
				// the word itself covers a bare form that looks like it has an ending: "коров" of "корова"
				// a short leftover such as "лав" is not "лава"
				if (words[i].length() > 3 || originals.contains(words[i]) || !stem(words[i]).equals(words[i])) {
					named.addAll(ids.getOrDefault(words[i], Set.of()));
				}
				if (!stem(words[i]).equals(words[i])) {
					named.addAll(ids.getOrDefault(stem(words[i]), Set.of()));
				}
				if (!named.isEmpty()) {
					found.add(new Hit(i, i + 1, named));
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
