package dev.pvpanalysis;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.pvpanalysis.core.export.DatasetExporter;
import dev.pvpanalysis.core.export.Environment;
import dev.pvpanalysis.core.model.DamageBucket;
import dev.pvpanalysis.core.model.DamageKind;
import dev.pvpanalysis.core.model.DeathCause;
import dev.pvpanalysis.core.model.DisconnectReason;
import dev.pvpanalysis.core.model.FightRecord;
import dev.pvpanalysis.core.model.Hit;
import dev.pvpanalysis.core.model.PlayerSnapshot;
import dev.pvpanalysis.core.model.WeaponKind;
import dev.pvpanalysis.core.storage.StorageManager;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;

import static dev.pvpanalysis.Arena.A;
import static dev.pvpanalysis.Arena.AXE;
import static dev.pvpanalysis.Arena.B;
import static dev.pvpanalysis.Arena.C;
import static dev.pvpanalysis.Arena.MACE;
import static dev.pvpanalysis.Arena.SWORD;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The diagnostics of record layout 3: behaviour while exposed, in combos, in water, without a totem, missed smashes. */
class TelemetryV4Test {
    private static final List<String> FIELDS = List.of("shield_disables_taken", "damage_taken_shield_disabled",
            "melee_hits_below_30pct", "crits_below_30pct", "avg_attack_charge_below_30pct",
            "avg_attack_charge_above_30pct", "consumes_finished", "consumes_interrupted", "damage_taken_consuming",
            "max_combo_taken", "combos_taken", "combo_taken_avg_ms", "water_ticks", "totemless_threat_ticks",
            "totemless_threat_ticks_with_spare", "mace_smashes", "mace_misses", "mace_misses_punished",
            "mace_miss_fall_damage", "mace_miss_damage_taken", "opponent_windows", "opponent_windows_converted");
    private static final List<String> KEYS = List.of("shield_disabled", "consuming", "mace_miss");

    private Arena arena = new Arena();

    /** A and B have traded one blow each, one tick ago. */
    private void begin() {
        arena.run(1).active(A, B).hit(A, B, 1).hit(B, A, 1).run(1);
    }

    private FightRecord finish() {
        arena.run(arena.config.combatTimeoutSeconds * 20 + 2);
        return arena.last();
    }

    private FightRecord.Participant a() {
        return arena.last(A);
    }

    private FightRecord.Participant b() {
        return arena.last(B);
    }

    private static int windows(FightRecord.Participant p, String kind) {
        return p.opponentWindows.get(kind);
    }

    private static int converted(FightRecord.Participant p, String kind) {
        return p.opponentWindowsConverted.get(kind);
    }

    private void disable(UUID breaker, UUID victim) {
        arena.sessions.onShieldHit(breaker, victim, true, WeaponKind.AXE);
    }

    /** A hit on someone who is eating or drinking. */
    private void hitEating(UUID from, UUID to, double amount) {
        arena.hit(new Hit(from, to, amount, DamageKind.MELEE, SWORD, 0, 1, Double.NaN, false, false, false, 0, 0, true));
    }

    /** One poll per tick while the player uses food from {@code from} to {@code to} ticks. */
    private void eat(UUID player, int from, int to, UUID... near) {
        for (int ticks = from; ticks <= to; ticks++) {
            if (arena.sessions.onConsuming(player, ticks)) arena.sessions.onConsumingSeen(player, Set.of(near));
            if (ticks < to) arena.run(1);
        }
    }

    private void release(UUID player) {
        arena.sessions.onConsuming(player, -1);
    }

    // ---- Shield ----

    @Test
    void aShieldBrokenInAFight() {
        begin();
        disable(A, B);
        arena.run(10).hit(A, B, 5).run(90).hit(A, B, 2).run(1).hit(A, B, 3);
        finish();
        assertEquals(1, b().shieldDisablesTaken);
        assertEquals(a().shieldsDisabled, b().shieldDisablesTaken);
        assertEquals(7, b().damageTakenShieldDisabled, "up to tick 100 after the disable");
        assertEquals(1, windows(a(), "shield_disabled"));
        assertEquals(1, converted(a(), "shield_disabled"));
        assertEquals(0, windows(b(), "shield_disabled"));
        assertEquals(0, a().shieldDisablesTaken);
    }

