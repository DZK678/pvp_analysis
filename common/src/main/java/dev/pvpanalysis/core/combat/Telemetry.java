package dev.pvpanalysis.core.combat;

import dev.pvpanalysis.core.model.DamageBucket;
import dev.pvpanalysis.core.model.DeathCause;
import dev.pvpanalysis.core.model.FightRecord;
import dev.pvpanalysis.core.model.PlayerSnapshot;
import dev.pvpanalysis.core.model.StartLoadout;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Raw diagnostics of one participant, collected for calibrating the formulas offline; nothing here takes part in a
 * rating. A fight stays open for a while after its last blow, so whatever would grow or drift in that idle tail is
 * held back until another blow or a defeat shows that it belonged to the fight. {@code atAction} says that the
 * event happens in the tick of such a blow.
 */
public final class Telemetry {
    private static final double LOW_HEALTH = 0.3;
    private static final int PING_STEP = 25;
    private static final int TICK_MS = 50;
    private static final long NONE = -1;

    private final Map<DamageBucket, Double> dealt = new EnumMap<>(DamageBucket.class);
    private DeathCause deathCause;
    private DamageBucket killingBlow;
    private StartLoadout startLoadout;

    private double unattributed;
    private double self;
    private double pendingUnattributed;
    private double pendingSelf;

    private long pingSum;
    private int pingSamples;
    private int pingMax;
    private long pingTick = NONE;

    private long firstHitTick = NONE;
    private long lastHitTick = NONE;
    private final List<Integer> hitIntervals = new ArrayList<>();
    /** When each opponent last hit this player, until the player hits back. */
    private final Map<UUID, Long> unanswered = new HashMap<>();
    private final List<Integer> counterHits = new ArrayList<>();

    /** Health / max health: the latest, the lowest and that of the last blow. NaN until seen. */
    private double health = Double.NaN;
    private double minHealth = Double.NaN;
    private double pendingMinHealth = Double.NaN;
    private double endHealth = Double.NaN;
    private int lowTicks;
    private int pendingLowTicks;
    private double dealtWhileLow;

    private int glideTicks;
    private int pendingGlideTicks;
    private long glideTick = NONE;
    private int crystalsPlaced;
    private int anchorsCharged;

    /** Melee hits and crits dealt below {@link #LOW_HEALTH}, and the attack charge on both sides of it. */
    private int meleeHitsWhileLow;
    private int critsWhileLow;
    private double lowChargeSum;
    private int lowCharges;
    private double highChargeSum;
    private int highCharges;
    /** The last melee hit, for the crit that is reported after it. */
    private long meleeTick = NONE;
    private boolean meleeWhileLow;

    final Reactions reactions = new Reactions();
    final Precision precision = new Precision();

    void start(PlayerSnapshot snapshot, long tick) {
        startLoadout = snapshot.loadout();
        // 0 is a blow that a totem is about to undo, or one that kills and says so itself
        if (snapshot.healthFraction() > 0) health(snapshot.healthFraction(), true);
        if (snapshot.pingMs() >= 0) ping(snapshot.pingMs(), tick);
    }

    /**
     * A damaging hit on another player.
     *
     * @param melee  a melee hit, whatever the weapon
     * @param charge its attack charge; NaN when unknown
     */
    void dealt(UUID victim, double amount, DamageBucket bucket, boolean melee, double charge, long tick) {
        if (melee) meleeDealt(charge, tick);
        dealt.merge(bucket, amount, Double::sum);
        if (health < LOW_HEALTH) dealtWhileLow += amount;
        if (firstHitTick == NONE) firstHitTick = tick;
        // Several hits in one tick (multishot, an explosion) are one
        if (lastHitTick != NONE && tick > lastHitTick) hitIntervals.add((int) (tick - lastHitTick));
        lastHitTick = tick;
        Long since = unanswered.remove(victim);
        if (since != null && tick > since) counterHits.add((int) (tick - since));
    }

