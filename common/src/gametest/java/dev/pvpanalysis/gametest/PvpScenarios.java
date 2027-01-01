package dev.pvpanalysis.gametest;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.authlib.GameProfile;
import dev.pvpanalysis.core.PvpAnalysis;
import dev.pvpanalysis.core.combat.CombatSessionManager;
import dev.pvpanalysis.core.model.CombatKit;
import dev.pvpanalysis.core.model.DamageBucket;
import dev.pvpanalysis.core.model.DeathCause;
import dev.pvpanalysis.core.model.DisconnectReason;
import dev.pvpanalysis.core.model.DisconnectStatus;
import dev.pvpanalysis.core.model.EndReason;
import dev.pvpanalysis.core.model.FightRecord;
import dev.pvpanalysis.core.model.FightSample;
import dev.pvpanalysis.core.model.Outcome;
import dev.pvpanalysis.core.model.PlayerProfile;
import dev.pvpanalysis.mc.CombatHooks;
import dev.pvpanalysis.mc.menu.DossierChestLayout;
import dev.pvpanalysis.mc.menu.PvpChestMenu;
import dev.pvpanalysis.network.DossierNetwork;
import io.netty.channel.embedded.EmbeddedChannel;
import io.netty.handler.timeout.ReadTimeoutException;
import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import net.minecraft.commands.CommandSource;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.common.ClientboundPingPacket;
import net.minecraft.network.protocol.common.ServerboundPongPacket;
import net.minecraft.network.protocol.game.ClientboundContainerSetSlotPacket;
import net.minecraft.network.protocol.game.ClientboundPlayerPositionPacket;
import net.minecraft.network.protocol.game.ClientboundSetEntityMotionPacket;
import net.minecraft.network.protocol.game.ClientboundSystemChatPacket;
import net.minecraft.network.protocol.game.ServerboundAcceptTeleportationPacket;
import net.minecraft.network.protocol.game.ServerboundContainerClickPacket;
import net.minecraft.network.protocol.game.ServerboundInteractPacket;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerCommandPacket;
import net.minecraft.network.protocol.game.ServerboundSetCarriedItemPacket;
import net.minecraft.network.protocol.game.ServerboundSwingPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemOnPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.entity.EntityType;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.Container;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.EquipmentSlotGroup;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.entity.projectile.Arrow;
import net.minecraft.world.entity.projectile.ThrownEnderpearl;
import net.minecraft.world.entity.projectile.ThrownPotion;
import net.minecraft.world.entity.vehicle.MinecartTNT;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.alchemy.Potion;
import net.minecraft.world.item.alchemy.PotionContents;
import net.minecraft.world.item.alchemy.Potions;
import net.minecraft.world.item.component.ItemAttributeModifiers;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RespawnAnchorBlock;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** End-to-end fights between fake connected players on a real server; proves that every mixin fires. */
public final class PvpScenarios {
    public static final int TIMEOUT = 400;
    /** Longer than the 60 tick spawn protection. */
    private static final int READY = 70;
    /** How far a jump lifts a player in its first tick. */
    private static final double JUMP = 0.42F;
    private record Link(Connection connection, EmbeddedChannel channel) {
    }

    private static final AtomicInteger NAMES = new AtomicInteger();
    private static final Map<ServerPlayer, Link> LINKS = new WeakHashMap<>();

    private PvpScenarios() {
    }

    public static void duel(GameTestHelper h) {
        ServerPlayer a = join(h, 3.5, 4.5);
        ServerPlayer b = join(h, 5.5, 4.5);
        a.getInventory().setItem(0, new ItemStack(Items.NETHERITE_AXE));
        a.getInventory().setItem(1, new ItemStack(Items.MACE));
        a.getInventory().setItem(2, new ItemStack(Items.GOLDEN_APPLE));
        a.getInventory().setItem(3, new ItemStack(Items.WIND_CHARGE, 4));
        b.getInventory().setItem(0, new ItemStack(Items.SHIELD));
        b.getInventory().setItem(5, new ItemStack(Items.ENCHANTED_GOLDEN_APPLE));
        b.setItemSlot(EquipmentSlot.OFFHAND, new ItemStack(Items.TOTEM_OF_UNDYING));
        b.setItemSlot(EquipmentSlot.CHEST, new ItemStack(Items.NETHERITE_CHESTPLATE));

        h.runAtTickTime(READY, () -> {
            face(a, b);
            face(b, a);
            select(a, 0);
            b.startUsingItem(InteractionHand.MAIN_HAND);
        });
        h.runAtTickTime(READY + 10, () -> {
            h.assertTrue(b.isBlocking(), "b should be blocking");
            a.attack(b);
            h.assertTrue(b.getCooldowns().isOnCooldown(Items.SHIELD), "axe should disable the shield");
            select(a, 1);
        });
        // 25 ticks later: full strength falling mace smash into the open shield
        h.runAtTickTime(READY + 35, () -> {
            smash(a, b);
            h.assertTrue(b.isAlive() && b.getOffhandItem().isEmpty(), "totem should have popped");
            select(a, 3);
            a.gameMode.useItem(a, a.level(), a.getMainHandItem(), InteractionHand.MAIN_HAND);
            select(a, 2);
            a.startUsingItem(InteractionHand.MAIN_HAND);
            Arrow arrow = new Arrow(a.level(), a, new ItemStack(Items.ARROW), new ItemStack(Items.BOW));
            arrow.setPos(a.getX(), a.getY() + 3, a.getZ());
            a.level().addFreshEntity(arrow);
        });
        h.runAtTickTime(READY + 80, () -> {
            h.assertTrue(a.getInventory().getItem(2).isEmpty(), "apple should be eaten");
            select(a, 1);
        });
        h.runAtTickTime(READY + 120, () -> {
            face(a, b);
            b.removeAllEffects();
            b.setAbsorptionAmount(0);
            smash(a, b);
            h.assertTrue(b.isDeadOrDying(), "b should be dead");
        });
        h.runAtTickTime(READY + 125, () -> {
            FightRecord f = lastFight(b);
            FightRecord.Participant pa = f.participant(a.getUUID());
            FightRecord.Participant pb = f.participant(b.getUUID());
            h.assertTrue(f.valid, "fight should be valid");
            equal(h, "outcome a", Outcome.WIN, pa.outcome);
            equal(h, "outcome b", Outcome.LOSS, pb.outcome);
            equal(h, "shields disabled", 1, pa.shieldsDisabled);
            equal(h, "stun slam", 1, pa.techniques.get("stun_slam"));
            // Second smash lands 85 ticks after the wind charge, outside the 60 tick window
            equal(h, "wind charge mace", null, pa.techniques.get("wind_charge_mace"));
            equal(h, "melee hits", 2, pa.meleeHits);
            // The first smash came before the mace recharged; the killing blow was a crit
            equal(h, "crits", 1, pa.crits);
            equal(h, "apples", 1, pa.consumables.get("minecraft:golden_apple"));
            equal(h, "wind charges", 1, pa.consumables.get("minecraft:wind_charge"));
            equal(h, "shots", 1, pa.rangedShots);
            equal(h, "totems", 1, pb.totemsPopped);
            h.assertTrue(pb.armorWear > 0, "armour wear should be tracked");
            h.assertTrue(pb.lostLoot.stream().anyMatch(i -> i.id.equals("minecraft:enchanted_golden_apple")),
                    "lost loot should be scanned before dropping");
            h.assertTrue(pb.gear.stream().anyMatch(i -> "chest".equals(i.slot())), "gear snapshot");
            h.assertTrue(pa.eloAfter > pa.eloBefore && pb.eloAfter < pb.eloBefore, "elo should move");
            commands(h, a);
            quit(a);
            quit(b);
            h.succeed();
        });
    }

    public static void anchorAndCombatLog(GameTestHelper h) {
        ServerPlayer a = join(h, 1.5, 1.5);
        ServerPlayer b = join(h, 7.5, 7.5);
        ServerPlayer c = join(h, 2.5, 7.5);
        b.getInventory().setItem(8, new ItemStack(Items.ELYTRA));
        c.getInventory().setItem(8, new ItemStack(Items.ELYTRA));
        c.setGameMode(GameType.CREATIVE); // out of the blast, and proves that creative players are ignored
        for (ServerPlayer p : List.of(a, b, c)) {
            p.addEffect(new MobEffectInstance(MobEffects.DAMAGE_RESISTANCE, 1000, 3));
        }

        h.runAtTickTime(READY, () -> {
            select(b, 3); // not AFK
            BlockPos anchor = h.absolutePos(new BlockPos(6, 2, 6));
            h.getLevel().setBlockAndUpdate(anchor,
                    Blocks.RESPAWN_ANCHOR.defaultBlockState().setValue(RespawnAnchorBlock.CHARGE, 1));
            a.gameMode.useItemOn(a, a.level(), ItemStack.EMPTY, InteractionHand.MAIN_HAND,
                    new BlockHitResult(Vec3.atCenterOf(anchor), Direction.UP, anchor, false));
            h.assertTrue(b.getHealth() < b.getMaxHealth(), "anchor should hurt b");
            h.assertTrue(CombatHooks.core().sessions.isInCombat(b.getUUID()), "anchor should start a fight");

            // Default: quitting costs the fight but not the items
            set(h, "combatLogMinDamage", "0");
            quit(b);
            set(h, "combatLogMinDamage", "8.0");
            h.assertFalse(b.isDeadOrDying(), "b must not be killed by default");
        });
        h.runAtTickTime(READY + 20, () -> {
            FightRecord.Participant pb = lastFight(b).participant(b.getUUID());
            h.assertTrue(pb.combatLogged, "combat log recorded");
            equal(h, "end reason", EndReason.COMBAT_LOG, lastFight(b).endReason);
            equal(h, "not killed", null, pb.deathCause);
            h.assertTrue(lastFight(b).participant(a.getUUID()).damageByKind.get("anchor") > 0, "anchor damage");
            equal(h, "reason", DisconnectReason.MANUAL, pb.disconnectReason);
            equal(h, "outcome", Outcome.LOSS, pb.outcome);
            equal(h, "anchor burst", 1, lastFight(b).participant(a.getUUID()).techniques.get("anchor_burst"));
            equal(h, "no loot lost", 0.0, pb.lostLootValue);
            h.assertFalse(pb.skillCounted, "combat log must cost Elo only");
            h.assertTrue(pb.eloAfter < pb.eloBefore, "combat log should cost Elo");

            set(h, "killOnCombatLog", "true");
            select(c, 3);
            a.attack(c);
            h.assertFalse(CombatHooks.core().sessions.isInCombat(c.getUUID()), "creative players are ignored");
            c.setGameMode(GameType.SURVIVAL);
            a.attack(c);
            h.assertTrue(CombatHooks.core().sessions.isInCombat(c.getUUID()), "c should be in combat");
            exchange(a, c); // resets hurt immunity: the blast may have set a on fire
            quit(c);
            set(h, "killOnCombatLog", "false");
            h.assertTrue(c.isDeadOrDying(), "c should be killed");
        });
        h.runAtTickTime(READY + 25, () -> {
            FightRecord.Participant pc = lastFight(c).participant(c.getUUID());
            h.assertTrue(pc.combatLogged, "combat log recorded");
            equal(h, "kills are not doubled", 1, lastFight(c).participant(a.getUUID()).kills);
            h.assertTrue(pc.lostLootValue >= 400, "elytra should be lost");
            quit(a);
            h.succeed();
        });
    }

    /** Lost connections, kicks and accidental hits. Changes the config for many ticks, so it needs its own batch. */
    public static void disconnects(GameTestHelper h) {
        ServerPlayer a = join(h, 4.5, 4.5);
        ServerPlayer b = join(h, 6.5, 4.5);
        ServerPlayer c = join(h, 4.5, 6.5);
        ServerPlayer d = join(h, 2.5, 4.5);
        c.getInventory().setItem(8, new ItemStack(Items.ELYTRA));
        CombatSessionManager sessions = CombatHooks.core().sessions;

        h.runAtTickTime(READY, () -> {
            a.attack(d);
            quit(d);
            exchange(a, b);
            timeOut(b);
            h.assertTrue(b.isRemoved() && !b.isDeadOrDying(), "b should be offline and alive");
            h.assertTrue(sessions.isAwaitingReturn(b.getUUID()), "b should have time to come back");
        });
        h.runAtTickTime(READY + 10, () -> {
            h.assertTrue(sessions.isAwaitingReturn(b.getUUID()), "still waiting for b");
            ServerPlayer back = connect(h, b.getGameProfile(), 6.5, 4.5);
            h.assertFalse(sessions.isAwaitingReturn(b.getUUID()), "b came back");
            h.assertTrue(sessions.isInCombat(b.getUUID()), "the fight goes on");
            h.assertTrue(back.isAlive(), "b must not be killed");
            set(h, "combatTimeoutSeconds", "1");
        });
        h.runAtTickTime(READY + 40, () -> {
            set(h, "combatTimeoutSeconds", "25");
            FightRecord.Participant pb = lastFight(b).participant(b.getUUID());
            equal(h, "reason", DisconnectReason.TIMEOUT, pb.disconnectReason);
            equal(h, "status", DisconnectStatus.TIMEOUT_RECOVERED, pb.disconnectStatus);
            h.assertFalse(pb.combatLogged, "recovered timeout is not a combat log");
            equal(h, "elo", pb.eloBefore, pb.eloAfter);

            FightRecord.Participant pd = lastFight(d).participant(d.getUUID());
            equal(h, "reason after one hit", DisconnectReason.MANUAL, pd.disconnectReason);
            equal(h, "status after one hit", DisconnectStatus.NOT_PENALIZED, pd.disconnectStatus);
        });
        h.runAtTickTime(READY + 90, () -> { // after the spawn protection of the returned player
            ServerPlayer back = online(h, b);
            exchange(a, back);
            h.assertTrue(sessions.isInCombat(b.getUUID()), "b should fight again");
            set(h, "killOnCombatLog", "true");
            back.connection.disconnect(Component.literal("Bye"));
            settle(back);
            h.assertTrue(back.isRemoved() && !back.isDeadOrDying(), "kicked player must not be killed");
        });
        h.runAtTickTime(READY + 95, () -> {
            FightRecord.Participant pb = lastFight(b).participant(b.getUUID());
            equal(h, "reason", DisconnectReason.KICK, pb.disconnectReason);
            equal(h, "status", DisconnectStatus.NOT_PENALIZED, pb.disconnectStatus);

            set(h, "combatLogGraceSeconds", "2");
            exchange(a, c);
            timeOut(c);
            h.assertFalse(c.isDeadOrDying(), "c should not be killed at once");
        });
        h.runAtTickTime(READY + 125, () -> h.assertFalse(c.isDeadOrDying(), "c still has time"));
        h.runAtTickTime(READY + 145, () -> {
            set(h, "killOnCombatLog", "false");
            set(h, "combatLogGraceSeconds", "45");
            FightRecord.Participant pc = lastFight(c).participant(c.getUUID());
            h.assertTrue(pc.combatLogged, "not coming back is a combat log");
            equal(h, "reason", DisconnectReason.TIMEOUT, pc.disconnectReason);
            equal(h, "status", DisconnectStatus.COMBAT_LOG, pc.disconnectStatus);
            h.assertTrue(pc.eloAfter < pc.eloBefore, "combat log should cost Elo");
            h.assertTrue(pc.lostLootValue >= 400, "elytra should be lost");
            h.assertItemEntityCountIs(Items.ELYTRA, new BlockPos(4, 2, 6), 6, 1);

            ServerPlayer back = connect(h, c.getGameProfile(), 4.5, 6.5);
            h.assertTrue(back.isDeadOrDying(), "c should log in dead");
            h.assertTrue(back.getInventory().isEmpty(), "loot must not be duplicated");
            quit(back);
            quit(a);
            h.succeed();
        });
    }

