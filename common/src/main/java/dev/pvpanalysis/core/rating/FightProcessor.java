package dev.pvpanalysis.core.rating;

import dev.pvpanalysis.core.combat.CombatSession;
import dev.pvpanalysis.core.combat.Defeat;
import dev.pvpanalysis.core.combat.FightValidator;
import dev.pvpanalysis.core.combat.ParticipantState;
import dev.pvpanalysis.core.config.PvpConfig;
import dev.pvpanalysis.core.cost.CombatCostTracker;
import dev.pvpanalysis.core.export.DatasetExporter;
import dev.pvpanalysis.core.model.DebuffThrow;
import dev.pvpanalysis.core.model.FightRecord;
import dev.pvpanalysis.core.model.FightSample;
import dev.pvpanalysis.core.model.Outcome;
import dev.pvpanalysis.core.model.PlayerProfile;
import dev.pvpanalysis.core.model.PlayerSnapshot;
import dev.pvpanalysis.core.technique.Technique;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.BiFunction;
import java.util.function.Function;
import java.util.function.ToIntFunction;

/** Turns a finished session into a {@link FightRecord} and applies it to the players' profiles. */
public final class FightProcessor {
    private static final int MAX_STORED_SAMPLES = 400;

    private final CombatCostTracker costs;
    private final BiFunction<UUID, String, PlayerProfile> profiles;

    private final String modVersion;

    public FightProcessor(CombatCostTracker costs, BiFunction<UUID, String, PlayerProfile> profiles) {
        this(costs, profiles, null);
    }

    /** @param modVersion written into every record; null when unknown */
    public FightProcessor(CombatCostTracker costs, BiFunction<UUID, String, PlayerProfile> profiles,
                          String modVersion) {
        this.costs = costs;
        this.profiles = profiles;
        this.modVersion = modVersion;
    }

    public FightRecord process(CombatSession session, PvpConfig c, long nowMillis) {
        FightValidator.Result validation = FightValidator.validate(session, c);
        Map<UUID, PlayerProfile> byId = new HashMap<>();
        for (ParticipantState p : session.participants()) {
            PlayerProfile profile = profiles.apply(p.uuid, p.name);
            // A player who was offline at the start has only the UUID as a name: keep the real one
            if (!PlayerSnapshot.isStandInName(p.uuid, p.name)) profile.name = p.name;
            byId.put(p.uuid, profile);
        }
        // Before any profile changes, so both sides are judged by the Skill they came with
        Map<UUID, OpponentScaling> scaling = new HashMap<>();
        for (ParticipantState p : session.participants()) scaling.put(p.uuid, scaling(session, p, byId, c));
        Map<UUID, Double> eloChange = eloChanges(session, validation.eloEligible(), byId, c, nowMillis);

        FightRecord record = newRecord(session, validation, c, nowMillis);
        double totalDamage = totalDamage(session);
        for (ParticipantState p : session.participants()) {
            PlayerProfile profile = byId.get(p.uuid);
            Set<UUID> opponents = session.opponentsOf(p.uuid);
            FightRecord.Participant r = describe(session, p, totalDamage);
            r.repeatOpponent = !opponents.isEmpty()
                    && opponents.stream().allMatch(o -> onCooldown(profile, o, c, nowMillis));
            r.eloBefore = round(profile.elo);
            r.skillBefore = round(profile.skill);

            if (eloChange.containsKey(p.uuid)) {
                r.eloCounted = true;
                profile.elo = Math.max(0, profile.elo + eloChange.get(p.uuid));
                profile.peakElo = Math.max(profile.peakElo, profile.elo);
            }
            // A combat logger who was not killed in-game pays with Elo only
            boolean eloOnly = p.combatLogged && !c.killOnCombatLog;
            FightSample sample = sample(session, p, r, scaling.get(p.uuid), nowMillis, c);
            r.skillWeight = round3(sample.weight);
            r.opponentSkill = roundOrNull(scaling.get(p.uuid).opponentSkill());
            r.fightScore = round(SkillCalculator.fightScore(sample, c));
            if (validation.valid().contains(p.uuid) && !eloOnly) {
                r.skillCounted = true;
                addSample(profile, sample, c);
            }
            if (validation.eloEligible().contains(p.uuid)) countFight(profile, r, nowMillis);

            r.eloAfter = round(profile.elo);
            r.skillAfter = round(profile.skill);
            r.tier = PvpTier.of(profile, c).name();
            r.style = profile.style;
            record.participants.add(r);
        }
        startCooldowns(session, validation.eloEligible(), byId, c, nowMillis);
        return record;
    }

