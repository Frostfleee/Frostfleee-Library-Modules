package com.frostfleee.lib.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.OptionsList;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.cubemob.AbstractCubeMob;
import net.minecraft.world.entity.monster.cubemob.MagmaCube;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

/** The game and Fabric API calls that differ between 26.x versions. This copy is for 26.2 and later. */
public final class Compat {
	private Compat() {
	}

	public static Vec3 cameraPosition() {
		return Minecraft.getInstance().gameRenderer.mainCamera().position();
	}

	/** Whether the last frame drawn was seen from outside the player (third person), not from its eyes. */
	public static boolean cameraDetached() {
		return Minecraft.getInstance().gameRenderer.mainCamera().isDetached();
	}

	public static boolean isCubeMob(LivingEntity entity) {
		return entity instanceof AbstractCubeMob;
	}

	public static boolean isMagmaCube(LivingEntity entity) {
		return entity instanceof MagmaCube;
	}

	public static Block shulkerBox(DyeColor color) {
		return color == null ? Blocks.SHULKER_BOX : Blocks.DYED_SHULKER_BOX.pick(color);
	}

	public static void addWide(OptionsList list, AbstractWidget widget) {
		list.addBig(widget);
	}

	/** Block and sky light, packed the way the renderer takes them. */
	public static int packLight(int block, int sky) {
		return net.minecraft.util.LightCoordsUtil.pack(block, sky);
	}

	/** Registers a texture under a new id of this mod's and returns the id. */
	/** A texture whose pixels the mod changes (26.4 has no texture class of that kind: its pixels, and the card's copy). */
	private static final class PixelTexture {
		final com.mojang.blaze3d.platform.NativeImage pixels;
		final net.minecraft.client.renderer.texture.TextureResources resources;

		PixelTexture(String label, com.mojang.blaze3d.platform.NativeImage pixels) {
			this.pixels = pixels;
			resources = net.minecraft.client.renderer.texture.TextureResources.from2dImage(() -> label, pixels);
		}
	}

	/** The textures registered here, by id: released with their pixels. */
	private static final java.util.Map<Object, PixelTexture> TEXTURES = new java.util.HashMap<>();

	public static Object registerTexture(String namespace, String path, Object texture) {
		net.minecraft.resources.Identifier id = net.minecraft.resources.Identifier.fromNamespaceAndPath(namespace, path);
		PixelTexture pixels = (PixelTexture) texture;
		Minecraft.getInstance().getTextureManager().registerProvider(id, new net.minecraft.client.renderer.texture.ExternalTextureProvider(pixels.resources));
		TEXTURES.put(id, pixels);
		return id;
	}

	public static void releaseTexture(Object id) {
		Minecraft.getInstance().getTextureManager().release((net.minecraft.resources.Identifier) id);
		PixelTexture texture = TEXTURES.remove(id);
		if (texture != null) {
			texture.resources.close();
			texture.pixels.close();
		}
	}

	/** Opens a resource of the game's or a resource pack's, or returns null when there is none. */
	public static java.io.InputStream openResource(Object id) throws java.io.IOException {
		var resource = Minecraft.getInstance().getResourceManager().getResource((net.minecraft.resources.Identifier) id);
		return resource.isEmpty() ? null : resource.get().open();
	}

	public static void addHeader(OptionsList list, net.minecraft.network.chat.Component title, net.minecraft.client.gui.Font font) {
		list.addHeader(title);
	}

	/** Poses a model for a render state, as the renderer does before drawing it. */
	@SuppressWarnings("unchecked")
	public static void setupAnim(net.minecraft.client.model.Model model, Object state) {
		((net.minecraft.client.model.Model<Object>) model).setupAnim(state);
	}

	public static float vx(net.minecraft.client.model.geom.ModelPart.Vertex v) {
		return v.x();
	}

	public static float vy(net.minecraft.client.model.geom.ModelPart.Vertex v) {
		return v.y();
	}

	public static float vz(net.minecraft.client.model.geom.ModelPart.Vertex v) {
		return v.z();
	}

