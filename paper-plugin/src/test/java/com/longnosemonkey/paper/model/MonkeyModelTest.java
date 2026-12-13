package com.longnosemonkey.paper.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.longnosemonkey.paper.model.MonkeyModel.AnimState;
import com.longnosemonkey.paper.model.MonkeyModel.Part;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

class MonkeyModelTest {
	private static Vector3f corner(final Matrix4f m, final Part p, final boolean max) {
		float x = (max ? p.bx + p.w : p.bx) / 16.0F, y = (max ? p.by + p.h : p.by) / 16.0F, z = (max ? p.bz + p.d : p.bz) / 16.0F;
		return m.transformPosition(new Vector3f(x, y, z));
	}

	private static Matrix4f[] rest(final boolean baby, final float yaw) {
		return MonkeyModel.partMatrices(MonkeyModel.restPoses(baby), yaw, 0.0F);
	}

	@Test
	void feetTouchTheGroundAndHeadIsOnTop() {
		for (boolean baby : new boolean[] {false, true}) {
			Matrix4f[] m = rest(baby, 0.0F);
			// legs: box bottom (model +y = down) must sit on y = 0 (vanilla renders at -1.501 + 24/16)
			Vector3f leg = corner(m[Part.RIGHT_LEG.ordinal()], Part.RIGHT_LEG, true);
			assertEquals(0.0F, leg.y, 0.01F, "leg bottom baby=" + baby);
			Vector3f headTop = corner(m[Part.HEAD.ordinal()], Part.HEAD, false);
			assertTrue(headTop.y > 0.5F, "head above ground");
		}
		Vector3f adultHead = corner(rest(false, 0)[Part.HEAD.ordinal()], Part.HEAD, false);
		Vector3f babyHead = corner(rest(true, 0)[Part.HEAD.ordinal()], Part.HEAD, false);
		assertTrue(babyHead.y < adultHead.y, "baby is smaller");
	}

	@Test
	void noseFacesTheBodyYaw() {
		// yaw 0 = facing south (+z), yaw 90 = facing west (-x), like any vanilla mob
		Vector3f south = rest(false, 0.0F)[Part.NOSE_TIP.ordinal()].transformPosition(new Vector3f());
		assertTrue(south.z > 0.4F && Math.abs(south.x) < 0.01F, "nose points south: " + south);
		Vector3f west = rest(false, 90.0F)[Part.NOSE_TIP.ordinal()].transformPosition(new Vector3f());
		assertTrue(west.x < -0.4F && Math.abs(west.z) < 0.01F, "nose points west: " + west);
	}

	@Test
	void sittingLowersTheBodyAndWalkingSwingsLegs() {
		AnimState stand = new AnimState(10, 0, 0, 0, 0, false, false);
		AnimState sit = new AnimState(10, 0, 0, 0, 0, true, false);
		float standY = MonkeyModel.partMatrices(MonkeyModel.pose(stand), 0, 0)[Part.BODY.ordinal()].transformPosition(new Vector3f()).y;
		float sitY = MonkeyModel.partMatrices(MonkeyModel.pose(sit), 0, 0)[Part.BODY.ordinal()].transformPosition(new Vector3f()).y;
		assertEquals(4.0F / 16.0F, standY - sitY, 1.0E-4F);
		MonkeyModel.Pose[] walk = MonkeyModel.pose(new AnimState(10, 0, 1, 0, 0, false, false));
		assertEquals(1.1F, walk[Part.RIGHT_ARM.ordinal()].xRot, 1.0E-5F);
		assertEquals(-1.2F, walk[Part.RIGHT_LEG.ordinal()].xRot, 1.0E-5F);
		assertEquals(-Math.PI / 2, MonkeyModel.pose(sit)[Part.LEFT_LEG.ordinal()].xRot, 1.0E-5F);
	}

	@Test
	void displayMatrixCompensatesItemDisplayRotation() {
		AnimState s = new AnimState(33, 4, 0.5F, 20, -10, false, false);
		Matrix4f[] parts = MonkeyModel.partMatrices(MonkeyModel.pose(s), 37, 0);
		Matrix4f[] display = MonkeyModel.displayMatrices(s, 37, 0);
		Vector3f q = new Vector3f(0.1F, -0.2F, 0.3F);
		for (int i = 0; i < parts.length; i++) {
			// the item display renders item-space q as display * rotY(pi) * q
			Vector3f viaDisplay = new Matrix4f(display[i]).rotateY((float) Math.PI).transformPosition(new Vector3f(q));
			Vector3f expected = parts[i].transformPosition(new Vector3f(q));
			assertEquals(expected.x, viaDisplay.x, 1.0E-5F);
			assertEquals(expected.y, viaDisplay.y, 1.0E-5F);
			assertEquals(expected.z, viaDisplay.z, 1.0E-5F);
		}
	}

	@Test
	void bedrockPivotsAreAbsolute() {
		float[] tip = Part.NOSE_TIP.absolutePivot();
		assertEquals(0.0F, tip[0]);
		assertEquals(12.0F - 2.0F + 0.5F, tip[1]);
		assertEquals(-4.5F - 5.0F - 1.5F, tip[2]);
		assertTrue(Part.NOSE_TIP.inHeadGroup());
		assertTrue(!Part.TAIL_TIP.inHeadGroup());
	}
}
