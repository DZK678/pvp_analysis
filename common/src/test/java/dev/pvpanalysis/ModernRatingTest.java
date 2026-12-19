package dev.pvpanalysis;

import com.google.gson.JsonObject;
import dev.pvpanalysis.core.combat.ParticipantState;
import dev.pvpanalysis.core.config.ConfigManager;
import dev.pvpanalysis.core.config.PvpConfig;
import dev.pvpanalysis.core.export.DossierBuilder;
import dev.pvpanalysis.core.model.CombatStyleProfile;
import dev.pvpanalysis.core.model.FightRecord;
import dev.pvpanalysis.core.model.FightSample;
import dev.pvpanalysis.core.model.Outcome;
import dev.pvpanalysis.core.model.PlayerProfile;
import dev.pvpanalysis.core.model.PlayerSnapshot;
import dev.pvpanalysis.core.rating.SkillCalculator;
import dev.pvpanalysis.core.rating.StyleCalculator;
import dev.pvpanalysis.core.storage.StorageManager;
import dev.pvpanalysis.core.technique.Technique;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** New Mechanics / Resource Efficiency parts, style tags, list config and export fields. */
class ModernRatingTest {
    private final PvpConfig c = new PvpConfig();

    @TempDir
    Path dir;

    private static final double BASE = 0.75 * (1 - 1 / 36.0) * 0.5 + 0.1125 + 0.05;

    /** 10 hits, 5 crits, a 4-hit combo, one shield break and a Stun Slam with a mace. */
    private static ParticipantState fighter() {
        ParticipantState p = new ParticipantState(UUID.randomUUID(), new PlayerSnapshot("p", List.of()));
        p.meleeHits = 10;
        p.crits = 5;
        p.maxCombo = 4;
        p.shieldsDisabled = 1;
        p.maceHits = 2;
        p.techniques.put(Technique.STUN_SLAM, 1);
        return p;
    }

    @Test
    void mechanicsOfAFightWithoutOptionalParts() {
        // 0.75 * critScore(50%) * 0.50 + 0.375 * 0.30 + 0.25 * 0.20
        assertEquals(BASE, SkillCalculator.mechanics(fighter()), 1e-9);
    }

    @Test
    void attackChargeRewardsDisciplineAndPunishesSpam() {
        ParticipantState full = fighter();
        full.chargedHits = 10;
        full.chargeSum = 10;
        ParticipantState spam = fighter();
        spam.chargedHits = 10;
        spam.chargeSum = 3;
        assertEquals((BASE + 0.15) / 1.15, SkillCalculator.mechanics(full), 1e-9);
        assertEquals(BASE / 1.15, SkillCalculator.mechanics(spam), 1e-9);
        assertEquals(1, SkillCalculator.attackChargeScore(0.95), 1e-9);
        assertEquals(1, SkillCalculator.attackChargeScore(0.9), 1e-9);
        assertEquals(0.5, SkillCalculator.attackChargeScore(0.7), 1e-9);
        assertEquals(0, SkillCalculator.attackChargeScore(0.4), 1e-9);
    }

    @Test
    void defenseCombinesParriesJumpResetsAndMaceBlocks() {
        ParticipantState p = fighter();
        assertNull(SkillCalculator.defense(p), "nothing to defend against");
        p.meleeHitsTaken = 2;
        assertNull(SkillCalculator.defense(p), "two hits taken say too little");
        p.meleeHitsTaken = 10;
        assertEquals(0, SkillCalculator.defense(p), 1e-9);
        p.techniques.put(Technique.JUMP_RESET, 4); // 40% of the hits: already perfect
        p.shieldBlocks = 4;
        p.shieldParries = 2;
        assertEquals(0.9, SkillCalculator.defense(p), 1e-9, "half parried: 0.8");
        p.techniques.put(Technique.MACE_BLOCK, 1);
        assertEquals(1, SkillCalculator.defense(p), 1e-9);
        assertEquals((BASE + 0.10) / 1.10, SkillCalculator.mechanics(p), 1e-9);
    }

    @Test
    void retotemSpeed() {
        assertEquals(1, SkillCalculator.retotemScore(2), 1e-9);
        assertEquals(1, SkillCalculator.retotemScore(4), 1e-9);
        assertEquals(0.5, SkillCalculator.retotemScore(22), 1e-9);
        assertEquals(0, SkillCalculator.retotemScore(60), 1e-9);
        ParticipantState p = fighter();
        p.retotems = 2;
        p.retotemTicks = 8;
        assertEquals(4.0, SkillCalculator.avgRetotemTicks(p));
        assertEquals((BASE + 0.10) / 1.10, SkillCalculator.mechanics(p), 1e-9);
    }

