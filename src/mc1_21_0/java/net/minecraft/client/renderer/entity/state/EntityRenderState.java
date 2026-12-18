package net.minecraft.client.renderer.entity.state;

import com.frostfleee.lib.client.RagdollRenderData;
import com.frostfleee.lib.core.JointPose;
import com.frostfleee.lib.core.RagdollPose;
import net.minecraft.world.entity.Entity;

/**
 * Ragdoll Deaths' own stand-in, for Minecraft 1.21 and 1.21.1 only: those versions draw an entity straight from the
 * entity, while the mod's shared code works on the render state the game has since 1.21.2. This class carries the few
 * values the mod reads and changes (filled in by RagdollStates); the mod's 1.21 hooks hand them back to the renderer.
 * The game itself never sees this class.
 */
public class EntityRenderState implements RagdollRenderData.Holder {
	public Entity entity;
	public float partialTicks;
	public double x;
	public double y;
	public double z;
	public float ageInTicks;
	/** Set by Compat.hideShadow: the entity's shadow is not drawn under its body. */
	public boolean hideShadow;
	/** Set by Compat.setOnFire: whether flames are drawn on the body (a corpse's own), or null for the entity's. */
	public Boolean onFire;

	private RagdollPose pose;
	private JointPose joints;
	private Object physics;
	private int light = -1;
	private int arrows;
	private int arrowSeed;
	private boolean arrowsOnDead;
	private int wounds;
	private net.minecraft.world.entity.LivingEntity woundedEntity;

	@Override
	public net.minecraft.world.entity.LivingEntity frostfleeelib$woundedEntity() {
		return woundedEntity;
	}

	@Override
	public void frostfleeelib$setWoundedEntity(net.minecraft.world.entity.LivingEntity entity) {
		woundedEntity = entity;
	}

	@Override
	public int frostfleeelib$wounds() {
		return wounds;
	}

	@Override
	public void frostfleeelib$setWounds(int wounds) {
		this.wounds = wounds;
	}

	@Override
	public int frostfleeelib$arrows() {
		return arrows;
	}

	@Override
	public int frostfleeelib$arrowSeed() {
		return arrowSeed;
	}

	@Override
	public boolean frostfleeelib$arrowsOnDead() {
		return arrowsOnDead;
	}

	@Override
	public void frostfleeelib$setArrows(int count, int seed, boolean dead) {
		arrows = count;
		arrowSeed = seed;
		arrowsOnDead = dead;
	}

	@Override
	public RagdollPose frostfleeelib$pose() {
		return pose;
	}

	@Override
	public JointPose frostfleeelib$joints() {
		return joints;
	}

	@Override
	public void frostfleeelib$set(RagdollPose pose, JointPose joints) {
		this.pose = pose;
		this.joints = joints;
	}

	@Override
	public Object frostfleeelib$physics() {
		return physics;
	}

	@Override
	public void frostfleeelib$setPhysics(Object ragdoll) {
		physics = ragdoll;
	}

	@Override
	public int frostfleeelib$light() {
		return light;
	}

	@Override
	public void frostfleeelib$setLight(int light) {
		this.light = light;
	}
}
