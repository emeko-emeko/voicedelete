package dev.voicedelete;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class UtterancesTest {
	private final UUID a = UUID.randomUUID();

	@Test
	void finishesOnceAfterSilence() {
		Utterances u = new Utterances(600);
		u.heard(a, 0);
		assertEquals(List.of(), u.finished(599));
		assertEquals(List.of(a), u.finished(600));
		assertEquals(List.of(), u.finished(700));
	}

	@Test
	void forgottenPlayerNeverFinishes() {
		Utterances u = new Utterances(600);
		u.heard(a, 0);
		u.forget(a);
		assertEquals(List.of(), u.finished(1000));
	}
}