    @Test
    void theShieldWindowExpires() {
        begin();
        disable(A, B);
        arena.run(101).hit(A, B, 5);
        finish();
        assertEquals(1, windows(a(), "shield_disabled"));
        assertEquals(0, converted(a(), "shield_disabled"));
        assertEquals(0, b().damageTakenShieldDisabled);
    }

    @Test
    void aShieldBrokenBeforeTheFirstDamage() {
        arena.run(1).active(A, B);
        disable(A, B);
        arena.run(40).hit(A, B, 5);
        assertEquals(1, arena.sessions.sessions().size());
        arena.hit(B, A, 1).run(60).hit(A, B, 2).run(1).hit(A, B, 3);
        finish();
        assertEquals(1, b().shieldDisablesTaken);
        assertEquals(7, b().damageTakenShieldDisabled, "counted from the disable, not from the start of the fight");
        assertEquals(1, windows(a(), "shield_disabled"));
        assertEquals(1, converted(a(), "shield_disabled"), "the first hit already sees the window");
    }

    @Test
    void aBreakNobodyUsesIsAnUnconvertedWindowAndMovesNothing() {
        begin();
        arena.run(30);
        double duration = finish().durationSeconds;
        arena = new Arena();
        begin();
        arena.run(30);
        disable(A, B);
        FightRecord r = finish();
        assertEquals(duration, r.durationSeconds);
        assertEquals(1, windows(a(), "shield_disabled"));
        assertEquals(0, converted(a(), "shield_disabled"));
        assertEquals(1, b().shieldDisablesTaken);
    }

    // ---- Low health ----

    @Test
    void hitsAndCritsOnBothSidesOf30Percent() {
        begin();
        arena.sessions.onHealth(A, 0.29);
        arena.run(1).swing(A, B, 1, 0.5);
        arena.sessions.onCrit(A, B);
        arena.run(1).swing(A, B, 1, 1.5);
        arena.sessions.onHealth(A, 0.3);
        arena.sessions.onCrit(A, B); // of the hit dealt while low
        arena.run(1).swing(A, B, 1, 0.9);
        arena.sessions.onCrit(A, B);
        arena.run(1).hit(A, B, 1); // no charge to measure
        finish();
        assertEquals(2, a().meleeHitsBelow30pct);
        assertEquals(2, a().critsBelow30pct);
        assertEquals(0.75, a().avgAttackChargeBelow30pct, "1.5 is clamped to 1");
        assertEquals(0.9, a().avgAttackChargeAbove30pct);
        assertEquals(5, a().meleeHits);
    }

    @Test
    void aCritAfterTheKillingBlowStillCounts() {
        begin();
        arena.sessions.onHealth(A, 0.2);
        arena.run(1).swing(A, B, 1, 0.4);
        arena.sessions.onDeath(B, A, List.of());
        arena.sessions.onCrit(A, B);
        arena.run(1);
        assertEquals(1, a().critsBelow30pct);
    }

    @Test
    void averagesNeedAMeasuredHit() {
        begin();
        arena.sessions.onHealth(A, 0.2);
        arena.run(1).hit(A, B, 1);
        finish();
        assertEquals(1, a().meleeHitsBelow30pct);
        assertNull(a().avgAttackChargeBelow30pct);
        assertNull(a().avgAttackChargeAbove30pct);
    }

    @Test
    void unknownHealthGivesNoLowHealthFields() {
        begin();
        arena.swing(A, B, 1, 1);
        finish();
        assertNull(a().meleeHitsBelow30pct);
        assertNull(a().critsBelow30pct);
        assertNull(a().avgAttackChargeBelow30pct);
        assertNull(a().avgAttackChargeAbove30pct);
    }

    // ---- Consumption ----

