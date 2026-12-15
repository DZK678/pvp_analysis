package dev.pvpanalysis.core.technique;

import dev.pvpanalysis.core.config.PvpConfig;
import dev.pvpanalysis.core.model.DamageKind;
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
        int critsSinceBreak;
        boolean slamCounted;
        boolean punishCounted;

        long windChargeTick = NEVER;
    }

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
        // hit -> swap order
        if (!s.hitCounted && within(tick, s.hitTick, config.get().techniques.breachSwapTicks)
                && isBreachPair(from, to) && from.weaponKind() == s.hitWeapon) {
            s.hitCounted = true;
            s.swapCounted = true;
            return List.of(Technique.BREACH_SWAP);
        }
        return List.of();
    }

    public void onWindCharge(UUID player, long tick) {
        state(player).windChargeTick = tick;
    }

    /** The attacker disabled the victim's shield. Only axes open a Stun Slam / Shield Punish window. */
    public void onShieldDisabled(UUID attacker, UUID victim, long tick, WeaponKind weapon) {
        if (weapon != WeaponKind.AXE) return;
        State s = state(attacker);
        s.breakTick = tick;
        s.breakVictim = victim;
        s.critsSinceBreak = 0;
        s.slamCounted = false;
        s.punishCounted = false;
    }

    /** True when the attacker disabled this victim's shield moments ago (used to credit fight openers). */
    public boolean recentlyDisabledShield(UUID attacker, UUID victim, long tick) {
        State s = states.get(attacker);
        return s != null && victim.equals(s.breakVictim) && within(tick, s.breakTick, config.get().techniques.stunSlamTicks);
    }

    public List<Technique> onHit(UUID attacker, UUID victim, long tick, DamageKind kind, ItemInfo weapon,
                                 double fallDistance) {
        if (kind == DamageKind.CRYSTAL) return List.of(Technique.CRYSTAL_BURST);
        if (kind == DamageKind.ANCHOR) return List.of(Technique.ANCHOR_BURST);
        if (kind != DamageKind.MELEE) return List.of();

        PvpConfig.Techniques t = config.get().techniques;
        State s = state(attacker);
        List<Technique> found = new ArrayList<>(2);

        s.hitTick = tick;
        s.hitVictim = victim;
        s.hitWeapon = weapon.weaponKind();
        s.hitCounted = false;

        // swap -> hit order
        if (!s.swapCounted && within(tick, s.swapTick, t.breachSwapTicks) && isBreachPair(s.swapFrom, s.swapTo)
                && (s.hitWeapon == s.swapTo.weaponKind() || s.hitWeapon == s.swapFrom.weaponKind())) {
            s.swapCounted = true;
            s.hitCounted = true;
            found.add(Technique.BREACH_SWAP);
        }

        if (s.hitWeapon == WeaponKind.MACE && fallDistance > t.minSlamFallDistance) {
            if (within(tick, s.windChargeTick, t.windChargeTicks)) {
                s.windChargeTick = NEVER;
                found.add(Technique.WIND_CHARGE_MACE);
            }
            if (slamOpen(s, victim, tick, t)) {
                s.slamCounted = true;
                found.add(Technique.STUN_SLAM);
            }
        }
        return found;
    }

    /** Must be called after {@link #onHit} for the same hit. */
    public List<Technique> onCrit(UUID attacker, UUID victim, long tick) {
        PvpConfig.Techniques t = config.get().techniques;
        State s = state(attacker);
        if (s.hitTick != tick || !victim.equals(s.hitVictim) || !victim.equals(s.breakVictim)) return List.of();
        List<Technique> found = new ArrayList<>(2);
        s.critsSinceBreak++;
        if (!s.punishCounted && s.hitWeapon == WeaponKind.SWORD && within(tick, s.breakTick, t.shieldPunishTicks)) {
            s.punishCounted = true;
            found.add(Technique.SHIELD_PUNISH);
        }
        if (s.critsSinceBreak >= 2 && slamOpen(s, victim, tick, t)) {
            s.slamCounted = true;
            found.add(Technique.STUN_SLAM);
        }
        return found;
    }

    private static boolean slamOpen(State s, UUID victim, long tick, PvpConfig.Techniques t) {
        return !s.slamCounted && victim.equals(s.breakVictim) && within(tick, s.breakTick, t.stunSlamTicks);
    }

    private static boolean within(long now, long then, int window) {
        return now >= then && now - then <= window;
    }

    private static boolean isBreachPair(ItemInfo a, ItemInfo b) {
        return a.isBreachMace() && isOtherWeapon(b) || b.isBreachMace() && isOtherWeapon(a);
    }

    private static boolean isOtherWeapon(ItemInfo i) {
        return i.weaponKind().isMelee() && i.weaponKind() != WeaponKind.MACE;
    }
}
