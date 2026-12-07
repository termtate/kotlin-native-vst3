@file:OptIn(kotlin.concurrent.atomics.ExperimentalAtomicApi::class)
package vst.parameter

import kotlin.concurrent.atomics.AtomicInt
import kotlin.concurrent.atomics.AtomicReference

/** One serial control caller and one serial processing caller, which may overlap. */
internal class ParameterStateExchange(private val schema: ParameterSchema) {
    internal class Restore(val sequence: Long, val values: ParameterValues)
    private class Buffer(schema: ParameterSchema) {
        val values = DoubleArray(schema.parameters.size) { schema.parameters[it].defaultNormalizedValue }
        var sequence = 0L
    }
    private val latest = AtomicReference<Restore?>(null)
    private var nextSequence = 0L // Control owner only.
    private val buffers = Array(3) { Buffer(schema) }
    private var front = 0 // Control owner retains this buffer until its next snapshot.
    private var back = 2 // Processing owner only.
    private val middle = AtomicInt(1)

    fun request(values: ParameterValues) {
        require(values.schema === schema)
        check(nextSequence < Long.MAX_VALUE) { "Restore sequence exhausted" }
        latest.store(Restore(++nextSequence, values))
    }
    fun pending(): Restore? = latest.load()

    // Triple-buffer ownership exchange: producer never touches the reader-owned front buffer.
    // Exactly one exchange, no allocation or retry loop on the processing path.
    fun publish(values: DoubleArray, sequence: Long) {
        val buffer = buffers[back]
        values.copyInto(buffer.values)
        buffer.sequence = sequence
        back = middle.exchange(back or DIRTY) and INDEX
    }
    fun snapshot(): ParameterValues {
        val requested = latest.load()
        if (middle.load() and DIRTY != 0) front = middle.exchange(front) and INDEX
        val buffer = buffers[front]
        return if (requested != null && requested.sequence > buffer.sequence) requested.values
        else ParameterValues(schema, buffer.values)
    }
    private companion object {
        const val DIRTY = 4
        const val INDEX = 3
    }
}
