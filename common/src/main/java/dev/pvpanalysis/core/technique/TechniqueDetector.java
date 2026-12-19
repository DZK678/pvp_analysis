package dev.pvpanalysis.core.technique;

import dev.pvpanalysis.core.config.PvpConfig;
import dev.pvpanalysis.core.model.DamageKind;
import dev.pvpanalysis.core.model.Hit;
import dev.pvpanalysis.core.model.ItemInfo;
import dev.pvpanalysis.core.model.WeaponKind;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * Tick-level pattern matcher. Keeps short-lived per-player history independent of combat sessions, so openers
 * (a wind charge or shield break before the first damage) are recognised too.
 */
public final class TechniqueDetector {
    private static final long NEVER = Long.MIN_VALUE / 2;

    private static final class State {
        long swapTick = NEVER;
        ItemInfo swapFrom = ItemInfo.EMPTY;
        ItemInfo swapTo = ItemInfo.EMPTY;
        boolean swapCounted;

        long hitTick = NEVER;
        UUID hitVictim;
        WeaponKind hitWeapon = WeaponKind.OTHER;
        boolean hitCounted;

        long breakTick = NEVER;
        UUID breakVictim;
        boolean slamCounted;
        boolean punishCounted;
        boolean breakPunished;

        long windChargeTick = NEVER;

        long glideTick = NEVER;
        long groundTick = NEVER;
        long pearlTick = NEVER;
        long smashTick = NEVER;
        boolean chainCounted;

        long spearTick = NEVER;
        UUID spearVictim;
        long spearHitTick = NEVER;
        /** The last spear hit has been credited with a lunge. */
        boolean spearHitLunged;
        /** The last push by a spear that has not led to a hit yet. */
        long lungeTick = NEVER;

        long meleeHurtTick = NEVER;
        boolean jumpResetCounted;
    }

    /** Half the gap between a jump (0.42) and the strongest knockback of a hit (0.4). */
    private static final double JUMP_TOLERANCE = 0.01;
    private static final double MIN_LUNGE_PUSH = 0.25;

    private final Supplier<PvpConfig> config;
    private final Map<UUID, State> states = new HashMap<>();

    public TechniqueDetector(Supplier<PvpConfig> config) {
        this.config = config;
    }

    private State state(UUID player) {
        return states.computeIfAbsent(player, k -> new State());
    }

    public void forget(UUID player) {
        states.remove(player);
    }

    public List<Technique> onSlotSwap(UUID player, long tick, ItemInfo from, ItemInfo to) {
        State s = state(player);
        s.swapTick = tick;
        s.swapFrom = from;
        s.swapTo = to;
        s.swapCounted = false;
        // hit -> swap order; only a hit with the mace itself counts
        if (!s.hitCounted && s.hitWeapon == WeaponKind.MACE && within(tick, s.hitTick, config.get().techniques.breachSwapTicks)
                && from.isBreachMace() && isOtherWeapon(to)) {
            s.hitCounted = true;
            s.swapCounted = true;
            return List.of(Technique.BREACH_SWAP);
        }
        return List.of();
    }

    public void onWindCharge(UUID player, long tick) {
        state(player).windChargeTick = tick;
    }

    /** The player is gliding with an elytra this tick. */
    public void onGliding(UUID player, long tick) {
        state(player).glideTick = tick;
    }

    /** The player stands on the ground this tick. Only matters for players with history, so it never allocates. */
    public void onGrounded(UUID player, long tick) {
        State s = states.get(player);
        if (s != null) s.groundTick = tick;
    }

    /** An ender pearl just teleported the player. */
    public void onPearlLanded(UUID player, long tick) {
        state(player).pearlTick = tick;
    }

    /**
     * Tells a jump from knockback: vanilla treats leaving the ground upwards in any way as a jump. The first tick of
     * a jump lifts the player by exactly the jump power (0.42 without effects), a hit by 0.4 at most.
     *
     * @param rise how far the player moved up in the first tick off the ground
     */
    public static boolean isJump(double rise, double jumpPower) {
        return Math.abs(rise - jumpPower) < JUMP_TOLERANCE;
    }

