package dev.silverwall.orbiscraft.block;

/**
 * Shared ascent curve used by server particles and client-side ship rendering.
 *
 * The ship holds at the launch pad for the first 18% of the sequence, then
 * accelerates with a cubic ease-in curve for the remainder of the ascent.
 */
public final class ShipAscentCurve {
    private static final double INITIAL_HOLD_FRACTION = 0.18;

    private ShipAscentCurve() {
    }

    /**
     * Returns normalized vertical progress in the range [0, 1].
     *
     * @param elapsedTicks elapsed server-world ticks, including partial client ticks
     * @param durationTicks total ascent duration
     * @return eased progress, with an initial stationary ignition pause
     */
    public static double easedProgress(double elapsedTicks, double durationTicks) {
        if (!Double.isFinite(elapsedTicks)
                || !Double.isFinite(durationTicks)
                || durationTicks <= 0.0) {
            return 0.0;
        }

        double timelineProgress = Math.max(0.0, Math.min(1.0, elapsedTicks / durationTicks));
        if (timelineProgress <= INITIAL_HOLD_FRACTION) {
            return 0.0;
        }

        double travelProgress = (timelineProgress - INITIAL_HOLD_FRACTION)
                / (1.0 - INITIAL_HOLD_FRACTION);

        // Cubic ease-in: starts gently and gains speed continuously until full lift.
        return travelProgress * travelProgress * travelProgress;
    }
}
