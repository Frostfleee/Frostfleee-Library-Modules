package com.frostfleee.lib.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.OptionsList;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.MagmaCube;
import net.minecraft.world.entity.monster.Slime;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

/** The game calls that differ between versions. This copy is for 1.21 and 1.21.1. */
public final class Compat {
	private Compat() {
	}

	public static Vec3 cameraPosition() {
		return Minecraft.getInstance().gameRenderer.getMainCamera().getPosition();
	}

	/** Whether the last frame drawn was seen from outside the player (third person), not from its eyes. */
	public static boolean cameraDetached() {
		return Minecraft.getInstance().gameRenderer.getMainCamera().isDetached();
	}

	public static boolean isCubeMob(LivingEntity entity) {
		return entity instanceof Slime;
	}

	public static boolean isMagmaCube(LivingEntity entity) {
		return entity instanceof MagmaCube;
	}

	public static Block shulkerBox(DyeColor color) {
		if (color == null) {
			return Blocks.SHULKER_BOX;
		}
		return switch (color) {
			case WHITE -> Blocks.WHITE_SHULKER_BOX;
			case ORANGE -> Blocks.ORANGE_SHULKER_BOX;
			case MAGENTA -> Blocks.MAGENTA_SHULKER_BOX;
			case LIGHT_BLUE -> Blocks.LIGHT_BLUE_SHULKER_BOX;
			case YELLOW -> Blocks.YELLOW_SHULKER_BOX;
			case LIME -> Blocks.LIME_SHULKER_BOX;
			case PINK -> Blocks.PINK_SHULKER_BOX;
			case GRAY -> Blocks.GRAY_SHULKER_BOX;
			case LIGHT_GRAY -> Blocks.LIGHT_GRAY_SHULKER_BOX;
			case CYAN -> Blocks.CYAN_SHULKER_BOX;
			case PURPLE -> Blocks.PURPLE_SHULKER_BOX;
			case BLUE -> Blocks.BLUE_SHULKER_BOX;
			case BROWN -> Blocks.BROWN_SHULKER_BOX;
			case GREEN -> Blocks.GREEN_SHULKER_BOX;
			case RED -> Blocks.RED_SHULKER_BOX;
			case BLACK -> Blocks.BLACK_SHULKER_BOX;
		};
	}

	/** 1.21 has no full-width widget row; a lone small entry keeps the widget's own width. */
	public static void addWide(OptionsList list, AbstractWidget widget) {
		list.addSmall(widget, null);
	}

	/** Block and sky light, packed the way the renderer takes them. */
	public static int packLight(int block, int sky) {
		return net.minecraft.client.renderer.LightTexture.pack(block, sky);
	}

	/** Registers a texture under a new id of this mod's and returns the id. */
	public static Object registerTexture(String namespace, String path, Object texture) {
		net.minecraft.resources.ResourceLocation id = net.minecraft.resources.ResourceLocation.fromNamespaceAndPath(namespace, path);
		Minecraft.getInstance().getTextureManager().register(id, (net.minecraft.client.renderer.texture.AbstractTexture) texture);
		return id;
	}

	public static void releaseTexture(Object id) {
		Minecraft.getInstance().getTextureManager().release((net.minecraft.resources.ResourceLocation) id);
	}

	/** Opens a resource of the game's or a resource pack's, or returns null when there is none. */
	public static java.io.InputStream openResource(Object id) throws java.io.IOException {
		var resource = Minecraft.getInstance().getResourceManager().getResource((net.minecraft.resources.ResourceLocation) id);
		return resource.isEmpty() ? null : resource.get().open();
	}

	/** A section title: this version's options list has no header rows, so it is a line of centred text. */
	public static void addHeader(OptionsList list, net.minecraft.network.chat.Component title, net.minecraft.client.gui.Font font) {
		net.minecraft.client.gui.components.StringWidget text = new net.minecraft.client.gui.components.StringWidget(310, 20, title, font);
		list.addSmall(text, null);
	}

	/**
	 * Poses a model for a render state, as the renderer does before drawing it. 1.21's models are posed from the entity,
	 * with the walk, age and head values the stand-in state holds.
	 */
	@SuppressWarnings({"unchecked", "rawtypes"})
	public static void setupAnim(net.minecraft.client.model.Model model, Object state) {
		if (model instanceof net.minecraft.client.model.EntityModel entityModel
				&& state instanceof net.minecraft.client.renderer.entity.state.LivingEntityRenderState s && s.entity != null) {
			entityModel.prepareMobModel(s.entity, s.walkAnimationPos, s.walkAnimationSpeed, s.partialTicks);
			entityModel.setupAnim(s.entity, s.walkAnimationPos, s.walkAnimationSpeed, s.ageInTicks, s.yRot, s.xRot);
		}
	}

	public static float vx(net.minecraft.client.model.geom.ModelPart.Vertex v) {
		return v.pos.x();
	}

	public static float vy(net.minecraft.client.model.geom.ModelPart.Vertex v) {
		return v.pos.y();
	}

