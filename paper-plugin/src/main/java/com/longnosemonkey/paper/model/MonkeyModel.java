package com.longnosemonkey.paper.model;

import org.joml.Matrix4f;

/**
 * The Long-Nose Monkey model, copied part for part from the Fabric mod's {@code LongNoseMonkeyModel}
 * (same pivots, boxes, texture offsets, baby transform and {@code setupAnim} maths).
 *
 * <p>This class has no Bukkit dependencies: the plugin uses it at runtime to pose the Java
 * item-display rig, and {@code PackGenerator} uses it at build time to emit the Java item models
 * and the Bedrock geometry/animations, so all three stay in sync.
 */
public final class MonkeyModel {
	public static final int TEXTURE_SIZE = 64;
	public static final float BODY_PITCH = -0.2F;
	public static final float TAIL_PITCH = 0.55F;
	public static final float TAIL_TIP_PITCH = -0.35F;
	/** Entity size from the Fabric mod's EntityType (adult). */
	public static final float WIDTH = 0.7F;
	public static final float HEIGHT = 1.0F;

	private static final float PI = (float) Math.PI;
	private static final float HALF_PI = PI / 2.0F;
	private static final float DEG_TO_RAD = PI / 180.0F;

	/** Model parts; texture offsets must stay in sync with the Fabric model and scripts/gen_textures.py. */
	public enum Part {
		HEAD("head", null, 0.0F, 12.0F, -4.5F, 0.0F, -3.5F, -6.0F, -5.0F, 7, 7, 6, 0, 0, false),
		NOSE("nose", HEAD, 0.0F, -2.0F, -5.0F, 0.0F, -1.0F, -0.5F, -2.0F, 2, 2, 2, 26, 0, false),
		NOSE_TIP("nose_tip", NOSE, 0.0F, 0.5F, -1.5F, 0.0F, -1.5F, -0.5F, -2.5F, 3, 4, 3, 34, 0, false),
		BODY("body", null, 0.0F, 13.5F, 1.0F, BODY_PITCH, -4.0F, -3.5F, -5.5F, 8, 7, 11, 0, 14, false),
		RIGHT_ARM("right_arm", null, -3.5F, 13.0F, -3.0F, 0.0F, -1.5F, -1.0F, -1.5F, 3, 12, 3, 0, 33, false),
		LEFT_ARM("left_arm", null, 3.5F, 13.0F, -3.0F, 0.0F, -1.5F, -1.0F, -1.5F, 3, 12, 3, 0, 33, true),
		RIGHT_LEG("right_leg", null, -2.5F, 16.0F, 4.5F, 0.0F, -1.5F, 0.0F, -1.5F, 3, 8, 3, 12, 33, false),
		LEFT_LEG("left_leg", null, 2.5F, 16.0F, 4.5F, 0.0F, -1.5F, 0.0F, -1.5F, 3, 8, 3, 12, 33, true),
		TAIL("tail", null, 0.0F, 13.0F, 6.3F, TAIL_PITCH, -1.0F, 0.0F, -1.0F, 2, 9, 2, 24, 33, false),
		TAIL_TIP("tail_tip", TAIL, 0.0F, 8.5F, 0.0F, TAIL_TIP_PITCH, -1.0F, 0.0F, -1.0F, 2, 7, 2, 32, 33, false);

		public final String id;
		public final Part parent;
		/** Pivot relative to the parent part (pixels, Java model space: +y is down, the face points to -z). */
		public final float px, py, pz;
		public final float restXRot;
		/** Box minimum corner relative to the pivot, and its size (pixels). */
		public final float bx, by, bz;
		public final int w, h, d;
		public final int u, v;
		public final boolean mirror;

		Part(final String id, final Part parent, final float px, final float py, final float pz, final float restXRot,
			final float bx, final float by, final float bz, final int w, final int h, final int d, final int u, final int v, final boolean mirror) {
			this.id = id;
			this.parent = parent;
			this.px = px;
			this.py = py;
			this.pz = pz;
			this.restXRot = restXRot;
			this.bx = bx;
			this.by = by;
			this.bz = bz;
			this.w = w;
			this.h = h;
			this.d = d;
			this.u = u;
			this.v = v;
			this.mirror = mirror;
		}

		/** Whether this part belongs to the head group (scaled separately on babies). */
		public boolean inHeadGroup() {
			Part p = this;
			while (p.parent != null) {
				p = p.parent;
			}
			return p == HEAD;
		}