    /** Mace and elytra air play, shield parries, jump-resets, attack charge, cobwebs and a spear (via config). */
    public static void modernMelee(GameTestHelper h) {
        ServerPlayer a = join(h, 3.5, 4.5);
        ServerPlayer b = join(h, 5.5, 4.5);
        a.getInventory().setItem(0, new ItemStack(Items.NETHERITE_SWORD));
        a.getInventory().setItem(1, new ItemStack(Items.STICK));
        a.getInventory().setItem(2, new ItemStack(Items.MACE));
        a.getInventory().setItem(3, new ItemStack(Items.COBWEB, 2));
        a.setItemSlot(EquipmentSlot.CHEST, new ItemStack(Items.ELYTRA));
        b.getInventory().setItem(0, new ItemStack(Items.SHIELD));
        b.addEffect(new MobEffectInstance(MobEffects.DAMAGE_RESISTANCE, 1000, 3));
        String spears = CombatHooks.core().config.display("spearItemPatterns");

        h.runAtTickTime(READY, () -> {
            set(h, "spearItemPatterns", spears + ",minecraft:stick"); // a stand-in for a backported spear
            face(a, b);
            face(b, a);
            select(a, 2);
            b.startUsingItem(InteractionHand.MAIN_HAND);
        });
        h.runAtTickTime(READY + 7, () -> {
            h.assertTrue(b.isBlocking(), "b should be blocking");
            smash(a, b); // blocked a moment after raising the shield: parry + mace block, before any damage
            h.assertTrue(b.getHealth() == b.getMaxHealth(), "the shield should stop the smash");
        });
        h.runAtTickTime(READY + 20, () -> {
            b.stopUsingItem();
            select(a, 0);
        });
        h.runAtTickTime(READY + 40, () -> {
            b.invulnerableTime = 0;
            a.attack(b); // full charge, starts the fight
        });
        h.runAtTickTime(READY + 42, () -> {
            leaveGround(b, JUMP); // two ticks after the hit: jump-reset
            land(b, JUMP);
            b.invulnerableTime = 0;
            a.attack(b); // spam click
        });
        h.runAtTickTime(READY + 50, () -> {
            select(a, 3);
            placeWeb(h, a, new BlockPos(5, 2, 5)); // next to b: catches nobody
            placeWeb(h, a, new BlockPos(5, 2, 4)); // b stands in it until the end of the fight
        });
        h.runAtTickTime(READY + 55, () -> {
            Vec3 far = h.absoluteVec(new Vec3(1.5, 2, 4.5));
            a.teleportTo(far.x, far.y, far.z);
            face(a, b);
            select(a, 1);
            b.invulnerableTime = 0;
            a.attack(b); // 3.7 blocks away: spear jab
        });
        h.runAtTickTime(READY + 60, () -> {
            heal(b);
            select(a, 2);
            smash(a, b); // mace right after the spear: spear-mace combo
        });
        // Smashes 6 ticks apart: smash() lifts the player off the ground, which the server notices a tick or two later
        h.runAtTickTime(READY + 66, () -> {
            heal(b);
            a.startFallFlying();
            smash(a, b); // diving out of a glide
            a.stopFallFlying();
        });
        h.runAtTickTime(READY + 72, () -> {
            heal(b);
            smash(a, b);
            smash(a, b); // no ground in between: Wind Burst chain
            ThrownEnderpearl pearl = new ThrownEnderpearl(a.level(), a);
            Vec3 at = h.absoluteVec(new Vec3(2.5, 2.6, 2.5));
            pearl.setPos(at.x, at.y, at.z);
            pearl.setDeltaMovement(0, -1, 0);
            a.level().addFreshEntity(pearl);
        });
        h.runAtTickTime(READY + 88, () -> {
            h.assertTrue(a.getZ() < h.absoluteVec(new Vec3(0, 0, 3.5)).z, "the pearl should have teleported a");
            heal(b);
            b.invulnerableTime = 0;
            a.attack(b); // mace soon after the pearl landed
        });
        h.runAtTickTime(READY + 90, () -> fallOutOfWorld(b));
        h.runAtTickTime(READY + 92, () -> {
            set(h, "spearItemPatterns", spears);
            FightRecord.Participant pa = lastFight(b).participant(a.getUUID());
            FightRecord.Participant pb = lastFight(b).participant(b.getUUID());
            equal(h, "outcome", Outcome.WIN, pa.outcome);
            equal(h, "shield blocks", 1, pb.shieldBlocks);
            equal(h, "shield parry", 1, pb.techniques.get("shield_parry"));
            equal(h, "mace block", 1, pb.techniques.get("mace_block"));
            equal(h, "jump reset", 1, pb.jumpResets);
            h.assertTrue(pa.avgAttackCharge != null && pa.avgAttackCharge > 0.05 && pa.avgAttackCharge < 0.9,
                    "attack charge should mix full and spammed swings: " + pa.avgAttackCharge);
            equal(h, "cobweb", 1, pa.techniques.get("cobweb_trap"));
            equal(h, "spear hits", 1, pa.spearHits);
            equal(h, "spear jab", 1, pa.techniques.get("spear_jab"));
            equal(h, "spear-mace combo", 1, pa.techniques.get("spear_mace_combo"));
            equal(h, "elytra mace", 1, pa.techniques.get("elytra_mace"));
            equal(h, "wind burst chain", 1, pa.techniques.get("wind_burst_chain"));
            equal(h, "pearl mace", 1, pa.techniques.get("pearl_mace"));
            quit(a);
            quit(b);
            h.succeed();
        });
    }

    /** Backports let a raised spear deal damage from either hand, with a damage type of their own. */
    public static void raisedSpear(GameTestHelper h) {
        ServerPlayer a = join(h, 3.5, 4.5);
        ServerPlayer b = join(h, 5.5, 4.5);
        a.getInventory().setItem(0, new ItemStack(Items.NETHERITE_SWORD));
        a.setItemSlot(EquipmentSlot.OFFHAND, new ItemStack(Items.STICK));

        h.runAtTickTime(READY, () -> {
            face(a, b);
            // Set and restored within the tick: other tests change the same key
            String spears = CombatHooks.core().config.display("spearItemPatterns");
            set(h, "spearItemPatterns", spears + ",minecraft:stick");
            a.startUsingItem(InteractionHand.OFF_HAND);
            b.hurt(a.damageSources().mobAttack(a), 4);
            a.stopUsingItem();
            b.invulnerableTime = 0;
            b.hurt(a.damageSources().mobAttack(a), 4); // lowered: the sword in the main hand is no spear
            set(h, "spearItemPatterns", spears);
        });
        h.runAtTickTime(READY + 5, () -> fallOutOfWorld(b));
        h.runAtTickTime(READY + 8, () -> {
            FightRecord.Participant pa = lastFight(b).participant(a.getUUID());
            equal(h, "spear hits", 1, pa.spearHits);
            equal(h, "melee hits", 1, pa.meleeHits);
            equal(h, "spear charge", 1, pa.techniques.get("spear_charge"));
            equal(h, "spear jab", null, pa.techniques.get("spear_jab"));
            FightRecord.Participant pb = lastFight(b).participant(b.getUUID());
            equal(h, "died of the void", DeathCause.VOID, pb.deathCause);
            equal(h, "no killing blow", null, pb.killingBlowKind);
            quit(a);
            quit(b);
            h.succeed();
        });
    }

    /** Re-totem speed, heal efficiency and a TNT minecart set off without an attacker of its own. */
    public static void survivalIq(GameTestHelper h) {
        ServerPlayer a = join(h, 3.5, 4.5);
        ServerPlayer b = join(h, 5.5, 4.5);
        a.getInventory().setItem(0, new ItemStack(Items.NETHERITE_SWORD));
        a.getInventory().setItem(1, new ItemStack(Items.GOLDEN_APPLE));
        a.getInventory().setItem(2, new ItemStack(Items.TNT_MINECART));
        b.setItemSlot(EquipmentSlot.OFFHAND, new ItemStack(Items.TOTEM_OF_UNDYING));
        b.getInventory().setItem(20, new ItemStack(Items.TOTEM_OF_UNDYING)); // the spare, not even in the hotbar
        BlockPos rail = h.absolutePos(new BlockPos(6, 2, 6));

        h.runAtTickTime(READY, () -> {
            face(a, b);
            select(a, 0);
            h.getLevel().setBlockAndUpdate(rail, Blocks.RAIL.defaultBlockState());
            b.setHealth(1);
            a.attack(b);
            h.assertTrue(b.isAlive() && b.getOffhandItem().isEmpty(), "totem should have popped");
        });
        h.runAtTickTime(READY + 5, () -> b.setItemSlot(EquipmentSlot.OFFHAND, b.getInventory().removeItemNoUpdate(20)));
        h.runAtTickTime(READY + 6, () -> {
            select(a, 1);
            a.startUsingItem(InteractionHand.MAIN_HAND); // at full health, but it gives absorption
            b.setHealth(2);
            MobEffects.HEAL.value().applyInstantenousEffect(null, a, b, 0, 1.0); // a splashes the enemy
            MobEffects.HEAL.value().applyInstantenousEffect(b, b, b, 0, 1.0);    // b drinks at low health
        });
        h.runAtTickTime(READY + 45, () -> {
            h.assertTrue(a.getInventory().getItem(1).isEmpty(), "apple should be eaten");
            for (ServerPlayer p : List.of(a, b)) {
                p.addEffect(new MobEffectInstance(MobEffects.DAMAGE_RESISTANCE, 1000, 3));
                heal(p);
            }
            select(a, 2);
            a.gameMode.useItemOn(a, a.level(), a.getMainHandItem(), InteractionHand.MAIN_HAND,
                    new BlockHitResult(Vec3.atCenterOf(rail), Direction.UP, rail, false));
            List<MinecartTNT> carts = h.getLevel().getEntitiesOfClass(MinecartTNT.class, new AABB(rail).inflate(1));
            h.assertTrue(carts.size() == 1, "one TNT minecart should be placed");
            MinecartTNT cart = carts.get(0);
            // As a rail or crash sets it off: the explosion itself names no attacker
            h.getLevel().explode(cart, null, null, cart.getX(), cart.getY(), cart.getZ(), 4.0F, false,
                    Level.ExplosionInteraction.NONE);
            cart.discard();
            if (b.isAlive()) fallOutOfWorld(b);
        });
        h.runAtTickTime(READY + 47, () -> {
            FightRecord.Participant pa = lastFight(b).participant(a.getUUID());
            FightRecord.Participant pb = lastFight(b).participant(b.getUUID());
            equal(h, "re-totems", 1, pb.retotems);
            h.assertTrue(pb.avgRetotemTicks != null && pb.avgRetotemTicks >= 3 && pb.avgRetotemTicks <= 7,
                    "re-totem should take about 5 ticks: " + pb.avgRetotemTicks);
            equal(h, "a heals", 1, pa.healsUsed);
            equal(h, "a wasted heals", 0, pa.wastedHeals);
            equal(h, "a healed the enemy", 1, pa.enemyHeals);
            equal(h, "b heals", 1, pb.healsUsed);
            equal(h, "b wasted heals", 0, pb.wastedHeals);
            equal(h, "cart burst", 1, pa.techniques.get("cart_burst"));
            h.assertTrue(pa.cartDamage > 0, "cart damage should be credited to the player who placed it");
            quit(a);
            quit(b);
            h.succeed();
        });
    }