	public static float vu(net.minecraft.client.model.geom.ModelPart.Vertex v) {
		return v.u();
	}

	public static float vv(net.minecraft.client.model.geom.ModelPart.Vertex v) {
		return v.v();
	}

	public static net.minecraft.client.model.geom.ModelPart.Vertex vertex(float x, float y, float z, float u, float v) {
		return new net.minecraft.client.model.geom.ModelPart.Vertex(x, y, z, u, v);
	}

	public static void setLight(net.minecraft.client.renderer.entity.state.EntityRenderState state, int light) {
		state.lightCoords = light;
	}

	/** The body is drawn somewhere else than the entity stands: the entity's shadow is not drawn. */
	/** Whether the game draws flames on this entity (a corpse's own, see CorpseFire). */
	public static void setOnFire(net.minecraft.client.renderer.entity.state.EntityRenderState state, boolean onFire) {
		state.displayFireAnimation = onFire;
	}

	public static void hideShadow(net.minecraft.client.renderer.entity.state.EntityRenderState state) {
		state.shadowPieces.clear();
	}

	public static net.minecraft.client.renderer.entity.state.EntityRenderState extractState(net.minecraft.world.entity.Entity entity, float partialTicks) {
		return Minecraft.getInstance().getEntityRenderDispatcher().extractEntity(entity, partialTicks);
	}

	/** A texture whose pixels the mod can change. */
	public static Object newTexture(String label, com.mojang.blaze3d.platform.NativeImage image) {
		return new PixelTexture(label, image);
	}

	public static void setScreen(Screen screen) {
		Minecraft.getInstance().gui.setScreen(screen);
	}

	/** Opens the "Create New World" screen, for the self-test. */
	public static void openCreateWorld(net.minecraft.client.Minecraft minecraft) {
		net.minecraft.client.gui.screens.worldselection.CreateWorldScreen.openFresh(minecraft, () -> setScreen(new net.minecraft.client.gui.screens.TitleScreen()));
	}

	/** The screen open right now, or null. */
	public static net.minecraft.client.gui.screens.Screen screen() {
		return net.minecraft.client.Minecraft.getInstance().gui.screen();
	}

	/** The model's root part, holding every other part by name. */
	/**
	 * Where a point of the world is on the screen: x and y from -1 (left, bottom) to 1 (right, top), or null when it
	 * is behind the camera or beyond its range. For the body outline.
	 */
	public static net.minecraft.world.phys.Vec3 projectToScreen(net.minecraft.world.phys.Vec3 point) {
		// The game's projection mirrors a point behind the camera into view (a bone lying behind the player was outlined
		// in the sky): only points in front of the camera are on the screen.
		net.minecraft.client.Camera camera = Minecraft.getInstance().gameRenderer.mainCamera();
		org.joml.Vector3f relative = point.subtract(camera.position()).toVector3f();
		camera.rotation().conjugate(new org.joml.Quaternionf()).transform(relative);
		if (relative.z > -0.05F) {
			return null;
		}
		net.minecraft.world.phys.Vec3 screen = Minecraft.getInstance().gameRenderer.projectPointToScreen(point);
		return screen.z > -1.0 && screen.z < 1.0 ? screen : null;
	}

	public static net.minecraft.client.model.geom.ModelPart root(net.minecraft.client.model.Model model) {
		return model.root();
	}

	static Rest initialPose(net.minecraft.client.model.geom.ModelPart part) {
		net.minecraft.client.model.geom.PartPose p = part.getInitialPose();
		return new Rest(p.x(), p.y(), p.z(), p.xRot(), p.yRot(), p.zRot(), p.xScale(), p.yScale(), p.zScale());
	}

	static net.minecraft.client.model.geom.ModelPart.Polygon[] polygons(net.minecraft.client.model.geom.ModelPart.Cube cube) {
		return cube.polygons;
	}

	static net.minecraft.client.model.geom.ModelPart.Vertex[] vertices(net.minecraft.client.model.geom.ModelPart.Polygon polygon) {
		return polygon.vertices();
	}

