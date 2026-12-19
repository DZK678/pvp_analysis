package dev.pvpanalysis.core.review;

import dev.pvpanalysis.core.model.DisconnectReason;
import dev.pvpanalysis.core.model.FightRecord;
import dev.pvpanalysis.core.text.Msg;
import dev.pvpanalysis.core.text.Texts;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

import static dev.pvpanalysis.core.text.Format.counts;
import static dev.pvpanalysis.core.text.Format.num;
import static dev.pvpanalysis.core.text.Format.pct;
import static dev.pvpanalysis.core.text.Format.techniques;

/** One fight from one player's side, line by line: {@code /pvp last} and the report after a spar. */
public final class FightBreakdown {
    public record Line(Msg label, Msg value) {
    }

    private FightBreakdown() {
    }

    public static Msg result(FightRecord.Participant p) {
        return switch (p.outcome) {
            case WIN -> Texts.WIN.of();
            case LOSS -> !p.combatLogged ? Texts.LOSS.of()
                    : p.disconnectReason == DisconnectReason.TIMEOUT ? Texts.LOSS_TIMEOUT.of() : Texts.LOSS_QUIT.of();
            case DRAW -> Texts.DRAW.of();
        };
    }

    public static String opponents(FightRecord f, FightRecord.Participant p) {
        return f.participants.stream().filter(o -> o != p).map(o -> o.name).collect(Collectors.joining(", "));
    }

    /** Everything measured in the fight, without the result and the ratings. */
    public static List<Line> metrics(FightRecord.Participant p) {
        List<Line> out = new ArrayList<>();
        out.add(new Line(Texts.DAMAGE.of(), Texts.DAMAGE_VALUE.of(num(p.damageDealt), num(p.damageTaken))));
        out.add(new Line(Texts.HITS.of(), p.rangedShots > 0
                ? Texts.HITS_VALUE_RANGED.of(p.meleeHits, pct(p.critRate), p.maxCombo, p.shieldsDisabled,
                pct(p.rangedAccuracy))
                : Texts.HITS_VALUE.of(p.meleeHits, pct(p.critRate), p.maxCombo, p.shieldsDisabled)));
        if (p.avgAttackCharge != null) {
            out.add(new Line(Texts.ATTACK_CHARGE.of(), Texts.ON_AVERAGE.of(pct(p.avgAttackCharge))));
        }
        if (p.shieldBlocks > 0 || p.meleeHitsTaken > 0) {
            out.add(new Line(Texts.DEFENSE.of(), Texts.DEFENSE_VALUE.of(p.shieldBlocks, p.shieldParries, p.jumpResets,
                    p.meleeHitsTaken)));
        }
        if (!p.techniques.isEmpty()) out.add(new Line(Texts.TECHNIQUES.of(), techniques(p.techniques)));
        if (p.debuffsThrown > 0) {
            out.add(new Line(Texts.DEBUFFS.of(),
                    Texts.DEBUFFS_VALUE.of(p.debuffsThrown, p.debuffMisses, p.selfDebuffs)));
        }
        out.add(new Line(Texts.TOTEMS.of(), p.avgRetotemTicks == null
                ? Texts.TOTEMS_VALUE.of(p.totemsPopped, num(p.consumedValue))
                : Texts.TOTEMS_VALUE_RETOTEM.of(p.totemsPopped, num(p.consumedValue), num(p.avgRetotemTicks))));
        if (p.healsUsed + p.enemyHeals > 0) {
            out.add(new Line(Texts.HEALS.of(), Texts.HEALS_VALUE.of(p.healsUsed, p.wastedHeals, p.enemyHeals)));
        }
        if (!p.consumables.isEmpty()) out.add(new Line(Texts.CONSUMABLES.of(), Msg.literal(counts(p.consumables))));
        out.add(new Line(Texts.ARMOR_WEAR.of(),
                Texts.ARMOR_WEAR_VALUE.of(p.armorWear, p.armorWearDealt, p.xpBottlesUsed)));
        out.add(new Line(Texts.LOST_LOOT.of(), Msg.literal(num(p.lostLootValue))));
        return out;
    }
}
