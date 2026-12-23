package dev.pvpanalysis.core.combat;

import dev.pvpanalysis.core.model.FightRecord;
import dev.pvpanalysis.core.model.Vulnerability;

import java.util.EnumMap;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * The part of {@link Telemetry} about a player who is exposed, and about using the moments in which others are: a
 * disabled shield, eating, a combo, water, no totem and a missed mace smash. It follows the same idle tail rule: what
 * happens after the last blow is held in the {@code pending} fields until {@link #commit}. Nothing outside the record
 * reads any of it.
 */
final class Reactions {
    /** The vanilla shield cooldown. */
    static final int SHIELD_DISABLED_TICKS = 100;
    /** A shorter use that ends unfinished is a click, not an interrupted meal. */
    static final int CONSUME_MIN_TICKS = 5;
    static final int COMBO_GAP_TICKS = 30;
    private static final int COMBO_HITS = 3;
    static final int TOTEM_POP_THREAT_TICKS = 100;
    /** A swing that has neither hit nor landed after this long is a miss. */
    static final int MACE_ATTEMPT_TICKS = 40;
    static final int MACE_RECOVERY_TICKS = 50;
    /** The attack arrives before its swing, possibly a tick earlier. */
    static final int MACE_CONTACT_TICKS = 2;
    private static final long NEVER = Long.MIN_VALUE / 2;
    private static final int TICK_MS = 50;

    /** A falling mace swing that has not hit anything yet. */
    private static final class MaceAttempt {
        final long since;
        final Set<UUID> opponents;
        double fallDamage;

        MaceAttempt(long since, Set<UUID> opponents) {
            this.since = since;
            this.opponents = opponents;
        }
    }

    private int shieldDisablesTaken;
    private double damageShieldDisabled;
    private long shieldDisabledTick = NEVER;

    private int consumesFinished;
    private int pendingFinished;
    private int consumesInterrupted;
    private int pendingInterrupted;
    private double damageConsuming;
    /** Ticks of the running use of food or drink at the last poll; -1 without one. */
    private int useTicks = -1;
    private boolean useReported;
    /** A blow of the fight fell into the running use, so it belongs to the fight however it ends. */
    private boolean useInFight;

    private int streak;
    private long streakStart;
    private long streakEnd;
    private int maxComboTaken;
    private int combosTaken;
    private long comboTicks;

    private int waterTicks;
    private int pendingWaterTicks;

    private long popTick = NEVER;
    private boolean hadTotem;
    private int totemless;
    private int pendingTotemless;
    private int totemlessWithSpare;
    private int pendingTotemlessWithSpare;

    private int maceSmashes;
    private int maceMisses;
    private int pendingMaceMisses;
    private int maceMissesPunished;
    private double missFallDamage;
    private double pendingMissFallDamage;
    private double missDamageTaken;
    private long contactTick = NEVER;
    private MaceAttempt attempt;
    /** From a swing until the first landing or contact: the fall it belongs to is not over. */
    private boolean awaitingLanding;
    private long missTick = NEVER;
    private boolean missPunished;
    private long fallTick = NEVER;

    /** Windows of opponents this player can use, with the last tick of each. */
    private final Map<Vulnerability, Map<UUID, Long>> open = new EnumMap<>(Vulnerability.class);
    private final int[] opened = new int[Vulnerability.values().length];
    private final int[] pendingOpened = new int[Vulnerability.values().length];
    private final int[] converted = new int[Vulnerability.values().length];

    Reactions() {
        for (Vulnerability v : Vulnerability.values()) open.put(v, new HashMap<>());
    }

    // ---- Blows ----

    /** A damaging hit of this player on an opponent. */
    void hit(UUID victim, boolean smash, long tick) {
        streak = 0;
        if (smash) {
            maceSmashes++;
            contact(tick);
        }
        for (Vulnerability v : Vulnerability.values()) {
            Long until = open.get(v).remove(victim);
            if (until != null && tick <= until) converted[v.ordinal()]++;
        }
    }

    /** A damaging hit of an opponent on this player. */
    void struck(double amount, boolean melee, boolean consuming, long tick) {
        if (tick - shieldDisabledTick <= SHIELD_DISABLED_TICKS) damageShieldDisabled += amount;
        if (consuming) damageConsuming += amount;
        if (tick - missTick <= MACE_RECOVERY_TICKS) {
            missDamageTaken += amount;
            if (!missPunished) maceMissesPunished++;
            missPunished = true;
        }
        if (!melee) return;
        boolean goesOn = streak > 0 && tick - streakEnd <= COMBO_GAP_TICKS;
        if (!goesOn) streakStart = tick;
        streak = goesOn ? streak + 1 : 1;
        maxComboTaken = Math.max(maxComboTaken, streak);
        if (streak == COMBO_HITS) {
            combosTaken++;
            comboTicks += tick - streakStart;
        } else if (streak > COMBO_HITS) {
            comboTicks += tick - streakEnd;
        }
        streakEnd = tick;
    }

    /** This player's shield stopped a hit. */
    void blocked() {
        streak = 0;
    }

    // ---- Windows ----

    void shieldDisabled(long tick) {
        shieldDisablesTaken++;
        shieldDisabledTick = Math.max(shieldDisabledTick, tick);
    }

    void open(Vulnerability kind, UUID opponent, long until, boolean inFight) {
        (inFight ? opened : pendingOpened)[kind.ordinal()]++;
        open.get(kind).put(opponent, until);
    }

    void close(Vulnerability kind, UUID opponent) {
        open.get(kind).remove(opponent);
    }

    /** The opponent died or left: nothing can be used against them any more. */
    void forget(UUID opponent) {
        for (Vulnerability v : Vulnerability.values()) close(v, opponent);
    }

    // ---- Consumption ----

    /** True when the poll shows that the running use is over: none is going on, or a new one has started. */
    boolean useEnded(int ticks) {
        return useTicks >= 0 && ticks < useTicks;
    }

    boolean isUsing() {
        return useTicks >= 0;
    }

    void endUse(boolean finished) {
        if (finished) {
            if (useInFight) consumesFinished++;
            else pendingFinished++;
        } else if (useTicks >= CONSUME_MIN_TICKS) {
            if (useInFight) consumesInterrupted++;
            else pendingInterrupted++;
        }
        useTicks = -1;
        useReported = false;
        useInFight = false;
    }

    /**
     * The poll of a running use; {@link #endUse} has to be called first when {@link #useEnded}.
     *
     * @return true once per use, when it has lasted long enough to be a chance for the opponents
     */
    boolean using(int ticks, boolean atAction) {
        useTicks = ticks;
        if (atAction) commit();
        if (useReported || ticks < CONSUME_MIN_TICKS) return false;
        useReported = true;
        return true;
    }

    /** Whether what the running use opens belongs to the fight already. */
    boolean useInFight() {
        return useInFight;
    }

    // ---- Water and totem ----

    void water(boolean atAction) {
        pendingWaterTicks++;
        if (atAction) commit();
    }

    void popped(long tick) {
        popTick = tick;
        hadTotem = true;
    }

    /** @return true when the player is under threat with no totem in either hand */
    boolean totemCheck(boolean inHand, boolean lowHealth, long tick) {
        hadTotem |= inHand;
        return !inHand && (lowHealth || tick - popTick <= TOTEM_POP_THREAT_TICKS);
    }

    void totemless(boolean spare, boolean atAction) {
        hadTotem |= spare;
        pendingTotemless++;
        if (spare) pendingTotemlessWithSpare++;
        if (atAction) commit();
    }

    // ---- Missed mace smashes ----

    /** A swing now could be the start of a miss: the fall is new and no hit has just landed. */
    boolean canSwing(long tick) {
        return attempt == null && !awaitingLanding && tick - missTick > MACE_RECOVERY_TICKS
                && tick - contactTick > MACE_CONTACT_TICKS;
    }

    void swing(Set<UUID> opponents, long tick) {
        if (opponents.isEmpty() || !canSwing(tick)) return;
        attempt = new MaceAttempt(tick, Set.copyOf(opponents));
        awaitingLanding = true;
    }

    /** A smash that hit, or was stopped by a shield. */
    void contact(long tick) {
        contactTick = tick;
        attempt = null;
        awaitingLanding = false;
    }

    /**
     * Once a tick of a fight.
     *
     * @param landed the player stands on the ground or is in water
     * @return the opponents who can use the miss this poll has found; null when there is none
     */
    Set<UUID> falling(boolean landed, long tick, boolean atAction) {
        Set<UUID> opponents = null;
        if (attempt != null && (landed || tick - attempt.since >= MACE_ATTEMPT_TICKS)) {
            opponents = attempt.opponents;
            miss(tick);
            if (atAction) commit();
        }
        if (landed) awaitingLanding = false;
        return opponents;
    }

    private void miss(long tick) {
        pendingMaceMisses++;
        pendingMissFallDamage += attempt.fallDamage;
        missTick = tick;
        missPunished = false;
        attempt = null;
    }

    /** Damage of a real fall: it belongs to a miss only between its swing and the landing. */
    void fallDamage(double amount, long tick, boolean atAction) {
        if (!awaitingLanding) return;
        fallTick = tick;
        if (attempt != null) {
            attempt.fallDamage += amount;
        } else {
            pendingMissFallDamage += amount;
            if (atAction) commit();
        }
    }

    // ---- Ends ----

    /** @param fell the player died of a fall */
    void died(boolean fell, long tick) {
        if (useTicks >= 0) endUse(false);
        // An ender pearl kills with fall damage too, but only a real fall reports it
        if (attempt != null && fell && fallTick == tick) miss(tick);
        clear();
    }

    /** Drops everything that is running, without counting it. */
    void clear() {
        shieldDisabledTick = NEVER;
        useTicks = -1;
        useReported = false;
        useInFight = false;
        streak = 0;
        popTick = NEVER;
        attempt = null;
        awaitingLanding = false;
        contactTick = NEVER;
        missTick = NEVER;
        missPunished = false;
        fallTick = NEVER;
    }

    /** The fight went on to this moment. */
    void commit() {
        useInFight = useTicks >= 0;
        consumesFinished += pendingFinished;
        consumesInterrupted += pendingInterrupted;
        waterTicks += pendingWaterTicks;
        totemless += pendingTotemless;
        totemlessWithSpare += pendingTotemlessWithSpare;
        maceMisses += pendingMaceMisses;
        missFallDamage += pendingMissFallDamage;
        pendingFinished = pendingInterrupted = pendingWaterTicks = 0;
        pendingTotemless = pendingTotemlessWithSpare = pendingMaceMisses = 0;
        pendingMissFallDamage = 0;
        for (int i = 0; i < opened.length; i++) {
            opened[i] += pendingOpened[i];
            pendingOpened[i] = 0;
        }
    }

    void absorb(Reactions o) {
        shieldDisablesTaken += o.shieldDisablesTaken;
        damageShieldDisabled += o.damageShieldDisabled;
        shieldDisabledTick = Math.max(shieldDisabledTick, o.shieldDisabledTick);
        consumesFinished += o.consumesFinished;
        pendingFinished += o.pendingFinished;
        consumesInterrupted += o.consumesInterrupted;
        pendingInterrupted += o.pendingInterrupted;
        damageConsuming += o.damageConsuming;
        if (o.useTicks > useTicks) {
            useTicks = o.useTicks;
            useReported = o.useReported;
            useInFight = o.useInFight;
        }
        if (o.streak > 0 && (streak == 0 || o.streakEnd > streakEnd)) {
            streak = o.streak;
            streakStart = o.streakStart;
            streakEnd = o.streakEnd;
        }
        maxComboTaken = Math.max(maxComboTaken, o.maxComboTaken);
        combosTaken += o.combosTaken;
        comboTicks += o.comboTicks;
        waterTicks += o.waterTicks;
        pendingWaterTicks += o.pendingWaterTicks;
        popTick = Math.max(popTick, o.popTick);
        hadTotem |= o.hadTotem;
        totemless += o.totemless;
        pendingTotemless += o.pendingTotemless;
        totemlessWithSpare += o.totemlessWithSpare;
        pendingTotemlessWithSpare += o.pendingTotemlessWithSpare;
        maceSmashes += o.maceSmashes;
        maceMisses += o.maceMisses;
        pendingMaceMisses += o.pendingMaceMisses;
        maceMissesPunished += o.maceMissesPunished;
        missFallDamage += o.missFallDamage;
        pendingMissFallDamage += o.pendingMissFallDamage;
        missDamageTaken += o.missDamageTaken;
        contactTick = Math.max(contactTick, o.contactTick);
        if (attempt == null) attempt = o.attempt;
        awaitingLanding |= o.awaitingLanding;
        if (o.missTick > missTick) {
            missTick = o.missTick;
            missPunished = o.missPunished;
        }
        fallTick = Math.max(fallTick, o.fallTick);
        for (Vulnerability v : Vulnerability.values()) {
            o.open.get(v).forEach((k, until) -> open.get(v).merge(k, until, Math::max));
        }
        for (int i = 0; i < opened.length; i++) {
            opened[i] += o.opened[i];
            pendingOpened[i] += o.pendingOpened[i];
            converted[i] += o.converted[i];
        }
    }

    void writeTo(FightRecord.Participant r) {
        r.shieldDisablesTaken = shieldDisablesTaken;
        r.damageTakenShieldDisabled = Telemetry.round(damageShieldDisabled, 2);
        r.consumesFinished = consumesFinished;
        r.consumesInterrupted = consumesInterrupted;
        r.damageTakenConsuming = Telemetry.round(damageConsuming, 2);
        r.maxComboTaken = maxComboTaken;
        r.combosTaken = combosTaken;
        if (combosTaken > 0) r.comboTakenAvgMs = (int) Math.round((double) comboTicks * TICK_MS / combosTaken);
        r.waterTicks = waterTicks;
        if (hadTotem) {
            r.totemlessThreatTicks = totemless;
            r.totemlessThreatTicksWithSpare = totemlessWithSpare;
        }
        r.maceSmashes = maceSmashes;
        r.maceMisses = maceMisses;
        r.maceMissesPunished = maceMissesPunished;
        r.maceMissFallDamage = Telemetry.round(missFallDamage, 2);
        r.maceMissDamageTaken = Telemetry.round(missDamageTaken, 2);
        r.opponentWindows = new LinkedHashMap<>();
        r.opponentWindowsConverted = new LinkedHashMap<>();
        for (Vulnerability v : Vulnerability.values()) {
            r.opponentWindows.put(v.key(), opened[v.ordinal()]);
            r.opponentWindowsConverted.put(v.key(), converted[v.ordinal()]);
        }
    }
}
