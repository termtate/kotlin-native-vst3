package vst.parameter

import vst.component.ParameterPoint
import vst.component.ValidatedParameterChanges

/**
 * Forward-only automation reader. Borrowed queues must remain valid until endBlock/abortBlock.
 * Create once per parameter. Single processing owner; never writes shared parameter storage.
 */
public class ParameterAutomationCursor(
    public val definition: ParameterDefinition,
    public val interpolation: ParameterInterpolation =
        if (definition.stepCount == 0) ParameterInterpolation.LINEAR else ParameterInterpolation.HOLD,
) {
    private var changes: ValidatedParameterChanges? = null
    private var queue = -1
    private var pointCount = 0
    private var nextIndex = 0
    private val nextPoint = ParameterPoint()
    private val scratch = ParameterPoint()
    private var hasNext = false
    private var frames = 0
    private var previousFrame = -1
    private var previousValue = 0.0
    private var queriedFrame = -1
    private var initialValue = 0.0
    private var finalValue = 0.0

    /** Binds the matching queue without copying it. The previous published value is at frame -1. */
    public fun beginBlock(changes: ValidatedParameterChanges, frames: Int, initialValue: Double): Unit {
        check(this.changes == null) { "Cursor is already bound" }
        require(frames >= 0)
        require(initialValue.isFinite() && initialValue in 0.0..1.0)
        this.changes = changes
        try {
            this.frames = frames
            this.initialValue = initialValue
            previousValue = initialValue
            previousFrame = -1
            queriedFrame = -1
            queue = changes.findQueue(definition.id)
            pointCount = if (queue < 0) 0 else changes.pointCount(queue)
            nextIndex = 0
            readNext()
        } catch (failure: Throwable) {
            abortBlock()
            throw failure
        }
    }

    // Consume equal-offset points together so interpolation targets the final value at that offset.
    private fun readNext(): Unit {
        val source = checkNotNull(changes)
        hasNext = nextIndex < pointCount
        if (!hasNext) return
        source.readPoint(queue, nextIndex++, nextPoint)
        while (nextIndex < pointCount) {
            source.readPoint(queue, nextIndex, scratch)
            if (scratch.frame != nextPoint.frame) break
            nextPoint.value = scratch.value
            nextIndex++
        }
    }

    /** Queries must be nondecreasing. Exact points and trailing values bypass the strategy. */
    public fun normalizedAt(frame: Int): Double {
        check(changes != null) { "Bind a cursor block first" }
        require(frame in 0 until frames && frame >= queriedFrame)
        while (hasNext && nextPoint.frame <= frame) {
            previousFrame = nextPoint.frame
            previousValue = nextPoint.value
            readNext()
        }
        val value = if (hasNext && frame != previousFrame) {
            val fraction = (frame - previousFrame).toDouble() / (nextPoint.frame - previousFrame)
            interpolation.interpolate(previousValue, nextPoint.value, fraction)
        } else previousValue
        check(value.isFinite() && value in 0.0..1.0) { "Interpolation must return a finite normalized value" }
        queriedFrame = frame
        return value
    }

    public fun plainAt(frame: Int): Double = definition.mapping.toPlain(normalizedAt(frame))

    /** Returns the final value even when DSP skipped queries; always releases the borrowed queue. */
    public fun endBlock(): Double = try { finalNormalizedValue() } finally { abortBlock() }

    /** Releases borrowed state without publishing any automation value. */
    public fun abortBlock(): Unit {
        changes = null
        hasNext = false
        pointCount = 0
    }

    public fun finalNormalizedValue(): Double {
        val source = checkNotNull(changes) { "No cursor block is bound" }
        finalValue = initialValue
        if (pointCount > 0) {
            source.readPoint(queue, pointCount - 1, scratch)
            finalValue = scratch.value
        }
        check(finalValue.isFinite() && finalValue in 0.0..1.0)
        return finalValue
    }


}

/** Returns a queue index or -1. Queue indices are unrelated to audio frame indices. */
public fun ValidatedParameterChanges.findQueue(id: ParameterId): Int {
    for (queue in 0 until count) if (id(queue) == id) return queue
    return -1
}