		/** Absolute pivot in the unrotated model (parent offsets summed), used for Bedrock geometry. */
		public float[] absolutePivot() {
			float x = this.px, y = this.py, z = this.pz;
			for (Part p = this.parent; p != null; p = p.parent) {
				x += p.px;
				y += p.py;
				z += p.pz;
			}
			return new float[] {x, y, z};
		}
	}

	public static final Part[] PARTS = Part.values();

	/** Mutable part pose (offset in pixels, rotation in radians, uniform scale). */
	public static final class Pose {
		public float x, y, z, xRot, yRot, zRot, scale = 1.0F;

		void set(final Pose o) {
			this.x = o.x;
			this.y = o.y;
			this.z = o.z;
			this.xRot = o.xRot;
			this.yRot = o.yRot;
			this.zRot = o.zRot;
			this.scale = o.scale;
		}
	}

	/**
	 * Inputs of one animation frame, mirroring the Fabric render state.
	 *
	 * @param ageInTicks   entity age (ticks, may be fractional)
	 * @param walkPos      vanilla WalkAnimationState position
	 * @param walkSpeed    vanilla WalkAnimationState speed (0..1)
	 * @param netHeadYaw   head yaw relative to the body, degrees
	 * @param headPitch    head pitch, degrees
	 * @param sitting      sitting pose
	 * @param baby         use the baby mesh (BabyModelTransform)
	 */
	public record AnimState(float ageInTicks, float walkPos, float walkSpeed, float netHeadYaw, float headPitch, boolean sitting, boolean baby) {
	}

	private MonkeyModel() {
	}

	/** Rest pose of every part, including the Fabric {@code BABY_TRANSFORMER} for babies. */
	public static Pose[] restPoses(final boolean baby) {
		Pose[] poses = new Pose[PARTS.length];
		for (Part part : PARTS) {
			Pose p = new Pose();
			p.x = part.px;
			p.y = part.py;
			p.z = part.pz;
			p.xRot = part.restXRot;
			if (baby && part.parent == null) {
				// BabyModelTransform(scaleHead=true, babyYHeadOffset=12, babyZHeadOffset=1.2, headParts={"head"})
				// with the default babyHeadScale=2, babyBodyScale=2, bodyYOffset=24.
				if (part == Part.HEAD) {
					float s = 1.5F / 2.0F;
					p.x = p.x * s;
					p.y = (p.y + 12.0F) * s;
					p.z = (p.z + 1.2F) * s;
					p.scale = s;
				} else {
					float s = 1.0F / 2.0F;
					p.x = p.x * s;
					p.y = (p.y + 24.0F) * s;
					p.z = p.z * s;
					p.scale = s;
				}
			}
			poses[part.ordinal()] = p;
		}
		return poses;
	}

	private static float sin(final float f) {
		return (float) Math.sin(f);
	}

	private static float cos(final float f) {
		return (float) Math.cos(f);
	}

