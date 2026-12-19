package dev.pvpanalysis.mc;

import dev.pvpanalysis.Constants;
import dev.pvpanalysis.core.PvpAnalysis;
import dev.pvpanalysis.core.combat.CombatSessionManager;
import dev.pvpanalysis.core.model.ArmorPiece;
import dev.pvpanalysis.core.model.DamageKind;
import dev.pvpanalysis.core.model.DisconnectReason;
import dev.pvpanalysis.core.model.Hit;
import dev.pvpanalysis.core.model.ItemInfo;
import dev.pvpanalysis.core.model.Meal;
import dev.pvpanalysis.core.model.PlayerSnapshot;
import dev.pvpanalysis.core.model.WeaponKind;
import dev.pvpanalysis.core.technique.SpearMatcher;
import dev.pvpanalysis.core.technique.TechniqueDetector;
import dev.pvpanalysis.core.text.Msg;
import dev.pvpanalysis.core.text.Texts;
import dev.pvpanalysis.mixin.PlayerListInvoker;
import dev.pvpanalysis.mixin.ServerCommonPacketListenerImplAccessor;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.Connection;
import net.minecraft.network.DisconnectionDetails;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.OwnableEntity;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.entity.vehicle.MinecartTNT;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;

/**
 * Entry points called by the shared mixins and by the loader adapters. Translates Minecraft objects into core events.
 * A failure in analytics is logged and never breaks the game. Logical server only: in singleplayer the client thread
 * shares these classes, so mixins into code both sides run must check for {@link ServerPlayer} first.
 */