    /**
     * Tells a spear lunge from a sprint jump, the only push vanilla gives a player in the same way: the jump adds 0.2
     * blocks per tick, the weakest lunge 0.458 when looking level.
     */
    public static boolean isLunge(double horizontalPush) {
        return horizontalPush > MIN_LUNGE_PUSH;
    }

    /**
     * A spear pushed the player forward. The push comes with every jab of a Lunge spear, so it only counts together
     * with a hit: the same jab (either may come first) or the next one within {@code spearLungeHitTicks}.
     *
     * @return true when the jab that caused it has already hit someone; a later hit is found by {@link #onHit}
     */
    public boolean onSpearLunge(UUID player, long tick) {
        State s = state(player);
        if (s.spearHitTick == tick && !s.spearHitLunged) {
            s.spearHitLunged = true;
            return true;
        }
        s.lungeTick = tick;
        return false;
    }

    /** @return true when the jump is a jump-reset of the melee hit just taken (counted once per hit) */
    public boolean onJump(UUID player, long tick) {
        State s = states.get(player);
        int window = config.get().techniques.jumpResetTicks;
        if (s == null || s.jumpResetCounted || !within(tick, s.meleeHurtTick, window)) return false;
        s.jumpResetCounted = true;
        return true;
    }

    /** True when holding the shield up this long before the block makes it a parry. */
    public boolean isParry(int ticksUsingShield) {
        PvpConfig.Techniques t = config.get().techniques;
        return ticksUsingShield >= t.shieldParryMinTicks && ticksUsingShield <= t.shieldParryMaxTicks;
    }

    /** A falling mace smash, the kind a shield block turns into a Mace Block. */
    public boolean isSmash(WeaponKind weapon, double fallDistance) {
        return weapon == WeaponKind.MACE && fallDistance > config.get().techniques.minSlamFallDistance;
    }

    /** The attacker disabled the victim's shield. Only axes open a Stun Slam / Shield Punish window. */
    public void onShieldDisabled(UUID attacker, UUID victim, long tick, WeaponKind weapon) {
        if (weapon != WeaponKind.AXE) return;
        State s = state(attacker);
        s.breakTick = tick;
        s.breakVictim = victim;
        s.slamCounted = false;
        s.punishCounted = false;
        s.breakPunished = false;
    }

    /** True when the attacker disabled this victim's shield moments ago (used to credit fight openers). */
    public boolean recentlyDisabledShield(UUID attacker, UUID victim, long tick) {
        State s = states.get(attacker);
        return s != null && victim.equals(s.breakVictim) && within(tick, s.breakTick, config.get().techniques.stunSlamTicks);
    }

