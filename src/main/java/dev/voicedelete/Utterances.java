package dev.voicedelete;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Tracks when each speaker's phrase ends. Not thread-safe. */
final class Utterances {
	private final Map<UUID, Long> lastHeard = new HashMap<>();
	private final long silenceMs;

	Utterances(long silenceMs) {
		this.silenceMs = silenceMs;
	}

	void heard(UUID id, long now) {
		lastHeard.put(id, now);
	}

	/** Speakers silent long enough; each is reported once. */
	List<UUID> finished(long now) {
		List<UUID> done = new ArrayList<>();
		lastHeard.entrySet().removeIf(e -> now - e.getValue() >= silenceMs && done.add(e.getKey()));
		return done;
	}

	void forget(UUID id) {
		lastHeard.remove(id);
	}
}
