package dev.pvpanalysis;

import com.google.gson.Gson;
import dev.pvpanalysis.core.combat.CombatSession;
import dev.pvpanalysis.core.combat.CombatSessionManager;
import dev.pvpanalysis.core.model.Hit;
import dev.pvpanalysis.core.config.PvpConfig;
import dev.pvpanalysis.core.cost.CombatCostTracker;
import dev.pvpanalysis.core.model.DamageKind;
import dev.pvpanalysis.core.model.DisconnectReason;
import dev.pvpanalysis.core.model.FightRecord;
import dev.pvpanalysis.core.model.ItemInfo;
import dev.pvpanalysis.core.model.PlayerProfile;
import dev.pvpanalysis.core.model.PlayerSnapshot;
import dev.pvpanalysis.core.rating.FightProcessor;
import dev.pvpanalysis.core.technique.TechniqueDetector;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Simulated server: scripted events with a controllable tick and wall clock. */
final class Arena {
    static final UUID A = new UUID(0, 1);
    static final UUID B = new UUID(0, 2);
    static final UUID C = new UUID(0, 3);
    static final ItemInfo SWORD = ItemInfo.of("minecraft:netherite_sword", 1);
    static final ItemInfo AXE = ItemInfo.of("minecraft:netherite_axe", 1);
    static final ItemInfo MACE = ItemInfo.of("minecraft:mace", 1);
    static final ItemInfo BREACH_MACE = ItemInfo.of("minecraft:mace", 1, Map.of("minecraft:breach", 4));
    static final ItemInfo SPEAR = ItemInfo.of("minecraft:iron_spear", 1);

    PvpConfig config = new PvpConfig();
    long tick;
    long millis = 1_700_000_000_000L;
    final Map<UUID, PlayerProfile> profiles = new HashMap<>();
    final Map<UUID, List<ItemInfo>> gear = new HashMap<>();
    /** What a combat logger drops when killOnCombatLog kills them. */
    List<ItemInfo> loot = List.of();
    /** Loadout, health and ping at the start of a fight; absent means unknown. */
    final Map<UUID, PlayerSnapshot> starts = new HashMap<>();
    /** Not online when their session starts, so the snapshot only has the UUID as a name. */
    final Set<UUID> offline = new HashSet<>();
    final List<CombatSession> ended = new ArrayList<>();
    final List<FightRecord> records = new ArrayList<>();
    final CombatSessionManager sessions;

    Arena() {
        CombatCostTracker costs = new CombatCostTracker(() -> config);
        FightProcessor processor = new FightProcessor(costs, (id, name) ->
                profiles.computeIfAbsent(id, k -> new PlayerProfile(k, name, config.eloStart)), "9.9.9");
        sessions = new CombatSessionManager(() -> config, new TechniqueDetector(() -> config),
                id -> offline.contains(id) ? PlayerSnapshot.offline(id)
                        : starts.containsKey(id) ? starts.get(id) : new PlayerSnapshot("p" + id.getLeastSignificantBits(), gear.getOrDefault(id, List.of())),
                () -> millis, id -> loot, s -> {
        }, s -> {
            ended.add(s);
            records.add(processor.process(s, config, millis));
        }, (a, b) -> false, (pair, s) -> {
        });
    }

    Arena run(int ticks) {
        for (int i = 0; i < ticks; i++) {
            tick++;
            millis += 50;
            sessions.tick(tick);
        }
        return this;
    }

    Arena active(UUID... players) {
        for (UUID p : players) sessions.onActivity(p);
        return this;
    }

    Arena hit(UUID from, UUID to, double amount) {
        return hit(from, to, amount, DamageKind.MELEE, SWORD, 0);
    }

    Arena hit(UUID from, UUID to, double amount, DamageKind kind, ItemInfo weapon, double fall) {
        sessions.onHit(new Hit(from, to, amount, kind, weapon, fall, 1));
        return this;
    }

    Arena hit(Hit hit) {
        sessions.onHit(hit);
        return this;
    }

    /** A melee hit whose swing started with this attack charge. */
    Arena swing(UUID from, UUID to, double amount, double charge) {
        return hit(new Hit(from, to, amount, DamageKind.MELEE, SWORD, 0, 1, charge, false, false, false, 0, 0, false));
    }

    Arena spear(UUID from, UUID to, double amount, double distance, double closingSpeed) {
        return spear(from, to, amount, distance, closingSpeed, false);
    }

    Arena spear(UUID from, UUID to, double amount, double distance, double closingSpeed, boolean raised) {
        return hit(new Hit(from, to, amount, DamageKind.MELEE, SPEAR, 0, 1, Double.NaN, false, true, raised, distance,
                closingSpeed, false));
    }

    /** A four second even trade that ends with the loser's death. */
    FightRecord duel(UUID winner, UUID loser) {
        active(winner, loser).hit(winner, loser, 10).hit(loser, winner, 6).run(80);
        active(loser).hit(winner, loser, 10);
        sessions.onDeath(loser, winner, List.of());
        run(1);
        return last();
    }

    /** An even fight in which B can be penalised for leaving. */
    Arena brawl() {
        return run(1).active(A, B).hit(A, B, 10).hit(B, A, 10).run(80).hit(A, B, 5);
    }

    Arena quit(UUID player, DisconnectReason reason) {
        sessions.onQuit(player, reason);
        return this;
    }

    Arena join(UUID player) {
        sessions.onJoin(player);
        return this;
    }

    double elo(UUID player) {
        return profiles.get(player).elo;
    }

    FightRecord last() {
        return records.get(records.size() - 1);
    }

    FightRecord.Participant last(UUID id) {
        return last().participant(id);
    }

    static PvpConfig copy(PvpConfig c) {
        Gson g = new Gson();
        return g.fromJson(g.toJson(c), PvpConfig.class);
    }
}
