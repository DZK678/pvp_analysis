package dev.pvpanalysis.core.export;

import com.google.gson.JsonObject;
import dev.pvpanalysis.core.cost.LossReport;
import dev.pvpanalysis.core.model.CombatStyleProfile;
import dev.pvpanalysis.core.model.FightRecord;
import dev.pvpanalysis.core.model.Outcome;
import dev.pvpanalysis.core.model.PlayerProfile;
import dev.pvpanalysis.core.storage.StorageManager;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;

/** Period summary of one player for the external AI bot. */
public final class DossierBuilder {
    /** Field names become snake_case JSON keys. */
    private static final class Dossier {
        UUID uuid;
        String name;
        int periodDays;
        long generatedAt;
        double skill;
        double elo;
        double peakElo;
        int validFightsTotal;
        CombatStyleProfile overallStyle;

        int fights;
        int validFights;
        int wins;
        int losses;
        int draws;
        int combatLogs;
        double winRate;
        double eloChange;
        double avgDamageDealt;
        double avgDamageTaken;
        double avgCritRate;
        int bestCombo;
        double avgFightSeconds;
        Map<String, Integer> techniques = new TreeMap<>();
        Map<String, Double> periodStyle = new TreeMap<>();
        Map<String, Opponent> opponents = new TreeMap<>();
        LossReport lossReport;
        List<Point> timeline = new ArrayList<>();
    }

    private static final class Opponent {
        String name;
        int fights;
        int wins;
        int losses;
    }

    private record Point(long timestamp, UUID fightId, Outcome outcome, double skill, double elo) {
    }

    private DossierBuilder() {
    }

    /** @param fights the player's fights, newest first */
    public static JsonObject build(PlayerProfile profile, List<FightRecord> fights, int days, long now) {
        Dossier d = new Dossier();
        d.uuid = profile.uuid;
        d.name = profile.name;
        d.periodDays = days;
        d.generatedAt = now;
        d.skill = round(profile.skill);
        d.elo = round(profile.elo);
        d.peakElo = round(profile.peakElo);
        d.validFightsTotal = profile.validFights;
        d.overallStyle = profile.style;
        long since = now - days * 86_400_000L;
        d.lossReport = LossReport.of(profile.uuid, fights, since);

        for (FightRecord f : fights) {
            FightRecord.Participant p = f.participant(profile.uuid);
            if (p == null || f.timestamp < since) continue;
            d.fights++;
            if (p.combatLogged) d.combatLogs++;
            if (!p.eloCounted && !p.skillCounted) continue;
            d.validFights++;
            switch (p.outcome) {
                case WIN -> d.wins++;
                case LOSS -> d.losses++;
                case DRAW -> d.draws++;
            }
            d.eloChange += p.eloAfter - p.eloBefore;
            d.avgDamageDealt += p.damageDealt;
            d.avgDamageTaken += p.damageTaken;
            d.avgCritRate += p.critRate;
            d.avgFightSeconds += f.durationSeconds;
            d.bestCombo = Math.max(d.bestCombo, p.maxCombo);
            p.techniques.forEach((k, v) -> d.techniques.merge(k, v, Integer::sum));
            p.fightStyle.forEach((k, v) -> d.periodStyle.merge(k, v, Double::sum));
            for (FightRecord.Participant o : f.participants) {
                if (!p.damageTo.containsKey(o.uuid) && !o.damageTo.containsKey(p.uuid)) continue;
                Opponent op = d.opponents.computeIfAbsent(o.uuid.toString(), k -> new Opponent());
                if (op.name == null) op.name = o.name;
                op.fights++;
                if (p.outcome == Outcome.WIN) op.wins++;
                if (p.outcome == Outcome.LOSS) op.losses++;
            }
            d.timeline.add(new Point(f.timestamp, f.fightId, p.outcome, p.skillAfter, p.eloAfter));
        }
        if (d.validFights > 0) {
            int n = d.validFights;
            d.winRate = round((double) d.wins / n);
            d.avgDamageDealt = round(d.avgDamageDealt / n);
            d.avgDamageTaken = round(d.avgDamageTaken / n);
            d.avgCritRate = round(d.avgCritRate / n);
            d.avgFightSeconds = round(d.avgFightSeconds / n);
            d.periodStyle.replaceAll((k, v) -> round(v / n));
        }
        d.eloChange = round(d.eloChange);
        return StorageManager.GSON.toJsonTree(d).getAsJsonObject();
    }

    private static double round(double v) {
        return Math.round(v * 100) / 100.0;
    }
}
