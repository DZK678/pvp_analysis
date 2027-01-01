package dev.pvpanalysis.mc;

import dev.pvpanalysis.Constants;
import dev.pvpanalysis.core.Notifier;
import dev.pvpanalysis.core.PvpAnalysis;
import dev.pvpanalysis.core.combat.OpGearRule;
import dev.pvpanalysis.core.combat.PositionHistory;
import dev.pvpanalysis.core.combat.SwingFilter;
import dev.pvpanalysis.core.combat.VoidReason;
import dev.pvpanalysis.core.model.ArmorPiece;
import dev.pvpanalysis.core.model.CobwebTrap;
import dev.pvpanalysis.core.model.DamageBucket;
import dev.pvpanalysis.core.model.DamageKind;
import dev.pvpanalysis.core.model.DeathCause;
import dev.pvpanalysis.core.model.DebuffThrow;
import dev.pvpanalysis.core.model.DisconnectReason;
import dev.pvpanalysis.core.model.Hit;
import dev.pvpanalysis.core.model.ItemInfo;
import dev.pvpanalysis.core.model.Loadout;
import dev.pvpanalysis.core.model.Meal;
import dev.pvpanalysis.core.model.PlayerSnapshot;
import dev.pvpanalysis.core.model.WeaponKind;
import dev.pvpanalysis.core.review.FightBreakdown;
import dev.pvpanalysis.core.review.SparReport;
import dev.pvpanalysis.core.technique.SpearMatcher;
import dev.pvpanalysis.core.technique.TechniqueDetector;
import dev.pvpanalysis.core.text.Msg;
import dev.pvpanalysis.mixin.PlayerListInvoker;
import dev.pvpanalysis.mixin.ServerCommonPacketListenerImplAccessor;
import dev.pvpanalysis.mixin.ServerPlayerGameModeAccessor;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.Connection;
import net.minecraft.network.DisconnectionDetails;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.tags.TagKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.AreaEffectCloud;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.OwnableEntity;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.entity.projectile.ThrownPotion;
import net.minecraft.world.entity.vehicle.MinecartTNT;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.AxeItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.ShieldItem;
import net.minecraft.world.item.UseAnim;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;
import java.util.function.ObjLongConsumer;

/**
 * Entry points called by the shared mixins and by the loader adapters. Translates Minecraft objects into core events.
 * A failure in analytics is logged and never breaks the game. Logical server only: in singleplayer the client thread
 * shares these classes, so mixins into code both sides run must check for {@link ServerPlayer} first.
 */
public final class CombatHooks {
    private static final int KNOCKBACK_TICKS = 20;
    /** Moving further than this in one tick is a teleport, not speed. */
    private static final double MAX_STEP = PositionHistory.MAX_STEP;
    /**
     * Items in this tag are spears, whatever their id. By default it only includes the optional vanilla tag
     * {@code #minecraft:spears}, which backport mods may fill; data packs can add more.
     */
    public static final TagKey<Item> SPEARS =
            TagKey.create(Registries.ITEM, ResourceLocation.fromNamespaceAndPath(Constants.MOD_ID, "spears"));
    private static final EquipmentSlot[] ARMOR_SLOTS =
            {EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET};
    /** Vanilla gives sprint knockback only above this attack charge. */
    private static final float SPRINT_HIT_CHARGE = 0.9F;
    /** An opponent further away than this cannot punish eating or have been the target of a mace swing. */
    private static final double WINDOW_RANGE = 8;
    /** A swing into the air is a miss only with an opponent this close: the reach of a player, 3, and a half more. */
    private static final double MISS_RANGE = 4.5;
    private static final Set<String> HEALING_FOODS =
            Set.of("minecraft:golden_apple", "minecraft:enchanted_golden_apple");

    private record Pose(double x, double z, float yaw, float pitch) {
    }

    /** What dealt a player's damage, and with what. */
    private record Blow(DamageKind kind, ItemStack weapon, boolean spear, boolean spearRaised) {
    }

    /** A lingering debuff on the ground, with how often it applied its effects to each player. */
    private record DebuffCloud(UUID thrower, DebuffThrow debuff, Map<UUID, Integer> touched) {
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
    private static final Map<UUID, Vec3> positions = new HashMap<>();
    /** Movement during the last tick, blocks per tick. Server-side delta movement is unreliable for players. */
    private static final Map<UUID, Vec3> velocities = new HashMap<>();
    /** Harmful potions in the air that were thrown during a fight. */
    private static final Set<Entity> debuffPotions = Collections.newSetFromMap(new WeakHashMap<>());
    private static final Map<Entity, DebuffCloud> debuffClouds = new WeakHashMap<>();
    /** Cobwebs placed next to an opponent, until the fight ends or the block is gone. */
    private static final Map<GlobalPos, CobwebTrap> cobwebs = new HashMap<>();
    /** Who placed each TNT minecart: a cart set off by a rail or a crash has no attacker of its own. */
    private static final Map<Entity, UUID> cartOwners = new WeakHashMap<>();
    /** The player inside {@code Player.attack} and the attack charge when the swing began. */
    private static ServerPlayer swinging;
    private static float swingCharge;
    private static boolean swingSprint;
    private static Entity swingTarget;
    /** Whether the attack counts for the swing accuracy, decided before it can break the weapon. */
    private static boolean swingWithWeapon;
    private static final PrecisionTracker precision = new PrecisionTracker();
    /** The player an instant damage effect is hurting right now, and its level: it is never an active effect. */
    private static ServerPlayer harmed;
    private static int harmLevel;

