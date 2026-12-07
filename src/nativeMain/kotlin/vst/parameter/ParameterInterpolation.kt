package vst.parameter

/**
 * Stateless interpolation in normalized space. Implementations must be pure, non-blocking,
 * and return a finite value in 0..1. Avoid allocation: this method runs for each queried frame.
 * ParameterAutomationCursor owns timing, exact automation points and values outside defined segments.
 */
public fun interface ParameterInterpolation {
    /** start/end are normalized; fraction is strictly between 0 and 1 when called by the cursor. */
    public fun interpolate(start: Double, end: Double, fraction: Double): Double

    /** Reconstructs a straight segment between automation points. */
    public object LINEAR : ParameterInterpolation {
        override fun interpolate(start: Double, end: Double, fraction: Double): Double =
            start + (end - start) * fraction
    }

    /** Keeps the previous value until the next explicit point is reached. */
    public object HOLD : ParameterInterpolation {
        override fun interpolate(start: Double, end: Double, fraction: Double): Double = start
    }
}