    @Test
    void finishedAndReleased() {
        begin();
        eat(A, 0, 31);
        arena.sessions.onConsumeFinished(A);
        arena.run(1);
        release(A);
        eat(A, 0, 4);
        release(A);
        arena.run(1);
        eat(A, 0, 5);
        release(A);
        arena.run(1).hit(A, B, 1);
        finish();
        assertEquals(1, a().consumesFinished);
        assertEquals(1, a().consumesInterrupted, "only the one of 5 ticks");
    }

    @Test
    void aFinishWithoutAnAttemptIsIgnored() {
        begin();
        arena.sessions.onConsumeFinished(A);
        arena.hit(A, B, 1);
        finish();
        assertEquals(0, a().consumesFinished);
    }

    @Test
    void anAttemptRestartedBetweenTwoPolls() {
        begin();
        eat(A, 0, 10);
        arena.run(1);
        eat(A, 2, 7);
        release(A);
        arena.run(1).hit(A, B, 1);
        finish();
        assertEquals(2, a().consumesInterrupted);
    }

    @Test
    void deathCountsARunningAttemptAndQuitDropsIt() {
        begin();
        eat(B, 0, 8);
        arena.sessions.onDeath(B, A, List.of());
        arena.run(1);
        assertEquals(1, b().consumesInterrupted);

        arena = new Arena();
        arena.brawl();
        arena.run(1);
        eat(B, 0, 8);
        arena.quit(B, DisconnectReason.MANUAL).run(2);
        assertEquals(0, b().consumesInterrupted);
        assertEquals(0, b().consumesFinished);
    }

    @Test
    void damageBetweenTwoPollsCounts() {
        begin();
        hitEating(B, A, 4);
        arena.hit(B, A, 2);
        finish();
        assertEquals(4, a().damageTakenConsuming);
    }

    @Test
    void eatingAfterTheLastBlowIsLeftOut() {
        begin();
        arena.run(5);
        eat(A, 0, 31, B);
        arena.sessions.onConsumeFinished(A);
        arena.run(1);
        eat(A, 0, 9, B);
        release(A);
        finish();
        assertEquals(0, a().consumesFinished);
        assertEquals(0, a().consumesInterrupted);
        assertEquals(0, windows(b(), "consuming"));
    }

    @Test
    void anAttemptWithABlowInItIsKept() {
        begin();
        arena.run(5);
        eat(A, 0, 2, B);
        arena.run(1);
        hitEating(B, A, 3);
        arena.run(1);
        eat(A, 4, 31, B);
        arena.sessions.onConsumeFinished(A);
        finish();
        assertEquals(1, a().consumesFinished);
        assertEquals(1, windows(b(), "consuming"));
    }

    // ---- Combo taken ----

    @Test
    void gapsOf30TicksContinueAndOf31Break() {
        arena.run(1).active(A, B).hit(A, B, 1).run(30).hit(A, B, 1).run(30).hit(A, B, 1)
                .run(31).hit(A, B, 1).run(31).hit(A, B, 1);
        finish();
        assertEquals(3, b().maxComboTaken);
        assertEquals(1, b().combosTaken);
        assertEquals(3000, b().comboTakenAvgMs);
        assertEquals(0, a().maxComboTaken);
        assertNull(a().comboTakenAvgMs);
    }

    @Test
    void anOwnHitAndABlockEndTheStreak() {
        arena.run(1).active(A, B).hit(A, B, 1).hit(A, B, 1).hit(B, A, 1).hit(A, B, 1).hit(A, B, 1);
        arena.sessions.onShieldHit(A, B, false, WeaponKind.SWORD);
        arena.hit(A, B, 1).hit(A, B, 1);
        finish();
        assertEquals(2, b().maxComboTaken);
        assertEquals(0, b().combosTaken);
    }

    @Test
    void twoAttackersInARowAndTheAverage() {
        arena.run(1).active(A, B, C).hit(A, B, 1).run(2).hit(C, B, 1).run(2).hit(A, B, 1).run(2).hit(C, B, 1)
                .run(40).hit(A, B, 1).run(4).hit(A, B, 1).run(4).hit(A, B, 1);
        finish();
        assertEquals(4, b().maxComboTaken);
        assertEquals(2, b().combosTaken);
        assertEquals(350, b().comboTakenAvgMs, "6 and 8 ticks");
    }

