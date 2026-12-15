package dev.pvpanalysis.mc;

import dev.pvpanalysis.Constants;
import dev.pvpanalysis.core.PvpAnalysis;
import dev.pvpanalysis.core.combat.CombatSessionManager;
import dev.pvpanalysis.core.model.DamageKind;
import dev.pvpanalysis.core.model.DisconnectReason;
import dev.pvpanalysis.core.model.ItemInfo;
import dev.pvpanalysis.core.model.PlayerSnapshot;
import dev.pvpanalysis.core.model.WeaponKind;
import dev.pvpanalysis.mixin.PlayerListInvoker;
import dev.pvpanalysis.mixin.ServerCommonPacketListenerImplAccessor;
import net.minecraft.network.Connection;
import net.minecraft.network.DisconnectionDetails;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.OwnableEntity;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameRules;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Entry points called by the shared mixins and by the loader adapters. Translates Minecraft objects into core events.
 * A failure in analytics is logged and never breaks the game.
 */
public final class CombatHooks {
    private static final int KNOCKBACK_TICKS = 20;

    private record Pose(double x, double z, float yaw, float pitch) {
    }

    private static MinecraftServer server;
    private static PvpAnalysis core;
    /** The player right-clicking a block right now: the only way to attribute a respawn anchor explosion. */
    private static ServerPlayer interacting;
    /** Set while killOnCombatLog kills a quitting player, so that death is not counted twice. */
    private static boolean killingLogger;
    /** Players who have left (or are leaving) and may still be killed for combat logging. */
    private static final Map<UUID, ServerPlayer> gone = new HashMap<>();
    private static final Map<UUID, Pose> poses = new HashMap<>();
    private static final Map<UUID, Long> lastHurt = new HashMap<>();

    private CombatHooks() {
    }

    public static PvpAnalysis core() {
        return core;
    }

    // ---- Lifecycle (called by loader adapters) ----

    public static void serverStarting(MinecraftServer s) {
        server = s;
        try {
            core = new PvpAnalysis(s.getServerDirectory().resolve("config").resolve(Constants.MOD_ID + ".json"),
                    s.getServerDirectory().resolve(Constants.MOD_ID), System::currentTimeMillis,
                    CombatHooks::snapshot, CombatHooks::killLogger, CombatHooks::notifyPlayer);
        } catch (Exception e) {
            core = null;
            Constants.LOG.error("PvP Analysis is disabled: data directory is not usable", e);
        }
    }

    /** Must run before players are disconnected, otherwise a restart would look like mass combat logging. */
    public static void serverStopping() {
        guard(() -> core.close());
        core = null;
        server = null;
        interacting = null;
        gone.clear();
        poses.clear();
        lastHurt.clear();
    }

    public static void serverTick(MinecraftServer s) {
        guard(() -> {
            for (ServerPlayer p : s.getPlayerList().getPlayers()) trackMovement(p);
            core.tick(s.getTickCount());
            gone.keySet().removeIf(id -> !core.sessions.isAwaitingReturn(id));
        });
    }

    public static void playerQuit(ServerPlayer player) {
        guard(() -> {
            UUID id = player.getUUID();
            gone.put(id, player);
            core.sessions.onQuit(id, disconnectReason(player));
            if (!core.sessions.isAwaitingReturn(id)) gone.remove(id);
            poses.remove(id);
            lastHurt.remove(id);
        });
    }

    public static void playerJoined(ServerPlayer player) {
        guard(() -> {
            core.sessions.onJoin(player.getUUID());
            gone.remove(player.getUUID());
        });
    }

    private static DisconnectReason disconnectReason(ServerPlayer player) {
        // Removed without a connection being closed: the server itself took the player out
        if (player.connection == null) return DisconnectReason.KICK;
        Connection connection = ((ServerCommonPacketListenerImplAccessor) player.connection).pvpAnalysis$connection();
        DisconnectionDetails cause = ((DisconnectCause) connection).pvpAnalysis$getCause();
        if (cause == null) return connection.isConnected() ? DisconnectReason.KICK : DisconnectReason.MANUAL;
        return DisconnectReason.fromKey(
                cause.reason().getContents() instanceof TranslatableContents text ? text.getKey() : null);
    }