    private void meleeDealt(double charge, long tick) {
        meleeTick = tick;
        meleeWhileLow = health < LOW_HEALTH;
        if (Double.isNaN(health)) return;
        if (meleeWhileLow) meleeHitsWhileLow++;
        if (Double.isNaN(charge)) return;
        double clamped = Math.max(0, Math.min(1, charge));
        if (meleeWhileLow) {
            lowChargeSum += clamped;
            lowCharges++;
        } else {
            highChargeSum += clamped;
            highCharges++;
        }
    }

    void crit(long tick) {
        if (tick == meleeTick ? meleeWhileLow : health < LOW_HEALTH) critsWhileLow++;
        precision.crit(tick);
    }

    boolean lowHealth() {
        return health < LOW_HEALTH;
    }

    void struckBy(UUID attacker, long tick) {
        unanswered.put(attacker, tick);
    }

    void health(double fraction, boolean atAction) {
        health = fraction;
        pendingMinHealth = lower(pendingMinHealth, fraction);
        if (atAction) commit();
    }

    /** Once a tick. */
    void vitals(double fraction, int pingMs, long tick, boolean atAction) {
        if (fraction < LOW_HEALTH) pendingLowTicks++;
        health(fraction, atAction);
        ping(pingMs, tick);
    }

    private void ping(int ms, long tick) {
        if (tick == pingTick) return;
        pingTick = tick;
        pingSum += ms;
        pingSamples++;
        pingMax = Math.max(pingMax, ms);
    }

    void died(DeathCause cause, DamageBucket blow, long tick) {
        reactions.died(cause == DeathCause.FALL, tick);
        precision.clear();
        deathCause = cause;
        killingBlow = blow;
        if (!Double.isNaN(health)) health(0, false); // the defeat that follows commits it
    }

    /** Damage from the world, a mob or the player's own doing. */
    void environment(double amount, boolean own, boolean atAction) {
        if (own) pendingSelf += amount;
        else pendingUnattributed += amount;
        if (atAction) commit();
    }

    void gliding(long tick, boolean atAction) {
        if (tick == glideTick) return;
        glideTick = tick;
        pendingGlideTicks++;
        if (atAction) commit();
    }

    void crystalPlaced() {
        crystalsPlaced++;
    }

    void anchorCharged() {
        anchorsCharged++;
    }

    /** The fight went on to this moment: everything held back belongs to it. */
    void commit() {
        endHealth = health;
        minHealth = lower(minHealth, pendingMinHealth);
        pendingMinHealth = Double.NaN;
        lowTicks += pendingLowTicks;
        pendingLowTicks = 0;
        glideTicks += pendingGlideTicks;
        pendingGlideTicks = 0;
        unattributed += pendingUnattributed;
        pendingUnattributed = 0;
        self += pendingSelf;
        pendingSelf = 0;
        reactions.commit();
        precision.commit();
    }

    /** The player has quit or the combat tag has ended: drops everything that is running, without counting it. */
    void clear() {
        reactions.clear();
        precision.clear();
    }

    /** Folds in the same player of a session being merged into this one. */
    void absorb(Telemetry o) {
        o.dealt.forEach((k, v) -> dealt.merge(k, v, Double::sum));
        if (deathCause == null) {
            deathCause = o.deathCause;
            killingBlow = o.killingBlow;
        }
        if (startLoadout == null) startLoadout = o.startLoadout;
        unattributed += o.unattributed;
        self += o.self;
        pendingUnattributed += o.pendingUnattributed;
        pendingSelf += o.pendingSelf;
        pingSum += o.pingSum;
        pingSamples += o.pingSamples;
        pingMax = Math.max(pingMax, o.pingMax);
        pingTick = Math.max(pingTick, o.pingTick);
        if (firstHitTick == NONE || o.firstHitTick != NONE && o.firstHitTick < firstHitTick) {
            firstHitTick = o.firstHitTick;
        }
        lastHitTick = Math.max(lastHitTick, o.lastHitTick);
        hitIntervals.addAll(o.hitIntervals);
        o.unanswered.forEach((k, v) -> unanswered.merge(k, v, Math::max));
        counterHits.addAll(o.counterHits);
        if (Double.isNaN(health)) {
            health = o.health;
            endHealth = o.endHealth;
        }
        minHealth = lower(minHealth, o.minHealth);
        pendingMinHealth = lower(pendingMinHealth, o.pendingMinHealth);
        lowTicks += o.lowTicks;
        pendingLowTicks += o.pendingLowTicks;
        dealtWhileLow += o.dealtWhileLow;
        glideTicks += o.glideTicks;
        pendingGlideTicks += o.pendingGlideTicks;
        glideTick = Math.max(glideTick, o.glideTick);
        crystalsPlaced += o.crystalsPlaced;
        anchorsCharged += o.anchorsCharged;
        meleeHitsWhileLow += o.meleeHitsWhileLow;
        critsWhileLow += o.critsWhileLow;
        lowChargeSum += o.lowChargeSum;
        lowCharges += o.lowCharges;
        highChargeSum += o.highChargeSum;
        highCharges += o.highCharges;
        if (o.meleeTick > meleeTick) {
            meleeTick = o.meleeTick;
            meleeWhileLow = o.meleeWhileLow;
        }
        reactions.absorb(o.reactions);
        precision.absorb(o.precision);
    }