    // ---- Water and totem ----

    @Test
    void waterTicksUpToTheLastBlow() {
        begin();
        for (int i = 0; i < 3; i++) {
            arena.sessions.onWater(A);
            arena.run(1);
        }
        arena.hit(A, B, 1);
        arena.sessions.onWater(A); // in the tick of the blow
        arena.run(1);
        arena.sessions.onWater(A);
        finish();
        assertEquals(4, a().waterTicks);
        assertEquals(0, b().waterTicks);
    }

    /** One poll of the totem state; returns what the core asked for. */
    private boolean totemPoll(UUID player, boolean inHand, boolean spare) {
        boolean without = arena.sessions.onTotemCheck(player, inHand);
        if (without) arena.sessions.onTotemless(player, spare);
        arena.run(1);
        return without;
    }

    @Test
    void noTotemAtAllGivesNoFields() {
        begin();
        arena.sessions.onVitals(A, 0.2, 0);
        assertTrue(totemPoll(A, false, false));
        arena.hit(A, B, 1);
        finish();
        assertNull(a().totemlessThreatTicks);
        assertNull(a().totemlessThreatTicksWithSpare);
    }

    @Test
    void lowHealthWithAndWithoutASpare() {
        begin();
        arena.sessions.onVitals(A, 0.3, 0);
        assertFalse(totemPoll(A, false, true), "30% is no threat");
        arena.sessions.onVitals(A, 0.29, 0);
        assertFalse(totemPoll(A, true, false), "a totem in hand");
        totemPoll(A, false, true);
        totemPoll(A, false, true);
        totemPoll(A, false, false);
        arena.hit(A, B, 1).run(1);
        totemPoll(A, false, true); // the idle tail
        finish();
        assertEquals(3, a().totemlessThreatTicks);
        assertEquals(2, a().totemlessThreatTicksWithSpare);
    }

    @Test
    void aPopIsAThreatFor100Ticks() {
        begin();
        arena.sessions.onVitals(A, 1, 0);
        arena.sessions.onTotemPop(A, B, false);
        assertTrue(totemPoll(A, false, false));
        arena.run(99);
        assertTrue(totemPoll(A, false, false), "tick 100");
        assertFalse(totemPoll(A, false, false), "tick 101");
        arena.hit(A, B, 1);
        finish();
        assertEquals(2, a().totemlessThreatTicks);
        assertEquals(0, a().totemlessThreatTicksWithSpare);
    }

    // ---- Missed mace smashes ----

    /** What the swing hook does: asks first, then reports the opponents in reach. */
    private void swingMace(UUID player, UUID... near) {
        if (arena.sessions.wantsMaceSwing(player, 12)) arena.sessions.onMaceSwing(player, Set.of(near));
    }

    private void land(UUID player) {
        arena.sessions.onFalling(player, true);
    }

    private void smash() {
        arena.hit(A, B, 5, DamageKind.MELEE, MACE, 12);
    }

    @Test
    void aSwingAndALandingIsAMiss() {
        begin();
        swingMace(A, B);
        arena.run(3);
        land(A);
        arena.run(1).hit(B, A, 4);
        finish();
        assertEquals(1, a().maceMisses);
        assertEquals(0, a().maceSmashes);
        assertEquals(1, a().maceMissesPunished);
        assertEquals(4, a().maceMissDamageTaken);
        assertEquals(1, windows(b(), "mace_miss"));
        assertEquals(1, converted(b(), "mace_miss"));
        assertEquals(0, windows(a(), "mace_miss"));
    }

    @Test
    void aContactAroundTheSwingIsNoMiss() {
        begin();
        swingMace(A, B);
        smash();
        arena.run(1);
        land(A);
        arena.run(10);
        smash(); // the client sends the attack first
        swingMace(A, B);
        arena.run(1);
        swingMace(A, B);
        arena.run(1);
        swingMace(A, B);
        land(A);
        arena.run(1).hit(A, B, 1);
        finish();
        assertEquals(2, a().maceSmashes);
        assertEquals(0, a().maceMisses);
    }