    private CombatHooks() {
    }

    public static PvpAnalysis core() {
        return core;
    }

    // ---- Lifecycle (called by loader adapters) ----

    public static void serverStarting(MinecraftServer s, String modVersion) {
        server = s;
        try {
            core = new PvpAnalysis(s.getServerDirectory().resolve("config").resolve(Constants.MOD_ID + ".json"),
                    s.getServerDirectory().resolve(Constants.MOD_ID), System::currentTimeMillis,
                    CombatHooks::snapshot, CombatHooks::killLogger, NOTIFIER, modVersion);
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
        positions.clear();
        velocities.clear();
        debuffPotions.clear();
        debuffClouds.clear();
        cartOwners.clear();
        cobwebs.clear();
        precision.clear();
        swinging = null;
        swingTarget = null;
        harmed = null;
    }

    public static void serverTick(MinecraftServer s) {
        // All are only valid inside a vanilla call. If another mod threw out of it, the RETURN hook never ran
        interacting = null;
        swinging = null;
        swingTarget = null;
        harmed = null;
        guard(() -> {
            for (ServerPlayer p : s.getPlayerList().getPlayers()) {
                if (fake(p)) continue;
                trackMovement(p);
                trackMotion(p);
                trackKit(p);
                checkGear(p, ItemStack.EMPTY);
                if (ignored(p)) core.sessions.cancel(p.getUUID(), VoidReason.GAME_MODE);
            }
            trackCobwebs();
            // The last tick that is over: this one is still being timed
            long nanos = s.getTickTimesNanos()[Math.floorMod(s.getTickCount() - 1, s.getTickTimesNanos().length)];
            if (nanos > 0) core.sessions.onServerTickTime(nanos / 1e6);
            core.tick(s.getTickCount());
            for (ServerPlayer p : s.getPlayerList().getPlayers()) {
                if (!fake(p)) precision.tick(p, core);
            }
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
            positions.remove(id);
            velocities.remove(id);
            precision.remove(id);
        });
        guard(() -> core.spars.onQuit(player.getUUID()));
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
            if (amount <= 0 || fake(victim)) return;
            lastHurt.put(victim.getUUID(), core.sessions.now());
            ServerPlayer attacker = attackerOf(source);
            if (attacker == null || attacker == victim) {
                // Not the death the mod deals to a combat logger
                if (!killingLogger) {
                    core.sessions.onEnvironmentDamage(victim.getUUID(), amount, attacker == victim);
                    // Ender pearls hurt with fall damage too, after resetting the fall distance
                    if (source.is(DamageTypeTags.IS_FALL) && victim.fallDistance > 0) {
                        core.sessions.onFallDamage(victim.getUUID(), amount);
                    }
                    reportHealth(victim);
                }
                checkGear(victim, ItemStack.EMPTY); // a command may have dealt instant damage
                return;
            }
            if (cancelledByGameMode(attacker, victim)) return;
            Blow blow = blow(source, attacker);
            DamageKind kind = blow.kind();
            ItemStack weapon = blow.weapon();
            boolean spear = blow.spear();
            boolean spearRaised = blow.spearRaised();
            double charge = kind == DamageKind.MELEE && swinging == attacker ? swingCharge : Double.NaN;
            if (attacker.isFallFlying()) core.sessions.onGliding(attacker.getUUID());
            for (ServerPlayer p : List.of(attacker, victim)) {
                // Someone who has left can still hurt with what they left behind
                if (!core.sessions.isInCombat(p.getUUID()) && !p.hasDisconnected()) precision.start(p);
            }
            Hit hit = new Hit(attacker.getUUID(), victim.getUUID(), amount, kind,
                    ItemConverter.convert(weapon, null), attacker.fallDistance, armorWear, charge,
                    swinging == attacker && swingSprint, spear, spearRaised,
                    spear ? reach(attacker, victim) : 0, spear ? closingSpeed(attacker, victim) : 0,
                    isConsuming(victim));
            core.sessions.onHit(hit);
            if (kind == DamageKind.MELEE && !spear && swinging == attacker && swingTarget == victim) {
                core.sessions.onDirectHit(hit, precision.reach(attacker, victim, reach(attacker, victim),
                        core.config.get().measureLatency));
            }
            reportHealth(victim);
            // Not left to the next tick: a killing blow drops the victim's gear
            checkGear(attacker, weapon);
            checkGear(victim, ItemStack.EMPTY);
        });
    }