    /** Splash and lingering debuffs, the kit seen during the fight, and a death with the spare totem left unused. */
    public static void debuffsAndKit(GameTestHelper h) {
        ServerPlayer a = join(h, 1.5, 4.5);
        ServerPlayer b = join(h, 7.5, 4.5);
        b.setItemSlot(EquipmentSlot.OFFHAND, new ItemStack(Items.TOTEM_OF_UNDYING));
        b.getInventory().setItem(20, new ItemStack(Items.TOTEM_OF_UNDYING));
        b.getInventory().setItem(21, new ItemStack(Items.SHIELD)); // in the inventory only: not in the kit

        h.runAtTickTime(READY, () -> {
            splash(a, b.position(), Items.SPLASH_POTION, Potions.WEAKNESS); // before the fight: not counted
            b.hurt(a.damageSources().playerAttack(a), 1);
            a.getInventory().setItem(4, new ItemStack(Items.IRON_AXE));
        });
        h.runAtTickTime(READY + 5, () -> {
            a.getInventory().setItem(4, ItemStack.EMPTY);
            b.removeAllEffects();
            splash(a, b.position(), Items.SPLASH_POTION, Potions.SLOWNESS);          // clean hit
            splash(a, a.position(), Items.SPLASH_POTION, Potions.STRONG_SLOWNESS);   // oneself only
            splash(a, a.position(), Items.SPLASH_POTION, Potions.TURTLE_MASTER);     // ignored
            splash(a, b.position(), Items.SPLASH_POTION, Potions.HEALING);           // ignored
            splash(a, b.position(), Items.LINGERING_POTION, Potions.WEAKNESS);       // touches b a moment later
        });
        h.runAtTickTime(READY + 8, () -> {
            h.assertTrue(b.hasEffect(MobEffects.MOVEMENT_SLOWDOWN), "b should be slowed");
            h.assertTrue(a.hasEffect(MobEffects.MOVEMENT_SLOWDOWN), "a should be slowed");
        });
        h.runAtTickTime(READY + 35, () -> {
            h.assertTrue(b.hasEffect(MobEffects.WEAKNESS), "the cloud should have touched b");
            b.invulnerableTime = 0;
            b.hurt(a.damageSources().playerAttack(a), 100);
            h.assertTrue(b.isAlive() && b.getOffhandItem().isEmpty(), "totem should have popped");
        });
        h.runAtTickTime(READY + 50, () -> {
            b.invulnerableTime = 0;
            b.hurt(a.damageSources().playerAttack(a), 100);
            h.assertTrue(b.isDeadOrDying(), "b should be dead");
        });
        h.runAtTickTime(READY + 55, () -> {
            FightRecord.Participant pa = lastFight(b).participant(a.getUUID());
            FightRecord.Participant pb = lastFight(b).participant(b.getUUID());
            equal(h, "debuffs thrown", 3, pa.debuffsThrown);
            equal(h, "debuff misses", 0, pa.debuffMisses);
            equal(h, "self debuffs", 1, pa.selfDebuffs);
            // The splash lands about 0.8 blocks away (density 0.8), the cloud scores 1, the one on oneself 0
            h.assertTrue(pa.debuffQuality > 0.57 && pa.debuffQuality < 0.63, "(0.8 + 1 + 0) / 3: " + pa.debuffQuality);
            equal(h, "b threw nothing", null, pb.debuffQuality);
            equal(h, "axe in kit", true, pa.axeInKit);
            equal(h, "a shield", false, pa.shieldInKit);
            equal(h, "b shield", false, pb.shieldInKit);
            equal(h, "re-totems", 0, pb.retotems);
            equal(h, "failed re-totems", 1, pb.failedRetotems);
            quit(a);
            quit(b);
            h.succeed();
        });
    }

    /** A potion thrown by a player, about to land at this spot. */
    private static void splash(ServerPlayer thrower, Vec3 at, Item item, Holder<Potion> potion) {
        ThrownPotion thrown = new ThrownPotion(thrower.level(), thrower);
        thrown.setItem(PotionContents.createItemStack(item, potion));
        thrown.setPos(at.x, at.y + 0.3, at.z + 0.6);
        thrown.setDeltaMovement(0, -1, 0);
        thrower.level().addFreshEntity(thrown);
    }

    /** The first apple at full health gives absorption; the second finds health, absorption and saturation full. */
    public static void secondAppleIsWasted(GameTestHelper h) {
        ServerPlayer a = join(h, 3.5, 4.5);
        ServerPlayer b = join(h, 5.5, 4.5);
        a.getInventory().setItem(0, new ItemStack(Items.GOLDEN_APPLE, 2));
        h.runAtTickTime(READY, () -> {
            face(a, b);
            a.attack(b);
            a.getFoodData().setSaturation(20);
            a.startUsingItem(InteractionHand.MAIN_HAND);
        });
        h.runAtTickTime(READY + 36, () -> {
            equal(h, "apples left", 1, a.getMainHandItem().getCount());
            equal(h, "absorption", 4F, a.getAbsorptionAmount());
            a.startUsingItem(InteractionHand.MAIN_HAND);
        });
        h.runAtTickTime(READY + 72, () -> fallOutOfWorld(b));
        h.runAtTickTime(READY + 75, () -> {
            FightRecord.Participant pa = lastFight(b).participant(a.getUUID());
            equal(h, "heals", 2, pa.healsUsed);
            equal(h, "wasted heals", 1, pa.wastedHeals);
            quit(a);
            quit(b);
            h.succeed();
        });
    }

    /** Mending between hits must not hide armour wear; sprint hits and a punished shield break are counted. */
    public static void armorSprintAndPunish(GameTestHelper h) {
        ServerPlayer a = join(h, 3.5, 4.5);
        ServerPlayer b = join(h, 5.5, 4.5);
        a.getInventory().setItem(0, new ItemStack(Items.NETHERITE_AXE));
        b.getInventory().setItem(0, new ItemStack(Items.SHIELD));
        b.getInventory().setItem(1, new ItemStack(Items.EXPERIENCE_BOTTLE));
        ItemStack chest = new ItemStack(Items.DIAMOND_CHESTPLATE);
        b.setItemSlot(EquipmentSlot.CHEST, chest);
        b.addEffect(new MobEffectInstance(MobEffects.DAMAGE_RESISTANCE, 1000, 2));
        int[] wear = new int[2];
        h.runAtTickTime(READY, () -> {
            face(a, b);
            face(b, a);
            b.startUsingItem(InteractionHand.MAIN_HAND);
        });
        h.runAtTickTime(READY + 10, () -> a.attack(b)); // breaks the shield
        h.runAtTickTime(READY + 20, () -> {
            b.invulnerableTime = 0;
            a.attack(b); // inside the punish window
            wear[0] = chest.getDamageValue();
            chest.setDamageValue(0); // mended
            select(b, 1);
            b.gameMode.useItem(b, b.level(), b.getMainHandItem(), InteractionHand.MAIN_HAND);
        });
        h.runAtTickTime(READY + 50, () -> {
            a.setSprinting(true);
            b.invulnerableTime = 0;
            a.attack(b);
            wear[1] = chest.getDamageValue();
        });
        h.runAtTickTime(READY + 55, () -> fallOutOfWorld(b));
        h.runAtTickTime(READY + 58, () -> {
            FightRecord.Participant pa = lastFight(b).participant(a.getUUID());
            FightRecord.Participant pb = lastFight(b).participant(b.getUUID());
            h.assertTrue(wear[0] > 0 && wear[1] > 0, "both hits should wear the chestplate");
            equal(h, "armor wear", wear[0] + wear[1], pb.armorWear);
            equal(h, "armor wear dealt", wear[0] + wear[1], pa.armorWearDealt);
            equal(h, "xp bottles", 1, pb.xpBottlesUsed);
            equal(h, "shields disabled", 1, pa.shieldsDisabled);
            equal(h, "punished breaks", 1, pa.punishedBreaks);
            equal(h, "sprint hits", 1, pa.sprintHits);
            quit(a);
            quit(b);
            h.succeed();
        });
    }

    private static void placeWeb(GameTestHelper h, ServerPlayer p, BlockPos relative) {
        BlockPos web = h.absolutePos(relative);
        p.gameMode.useItemOn(p, p.level(), p.getMainHandItem(), InteractionHand.MAIN_HAND,
                new BlockHitResult(Vec3.atCenterOf(web.below()), Direction.UP, web.below(), false));
        h.assertTrue(h.getLevel().getBlockState(web).is(Blocks.COBWEB), "cobweb should be placed");
    }

    /** The game tests put the breeze rod into {@code #minecraft:spears}, as a backport does with its spears. */
    public static void taggedSpear(GameTestHelper h) {
        ServerPlayer a = join(h, 3.5, 4.5);
        ServerPlayer b = join(h, 5.5, 4.5);
        a.getInventory().setItem(0, new ItemStack(Items.BREEZE_ROD));
        h.runAtTickTime(READY, () -> {
            face(a, b);
            a.attack(b);
        });
        h.runAtTickTime(READY + 5, () -> fallOutOfWorld(b));
        h.runAtTickTime(READY + 8, () -> {
            equal(h, "spear hits", 1, lastFight(b).participant(a.getUUID()).spearHits);
            quit(a);
            quit(b);
            h.succeed();
        });
    }

    /** Pushed the way the Lunge enchantment of backports does it. */
    public static void spearLunge(GameTestHelper h) {
        ServerPlayer a = join(h, 3.5, 4.5);
        ServerPlayer b = join(h, 5.5, 4.5);
        a.getInventory().setItem(0, new ItemStack(Items.STICK));
        a.getInventory().setItem(1, new ItemStack(Items.NETHERITE_SWORD));
        h.runAtTickTime(READY, () -> {
            String spears = CombatHooks.core().config.display("spearItemPatterns");
            Vec3 lunge = new Vec3(-0.458, 0, 0);
            face(a, b);
            set(h, "spearItemPatterns", spears + ",minecraft:stick");
            a.attack(b);
            a.addDeltaMovement(new Vec3(0.2, 0, 0)); // sprint jump
            a.addDeltaMovement(lunge); // the jab that hit: the only one that counts
            a.addDeltaMovement(lunge); // hits nobody
            set(h, "spearItemPatterns", spears);
            select(a, 1);
            a.addDeltaMovement(lunge); // a sword; not the stick, which another test may have made a spear
            a.setDeltaMovement(Vec3.ZERO);
        });
        h.runAtTickTime(READY + 5, () -> fallOutOfWorld(b));
        h.runAtTickTime(READY + 8, () -> {
            equal(h, "lunges", 1, lastFight(b).participant(a.getUUID()).techniques.get("spear_lunge"));
            quit(a);
            quit(b);
            h.succeed();
        });
    }

    /** Another mod throwing out of a swing or a right click must not leave the player marked as busy. */
    public static void interruptedActions(GameTestHelper h) {
        ServerPlayer a = join(h, 3.5, 4.5);
        ServerPlayer b = join(h, 5.5, 4.5);
        h.runAtTickTime(READY, () -> {
            // Missing arguments make vanilla fail inside both methods
            throwsNpe(h, () -> a.attack(null));
            throwsNpe(h, () -> a.gameMode.useItemOn(a, a.level(), ItemStack.EMPTY, InteractionHand.MAIN_HAND, null));
        });
        h.runAtTickTime(READY + 2, () -> {
            b.hurt(b.damageSources().badRespawnPointExplosion(b.position()), 1);
            h.assertFalse(CombatHooks.core().sessions.isInCombat(b.getUUID()), "nobody is using an anchor");
            b.invulnerableTime = 0;
            b.hurt(b.damageSources().playerAttack(a), 100);
            h.assertTrue(b.isDeadOrDying(), "b should be dead");
        });
        h.runAtTickTime(READY + 5, () -> {
            FightRecord.Participant pa = lastFight(b).participant(a.getUUID());
            equal(h, "melee hits", 1, pa.meleeHits);
            equal(h, "no charge outside a swing", null, pa.avgAttackCharge);
            quit(a);
            quit(b);
            h.succeed();
        });
    }

    private static void throwsNpe(GameTestHelper h, Runnable action) {
        try {
            action.run();
        } catch (NullPointerException expected) {
            return;
        }
        h.fail("the call should have failed");
    }

    private static void heal(ServerPlayer p) {
        p.setHealth(p.getMaxHealth());
    }

    /** Both players hit each other, so leaving becomes combat logging. */
    private static void exchange(ServerPlayer a, ServerPlayer b) {
        a.invulnerableTime = b.invulnerableTime = 0;
        a.attack(b);
        b.attack(a);
    }

    private static void set(GameTestHelper h, String key, String value) {
        equal(h, "config error", null, CombatHooks.core().setConfig(key, value));
    }

    private static void commands(GameTestHelper h, ServerPlayer a) {
        String name = a.getScoreboardName();
        h.assertTrue(run(h, "pvp stats " + name, 4).stream().anyMatch(l -> l.startsWith("Skill Score")), "stats");
        h.assertTrue(run(h, "pvp stats " + name, 4).stream().anyMatch(l -> l.startsWith("Tier: ")), "stats tier");
        List<String> review = run(h, "pvp review " + name, 4);
        h.assertTrue(review.stream().anyMatch(l -> l.startsWith("Tier: ")), "review tier: " + review);
        h.assertTrue(review.stream().anyMatch(l -> l.startsWith("» ")), "review advice: " + review);
        h.assertTrue(run(h, "pvp review " + name, 0).stream().noneMatch(l -> l.startsWith("Tier: ")),
                "others' review needs permission");
        h.assertTrue(!run(h, "pvp top", 4).isEmpty(), "top");
        h.assertTrue(!run(h, "pvp top elo", 4).isEmpty(), "top elo");
        equal(h, "config reply", List.of("combatTimeoutSeconds: 30"), run(h, "pvp config combatTimeoutSeconds 30", 4));
        equal(h, "live config", 30, CombatHooks.core().config.get().combatTimeoutSeconds);
        run(h, "pvp config combatTimeoutSeconds 25", 4);
        run(h, "pvp config combatTimeoutSeconds 99", 0);
        equal(h, "config is op-only", 25, CombatHooks.core().config.get().combatTimeoutSeconds);
        h.assertTrue(run(h, "pvp stats " + name, 0).stream().noneMatch(l -> l.startsWith("Skill Score")),
                "others' stats need permission");
        run(h, "pvp last " + name, 4);
        run(h, "pvp losses " + name + " 30d", 4);
        run(h, "pvp dossier " + name + " 7d", 4);
    }

