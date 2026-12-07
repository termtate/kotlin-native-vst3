package vst.parameter

import kotlin.test.*
import vst.component.ParameterPoint
import vst.component.ValidatedParameterChanges

class ParameterAutomationCursorTest {
    private lateinit var storage: RepositoryFixture
    private val definition = ParameterDefinition(7u, "Gain", LinearParameterMapping(), defaultNormalizedValue = 0.2)

    @Test
    fun reconstructsSegmentsAndHoldsAfterLastPoint() {
        val parameter = definition.cursor()
        parameter.beginBlock(Points(0 to 0.2, 4 to 0.6, 7 to 0.3), 10)
        val expected = listOf(0.2, 0.3, 0.4, 0.5, 0.6, 0.5, 0.4, 0.3, 0.3, 0.3)
        expected.forEachIndexed { frame, value -> assertEquals(value, parameter.normalizedAt(frame), 1e-12) }
        parameter.endBlock()
        assertEquals(0.3, storage.value)
    }

    @Test
    fun interpolatesFromPreviousBlockAtMinusOneAndRetainsState() {
        val parameter = definition.cursor()
        parameter.beginBlock(Points(3 to 0.6), 4)
        for (frame in 0..3) assertEquals(0.3 + frame * 0.1, parameter.normalizedAt(frame), 1e-12)
        parameter.endBlock()
        parameter.beginBlock(Points(3 to 1.0), 4)
        assertEquals(0.7, parameter.normalizedAt(0), 1e-12)
        // Finishing a partially read block still commits its final point.
        parameter.endBlock()
        parameter.beginBlock(Points(), 4)
        assertEquals(1.0, parameter.normalizedAt(3))
        parameter.endBlock()
    }

    @Test
    fun holdAndDuplicateOffsetsAreExplicitPolicies() {
        val parameter = definition.copy(stepCount = 1).cursor()
        assertEquals(ParameterInterpolation.HOLD, parameter.interpolation)
        parameter.beginBlock(Points(2 to 0.5, 2 to 1.0), 4)
        assertEquals(0.2, parameter.normalizedAt(1))
        assertEquals(1.0, parameter.normalizedAt(2))
        assertEquals(1.0, parameter.normalizedAt(2))
        parameter.endBlock()
    }

    @Test
    fun customStrategyReceivesSegmentProgressWhilePointsAndTrailingValuesRemainExact() {
        var calls = 0
        val quadratic = ParameterInterpolation { start, end, fraction ->
            calls++
            assertTrue(fraction > 0.0 && fraction < 1.0)
            start + (end - start) * fraction * fraction
        }
        val parameter = definition.cursor(quadratic)
        parameter.beginBlock(Points(3 to 0.6, 7 to 1.0), 10)
        assertEquals(0.225, parameter.normalizedAt(0), 1e-12)
        assertEquals(0.6, parameter.normalizedAt(3))
        assertEquals(0.6, parameter.normalizedAt(3))
        assertEquals(0.7, parameter.normalizedAt(5), 1e-12)
        assertEquals(1.0, parameter.normalizedAt(7))
        assertEquals(1.0, parameter.normalizedAt(9))
        assertEquals(2, calls)
        parameter.endBlock()
        parameter.beginBlock(Points(), 2)
        assertEquals(1.0, parameter.normalizedAt(1))
        assertEquals(2, calls)
        parameter.endBlock()
    }

    @Test
    fun invalidStrategyOutputDoesNotBecomeCurrentValue() {
        for (invalid in listOf(Double.NaN, Double.POSITIVE_INFINITY, -0.1, 1.1)) {
            val parameter = definition.cursor(ParameterInterpolation { _, _, _ -> invalid })
            parameter.beginBlock(Points(3 to 0.6), 4)
            assertFailsWith<IllegalStateException> { parameter.normalizedAt(0) }
            assertEquals(0.2, storage.value)
            parameter.endBlock()
        }
    }

    @Test
    fun borrowsQueueIncrementallyAndReleasesItAfterFinishing() {
        var reads = 0
        val source = object : ValidatedParameterChanges {
            override val count = 1
            override fun id(queue: Int) = 7u
            override fun pointCount(queue: Int) = 100
            override fun readPoint(queue: Int, point: Int, destination: ParameterPoint) {
                reads++
                destination.frame = point
                destination.value = point / 100.0
            }
        }
        val cursor = definition.cursor()
        cursor.beginBlock(source, 100)
        assertTrue(reads < 100)
        assertEquals(0.0, cursor.normalizedAt(0))
        val afterFirst = reads
        assertEquals(0.0, cursor.normalizedAt(0))
        assertEquals(afterFirst, reads)
        cursor.endBlock()
        assertEquals(0.99, storage.value)
        assertFailsWith<IllegalStateException> { cursor.normalizedAt(1) }
    }

    @Test
    fun linearLookaheadUsesLastDuplicateValue() {
        val cursor = definition.cursor()
        cursor.beginBlock(Points(3 to 0.4, 3 to 0.6), 4)
        assertEquals(0.3, cursor.normalizedAt(0), 1e-12)
        assertEquals(0.6, cursor.normalizedAt(3))
        cursor.endBlock()
    }

    @Test
    fun flushMissingQueueAndInvalidUsage() {
        val parameter = definition.cursor()
        assertFailsWith<IllegalStateException> { parameter.normalizedAt(0) }
        parameter.beginBlock(Points(0 to 0.7), 0)
        assertFailsWith<IllegalArgumentException> { parameter.normalizedAt(0) }
        parameter.endBlock()
        assertEquals(0.7, storage.value)
        val other = object : ValidatedParameterChanges by Points(0 to 0.1) {
            override fun id(queue: Int) = 999u
        }
        assertEquals(-1, other.findQueue(7u))
        other.bind(parameter, 4)
        assertEquals(0.7, parameter.normalizedAt(2))
        assertFailsWith<IllegalArgumentException> { parameter.normalizedAt(1) }
        assertFailsWith<IllegalStateException> { parameter.beginBlock(Points(), 1) }
        parameter.endBlock()
        assertFailsWith<IllegalArgumentException> { storage.value = Double.NaN }
    }

    @Test
    fun traversesManyBorrowedPointsAndMapsToPlainUnits() {
        val parameter = definition.copy(mapping = LinearParameterMapping(-60.0, 12.0)).cursor()
        val points = Array(20) { it to it / 20.0 }
        parameter.beginBlock(Points(*points), 20)
        assertEquals(-24.0, parameter.plainAt(10), 1e-12)
        parameter.endBlock()
        parameter.beginBlock(Points(0 to 0.25), 1)
        assertEquals(-42.0, parameter.plainAt(0))
        parameter.endBlock()
    }

    private fun ParameterDefinition.cursor(
        strategy: ParameterInterpolation = if (stepCount == 0) ParameterInterpolation.LINEAR else ParameterInterpolation.HOLD,
    ): FixtureCursor {
        storage = RepositoryFixture(this)
        return storage.cursor(strategy)
    }

    private class Points(vararg val points: Pair<Int, Double>) : ValidatedParameterChanges {
        override val count = 1
        override fun id(queue: Int) = 7u
        override fun pointCount(queue: Int) = points.size
        override fun readPoint(queue: Int, point: Int, destination: ParameterPoint) {
            destination.frame = points[point].first
            destination.value = points[point].second
        }
    }
}
