package dev.pvpanalysis.core.review;

import dev.pvpanalysis.core.config.PvpConfig;
import dev.pvpanalysis.core.model.FightRecord;
import dev.pvpanalysis.core.model.FightSample;
import dev.pvpanalysis.core.model.PlayerProfile;
import dev.pvpanalysis.core.text.Msg;
import dev.pvpanalysis.core.text.Texts;

import java.util.ArrayList;
import java.util.List;

import static dev.pvpanalysis.core.text.Format.num;

/**
 * What a player is told after a spar: the breakdown, the Skill this one fight was worth, and tips.
 *
 * @param skill score of this fight alone, 0..1000; the profile keeps its own
 */
public record SparReport(Msg header, List<FightBreakdown.Line> lines, List<Msg> advice, double skill) {
    /** @param sample what the fight would have added to the profile; it is only read */
    public static SparReport of(FightRecord f, FightRecord.Participant p, FightSample sample, PvpConfig c) {
        // The review of an imaginary player who has only ever fought like this
        PlayerProfile profile = new PlayerProfile(p.uuid, p.name, c.eloStart);
        profile.skill = p.fightScore;
        profile.validFights = c.minFightsForTier;
        profile.samples.add(sample);
        // A spar is one fight, so it is judged like a tab of its kit; no kit is judged like Overall
        PlayerReview review = PlayerReviewAnalyzer.analyze(profile, sample.kit, null, c);

        List<FightBreakdown.Line> lines = new ArrayList<>();
        lines.add(new FightBreakdown.Line(Texts.RESULT.of(), FightBreakdown.result(p)));
        lines.addAll(FightBreakdown.metrics(p));
        if (!review.strengths.isEmpty()) {
            lines.add(new FightBreakdown.Line(Texts.STRENGTHS.of(),
                    Texts.join(review.strengths.stream().map(PlayerReviewAnalyzer::labelled).toList())));
        }
        lines.add(new FightBreakdown.Line(Texts.SPAR_SKILL.of(),
                (f.valid ? Texts.SPAR_SKILL_VALUE : Texts.SPAR_SKILL_SHORT).of(num(p.fightScore), review.currentTier)));
        return new SparReport(Texts.SPAR_HEADER.of(FightBreakdown.opponents(f, p), num(f.durationSeconds)),
                lines, List.copyOf(review.advice), p.fightScore);
    }
}