    private static List<String> runAs(GameTestHelper h, ServerPlayer player, String command, int permission) {
        List<String> output = new ArrayList<>();
        CommandSourceStack source = player.createCommandSourceStack().withSource(sink(output)).withPermission(permission);
        h.getLevel().getServer().getCommands().performPrefixedCommand(source, command);
        return output;
    }

    private static CommandSource sink(List<String> output) {
        return new CommandSource() {
            @Override
            public void sendSystemMessage(Component message) {
                output.add(message.getString());
            }

            @Override
            public boolean acceptsSuccess() {
                return true;
            }

            @Override
            public boolean acceptsFailure() {
                return true;
            }

            @Override
            public boolean shouldInformAdmins() {
                return false;
            }
        };
    }

    private static List<String> run(GameTestHelper h, String command, int permission) {
        List<String> output = new ArrayList<>();
        run(h, command, permission, output);
        return output;
    }

    /** @param output also receives replies that come later */
    private static void run(GameTestHelper h, String command, int permission, List<String> output) {
        CommandSource sink = new CommandSource() {
            @Override
            public void sendSystemMessage(Component message) {
                output.add(message.getString());
            }

            @Override
            public boolean acceptsSuccess() {
                return true;
            }

            @Override
            public boolean acceptsFailure() {
                return true;
            }

            @Override
            public boolean shouldInformAdmins() {
                return false;
            }
        };
        CommandSourceStack source = h.getLevel().getServer().createCommandSourceStack()
                .withSource(sink).withPermission(permission);
        h.getLevel().getServer().getCommands().performPrefixedCommand(source, command);
    }

    /** A vanilla client (no mod channel) gets the read-only chest menu; nothing can be taken out of it. */
    public static void menu(GameTestHelper h) {
        ServerPlayer a = join(h, 3.5, 4.5);
        ServerPlayer b = join(h, 5.5, 4.5);
        a.getInventory().setItem(0, new ItemStack(Items.DIAMOND, 3));
        h.runAtTickTime(5, () -> {
            h.assertFalse(DossierNetwork.canSend(a), "a fake client has no mod channel");
            h.assertTrue(runAs(h, a, "pvp menu", 0).contains("No fights recorded yet"), "no profile yet");
            CombatHooks.core().storage.getOrCreate(a.getUUID(), a.getScoreboardName(), 1000);
            CombatHooks.core().storage.getOrCreate(b.getUUID(), b.getScoreboardName(), 1000);
            h.assertTrue(runAs(h, a, "pvp stats", 0).contains("[Open menu]"), "stats has a menu button");
            h.assertTrue(run(h, "pvp stats " + a.getScoreboardName(), 4).stream()
                    .noneMatch(l -> l.contains("Open menu")), "no button for the console");
            runAs(h, a, "pvp menu " + b.getScoreboardName(), 0);
            h.assertFalse(a.containerMenu instanceof PvpChestMenu, "others' menu needs permission");
            equal(h, "console reply", List.of("Only players can open the menu"),
                    run(h, "pvp menu " + a.getScoreboardName(), 4));

            runAs(h, a, "pvp menu", 0);
            h.assertTrue(a.containerMenu instanceof PvpChestMenu, "chest menu opened: " + a.containerMenu);
            PvpChestMenu menu = (PvpChestMenu) a.containerMenu;
            ItemStack head = menu.getSlot(DossierChestLayout.HEAD).getItem();
            h.assertTrue(head.is(Items.PLAYER_HEAD), "head");
            equal(h, "head name", a.getScoreboardName(), head.getHoverName().getString());
            ItemStack before = menu.getSlot(19).getItem().copy();
            int hotbar = PvpChestMenu.SIZE + 27;
            for (ClickType type : ClickType.values()) {
                for (int slot : new int[]{19, hotbar}) {
                    for (int button : new int[]{0, 1, 40}) menu.clicked(slot, button, type, a);
                }
            }
            h.assertTrue(ItemStack.matches(before, menu.getSlot(19).getItem()), "dossier item stays");
            h.assertTrue(menu.getCarried().isEmpty(), "cursor stays empty");
            equal(h, "own items stay", 3, a.getInventory().getItem(0).getCount());
            h.assertTrue(h.getLevel().getEntitiesOfClass(ItemEntity.class, new AABB(a.blockPosition()).inflate(5))
                    .isEmpty(), "nothing was dropped");
            menu.clicked(DossierChestLayout.CLOSE, 0, ClickType.PICKUP, a);
        });
        h.runAtTickTime(12, () -> {
            h.assertTrue(a.containerMenu == a.inventoryMenu, "close button closes the menu");
            h.succeed();
        });
    }

    /** A real sword fight is stored as one, for both players, and shows up in the menu and the dossier commands. */
    public static void kitOfAFight(GameTestHelper h) {
        ServerPlayer a = join(h, 3.5, 4.5);
        ServerPlayer b = join(h, 5.5, 4.5);
        for (ServerPlayer p : List.of(a, b)) p.getInventory().setItem(0, new ItemStack(Items.NETHERITE_SWORD));
        List<String> saved = new ArrayList<>();

        h.runAtTickTime(READY, () -> {
            select(b, 3); // not AFK
            exchange(a, b);
        });
        h.runAtTickTime(READY + 70, () -> finish(a, b));
        h.runAtTickTime(READY + 73, () -> {
            for (ServerPlayer p : List.of(a, b)) {
                List<FightSample> samples = CombatHooks.core().storage.profile(p.getUUID()).samples;
                equal(h, "samples", 1, samples.size());
                equal(h, "kit", CombatKit.SWORD, samples.get(0).kit);
                equal(h, "outcome", p == a ? Outcome.WIN : Outcome.LOSS, samples.get(0).outcome);
            }
            runAs(h, a, "pvp menu " + a.getScoreboardName() + " sword", 0);
            PvpChestMenu menu = (PvpChestMenu) a.containerMenu;
            h.assertTrue(menu.getSlot(52).getItem().hasFoil(), "the sword tab is selected");

            String dossier = "pvp dossier " + a.getScoreboardName() + " 7d";
            equal(h, "no such kit", List.of("Unknown kit: axe"), run(h, dossier + " axe", 4));
            equal(h, "kit without fights", List.of("No Mace fights recorded for " + a.getScoreboardName()),
                    run(h, dossier + " mace", 4));
            run(h, dossier + " sword", 4, saved);
        });
        h.runAtTickTime(READY + 90, () -> {
            h.assertTrue(saved.size() == 1 && saved.get(0).endsWith(a.getUUID() + "_7d_sword.json"), saved.toString());
            quit(a);
            quit(b);
            h.succeed();
        });
    }

    /** A vanilla client switches the kits of the chest menu with real click packets. */
    public static void kitMenu(GameTestHelper h) {
        ServerPlayer a = join(h, 3.5, 4.5);
        ServerPlayer b = join(h, 5.5, 4.5);
        h.runAtTickTime(5, () -> {
            for (ServerPlayer p : List.of(a, b)) {
                PlayerProfile profile = CombatHooks.core().storage.getOrCreate(p.getUUID(), p.getScoreboardName(), 1000);
                FightSample mace = new FightSample();
                mace.kit = CombatKit.MACE;
                mace.outcome = Outcome.WIN;
                profile.samples.add(mace);
            }
            String own = "pvp menu " + a.getScoreboardName();
            equal(h, "others need permission", List.of("You can't view other players' data"),
                    runAs(h, a, "pvp menu " + b.getScoreboardName() + " mace", 0));
            equal(h, "no such kit", List.of("Unknown kit: axe"), runAs(h, a, own + " axe", 0));
            equal(h, "kit without fights", List.of("No Crystal fights recorded for " + a.getScoreboardName()),
                    runAs(h, a, own + " crystal", 0));
            h.assertTrue(a.containerMenu == a.inventoryMenu, "an error opens no menu");
            equal(h, "own kit", List.of(), runAs(h, a, own + " mace", 0));
            h.assertTrue(((PvpChestMenu) a.containerMenu).getSlot(47).getItem().hasFoil(), "mace tab first");
            equal(h, "overall", List.of(), runAs(h, a, own + " overall", 0));

            PvpChestMenu menu = (PvpChestMenu) a.containerMenu;
            Container display = menu.display();
            h.assertTrue(menu.getSlot(45).getItem().hasFoil(), "overall tab first");
            menu.broadcastFullState();
            click(a, 47, ClickType.PICKUP);
            h.assertTrue(a.containerMenu == menu && menu.display() == display, "the menu stays open");
            h.assertTrue(menu.getSlot(47).getItem().hasFoil(), "mace is selected");
            h.assertFalse(menu.getSlot(45).getItem().hasFoil(), "overall no longer is");
            h.assertTrue(menu.getSlot(30).getItem().is(Items.MACE), "the mace tab has its techniques row");
            h.assertTrue(menu.getSlot(31).getItem().is(Items.GRAY_STAINED_GLASS_PANE), "and no spear row");
            // The client believed it had picked the button up: it is told what is really there
            ItemStack resent = null;
            for (ClientboundContainerSetSlotPacket p : sent(a, ClientboundContainerSetSlotPacket.class)) {
                if (p.getContainerId() == menu.containerId && p.getSlot() == 47) resent = p.getItem();
            }
            h.assertTrue(resent != null && ItemStack.matches(resent, menu.getSlot(47).getItem()), "slot is sent again");
            for (ClickType type : List.of(ClickType.QUICK_MOVE, ClickType.THROW, ClickType.SWAP)) click(a, 45, type);
            h.assertTrue(menu.getSlot(47).getItem().hasFoil(), "only a plain click switches");
            click(a, 46, ClickType.PICKUP);
            h.assertTrue(menu.getSlot(47).getItem().hasFoil(), "a kit without fights does nothing");
            click(a, 45, ClickType.PICKUP);
            h.assertTrue(menu.getSlot(45).getItem().hasFoil(), "back to overall");

            h.assertTrue(menu.getCarried().isEmpty() && a.getInventory().isEmpty(), "nothing was taken");
            h.assertTrue(h.getLevel().getEntitiesOfClass(ItemEntity.class, new AABB(a.blockPosition()).inflate(5))
                    .isEmpty(), "nothing was dropped");
            click(a, DossierChestLayout.CLOSE, ClickType.PICKUP);
        });
        h.runAtTickTime(12, () -> {
            h.assertTrue(a.containerMenu == a.inventoryMenu, "close button closes the menu");
            h.succeed();
        });
    }

    /** A left click as a vanilla client sends it: with a plain click it expects the item on the cursor. */
    private static void click(ServerPlayer p, int slot, ClickType type) {
        ItemStack item = p.containerMenu.getSlot(slot).getItem().copy();
        Int2ObjectMap<ItemStack> changed = new Int2ObjectOpenHashMap<>();
        changed.put(slot, ItemStack.EMPTY);
        p.connection.handleContainerClick(new ServerboundContainerClickPacket(p.containerMenu.containerId,
                p.containerMenu.getStateId(), slot, 0, type, type == ClickType.PICKUP ? item : ItemStack.EMPTY, changed));
    }

    /** Knockback lifts the victim off the ground just like a jump does, but it is not a jump-reset. */
    public static void knockbackIsNotAJump(GameTestHelper h) {
        ServerPlayer a = join(h, 3.5, 4.5);
        ServerPlayer b = join(h, 5.5, 4.5);
        a.getInventory().setItem(0, new ItemStack(Items.IRON_SWORD));

        h.runAtTickTime(READY, () -> {
            face(a, b);
            select(a, 0);
            b.setOnGround(true);
            a.attack(b);
            takeKnockback(h, b);
        });
        h.runAtTickTime(READY + 20, () -> {
            b.invulnerableTime = 0;
            b.setOnGround(true);
            a.setSprinting(true); // the strongest knockback
            a.attack(b);
            takeKnockback(h, b);
        });
        h.runAtTickTime(READY + 40, () -> {
            heal(b);
            b.invulnerableTime = 0;
            b.setOnGround(true);
            a.attack(b);
            b.addEffect(new MobEffectInstance(MobEffects.JUMP, 100, 1));
            leaveGround(b, JUMP + 0.2); // a real jump, with Jump Boost II
            land(b, JUMP + 0.2);
        });
        h.runAtTickTime(READY + 42, () -> fallOutOfWorld(b));
        h.runAtTickTime(READY + 44, () -> {
            FightRecord.Participant pb = lastFight(b).participant(b.getUUID());
            equal(h, "melee hits taken", 3, pb.meleeHitsTaken);
            equal(h, "jump resets", 1, pb.jumpResets);
            quit(a);
            quit(b);
            h.succeed();
        });
    }