    public void writeTo(FightRecord.Participant r, long startTick) {
        r.damageByKind = new LinkedHashMap<>();
        for (DamageBucket b : DamageBucket.values()) r.damageByKind.put(b.key(), round(dealt.getOrDefault(b, 0.0), 2));
        r.deathCause = deathCause;
        r.killingBlowKind = killingBlow;
        r.unattributedDamageTaken = round(unattributed, 2);
        r.selfDamage = round(self, 2);
        r.startLoadout = startLoadout;
        if (pingSamples > 0) {
            r.pingAvgMs = pingStep((double) pingSum / pingSamples);
            r.pingMaxMs = pingStep(pingMax);
        }
        if (firstHitTick != NONE) r.firstHitMs = (int) (firstHitTick - startTick) * TICK_MS;
        if (!hitIntervals.isEmpty()) {
            r.hitIntervalAvgMs = (int) Math.round(
                    hitIntervals.stream().mapToInt(Integer::intValue).average().orElseThrow() * TICK_MS);
            r.hitIntervalMedianMs = medianMs(hitIntervals);
        }
        if (!counterHits.isEmpty()) r.counterHitMedianMs = medianMs(counterHits);
        if (!Double.isNaN(health)) {
            if (!Double.isNaN(minHealth)) r.minHpFraction = round(minHealth, 3);
            if (!Double.isNaN(endHealth)) r.endHpFraction = round(endHealth, 3);
            r.ticksBelow30pct = lowTicks;
            r.damageDealtBelow30pct = round(dealtWhileLow, 2);
            r.meleeHitsBelow30pct = meleeHitsWhileLow;
            r.critsBelow30pct = critsWhileLow;
            if (lowCharges > 0) r.avgAttackChargeBelow30pct = round(lowChargeSum / lowCharges, 3);
            if (highCharges > 0) r.avgAttackChargeAbove30pct = round(highChargeSum / highCharges, 3);
        }
        r.glideTicks = glideTicks;
        r.crystalsPlaced = crystalsPlaced;
        r.anchorsCharged = anchorsCharged;
        reactions.writeTo(r);
        precision.writeTo(r);
    }

    /** The lower of two, ignoring NaN. */
    private static double lower(double a, double b) {
        if (Double.isNaN(a)) return b;
        return Double.isNaN(b) ? a : Math.min(a, b);
    }

    private static int pingStep(double ms) {
        return (int) Math.round(ms / PING_STEP) * PING_STEP;
    }

    private static int medianMs(List<Integer> ticks) {
        int[] sorted = ticks.stream().mapToInt(Integer::intValue).sorted().toArray();
        int middle = sorted.length / 2;
        double median = sorted.length % 2 == 1 ? sorted[middle] : (sorted[middle - 1] + sorted[middle]) / 2.0;
        return (int) Math.round(median * TICK_MS);
    }

    static double round(double v, int digits) {
        double scale = Math.pow(10, digits);
        return Math.round(v * scale) / scale;
    }
}