    /** Classifies a hit by another player; used for the hit itself and again when it kills. */
    private static Blow blow(DamageSource source, ServerPlayer attacker) {
        DamageKind kind = kindOf(source);
        ItemStack weapon = source.getWeaponItem();
        // Backports may give spear hits a damage type of their own; thorns also come "directly" from a player
        boolean byHand = kind == DamageKind.MELEE || kind == DamageKind.OTHER
                && source.getDirectEntity() == attacker && !source.is(DamageTypes.THORNS);
        // A raised spear deals damage while it is being used, outside Player.attack. It may be in the offhand, and
        // the damage source only ever names the main hand item
        boolean spearRaised = byHand && swinging != attacker && attacker.isUsingItem()
                && isSpear(attacker.getUseItem());
        if (spearRaised) weapon = attacker.getUseItem();
        ItemStack held = weapon != null ? weapon : attacker.getMainHandItem();
        boolean spear = byHand && isSpear(held);
        if (spear) kind = DamageKind.MELEE;
        if (weapon == null) weapon = kind == DamageKind.MELEE ? held : ItemStack.EMPTY;
        return new Blow(kind, weapon, spear, spearRaised);
    }

    private static DeathCause deathCause(DamageSource source, ServerPlayer victim, ServerPlayer attacker) {
        if (source.is(DamageTypes.FELL_OUT_OF_WORLD)) return DeathCause.VOID;
        if (attacker == victim) return DeathCause.SELF;
        if (source.is(DamageTypeTags.IS_EXPLOSION)) return DeathCause.EXPLOSION;
        Entity direct = source.getDirectEntity();
        if (direct instanceof Projectile) return DeathCause.PROJECTILE;
        if (source.is(DamageTypeTags.IS_FALL)) return DeathCause.FALL;
        if (source.is(DamageTypeTags.IS_FIRE) || source.is(DamageTypes.LAVA)) return DeathCause.FIRE_LAVA;
        Entity by = source.getEntity();
        if (by instanceof LivingEntity && (!(by instanceof Player) || by instanceof ServerPlayer p && fake(p))) {
            return DeathCause.MOB;
        }
        if (by instanceof ServerPlayer && direct == by && !source.is(DamageTypes.THORNS)) {
            return DeathCause.PLAYER_MELEE;
        }
        return DeathCause.OTHER;
    }

    private static void reportHealth(ServerPlayer player) {
        // At 0 a totem or the death follows, and each reports for itself
        if (player.getHealth() > 0) core.sessions.onHealth(player.getUUID(), healthFraction(player));
    }

    public static void anchorCharged(ServerPlayer player) {
        guard(() -> {
            if (!ignored(player) && !fake(player)) core.sessions.onAnchorCharged(player.getUUID());
        });
    }

    public static void criticalHit(ServerPlayer attacker, Entity target) {
        guard(() -> {
            if (target instanceof ServerPlayer victim && !fake(attacker) && !fake(victim)
                    && !ignored(attacker) && !ignored(victim)) {
                core.sessions.onCrit(attacker.getUUID(), victim.getUUID());
            }
        });
    }

    /** @param ticksUsingShield how long the victim had held the shield up when it blocked */
    public static void shieldHit(ServerPlayer victim, LivingEntity attacker, boolean disabled, int ticksUsingShield) {
        guard(() -> {
            if (attacker instanceof ServerPlayer a && a != victim && !fake(a) && !fake(victim)
                    && !cancelledByGameMode(a, victim)) {
                core.sessions.onShieldHit(a.getUUID(), victim.getUUID(), disabled,
                        WeaponKind.of(ItemConverter.id(a.getMainHandItem())), ticksUsingShield, a.fallDistance);
            }
        });
    }

    public static void totemPopped(ServerPlayer player, DamageSource source) {
        guard(() -> {
            if (fake(player)) return;
            // The popped totem is already gone. One still in the other hand leaves nothing to re-totem
            core.sessions.onTotemPop(player.getUUID(), uuid(attackerOf(source)),
                    !holdsTotem(player) && hasTotem(player));
            reportHealth(player);
        });
    }

    /**
     * The client swung the main hand. Only a falling mace swing is of interest, and it is no activity: the AFK check
     * must not see it.
     */
    public static void swung(ServerPlayer player) {
        guard(() -> {
            if (ignored(player) || fake(player)) return;
            UUID id = player.getUUID();
            if (core.sessions.isInCombat(id)
                    && WeaponKind.of(ItemConverter.id(player.getMainHandItem())) == WeaponKind.MACE
                    && core.sessions.wantsMaceSwing(id, player.fallDistance)) {
                core.sessions.onMaceSwing(id, opponentsInReach(player));
            }
        });
    }