public final class CombatHooks {
    private static final int KNOCKBACK_TICKS = 20;
    /** Moving further than this in one tick is a teleport, not speed. */
    private static final double MAX_STEP = 10;
    /** Items in this tag are spears, whatever their id; empty by default, for datapacks and backport mods. */
    public static final TagKey<Item> SPEARS =
            TagKey.create(Registries.ITEM, ResourceLocation.fromNamespaceAndPath(Constants.MOD_ID, "spears"));
    private static final EquipmentSlot[] ARMOR_SLOTS =
            {EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET};
    /** Vanilla gives sprint knockback only above this attack charge. */
    private static final float SPRINT_HIT_CHARGE = 0.9F;
    private static final Set<String> HEALING_FOODS =
            Set.of("minecraft:golden_apple", "minecraft:enchanted_golden_apple");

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
    private static final Map<UUID, Vec3> positions = new HashMap<>();
    /** Movement during the last tick, blocks per tick. Server-side delta movement is unreliable for players. */
    private static final Map<UUID, Vec3> velocities = new HashMap<>();
    /** Players who popped a totem with no totem left in the offhand, to the tick of the pop. */
    private static final Map<UUID, Long> retotemWatch = new HashMap<>();
    /** Who placed each TNT minecart: a cart set off by a rail or a crash has no attacker of its own. */
    private static final Map<Entity, UUID> cartOwners = new WeakHashMap<>();
    /** The player inside {@code Player.attack} and the attack charge when the swing began. */
    private static ServerPlayer swinging;
    private static float swingCharge;
    private static boolean swingSprint;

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
        positions.clear();
        velocities.clear();
        retotemWatch.clear();
        cartOwners.clear();
        swinging = null;
    }

    public static void serverTick(MinecraftServer s) {
        // Both are only valid inside a vanilla call. If another mod threw out of it, the RETURN hook never ran
        interacting = null;
        swinging = null;
        guard(() -> {
            for (ServerPlayer p : s.getPlayerList().getPlayers()) {
                trackMovement(p);
                trackMotion(p);
            }
            watchRetotems(s);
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
            positions.remove(id);
            velocities.remove(id);
            retotemWatch.remove(id);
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
            double charge = kind == DamageKind.MELEE && swinging == attacker ? swingCharge : Double.NaN;
            if (attacker.isFallFlying()) core.sessions.onGliding(attacker.getUUID());
            core.sessions.onHit(new Hit(attacker.getUUID(), victim.getUUID(), amount, kind,
                    ItemConverter.convert(weapon, null), attacker.fallDistance, armorWear, charge,
                    swinging == attacker && swingSprint, spear, spearRaised,
                    spear ? reach(attacker, victim) : 0, spear ? closingSpeed(attacker, victim) : 0));
        });
    }

    public static void criticalHit(ServerPlayer attacker, Entity target) {
        guard(() -> {
            if (target instanceof ServerPlayer victim && !ignored(attacker) && !ignored(victim)) {
                core.sessions.onCrit(attacker.getUUID(), victim.getUUID());
            }
        });
    }

    /** @param ticksUsingShield how long the victim had held the shield up when it blocked */
    public static void shieldHit(ServerPlayer victim, LivingEntity attacker, boolean disabled, int ticksUsingShield) {
        guard(() -> {
            if (attacker instanceof ServerPlayer a && a != victim && !ignored(a) && !ignored(victim)) {
                core.sessions.onShieldHit(a.getUUID(), victim.getUUID(), disabled,
                        WeaponKind.of(ItemConverter.id(a.getMainHandItem())), ticksUsingShield, a.fallDistance);
            }
        });
    }

    public static void totemPopped(ServerPlayer player, DamageSource source) {
        guard(() -> {
            core.sessions.onTotemPop(player.getUUID(), uuid(attackerOf(source)));
            // A totem still in the offhand (the popped one was in the main hand) leaves nothing to re-totem
            if (!player.getOffhandItem().is(Items.TOTEM_OF_UNDYING)) {
                retotemWatch.put(player.getUUID(), core.sessions.now());
            }
        });
    }

    /** {@code Player.attack} begins; the charge is read before vanilla resets it. */
    public static void swingStarted(ServerPlayer player, float charge, boolean sprinting) {
        swinging = player;
        swingCharge = charge;
        swingSprint = sprinting && charge > SPRINT_HIT_CHARGE;
    }

    public static void swingFinished(ServerPlayer player) {
        if (swinging == player) swinging = null;
    }

    /** Being knocked up is not a jump, and not activity of the player either. */
    public static void leftGround(ServerPlayer player, double rise, double jumpPower) {
        guard(() -> {
            if (!ignored(player) && TechniqueDetector.isJump(rise, jumpPower)) core.sessions.onJump(player.getUUID());
        });
    }

    /** Something other than a hit added to the player's velocity. */
    public static void pushed(ServerPlayer player, Vec3 push) {
        if (!TechniqueDetector.isLunge(push.horizontalDistance())) return;
        guard(() -> {
            if (!ignored(player) && isSpear(player.getMainHandItem())) core.sessions.onSpearLunge(player.getUUID());
        });
    }

    public static void pearlLanded(ServerPlayer player) {
        guard(() -> {
            if (!ignored(player)) core.sessions.onPearlLanded(player.getUUID());
        });
    }

    public static void blockPlaced(ServerPlayer player, BlockPos pos, Block block) {
        guard(() -> {
            if (block != Blocks.COBWEB || ignored(player)) return;
            Vec3 center = Vec3.atCenterOf(pos);
            double nearest = Double.POSITIVE_INFINITY;
            for (UUID id : core.sessions.activeOpponents(player.getUUID())) {
                ServerPlayer o = server.getPlayerList().getPlayer(id);
                if (o != null && o.level() == player.level()) {
                    nearest = Math.min(nearest, Math.sqrt(o.getBoundingBox().distanceToSqr(center)));
                }
            }
            core.sessions.onCobwebPlaced(player.getUUID(), nearest);
        });
    }

    /** Instant health from a potion: drunk or splashed on oneself, or splashed on someone else. */
    public static void instantHeal(ServerPlayer healer, ServerPlayer target) {
        guard(() -> {
            if (ignored(healer) || ignored(target)) return;
            if (healer == target) core.sessions.onHeal(target.getUUID(), healthFraction(target));
            else core.sessions.onHealedOther(healer.getUUID(), target.getUUID());
        });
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

    /** Food or potion finished (its effects are not applied yet), or an item thrown. */
    public static void itemConsumed(ServerPlayer player, String itemId) {
        guard(() -> {
            if (ignored(player)) {
                core.sessions.onActivity(player.getUUID());
                return;
            }
            core.sessions.onItemUsed(player.getUUID(), itemId);
            if (HEALING_FOODS.contains(itemId)) core.sessions.onMeal(player.getUUID(), meal(player));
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
        // Placed by hand on a rail: useItemOn is still running
        if (entity instanceof MinecartTNT && interacting != null) cartOwners.put(entity, interacting.getUUID());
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
        if (e == null && source.getDirectEntity() instanceof MinecartTNT cart && cartOwners.containsKey(cart)) {
            e = server.getPlayerList().getPlayer(cartOwners.get(cart));
        }
        return e instanceof ServerPlayer p ? p : null;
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

    private static void watchRetotems(MinecraftServer s) {
        retotemWatch.entrySet().removeIf(e -> {
            ServerPlayer p = s.getPlayerList().getPlayer(e.getKey());
            if (p == null || !p.isAlive()) return true;
            if (p.getOffhandItem().is(Items.TOTEM_OF_UNDYING)) {
                core.sessions.onTotemEquipped(e.getKey());
                return true;
            }
            return core.sessions.now() - e.getValue() > CombatSessionManager.RETOTEM_MAX_TICKS;
        });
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
        return p == null ? new PlayerSnapshot(id.toString(), List.of()) : ItemConverter.snapshot(p);
    }

    private static void notifyPlayer(UUID id, Msg text) {
        ServerPlayer p = server.getPlayerList().getPlayer(id);
        if (p != null) {
            p.sendSystemMessage(Chat.of(Texts.NOTIFY_PREFIX.of()).withStyle(ChatFormatting.GRAY)
                    .append(Component.literal(" ")).append(Chat.of(text).withStyle(ChatFormatting.WHITE)));
        }
    }
}