    /** A spar: the record and what it would have added to each profile. */
    public record Spar(FightRecord record, Map<UUID, FightSample> samples) {
    }

    /**
     * Analyses a spar with the same rules as {@link #process}, but only reads profiles and creates none.
     * The rating fields of the record (Elo, Skill, tier, cooldown) stay empty.
     *
     * @param known an existing profile or null
     */
    public Spar analyzeSpar(CombatSession session, PvpConfig c, long nowMillis, Function<UUID, PlayerProfile> known) {
        Map<UUID, PlayerProfile> byId = new HashMap<>();
        for (ParticipantState p : session.participants()) {
            PlayerProfile profile = known.apply(p.uuid);
            byId.put(p.uuid, profile != null ? profile : new PlayerProfile(p.uuid, p.name, c.eloStart));
        }
        FightRecord record = newRecord(session, FightValidator.validate(session, c), c, nowMillis);
        Map<UUID, FightSample> samples = new HashMap<>();
        double totalDamage = totalDamage(session);
        for (ParticipantState p : session.participants()) {
            FightRecord.Participant r = describe(session, p, totalDamage);
            FightSample sample = sample(session, p, r, scaling(session, p, byId, c), nowMillis, c);
            r.fightScore = round(SkillCalculator.fightScore(sample, c));
            record.participants.add(r);
            samples.put(p.uuid, sample);
        }
        return new Spar(record, samples);
    }

    private FightRecord newRecord(CombatSession session, FightValidator.Result validation, PvpConfig c,
                                  long nowMillis) {
        FightRecord record = new FightRecord();
        record.fightId = session.id;
        record.timestamp = nowMillis;
        record.startedAt = session.startMillis;
        record.durationSeconds = session.durationSeconds();
        record.type = session.participants().size() == 2 ? "1v1" : "group";
        record.valid = !validation.eloEligible().isEmpty();
        record.schemaVersion = FightRecord.SCHEMA_VERSION;
        record.modVersion = modVersion;
        record.balanceConfigHash = DatasetExporter.balanceHash(c);
        record.endReason = session.endReason();
        Double mspt = session.avgTickMillis();
        record.avgMspt = mspt == null ? null : (int) Math.round(mspt);
        return record;
    }

    private static double totalDamage(CombatSession session) {
        return session.participants().stream().mapToDouble(p -> p.dealt).sum();
    }

    private static OpponentScaling scaling(CombatSession s, ParticipantState p, Map<UUID, PlayerProfile> profiles,
                                           PvpConfig c) {
        PlayerProfile own = profiles.get(p.uuid);
        List<OpponentScaling.Opponent> opponents = new ArrayList<>();
        for (UUID id : s.opponentsOf(p.uuid)) {
            PlayerProfile o = profiles.get(id);
            if (o == null) continue;
            double damage = p.damageTo.getOrDefault(id, 0.0) + s.participant(id).damageTo.getOrDefault(p.uuid, 0.0);
            opponents.add(new OpponentScaling.Opponent(o.skill, o.validFights, damage));
        }
        return OpponentScaling.of(own.skill, own.validFights, opponents, c);
    }

