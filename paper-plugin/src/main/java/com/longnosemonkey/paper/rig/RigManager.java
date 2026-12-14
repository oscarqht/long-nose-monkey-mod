package com.longnosemonkey.paper.rig;

import com.longnosemonkey.paper.MonkeyKeys;
import com.longnosemonkey.paper.MonkeyRules;
import com.longnosemonkey.paper.Viewers;
import com.longnosemonkey.paper.model.MonkeyModel;
import com.longnosemonkey.paper.model.MonkeyModel.Part;
import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.datacomponent.item.CustomModelData;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.kyori.adventure.key.Key;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Interaction;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Player;
import org.bukkit.entity.Wolf;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.joml.Matrix4f;

/**
 * Java-side visuals: per monkey an invisible anchor item display that follows the wolf (smoothly,
 * via teleport interpolation), ten part displays riding it whose transformations are re-posed from
 * {@link MonkeyModel} every few ticks, and an interaction entity as hitbox. Rig entities are
 * non-persistent and only shown to players with the resource pack ({@link Viewers}).
 */
public final class RigManager {
	private final Viewers viewers;
	private final int interval;
	private final double viewDistanceSq;
	private final Map<UUID, Rig> rigs = new HashMap<>();
	private final Map<UUID, UUID> hitboxToWolf = new HashMap<>();
	private long tick;

	public RigManager(final Viewers viewers, final int animationInterval, final double viewDistance) {
		this.viewers = viewers;
		this.interval = Math.max(1, animationInterval);
		this.viewDistanceSq = viewDistance * viewDistance;
	}

	private static final class Rig {
		final Wolf wolf;
		ItemDisplay anchor;
		final ItemDisplay[] parts = new ItemDisplay[MonkeyModel.PARTS.length];
		Interaction hitbox;
		final Matrix4f[] sent = new Matrix4f[MonkeyModel.PARTS.length];
		float walkSpeed, walkPos;
		double lastX, lastZ;
		int collarState = -1;
		/** Last light sent to the part displays ((block << 4) | sky), -1 = none yet. */
		int light = -1;
		boolean baby;
		int deathTicks;

		Rig(final Wolf wolf) {
			this.wolf = wolf;
			this.lastX = wolf.getX();
			this.lastZ = wolf.getZ();
		}

		List<Entity> entities() {
			List<Entity> list = new ArrayList<>(13);
			if (this.anchor != null) {
				list.add(this.anchor);
			}
			for (ItemDisplay d : this.parts) {
				if (d != null) {
					list.add(d);
				}
			}
			if (this.hitbox != null) {
				list.add(this.hitbox);
			}
			return list;
		}
	}

	public Wolf wolfForHitbox(final UUID hitbox) {
		UUID wolf = this.hitboxToWolf.get(hitbox);
		Rig rig = wolf == null ? null : this.rigs.get(wolf);
		return rig == null ? null : rig.wolf;
	}

	public boolean has(final UUID wolf) {
		return this.rigs.containsKey(wolf);
	}

	public Collection<Wolf> wolves() {
		List<Wolf> out = new ArrayList<>();
		for (Rig rig : this.rigs.values()) {
			out.add(rig.wolf);
		}
		return out;
	}

	public List<Entity> allRigEntities() {
		List<Entity> out = new ArrayList<>();
		for (Rig rig : this.rigs.values()) {
			out.addAll(rig.entities());
		}
		return out;
	}

	public int size() {
		return this.rigs.size();
	}