    @Test
    void aBlockedSmashIsAContact() {
        begin();
        arena.sessions.onShieldHit(A, B, false, WeaponKind.MACE, 10, 12);
        arena.run(1);
        swingMace(A, B);
        land(A);
        arena.hit(A, B, 1);
        finish();
        assertEquals(0, a().maceMisses);
        assertEquals(0, a().maceSmashes, "no damage");
    }

    @Test
    void oneFallIsOneMissAndTheRecoveryCountsNoSecondOne() {
        begin();
        swingMace(A, B);
        arena.run(1);
        swingMace(A, B);
        arena.run(1);
        land(A);
        arena.run(10);
        swingMace(A, B);
        land(A);
        arena.run(1).hit(A, B, 1);
        finish();
        assertEquals(1, a().maceMisses);
    }

    @Test
    void theAttemptEndsAfter40Ticks() {
        begin();
        swingMace(A, B);
        arena.run(39);
        arena.sessions.onFalling(A, false);
        arena.sessions.onDeath(A, B, List.of(), DeathCause.PLAYER_MELEE, DamageBucket.MELEE);
        arena.run(1);
        assertEquals(0, a().maceMisses, "not yet");

        arena = new Arena();
        begin();
        swingMace(A, B);
        arena.run(40);
        arena.sessions.onFalling(A, false);
        arena.hit(A, B, 1);
        finish();
        assertEquals(1, a().maceMisses);
    }

    @Test
    void fallDamageArrivesBeforeTheLandingIsPolled() {
        begin();
        swingMace(A, B);
        arena.run(2);
        arena.sessions.onFallDamage(A, 9);
        land(A);
        arena.sessions.onFallDamage(A, 5); // after the first landing
        arena.run(1).hit(A, B, 1);
        finish();
        assertEquals(9, a().maceMissFallDamage);
    }

    @Test
    void fallDamageAtALandingAfterTheLimit() {
        begin();
        swingMace(A, B);
        arena.run(40);
        arena.sessions.onFalling(A, false);
        arena.run(60);
        swingMace(A, B); // still the same fall
        arena.sessions.onFallDamage(A, 9);
        land(A);
        arena.run(1);
        arena.sessions.onFallDamage(A, 5);
        arena.hit(A, B, 1);
        finish();
        assertEquals(1, a().maceMisses);
        assertEquals(9, a().maceMissFallDamage);
    }

    @Test
    void fallDamageWithoutASwingIsNotAMiss() {
        begin();
        arena.sessions.onFallDamage(A, 9);
        arena.hit(A, B, 1);
        finish();
        assertEquals(0, a().maceMissFallDamage);
    }

    @Test
    void punishedUpToTick50() {
        begin();
        swingMace(A, B);
        land(A);
        arena.run(50).hit(B, A, 4);
        finish();
        assertEquals(1, a().maceMissesPunished);
        assertEquals(4, a().maceMissDamageTaken);

        arena = new Arena();
        begin();
        swingMace(A, B);
        land(A);
        arena.run(51).hit(B, A, 4);
        finish();
        assertEquals(1, a().maceMisses);
        assertEquals(0, a().maceMissesPunished);
        assertEquals(0, a().maceMissDamageTaken);
        assertEquals(0, converted(b(), "mace_miss"));
    }

    @Test
    void aMissAfterTheLastBlowIsLeftOut() {
        begin();
        arena.run(5);
        swingMace(A, B);
        arena.sessions.onFallDamage(A, 9);
        land(A);
        finish();
        assertEquals(0, a().maceMisses);
        assertEquals(0, a().maceMissFallDamage);
        assertEquals(0, windows(b(), "mace_miss"));
    }

    @Test
    void aLethalFallIsAMiss() {
        begin();
        swingMace(A, B);
        arena.sessions.onFallDamage(A, 20);
        arena.sessions.onDeath(A, null, List.of(), DeathCause.FALL, null);
        arena.run(1);
        assertEquals(1, a().maceMisses);
        assertEquals(20, a().maceMissFallDamage);
        assertEquals(0, windows(b(), "mace_miss"), "nothing to use against the dead");
    }