    /** Elo changes from pre-fight ratings; players whose rating is not affected are absent. */
    private Map<UUID, Double> eloChanges(CombatSession s, Set<UUID> eligible, Map<UUID, PlayerProfile> profiles,
                                         PvpConfig c, long now) {
        Map<UUID, Double> gains = new HashMap<>();
        Map<UUID, Double> losses = new HashMap<>();
        for (Defeat d : s.defeats()) {
            if (!eligible.contains(d.victim())) continue;
            PlayerProfile loser = profiles.get(d.victim());
            double loserGear = costs.valueOf(s.participant(d.victim()).gear);
            for (Map.Entry<UUID, Double> e : d.damageShares().entrySet()) {
                PlayerProfile winner = profiles.get(e.getKey());
                if (winner == null || !eligible.contains(e.getKey()) || onCooldown(loser, e.getKey(), c, now)) continue;
                double gear = SoftEloCalculator.gearFactor(
                        costs.valueOf(s.participant(e.getKey()).gear), loserGear, c);
                gains.merge(e.getKey(),
                        SoftEloCalculator.gain(winner.elo, loser.elo, e.getValue(), gear, c), Double::sum);
                losses.merge(d.victim(),
                        SoftEloCalculator.loss(loser.elo, winner.elo, e.getValue(), gear, c), Double::sum);
            }
        }
        Map<UUID, Double> result = new HashMap<>(gains);
        losses.forEach((id, loss) -> result.merge(id, -SoftEloCalculator.capLoss(loss, c), Double::sum));
        return result;
    }

    private FightRecord.Participant describe(CombatSession s, ParticipantState p, double totalDamage) {
        FightRecord.Participant r = new FightRecord.Participant();
        r.uuid = p.uuid;
        r.name = p.name;
        r.initiator = p.initiator;
        r.afk = !p.notAfk;
        r.combatLogged = p.combatLogged;
        r.disconnectReason = p.disconnectReason;
        r.disconnectStatus = p.disconnectStatus;
        boolean contributed = false;
        for (Defeat d : s.defeats()) {
            if (d.victim().equals(p.uuid)) r.defeatedBy = d.killer();
            if (p.uuid.equals(d.killer())) r.kills++;
            contributed |= d.damageShares().containsKey(p.uuid);
        }
        r.outcome = p.defeats > 0 ? Outcome.LOSS : contributed ? Outcome.WIN : Outcome.DRAW;

        r.damageDealt = round(p.dealt);
        r.damageTaken = round(p.taken);
        r.damageShare = totalDamage <= 0 ? 0 : StyleCalculator.round(p.dealt / totalDamage);
        p.damageTo.forEach((k, v) -> r.damageTo.put(k, round(v)));
        r.meleeHits = p.meleeHits;
        r.crits = p.crits;
        r.critRate = StyleCalculator.round(SkillCalculator.critRate(p));
        r.critScore = round3(SkillCalculator.critScore(p));
        r.comboScore = round3(SkillCalculator.comboScore(p));
        r.sprintHits = p.sprintHits;
        r.maxCombo = p.maxCombo;
        r.shieldsDisabled = p.shieldsDisabled;
        r.punishedBreaks = p.punishedBreaks;
        r.rangedHits = p.rangedHits;
        r.rangedShots = Math.max(p.rangedShots, p.rangedHits);
        r.rangedAccuracy = StyleCalculator.round(SkillCalculator.rangedAccuracy(p));
        p.techniques.forEach((k, v) -> r.techniques.put(k.name().toLowerCase(java.util.Locale.ROOT), v));
        r.avgAttackCharge = round3(SkillCalculator.avgAttackCharge(p));
        r.spearHits = p.spearHits;
        r.spearDamage = round(p.spearDamage);
        r.cartDamage = round(p.cartDamage);
        r.meleeHitsTaken = p.meleeHitsTaken;
        r.shieldBlocks = p.shieldBlocks;
        r.shieldParries = p.shieldParries;
        r.shieldParryRate = round3(SkillCalculator.shieldParryRate(p));
        r.jumpResets = p.count(Technique.JUMP_RESET);
        r.jumpResetRate = round3(SkillCalculator.jumpResetRate(p));
        r.fightStyle = StyleCalculator.fightStyle(p, s.durationSeconds());

        r.gear = p.gear;
        r.gearValue = round(costs.valueOf(p.gear));
        r.consumables.putAll(p.consumables);
        r.totemsPopped = p.totemsPopped;
        r.retotems = p.retotems;
        Double retotem = SkillCalculator.avgRetotemTicks(p);
        r.avgRetotemTicks = retotem == null ? null : round(retotem);
        r.failedRetotems = p.failedRetotems;
        r.shieldInKit = SkillCalculator.hadShield(p);
        r.axeInKit = p.axeInKit;
        r.debuffsThrown = p.debuffs.size();
        r.debuffMisses = (int) p.debuffs.stream().filter(DebuffThrow::missed).count();
        r.selfDebuffs = (int) p.debuffs.stream().filter(DebuffThrow::hitSelf).count();
        r.debuffQuality = round3(SkillCalculator.debuffQuality(p));
        r.healsUsed = p.heals;
        r.wastedHeals = p.wastedHeals;
        r.enemyHeals = p.enemyHeals;
        r.healEfficiency = round3(SkillCalculator.healEfficiency(p));
        r.armorWear = p.armorDurabilityLost;
        r.armorWearDealt = p.armorDurabilityDealt;
        r.xpBottlesUsed = p.consumables.getOrDefault(CombatCostTracker.XP_BOTTLE, 0);
        r.consumedValue = round(costs.consumedValue(p.consumables, p.armorDurabilityLost));
        r.lostLoot = costs.priceLoot(p.lostItems);
        r.lostLootValue = round(costs.valueOf(p.lostItems));
        p.telemetry.writeTo(r, s.startTick());
        r.pearlsUsed = p.consumables.getOrDefault("minecraft:ender_pearl", 0);
        return r;
    }