	public void create(final Wolf wolf, final int collarState) {
		if (this.rigs.containsKey(wolf.getUniqueId()) || !wolf.isValid()) {
			return;
		}
		Rig rig = new Rig(wolf);
		World world = wolf.getWorld();
		Location base = wolf.getLocation();
		base.setYaw(0.0F);
		base.setPitch(0.0F);
		String owner = wolf.getUniqueId().toString();
		rig.anchor = world.spawn(base, ItemDisplay.class, d -> {
			common(d, owner);
			d.setTeleportDuration(1);
			d.setShadowRadius(0.45F);
			d.setShadowStrength(1.0F);
		});
		rig.baby = !wolf.isAdult();
		Matrix4f[] initial = matrices(rig);
		for (Part part : MonkeyModel.PARTS) {
			int i = part.ordinal();
			rig.parts[i] = world.spawn(base, ItemDisplay.class, d -> {
				common(d, owner);
				d.setItemDisplayTransform(ItemDisplay.ItemDisplayTransform.NONE);
				d.setItemStack(partItem(part, collarState));
				d.setInterpolationDuration(this.interval);
				d.setTransformationMatrix(initial[i]);
			});
			rig.sent[i] = initial[i];
			rig.anchor.addPassenger(rig.parts[i]);
		}
		rig.collarState = collarState;
		updateLight(rig);
		rig.hitbox = world.spawn(base, Interaction.class, h -> {
			common(h, owner);
			h.setResponsive(true);
			sizeHitbox(h, rig.baby);
		});
		rig.anchor.addPassenger(rig.hitbox);
		this.rigs.put(wolf.getUniqueId(), rig);
		this.hitboxToWolf.put(rig.hitbox.getUniqueId(), wolf.getUniqueId());
		this.viewers.applyNew(wolf, rig.entities());
	}

	private static void common(final Entity e, final String owner) {
		e.setPersistent(false);
		e.setVisibleByDefault(false);
		e.setSilent(true);
		e.getPersistentDataContainer().set(MonkeyKeys.RIG, PersistentDataType.STRING, owner);
		if (e instanceof Display d) {
			d.setViewRange(1.0F);
		}
	}

	private static void sizeHitbox(final Interaction h, final boolean baby) {
		float s = baby ? 0.5F : 1.0F;
		h.setInteractionWidth(MonkeyModel.WIDTH * s);
		h.setInteractionHeight(MonkeyModel.HEIGHT * s);
	}

	/** Item for one part; the body switches to the collar model (tinted) once tamed. */
	static ItemStack partItem(final Part part, final int collarState) {
		ItemStack stack = new ItemStack(Material.PAPER);
		boolean collar = part == Part.BODY && collarState > 0;
		stack.setData(DataComponentTypes.ITEM_MODEL, Key.key("longnosemonkey", "monkey/" + part.id + (collar ? "_collar" : "")));
		if (collar) {
			int rgb = com.longnosemonkey.paper.pack.PackGenerator.DYE_RGB[collarState - 1];
			stack.setData(DataComponentTypes.CUSTOM_MODEL_DATA, CustomModelData.customModelData().addColor(Color.fromRGB(rgb)).build());
		}
		return stack;
	}

	public void remove(final UUID wolf) {
		Rig rig = this.rigs.remove(wolf);
		if (rig == null) {
			return;
		}
		if (rig.hitbox != null) {
			this.hitboxToWolf.remove(rig.hitbox.getUniqueId());
		}
		for (Entity e : rig.entities()) {
			if (e.isValid()) {
				e.remove();
			}
		}
	}

	public void removeAll() {
		for (UUID wolf : new ArrayList<>(this.rigs.keySet())) {
			remove(wolf);
		}
	}

	/** Collar/tame state changed: swap the body model. */
	public void refresh(final Wolf wolf, final int collarState) {
		Rig rig = this.rigs.get(wolf.getUniqueId());
		if (rig != null && rig.collarState != collarState) {
			rig.collarState = collarState;
			rig.parts[Part.BODY.ordinal()].setItemStack(partItem(Part.BODY, collarState));
		}
	}

