package com.longnosemonkey.client.model;

import com.longnosemonkey.client.render.LongNoseMonkeyRenderState;
import java.util.Set;
import net.minecraft.client.model.BabyModelTransform;
import net.minecraft.client.model.EntityModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.PartPose;
import net.minecraft.client.model.geom.builders.CubeListBuilder;
import net.minecraft.client.model.geom.builders.LayerDefinition;
import net.minecraft.client.model.geom.builders.MeshDefinition;
import net.minecraft.client.model.geom.builders.MeshTransformer;
import net.minecraft.client.model.geom.builders.PartDefinition;
import net.minecraft.util.Mth;

/**
 * Blocky proboscis monkey: hunched body, long arms, big head with a drooping two-part nose and a
 * long two-segment tail. Texture offsets must stay in sync with scripts/gen_textures.py.
 */
public class LongNoseMonkeyModel extends EntityModel<LongNoseMonkeyRenderState> {
	public static final int TEXTURE_SIZE = 64;
	/** Babies: half-size body, three-quarter-size head, head moved onto the smaller shoulders. */
	public static final MeshTransformer BABY_TRANSFORMER = new BabyModelTransform(true, 12.0F, 1.2F, Set.of("head"));

	private static final float BODY_PITCH = -0.2F;
	private static final float TAIL_PITCH = 0.55F;
	private static final float TAIL_TIP_PITCH = -0.35F;

	private final ModelPart head;
	private final ModelPart nose;
	private final ModelPart noseTip;
	private final ModelPart body;
	private final ModelPart rightArm;
	private final ModelPart leftArm;
	private final ModelPart rightLeg;
	private final ModelPart leftLeg;
	private final ModelPart tail;
	private final ModelPart tailTip;

	public LongNoseMonkeyModel(final ModelPart root) {
		super(root);
		this.head = root.getChild("head");
		this.nose = this.head.getChild("nose");
		this.noseTip = this.nose.getChild("nose_tip");
		this.body = root.getChild("body");
		this.rightArm = root.getChild("right_arm");
		this.leftArm = root.getChild("left_arm");
		this.rightLeg = root.getChild("right_leg");
		this.leftLeg = root.getChild("left_leg");
		this.tail = root.getChild("tail");
		this.tailTip = this.tail.getChild("tail_tip");
	}

	public static LayerDefinition createBodyLayer() {
		MeshDefinition mesh = new MeshDefinition();
		PartDefinition root = mesh.getRoot();

		PartDefinition head = root.addOrReplaceChild(
			"head", CubeListBuilder.create().texOffs(0, 0).addBox(-3.5F, -6.0F, -5.0F, 7.0F, 7.0F, 6.0F), PartPose.offset(0.0F, 12.0F, -4.5F)
		);
		PartDefinition nose = head.addOrReplaceChild(
			"nose", CubeListBuilder.create().texOffs(26, 0).addBox(-1.0F, -0.5F, -2.0F, 2.0F, 2.0F, 2.0F), PartPose.offset(0.0F, -2.0F, -5.0F)
		);
		nose.addOrReplaceChild(
			"nose_tip", CubeListBuilder.create().texOffs(34, 0).addBox(-1.5F, -0.5F, -2.5F, 3.0F, 4.0F, 3.0F), PartPose.offset(0.0F, 0.5F, -1.5F)
		);

		root.addOrReplaceChild(
			"body",
			CubeListBuilder.create().texOffs(0, 14).addBox(-4.0F, -3.5F, -5.5F, 8.0F, 7.0F, 11.0F),
			PartPose.offsetAndRotation(0.0F, 13.5F, 1.0F, BODY_PITCH, 0.0F, 0.0F)
		);

		CubeListBuilder arm = CubeListBuilder.create().texOffs(0, 33).addBox(-1.5F, -1.0F, -1.5F, 3.0F, 12.0F, 3.0F);
		root.addOrReplaceChild("right_arm", arm, PartPose.offset(-3.5F, 13.0F, -3.0F));
		root.addOrReplaceChild("left_arm", arm.mirror(), PartPose.offset(3.5F, 13.0F, -3.0F));

		CubeListBuilder leg = CubeListBuilder.create().texOffs(12, 33).addBox(-1.5F, 0.0F, -1.5F, 3.0F, 8.0F, 3.0F);
		root.addOrReplaceChild("right_leg", leg, PartPose.offset(-2.5F, 16.0F, 4.5F));
		root.addOrReplaceChild("left_leg", leg.mirror(), PartPose.offset(2.5F, 16.0F, 4.5F));

		PartDefinition tail = root.addOrReplaceChild(
			"tail",
			CubeListBuilder.create().texOffs(24, 33).addBox(-1.0F, 0.0F, -1.0F, 2.0F, 9.0F, 2.0F),
			PartPose.offsetAndRotation(0.0F, 13.0F, 6.3F, TAIL_PITCH, 0.0F, 0.0F)
		);
		tail.addOrReplaceChild(
			"tail_tip",
			CubeListBuilder.create().texOffs(32, 33).addBox(-1.0F, 0.0F, -1.0F, 2.0F, 7.0F, 2.0F),
			PartPose.offsetAndRotation(0.0F, 8.5F, 0.0F, TAIL_TIP_PITCH, 0.0F, 0.0F)
		);
		return LayerDefinition.create(mesh, TEXTURE_SIZE, TEXTURE_SIZE);
	}