    private FightSample sample(CombatSession session, ParticipantState p, FightRecord.Participant r,
                               OpponentScaling opponents, long now, PvpConfig c) {
        FightSample s = new FightSample();
        s.timestamp = now;
        s.repeat = r.repeatOpponent;
        s.opponentEdge = opponents.edge();
        s.scoreCeiling = opponents.ceiling();
        s.weight = SkillCalculator.lengthWeight(session.durationSeconds(), p.hitsDealt + p.hitsTaken, c);
        if (s.repeat) s.weight *= c.repeatFightSkillWeight;
        // Only wins: losing to a weaker player counts in full
        if (s.opponentEdge < 0 && r.outcome == Outcome.WIN) {
            s.weight *= 1 + s.opponentEdge * (1 - c.weakOpponentWeight);
        }
        s.damageRatio = SkillCalculator.damageTrade(p, c);
        s.mechanics = SkillCalculator.mechanics(p);
        double opponentsSpent = 0;
        double opponentsDealt = 0;
        for (UUID id : session.opponentsOf(p.uuid)) {
            ParticipantState o = session.participant(id);
            opponentsSpent += costs.consumedValue(o.consumables, o.armorDurabilityLost);
            opponentsDealt += o.dealt;
        }
        s.efficiency = SkillCalculator.resourceEfficiency(r.consumedValue, p.dealt,
                SkillCalculator.healEfficiency(p), opponentsSpent, opponentsDealt, c);
        s.consistency = SkillCalculator.consistency(r.outcome, p.defeats == 0);
        s.damageDealt = r.damageDealt;
        s.damageTaken = r.damageTaken;
        s.critRate = r.critRate;
        s.critScore = r.critScore;
        s.comboScore = r.comboScore;
        s.maxCombo = r.maxCombo;
        s.consumedValue = r.consumedValue;
        s.avgAttackCharge = r.avgAttackCharge;
        s.chargedHits = p.chargedHits;
        s.avgRetotemTicks = r.avgRetotemTicks;
        s.retotems = r.retotems;
        s.failedRetotems = r.failedRetotems;
        s.shieldInKit = r.shieldInKit;
        s.debuffQuality = r.debuffQuality;
        s.debuffsThrown = r.debuffsThrown;
        s.debuffMisses = r.debuffMisses;
        s.selfDebuffs = r.selfDebuffs;
        s.defense = round3(SkillCalculator.defense(p));
        s.healEfficiency = r.healEfficiency;
        s.style = r.fightStyle;
        KitClassifier.describe(s, r);
        return s;
    }

