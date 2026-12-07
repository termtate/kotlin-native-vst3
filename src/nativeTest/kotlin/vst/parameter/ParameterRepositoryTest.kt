@file:OptIn(kotlin.native.concurrent.ObsoleteWorkersApi::class)
package vst.parameter

import kotlin.test.*
import kotlin.native.concurrent.Worker
import kotlin.native.concurrent.TransferMode

class ParameterRepositoryTest {
    private val schema = ParameterSchema(listOf(
        ParameterDefinition(7u, "A", LinearParameterMapping(), defaultNormalizedValue = 0.2),
        ParameterDefinition(99u, "B", LinearParameterMapping(), defaultNormalizedValue = 0.4),
    ))
    @Test fun completeValuesAreValidatedDetachedAndStable() {
        val input = doubleArrayOf(0.5, 0.7)
        val values = ParameterValues(schema, input)
        input[0] = 0.0
        assertEquals(0.5, values.normalizedValue(7u))
        assertFailsWith<IllegalArgumentException> { ParameterValues(schema, doubleArrayOf(0.1)) }
        for (invalid in listOf(Double.NaN, Double.POSITIVE_INFINITY, -0.1, 1.1)) {
            assertFailsWith<IllegalArgumentException> { ParameterValues(schema, doubleArrayOf(0.1, invalid)) }
        }
        assertFailsWith<IllegalArgumentException> { values.normalizedValue(123u) }
        val store = ProcessingParameterStore(schema)
        store.restore(values)
        store.values[0] = 0.9
        assertEquals(0.5, values.normalizedValue(7u))
    }
    @Test fun pendingRestoreWinsOverOlderPublicationsUntilItsApplicationIsPublished() {
        val exchange = ParameterStateExchange(schema)
        assertEquals(0.2, exchange.snapshot().normalizedValue(7u))
        exchange.request(ParameterValues(schema, doubleArrayOf(0.8, 0.8)))
        val first = exchange.pending()!!
        exchange.publish(doubleArrayOf(0.1, 0.1), 0)
        assertEquals(0.8, exchange.snapshot().normalizedValue(7u))
        exchange.request(ParameterValues(schema, doubleArrayOf(0.9, 0.9)))
        exchange.publish(doubleArrayOf(0.3, 0.3), first.sequence)
        assertEquals(0.9, exchange.snapshot().normalizedValue(7u))
        exchange.publish(doubleArrayOf(0.4, 0.4), exchange.pending()!!.sequence)
        assertEquals(0.4, exchange.snapshot().normalizedValue(7u))
    }
    @Test fun concurrentSnapshotsNeverMixPublicationsAndRemainDetached() {
        val exchange = ParameterStateExchange(schema)
        exchange.publish(doubleArrayOf(0.0, 0.0), 0)
        val retained = exchange.snapshot()
        val worker = Worker.start()
        try {
            val future = worker.execute(TransferMode.SAFE, { exchange }) { shared ->
                val values = DoubleArray(2)
                repeat(20000) { index ->
                    values.fill((index % 2).toDouble())
                    shared.publish(values, 0)
                }
            }
            repeat(20000) {
                val values = exchange.snapshot()
                assertEquals(values.normalizedValue(7u), values.normalizedValue(99u))
            }
            future.result
            assertEquals(1.0, exchange.snapshot().normalizedValue(7u))
            assertEquals(0.0, retained.normalizedValue(7u))
        } finally { worker.requestTermination().result }
    }
}