    /**
     * The same swing for the swing accuracy: a miss when nothing explains it and an opponent stood right there. No
     * activity either, nor is anything else down to {@link #sprintStarted}.
     */
    public static void checkAirSwing(ServerPlayer player) {
        withSwings(player, (swings, now) -> {
            if (!swings.isAirSwing(now, ((ServerPlayerGameModeAccessor) player.gameMode).pvpAnalysis$isDestroyingBlock())
                    || !core.sessions.isInCombat(player.getUUID()) || !isMeleeWeapon(player.getMainHandItem())
                    || !facesOpponent(player)) return;
            swings.missed(now);
            core.sessions.onSwingMiss(player.getUUID());
        });
    }

    /** The client attacked or used something; its swing follows. */
    public static void swingExplained(ServerPlayer player) {
        withSwings(player, SwingFilter::reason);
    }

    public static void playerAction(ServerPlayer player, ServerboundPlayerActionPacket.Action action) {
        withSwings(player, (swings, now) -> {
            switch (action) {
                case START_DESTROY_BLOCK -> swings.digStarted(now);
                case STOP_DESTROY_BLOCK -> swings.digFinished(now);
                case ABORT_DESTROY_BLOCK -> swings.digAborted();
                case DROP_ITEM, DROP_ALL_ITEMS -> swings.reason(now);
                default -> { // sent without a swing
                }
            }
        });
    }

    /** The server shows the player a swing of their own, which the client will report back. */
    public static void swingShown(ServerPlayer player) {
        withSwings(player, SwingFilter::echoExpected);
    }

    public static void menuClicked(ServerPlayer player) {
        withSwings(player, (swings, now) -> {
            if (swings.menuClicked(now)) core.sessions.onSwingMissTakenBack(player.getUUID());
        });
    }

    public static void sprintStarted(ServerPlayer player) {
        guard(() -> {
            if (!ignored(player) && !fake(player)) core.sessions.onSprintStart(player.getUUID());
        });
    }

    private static void withSwings(ServerPlayer player, ObjLongConsumer<SwingFilter> action) {
        guard(() -> {
            if (!ignored(player) && !fake(player) && player.connection instanceof CombatConnection c) {
                action.accept(c.pvpAnalysis$swings(), core.sessions.now());
            }
        });
    }

    /** Food or drink was finished; {@link #itemConsumed} is shared with thrown items, so it cannot tell. */
    public static void useFinished(ServerPlayer player) {
        guard(() -> {
            if (!ignored(player) && !fake(player)) core.sessions.onConsumeFinished(player.getUUID());
        });
    }

    /** {@code Player.attack} begins; the charge is read before vanilla resets it. */
    public static void swingStarted(ServerPlayer player, Entity target, float charge, boolean sprinting) {
        swinging = player;
        swingCharge = charge;
        swingSprint = sprinting && charge > SPRINT_HIT_CHARGE;
        swingTarget = target;
        swingWithWeapon = false;
        guard(() -> swingWithWeapon = isMeleeWeapon(player.getMainHandItem()));
    }

    public static void swingFinished(ServerPlayer player) {
        if (swinging != player) return;
        Entity target = swingTarget;
        swinging = null;
        swingTarget = null;
        guard(() -> {
            if (swingWithWeapon && target instanceof ServerPlayer victim && !fake(player) && !fake(victim)
                    && !ignored(player) && !ignored(victim)) {
                core.sessions.onSwingAttack(player.getUUID(), victim.getUUID());
            }
        });
    }

    /** Being knocked up is not a jump, and not activity of the player either. */
    public static void leftGround(ServerPlayer player, double rise, double jumpPower) {
        guard(() -> {
            if (!ignored(player) && !fake(player) && TechniqueDetector.isJump(rise, jumpPower)) {
                core.sessions.onJump(player.getUUID());
            }
        });
    }

    /** Something other than a hit added to the player's velocity. */
    public static void pushed(ServerPlayer player, Vec3 push) {
        if (!TechniqueDetector.isLunge(push.horizontalDistance())) return;
        guard(() -> {
            if (!ignored(player) && !fake(player) && isSpear(player.getMainHandItem())) {
                core.sessions.onSpearLunge(player.getUUID());
            }
        });
    }

    public static void pearlLanded(ServerPlayer player) {
        guard(() -> {
            precision.teleported(player.getUUID());
            if (!ignored(player) && !fake(player)) core.sessions.onPearlLanded(player.getUUID());
        });
    }