    @Test
    void anyOtherDeathDropsTheAttempt() {
        begin();
        swingMace(A, B);
        arena.sessions.onDeath(A, B, List.of(), DeathCause.PLAYER_MELEE, DamageBucket.MELEE);
        arena.run(1);
        assertEquals(0, a().maceMisses);

        // An ender pearl kills with fall damage too, but that is no fall
        arena = new Arena();
        begin();
        swingMace(A, B);
        arena.sessions.onDeath(A, null, List.of(), DeathCause.FALL, null);
        arena.run(1);
        assertEquals(0, a().maceMisses);
    }

    @Test
    void nobodyInReachIsNoAttempt() {
        begin();
        swingMace(A);
        arena.sessions.onFallDamage(A, 9);
        land(A);
        arena.hit(A, B, 1);
        finish();
        assertEquals(0, a().maceMisses);
        assertEquals(0, a().maceMissFallDamage);
    }

    @Test
    void aSwingIsNoActivity() {
        arena.run(1).active(A).hit(A, B, 10);
        arena.run(1);
        swingMace(B, A);
        land(B);
        arena.run(1).hit(A, B, 10);
        finish();
        assertTrue(b().afk);
    }

    // ---- Windows ----

    @Test
    void oneHitConvertsEveryKindOnceEach() {
        begin();
        disable(A, B);
        eat(B, 0, 6, A);
        arena.run(1).hit(A, B, 1).run(1).hit(A, B, 1);
        finish();
        assertEquals(1, windows(a(), "shield_disabled"));
        assertEquals(1, converted(a(), "shield_disabled"));
        assertEquals(1, windows(a(), "consuming"));
        assertEquals(1, converted(a(), "consuming"));
        assertEquals(List.copyOf(a().opponentWindows.keySet()), KEYS);
        assertEquals(List.copyOf(b().opponentWindowsConverted.keySet()), KEYS);
    }

    @Test
    void theConsumingWindowClosesWithTheAttempt() {
        begin();
        eat(B, 0, 6, A);
        release(B);
        arena.run(1).hit(A, B, 1).run(1);
        eat(B, 0, 31, A);
        arena.sessions.onConsumeFinished(B);
        arena.run(1).hit(A, B, 1);
        finish();
        assertEquals(2, windows(a(), "consuming"));
        assertEquals(0, converted(a(), "consuming"));
    }

    @Test
    void anAttemptSeenLateStillOpensOneWindow() {
        begin();
        eat(B, 9, 12, A);
        arena.run(1).hit(A, B, 1);
        finish();
        assertEquals(1, windows(a(), "consuming"));
    }

    @Test
    void deathClosesTheWindowsOnAPlayer() {
        arena.run(1).active(A, B, C).hit(A, B, 1).hit(C, A, 1).hit(A, C, 1);
        disable(A, B);
        arena.sessions.onDeath(B, C, List.of());
        arena.run(1).hit(A, B, 1); // back in the same fight
        finish();
        assertEquals(1, arena.sessions.sessions().size() + arena.records.size());
        assertEquals(1, windows(a(), "shield_disabled"));
        assertEquals(0, converted(a(), "shield_disabled"));
    }

    @Test
    void mergingTwoFightsKeepsTheValues() {
        UUID d = new UUID(0, 4);
        arena.run(1).active(A, B, C, d).hit(A, B, 1).hit(C, d, 1);
        disable(C, d);
        arena.sessions.onWater(C);
        arena.hit(C, d, 1).hit(C, d, 1);
        eat(C, 0, 6, d);
        release(C);
        arena.run(1).hit(C, B, 1);
        finish();
        assertEquals(1, arena.records.size());
        assertEquals(1, arena.last(d).shieldDisablesTaken);
        assertEquals(2, arena.last(d).damageTakenShieldDisabled);
        assertEquals(2, arena.last(d).maxComboTaken, "the blocked break ended the first streak");
        assertEquals(1, windows(arena.last(C), "shield_disabled"));
        assertEquals(1, converted(arena.last(C), "shield_disabled"));
        assertEquals(1, windows(arena.last(d), "consuming"));
        assertEquals(1, arena.last(C).waterTicks);
        assertEquals(1, arena.last(C).consumesInterrupted);
    }