    /**
     * Kills a combat logger who is just leaving, or whose grace period ran out after leaving.
     *
     * @return the loot lost
     */
    private static List<ItemInfo> killLogger(UUID id) {
        ServerPlayer player = gone.remove(id);
        if (player == null || player.isDeadOrDying()) return List.of();
        List<ItemInfo> items = droppableItems(player);
        killingLogger = true;
        try {
            if (player.isRemoved()) killOffline(player);
            else player.kill();
        } catch (RuntimeException e) {
            Constants.LOG.error("Could not kill combat logger {}", player.getScoreboardName(), e);
        } finally {
            killingLogger = false;
        }
        return player.isDeadOrDying() ? items : List.of();
    }

    /** Removed entities ignore damage, so death is applied directly; the player will log in to the death screen. */
    private static void killOffline(ServerPlayer player) {
        player.serverLevel().getChunkAt(player.blockPosition()); // the drops need a loaded chunk
        player.setHealth(0);
        player.die(player.damageSources().genericKill());
        ((PlayerListInvoker) server.getPlayerList()).pvpAnalysis$save(player);
    }

    // ---- Game events (called by mixins) ----

    /** @param amount health + absorption actually removed */
    public static void playerHurt(ServerPlayer victim, DamageSource source, float amount, int armorWear) {
        guard(() -> {
            if (amount <= 0) return;
            lastHurt.put(victim.getUUID(), core.sessions.now());
            ServerPlayer attacker = attackerOf(source);
            if (attacker == null || attacker == victim || ignored(attacker) || ignored(victim)) return;
            DamageKind kind = kindOf(source);
            ItemStack weapon = source.getWeaponItem();
            if (weapon == null) weapon = kind == DamageKind.MELEE ? attacker.getMainHandItem() : ItemStack.EMPTY;
            core.sessions.onHit(new CombatSessionManager.Hit(attacker.getUUID(), victim.getUUID(), amount, kind,
                    ItemConverter.convert(weapon, null), attacker.fallDistance, armorWear));
        });
    }

    public static void criticalHit(ServerPlayer attacker, Entity target) {
        guard(() -> {
            if (target instanceof ServerPlayer victim && !ignored(attacker) && !ignored(victim)) {
                core.sessions.onCrit(attacker.getUUID(), victim.getUUID());
            }
        });
    }

    public static void shieldHit(ServerPlayer victim, LivingEntity attacker, boolean disabled) {
        guard(() -> {
            if (attacker instanceof ServerPlayer a && a != victim && !ignored(a) && !ignored(victim)) {
                core.sessions.onShieldHit(a.getUUID(), victim.getUUID(), disabled,
                        WeaponKind.of(ItemConverter.id(a.getMainHandItem())));
            }
        });
    }

    public static void totemPopped(ServerPlayer player, DamageSource source) {
        guard(() -> core.sessions.onTotemPop(player.getUUID(), uuid(attackerOf(source))));
    }

    /** Called right before the inventory is dropped. */
    public static void playerDying(ServerPlayer player, DamageSource source) {
        guard(() -> {
            if (killingLogger || !core.sessions.isInCombat(player.getUUID())) return;
            core.sessions.onDeath(player.getUUID(), uuid(attackerOf(source)), droppableItems(player));
        });
    }

    public static void slotChanged(ServerPlayer player, int from, int to) {
        guard(() -> {
            if (from == to) return;
            core.sessions.onSlotSwap(player.getUUID(),
                    ItemConverter.convert(player.getInventory().getItem(from), null),
                    ItemConverter.convert(player.getInventory().getItem(to), null));
        });
    }

    /** Food or potion finished, or an item thrown. */
    public static void itemConsumed(ServerPlayer player, String itemId) {
        guard(() -> {
            if (ignored(player)) core.sessions.onActivity(player.getUUID());
            else core.sessions.onItemUsed(player.getUUID(), itemId);
        });
    }

