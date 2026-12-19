package dev.pvpanalysis;

import dev.pvpanalysis.core.config.PvpConfig;
import dev.pvpanalysis.core.model.FightSample;
import dev.pvpanalysis.core.model.Outcome;
import dev.pvpanalysis.core.rating.SkillCalculator;
import dev.pvpanalysis.core.rating.SoftEloCalculator;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RatingTest {
    private final PvpConfig c = new PvpConfig();

    private static FightSample sample(double all, double weight) {
        FightSample s = new FightSample();
        s.damageRatio = s.mechanics = s.efficiency = s.consistency = all;
        s.weight = weight;
        return s;
    }

    @Test
    void eloIsAsymmetric() {
        assertEquals(12, SoftEloCalculator.gain(1000, 1000, 1, 1, c), 1e-9);
        assertEquals(6, SoftEloCalculator.loss(1000, 1000, 1, 1, c), 1e-9);
        assertTrue(SoftEloCalculator.gain(1000, 1400, 1, 1, c) > 20, "upset win pays more");
    }

    @Test
    void eloLossIsCapped() {
        c.eloKLoss = 100;
        assertEquals(15, SoftEloCalculator.capLoss(SoftEloCalculator.loss(2000, 1000, 1, 1, c), c), 1e-9);
    }

    @Test
    void gearPenaltyOnlyWhenEnabled() {
        assertEquals(1, SoftEloCalculator.gearFactor(2000, 1000, c));
        c.gearPenaltyEnabled = true;
        assertEquals(0.8, SoftEloCalculator.gearFactor(1000, 800, c), 1e-9);
        assertEquals(0.5, SoftEloCalculator.gearFactor(1000, 10, c), 1e-9);
        assertEquals(1, SoftEloCalculator.gearFactor(10, 1000, c));
    }

    @Test
    void decayNeverGoesBelowStart() {
        assertEquals(1100, SoftEloCalculator.decay(1100, 10, c), "disabled by default");
        c.eloDecayEnabled = true;
        assertEquals(1080, SoftEloCalculator.decay(1100, 10, c), 1e-9);
        assertEquals(1000, SoftEloCalculator.decay(1010, 100, c), 1e-9);
        assertEquals(900, SoftEloCalculator.decay(900, 100, c), 1e-9);
    }

    @Test
    void fightScoreUsesConfiguredWeights() {
        FightSample s = new FightSample();
        s.damageRatio = 1;
        assertEquals(350, SkillCalculator.fightScore(s, c), 1e-9);
        s.mechanics = 1;
        assertEquals(650, SkillCalculator.fightScore(s, c), 1e-9);
        s.efficiency = 1;
        assertEquals(850, SkillCalculator.fightScore(s, c), 1e-9);
        s.consistency = 1;
        assertEquals(1000, SkillCalculator.fightScore(s, c), 1e-9);
    }

    @Test
    void skillIsMovingAverageNotSum() {
        List<FightSample> samples = new ArrayList<>();
        for (int i = 0; i < 50; i++) samples.add(sample(0.2, 1));
        assertEquals(200, SkillCalculator.skill(samples, c), 1e-6, "more fights do not add score");
        for (int i = 0; i < 25; i++) samples.add(sample(0.8, 1));
        assertEquals(800, SkillCalculator.skill(samples, c), 1e-6, "only the last 25 fights matter");
        assertEquals(0, SkillCalculator.skill(List.of(), c));
    }

    @Test
    void repeatFightsDoNotFlushWindow() {
        List<FightSample> samples = new ArrayList<>();
        for (int i = 0; i < 25; i++) samples.add(sample(0.2, 1));
        for (int i = 0; i < 25; i++) samples.add(sample(1.0, 0.25));
        // 25 repeats are worth 6.25 fights, 19 real ones remain
        double others = (6.25 * 1000 + 18 * 200) / 24.25;
        double worst = 1 - 0.65 * (others - 200 - 100) / 200; // about 200 points below the others: half the discount
        assertEquals((6.25 * 1000 + (18 + worst) * 200) / (24.25 + worst), SkillCalculator.skill(samples, c), 1e-6);
    }

    @Test
    void componentFormulas() {
        assertEquals(0.5, SkillCalculator.damageRatio(10, 10), 1e-9);
        assertEquals(0.75, SkillCalculator.damageRatio(30, 10), 1e-9);
        assertEquals(1, SkillCalculator.resourceEfficiency(0, 50, c), 1e-9);
        assertEquals(0.5, SkillCalculator.resourceEfficiency(150, 100, c), 1e-9);
        assertEquals(0, SkillCalculator.resourceEfficiency(0, 0, c), 1e-9);
        assertEquals(1, SkillCalculator.consistency(Outcome.WIN, true), 1e-9);
        assertEquals(0.7, SkillCalculator.consistency(Outcome.DRAW, true), 1e-9);
        assertEquals(0, SkillCalculator.consistency(Outcome.LOSS, false), 1e-9);
    }
}
