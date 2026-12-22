package dev.pvpanalysis;

import dev.pvpanalysis.core.model.DamageKind;
import dev.pvpanalysis.core.model.DisconnectReason;
import dev.pvpanalysis.core.model.FightSample;
import dev.pvpanalysis.core.model.ItemInfo;
import dev.pvpanalysis.core.model.PlayerProfile;
import dev.pvpanalysis.core.rating.PvpTier;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Locale;
import java.util.TreeMap;
import java.util.UUID;

import static dev.pvpanalysis.Arena.A;
import static dev.pvpanalysis.Arena.B;
import static dev.pvpanalysis.Arena.C;
import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Kits only describe fights. The expected numbers were recorded on main at 70c63fc, before kits existed: the same
 * scripted fights must keep giving exactly the same global rating.
 */
class KitRatingRegressionTest {
    private static final long HOUR = 3_600_000L;
    private static final ItemInfo CRYSTAL = ItemInfo.of("minecraft:end_crystal", 1);

    @Test
    void scriptedFightsKeepTheirGlobalNumbers() {
        Arena arena = new Arena();
        arena.gear.put(A, List.of(Arena.SWORD, Arena.AXE, Arena.MACE, ItemInfo.of("minecraft:shield", 1)));
        arena.gear.put(B, List.of(Arena.SWORD, ItemInfo.of("minecraft:totem_of_undying", 1)));
        for (int i = 0; i < 3; i++) {
            arena.duel(A, B);
            arena.millis += HOUR;
        }
        arena.duel(B, A);
        arena.duel(B, A); // a repeat opponent
        arena.millis += HOUR;
        weaponFight(arena, A, C, DamageKind.MELEE, Arena.MACE, 5);
        weaponFight(arena, C, B, DamageKind.CRYSTAL, CRYSTAL, 0);
        arena.run(1).active(B, C).spear(C, B, 9, 3, 9).hit(B, C, 7).run(80).spear(C, B, 9, 3, 2);
        arena.sessions.onDeath(B, C, List.of());
        arena.run(1);
        arena.millis += HOUR;
        arena.brawl().quit(B, DisconnectReason.MANUAL).run(2);
        arena.millis += HOUR;
        // A draw: nobody dies before the combat tag runs out
        arena.run(1).active(A, C).hit(A, C, 9).hit(C, A, 9).run(80).hit(A, C, 3).run(600);

        assertEquals("skill 564.016367 elo 1048.520726 peak 1048.520726 MT4 valid 7 repeat 1 5/1/1 "
                + "parts 11.403919 [aggressive] {}", state(arena, A));
        assertEquals("skill 350.700480 elo 979.824096 peak 1000.000000 MT5 valid 6 repeat 1 1/6/0 "
                + "parts 9.486922 [balanced] {}", state(arena, B));
        assertEquals("skill 473.948277 elo 1017.997179 peak 1017.997179 UNRANKED valid 4 repeat 0 2/1/1 "
                + "parts 6.606152 [balanced] {crystal_burst=2, spear_charge=1, spear_jab=2}", state(arena, C));
    }

    private static void weaponFight(Arena arena, UUID winner, UUID loser, DamageKind kind, ItemInfo weapon, double fall) {
        arena.run(1).active(winner, loser).hit(winner, loser, 8, kind, weapon, fall).hit(loser, winner, 5).run(80)
                .hit(winner, loser, 12, kind, weapon, fall);
        arena.sessions.onDeath(loser, winner, List.of());
        arena.run(1);
        arena.millis += HOUR;
    }

    private static String state(Arena arena, UUID id) {
        PlayerProfile p = arena.profiles.get(id);
        double parts = 0;
        for (FightSample s : p.samples) parts += s.weight * (s.damageRatio + 2 * s.mechanics + 3 * s.efficiency);
        return String.format(Locale.ROOT, "skill %.6f elo %.6f peak %.6f %s valid %d repeat %d %d/%d/%d parts %.6f %s %s",
                p.skill, p.elo, p.peakElo, PvpTier.of(p, arena.config), p.validFights, p.repeatFights, p.wins, p.losses,
                p.draws, parts, p.style.tags(), new TreeMap<>(p.techniqueTotals));
    }
}
