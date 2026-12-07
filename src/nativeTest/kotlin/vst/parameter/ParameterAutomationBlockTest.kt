package vst.parameter

import kotlin.test.*
import vst.component.*

class ParameterAutomationBlockTest {
    private val definition = ParameterDefinition(7u, "Gain", LinearParameterMapping(-60.0, 12.0), defaultNormalizedValue = 0.2)

    @Test fun randomAndRepeatedReadsMatchForwardCursorForLinearAndHold() {
        for (steps in listOf(0, 4)) {
            val spec = definition.copy(stepCount = steps)
            val points = Points(2 to 0.4, 2 to 0.6, 5 to 0.8, 7 to 0.3)
            val cursor = ParameterAutomationCursor(spec)
            cursor.beginBlock(points, 10, 0.2)
            val expected = DoubleArray(10) { cursor.normalizedAt(it) }
            val view = ParameterAutomationBlock(spec)
            view.install(DoubleArray(10))
            view.begin(points, 10, 0.2)
            val readsAfterBegin = points.reads
            repeat(2) { // e.g. two channels, each independently traversing the block backwards.
                for (frame in 9 downTo 0) {
                    assertEquals(expected[frame], view.normalizedAt(frame), 1e-12)
                    assertEquals(spec.mapping.toPlain(expected[frame]), view.plainAt(frame), 1e-12)
                }
            }
            for (frame in listOf(3, 0, 9, 2, 2, 1)) assertEquals(expected[frame], view.normalizedAt(frame), 1e-12)
            assertEquals(readsAfterBegin, points.reads) // DSP reads do not traverse host queues.
            assertEquals(cursor.endBlock(), view.finalNormalizedValue())
            view.release()
            assertFailsWith<IllegalStateException> { view.normalizedAt(0) }
        }
    }
    @Test fun missingAndEmptyQueuesUseConstantWithoutFillingReservedBuffer() {
        val buffer = DoubleArray(8) { -99.0 }
        val view = ParameterAutomationBlock(definition)
        view.install(buffer)
        for (points in listOf(Points(), Points(0 to 0.9).also { it.parameterId = 123u })) {
            view.begin(points, 8, 0.7)
            assertEquals(0.7, view.normalizedAt(7))
            assertEquals(0.7, view.normalizedAt(0))
            assertTrue(buffer.all { it == -99.0 })
            assertEquals(0.7, view.finalNormalizedValue())
            view.release()
        }
    }
    @Test fun zeroFrameFlushAndCapacityAndLifetimeChecks() {
        val view = ParameterAutomationBlock(definition)
        assertFailsWith<IllegalStateException> { view.begin(Points(), 1, 0.2) }
        view.begin(Points(0 to 0.9), 0, 0.2)
        assertFailsWith<IllegalArgumentException> { view.normalizedAt(0) }
        assertEquals(0.9, view.finalNormalizedValue())
        view.release()
        view.install(DoubleArray(4))
        view.begin(Points(3 to 0.6), 4, 0.2)
        assertFailsWith<IllegalArgumentException> { view.normalizedAt(-1) }
        assertFailsWith<IllegalArgumentException> { view.normalizedAt(4) }
        assertFailsWith<IllegalStateException> { view.begin(Points(), 4, 0.2) }
        view.release()
        view.install(DoubleArray(2))
        view.begin(Points(), 2, 0.4)
        assertEquals(0.4, view.normalizedAt(1))
        view.release()
    }
    private class Points(vararg val points: Pair<Int, Double>) : ValidatedParameterChanges {
        var reads = 0
        var parameterId = 7u
        override val count = 1
        override fun id(queue: Int) = parameterId
        override fun pointCount(queue: Int) = points.size
        override fun readPoint(queue: Int, point: Int, destination: ParameterPoint) {
            reads++
            destination.frame = points[point].first
            destination.value = points[point].second
        }
    }
}
