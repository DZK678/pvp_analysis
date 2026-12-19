package dev.pvpanalysis.core.model;

/**
 * One splash or lingering potion with harmful effects, thrown during a fight. A dose is the share of the full
 * effect a player got: the splash density (0..1), which scales duration and instant damage alike, or the number of
 * times a lingering cloud applied its effects. Mutable because a cloud keeps working after it lands.
 */
public final class DebuffThrow {
    /** The strongest dose among the opponents. */
    private double opponent;
    private double self;

    public DebuffThrow() {
    }

    public DebuffThrow(double opponent, double self) {
        reachedOpponent(opponent);
        reachedSelf(self);
    }

    /** @param dose total dose of one opponent so far */
    public void reachedOpponent(double dose) {
        opponent = Math.max(opponent, dose);
    }

    /** @param dose total dose of the thrower so far */
    public void reachedSelf(double dose) {
        self = Math.max(self, dose);
    }

    /** The opponent's dose, less the part of it the thrower got too; 0 for a miss or a throw that only hit oneself. */
    public double score() {
        return opponent <= 0 ? 0 : Math.min(1, opponent) * Math.max(0, 1 - self / opponent);
    }

    public boolean missed() {
        return opponent <= 0 && self <= 0;
    }

    public boolean hitSelf() {
        return self > 0;
    }
}