	static org.joml.Vector3fc normal(net.minecraft.client.model.geom.ModelPart.Polygon polygon) {
		return polygon.normal();
	}

	static net.minecraft.client.model.geom.ModelPart.Polygon newPolygon(net.minecraft.client.model.geom.ModelPart.Vertex[] corners, org.joml.Vector3fc normal) {
		return new net.minecraft.client.model.geom.ModelPart.Polygon(corners, new org.joml.Vector3f(normal));
	}

	static int getPixel(com.mojang.blaze3d.platform.NativeImage image, int x, int y) {
		return image.getPixel(x, y);
	}

	static void setPixel(com.mojang.blaze3d.platform.NativeImage image, int x, int y, int argb) {
		image.setPixel(x, y, argb);
	}

	/** How far the renderer turns the mob over as it dies (90: onto its side, 180: onto its back). */
	@SuppressWarnings("rawtypes")
	static float flipDegrees(net.minecraft.client.renderer.entity.LivingEntityRenderer renderer, net.minecraft.world.entity.LivingEntity entity) {
		return ((com.frostfleee.lib.mixin.LivingEntityRendererAccessor) renderer).frostfleeelib$getFlipDegrees();
	}

	/** Saves a screenshot to the game's screenshots folder, for the self-test. */
	static void screenshot() {
		net.minecraft.client.Minecraft minecraft = net.minecraft.client.Minecraft.getInstance();
		net.minecraft.client.Screenshot.grab(minecraft.gameDirectory, minecraft.gameRenderer.mainRenderTarget(), message -> {
		});
	}

	private static net.minecraft.client.model.object.projectile.ArrowModel arrowModel;
	private static final net.minecraft.client.renderer.entity.state.ArrowRenderState ARROW_STATE = new net.minecraft.client.renderer.entity.state.ArrowRenderState();
	private static java.lang.reflect.Method submitModel;

	/**
	 * The collector's method for drawing a model. 26.2 takes one more argument than 26.3 and this jar serves both, so
	 * it is looked up by its shape.
	 */
	private static java.lang.reflect.Method submitModel() {
		if (submitModel == null) {
			for (java.lang.reflect.Method method : net.minecraft.client.renderer.OrderedSubmitNodeCollector.class.getMethods()) {
				Class<?>[] p = method.getParameterTypes();
				if (method.getName().equals("submitModel") && (p.length == 7 || p.length == 8) && p[3] == net.minecraft.client.renderer.rendertype.RenderType.class
						&& p[4] == int.class && p[5] == int.class && p[6] == int.class) {
					submitModel = method;
				}
			}
		}
		return submitModel;
	}

	/** Draws the arrows stuck in a mob (see StuckArrows). */
	public static void stuckArrows(net.minecraft.client.model.Model model, net.minecraft.client.renderer.entity.state.LivingEntityRenderState state, com.mojang.blaze3d.vertex.PoseStack pose,
			net.minecraft.client.renderer.SubmitNodeCollector collector) {
		int count = RagdollRenderData.arrows(state);
		if (count <= 0) {
			return;
		}
		if (arrowModel == null) {
			arrowModel = new net.minecraft.client.model.object.projectile.ArrowModel(Minecraft.getInstance().getEntityModels().bakeLayer(net.minecraft.client.model.geom.ModelLayers.ARROW));
		}
		java.lang.reflect.Method submit = submitModel();
		StuckArrows.draw(model, count, RagdollRenderData.arrowSeed(state), RagdollRenderData.arrowsOnDead(state), pose, (p, yRot, xRot) -> {
			StuckArrows.turn(p, yRot, xRot);
			var type = arrowModel.renderType(net.minecraft.client.renderer.entity.TippableArrowRenderer.NORMAL_ARROW_LOCATION);
			try {
				if (submit.getParameterCount() == 7) {
					submit.invoke(collector, arrowModel, ARROW_STATE, p, type, state.lightCoords, net.minecraft.client.renderer.texture.OverlayTexture.NO_OVERLAY, state.outlineColor);
				} else {
					submit.invoke(collector, arrowModel, ARROW_STATE, p, type, state.lightCoords, net.minecraft.client.renderer.texture.OverlayTexture.NO_OVERLAY, state.outlineColor, null);
				}
			} catch (ReflectiveOperationException e) {
				throw new IllegalStateException(e);
			}
		});
	}