    private static void addSample(PlayerProfile profile, FightSample sample, PvpConfig c) {
        profile.samples.add(sample);
        if (profile.samples.size() > MAX_STORED_SAMPLES) profile.samples.remove(0);
        recompute(profile, c);
    }

    /** Refreshes derived values, e.g. after the skill weights were changed. */
    public static void recompute(PlayerProfile profile, PvpConfig c) {
        List<FightSample> window = SkillCalculator.window(profile.samples, c);
        profile.skill = SkillCalculator.skill(profile.samples, c);
        profile.style = StyleCalculator.profile(window);
        profile.avgAttackCharge = round3(weightedMean(window, f -> f.avgAttackCharge, f -> f.chargedHits));
        Double retotem = weightedMean(window, f -> f.avgRetotemTicks, f -> f.retotems);
        profile.avgRetotemTicks = retotem == null ? null : round(retotem);
    }

    /** Mean of a per-fight average, weighted by fight weight and by how many events it averages. */
    public static Double weightedMean(List<FightSample> samples, Function<FightSample, Double> value,
                                       ToIntFunction<FightSample> count) {
        double sum = 0;
        double weights = 0;
        for (FightSample f : samples) {
            Double v = value.apply(f);
            if (v == null) continue;
            double w = f.weight * Math.max(1, count.applyAsInt(f));
            sum += v * w;
            weights += w;
        }
        return weights == 0 ? null : sum / weights;
    }

    private static void countFight(PlayerProfile profile, FightRecord.Participant r, long now) {
        profile.lastFightAt = now;
        if (r.combatLogged) profile.combatLogs++;
        if (r.repeatOpponent) {
            profile.repeatFights++;
            return;
        }
        if (r.skillCounted) profile.validFights++;
        switch (r.outcome) {
            case WIN -> profile.wins++;
            case LOSS -> profile.losses++;
            case DRAW -> profile.draws++;
        }
        r.techniques.forEach((k, v) -> profile.techniqueTotals.merge(k, v, Integer::sum));
    }

    private static boolean onCooldown(PlayerProfile profile, UUID opponent, PvpConfig c, long now) {
        Long last = profile.opponentCooldowns.get(opponent);
        return last != null && now - last < c.repeatOpponentCooldownMinutes * 60_000L;
    }

    /** Starts cooldowns for newly rated pairs. Repeat fights do not extend a running cooldown. */
    private static void startCooldowns(CombatSession s, Set<UUID> eligible, Map<UUID, PlayerProfile> profiles,
                                       PvpConfig c, long now) {
        for (UUID id : eligible) {
            PlayerProfile profile = profiles.get(id);
            profile.opponentCooldowns.keySet().removeIf(o -> !onCooldown(profile, o, c, now));
            Set<UUID> opponents = new HashSet<>(s.opponentsOf(id));
            opponents.retainAll(eligible);
            for (UUID o : opponents) profile.opponentCooldowns.putIfAbsent(o, now);
        }
    }

    private static double round(double v) {
        return Math.round(v * 100) / 100.0;
    }

    private static Double roundOrNull(Double v) {
        return v == null ? null : round(v);
    }

    private static Double round3(Double v) {
        return v == null ? null : StyleCalculator.round(v);
    }
}