    public List<Technique> onHit(Hit hit, long tick) {
        UUID attacker = hit.attacker();
        UUID victim = hit.victim();
        if (hit.kind() == DamageKind.CRYSTAL) return List.of(Technique.CRYSTAL_BURST);
        if (hit.kind() == DamageKind.ANCHOR) return List.of(Technique.ANCHOR_BURST);
        if (hit.kind() == DamageKind.CART) return List.of(Technique.CART_BURST);
        if (hit.kind() != DamageKind.MELEE) return List.of();

        PvpConfig.Techniques t = config.get().techniques;
        State s = state(attacker);
        List<Technique> found = new ArrayList<>(2);

        s.hitTick = tick;
        s.hitVictim = victim;
        s.hitWeapon = hit.weapon().weaponKind();
        s.hitCounted = false;

        State v = state(victim);
        v.meleeHurtTick = tick;
        v.jumpResetCounted = false;

        // swap -> hit order
        if (!s.swapCounted && s.hitWeapon == WeaponKind.MACE && within(tick, s.swapTick, t.breachSwapTicks)
                && isOtherWeapon(s.swapFrom) && s.swapTo.isBreachMace()) {
            s.swapCounted = true;
            s.hitCounted = true;
            found.add(Technique.BREACH_SWAP);
        }

        if (hit.spear()) {
            if (!hit.spearRaised() && hit.distance() >= t.spearJabMinDistance) found.add(Technique.SPEAR_JAB);
            // A raised spear only deals damage above the speed its own mod demands, so it is a charge at any speed
            if (hit.spearRaised() || hit.closingSpeed() >= t.spearChargeMinSpeed) found.add(Technique.SPEAR_CHARGE);
            s.spearTick = tick;
            s.spearVictim = victim;
            if (s.spearHitTick != tick) s.spearHitLunged = false; // one jab may hit several players
            s.spearHitTick = tick;
            if (!s.spearHitLunged && within(tick, s.lungeTick, t.spearLungeHitTicks)) {
                s.spearHitLunged = true;
                s.lungeTick = NEVER;
                found.add(Technique.SPEAR_LUNGE);
            }
        } else if (s.hitWeapon == WeaponKind.MACE) {
            if (victim.equals(s.spearVictim) && within(tick, s.spearTick, t.spearMaceComboTicks)) {
                s.spearTick = NEVER;
                found.add(Technique.SPEAR_MACE_COMBO);
            }
            if (within(tick, s.pearlTick, t.pearlMaceTicks)) {
                s.pearlTick = NEVER;
                found.add(Technique.PEARL_MACE);
            }
        }

        if (isSmash(s.hitWeapon, hit.fallDistance())) {
            if (within(tick, s.windChargeTick, t.windChargeTicks)) {
                s.windChargeTick = NEVER;
                found.add(Technique.WIND_CHARGE_MACE);
            }
            if (slamOpen(s, victim, tick, t)) {
                s.slamCounted = true;
                found.add(Technique.STUN_SLAM);
            }
            if (within(tick, s.glideTick, t.elytraMaceTicks)) {
                s.glideTick = NEVER;
                found.add(Technique.ELYTRA_MACE);
            }
            // Ground seen on the smash tick came after it: the server polls positions at the end of the tick
            boolean chained = s.groundTick < s.smashTick && within(tick, s.smashTick, t.windBurstChainTicks);
            if (!chained) {
                s.chainCounted = false;
            } else if (!s.chainCounted) {
                s.chainCounted = true;
                found.add(Technique.WIND_BURST_CHAIN);
            }
            s.smashTick = tick;
        }
        return found;
    }

    /** Must be called after {@link #onHit} for the same hit. */
    public List<Technique> onCrit(UUID attacker, UUID victim, long tick) {
        PvpConfig.Techniques t = config.get().techniques;
        State s = state(attacker);
        if (s.hitTick != tick || !victim.equals(s.hitVictim) || !victim.equals(s.breakVictim)) return List.of();
        // A crit is never a Stun Slam: that takes a mace smash, which onHit has already seen
        if (!s.punishCounted && s.hitWeapon == WeaponKind.SWORD && within(tick, s.breakTick, t.shieldPunishTicks)) {
            s.punishCounted = true;
            return List.of(Technique.SHIELD_PUNISH);
        }
        return List.of();
    }

    /** The attacker broke this victim's shield with an axe a moment ago. */
    public boolean inPunishWindow(UUID attacker, UUID victim, long tick) {
        State s = states.get(attacker);
        return s != null && victim.equals(s.breakVictim)
                && within(tick, s.breakTick, config.get().techniques.shieldPunishTicks);
    }

    /** @return true for the first melee hit inside the punish window, once per break */
    public boolean punishesBreak(UUID attacker, UUID victim, long tick) {
        if (!inPunishWindow(attacker, victim, tick)) return false;
        State s = states.get(attacker);
        if (s.breakPunished) return false;
        s.breakPunished = true;
        return true;
    }

    private static boolean slamOpen(State s, UUID victim, long tick, PvpConfig.Techniques t) {
        return !s.slamCounted && victim.equals(s.breakVictim) && within(tick, s.breakTick, t.stunSlamTicks);
    }

    private static boolean within(long now, long then, int window) {
        return now >= then && now - then <= window;
    }

    private static boolean isOtherWeapon(ItemInfo i) {
        return i.weaponKind().isMelee() && i.weaponKind() != WeaponKind.MACE;
    }
}
