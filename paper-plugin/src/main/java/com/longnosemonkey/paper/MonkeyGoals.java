package com.longnosemonkey.paper;

import com.destroystokyo.paper.entity.Pathfinder;
import com.destroystokyo.paper.entity.ai.Goal;
import com.destroystokyo.paper.entity.ai.GoalKey;
import com.destroystokyo.paper.entity.ai.GoalType;
import java.util.EnumSet;
import java.util.Random;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.entity.Wolf;
import org.bukkit.util.Vector;

/** Monkey-specific goals added to the wolf's goal selector (Paper Mob Goals API). */
final class MonkeyGoals {
	static final GoalKey<Wolf> WILD_PANIC = key("wild_panic");
	static final GoalKey<Wolf> AVOID_PLAYERS = key("avoid_rushing_players");
	static final GoalKey<Wolf> TEMPT = key("tempt");
	static final GoalKey<Wolf> BREED = key("breed");
	private static final Random RANDOM = new Random();

	private MonkeyGoals() {
	}

	private static GoalKey<Wolf> key(final String name) {
		return GoalKey.of(Wolf.class, NamespacedKey.fromString("longnosemonkey:" + name));
	}

	/** Random reachable spot within (h, v), optionally further away from {@code away} than now. */
	static Location randomPos(final Wolf wolf, final int h, final int v, final Location away) {
		Location here = wolf.getLocation();
		for (int i = 0; i < 10; i++) {
			Location c = here.clone().add(RANDOM.nextInt(2 * h + 1) - h, RANDOM.nextInt(2 * v + 1) - v, RANDOM.nextInt(2 * h + 1) - h);
			if (away != null && c.distanceSquared(away) <= here.distanceSquared(away)) {
				continue;
			}
			Pathfinder.PathResult path = wolf.getPathfinder().findPath(c);
			if (path != null && path.getFinalPoint() != null) {
				return path.getFinalPoint();
			}
		}
		return null;
	}

	/** Wild monkeys flee from any damage (vanilla wolves only panic from fire etc.). */
	static final class WildPanic implements Goal<Wolf> {
		private final Wolf wolf;
		private final MonkeyService service;
		private Location target;

		WildPanic(final Wolf wolf, final MonkeyService service) {
			this.wolf = wolf;
			this.service = service;
		}

		@Override
		public boolean shouldActivate() {
			if (this.wolf.isTamed() || !this.service.recentlyHurt(this.wolf, 40)) {
				return false;
			}
			this.target = randomPos(this.wolf, 5, 4, this.service.lastAttackerLocation(this.wolf));
			return this.target != null;
		}

		@Override
		public boolean shouldStayActive() {
			return !this.wolf.isTamed() && this.wolf.getPathfinder().hasPath();
		}

		@Override
		public void start() {
			this.wolf.getPathfinder().moveTo(this.target, 1.5);
		}

		@Override
		public GoalKey<Wolf> getKey() {
			return WILD_PANIC;
		}

		@Override
		public EnumSet<GoalType> getTypes() {
			return EnumSet.of(GoalType.MOVE);
		}
	}

	/** Ocelot-like: wild monkeys keep away from players who rush at them without food in hand. */
	static final class AvoidRushingPlayers implements Goal<Wolf> {
		private final Wolf wolf;
		private final MonkeyService service;
		private Player threat;
		private Location target;
		private boolean sprinting;

		AvoidRushingPlayers(final Wolf wolf, final MonkeyService service) {
			this.wolf = wolf;
			this.service = service;
		}

		@Override
		public boolean shouldActivate() {
			if (this.wolf.isTamed()) {
				return false;
			}
			Player nearest = null;
			double best = 100.0;
			for (Player p : this.wolf.getWorld().getPlayers()) {
				if (p.getGameMode() == GameMode.CREATIVE || p.getGameMode() == GameMode.SPECTATOR) {
					continue;
				}
				double d = p.getLocation().distanceSquared(this.wolf.getLocation());
				if (d < best && this.service.frightens(this.wolf, p)) {
					best = d;
					nearest = p;
				}
			}
			if (nearest == null) {
				return false;
			}
			this.target = randomPos(this.wolf, 16, 7, nearest.getLocation());
			if (this.target == null) {
				return false;
			}
			this.threat = nearest;
			return true;
		}

		@Override
		public boolean shouldStayActive() {
			return !this.wolf.isTamed() && this.threat != null && this.threat.isValid() && this.wolf.getPathfinder().hasPath();
		}

		@Override
		public void start() {
			this.sprinting = this.threat.getLocation().distanceSquared(this.wolf.getLocation()) < 49.0;
			this.wolf.getPathfinder().moveTo(this.target, this.sprinting ? 1.45 : 1.1);
		}

		@Override
		public void tick() {
			boolean close = this.threat.getLocation().distanceSquared(this.wolf.getLocation()) < 49.0;
			if (close != this.sprinting) {
				this.sprinting = close;
				this.wolf.getPathfinder().moveTo(this.target, close ? 1.45 : 1.1);
			}
		}

		@Override
		public void stop() {
			this.threat = null;
		}