    public static void blockPlaced(ServerPlayer player, BlockPos pos, Block block) {
        guard(() -> {
            if (block != Blocks.COBWEB) return;
            GlobalPos web = GlobalPos.of(player.level().dimension(), pos.immutable());
            cobwebs.remove(web); // a web stood here before and was broken
            if (ignored(player) || fake(player)) return;
            Vec3 center = Vec3.atCenterOf(pos);
            double nearest = Double.POSITIVE_INFINITY;
            for (UUID id : core.sessions.activeOpponents(player.getUUID())) {
                ServerPlayer o = server.getPlayerList().getPlayer(id);
                if (o != null && o.level() == player.level()) {
                    nearest = Math.min(nearest, Math.sqrt(o.getBoundingBox().distanceToSqr(center)));
                }
            }
            CobwebTrap trap = core.sessions.onCobwebPlaced(player.getUUID(), nearest);
            if (trap != null) cobwebs.put(web, trap);
        });
    }

    /** Instant health from a potion: drunk or splashed on oneself, or splashed on someone else. */
    public static void instantHeal(ServerPlayer healer, ServerPlayer target) {
        guard(() -> {
            if (fake(healer) || fake(target) || ignored(healer) || ignored(target)) return;
            if (healer == target) core.sessions.onHeal(target.getUUID(), healthFraction(target));
            else core.sessions.onHealedOther(healer.getUUID(), target.getUUID());
        });
    }

    public static void instantDamageStarted(ServerPlayer target, int amplifier) {
        harmed = target;
        harmLevel = amplifier + 1;
    }

    public static void instantDamageFinished() {
        harmed = null;
    }

    public static void gameModeChanged(ServerPlayer player) {
        guard(() -> {
            if (ignored(player)) core.sessions.cancel(player.getUUID(), VoidReason.GAME_MODE);
        });
    }

    /** Called right before the inventory is dropped. */
    public static void playerDying(ServerPlayer player, DamageSource source) {
        guard(() -> {
            if (killingLogger || fake(player) || !core.sessions.isInCombat(player.getUUID())) return;
            if (source.is(DamageTypes.GENERIC_KILL)) {
                core.sessions.cancel(player.getUUID(), VoidReason.KILL_COMMAND);
                return;
            }
            if (source.is(DamageTypeTags.BYPASSES_INVULNERABILITY)) core.sessions.onUnstoppableDeath(player.getUUID());
            ServerPlayer attacker = attackerOf(source);
            DamageBucket killingBlow = null;
            if (attacker != null && attacker != player) {
                Blow blow = blow(source, attacker);
                killingBlow = DamageBucket.of(blow.kind(), ItemConverter.convert(blow.weapon(), null), blow.spear());
            }
            core.sessions.onDeath(player.getUUID(), uuid(attacker), droppableItems(player),
                    deathCause(source, player, attacker), killingBlow);
        });
    }

    public static void slotChanged(ServerPlayer player, int from, int to) {
        guard(() -> {
            if (from == to || fake(player)) return;
            core.sessions.onSlotSwap(player.getUUID(),
                    ItemConverter.convert(player.getInventory().getItem(from), null),
                    ItemConverter.convert(player.getInventory().getItem(to), null));
        });
    }

    /** Food or potion finished (its effects are not applied yet), or an item thrown. */
    public static void itemConsumed(ServerPlayer player, String itemId) {
        guard(() -> {
            if (fake(player)) return;
            if (ignored(player)) {
                core.sessions.onActivity(player.getUUID());
                return;
            }
            core.sessions.onItemUsed(player.getUUID(), itemId);
            if (HEALING_FOODS.contains(itemId)) core.sessions.onMeal(player.getUUID(), meal(player));
        });
    }

    public static void activity(ServerPlayer player) {
        guard(() -> {
            if (!fake(player)) core.sessions.onActivity(player.getUUID());
        });
    }

    public static void blockInteraction(ServerPlayer playerOrNull) {
        interacting = playerOrNull;
        if (playerOrNull != null) activity(playerOrNull);
    }

    public static void entitySpawned(Entity entity) {
        if (entity instanceof AbstractArrow arrow && arrow.getOwner() instanceof ServerPlayer shooter) {
            guard(() -> {
                if (!fake(shooter)) core.sessions.onShot(shooter.getUUID());
            });
        }
        if (entity instanceof ThrownPotion potion && potion.getOwner() instanceof ServerPlayer thrower) {
            guard(() -> {
                if (!ignored(thrower) && core.sessions.isInCombat(thrower.getUUID())
                        && DebuffPotions.isDebuff(DebuffPotions.effects(potion.getItem()))) debuffPotions.add(potion);
            });
        }
        // Only a player's right click brings a crystal during useItemOn
        ServerPlayer placer = interacting;
        if (entity instanceof EndCrystal && placer != null) {
            guard(() -> {
                if (!ignored(placer) && !fake(placer)) core.sessions.onCrystalPlaced(placer.getUUID());
            });
        }
        // Placed by hand on a rail: useItemOn is still running
        if (entity instanceof MinecartTNT && interacting != null) cartOwners.put(entity, interacting.getUUID());
    }

