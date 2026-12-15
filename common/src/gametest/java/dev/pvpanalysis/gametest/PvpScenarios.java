package dev.pvpanalysis.gametest;

import com.mojang.authlib.GameProfile;
import dev.pvpanalysis.core.combat.CombatSessionManager;
import dev.pvpanalysis.core.model.DisconnectReason;
import dev.pvpanalysis.core.model.DisconnectStatus;
import dev.pvpanalysis.core.model.FightRecord;
import dev.pvpanalysis.core.model.Outcome;
import dev.pvpanalysis.mc.CombatHooks;
import io.netty.channel.embedded.EmbeddedChannel;
import io.netty.handler.timeout.ReadTimeoutException;
import net.minecraft.commands.CommandSource;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.game.ServerboundSetCarriedItemPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.projectile.Arrow;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RespawnAnchorBlock;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/** End-to-end fights between fake connected players on a real server; proves that every mixin fires. */
public final class PvpScenarios {
    public static final int TIMEOUT = 400;
    /** Longer than the 60 tick spawn protection. */
    private static final int READY = 70;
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

    private static List<String> run(GameTestHelper h, String command, int permission) {
        List<String> output = new ArrayList<>();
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
        return output;
    }

    private static ServerPlayer join(GameTestHelper h, double x, double z) {
        GameProfile profile = new GameProfile(UUID.randomUUID(), "fighter_" + NAMES.incrementAndGet());
        ServerPlayer player = connect(h, profile, x, z);
        // Fake connections are not ticked by the server, so the player has to be
        h.onEachTick(() -> {
            ServerPlayer p = online(h, player);
            if (p != null && p.isAlive()) p.doTick();
        });
        return player;
    }

    private static ServerPlayer connect(GameTestHelper h, GameProfile profile, double x, double z) {
        CommonListenerCookie cookie = CommonListenerCookie.createInitial(profile, false);
        ServerPlayer player = new ServerPlayer(h.getLevel().getServer(), h.getLevel(), profile, cookie.clientInformation());
        Connection connection = new Connection(PacketFlow.SERVERBOUND);
        LINKS.put(player, new Link(connection, new EmbeddedChannel(connection)));
        h.getLevel().getServer().getPlayerList().placeNewPlayer(connection, player, cookie);
        player.setGameMode(GameType.SURVIVAL);
        h.getLevel().getServer().setPvpAllowed(true);
        Vec3 pos = h.absoluteVec(new Vec3(x, 2, z));
        player.teleportTo(pos.x, pos.y, pos.z);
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