	public static float vz(net.minecraft.client.model.geom.ModelPart.Vertex v) {
		return v.pos.z();
	}

	public static float vu(net.minecraft.client.model.geom.ModelPart.Vertex v) {
		return v.u;
	}

	public static float vv(net.minecraft.client.model.geom.ModelPart.Vertex v) {
		return v.v;
	}

	public static net.minecraft.client.model.geom.ModelPart.Vertex vertex(float x, float y, float z, float u, float v) {
		return new net.minecraft.client.model.geom.ModelPart.Vertex(x, y, z, u, v);
	}

	/** The state has no light of its own here; the renderer takes the body's light from the ragdoll data instead. */
	public static void setLight(net.minecraft.client.renderer.entity.state.EntityRenderState state, int light) {
		RagdollRenderData.setLight(state, light);
	}

	/** The shadow is skipped for ragdoll bodies where it is drawn (EntityRenderDispatcherMixin). */
	/** Whether the game draws flames on this entity (a corpse's own, see CorpseFire). */
	public static void setOnFire(net.minecraft.client.renderer.entity.state.EntityRenderState state, boolean onFire) {
		state.onFire = onFire;
	}

	public static void hideShadow(net.minecraft.client.renderer.entity.state.EntityRenderState state) {
		state.hideShadow = true;
	}

	public static net.minecraft.client.renderer.entity.state.EntityRenderState extractState(net.minecraft.world.entity.Entity entity, float partialTicks) {
		return RagdollStates.stateFor(entity, partialTicks);
	}

	/** A texture whose pixels the mod can change. */
	public static Object newTexture(String label, com.mojang.blaze3d.platform.NativeImage image) {
		return new net.minecraft.client.renderer.texture.DynamicTexture(image);
	}

	public static void setScreen(Screen screen) {
		Minecraft.getInstance().setScreen(screen);
	}

	/** Opens the "Create New World" screen, for the self-test. */
	public static void openCreateWorld(net.minecraft.client.Minecraft minecraft) {
		net.minecraft.client.gui.screens.worldselection.CreateWorldScreen.openFresh(minecraft, screen());
	}

	/** The screen open right now, or null. */
	public static net.minecraft.client.gui.screens.Screen screen() {
		return net.minecraft.client.Minecraft.getInstance().screen;
	}

	/** The model's root part, holding every other part by name. */
	/**
	 * Where a point of the world is on the screen: x and y from -1 (left, bottom) to 1 (right, top), or null when it
	 * is behind the camera. For the body outline. This version has no projection of its own to ask, so it is the
	 * game's: its field of view and projection, turned the way the camera looks.
	 */
	public static net.minecraft.world.phys.Vec3 projectToScreen(net.minecraft.world.phys.Vec3 point) {
		Minecraft minecraft = Minecraft.getInstance();
		net.minecraft.client.Camera camera = minecraft.gameRenderer.getMainCamera();
		float partial = minecraft.getTimer().getGameTimeDeltaPartialTick(true);
		double fov = ((com.frostfleee.lib.mixin.GameRendererFovInvoker) minecraft.gameRenderer).frostfleeelib$getFov(camera, partial, true);
		org.joml.Matrix4f projection = minecraft.gameRenderer.getProjectionMatrix(fov);
		net.minecraft.world.phys.Vec3 eye = camera.getPosition();
		org.joml.Vector3f relative = new org.joml.Vector3f((float) (point.x - eye.x), (float) (point.y - eye.y), (float) (point.z - eye.z));
		camera.rotation().conjugate(new org.joml.Quaternionf()).transform(relative);
		org.joml.Vector4f clip = projection.transform(new org.joml.Vector4f(relative, 1.0F));
		if (clip.w < 0.01F) {
			return null;
		}
		return new net.minecraft.world.phys.Vec3(clip.x / clip.w, clip.y / clip.w, clip.z / clip.w);
	}

	public static net.minecraft.client.model.geom.ModelPart root(net.minecraft.client.model.Model model) {
		return ModelRoots.of(model);
	}

	static Rest initialPose(net.minecraft.client.model.geom.ModelPart part) {
		net.minecraft.client.model.geom.PartPose p = part.getInitialPose();
		return new Rest(p.x, p.y, p.z, p.xRot, p.yRot, p.zRot, 1.0F, 1.0F, 1.0F);
	}

	/** The faces of a cube; private in 1.21. The array is the cube's own, so a face can be swapped in it. */
	static net.minecraft.client.model.geom.ModelPart.Polygon[] polygons(net.minecraft.client.model.geom.ModelPart.Cube cube) {
		return ((com.frostfleee.lib.mixin.CubeAccessor) (Object) cube).frostfleeelib$polygons();
	}

	static net.minecraft.client.model.geom.ModelPart.Vertex[] vertices(net.minecraft.client.model.geom.ModelPart.Polygon polygon) {
		return polygon.vertices;
	}

	static org.joml.Vector3fc normal(net.minecraft.client.model.geom.ModelPart.Polygon polygon) {
		return polygon.normal;
	}

