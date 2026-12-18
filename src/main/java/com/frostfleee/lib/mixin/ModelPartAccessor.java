package com.frostfleee.lib.mixin;

import java.util.List;
import java.util.Map;
import net.minecraft.client.model.geom.ModelPart;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(ModelPart.class)
public interface ModelPartAccessor {
	@Accessor("children")
	Map<String, ModelPart> frostfleeelib$children();

	@Accessor("cubes")
	List<ModelPart.Cube> frostfleeelib$cubes();

	/** Replaces the child map, to add the two halves of a limb (see LimbSplitter). */
	@Mutable
	@Accessor("children")
	void frostfleeelib$setChildren(Map<String, ModelPart> children);

	/** Replaces the cube list, to draw a body's repeated parts from their own patch of its skin (see SkinBands). */
	@Mutable
	@Accessor("cubes")
	void frostfleeelib$setCubes(List<ModelPart.Cube> cubes);
}