    /**
     * A splash potion bursts; its effects are not applied yet.
     *
     * @param direct the entity it hit, which gets the full effect; null when it hit a block
     */
    public static void potionSplashed(ThrownPotion potion, Entity direct) {
        guard(() -> {
            if (!debuffPotions.remove(potion) || !(potion.getOwner() instanceof ServerPlayer thrower)) return;
            Set<UUID> opponents = core.sessions.activeOpponents(thrower.getUUID());
            if (opponents.isEmpty()) return; // everyone left or died while it was in the air
            double opponent = 0;
            double self = 0;
            boolean bystander = false;
            for (ServerPlayer p : server.getPlayerList().getPlayers()) {
                if (ignored(p)) continue;
                double dose = DebuffPotions.splashDose(potion, p, p == direct);
                if (p == thrower) self = dose;
                else if (opponents.contains(p.getUUID())) opponent = Math.max(opponent, dose);
                else bystander |= dose > 0;
            }
            // Aimed at someone outside this fight: neither a hit nor a miss
            if (bystander && opponent == 0 && self == 0) return;
            core.sessions.onDebuffSplash(thrower.getUUID(), opponent, self);
        });
    }

    /** A lingering potion leaves its cloud. */
    public static void potionCloud(ThrownPotion potion, Entity cloud) {
        guard(() -> {
            if (!debuffPotions.remove(potion) || !(potion.getOwner() instanceof ServerPlayer thrower)
                    || core.sessions.activeOpponents(thrower.getUUID()).isEmpty()) return;
            DebuffThrow debuff = core.sessions.onDebuffCloud(thrower.getUUID());
            if (debuff != null) debuffClouds.put(cloud, new DebuffCloud(thrower.getUUID(), debuff, new HashMap<>()));
        });
    }

    /** A lingering cloud is about to apply its effects to a player. */
    public static void cloudTouched(AreaEffectCloud cloud, ServerPlayer player) {
        guard(() -> {
            DebuffCloud c = debuffClouds.get(cloud);
            if (c == null || ignored(player)) return;
            UUID id = player.getUUID();
            boolean self = id.equals(c.thrower);
            if (!self && !core.sessions.activeOpponents(c.thrower).contains(id)) return;
            int times = c.touched.merge(id, 1, Integer::sum);
            if (self) c.debuff.reachedSelf(times);
            else c.debuff.reachedOpponent(times);
        });
    }

    public static String itemId(ItemStack stack) {
        return ItemConverter.id(stack);
    }

    public static boolean isThrowable(ItemStack stack) {
        return stack.is(Items.ENDER_PEARL) || stack.is(Items.WIND_CHARGE) || stack.is(Items.SPLASH_POTION)
                || stack.is(Items.LINGERING_POTION) || stack.is(Items.EXPERIENCE_BOTTLE);
    }