    @Test
    void healEfficiencyScalesResourceEfficiency() {
        assertEquals(0.5, SkillCalculator.resourceEfficiency(300, 100, null, c), 1e-9);
        assertEquals(0.5, SkillCalculator.resourceEfficiency(300, 100, 0.7, c), 1e-9, "neither clean nor wasteful");
        assertEquals(0.625, SkillCalculator.resourceEfficiency(300, 100, 1.0, c), 1e-9, "clean heals");
        assertEquals(0.25, SkillCalculator.resourceEfficiency(300, 100, 0.0, c), 1e-9, "every heal wasted");
        ParticipantState p = fighter();
        assertNull(SkillCalculator.healEfficiency(p));
        p.heals = 4;
        p.wastedHeals = 1;
        assertEquals(0.75, SkillCalculator.healEfficiency(p), 1e-9);
        p.enemyHeals = 2;
        assertEquals(0.5, SkillCalculator.healEfficiency(p), 1e-9);
    }

    @Test
    void scoreStaysOnThousandScale() {
        ParticipantState p = fighter();
        p.chargedHits = 1;
        p.chargeSum = 1;
        p.retotems = 1;
        p.shieldBlocks = 1;
        p.shieldParries = 1;
        p.techniques.put(Technique.MACE_BLOCK, 9);
        p.techniques.put(Technique.WIND_BURST_CHAIN, 9);
        p.maxCombo = 99;
        p.crits = 10;
        p.comboHits = 10;
        p.shieldsDisabled = 9;
        assertEquals(1.0, SkillCalculator.mechanics(p), 1e-9);
        FightSample s = new FightSample();
        s.damageRatio = s.mechanics = s.efficiency = s.consistency = 1;
        assertEquals(1000, SkillCalculator.fightScore(s, c), 1e-9);
    }

    @Test
    void newTagsAndPartialCoefficients() {
        FightSample a = new FightSample();
        a.style = Map.of("attack_discipline", 0.8, "retotem_speed", 0.7, "spear", 0.5, "cart", 0.4,
                "elytra_mace", 0.5, "shield_parry", 1.0, "jump_reset", 0.6);
        FightSample b = new FightSample();
        b.style = Map.of("spear", 0.5, "cart", 0.4, "elytra_mace", 0.5);
        CombatStyleProfile profile = StyleCalculator.profile(List.of(a, b));
        assertEquals(1.0, profile.coefficients().get("shield_parry"), "averaged only where measured");
        assertTrue(profile.tags().containsAll(List.of("cooldown_disciplined", "fast_retotem", "spear_specialist",
                "cart_pvper", "elytra_mace", "shield_parry", "jump_resetter")), profile.tags().toString());
    }

    @Test
    void fightStyleLeavesOutWhatWasNotMeasured() {
        Map<String, Double> style = StyleCalculator.fightStyle(fighter(), 10);
        assertFalse(style.containsKey("attack_discipline"));
        assertFalse(style.containsKey("retotem_speed"));
        assertFalse(style.containsKey("shield_parry"));
        assertTrue(style.containsKey("spear") && style.containsKey("cart") && style.containsKey("elytra_mace"));
    }

    @Test
    void spearPatternsAreAListInConfig() throws Exception {
        Path file = dir.resolve("config.json");
        ConfigManager config = new ConfigManager(file);
        config.load();
        assertEquals("minecraft:*_spear,*:spear,*:*_spear", config.display("spearItemPatterns"));
        assertTrue(config.keys().contains("spearItemPatterns"));
        assertTrue(config.keys().contains("techniques.shieldParryMaxTicks"));
        assertNull(config.set("spearItemPatterns", "weapons:*_lance, spearmod:pike"));
        assertEquals(List.of("weapons:*_lance", "spearmod:pike"), config.get().spearItemPatterns);
        assertNotNull(config.set("spearItemPatterns", "Not A Pattern"));
        assertNotNull(config.set("techniques.shieldParryMinTicks", "12"), "min above max");
        assertNotNull(config.set("healWasteHealthFraction", "1.5"));
        assertNull(config.set("techniques.cobwebTrapRadius", "3"));

        ConfigManager reloaded = new ConfigManager(file);
        reloaded.load();
        assertEquals(List.of("weapons:*_lance", "spearmod:pike"), reloaded.get().spearItemPatterns);
        assertEquals(3.0, reloaded.get().techniques.cobwebTrapRadius);
        assertNull(reloaded.set("spearItemPatterns", "[]"));
        assertEquals("[]", reloaded.display("spearItemPatterns"));
    }

