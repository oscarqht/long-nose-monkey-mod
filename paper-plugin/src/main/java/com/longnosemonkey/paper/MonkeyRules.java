package com.longnosemonkey.paper;

/**
 * Pure gameplay rules shared with the Fabric mod (kept free of Bukkit types so they are unit-tested).
 */
public final class MonkeyRules {
	public static final double WILD_MAX_HEALTH = 10.0;
	public static final double TAME_MAX_HEALTH = 30.0;
	public static final double ATTACK_DAMAGE = 3.0;
	public static final int TAME_CHANCE_ONE_IN = 3;
	public static final int LOVE_TICKS = 600;
	public static final int BREED_COOLDOWN_TICKS = 6000;
	public static final int BABY_AGE = -24000;
	public static final int AMBIENT_INTERVAL = 200;
	public static final float SOUND_VOLUME = 0.8F;
	/** Follow-owner teleport distance (vanilla FollowOwnerGoal, same as the Fabric mod). */
	public static final double TELEPORT_DISTANCE = 12.0;

	private MonkeyRules() {
	}

	/** Item ids are vanilla keys without namespace (e.g. "apple"). */
	public static boolean isTamingFood(final String item) {
		return "apple".equals(item);
	}

	public static boolean isBreedingFood(final String item) {
		return "melon_slice".equals(item);
	}

	public static boolean isHealingFood(final String item) {
		return isTamingFood(item) || isBreedingFood(item);
	}

	/** Vanilla {@code TamableAnimal.feed(..., 2, 2)}: nutrition x 2. */
	public static float healAmount(final String item) {
		return switch (item) {
			case "apple" -> 8.0F;
			case "melon_slice" -> 4.0F;
			default -> 2.0F;
		};
	}

	/** Dye id (0..15) for a dye item key such as "light_blue_dye", or -1. */
	public static int dyeId(final String item) {
		if (item == null || !item.endsWith("_dye")) {
			return -1;
		}
		String color = item.substring(0, item.length() - 4);
		String[] names = {"white", "orange", "magenta", "light_blue", "yellow", "lime", "pink", "gray",
			"light_gray", "cyan", "purple", "blue", "brown", "green", "red", "black"};
		for (int i = 0; i < names.length; i++) {
			if (names[i].equals(color)) {
				return i;
			}
		}
		return -1;
	}

	/** Collar state stored for Geyser: 0 = wild, otherwise 1 + dye id. */
	public static int collarState(final boolean tamed, final int dyeId) {
		return tamed ? 1 + Math.max(0, Math.min(15, dyeId)) : 0;
	}

	/**
	 * Ocelot-like skittishness from the Fabric mod: a player frightens a wild monkey when sprinting,
	 * or when moving towards it faster than sneaking, unless holding monkey food.
	 *
	 * @param movedX/movedZ horizontal movement of the player during the last tick
	 * @param towardsX/towardsZ vector from the player to the monkey
	 */
	public static boolean isFrightening(final boolean tamed, final boolean holdingFood, final boolean sprinting,
		final double movedX, final double movedZ, final double towardsX, final double towardsZ) {
		if (tamed || holdingFood) {
			return false;
		}
		if (sprinting) {
			return true;
		}
		double len2 = towardsX * towardsX + towardsZ * towardsZ;
		if (len2 < 1.0E-4) {
			return true;
		}
		double len = Math.sqrt(len2);
		return (movedX * towardsX + movedZ * towardsZ) / len > 0.1;
	}

	/** Vanilla AgeableMob.ageUp when a baby is fed: 10% of the remaining time, in whole seconds. */
	public static int ageAfterFeeding(final int age) {
		if (age >= 0) {
			return age;
		}
		int seconds = (int) (-age / 20 * 0.1F);
		return Math.min(0, age + seconds * 20);
	}

	/**
	 * Owner of a baby bred by two tamed parents: the player who fed them if they own one of the
	 * parents, otherwise the first parent's owner (Fabric {@code getBreedOffspring}).
	 */
	public static java.util.UUID babyOwner(final java.util.UUID feeder, final java.util.UUID ownerA, final java.util.UUID ownerB) {
		if (feeder != null && (feeder.equals(ownerA) || feeder.equals(ownerB))) {
			return feeder;
		}
		return ownerA != null ? ownerA : ownerB;
	}

	/** Vanilla walk animation step: returns {newSpeed, newPosition}. */
	public static float[] walkStep(final float speed, final float position, final double movedHorizontally, final boolean baby) {
		float target = (float) Math.min(movedHorizontally * 4.0, 1.0);
		float newSpeed = speed + (target - speed) * 0.4F;
		return new float[] {newSpeed, position + newSpeed * (baby ? 3.0F : 1.0F)};
	}
}
