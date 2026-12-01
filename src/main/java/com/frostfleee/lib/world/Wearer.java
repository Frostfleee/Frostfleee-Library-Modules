package com.frostfleee.lib.world;

import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.item.Items;

/** What a mob that becomes a body is wearing, and its size, for building the body (on the client and the server). */
public final class Wearer {
	private Wearer() {
	}

	/** Whether it has an elytra on: the body then gets a part for the wings (see Wings). */
	public static boolean wearsElytra(LivingEntity entity) {
		return entity.getItemBySlot(EquipmentSlot.CHEST).is(Items.ELYTRA);
	}

	/** Its width standing: a dying player or mannequin has a box of only 0.2 blocks. */
	public static double standingWidth(LivingEntity entity) {
		return entity.getDimensions(Pose.STANDING).width();
	}

	/** Its height standing: a dying player or mannequin has a box of only 0.2 blocks. */
	public static double standingHeight(LivingEntity entity) {
		return entity.getDimensions(Pose.STANDING).height();
	}
}