    @Test
    void exportUsesSnakeCaseAndOmitsWhatWasNotMeasured() {
        FightRecord.Participant p = new FightRecord.Participant();
        p.avgAttackCharge = 0.91;
        p.shieldParries = 2;
        JsonObject json = StorageManager.GSON.toJsonTree(p).getAsJsonObject();
        assertEquals(0.91, json.get("avg_attack_charge").getAsDouble());
        assertEquals(2, json.get("shield_parries").getAsInt());
        assertFalse(json.has("avg_retotem_ticks"), "null = not measured");
        assertTrue(json.has("melee_hits_taken") && json.has("wasted_heals") && json.has("enemy_heals"));
    }

    @Test
    void dossierAggregatesNewMetrics() {
        UUID me = new UUID(0, 1);
        long now = 1_700_000_000_000L;
        FightRecord first = fight(me, now - 1000, 10, 1.0, 1, 4.0);
        first.participants.get(0).shieldBlocks = 4;
        first.participants.get(0).shieldParries = 3;
        first.participants.get(0).healsUsed = 2;
        first.participants.get(0).wastedHeals = 1;
        FightRecord second = fight(me, now - 2000, 30, 0.6, 3, 12.0);
        second.participants.get(0).enemyHeals = 2;
        PlayerProfile profile = new PlayerProfile(me, "me", 1000);
        JsonObject d = DossierBuilder.build(profile, List.of(first, second), 7, now);
        assertEquals(0.7, d.get("avg_attack_charge").getAsDouble(), 1e-9, "weighted by hits");
        assertEquals(10.0, d.get("avg_retotem_ticks").getAsDouble(), 1e-9, "weighted by re-totems");
        assertEquals(0.75, d.get("shield_parry_rate").getAsDouble(), 1e-9);
        assertEquals(0.25, d.get("heal_efficiency").getAsDouble(), 1e-9);

        JsonObject empty = DossierBuilder.build(profile, List.of(), 7, now);
        assertFalse(empty.has("avg_attack_charge") || empty.has("heal_efficiency"));
    }

    private static FightRecord fight(UUID who, long at, int hits, double charge, int retotems, double retotemTicks) {
        FightRecord f = new FightRecord();
        f.fightId = UUID.randomUUID();
        f.timestamp = at;
        f.valid = true;
        FightRecord.Participant p = new FightRecord.Participant();
        p.uuid = who;
        p.name = "me";
        p.outcome = Outcome.WIN;
        p.skillCounted = true;
        p.meleeHits = hits;
        p.avgAttackCharge = charge;
        p.retotems = retotems;
        p.avgRetotemTicks = retotemTicks;
        f.participants.add(p);
        return f;
    }

    /** A fights B: {@code streaks} runs of {@code length} unanswered hits, B hits back after each one. */
    private static ParticipantState streaks(int streaks, int length, boolean crits) {
        Arena arena = new Arena().run(1);
        arena.active(Arena.A, Arena.B);
        for (int i = 0; i < streaks; i++) {
            for (int j = 0; j < length; j++) {
                arena.hit(Arena.A, Arena.B, 1);
                if (crits) arena.sessions.onCrit(Arena.A, Arena.B);
                arena.run(10);
            }
            arena.hit(Arena.B, Arena.A, 1).run(10);
        }
        return arena.sessions.sessions().iterator().next().participant(Arena.A);
    }

    @Test
    void steadyCombosMakeUpForMissingCrits() {
        ParticipantState combo = streaks(3, 6, false);
        assertEquals(0, combo.crits);
        assertEquals(1, SkillCalculator.comboScore(combo), 1e-9);
        // The three hits taken measure defense: 0 of 0.10 more weight. No shields and no mace or spear, so 0.50 less
        assertEquals(0.75 * 0.5 / 0.6, SkillCalculator.mechanics(combo), 1e-9, "the same as all crits without a combo");
        assertEquals(0.5 / 0.6, SkillCalculator.mechanics(streaks(3, 6, true)), 1e-9, "both styles at once");
    }

    @Test
    void oneLuckyComboIsNotAStyle() {
        ParticipantState p = streaks(18, 1, false);
        p.maxCombo = 6;
        p.comboHits = 6;
        p.meleeHits = 60;
        assertEquals(1 - 25 / 36.0, SkillCalculator.comboScore(p), 1e-9, "10% of the hits");
        // A single 3-hit combo is steady but short
        assertEquals(0.4, SkillCalculator.comboScore(streaks(1, 3, false)), 1e-9);
        assertEquals(0.2, SkillCalculator.comboLength(2), 1e-9);
        assertEquals(0, SkillCalculator.comboScore(streaks(6, 2, false)), 1e-9);
    }
}
