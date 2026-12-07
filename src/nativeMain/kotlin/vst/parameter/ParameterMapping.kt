package vst.parameter

/**
 * Shared, immutable conversion rules. Numeric conversions must be pure and suitable for DSP use.
 * Invalid numeric inputs are rejected, not clamped. Formatting/parsing are controller-side operations.
 * Custom implementations must follow these contracts; the schema cannot enforce their immutability.
 */
public interface ParameterMapping {
    public fun toPlain(normalized: Double): Double
    public fun toNormalized(plain: Double): Double
    public fun format(normalized: Double): String
    /** Returns a normalized value, or null for invalid text or values outside the supported range. */
    public fun parse(text: String): Double?
}

/** Continuous linear mapping with numeric text in plain units. Unit suffixes are supplied by metadata. */
public class LinearParameterMapping(
    public val minimum: Double = 0.0,
    public val maximum: Double = 1.0,
) : ParameterMapping {
    private val span: Double = maximum - minimum
    init {
        require(minimum.isFinite() && maximum.isFinite() && span.isFinite() && span > 0.0) {
            "Mapping requires finite increasing bounds and a finite span"
        }
    }
    override fun toPlain(normalized: Double): Double {
        require(normalized.isFinite() && normalized in 0.0..1.0)
        return when (normalized) {
            0.0 -> minimum
            1.0 -> maximum
            else -> minimum + normalized * span
        }
    }
    override fun toNormalized(plain: Double): Double {
        require(plain.isFinite() && plain in minimum..maximum)
        return (plain - minimum) / span
    }
    override fun format(normalized: Double): String = toPlain(normalized).toString()
    override fun parse(text: String): Double? {
        val plain = text.trim().toDoubleOrNull() ?: return null
        if (!plain.isFinite() || plain !in minimum..maximum) return null
        return toNormalized(plain)
    }
}
