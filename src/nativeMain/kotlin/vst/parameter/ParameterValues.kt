package vst.parameter

/** Immutable complete parameter state. Construct/copy only outside realtime processing. */
public class ParameterValues(public val schema: ParameterSchema, values: DoubleArray) {
    private val entries = values.copyOf()
    init {
        require(entries.size == schema.parameters.size) { "Expected a complete parameter state" }
        require(entries.all { it.isFinite() && it in 0.0..1.0 }) { "Expected normalized values" }
    }
    public fun normalizedValue(id: ParameterId): Double = entries[schema.slot(id)]
    public fun plainValue(id: ParameterId): Double =
        requireNotNull(schema.find(id)).mapping.toPlain(normalizedValue(id))
    internal fun copyInto(destination: DoubleArray): Unit { entries.copyInto(destination) }
}

internal fun ParameterSchema.slot(id: ParameterId): Int {
    for (index in parameters.indices) if (parameters[index].id == id) return index
    throw IllegalArgumentException("Unknown parameter ID: $id")
}

/** Single processing owner. Never expose the mutable array to control/UI code. */
internal class ProcessingParameterStore(val schema: ParameterSchema) {
    val values = DoubleArray(schema.parameters.size) { schema.parameters[it].defaultNormalizedValue }
    fun restore(state: ParameterValues) {
        require(state.schema === schema) { "State belongs to another schema" }
        state.copyInto(values)
    }
}
