package com.frostfleee.lib.mixin;

import com.frostfleee.lib.client.RagdollRenderData;
import com.frostfleee.lib.core.JointPose;
import com.frostfleee.lib.core.RagdollPose;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

@Mixin(EntityRenderState.class)
abstract class EntityRenderStateMixin implements RagdollRenderData.Holder {
	@Unique
	private RagdollPose frostfleeelib$pose;
	@Unique
	private JointPose frostfleeelib$joints;
	@Unique
	private Object frostfleeelib$physics;
	@Unique
	private int frostfleeelib$light = -1;
	@Unique
	private int frostfleeelib$arrows;
	@Unique
	private int frostfleeelib$arrowSeed;
	@Unique
	private boolean frostfleeelib$arrowsOnDead;
	@Unique
	private int frostfleeelib$wounds;
	@Unique
	private net.minecraft.world.entity.LivingEntity frostfleeelib$woundedEntity;

	@Override
	public net.minecraft.world.entity.LivingEntity frostfleeelib$woundedEntity() {
		return frostfleeelib$woundedEntity;
	}

	@Override
	public void frostfleeelib$setWoundedEntity(net.minecraft.world.entity.LivingEntity entity) {
		frostfleeelib$woundedEntity = entity;
	}

	@Override
	public int frostfleeelib$wounds() {
		return frostfleeelib$wounds;
	}

	@Override
	public void frostfleeelib$setWounds(int wounds) {
		frostfleeelib$wounds = wounds;
	}

	@Override
	public int frostfleeelib$arrows() {
		return frostfleeelib$arrows;
	}

	@Override
	public int frostfleeelib$arrowSeed() {
		return frostfleeelib$arrowSeed;
	}

	@Override
	public boolean frostfleeelib$arrowsOnDead() {
		return frostfleeelib$arrowsOnDead;
	}

	@Override
	public void frostfleeelib$setArrows(int count, int seed, boolean dead) {
		frostfleeelib$arrows = count;
		frostfleeelib$arrowSeed = seed;
		frostfleeelib$arrowsOnDead = dead;
	}

	@Override
	public int frostfleeelib$light() {
		return frostfleeelib$light;
	}

	@Override
	public void frostfleeelib$setLight(int light) {
		frostfleeelib$light = light;
	}

	@Override
	public RagdollPose frostfleeelib$pose() {
		return frostfleeelib$pose;
	}

	@Override
	public JointPose frostfleeelib$joints() {
		return frostfleeelib$joints;
	}

	@Override
	public void frostfleeelib$set(RagdollPose pose, JointPose joints) {
		frostfleeelib$pose = pose;
		frostfleeelib$joints = joints;
	}

	@Override
	public Object frostfleeelib$physics() {
		return frostfleeelib$physics;
	}

	@Override
	public void frostfleeelib$setPhysics(Object ragdoll) {
		frostfleeelib$physics = ragdoll;
	}
}