	public void tick() {
		this.tick++;
		boolean animate = this.tick % this.interval == 0;
		List<UUID> dead = new ArrayList<>();
		for (Map.Entry<UUID, Rig> entry : this.rigs.entrySet()) {
			Rig rig = entry.getValue();
			Wolf wolf = rig.wolf;
			if (!wolf.isValid() && !wolf.isDead() || rig.anchor == null || !rig.anchor.isValid()) {
				dead.add(entry.getKey());
				continue;
			}
			double dx = wolf.getX() - rig.lastX, dz = wolf.getZ() - rig.lastZ;
			rig.lastX = wolf.getX();
			rig.lastZ = wolf.getZ();
			boolean baby = !wolf.isAdult();
			float[] walk = MonkeyRules.walkStep(rig.walkSpeed, rig.walkPos, Math.sqrt(dx * dx + dz * dz), baby);
			rig.walkSpeed = walk[0];
			rig.walkPos = walk[1];
			if (wolf.isDead()) {
				rig.deathTicks++;
			}
			Location loc = wolf.getLocation();
			Location anchorLoc = rig.anchor.getLocation();
			if (loc.getWorld() != anchorLoc.getWorld() || loc.distanceSquared(anchorLoc) > 1.0E-6) {
				loc.setYaw(0.0F);
				loc.setPitch(0.0F);
				teleportAnchor(rig.anchor, loc);
			}
			if (baby != rig.baby) {
				rig.baby = baby;
				sizeHitbox(rig.hitbox, baby);
				rig.anchor.setShadowRadius(0.45F * (baby ? 0.5F : 1.0F));
			}
			if (animate && hasViewerNear(loc)) {
				updateLight(rig);
				Matrix4f[] m = matrices(rig);
				for (int i = 0; i < m.length; i++) {
					if (!m[i].equals(rig.sent[i], 1.0E-4F)) {
						ItemDisplay part = rig.parts[i];
						part.setInterpolationDelay(0);
						part.setInterpolationDuration(this.interval);
						part.setTransformationMatrix(m[i]);
						rig.sent[i] = m[i];
					}
				}
			}
		}
		dead.forEach(this::remove);
	}

	/**
	 * Display entities are lit at their own position, which for the rig is the monkey's feet: inside
	 * mud, soul sand and other blocks lower than a full cube that point has no light and the monkey
	 * renders black. Light the parts like a vanilla mob instead, from the monkey's eyes.
	 */
	private static void updateLight(final Rig rig) {
		Block probe = rig.wolf.getEyeLocation().getBlock();
		int block = probe.getLightFromBlocks(), sky = probe.getLightFromSky();
		int packed = block << 4 | sky;
		if (packed != rig.light) {
			rig.light = packed;
			Display.Brightness brightness = new Display.Brightness(block, sky);
			for (ItemDisplay part : rig.parts) {
				part.setBrightness(brightness);
			}
		}
	}

	private boolean hasViewerNear(final Location loc) {
		if (!this.viewers.hasRigViewers()) {
			return false;
		}
		for (Player p : loc.getWorld().getPlayers()) {
			if (this.viewers.isRigViewer(p) && p.getLocation().distanceSquared(loc) <= this.viewDistanceSq) {
				return true;
			}
		}
		return false;
	}

	private Matrix4f[] matrices(final Rig rig) {
		Wolf w = rig.wolf;
		float bodyYaw = w.getBodyYaw();
		float headYaw = w.getLocation().getYaw();
		float net = wrapDegrees(headYaw - bodyYaw);
		var state = new MonkeyModel.AnimState(w.getTicksLived(), rig.walkPos, Math.min(1.0F, rig.walkSpeed), net,
			w.getLocation().getPitch(), w.isSitting(), !w.isAdult());
		return MonkeyModel.displayMatrices(state, bodyYaw, rig.deathTicks / 20.0F);
	}

	/** Passengers (the parts and hitbox) must stay mounted while the anchor follows the wolf. */
	@SuppressWarnings("removal")
	private static void teleportAnchor(final ItemDisplay anchor, final Location loc) {
		if (!anchor.teleport(loc)) {
			anchor.teleport(loc, io.papermc.paper.entity.TeleportFlag.EntityState.RETAIN_PASSENGERS);
		}
	}

	static float wrapDegrees(final float deg) {
		float f = deg % 360.0F;
		if (f >= 180.0F) {
			f -= 360.0F;
		}
		if (f < -180.0F) {
			f += 360.0F;
		}
		return f;
	}
}
