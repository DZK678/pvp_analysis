package dev.pvpanalysis.mixin;

import dev.pvpanalysis.mc.CombatHooks;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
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
        pvpAnalysis$shield = ((Player) (Object) this).getUseItem().getItem();
    }

    @Inject(method = "blockUsingShield", at = @At("RETURN"))
    private void pvpAnalysis$afterBlock(LivingEntity attacker, CallbackInfo ci) {
        if ((Object) this instanceof ServerPlayer self) {
            // A shield on cooldown cannot block, so a cooldown here was caused by this very hit
            CombatHooks.shieldHit(self, attacker, self.getCooldowns().isOnCooldown(pvpAnalysis$shield));
        }
    }
}
