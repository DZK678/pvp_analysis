package dev.pvpanalysis.mixin;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

import java.util.Map;

@Mixin(AttributeInstance.class)
public interface AttributeInstanceAccessor {
    /** The saved modifiers: commands and effects add these, equipment never does. */
    @Accessor("permanentModifiers")
    Map<ResourceLocation, AttributeModifier> pvpAnalysis$permanentModifiers();
}