	public static LayerDefinition createBabyLayer() {
		return createBodyLayer().apply(BABY_TRANSFORMER);
	}

	@Override
	public void setupAnim(final LongNoseMonkeyRenderState state) {
		super.setupAnim(state); // resets every part to its initial pose
		float t = state.ageInTicks;
		float pos = state.walkAnimationPos;
		float speed = state.walkAnimationSpeed;
		float stride = pos * 0.6662F;

		// look direction + a slow, curious idle tilt
		this.head.xRot = state.xRot * Mth.DEG_TO_RAD;
		this.head.yRot = state.yRot * Mth.DEG_TO_RAD;
		this.head.zRot = Mth.sin(t * 0.045F) * 0.05F;

		// the big nose sways when idle and bounces when walking
		this.nose.xRot = Mth.sin(t * 0.09F) * 0.06F;
		this.nose.zRot = Mth.sin(t * 0.067F) * 0.07F;
		this.noseTip.xRot = Mth.sin(t * 0.09F + 0.8F) * 0.12F + Mth.cos(stride * 2.0F) * 0.25F * speed;
		this.noseTip.zRot = Mth.sin(t * 0.067F + 0.5F) * 0.1F;

		// tail: lazy idle swing, faster swish while walking
		this.tail.zRot = Mth.sin(t * 0.08F) * 0.12F + Mth.cos(stride) * 0.45F * speed;
		this.tail.xRot = TAIL_PITCH + Mth.sin(t * 0.06F) * 0.08F;
		this.tailTip.xRot = TAIL_TIP_PITCH + Mth.sin(t * 0.06F + 1.0F) * 0.15F;

		if (state.isSitting) {
			this.applySittingPose(state.ageScale);
		} else {
			// quadrupedal walk cycle (diagonal pairs move together)
			this.rightArm.xRot = Mth.cos(stride) * 1.1F * speed;
			this.leftArm.xRot = Mth.cos(stride + Mth.PI) * 1.1F * speed;
			this.rightLeg.xRot = Mth.cos(stride + Mth.PI) * 1.2F * speed;
			this.leftLeg.xRot = Mth.cos(stride) * 1.2F * speed;
			// gentle breathing bob of the hunched back
			this.body.xRot = BODY_PITCH + Mth.sin(t * 0.1F) * 0.015F;
		}
	}

	/** Upright sitting pose: rump on the ground, knuckles down in front, legs forward, tail behind. */
	private void applySittingPose(final float s) {
		this.body.xRot = -1.1F;
		this.body.y += 4.0F * s;
		this.body.z += 0.5F * s;
		this.head.y += 0.5F * s;
		this.head.z += 3.0F * s;
		this.rightArm.z += 1.5F * s;
		this.leftArm.z += 1.5F * s;
		this.rightArm.xRot = -0.15F;
		this.leftArm.xRot = -0.15F;
		this.rightArm.zRot = 0.08F;
		this.leftArm.zRot = -0.08F;
		this.rightLeg.y += 5.5F * s;
		this.leftLeg.y += 5.5F * s;
		this.rightLeg.z -= 2.5F * s;
		this.leftLeg.z -= 2.5F * s;
		this.rightLeg.xRot = -Mth.HALF_PI;
		this.leftLeg.xRot = -Mth.HALF_PI;
		this.rightLeg.yRot = 0.15F;
		this.leftLeg.yRot = -0.15F;
		this.tail.y += 9.0F * s;
		this.tail.z -= 1.3F * s;
		this.tail.xRot = 1.35F;
		this.tailTip.xRot = -0.2F;
	}
}