	/**
	 * A face with these corners, keeping their texture coordinates. 1.21's face always sets its corners' texture
	 * coordinates from a rectangle, so the rectangle is read back from the corners (they are its corners); the face
	 * points along the axis nearest its normal.
	 */
	static net.minecraft.client.model.geom.ModelPart.Polygon newPolygon(net.minecraft.client.model.geom.ModelPart.Vertex[] corners, org.joml.Vector3fc normal) {
		float u2 = corners[0].u, v1 = corners[0].v, u1 = corners[1].u, v2 = corners[2].v;
		return new net.minecraft.client.model.geom.ModelPart.Polygon(corners, u1, v1, u2, v2, 1.0F, 1.0F, false,
				net.minecraft.core.Direction.getNearest(normal.x(), normal.y(), normal.z()));
	}

	/** A pixel as ARGB; 1.21 keeps images as ABGR. */
	static int getPixel(com.mojang.blaze3d.platform.NativeImage image, int x, int y) {
		int abgr = image.getPixelRGBA(x, y);
		return abgr & 0xFF00FF00 | (abgr & 0xFF) << 16 | abgr >> 16 & 0xFF;
	}

	static void setPixel(com.mojang.blaze3d.platform.NativeImage image, int x, int y, int argb) {
		image.setPixelRGBA(x, y, argb & 0xFF00FF00 | (argb & 0xFF) << 16 | argb >> 16 & 0xFF);
	}

	/** How far the renderer turns the mob over as it dies (90: onto its side, 180: onto its back). */
	@SuppressWarnings("rawtypes")
	static float flipDegrees(net.minecraft.client.renderer.entity.LivingEntityRenderer renderer, net.minecraft.world.entity.LivingEntity entity) {
		return ((com.frostfleee.lib.mixin.LivingEntityRendererFlipAccessor) renderer).frostfleeelib$getFlipDegrees(entity);
	}

	/** Saves a screenshot to the game's screenshots folder, for the self-test. */
	static void screenshot() {
		net.minecraft.client.Minecraft minecraft = net.minecraft.client.Minecraft.getInstance();
		net.minecraft.client.Screenshot.grab(minecraft.gameDirectory, minecraft.getMainRenderTarget(), message -> {
		});
	}

	/** Draws the arrows stuck in a mob (see StuckArrows). This version draws an arrow as a small entity of its own. */
	public static void stuckArrows(net.minecraft.client.model.Model model, LivingEntity entity, com.mojang.blaze3d.vertex.PoseStack pose,
			net.minecraft.client.renderer.MultiBufferSource buffers, int light, float partialTicks) {
		int count = StuckArrows.shownOn(entity);
		if (count <= 0) {
			return;
		}
		var dispatcher = Minecraft.getInstance().getEntityRenderDispatcher();
		// Drawing the arrow passes through the hook that keeps the state of the mob being drawn.
		var state = RagdollStates.current;
		StuckArrows.draw(model, count, entity.getId(), entity.isDeadOrDying(), pose, (p, yRot, xRot) -> {
			var arrow = new net.minecraft.world.entity.projectile.Arrow(entity.level(), entity.getX(), entity.getY(), entity.getZ(),
					net.minecraft.world.item.ItemStack.EMPTY, null);
			arrow.setYRot(yRot);
			arrow.setXRot(xRot);
			arrow.yRotO = yRot;
			arrow.xRotO = xRot;
			dispatcher.render(arrow, 0.0, 0.0, 0.0, 0.0F, partialTicks, p, buffers, light);
		});
		RagdollStates.current = state;
	}

	/** The alpha (0 to 255) of one pixel of an image (the colour order differs between versions; alpha is the top byte in both). */
	public static int texelAlpha(com.mojang.blaze3d.platform.NativeImage image, int x, int y) {
		return image.getPixelRGBA(x, y) >>> 24;
	}

	/** The arm swing of a push, as for a hit into the air: this player sees it, and the game tells the server, which shows it to everyone else. */
	public static void swingArm(net.minecraft.client.player.LocalPlayer player) {
		player.swing(net.minecraft.world.InteractionHand.MAIN_HAND);
	}

	/** The pixels of a texture from {@link #newTexture}, to change before {@link #uploadTexture}. */
	public static com.mojang.blaze3d.platform.NativeImage texturePixels(Object texture) {
		return ((net.minecraft.client.renderer.texture.DynamicTexture) texture).getPixels();
	}

	/** Sends a texture's changed pixels to the graphics card. */
	public static void uploadTexture(Object texture) {
		((net.minecraft.client.renderer.texture.DynamicTexture) texture).upload();
	}

	/** A block's sounds (its sound type, on this version). */
	public static BlockSounds blockSounds(net.minecraft.world.level.Level level, net.minecraft.world.level.block.state.BlockState state) {
		net.minecraft.world.level.block.SoundType type = state.getSoundType();
		return new BlockSounds(type.getFallSound(), type.getBreakSound(), type.getVolume(), type.getPitch());
	}
}
