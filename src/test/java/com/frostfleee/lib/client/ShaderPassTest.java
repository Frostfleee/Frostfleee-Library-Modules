package com.frostfleee.lib.client;

import static org.junit.jupiter.api.Assertions.assertTrue;

import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

/**
 * A shader's shadow pass draws a body where the normal pass does: the sun's view recovered from the shadow pose (GitHub
 * issue 5) puts every part, seen from the sun, exactly where the normal pass puts it, even after the mob moved since the
 * last normal frame. Without a shader mod nothing reports a shadow pass.
 */
class ShaderPassTest {
	@Test
	void theSunsViewIsRecoveredFromTheShadowPose() {
		Matrix4f sun = new Matrix4f().rotateX((float) Math.toRadians(-62.0)).rotateY((float) Math.toRadians(23.0)).translate(0.31F, -0.12F, 0.07F);
		// The game's pose for a mob 3 blocks east and 5 south of the camera, turned and flipped as a renderer does.
		Matrix4f normal = new Matrix4f().translate(3.0F, -1.0F, 5.0F).rotateY((float) Math.toRadians(140.0)).scale(-1.0F, -1.0F, 1.0F).translate(0.0F, -1.501F, 0.0F);
		// Since that frame the mob fell a little and the camera walked on.
		double mx = -0.07, my = -0.2, mz = 0.11;
		Matrix4f now = new Matrix4f().translation((float) mx, (float) my, (float) mz).mul(normal);
		Matrix4f shadow = new Matrix4f(sun).mul(now);

		Matrix4f view = ShaderPass.view(shadow, normal, mx, my, mz, new Matrix4f());
		assertTrue(view.equals(sun, 1.0E-4F), "the view found is not the sun's: " + view);

		// A part the physics puts 2 blocks from the camera is drawn, seen from the sun, where the sun sees that place.
		Vector3f part = new Vector3f(1.2F, -0.8F, 2.0F);
		Vector3f drawn = view.transformPosition(new Vector3f(part));
		Vector3f expected = sun.transformPosition(new Vector3f(part));
		assertTrue(drawn.distance(expected) < 1.0E-4F, "the part is drawn " + drawn.distance(expected) + " blocks off in the shadow");
	}

	@Test
	void withoutAShaderModThereIsNoShadowPass() {
		assertTrue(!ShaderPass.shadow());
	}
}
