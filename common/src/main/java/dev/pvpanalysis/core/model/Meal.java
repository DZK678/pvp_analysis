package dev.pvpanalysis.core.model;

/**
 * A healing food about to be eaten: the state of the player before it and what the food gives. Health alone does not
 * tell whether it is wasted, because eating a golden apple at full health before a trade is good play.
 *
 * @param healthFraction    health / max health
 * @param absorption        absorption health the player already has
 * @param foodLevel         0..20
 * @param saturation        0..foodLevel
 * @param grantedAbsorption absorption health of the effect the food gives; it replaces a lower amount, never adds up
 * @param nutrition         food points of the food
 * @param foodSaturation    saturation points of the food
 */
public record Meal(double healthFraction, double absorption, int foodLevel, double saturation,
                   double grantedAbsorption, int nutrition, double foodSaturation) {
    /** Half a heart of new absorption is worth an apple; less is a scratch on an otherwise full bar. */
    private static final double MIN_ABSORPTION = 1;
    /** Saturation turns into health at about 1.5 points per health point, so this is over a heart of regeneration. */
    private static final double MIN_SATURATION = 4;

    public double absorptionGain() {
        return Math.max(0, grantedAbsorption - absorption);
    }

    /** Vanilla caps saturation at the new food level. */
    public double saturationGain() {
        return Math.max(0, Math.min(saturation + foodSaturation, Math.min(20, foodLevel + nutrition)) - saturation);
    }

    /** Nothing to gain: health, absorption and saturation are all (almost) full. */
    public boolean isWasted(double wasteHealthFraction) {
        return healthFraction > wasteHealthFraction && absorptionGain() < MIN_ABSORPTION
                && saturationGain() < MIN_SATURATION;
    }
}