	/** Port of {@code LongNoseMonkeyModel.setupAnim}. */
	public static Pose[] pose(final AnimState state) {
		Pose[] p = restPoses(state.baby());
		Pose head = p[Part.HEAD.ordinal()];
		Pose nose = p[Part.NOSE.ordinal()];
		Pose noseTip = p[Part.NOSE_TIP.ordinal()];
		Pose body = p[Part.BODY.ordinal()];
		Pose rightArm = p[Part.RIGHT_ARM.ordinal()];
		Pose leftArm = p[Part.LEFT_ARM.ordinal()];
		Pose rightLeg = p[Part.RIGHT_LEG.ordinal()];
		Pose leftLeg = p[Part.LEFT_LEG.ordinal()];
		Pose tail = p[Part.TAIL.ordinal()];
		Pose tailTip = p[Part.TAIL_TIP.ordinal()];

		float t = state.ageInTicks();
		float speed = state.walkSpeed();
		float stride = state.walkPos() * 0.6662F;

		head.xRot = state.headPitch() * DEG_TO_RAD;
		head.yRot = state.netHeadYaw() * DEG_TO_RAD;
		head.zRot = sin(t * 0.045F) * 0.05F;

		nose.xRot = sin(t * 0.09F) * 0.06F;
		nose.zRot = sin(t * 0.067F) * 0.07F;
		noseTip.xRot = sin(t * 0.09F + 0.8F) * 0.12F + cos(stride * 2.0F) * 0.25F * speed;
		noseTip.zRot = sin(t * 0.067F + 0.5F) * 0.1F;

		tail.zRot = sin(t * 0.08F) * 0.12F + cos(stride) * 0.45F * speed;
		tail.xRot = TAIL_PITCH + sin(t * 0.06F) * 0.08F;
		tailTip.xRot = TAIL_TIP_PITCH + sin(t * 0.06F + 1.0F) * 0.15F;

		if (state.sitting()) {
			float s = state.baby() ? 0.5F : 1.0F;
			body.xRot = -1.1F;
			body.y += 4.0F * s;
			body.z += 0.5F * s;
			head.y += 0.5F * s;
			head.z += 3.0F * s;
			rightArm.z += 1.5F * s;
			leftArm.z += 1.5F * s;
			rightArm.xRot = -0.15F;
			leftArm.xRot = -0.15F;
			rightArm.zRot = 0.08F;
			leftArm.zRot = -0.08F;
			rightLeg.y += 5.5F * s;
			leftLeg.y += 5.5F * s;
			rightLeg.z -= 2.5F * s;
			leftLeg.z -= 2.5F * s;
			rightLeg.xRot = -HALF_PI;
			leftLeg.xRot = -HALF_PI;
			rightLeg.yRot = 0.15F;
			leftLeg.yRot = -0.15F;
			tail.y += 9.0F * s;
			tail.z -= 1.3F * s;
			tail.xRot = 1.35F;
			tailTip.xRot = -0.2F;
		} else {
			rightArm.xRot = cos(stride) * 1.1F * speed;
			leftArm.xRot = cos(stride + PI) * 1.1F * speed;
			rightLeg.xRot = cos(stride + PI) * 1.2F * speed;
			leftLeg.xRot = cos(stride) * 1.2F * speed;
			body.xRot = BODY_PITCH + sin(t * 0.1F) * 0.015F;
		}
		return p;
	}

	/**
	 * Matrix that maps a part's box coordinates (in blocks, i.e. pixels / 16, relative to the part
	 * pivot) to entity-local space (blocks, origin at the entity's feet, world axes), reproducing
	 * {@code LivingEntityRenderer}: {@code rotY(180 - bodyYaw)}, optional death roll,
	 * {@code scale(-1, -1, 1)}, {@code translate(0, -1.501, 0)} and the {@code ModelPart} chain.
	 *
	 * @param deathProgress 0 while alive, rising to 1 over the 20-tick death animation
	 */
	public static Matrix4f[] partMatrices(final Pose[] poses, final float bodyYawDegrees, final float deathProgress) {
		Matrix4f root = new Matrix4f().rotateY((180.0F - bodyYawDegrees) * DEG_TO_RAD);
		if (deathProgress > 0.0F) {
			float f = Math.min(1.0F, (float) Math.sqrt(deathProgress * 1.6F));
			root.rotateZ(f * 90.0F * DEG_TO_RAD);
		}
		root.scale(-1.0F, -1.0F, 1.0F).translate(0.0F, -1.501F, 0.0F);

		Matrix4f[] out = new Matrix4f[PARTS.length];
		for (Part part : PARTS) {
			Matrix4f m = new Matrix4f(part.parent == null ? root : out[part.parent.ordinal()]);
			Pose p = poses[part.ordinal()];
			m.translate(p.x / 16.0F, p.y / 16.0F, p.z / 16.0F);
			if (p.xRot != 0.0F || p.yRot != 0.0F || p.zRot != 0.0F) {
				m.rotateZYX(p.zRot, p.yRot, p.xRot);
			}
			if (p.scale != 1.0F) {
				m.scale(p.scale);
			}
			out[part.ordinal()] = m;
		}
		return out;
	}

	/**
	 * Item-display transformation for each part. Item displays render their item rotated by 180
	 * degrees around Y and centred on (8, 8, 8) of the item model, and the generated item models put
	 * the part pivot at (8, 8, 8), so the display matrix is the part matrix times {@code rotY(pi)}.
	 */
	public static Matrix4f[] displayMatrices(final AnimState state, final float bodyYawDegrees, final float deathProgress) {
		Matrix4f[] parts = partMatrices(pose(state), bodyYawDegrees, deathProgress);
		for (Matrix4f m : parts) {
			m.rotateY(PI);
		}
		return parts;
	}
}