	/** The alpha (0 to 255) of one pixel of an image (the colour order differs between versions; alpha is the top byte in both). */
	public static int texelAlpha(com.mojang.blaze3d.platform.NativeImage image, int x, int y) {
		return image.getPixel(x, y) >>> 24;
	}

	/**
	 * The arm swing of a push, as for a hit into the air: this player sees it, and the server is told, which shows it to
	 * everyone else. This jar serves 26.2 and 26.3. 26.2 has the game's swing(hand), which also tells the server; 26.3
	 * has no such method nor its packet: it swings with the item's swing animation and tells the server of a miss with
	 * a punch packet, as its own attack does. Names on 26.x are the game's own, so 26.2's method is found by name.
	 */
	public static void swingArm(net.minecraft.client.player.LocalPlayer player) {
		if (OLD_SWING != null) {
			try {
				OLD_SWING.invoke(player, net.minecraft.world.InteractionHand.MAIN_HAND);
			} catch (ReflectiveOperationException | RuntimeException e) {
				RagdollClient.LOGGER.debug("Could not swing the arm for a push", e);
			}
			return;
		}
		// 26.3, found by name too: the oldest-version run builds this jar against 26.2, which has none of it.
		try {
			Class<?> animation = Class.forName("net.minecraft.world.item.component.SwingAnimation");
			Object kind = net.minecraft.world.item.ItemStack.class.getMethod("getAttackAnimation").invoke(player.getMainHandItem());
			if (kind == null) {
				kind = animation.getField("DEFAULT").get(null);
			}
			net.minecraft.world.entity.LivingEntity.class.getMethod("swing", net.minecraft.world.InteractionHand.class, animation, boolean.class)
					.invoke(player, net.minecraft.world.InteractionHand.MAIN_HAND, kind, false);
			Object punch = Class.forName("net.minecraft.network.protocol.game.ServerboundPunchPacket").getField("INSTANCE").get(null);
			player.connection.send((net.minecraft.network.protocol.Packet<?>) punch);
		} catch (ReflectiveOperationException | RuntimeException e) {
			RagdollClient.LOGGER.debug("Could not swing the arm for a push", e);
		}
	}

	/** 26.2's swing(hand), or null on 26.3. */
	private static final java.lang.reflect.Method OLD_SWING = oldSwing();

	private static java.lang.reflect.Method oldSwing() {
		try {
			return net.minecraft.world.entity.LivingEntity.class.getMethod("swing", net.minecraft.world.InteractionHand.class);
		} catch (NoSuchMethodException e) {
			return null;
		}
	}

	/** The pixels of a texture from {@link #newTexture}, to change before {@link #uploadTexture}. */
	public static com.mojang.blaze3d.platform.NativeImage texturePixels(Object texture) {
		return ((PixelTexture) texture).pixels;
	}

	/** Sends a texture's changed pixels to the graphics card. */
	public static void uploadTexture(Object texture) {
		PixelTexture pixels = (PixelTexture) texture;
		pixels.pixels.writeToGpuTexture(com.mojang.blaze3d.systems.RenderSystem.getDevice().createCommandEncoder(), pixels.resources.texture());
	}

	/** A block's sounds (its sound set, from 26.4 on: data the level has). */
	public static BlockSounds blockSounds(net.minecraft.world.level.Level level, net.minecraft.world.level.block.state.BlockState state) {
		net.minecraft.world.level.block.sounds.BlockSoundSet set = state.getSounds(level);
		return new BlockSounds(set.fallSound().map(net.minecraft.core.Holder::value).orElse(null), set.breakSound().map(net.minecraft.core.Holder::value).orElse(null),
				set.volume(), set.pitch());
	}
}