		@Override
		public GoalKey<Wolf> getKey() {
			return AVOID_PLAYERS;
		}

		@Override
		public EnumSet<GoalType> getTypes() {
			return EnumSet.of(GoalType.MOVE);
		}
	}

	/** Vanilla TemptGoal(speed 0.8, apples / melon slices, canScare = true). */
	static final class Tempt implements Goal<Wolf> {
		private final Wolf wolf;
		private final MonkeyService service;
		private Player player;
		private int calmDown;
		private Location lastPos;
		private float lastYaw, lastPitch;

		Tempt(final Wolf wolf, final MonkeyService service) {
			this.wolf = wolf;
			this.service = service;
		}

		@Override
		public boolean shouldActivate() {
			if (this.calmDown > 0) {
				this.calmDown--;
				return false;
			}
			Player nearest = null;
			double best = 100.0;
			for (Player p : this.wolf.getWorld().getPlayers()) {
				if (p.getGameMode() == GameMode.SPECTATOR || !this.service.holdingFood(p)) {
					continue;
				}
				double d = p.getLocation().distanceSquared(this.wolf.getLocation());
				if (d < best) {
					best = d;
					nearest = p;
				}
			}
			this.player = nearest;
			return nearest != null;
		}

		@Override
		public boolean shouldStayActive() {
			if (this.player == null || !this.player.isValid() || !this.service.holdingFood(this.player)
				|| this.player.getWorld() != this.wolf.getWorld() || this.player.getLocation().distanceSquared(this.wolf.getLocation()) > 100.0) {
				return false;
			}
			Location now = this.player.getLocation();
			if (now.distanceSquared(this.wolf.getLocation()) < 36.0 && this.lastPos != null) {
				if (now.distanceSquared(this.lastPos) > 0.010000000000000002) {
					return false;
				}
				if (Math.abs(now.getPitch() - this.lastPitch) > 5.0F || Math.abs(now.getYaw() - this.lastYaw) > 5.0F) {
					return false;
				}
			} else {
				this.lastPos = now;
			}
			this.lastPitch = now.getPitch();
			this.lastYaw = now.getYaw();
			return true;
		}

		@Override
		public void start() {
			this.lastPos = this.player.getLocation();
			this.lastYaw = this.lastPos.getYaw();
			this.lastPitch = this.lastPos.getPitch();
		}

		@Override
		public void tick() {
			this.wolf.lookAt(this.player, 30.0F, 30.0F);
			if (this.player.getLocation().distanceSquared(this.wolf.getLocation()) < 6.25) {
				this.wolf.getPathfinder().stopPathfinding();
			} else {
				this.wolf.getPathfinder().moveTo(this.player, 0.8);
			}
		}

		@Override
		public void stop() {
			this.player = null;
			this.wolf.getPathfinder().stopPathfinding();
			this.calmDown = 50;
		}

		@Override
		public GoalKey<Wolf> getKey() {
			return TEMPT;
		}

		@Override
		public EnumSet<GoalType> getTypes() {
			return EnumSet.of(GoalType.MOVE, GoalType.LOOK);
		}
	}

	/** Vanilla BreedGoal, but between monkeys only and allowed for wild ones (melon slices). */
	static final class Breed implements Goal<Wolf> {
		private final Wolf wolf;
		private final MonkeyService service;
		private Wolf partner;
		private int loveTime;

		Breed(final Wolf wolf, final MonkeyService service) {
			this.wolf = wolf;
			this.service = service;
		}

		@Override
		public boolean shouldActivate() {
			if (!this.wolf.isLoveMode()) {
				return false;
			}
			this.partner = null;
			double best = Double.MAX_VALUE;
			for (Wolf other : this.wolf.getLocation().getNearbyEntitiesByType(Wolf.class, 8.0)) {
				if (this.service.canMate(this.wolf, other)) {
					double d = other.getLocation().distanceSquared(this.wolf.getLocation());
					if (d < best) {
						best = d;
						this.partner = other;
					}
				}
			}
			return this.partner != null;
		}

		@Override
		public boolean shouldStayActive() {
			return this.partner.isValid() && this.partner.isLoveMode() && this.wolf.isLoveMode() && this.loveTime < 60;
		}

		@Override
		public void tick() {
			this.wolf.lookAt(this.partner, 10.0F, this.wolf.getHeadRotationSpeed());
			this.wolf.getPathfinder().moveTo(this.partner, 1.0);
			this.loveTime++;
			if (this.loveTime >= 60 && this.wolf.getLocation().distanceSquared(this.partner.getLocation()) < 9.0) {
				this.service.breed(this.wolf, this.partner);
			}
		}

		@Override
		public void stop() {
			this.partner = null;
			this.loveTime = 0;
		}

		@Override
		public GoalKey<Wolf> getKey() {
			return BREED;
		}

		@Override
		public EnumSet<GoalType> getTypes() {
			return EnumSet.of(GoalType.MOVE, GoalType.LOOK);
		}
	}

	static Vector horizontal(final Location from, final Location to) {
		return new Vector(to.getX() - from.getX(), 0, to.getZ() - from.getZ());
	}
}
