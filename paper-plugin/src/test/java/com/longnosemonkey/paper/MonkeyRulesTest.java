package com.longnosemonkey.paper;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.UUID;
import org.junit.jupiter.api.Test;

class MonkeyRulesTest {
	@Test
	void foods() {
		assertTrue(MonkeyRules.isTamingFood("apple"));
		assertFalse(MonkeyRules.isTamingFood("melon_slice"));
		assertTrue(MonkeyRules.isBreedingFood("melon_slice"));
		assertFalse(MonkeyRules.isBreedingFood("bone"));
		assertTrue(MonkeyRules.isHealingFood("apple") && MonkeyRules.isHealingFood("melon_slice"));
		assertFalse(MonkeyRules.isHealingFood("beef"));
		assertEquals(8.0F, MonkeyRules.healAmount("apple"));
		assertEquals(4.0F, MonkeyRules.healAmount("melon_slice"));
	}

	@Test
	void dyesAndCollarState() {
		assertEquals(0, MonkeyRules.dyeId("white_dye"));
		assertEquals(3, MonkeyRules.dyeId("light_blue_dye"));
		assertEquals(14, MonkeyRules.dyeId("red_dye"));
		assertEquals(15, MonkeyRules.dyeId("black_dye"));
		assertEquals(-1, MonkeyRules.dyeId("apple"));
		assertEquals(0, MonkeyRules.collarState(false, 14));
		assertEquals(15, MonkeyRules.collarState(true, 14));
		assertEquals(12, MonkeyRules.collarState(true, 11));
	}

	@Test
	void skittishness() {
		assertTrue(MonkeyRules.isFrightening(false, false, true, 0, 0, 5, 0), "sprinting");
		assertTrue(MonkeyRules.isFrightening(false, false, false, 0.2, 0, 5, 0), "walking towards");
		assertFalse(MonkeyRules.isFrightening(false, false, false, 0.05, 0, 5, 0), "sneaking towards");
		assertFalse(MonkeyRules.isFrightening(false, false, false, -0.2, 0, 5, 0), "walking away");
		assertFalse(MonkeyRules.isFrightening(false, true, true, 0.2, 0, 5, 0), "holding food");
		assertFalse(MonkeyRules.isFrightening(true, false, true, 0.2, 0, 5, 0), "tamed");
	}

	@Test
	void babiesAndOwnership() {
		assertEquals(-24000 + 120 * 20, MonkeyRules.ageAfterFeeding(-24000));
		assertEquals(-10, MonkeyRules.ageAfterFeeding(-10)); // under 1 s left: vanilla rounds the speed-up to 0
		assertEquals(5, MonkeyRules.ageAfterFeeding(5));
		UUID a = UUID.randomUUID(), b = UUID.randomUUID(), stranger = UUID.randomUUID();
		assertEquals(b, MonkeyRules.babyOwner(b, a, b));
		assertEquals(a, MonkeyRules.babyOwner(stranger, a, b));
		assertEquals(a, MonkeyRules.babyOwner(null, a, b));
	}

	@Test
	void walkAnimationMatchesVanilla() {
		float[] s = MonkeyRules.walkStep(0, 0, 0.25, false);
		assertEquals(0.4F, s[0], 1.0E-6F);
		assertEquals(0.4F, s[1], 1.0E-6F);
		float[] baby = MonkeyRules.walkStep(0, 0, 0.25, true);
		assertEquals(1.2F, baby[1], 1.0E-6F);
	}
}
