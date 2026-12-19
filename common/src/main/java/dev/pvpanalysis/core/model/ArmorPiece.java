package dev.pvpanalysis.core.model;

/** One armour slot at one moment. {@code item} tells pieces apart; maxDamage 0 means empty or unbreakable. */
public record ArmorPiece(Object item, int damage, int maxDamage) {
    public static final ArmorPiece NONE = new ArmorPiece(null, 0, 0);

    /**
     * Durability lost between two looks at the same slots. Repairs (Mending) never subtract, a swapped piece is not
     * wear, and a piece that broke lost all it had left.
     */
    public static int lost(ArmorPiece[] before, ArmorPiece[] after) {
        int sum = 0;
        for (int i = 0; i < before.length; i++) {
            ArmorPiece b = before[i];
            ArmorPiece a = after[i];
            if (b.maxDamage == 0) continue;
            if (a.item == null) sum += b.maxDamage - b.damage;
            else if (a.item == b.item) sum += Math.max(0, a.damage - b.damage);
        }
        return sum;
    }
}