    public static void activity(ServerPlayer player) {
        guard(() -> core.sessions.onActivity(player.getUUID()));
    }

    public static void blockInteraction(ServerPlayer playerOrNull) {
        interacting = playerOrNull;
        if (playerOrNull != null) activity(playerOrNull);
    }

    public static void entitySpawned(Entity entity) {
        if (entity instanceof AbstractArrow arrow && arrow.getOwner() instanceof ServerPlayer shooter) {
            guard(() -> core.sessions.onShot(shooter.getUUID()));
        }
    }

    public static String itemId(ItemStack stack) {
        return ItemConverter.id(stack);
    }

    public static boolean isThrowable(ItemStack stack) {
        return stack.is(Items.ENDER_PEARL) || stack.is(Items.WIND_CHARGE) || stack.is(Items.SPLASH_POTION)
                || stack.is(Items.LINGERING_POTION) || stack.is(Items.EXPERIENCE_BOTTLE);
    }

    public static int armorDurability(LivingEntity entity) {
        int total = 0;
        for (EquipmentSlot slot : EquipmentSlot.values()) {
            if (slot.getType() != EquipmentSlot.Type.HUMANOID_ARMOR) continue;
            ItemStack stack = entity.getItemBySlot(slot);
            if (stack.isDamageableItem()) total += stack.getMaxDamage() - stack.getDamageValue();
        }
        return total;
    }

    // ---- Helpers ----

    private static void guard(Runnable action) {
        if (core == null) return;
        try {
            action.run();
        } catch (RuntimeException e) {
            Constants.LOG.error("PvP Analysis hook failed", e);
        }
    }

    private static boolean ignored(ServerPlayer p) {
        return p.isCreative() || p.isSpectator();
    }

    private static UUID uuid(ServerPlayer p) {
        return p == null ? null : p.getUUID();
    }

    private static ServerPlayer attackerOf(DamageSource source) {
        Entity e = source.getEntity();
        if (e instanceof OwnableEntity pet) e = pet.getOwner();
        if (e == null && source.is(DamageTypes.BAD_RESPAWN_POINT)) e = interacting;
        return e instanceof ServerPlayer p ? p : null;
    }

    private static DamageKind kindOf(DamageSource source) {
        Entity direct = source.getDirectEntity();
        if (source.is(DamageTypes.PLAYER_ATTACK)) return DamageKind.MELEE;
        if (direct instanceof EndCrystal) return DamageKind.CRYSTAL;
        if (source.is(DamageTypes.BAD_RESPAWN_POINT)) return DamageKind.ANCHOR;
        if (direct instanceof AbstractArrow) return DamageKind.RANGED;
        return DamageKind.OTHER;
    }

    private static List<ItemInfo> droppableItems(ServerPlayer player) {
        return player.serverLevel().getGameRules().getBoolean(GameRules.RULE_KEEPINVENTORY)
                ? List.of() : ItemConverter.inventory(player);
    }

    /** Looking around always counts as activity; moving does not while it can be knockback, water or a vehicle. */
    private static void trackMovement(ServerPlayer p) {
        Pose now = new Pose(p.getX(), p.getZ(), p.getYRot(), p.getXRot());
        Pose before = poses.put(p.getUUID(), now);
        if (before == null || before.equals(now)) return;
        boolean looked = before.yaw != now.yaw || before.pitch != now.pitch;
        Long hurt = lastHurt.get(p.getUUID());
        boolean pushed = hurt != null && core.sessions.now() - hurt <= KNOCKBACK_TICKS
                || p.isInWater() || p.isPassenger();
        if (looked || !pushed) core.sessions.onActivity(p.getUUID());
    }

    private static PlayerSnapshot snapshot(UUID id) {
        ServerPlayer p = server.getPlayerList().getPlayer(id);
        return p == null ? new PlayerSnapshot(id.toString(), List.of()) : ItemConverter.snapshot(p);
    }

    private static void notifyPlayer(UUID id, String text) {
        ServerPlayer p = server.getPlayerList().getPlayer(id);
        if (p != null) p.sendSystemMessage(Component.literal(text));
    }
}