    // ---- Safety ----

    /** A short fight with every new event, or the same fight without them. */
    private static Arena scripted(boolean events) {
        Arena arena = new Arena();
        arena.gear.put(A, List.of(SWORD, AXE, MACE));
        arena.starts.put(A, new PlayerSnapshot("Alice", List.of(SWORD, AXE, MACE), null, 1, 30));
        arena.starts.put(B, new PlayerSnapshot("Bobby", List.of(SWORD), null, 1, 30));
        for (int fight = 0; fight < 3; fight++) {
            arena.run(1).active(A, B).swing(A, B, 3, 1).swing(B, A, 3, 0.8);
            arena.sessions.onShieldHit(A, B, true, WeaponKind.AXE);
            arena.sessions.onVitals(A, 0.2, 30);
            arena.sessions.onVitals(B, 0.2, 30);
            arena.run(5).swing(A, B, 2, 0.6);
            arena.sessions.onCrit(A, B);
            if (events) {
                for (int i = 0; i <= 8; i++) {
                    if (arena.sessions.onConsuming(B, i)) arena.sessions.onConsumingSeen(B, Set.of(A));
                }
                arena.sessions.onWater(B);
                if (arena.sessions.onTotemCheck(A, false)) arena.sessions.onTotemless(A, true);
                if (arena.sessions.onTotemCheck(B, false)) arena.sessions.onTotemless(B, true);
                arena.hit(new Hit(A, B, 2, DamageKind.MELEE, SWORD, 0, 1, 1, false, false, false, 0, 0, true));
                arena.sessions.onConsumeFinished(B);
                arena.run(3);
                if (arena.sessions.wantsMaceSwing(A, 12)) arena.sessions.onMaceSwing(A, Set.of(B));
                arena.sessions.onFallDamage(A, 4);
                arena.sessions.onFalling(A, true);
                arena.run(1);
            } else {
                arena.swing(A, B, 2, 1);
                arena.run(4);
            }
            arena.swing(B, A, 2, 1).swing(B, A, 2, 1).swing(B, A, 2, 1);
            arena.swing(A, B, 1, 1).swing(A, B, 1, 1).swing(A, B, 1, 1);
            arena.hit(A, B, 5, DamageKind.MELEE, MACE, 12).run(80).active(B).swing(A, B, 8, 1);
            arena.sessions.onDeath(B, A, List.of());
            arena.run(1);
            arena.millis += 3_600_000;
        }
        return arena;
    }

    @Test
    void nothingTheRatingReadsChanges() {
        Arena with = scripted(true);
        Arena without = scripted(false);
        for (UUID p : List.of(A, B)) {
            assertEquals(StorageManager.GSON.toJson(without.profiles.get(p)), StorageManager.GSON.toJson(with.profiles.get(p)));
        }
        List<String> kits = List.of("kit", "outcome", "techniques");
        assertTrue(StorageManager.GSON.toJson(with.profiles.get(A)).contains(kits.get(0)));
        for (int i = 0; i < 3; i++) {
            for (UUID p : List.of(A, B)) {
                JsonObject a = StorageManager.GSON.toJsonTree(with.records.get(i).participant(p)).getAsJsonObject();
                JsonObject b = StorageManager.GSON.toJsonTree(without.records.get(i).participant(p)).getAsJsonObject();
                assertTrue(a.keySet().containsAll(FIELDS), "every new field is filled: " + a.keySet());
                FIELDS.forEach(f -> {
                    a.remove(f);
                    b.remove(f);
                });
                assertEquals(b, a);
            }
        }
        for (FightRecord r : with.records) {
            for (FightRecord.Participant p : r.participants) {
                for (String kind : KEYS) assertTrue(converted(p, kind) <= windows(p, kind), p.name + " " + kind);
            }
        }
    }

