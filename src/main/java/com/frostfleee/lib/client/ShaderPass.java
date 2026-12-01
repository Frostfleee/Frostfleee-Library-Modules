package com.frostfleee.lib.client;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;

/**
 * Whether a shader mod (Iris, or Oculus, which keeps Iris's API) is drawing its shadow pass right now. That pass draws
 * every mob a second time, before the normal pass, with a pose stack that looks from the sun: its matrices are not the
 * camera-relative world the bodies are built and posed in.
 */
public final class ShaderPass {
	private static final MethodHandle SHADOW = find();
	private static boolean failed;

	private ShaderPass() {
	}

	private static MethodHandle find() {
		try {
			Class<?> api = Class.forName("net.irisshaders.iris.api.v0.IrisApi");
			Object instance = api.getMethod("getInstance").invoke(null);
			return MethodHandles.publicLookup().findVirtual(api, "isRenderingShadowPass", MethodType.methodType(boolean.class)).bindTo(instance);
		} catch (ReflectiveOperationException | LinkageError | RuntimeException e) {
			return null;
		}
	}

	/** True while the shader mod draws its shadow pass; false without a shader mod. */
	public static boolean shadow() {
		if (SHADOW == null || failed) {
			return false;
		}
		try {
			return (boolean) SHADOW.invokeExact();
		} catch (Throwable e) {
			failed = true;
			RagdollClient.LOGGER.warn("Could not ask the shader mod whether it draws shadows; bodies may cast wrong shadows", e);
			return false;
		}
	}

	/**
	 * The shadow pass's view: its pose is view · game pose, and the game pose now is the last normal one moved by how far
	 * the mob has since moved against the camera, so view = shadow pose · (move · normal pose)⁻¹.
	 *
	 * @param shadowPose the pose the shadow pass draws the mob's own model with
	 * @param normalPose the pose the last normal pass drew it with
	 * @return {@code out}
	 */
	public static org.joml.Matrix4f view(org.joml.Matrix4f shadowPose, org.joml.Matrix4f normalPose, double moveX, double moveY, double moveZ,
			org.joml.Matrix4f out) {
		out.translation((float) moveX, (float) moveY, (float) moveZ).mul(normalPose).invertAffine();
		return shadowPose.mul(out, out);
	}
}