    /** A spar through the real commands: consent, a fight that leaves no trace, a third player, and leaving. */
    public static void spar(GameTestHelper h) {
        ServerPlayer a = join(h, 3.5, 4.5);
        ServerPlayer b = join(h, 5.5, 4.5);
        ServerPlayer c = join(h, 3.5, 6.5);
        ServerPlayer d = join(h, 5.5, 6.5);
        for (ServerPlayer p : List.of(a, c)) p.getInventory().setItem(0, new ItemStack(Items.NETHERITE_SWORD));

        h.runAtTickTime(READY, () -> {
            equal(h, "console", List.of("Only players can spar"), run(h, "pvp spar", 4));
            equal(h, "request", List.of(), runAs(h, a, "pvp spar " + b.getScoreboardName(), 0));
            List<String> buttons = buttons(b);
            equal(h, "buttons", List.of("/pvp spar accept " + a.getScoreboardName(),
                    "/pvp spar decline " + a.getScoreboardName()), buttons);
            h.assertFalse(CombatHooks.core().spars.areSparring(a.getUUID(), b.getUUID()), "b has not answered yet");
            equal(h, "accept", List.of(), runAs(h, b, buttons.get(0).substring(1), 0));
            h.assertTrue(chat(a).contains("Spar with " + b.getScoreboardName() + " started"), "a is told");
            runAs(h, a, "pvp spar", 0);
            h.assertTrue(chat(a).contains("Spar: with " + b.getScoreboardName() + ", "), "status");

            runAs(h, c, "pvp spar " + d.getScoreboardName(), 0);
            runAs(h, d, "pvp spar " + c.getScoreboardName(), 0); // asking back accepts
            h.assertTrue(CombatHooks.core().spars.areSparring(c.getUUID(), d.getUUID()), "c and d spar");

            select(b, 3); // not AFK
            select(d, 3);
            exchange(a, b);
            exchange(c, d);
            h.assertTrue(String.join("", runAs(h, b, "pvp spar off", 0)).contains("in a fight"), "locked mid-fight");
        });
        h.runAtTickTime(READY + 70, () -> {
            b.invulnerableTime = 0;
            b.setHealth(1);
            a.attack(b);
            h.assertTrue(b.isDeadOrDying(), "b should be dead");
        });
        h.runAtTickTime(READY + 73, () -> {
            for (ServerPlayer p : List.of(a, b)) {
                String chat = chat(p);
                h.assertTrue(chat.contains("SPAR (not rated)") && chat.contains("Skill for this fight: "), chat);
                equal(h, "no profile", null, CombatHooks.core().storage.profile(p.getUUID()));
                equal(h, "no history", null, CombatHooks.core().storage.lastFight(p.getUUID()).join());
            }
            // The spar of a and b is still on, but a hitting c makes the other fight a rated one
            c.invulnerableTime = 0;
            a.attack(c);
            h.assertTrue(chat(d).contains("No longer a spar, " + a.getScoreboardName() + " joined"), "d is told");
            d.invulnerableTime = 0;
            d.setHealth(1);
            c.attack(d);
            quit(a);
            quit(c);
            h.assertTrue(chat(b).contains("Spar with " + a.getScoreboardName() + " is over"), "partner is told");
        });
        h.runAtTickTime(READY + 78, () -> {
            h.assertTrue(lastFight(d).valid, "the fight of three is rated");
            h.assertTrue(CombatHooks.core().storage.profile(c.getUUID()).elo > 1000, "c gained Elo");
            h.assertFalse(chat(d).contains("SPAR (not rated)"), "no spar report for a rated fight");
            quit(b);
            quit(d);
            h.succeed();
        });
    }

    /** Fights against fake players only: nobody is in combat and nothing is stored, whoever dies. */
    public static void fakePlayers(GameTestHelper h) {
        List<List<ServerPlayer>> groups = new ArrayList<>();
        int z = 2;
        for (Body body : List.of(Body.FAKE_CLASS, Body.FAKE_CONNECTION)) {
            groups.add(List.of(join(h, 2.5, z), join(h, 4.5, z, body), join(h, 6.5, z)));
            z += 4;
        }
        CombatSessionManager sessions = CombatHooks.core().sessions;

        h.runAtTickTime(READY, () -> {
            for (List<ServerPlayer> g : groups) {
                ServerPlayer victim = g.get(0);
                ServerPlayer fake = g.get(1);
                exchange(victim, fake);
                h.assertTrue(victim.getHealth() < victim.getMaxHealth(), "the fake's hit should land");
                h.assertFalse(sessions.isEngaged(victim.getUUID()), "no combat tag for the real player");
                h.assertFalse(sessions.isEngaged(fake.getUUID()), "no combat tag for the fake");
                finish(fake, victim);
                h.assertTrue(victim.isDeadOrDying(), "the fake kills");
            }
        });
        h.runAtTickTime(READY + 2, () -> {
            for (List<ServerPlayer> g : groups) {
                finish(g.get(2), g.get(1));
                h.assertTrue(g.get(1).isDeadOrDying(), "the fake is killed");
            }
        });
        h.runAtTickTime(READY + 8, () -> {
            for (List<ServerPlayer> g : groups) {
                for (ServerPlayer p : g) {
                    untouched(h, p);
                    quit(p);
                }
            }
            h.succeed();
        });
    }

    /** Fake players join real fights: only their part is missing, and their kills are those of a mob. */
    public static void fakePlayersInRealFights(GameTestHelper h) {
        ServerPlayer a = join(h, 2.5, 2.5);
        ServerPlayer b = join(h, 4.5, 2.5);
        ServerPlayer interfering = join(h, 3.5, 3.5, Body.FAKE_CONNECTION);
        ServerPlayer c = join(h, 2.5, 5.5);
        ServerPlayer d = join(h, 4.5, 5.5);
        ServerPlayer killer = join(h, 3.5, 6.5, Body.FAKE_CLASS);
        // The control: the same fight, finished by a mob
        ServerPlayer e = join(h, 6.5, 2.5);
        ServerPlayer f = join(h, 6.5, 5.5);
        Zombie mob = h.spawnWithNoFreeWill(EntityType.ZOMBIE, new BlockPos(1, 2, 7));

        h.runAtTickTime(READY, () -> {
            for (ServerPlayer p : List.of(a, b, c, d, e, f)) select(p, 3); // not AFK
            exchange(a, b);
            exchange(c, d);
            exchange(e, f);
            b.invulnerableTime = 0;
            interfering.attack(b);
        });
        h.runAtTickTime(READY + 70, () -> {
            finish(a, b);
            d.invulnerableTime = 0;
            d.setHealth(0.1F);
            killer.attack(d);
            f.invulnerableTime = 0;
            f.hurt(f.damageSources().mobAttack(mob), 100);
            h.assertTrue(b.isDeadOrDying() && d.isDeadOrDying() && f.isDeadOrDying(), "all three should be dead");
        });
        h.runAtTickTime(READY + 75, () -> {
            FightRecord fight = lastFight(b);
            h.assertTrue(fight.valid, "fight with a fake hitting in should be rated");
            equal(h, "participants", 2, fight.participants.size());
            equal(h, "winner", Outcome.WIN, fight.participant(a.getUUID()).outcome);
            equal(h, "loser", Outcome.LOSS, fight.participant(b.getUUID()).outcome);

            FightRecord byFake = lastFight(d);
            FightRecord byMob = lastFight(f);
            FightRecord.Participant dead = byFake.participant(d.getUUID());
            FightRecord.Participant control = byMob.participant(f.getUUID());
            equal(h, "participants", 2, byFake.participants.size());
            equal(h, "death cause", DeathCause.MOB, dead.deathCause);
            equal(h, "death cause as for a mob", control.deathCause, dead.deathCause);
            equal(h, "no killing blow", control.killingBlowKind, dead.killingBlowKind);
            equal(h, "outcome of the dead", control.outcome, dead.outcome);
            equal(h, "outcome of the survivor", byMob.participant(e.getUUID()).outcome,
                    byFake.participant(c.getUUID()).outcome);
            equal(h, "kills", byMob.participant(e.getUUID()).kills, byFake.participant(c.getUUID()).kills);
            untouched(h, interfering);
            untouched(h, killer);
            for (ServerPlayer p : List.of(a, b, c, d, e, f, interfering, killer)) quit(p);
            h.succeed();
        });
    }

    /** A fake player hitting and being hit does not break a spar. */
    public static void fakePlayerInASpar(GameTestHelper h) {
        ServerPlayer a = join(h, 3.5, 4.5);
        ServerPlayer b = join(h, 5.5, 4.5);
        ServerPlayer fake = join(h, 3.5, 6.5, Body.FAKE_CLASS);

        h.runAtTickTime(READY, () -> {
            runAs(h, a, "pvp spar " + b.getScoreboardName(), 0);
            runAs(h, b, "pvp spar " + a.getScoreboardName(), 0);
            select(b, 3); // not AFK
            exchange(a, b);
            exchange(a, fake);
            h.assertTrue(CombatHooks.core().spars.areSparring(a.getUUID(), b.getUUID()), "still a spar");
        });
        h.runAtTickTime(READY + 70, () -> finish(a, b));
        h.runAtTickTime(READY + 75, () -> {
            String chat = chat(a);
            h.assertTrue(chat.contains("SPAR (not rated)") && !chat.contains("No longer a spar"), chat);
            for (ServerPlayer p : List.of(a, b, fake)) {
                untouched(h, p);
                quit(p);
            }
            h.succeed();
        });
    }

    /**
     * A shield raised by a fake player leaves nothing behind, and with {@code ignoreFakePlayers} off a fake counts
     * like anyone else. Changes the config, so it needs its own batch.
     */
    public static void fakePlayersSetting(GameTestHelper h) {
        ServerPlayer a = join(h, 2.5, 2.5);
        ServerPlayer blocker = join(h, 4.5, 2.5, Body.FAKE_CLASS);
        ServerPlayer c = join(h, 2.5, 6.5);
        ServerPlayer fake = join(h, 4.5, 6.5, Body.FAKE_CONNECTION);
        a.getInventory().setItem(0, new ItemStack(Items.NETHERITE_AXE));
        blocker.getInventory().setItem(0, new ItemStack(Items.SHIELD));

        h.runAtTickTime(READY, () -> {
            face(a, blocker);
            face(blocker, a);
            select(a, 0);
            blocker.startUsingItem(InteractionHand.MAIN_HAND);
        });
        h.runAtTickTime(READY + 10, () -> {
            h.assertTrue(blocker.isBlocking(), "the fake should be blocking");
            a.attack(blocker);
            h.assertTrue(blocker.getCooldowns().isOnCooldown(Items.SHIELD), "the axe should disable the shield");
            set(h, "ignoreFakePlayers", "false");
            // Within the opener window: a leaked block or disable would be credited to this fight
            exchange(a, blocker);
            select(c, 3); // not AFK
            exchange(c, fake);
        });
        h.runAtTickTime(READY + 80, () -> {
            finish(a, blocker);
            finish(c, fake);
        });
        h.runAtTickTime(READY + 85, () -> {
            set(h, "ignoreFakePlayers", "true");
            FightRecord probe = lastFight(a);
            equal(h, "leaked block", 0, probe.participant(blocker.getUUID()).shieldBlocks);
            equal(h, "leaked shield disable", 0, probe.participant(a.getUUID()).shieldsDisabled);

            FightRecord rated = lastFight(fake);
            h.assertTrue(rated.valid, "with the setting off a fake is rated");
            equal(h, "participants", 2, rated.participants.size());
            equal(h, "melee kill", DeathCause.PLAYER_MELEE, rated.participant(fake.getUUID()).deathCause);
            h.assertTrue(CombatHooks.core().storage.profile(fake.getUUID()) != null, "the fake has a profile");
            for (ServerPlayer p : List.of(a, blocker, c, fake)) quit(p);
            h.succeed();
        });
    }

    private static void untouched(GameTestHelper h, ServerPlayer p) {
        equal(h, "no profile", null, CombatHooks.core().storage.profile(p.getUUID()));
        equal(h, "no history", null, CombatHooks.core().storage.lastFight(p.getUUID()).join());
    }

    /** {@code /pvp reset}. Resets everyone, so it needs its own batch. */
    public static void reset(GameTestHelper h) {
        ServerPlayer a = join(h, 3.5, 4.5);
        ServerPlayer b = join(h, 5.5, 4.5);
        String name = a.getScoreboardName();
        a.getInventory().setItem(0, new ItemStack(Items.NETHERITE_SWORD));

        h.runAtTickTime(READY, () -> {
            select(b, 3); // not AFK
            exchange(a, b);
        });
        h.runAtTickTime(READY + 70, () -> {
            b.invulnerableTime = 0;
            b.setHealth(1);
            a.attack(b);
        });
        h.runAtTickTime(READY + 75, () -> {
            PvpAnalysis core = CombatHooks.core();
            double loserElo = core.storage.profile(b.getUUID()).elo;
            h.assertTrue(core.storage.profile(a.getUUID()).elo > 1000 && loserElo < 1000, "the fight was rated");
            for (String command : List.of("pvp reset " + name, "pvp reset all", "pvp reset all confirm")) {
                runAs(h, a, command, 0);
            }
            equal(h, "reset is op-only", 1, core.storage.profile(a.getUUID()).wins);
            equal(h, "unknown player", List.of("No statistics found for nobody"), run(h, "pvp reset nobody", 4));

            // Online
            equal(h, "reply", List.of("Statistics of " + name + " have been reset"), run(h, "pvp reset " + name, 4));
            equal(h, "elo", 1000.0, core.storage.profile(a.getUUID()).elo);
            equal(h, "wins", 0, core.storage.profile(a.getUUID()).wins);
            h.assertTrue(chat(a).contains("An admin has reset your PvP statistics"), "a is told");
            equal(h, "own history", null, core.storage.lastFight(a.getUUID()).join());
            equal(h, "opponent's elo", loserElo, core.storage.profile(b.getUUID()).elo);
            h.assertTrue(lastFight(b).valid, "opponent's history");

            // Offline, by UUID
            quit(b);
            equal(h, "offline reply", List.of("Statistics of " + b.getScoreboardName() + " have been reset"),
                    run(h, "pvp reset " + b.getUUID(), 4));
            equal(h, "offline losses", 0, core.storage.profile(b.getUUID()).losses);

            // Everyone
            equal(h, "not asked yet", List.of("Nothing to confirm, or the time ran out. Start with /pvp reset all"),
                    run(h, "pvp reset all confirm", 4));
            CommandSourceStack admin = a.createCommandSourceStack().withPermission(4);
            h.getLevel().getServer().getCommands().performPrefixedCommand(admin, "pvp reset all");
            h.assertTrue(chat(a).contains("Profiles: " + core.storage.profiles().size() + "."), chat(a));
            equal(h, "button", List.of("/pvp reset all confirm"), buttons(a));
            h.assertFalse(core.storage.profiles().isEmpty(), "still waiting for the confirmation");
            h.getLevel().getServer().getCommands().performPrefixedCommand(admin, buttons(a).get(0).substring(1));
            h.assertTrue(core.storage.profiles().isEmpty(), "everyone is reset");
            Matcher reply = Pattern.compile("Backup: (.+)").matcher(chat(a));
            h.assertTrue(reply.find(), chat(a));
            Path backup = Path.of(reply.group(1));
            h.assertTrue(Files.exists(backup.resolve("players").resolve(a.getUUID() + ".json")), "profile backup");
            h.assertTrue(Files.exists(backup.resolve("fights_history.jsonl")), "history backup");
            quit(a);
            h.succeed();
        });
    }