    @Test
    void onlyTheTelemetryAndTheRecordKnowTheFields() throws IOException {
        Path sources = Path.of("src/main/java/dev/pvpanalysis");
        List<String> names = new ArrayList<>(FIELDS);
        for (String field : FIELDS) {
            StringBuilder camel = new StringBuilder();
            for (String part : field.split("_")) {
                camel.append(camel.isEmpty() ? part : Character.toUpperCase(part.charAt(0)) + part.substring(1));
            }
            names.add(camel.toString());
        }
        List<String> offenders = new ArrayList<>();
        int scanned = 0;
        for (String dir : List.of("core/rating", "core/review", "core/export", "network", "client", "mc/menu")) {
            try (Stream<Path> files = Files.walk(sources.resolve(dir))) {
                for (Path f : files.filter(f -> f.toString().endsWith(".java")).toList()) {
                    scanned++;
                    String text = Files.readString(f);
                    names.stream().filter(text::contains).forEach(n -> offenders.add(f + ": " + n));
                }
            }
        }
        assertTrue(scanned > 10, "sources found");
        assertEquals(List.of(), offenders);
    }

    @Test
    void olderLayoutsAreExportedWithoutTheNewKeys(@TempDir Path dir) throws Exception {
        String participant = "\"participants\":[{\"uuid\":\"" + A + "\",\"name\":\"p1\",\"outcome\":\"WIN\","
                + "\"damage_dealt\":20.0}]}";
        String one = "{\"fight_id\":\"00000000-0000-0000-0000-000000000009\",\"timestamp\":1700000000000," + participant;
        String two = "{\"fight_id\":\"00000000-0000-0000-0000-000000000010\",\"timestamp\":1700000000001,"
                + "\"schema_version\":2," + participant;
        Files.writeString(dir.resolve("fights_history.jsonl"), one + "\n" + two + "\n");
        Arena scripted = scripted(true);
        StorageManager storage = new StorageManager(dir);
        try {
            FightRecord old = storage.lastFight(A).join();
            assertNull(old.participant(A).shieldDisablesTaken);
            assertNull(old.participant(A).opponentWindows);
            storage.append(scripted.records.get(0));
            var metadata = DatasetExporter.metadata(new Environment("9", "fabric", "1", "1.21.1"), scripted.config,
                    scripted.millis);
            var export = storage.exportDataset(metadata, scripted.millis).join();
            List<String> lines = Files.readAllLines(export.file());
            assertEquals(4, lines.size());
            assertEquals(4, JsonParser.parseString(lines.get(0)).getAsJsonObject().get("dataset_version").getAsInt());
            for (String line : lines.subList(1, 3)) {
                assertEquals(Set.of("uuid", "outcome", "damage_dealt"), JsonParser.parseString(line).getAsJsonObject()
                        .getAsJsonArray("participants").get(0).getAsJsonObject().keySet());
            }
            String text = Files.readString(export.file());
            assertFalse(text.matches("(?s).*[0-9a-f]{8}-[0-9a-f]{4}-.*"), "a uuid is left");
            assertFalse(text.contains("Alice") || text.contains("Bobby") || text.contains("\"name\""), "a name is left");
            for (var element : JsonParser.parseString(lines.get(3)).getAsJsonObject().getAsJsonArray("participants")) {
                JsonObject p = element.getAsJsonObject();
                assertTrue(p.keySet().containsAll(FIELDS), p.keySet().toString());
                for (String map : List.of("opponent_windows", "opponent_windows_converted")) {
                    assertEquals(KEYS, List.copyOf(p.getAsJsonObject(map).keySet()));
                }
            }
        } finally {
            storage.close();
        }
    }

    @Test
    void writingARecordTwiceChangesNothing() {
        begin();
        eat(B, 0, 6, A);
        arena.sessions.onWater(A);
        arena.run(1).hit(A, B, 1);
        finish();
        var state = arena.ended.get(0).participant(A);
        FightRecord.Participant first = new FightRecord.Participant();
        FightRecord.Participant second = new FightRecord.Participant();
        state.telemetry.writeTo(first, 0);
        state.telemetry.writeTo(second, 0);
        assertEquals(StorageManager.GSON.toJson(first), StorageManager.GSON.toJson(second));
        assertEquals(Map.of("shield_disabled", 0, "consuming", 1, "mace_miss", 0), first.opponentWindows);
    }
}
