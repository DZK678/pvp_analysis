package dev.pvpanalysis.core.cost;

import dev.pvpanalysis.core.model.FightRecord;

import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;

/** Everything a player spent and lost over a set of fights. */
public final class LossReport {
    public int fights;
    public int defeats;
    public Map<String, Integer> consumables = new TreeMap<>();
    public int armorWear;
    public double consumedValue;
    public Map<String, Integer> lostItems = new TreeMap<>();
    public double lostLootValue;
    public double totalValue;

    /** @param since only fights at or after this time (epoch millis) are counted */
    public static LossReport of(UUID player, List<FightRecord> fights, long since) {
        LossReport r = new LossReport();
        for (FightRecord f : fights) {
            FightRecord.Participant p = f.participant(player);
            if (p == null || f.timestamp < since) continue;
            r.fights++;
            if (p.defeatedBy != null) r.defeats++;
            p.consumables.forEach((k, v) -> r.consumables.merge(k, v, Integer::sum));
            r.armorWear += p.armorWear;
            r.consumedValue += p.consumedValue;
            for (FightRecord.LostItem i : p.lostLoot) r.lostItems.merge(i.id, i.count, Integer::sum);
            r.lostLootValue += p.lostLootValue;
        }
        r.totalValue = r.consumedValue + r.lostLootValue;
        return r;
    }
}