    /** {@code /pvp export-dataset} after a real fight; the file is written in the background. */
    public static void exportDataset(GameTestHelper h, String loader) {
        ServerPlayer a = join(h, 3.5, 4.5);
        ServerPlayer b = join(h, 5.5, 4.5);
        a.getInventory().setItem(0, new ItemStack(Items.NETHERITE_SWORD));
        List<String> reply = new ArrayList<>();

        h.runAtTickTime(READY, () -> {
            select(b, 3); // not AFK
            exchange(a, b);
        });
        h.runAtTickTime(READY + 70, () -> {
            b.invulnerableTime = 0;
            b.setHealth(1);
            a.attack(b);
        });
        h.runAtTickTime(READY + 75, () -> {
            h.assertTrue(lastFight(a).valid, "a fight to export");
            h.assertFalse(runAs(h, a, "pvp export-dataset", 0).contains("Anonymous dataset"), "op-only");
            run(h, "pvp export-dataset", 4, reply);
        });
        h.runAtTickTime(READY + 76, () -> h.succeedWhen(() -> {
            equal(h, "replies", 1, reply.size());
            Matcher m = Pattern.compile("Anonymous dataset saved\\. Fights: (\\d+)\\. File: (.+)").matcher(reply.get(0));
            h.assertTrue(m.matches(), reply.get(0));
            List<String> lines;
            try {
                lines = Files.readAllLines(Path.of(m.group(2)));
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
            equal(h, "metadata and fights", Integer.parseInt(m.group(1)) + 1, lines.size());
            JsonObject metadata = JsonParser.parseString(lines.get(0)).getAsJsonObject();
            equal(h, "loader", loader, metadata.get("loader").getAsString());
            equal(h, "dataset version", 5, metadata.get("dataset_version").getAsInt());
            equal(h, "minecraft", "1.21.1", metadata.get("minecraft_version").getAsString());
            h.assertTrue(metadata.get("mod_version").getAsString().matches("\\d.*"), "mod version: " + metadata);
            String text = String.join("\n", lines);
            h.assertTrue(text.contains("\"uuid\":\"p_"), "pseudonyms");
            h.assertFalse(text.contains("fighter_"), "a name is left");
            h.assertFalse(Pattern.compile("[0-9a-f]{8}-[0-9a-f]{4}-").matcher(text).find(), "a uuid is left");
        }));
    }

    /** The diagnostic fields, filled by the real hooks. */
    public static void telemetry(GameTestHelper h) {
        ServerPlayer a = join(h, 3.5, 4.5);
        ServerPlayer b = join(h, 5.5, 4.5);
        Holder<Enchantment> protection = h.getLevel().registryAccess().registryOrThrow(Registries.ENCHANTMENT)
                .getHolderOrThrow(Enchantments.PROTECTION);
        Map<EquipmentSlot, Item> armour = Map.of(EquipmentSlot.HEAD, Items.NETHERITE_HELMET,
                EquipmentSlot.CHEST, Items.NETHERITE_CHESTPLATE, EquipmentSlot.LEGS, Items.NETHERITE_LEGGINGS,
                EquipmentSlot.FEET, Items.NETHERITE_BOOTS);
        armour.forEach((slot, item) -> {
            ItemStack piece = new ItemStack(item);
            piece.enchant(protection, 4);
            a.setItemSlot(slot, piece);
        });
        a.getInventory().setItem(0, new ItemStack(Items.NETHERITE_SWORD));
        a.getInventory().setItem(1, new ItemStack(Items.MACE));
        a.getInventory().setItem(2, new ItemStack(Items.END_CRYSTAL));
        a.getInventory().setItem(3, new ItemStack(Items.GLOWSTONE));
        a.addEffect(new MobEffectInstance(MobEffects.DAMAGE_BOOST, 1000, 1));
        b.addEffect(new MobEffectInstance(MobEffects.DAMAGE_RESISTANCE, 1000, 3));

        h.runAtTickTime(READY, () -> {
            face(a, b);
            face(b, a);
            select(a, 0);
            select(b, 3); // not AFK
            exchange(a, b);
        });
        h.runAtTickTime(READY + 3, () -> {
            a.invulnerableTime = b.invulnerableTime = 0;
            b.hurt(b.damageSources().lava(), 2);
            a.hurt(a.damageSources().explosion(a, a), 10);
        });
        h.runAtTickTime(READY + 6, () -> {
            BlockPos obsidian = h.absolutePos(new BlockPos(3, 2, 2));
            h.getLevel().setBlockAndUpdate(obsidian, Blocks.OBSIDIAN.defaultBlockState());
            select(a, 2);
            useOn(a, obsidian);
            h.getLevel().getEntitiesOfClass(EndCrystal.class, new AABB(obsidian).inflate(2)).forEach(EndCrystal::discard);
            BlockPos anchor = h.absolutePos(new BlockPos(3, 2, 6));
            h.getLevel().setBlockAndUpdate(anchor, Blocks.RESPAWN_ANCHOR.defaultBlockState());
            select(a, 3);
            useOn(a, anchor);
            equal(h, "charge", 1, h.getLevel().getBlockState(anchor).getValue(RespawnAnchorBlock.CHARGE));
            select(a, 1);
        });
        h.runAtTickTime(READY + 40, () -> {
            face(a, b);
            smash(a, b);
            h.assertTrue(b.isAlive(), "b should survive the smash");
        });
        h.runAtTickTime(READY + 70, () -> {
            select(a, 0);
            finish(a, b);
            h.assertTrue(b.isDeadOrDying(), "b should be dead");
        });
        h.runAtTickTime(READY + 75, () -> {
            FightRecord f = lastFight(b);
            FightRecord.Participant pa = f.participant(a.getUUID());
            FightRecord.Participant pb = f.participant(b.getUUID());
            equal(h, "schema", FightRecord.SCHEMA_VERSION, f.schemaVersion);
            h.assertTrue(f.modVersion != null && f.modVersion.matches("\\d.*"), "mod version: " + f.modVersion);
            h.assertTrue(f.balanceConfigHash.matches("[0-9a-f]{12}"), "hash: " + f.balanceConfigHash);
            equal(h, "end reason", EndReason.DEATH, f.endReason);
            h.assertTrue(f.avgMspt != null && f.avgMspt >= 0, "mspt: " + f.avgMspt);

            equal(h, "armour", 20, pa.startLoadout.armorPoints);
            equal(h, "toughness", 12.0, pa.startLoadout.armorToughness);
            equal(h, "protection", 16, pa.startLoadout.protectionEpf);
            equal(h, "weapon", 8.0, pa.startLoadout.weaponAttackDamage);
            equal(h, "effects", Map.of("strength", 2), pa.startLoadout.effectsAtStart);
            equal(h, "effects b", Map.of("resistance", 4), pb.startLoadout.effectsAtStart);

            h.assertTrue(pa.damageByKind.get("melee") > 0 && pa.damageByKind.get("mace") > 0,
                    "kinds: " + pa.damageByKind);
            equal(h, "kinds add up", Math.round(pa.damageDealt * 10),
                    Math.round(pa.damageByKind.values().stream().mapToDouble(Double::doubleValue).sum() * 10));
            equal(h, "death cause", DeathCause.PLAYER_MELEE, pb.deathCause);
            equal(h, "killing blow", DamageBucket.MELEE, pb.killingBlowKind);
            equal(h, "winner lives", null, pa.deathCause);
            h.assertTrue(pb.unattributedDamageTaken > 0, "lava: " + pb.unattributedDamageTaken);
            equal(h, "no self damage b", 0.0, pb.selfDamage);
            h.assertTrue(pa.selfDamage > 0, "own blast: " + pa.selfDamage);
            equal(h, "taken is the opponent's only", pb.damageDealt, pa.damageTaken);

            equal(h, "crystals", 1, pa.crystalsPlaced);
            equal(h, "anchors", 1, pa.anchorsCharged);
            equal(h, "ping", 0, pa.pingAvgMs);
            equal(h, "first hit", 0, pa.firstHitMs);
            equal(h, "lowest hp of the dead", 0.0, pb.minHpFraction);
            equal(h, "end hp of the dead", 0.0, pb.endHpFraction);
            h.assertTrue(pa.minHpFraction > 0 && pa.minHpFraction < 1, "winner hp: " + pa.minHpFraction);
            // A hits at ticks 0, 40 and 70; b only at tick 0, which a answers with the smash
            equal(h, "rhythm", 1750, pa.hitIntervalMedianMs);
            equal(h, "counter hit", 2000, pa.counterHitMedianMs);
            equal(h, "b never answered later", null, pb.counterHitMedianMs);
            quit(a);
            quit(b);
            h.succeed();
        });
    }

    /**
     * The diagnostics of record layout 3 from real players: a disabled shield, eating, water and a missed mace smash,
     * whose swing only the packet listener sees. Fall damage of an ender pearl is not the fall's.
     */
    public static void exposure(GameTestHelper h) {
        ServerPlayer a = join(h, 3.5, 4.5);
        ServerPlayer b = join(h, 5.5, 4.5);
        a.getInventory().setItem(0, new ItemStack(Items.NETHERITE_AXE));
        a.getInventory().setItem(1, new ItemStack(Items.MACE));
        b.getInventory().setItem(0, new ItemStack(Items.GOLDEN_APPLE, 3));
        b.setItemSlot(EquipmentSlot.OFFHAND, new ItemStack(Items.SHIELD));
        b.addEffect(new MobEffectInstance(MobEffects.DAMAGE_RESISTANCE, 1000, 2));
        float[] fall = {0};

        h.runAtTickTime(READY, () -> {
            face(a, b);
            face(b, a);
            select(a, 0);
            select(b, 0); // not AFK
            b.startUsingItem(InteractionHand.OFF_HAND);
        });
        h.runAtTickTime(READY + 10, () -> {
            h.assertTrue(b.isBlocking(), "b should be blocking");
            a.attack(b);
            h.assertTrue(b.getCooldowns().isOnCooldown(Items.SHIELD), "axe should disable the shield");
            b.stopUsingItem();
        });
        h.runAtTickTime(READY + 12, () -> {
            exchange(a, b);
            b.startUsingItem(InteractionHand.MAIN_HAND);
        });
        h.runAtTickTime(READY + 22, () -> {
            h.assertTrue(b.isUsingItem(), "b should be eating");
            b.invulnerableTime = 0;
            a.attack(b);
        });
        h.runAtTickTime(READY + 24, () -> {
            select(b, 1); // gives the apple up
            h.assertFalse(b.isUsingItem(), "the slot switch should stop eating");
        });
        h.runAtTickTime(READY + 28, () -> {
            select(b, 0);
            b.startUsingItem(InteractionHand.MAIN_HAND);
        });
        h.runAtTickTime(READY + 40, () -> {
            b.invulnerableTime = 0;
            a.attack(b);
        });
        h.runAtTickTime(READY + 68, () -> {
            equal(h, "one apple eaten", 2, b.getInventory().getItem(0).getCount());
            h.setBlock(new BlockPos(3, 2, 4), Blocks.WATER);
        });
        h.runAtTickTime(READY + 72, () -> {
            h.assertTrue(a.isInWater(), "a should be in water");
            h.setBlock(new BlockPos(3, 2, 4), Blocks.AIR);
        });
        h.runAtTickTime(READY + 80, () -> {
            h.assertFalse(a.isInWater(), "a should be dry again");
            select(a, 1);
            face(a, b);
            a.setHealth(a.getMaxHealth());
            a.setOnGround(false);
            a.fallDistance = 12;
            a.connection.handleAnimate(new ServerboundSwingPacket(InteractionHand.MAIN_HAND));
            pearl(h, a); // while the swing is still open
            a.fallDistance = 12;
            a.invulnerableTime = 0;
            float before = a.getHealth();
            a.connection.handleMovePlayer(
                    new ServerboundMovePlayerPacket.Pos(a.getX(), a.getY(), a.getZ(), true));
            fall[0] = before - a.getHealth();
            h.assertTrue(fall[0] > 0, "the fall should hurt a");
        });
        h.runAtTickTime(READY + 83, () -> pearl(h, a)); // during the recovery
        h.runAtTickTime(READY + 86, () -> {
            heal(a); // the pearls and the fall have left little health
            a.invulnerableTime = 0;
            b.attack(a);
            h.assertTrue(a.isAlive(), "a should survive the punishing hit");
        });
        h.runAtTickTime(READY + 90, () -> fallOutOfWorld(b));
        h.runAtTickTime(READY + 93, () -> {
            FightRecord.Participant pa = lastFight(b).participant(a.getUUID());
            FightRecord.Participant pb = lastFight(b).participant(b.getUUID());

            equal(h, "a wins", Outcome.WIN, pa.outcome);
            equal(h, "disables", 1, pb.shieldDisablesTaken);
            h.assertTrue(pb.damageTakenShieldDisabled > 0, "disabled: " + pb.damageTakenShieldDisabled);
            equal(h, "finished", 1, pb.consumesFinished);
            equal(h, "interrupted", 1, pb.consumesInterrupted);
            h.assertTrue(pb.damageTakenConsuming > 0, "eating: " + pb.damageTakenConsuming);
            equal(h, "windows", Map.of("shield_disabled", 1, "consuming", 2, "mace_miss", 0), pa.opponentWindows);
            equal(h, "converted", Map.of("shield_disabled", 1, "consuming", 2, "mace_miss", 0),
                    pa.opponentWindowsConverted);

            h.assertTrue(pa.waterTicks > 0, "water: " + pa.waterTicks);
            equal(h, "dry", 0, pb.waterTicks);
            equal(h, "misses", 1, pa.maceMisses);
            equal(h, "smashes", 0, pa.maceSmashes);
            equal(h, "punished", 1, pa.maceMissesPunished);
            equal(h, "only the real fall", Math.round(fall[0] * 100) / 100.0, pa.maceMissFallDamage);
            h.assertTrue(pa.maceMissDamageTaken > 0, "after the miss: " + pa.maceMissDamageTaken);
            equal(h, "miss window", 1, pb.opponentWindows.get("mace_miss"));
            equal(h, "miss used", 1, pb.opponentWindowsConverted.get("mace_miss"));
            equal(h, "no totem", null, pb.totemlessThreatTicks);
            quit(a);
            quit(b);
            h.succeed();
        });
    }

    /**
     * The diagnostics of record layout 4 from real packets: pings, swings with and without a reason, a sprint reset
     * and a hit on a player who runs away. Changes the config, so it needs its own batch.
     */
    public static void precision(GameTestHelper h) {
        ServerPlayer a = join(h, 1.5, 4.5);
        ServerPlayer b = join(h, 3.5, 4.5);
        a.getInventory().setItem(0, new ItemStack(Items.NETHERITE_SWORD));
        b.addEffect(new MobEffectInstance(MobEffects.DAMAGE_RESISTANCE, 1000, 3));
        BlockPos floor = h.absolutePos(new BlockPos(1, 1, 3));
        double step = 0.08;
        boolean[] answering = {false};
        boolean[] running = {false};
        Map<ServerPlayer, Set<Integer>> answered = Map.of(a, new HashSet<>(), b, new HashSet<>());
        List<Double> distances = new ArrayList<>();
        Runnable strike = () -> {
            b.invulnerableTime = 0;
            distances.add(Math.sqrt(b.getBoundingBox().distanceToSqr(a.getEyePosition())));
        };

        h.onEachTick(() -> {
            if (running[0]) b.setPos(b.getX() + step, b.getY(), b.getZ());
            if (!answering[0]) return;
            answered.forEach((p, ids) -> {
                for (ClientboundPingPacket ping : sent(p, ClientboundPingPacket.class)) {
                    if (ids.add(ping.getId())) p.connection.handlePong(new ServerboundPongPacket(ping.getId()));
                }
            });
        });
        h.runAtTickTime(READY, () -> {
            set(h, "measureLatency", "false");
            h.assertTrue(h.getLevel().getBlockState(floor).isSolid(), "there should be a floor to dig in");
            face(a, b);
            face(b, a);
            select(a, 0);
            select(b, 3); // not AFK
            strike.run();
            exchange(a, b);
        });
        h.runAtTickTime(READY + 15, () -> {
            equal(h, "no pings while switched off", 0, sent(a, ClientboundPingPacket.class).size());
            set(h, "measureLatency", "true");
        });
        h.runAtTickTime(READY + 18, () -> {
            List<ClientboundPingPacket> pings = sent(a, ClientboundPingPacket.class);
            equal(h, "the first ping goes out at once, the next after 10 ticks", 1, pings.size());
            equal(h, "id outside 16 bits", 0x5A50, pings.get(0).getId() >>> 16);
            a.connection.handlePong(new ServerboundPongPacket(pings.get(0).getId() + 1));
            a.connection.handlePong(new ServerboundPongPacket(pings.get(0).getId() & 0xFFFF));
            answering[0] = true;
        });
        h.runAtTickTime(READY + 25, () -> swing(a)); // the only miss
        h.runAtTickTime(READY + 30, () -> {
            dig(a, ServerboundPlayerActionPacket.Action.START_DESTROY_BLOCK, floor);
            swing(a);
        });
        h.runAtTickTime(READY + 31, () -> swing(a));
        h.runAtTickTime(READY + 34, () -> {
            swing(a); // too late for the unbroken row of swings: only the server knows that a is still digging
            dig(a, ServerboundPlayerActionPacket.Action.ABORT_DESTROY_BLOCK, floor);
        });
        h.runAtTickTime(READY + 35, () -> {
            a.connection.handleUseItem(
                    new ServerboundUseItemPacket(InteractionHand.MAIN_HAND, 0, a.getYRot(), a.getXRot()));
            swing(a);
        });
        h.runAtTickTime(READY + 36, () -> {
            a.connection.handleUseItemOn(new ServerboundUseItemOnPacket(InteractionHand.MAIN_HAND,
                    new BlockHitResult(Vec3.atCenterOf(floor), Direction.UP, floor, false), 0));
            swing(a);
        });
        h.runAtTickTime(READY + 37, () -> {
            dig(a, ServerboundPlayerActionPacket.Action.DROP_ITEM, BlockPos.ZERO);
            h.assertTrue(a.getMainHandItem().isEmpty(), "the sword should be dropped");
            a.getInventory().setItem(0, new ItemStack(Items.NETHERITE_SWORD));
            swing(a);
        });
        // Thrown out of the open inventory: the swing comes first
        h.runAtTickTime(READY + 40, () -> {
            swing(a);
            a.connection.handleContainerClick(new ServerboundContainerClickPacket(a.containerMenu.containerId,
                    a.containerMenu.getStateId(), -999, 0, ClickType.PICKUP, ItemStack.EMPTY,
                    new Int2ObjectOpenHashMap<>()));
        });
        // The server shows a their own swing, and the client reports it back
        h.runAtTickTime(READY + 48, () -> a.swing(InteractionHand.MAIN_HAND, true));
        h.runAtTickTime(READY + 52, () -> swing(a));
        // Every swing has reset the charge of the attack
        h.runAtTickTime(READY + 68, () -> {
            command(a, ServerboundPlayerCommandPacket.Action.START_SPRINTING);
            strike.run();
            attackAndSwing(a, b);
            h.assertFalse(a.isSprinting(), "a sprint hit should end the sprint");
        });
        h.runAtTickTime(READY + 73, () -> {
            command(a, ServerboundPlayerCommandPacket.Action.STOP_SPRINTING);
            command(a, ServerboundPlayerCommandPacket.Action.START_SPRINTING);
        });
        h.runAtTickTime(READY + 88, () -> {
            strike.run();
            attackAndSwing(a, b);
            running[0] = true;
        });
        for (int tick : new int[]{108, 123, 138}) {
            h.runAtTickTime(READY + tick, () -> {
                strike.run();
                a.attack(b);
            });
        }
        h.runAtTickTime(READY + 139, () -> running[0] = answering[0] = false);
        h.runAtTickTime(READY + 142, () -> fallOutOfWorld(b));
        h.runAtTickTime(READY + 145, () -> {
            FightRecord.Participant pa = lastFight(b).participant(a.getUUID());
            FightRecord.Participant pb = lastFight(b).participant(b.getUUID());
            h.assertTrue(answered.get(a).size() > 5, "pings: " + answered.get(a).size());
            equal(h, "samples a", answered.get(a).size(), pa.rttSamples);
            equal(h, "samples b", answered.get(b).size(), pb.rttSamples);
            h.assertTrue(pa.rttMedianMs != null && pa.rttP95Ms >= pa.rttMedianMs && pa.rttJitterMs != null, "rtt");

            equal(h, "attacks", 6, pa.swingAttacks);
            equal(h, "misses", 1, pa.swingMisses);
            equal(h, "accuracy", 0.857, pa.swingAccuracy);
            equal(h, "b has only fists", 0, pb.swingAttacks);

            equal(h, "sprint hits", 2, pa.sprintHits);
            equal(h, "resets", 1, pa.sprintResetHits);
            equal(h, "chances, with the three slow hits at the end", 4, pa.sprintResetChances);
            equal(h, "reset time", 250, pa.sprintResetAvgMs);

            double sum = distances.stream().mapToDouble(Double::doubleValue).sum();
            equal(h, "distance hits", 6, pa.distanceHits);
            h.assertTrue(Math.abs(sum / 6 - pa.hitDistanceAvg) < 0.011, "distance: " + pa.hitDistanceAvg);
            equal(h, "all but the first, which had no latency yet", 5, pa.rewoundHits);
            // Three of them saw b at least the view delay ago; the round trip adds what this machine needs
            double unmoved = (sum - distances.get(0)) / 5;
            double least = 3 * step * 3 / 5;
            h.assertTrue(pa.hitDistanceRewoundAvg < unmoved - least + 0.011
                            && pa.hitDistanceRewoundAvg > unmoved - 4 * least,
                    "rewound: " + pa.hitDistanceRewoundAvg + ", now " + unmoved);
            equal(h, "asymmetry hits", 5, pa.asymmetryHits);
            h.assertTrue(pa.distanceAsymmetryAvg >= least - 0.011, "asymmetry: " + pa.distanceAsymmetryAvg);
            equal(h, "b never hit back later", 0, pb.rewoundHits);
            quit(a);
            quit(b);
            h.succeed();
        });
    }

    private static void swing(ServerPlayer p) {
        p.connection.handleAnimate(new ServerboundSwingPacket(InteractionHand.MAIN_HAND));
    }

    private static void attackAndSwing(ServerPlayer p, ServerPlayer target) {
        p.connection.handleInteract(ServerboundInteractPacket.createAttackPacket(target, false));
        swing(p);
    }

    private static void dig(ServerPlayer p, ServerboundPlayerActionPacket.Action action, BlockPos pos) {
        p.connection.handlePlayerAction(new ServerboundPlayerActionPacket(action, pos, Direction.UP));
    }

    private static void command(ServerPlayer p, ServerboundPlayerCommandPacket.Action action) {
        p.connection.handlePlayerCommand(new ServerboundPlayerCommandPacket(p, action));
    }

    /** An ender pearl thrown at the floor beside the player lands within this call and teleports them. */
    private static void pearl(GameTestHelper h, ServerPlayer p) {
        ThrownEnderpearl pearl = new ThrownEnderpearl(p.level(), p);
        pearl.setPos(p.getX(), p.getY() + 0.6, p.getZ() - 1.5);
        pearl.setDeltaMovement(0, -1, 0);
        p.level().addFreshEntity(pearl);
        p.invulnerableTime = 0;
        float before = p.getHealth();
        pearl.tick();
        h.assertTrue(p.getHealth() < before, "the pearl should have landed and hurt");
        p.connection.handleAcceptTeleportPacket(new ServerboundAcceptTeleportationPacket(
                lastSent(p, ClientboundPlayerPositionPacket.class).getId()));
    }

    private static void useOn(ServerPlayer p, BlockPos pos) {
        p.gameMode.useItemOn(p, p.level(), p.getMainHandItem(), InteractionHand.MAIN_HAND,
                new BlockHitResult(Vec3.atCenterOf(pos), Direction.UP, pos, false));
    }

    /** One kill per case: fights with gear beyond vanilla limits leave no record, the strongest legal ones do. */
    public static void opGear(GameTestHelper h) {
        ServerPlayer a = join(h, 4.5, 4.5);
        Holder<Enchantment> density = h.getLevel().registryAccess().registryOrThrow(Registries.ENCHANTMENT)
                .getHolderOrThrow(Enchantments.DENSITY);
        ItemStack mace = new ItemStack(Items.MACE);
        mace.enchant(density, 5);
        ItemStack opMace = new ItemStack(Items.MACE);
        opMace.enchant(density, 6);
        ItemStack stick = withAttack(Items.STICK, EquipmentSlotGroup.MAINHAND, 100);
        ItemStack legalStick = withAttack(Items.STICK, EquipmentSlotGroup.MAINHAND, 14);
        ItemStack helmet = withAttack(Items.NETHERITE_HELMET, EquipmentSlotGroup.HEAD, 1);
        int axe = 0;
        a.getInventory().setItem(axe, new ItemStack(Items.NETHERITE_AXE));
        a.getInventory().setItem(1, mace);
        a.getInventory().setItem(2, opMace);
        a.getInventory().setItem(3, stick);
        a.getInventory().setItem(4, legalStick);
        String name = a.getScoreboardName();
        String attack = "attribute " + name + " minecraft:generic.attack_damage ";

        List<GearCase> cases = List.of(
                new GearCase("vanilla axe", true, v -> select(a, axe), v -> finish(a, v)),
                new GearCase("one-shot with a Density V mace", true, v -> select(a, 1), v -> {
                    smash(a, v);
                    h.assertTrue(v.isDeadOrDying(), "the smash should kill at once");
                }),
                new GearCase("Density VI mace", false, v -> select(a, 2), v -> finish(a, v)),
                new GearCase("ignoreOpGear is off", true, v -> set(h, "ignoreOpGear", "false"), v -> {
                    finish(a, v);
                    h.runAfterDelay(1, () -> set(h, "ignoreOpGear", "true"));
                }),
                new GearCase("weapon with 101 damage", false, v -> select(a, 3), v -> finish(a, v)),
                new GearCase("its damage after a slot switch", false, v -> select(a, 3), v -> {
                    select(a, axe);
                    finish(a, v);
                }),
                new GearCase("weapon with 15 damage", true, v -> select(a, 4), v -> finish(a, v)),
                new GearCase("a legal weapon of a moment ago", true, v -> select(a, 4), v -> {
                    select(a, axe);
                    finish(a, v);
                }),
                new GearCase("weapon put away before the kill", false, v -> select(a, 2), v -> {
                    a.attack(v);
                    select(a, axe);
                    h.runAfterDelay(1, () -> finish(a, v));
                }),
                new GearCase("attack damage base", false, v -> run(h, attack + "base set 3", 4), v -> {
                    finish(a, v);
                    h.runAfterDelay(1, () -> run(h, attack + "base set 1", 4));
                }),
                new GearCase("attack damage modifier", false,
                        v -> run(h, attack + "modifier add test:op 3 add_value", 4), v -> {
                    finish(a, v);
                    h.runAfterDelay(1, () -> run(h, attack + "modifier remove test:op", 4));
                }),
                new GearCase("helmet with attack damage", false, v -> v.setItemSlot(EquipmentSlot.HEAD, helmet),
                        v -> finish(a, v)),
                new GearCase("40 max health", false,
                        v -> run(h, "attribute " + v.getScoreboardName() + " minecraft:generic.max_health base set 40", 4),
                        v -> finish(a, v)),
                new GearCase("Regeneration III", false,
                        v -> v.addEffect(new MobEffectInstance(MobEffects.REGENERATION, 100, 2)), v -> finish(a, v)),
                new GearCase("Instant Damage III", false, v -> {
                }, v -> MobEffects.HARM.value().applyInstantenousEffect(a, a, v, 2, 1.0)),
                new GearCase("Instant Damage II", true, v -> {
                }, v -> {
                    v.setHealth(1);
                    MobEffects.HARM.value().applyInstantenousEffect(a, a, v, 1, 1.0);
                }),
                new GearCase("/effect instant_damage III", false, v -> a.attack(v), v -> run(h,
                        "effect give " + v.getScoreboardName() + " minecraft:instant_damage 1 2", 4)),
                // Last: the effects stay on a
                new GearCase("Strength II, Turtle Master and an enchanted apple", true, v -> {
                    a.addEffect(new MobEffectInstance(MobEffects.DAMAGE_BOOST, 1000, 1));
                    v.addEffect(new MobEffectInstance(MobEffects.DAMAGE_RESISTANCE, 1000, 3));
                    v.addEffect(new MobEffectInstance(MobEffects.ABSORPTION, 1000, 3));
                    v.addEffect(new MobEffectInstance(MobEffects.REGENERATION, 1000, 1));
                }, v -> finish(a, v)),
                new GearCase("Strength III", false,
                        v -> a.addEffect(new MobEffectInstance(MobEffects.DAMAGE_BOOST, 1000, 2)), v -> finish(a, v)));

        List<String> failures = new ArrayList<>();
        for (int i = 0; i < cases.size(); i++) {
            GearCase c = cases.get(i);
            ServerPlayer v = join(h, 1.5 + i % 6, i < 6 ? 1.5 : i < 12 ? 6.5 : 7.5);
            int start = READY + i * 8;
            h.runAtTickTime(start, () -> c.prepare.accept(v));
            h.runAtTickTime(start + 2, () -> {
                v.invulnerableTime = 0;
                c.kill.accept(v);
            });
            h.runAtTickTime(start + 6, () -> {
                h.assertTrue(v.isDeadOrDying(), c.name + ": should be dead");
                h.assertFalse(CombatHooks.core().sessions.isEngaged(a.getUUID()), c.name + ": still fighting");
                boolean recorded = CombatHooks.core().storage.lastFight(v.getUUID()).join() != null;
                boolean profile = CombatHooks.core().storage.profile(v.getUUID()) != null;
                if (recorded != c.counts || profile != c.counts) failures.add(c.name + " recorded: " + recorded);
                quit(v);
            });
        }
        h.runAtTickTime(READY + cases.size() * 8, () -> {
            equal(h, "wrong cases", List.of(), failures);
            quit(a);
            h.succeed();
        });
    }

    private record GearCase(String name, boolean counts, Consumer<ServerPlayer> prepare, Consumer<ServerPlayer> kill) {
    }

    private static ItemStack withAttack(Item item, EquipmentSlotGroup slot, double amount) {
        ItemStack stack = new ItemStack(item);
        stack.set(DataComponents.ATTRIBUTE_MODIFIERS, ItemAttributeModifiers.builder().add(Attributes.ATTACK_DAMAGE,
                new AttributeModifier(ResourceLocation.parse("test:item"), amount, AttributeModifier.Operation.ADD_VALUE),
                slot).build());
        return stack;
    }

    /** Ends a fight without a blow of its own; {@code kill()} would cancel it. */
    private static void fallOutOfWorld(ServerPlayer p) {
        p.hurt(p.damageSources().fellOutOfWorld(), Float.MAX_VALUE);
    }

    /** A killing blow, whatever the charge of the attack. */
    private static void finish(ServerPlayer a, ServerPlayer b) {
        b.invulnerableTime = 0;
        b.setAbsorptionAmount(0);
        b.setHealth(0.1F);
        a.attack(b);
    }

    /** {@code /kill}, game modes and an admin's hit end a fight at once. Changes the config, so it needs its own batch. */
    public static void adminIntervention(GameTestHelper h) {
        ServerPlayer a = join(h, 2.5, 2.5);
        ServerPlayer b = join(h, 4.5, 2.5);
        ServerPlayer c = join(h, 2.5, 6.5);
        ServerPlayer d = join(h, 4.5, 6.5);
        ServerPlayer admin = join(h, 6.5, 6.5);
        admin.setGameMode(GameType.CREATIVE);
        CombatSessionManager sessions = CombatHooks.core().sessions;

        h.runAtTickTime(READY, () -> {
            set(h, "silentTracking", "false");
            exchange(a, b);
            h.assertTrue(sessions.isInCombat(a.getUUID()), "a fights b");
            run(h, "kill " + b.getScoreboardName(), 4);
            h.assertTrue(b.isDeadOrDying(), "b should be dead");
            cancelled(h, a, b.getScoreboardName() + " was killed by a command");
            cancelled(h, b, b.getScoreboardName() + " was killed by a command");

            exchange(c, d);
            run(h, "gamemode creative " + d.getScoreboardName(), 4);
            cancelled(h, c, d.getScoreboardName() + " is in Creative or Spectator");
            d.setGameMode(GameType.SURVIVAL);
            exchange(c, d);
            run(h, "gamemode spectator " + c.getScoreboardName(), 4);
            cancelled(h, d, c.getScoreboardName() + " is in Creative or Spectator");
            c.setGameMode(GameType.SURVIVAL);
            exchange(c, d);
            c.invulnerableTime = 0;
            admin.attack(c);
            cancelled(h, d, admin.getScoreboardName() + " is in Creative or Spectator");
        });
        h.runAtTickTime(READY + 5, () -> {
            for (ServerPlayer p : List.of(a, b, c, d, admin)) {
                equal(h, "no record", null, CombatHooks.core().storage.lastFight(p.getUUID()).join());
                equal(h, "no profile", null, CombatHooks.core().storage.profile(p.getUUID()));
            }
            // A fight that is already won is not lost to a command
            finish(c, d);
            h.assertTrue(d.isDeadOrDying(), "d should be dead");
            run(h, "kill " + c.getScoreboardName(), 4);
        });
        h.runAtTickTime(READY + 10, () -> {
            set(h, "silentTracking", "true");
            equal(h, "outcome", Outcome.WIN, lastFight(c).participant(c.getUUID()).outcome);
            for (ServerPlayer p : List.of(a, b, c, d, admin)) quit(p);
            h.succeed();
        });
    }

    private static void cancelled(GameTestHelper h, ServerPlayer p, String reason) {
        h.assertFalse(CombatHooks.core().sessions.isEngaged(p.getUUID()), "the fight should be cancelled: " + reason);
        h.assertTrue(chat(p).contains("Fight cancelled: " + reason), chat(p));
    }

    private static List<Component> messages(ServerPlayer p) {
        LINKS.get(p).channel.flushOutbound();
        List<Component> out = new ArrayList<>();
        for (Object packet : LINKS.get(p).channel.outboundMessages()) {
            if (packet instanceof ClientboundSystemChatPacket chat) out.add(chat.content());
        }
        return out;
    }

    /** All chat a fake client has received so far. */
    private static String chat(ServerPlayer p) {
        return String.join("\n", messages(p).stream().map(Component::getString).toList());
    }

    /** The commands behind the clickable parts of the chat. */
    private static List<String> buttons(ServerPlayer p) {
        return messages(p).stream().flatMap(m -> m.toFlatList().stream()).map(m -> m.getStyle().getClickEvent())
                .filter(e -> e != null && e.getAction() == ClickEvent.Action.RUN_COMMAND).map(ClickEvent::getValue)
                .distinct().toList();
    }

    /** Moves the player as its client would after the knockback the server has just sent. */
    private static void takeKnockback(GameTestHelper h, ServerPlayer p) {
        double rise = lastSent(p, ClientboundSetEntityMotionPacket.class).getYa();
        h.assertTrue(rise > 0.3 && rise <= 0.4, "knockback should lift the player: " + rise);
        leaveGround(p, rise);
        land(p, rise);
    }

    /** The movement packet of the first tick in the air. */
    private static void leaveGround(ServerPlayer p, double rise) {
        double y = p.getY() + rise;
        p.setOnGround(true);
        p.connection.handleMovePlayer(new ServerboundMovePlayerPacket.Pos(p.getX(), y, p.getZ(), false));
        if (Math.abs(p.getY() - y) > 1e-6) throw new IllegalStateException("the movement was ignored");
    }

    private static void land(ServerPlayer p, double height) {
        p.connection.handleMovePlayer(
                new ServerboundMovePlayerPacket.Pos(p.getX(), p.getY() - height, p.getZ(), true));
    }

    /** The last packet of this type sent to a fake client. */
    private static <T> T lastSent(ServerPlayer p, Class<T> type) {
        List<T> sent = sent(p, type);
        if (sent.isEmpty()) throw new IllegalStateException("no " + type.getSimpleName() + " was sent");
        return sent.get(sent.size() - 1);
    }

    private static <T> List<T> sent(ServerPlayer p, Class<T> type) {
        LINKS.get(p).channel.flushOutbound(); // the server only flushes at the end of a tick
        return LINKS.get(p).channel.outboundMessages().stream().filter(type::isInstance).map(type::cast).toList();
    }

    private static ServerPlayer join(GameTestHelper h, double x, double z) {
        return join(h, x, z, Body.REAL);
    }

    /** What is behind a player: a client, or one of the two ways a mod can make a fake one. */
    private enum Body {
        REAL, FAKE_CLASS, FAKE_CONNECTION
    }

    private static ServerPlayer join(GameTestHelper h, double x, double z, Body body) {
        GameProfile profile = new GameProfile(UUID.randomUUID(), "fighter_" + NAMES.incrementAndGet());
        ServerPlayer player = connect(h, profile, x, z, body);
        // Fake connections are not ticked by the server, so the player has to be
        h.onEachTick(() -> {
            ServerPlayer p = online(h, player);
            if (p != null && p.isAlive()) p.doTick();
        });
        return player;
    }

    private static ServerPlayer connect(GameTestHelper h, GameProfile profile, double x, double z) {
        return connect(h, profile, x, z, Body.REAL);
    }

    private static ServerPlayer connect(GameTestHelper h, GameProfile profile, double x, double z, Body body) {
        CommonListenerCookie cookie = CommonListenerCookie.createInitial(profile, false);
        MinecraftServer server = h.getLevel().getServer();
        ServerPlayer player = body == Body.FAKE_CLASS
                ? new ServerPlayer(server, h.getLevel(), profile, cookie.clientInformation()) {
                }
                : new ServerPlayer(server, h.getLevel(), profile, cookie.clientInformation());
        Connection connection = body == Body.FAKE_CONNECTION
                ? new Connection(PacketFlow.SERVERBOUND) {
                }
                : new Connection(PacketFlow.SERVERBOUND);
        LINKS.put(player, new Link(connection, new EmbeddedChannel(connection)));
        h.getLevel().getServer().getPlayerList().placeNewPlayer(connection, player, cookie);
        player.setGameMode(GameType.SURVIVAL);
        h.getLevel().getServer().setPvpAllowed(true);
        Vec3 pos = h.absoluteVec(new Vec3(x, 2, z));
        player.teleportTo(pos.x, pos.y, pos.z);
        // Movement is ignored until the client confirms the last teleport
        player.connection.handleAcceptTeleportPacket(new ServerboundAcceptTeleportationPacket(
                lastSent(player, ClientboundPlayerPositionPacket.class).getId()));
        return player;
    }

    /** The player's current entity, which is a new one after every login; null when offline. */
    private static ServerPlayer online(GameTestHelper h, ServerPlayer p) {
        return h.getLevel().getServer().getPlayerList().getPlayer(p.getUUID());
    }

    /** The client closed the connection. */
    private static void quit(ServerPlayer p) {
        LINKS.get(p).channel.close();
        settle(p);
    }

    /** Netty's read timeout, as with an unplugged cable. */
    private static void timeOut(ServerPlayer p) {
        LINKS.get(p).channel.pipeline().fireExceptionCaught(ReadTimeoutException.INSTANCE);
        settle(p);
    }

    /** What the server does every tick with a real connection. */
    private static void settle(ServerPlayer p) {
        if (!p.isRemoved()) LINKS.get(p).connection.handleDisconnection();
        if (!p.hasDisconnected()) throw new IllegalStateException(p.getScoreboardName() + " is still connected");
    }

    private static void smash(ServerPlayer a, ServerPlayer b) {
        a.setOnGround(false);
        a.setSprinting(false);
        a.fallDistance = 12;
        b.invulnerableTime = 0;
        a.attack(b);
        a.fallDistance = 0;
    }

    private static void face(ServerPlayer p, ServerPlayer target) {
        p.lookAt(net.minecraft.commands.arguments.EntityAnchorArgument.Anchor.EYES, target.getEyePosition());
    }

    private static void select(ServerPlayer p, int slot) {
        p.connection.handleSetCarriedItem(new ServerboundSetCarriedItemPacket(slot));
    }

    private static FightRecord lastFight(ServerPlayer p) {
        FightRecord f = CombatHooks.core().storage.lastFight(p.getUUID()).join();
        if (f == null) throw new IllegalStateException("no fight recorded for " + p.getScoreboardName());
        return f;
    }

    private static void equal(GameTestHelper h, String what, Object expected, Object actual) {
        h.assertTrue(java.util.Objects.equals(expected, actual), what + ": expected " + expected + ", got " + actual);
    }
}
