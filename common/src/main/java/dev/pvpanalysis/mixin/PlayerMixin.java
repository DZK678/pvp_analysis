package dev.pvpanalysis.mixin;

import dev.pvpanalysis.mc.CombatHooks;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Player.class)
abstract class PlayerMixin {
    @Unique
    private float pvpAnalysis$healthBefore;
    @Unique
    private int pvpAnalysis$armorBefore;
    @Unique
    private Item pvpAnalysis$shield;
    @Unique
    private int pvpAnalysis$ticksUsingShield;

    // Read at the start: vanilla resets the charge before the damage is dealt
    @Inject(method = "attack", at = @At("HEAD"))
    private void pvpAnalysis$swing(Entity target, CallbackInfo ci) {
        if ((Object) this instanceof ServerPlayer self) {
            CombatHooks.swingStarted(self, self.getAttackStrengthScale(0.5F));
        }
    }

    @Inject(method = "attack", at = @At("RETURN"))
    private void pvpAnalysis$swingDone(Entity target, CallbackInfo ci) {
        if ((Object) this instanceof ServerPlayer self) CombatHooks.swingFinished(self);
    }

    /** On the server this runs when a movement packet shows the player leaving the ground upwards. */
    @Inject(method = "jumpFromGround", at = @At("HEAD"))
    private void pvpAnalysis$jump(CallbackInfo ci) {
        if ((Object) this instanceof ServerPlayer self) CombatHooks.jumped(self);
    }

    @Inject(method = "actuallyHurt", at = @At("HEAD"))
    private void pvpAnalysis$beforeHurt(DamageSource source, float amount, CallbackInfo ci) {
        if ((Object) this instanceof ServerPlayer self) {
            pvpAnalysis$healthBefore = self.getHealth() + self.getAbsorptionAmount();
            pvpAnalysis$armorBefore = CombatHooks.armorDurability(self);
        }
    }

    @Inject(method = "actuallyHurt", at = @At("RETURN"))
    private void pvpAnalysis$afterHurt(DamageSource source, float amount, CallbackInfo ci) {
        if ((Object) this instanceof ServerPlayer self) {
            float lost = pvpAnalysis$healthBefore - self.getHealth() - self.getAbsorptionAmount();
            int wear = Math.max(0, pvpAnalysis$armorBefore - CombatHooks.armorDurability(self));
            CombatHooks.playerHurt(self, source, lost, wear);
        }
    }

    @Inject(method = "blockUsingShield", at = @At("HEAD"))
    private void pvpAnalysis$beforeBlock(LivingEntity attacker, CallbackInfo ci) {
        if ((Object) this instanceof ServerPlayer self) {
            pvpAnalysis$shield = self.getUseItem().getItem();
            pvpAnalysis$ticksUsingShield = self.getTicksUsingItem();
        }
    }

    @Inject(method = "blockUsingShield", at = @At("RETURN"))
    private void pvpAnalysis$afterBlock(LivingEntity attacker, CallbackInfo ci) {
        if ((Object) this instanceof ServerPlayer self) {
            // A shield on cooldown cannot block, so a cooldown here was caused by this very hit
            CombatHooks.shieldHit(self, attacker, self.getCooldowns().isOnCooldown(pvpAnalysis$shield),
                    pvpAnalysis$ticksUsingShield);
        }
    }
}