    /** The four armour slots right now. */
    public static ArmorPiece[] armor(LivingEntity entity) {
        ArmorPiece[] pieces = new ArmorPiece[ARMOR_SLOTS.length];
        for (int i = 0; i < pieces.length; i++) {
            ItemStack stack = entity.getItemBySlot(ARMOR_SLOTS[i]);
            pieces[i] = stack.isEmpty() ? ArmorPiece.NONE
                    : new ArmorPiece(stack.getItem(), stack.getDamageValue(), stack.isDamageableItem() ? stack.getMaxDamage() : 0);
        }
        return pieces;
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

    /**
     * A fake player is treated like a mob. Kept apart from {@link #ignored}, which cancels the running fight of
     * whoever it touches.
     */
    private static boolean fake(ServerPlayer p) {
        return core.config.get().ignoreFakePlayers && FakePlayers.isFake(p);
    }

    private static boolean ignored(ServerPlayer p) {
        return p.isCreative() || p.isSpectator();
    }

    /** A hit by or on a player in Creative or Spectator is not PvP, and ends the fight it lands in. */
    private static boolean cancelledByGameMode(ServerPlayer attacker, ServerPlayer victim) {
        ServerPlayer admin = ignored(attacker) ? attacker : ignored(victim) ? victim : null;
        if (admin == null) return false;
        core.sessions.cancel(victim.getUUID(), VoidReason.GAME_MODE, admin.getScoreboardName());
        core.sessions.cancel(admin.getUUID(), VoidReason.GAME_MODE);
        return true;
    }

    /** @param weapon what the player has just hit with; the main hand is always checked */
    private static void checkGear(ServerPlayer p, ItemStack weapon) {
        UUID id = p.getUUID();
        if (!core.config.get().ignoreOpGear || !core.sessions.isInCombat(id) || core.sessions.isVoid(id)) return;
        Loadout loadout = Loadouts.read(p, weapon);
        if (p == harmed) loadout.effects().put(MobEffects.HARM.getRegisteredName(), harmLevel);
        VoidReason reason = OpGearRule.check(loadout, core.config.get());
        if (reason != null) core.sessions.markVoid(id, reason);
    }

    private static UUID uuid(ServerPlayer p) {
        return p == null ? null : p.getUUID();
    }

    /** The player behind the damage; null when there is none, or only a fake one. */
    private static ServerPlayer attackerOf(DamageSource source) {
        Entity e = source.getEntity();
        if (e instanceof OwnableEntity pet) e = pet.getOwner();
        if (e == null && source.is(DamageTypes.BAD_RESPAWN_POINT)) e = interacting;
        if (e == null && source.getDirectEntity() instanceof MinecartTNT cart && cartOwners.containsKey(cart)) {
            e = server.getPlayerList().getPlayer(cartOwners.get(cart));
        }
        return e instanceof ServerPlayer p && !fake(p) ? p : null;
    }

    private static DamageKind kindOf(DamageSource source) {
        Entity direct = source.getDirectEntity();
        if (source.is(DamageTypes.PLAYER_ATTACK)) return DamageKind.MELEE;
        if (direct instanceof EndCrystal) return DamageKind.CRYSTAL;
        if (direct instanceof MinecartTNT) return DamageKind.CART;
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

    /** Velocity from positions, plus the gliding and ground state the detector needs. */
    private static void trackMotion(ServerPlayer p) {
        UUID id = p.getUUID();
        Vec3 now = p.position();
        Vec3 before = positions.put(id, now);
        Vec3 step = before == null ? Vec3.ZERO : now.subtract(before);
        velocities.put(id, step.lengthSqr() > MAX_STEP * MAX_STEP ? Vec3.ZERO : step);
        if (p.isFallFlying()) core.sessions.onGliding(id);
        else if (p.onGround()) core.sessions.onGrounded(id);
    }

    /** Opponents standing in a watched cobweb, by the same test vanilla uses to slow them down. */
    private static void trackCobwebs() {
        cobwebs.entrySet().removeIf(e -> {
            CobwebTrap trap = e.getValue();
            Set<UUID> opponents = core.sessions.activeOpponents(trap.owner);
            if (opponents.isEmpty()) return true;
            AABB box = new AABB(e.getKey().pos());
            for (UUID id : opponents) {
                ServerPlayer o = server.getPlayerList().getPlayer(id);
                if (o == null || o.level().dimension() != e.getKey().dimension()
                        || !o.getBoundingBox().deflate(1e-7).intersects(box)) continue;
                if (!o.level().getBlockState(e.getKey().pos()).is(Blocks.COBWEB)) return true;
                core.sessions.onInCobweb(trap, id);
            }
            return false;
        });
    }

    /** The shield and the axe within reach, health and latency, and the spare totem after a pop. */
    private static void trackKit(ServerPlayer p) {
        UUID id = p.getUUID();
        if (!core.sessions.isInCombat(id)) return;
        Inventory inventory = p.getInventory();
        boolean shield = isShield(p.getOffhandItem());
        boolean axe = isAxe(p.getOffhandItem());
        for (int i = 0; i < Inventory.getSelectionSize(); i++) {
            shield |= isShield(inventory.getItem(i));
            axe |= isAxe(inventory.getItem(i));
        }
        core.sessions.onKit(id, shield, axe);
        if (p.isAlive()) {
            core.sessions.onVitals(id, healthFraction(p), p.connection.latency());
            trackExposure(p);
        }
        if (p.isAlive() && core.sessions.awaitsRetotem(id) && holdsTotem(p)) core.sessions.onTotemEquipped(id);
    }

    /** Eating, water, the totem and the fall of a mace swing, for the diagnostics. */
    private static void trackExposure(ServerPlayer p) {
        UUID id = p.getUUID();
        if (core.sessions.onConsuming(id, isConsuming(p) ? p.getTicksUsingItem() : -1)) {
            core.sessions.onConsumingSeen(id, opponentsInReach(p));
        }
        boolean inWater = p.isInWater();
        if (inWater) core.sessions.onWater(id);
        // The inventory is only searched when the core has found the player in danger without a totem in hand
        if (core.sessions.onTotemCheck(id, holdsTotem(p))) core.sessions.onTotemless(id, hasTotem(p));
        core.sessions.onFalling(id, inWater || p.onGround());
    }

    private static boolean isConsuming(ServerPlayer p) {
        if (!p.isUsingItem()) return false;
        UseAnim animation = p.getUseItem().getUseAnimation();
        return animation == UseAnim.EAT || animation == UseAnim.DRINK;
    }

    /** Active opponents close enough to do something about a moment of weakness. */
    private static Set<UUID> opponentsInReach(ServerPlayer p) {
        Set<UUID> near = new HashSet<>();
        for (UUID id : core.sessions.activeOpponents(p.getUUID())) {
            ServerPlayer o = server.getPlayerList().getPlayer(id);
            if (o != null && o.level() == p.level() && o.distanceToSqr(p) <= WINDOW_RANGE * WINDOW_RANGE) near.add(id);
        }
        return near;
    }

    /** An active opponent within {@link #MISS_RANGE}, not behind the player's back. */
    private static boolean facesOpponent(ServerPlayer p) {
        Vec3 eye = p.getEyePosition();
        Vec3 look = p.getLookAngle();
        for (UUID id : core.sessions.activeOpponents(p.getUUID())) {
            ServerPlayer o = server.getPlayerList().getPlayer(id);
            if (o != null && o.isAlive() && o.level() == p.level()
                    && o.getBoundingBox().distanceToSqr(eye) <= MISS_RANGE * MISS_RANGE
                    && o.getBoundingBox().getCenter().subtract(eye).dot(look) > 0) return true;
        }
        return false;
    }

    /** What the swing accuracy is measured with. */
    private static boolean isMeleeWeapon(ItemStack stack) {
        return WeaponKind.of(ItemConverter.id(stack)).isMelee() && !isSpear(stack);
    }

    private static boolean isShield(ItemStack stack) {
        return stack.getItem() instanceof ShieldItem;
    }

    private static boolean isAxe(ItemStack stack) {
        return stack.getItem() instanceof AxeItem
                || !stack.isEmpty() && WeaponKind.of(ItemConverter.id(stack)) == WeaponKind.AXE;
    }

    private static boolean holdsTotem(ServerPlayer p) {
        return p.getMainHandItem().is(Items.TOTEM_OF_UNDYING) || p.getOffhandItem().is(Items.TOTEM_OF_UNDYING);
    }

    /** Anywhere in the inventory, or on the cursor while it is being moved. */
    private static boolean hasTotem(ServerPlayer p) {
        return p.getInventory().contains(s -> s.is(Items.TOTEM_OF_UNDYING))
                || p.containerMenu.getCarried().is(Items.TOTEM_OF_UNDYING);
    }

    private static boolean isSpear(ItemStack stack) {
        return !stack.isEmpty() && (stack.is(SPEARS)
                || SpearMatcher.matches(ItemConverter.id(stack), core.config.get().spearItemPatterns));
    }

    /** From the attacker's eyes to the victim's hitbox, as vanilla measures reach. */
    private static double reach(ServerPlayer attacker, ServerPlayer victim) {
        return Math.sqrt(victim.getBoundingBox().distanceToSqr(attacker.getEyePosition()));
    }

    /** Blocks per second the two are approaching each other. */
    private static double closingSpeed(ServerPlayer attacker, ServerPlayer victim) {
        Vec3 towards = victim.position().subtract(attacker.position());
        double length = towards.length();
        if (length < 1e-6) return 0;
        Vec3 relative = velocities.getOrDefault(attacker.getUUID(), Vec3.ZERO)
                .subtract(velocities.getOrDefault(victim.getUUID(), Vec3.ZERO));
        return relative.dot(towards) / length * 20;
    }

    private static double healthFraction(LivingEntity e) {
        return e.getMaxHealth() <= 0 ? 0 : e.getHealth() / e.getMaxHealth();
    }

    /** The food the player is finishing right now, read from its components. */
    private static Meal meal(ServerPlayer p) {
        FoodProperties food = p.getUseItem().get(DataComponents.FOOD);
        double absorption = 0;
        if (food != null) {
            for (FoodProperties.PossibleEffect e : food.effects()) {
                MobEffectInstance effect = e.effect();
                if (effect.is(MobEffects.ABSORPTION)) absorption = 4 * (effect.getAmplifier() + 1);
            }
        }
        return new Meal(healthFraction(p), p.getAbsorptionAmount(), p.getFoodData().getFoodLevel(),
                p.getFoodData().getSaturationLevel(), absorption, food == null ? 0 : food.nutrition(),
                food == null ? 0 : food.saturation());
    }

    private static PlayerSnapshot snapshot(UUID id) {
        ServerPlayer p = server.getPlayerList().getPlayer(id);
        return p == null ? PlayerSnapshot.offline(id) : ItemConverter.snapshot(p);
    }

    /** Chat to online players; everything sent to someone else is dropped. */
    private static final Notifier NOTIFIER = new Notifier() {
        @Override
        public void message(UUID to, Msg text) {
            send(to, Chat.notification(text));
        }

        @Override
        public void sparInvite(UUID to, String from) {
            send(to, Chat.sparInvite(from));
        }

        @Override
        public void sparReport(UUID to, SparReport report) {
            send(to, Chat.header(report.header()));
            for (FightBreakdown.Line l : report.lines()) send(to, Chat.line(l.label(), l.value()));
            for (Msg tip : report.advice()) send(to, Chat.tip(tip));
        }

        private void send(UUID to, Component text) {
            ServerPlayer p = server.getPlayerList().getPlayer(to);
            if (p != null) p.sendSystemMessage(text);
        }
    };
}
