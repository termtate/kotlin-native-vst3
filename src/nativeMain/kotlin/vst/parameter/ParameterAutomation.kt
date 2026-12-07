package vst.parameter

import vst.component.ValidatedParameterChanges

/**
 * Read-only, repeatable random access during processAudio. Channels and processing stages share
 * one curve. Values are immutable until the callback ends; do not retain them across calls.
 */
public interface ParameterAutomation {
    public fun normalizedAt(frame: Int): Double
    public fun plainAt(frame: Int): Double
}

/** Reusable block view. Capacity is installed off the processing path. */
internal class ParameterAutomationBlock(private val definition: ParameterDefinition) : ParameterAutomation {
    private val cursor = ParameterAutomationCursor(definition)
    private var curve = DoubleArray(0)
    private var frames = 0
    private var active = false
    private var constant = true
    private var startValue = 0.0

    fun install(buffer: DoubleArray) { check(!active); curve = buffer }
    fun begin(changes: ValidatedParameterChanges, frames: Int, initialValue: Double) {
        check(!active)
        check(frames <= curve.size) { "Automation block exceeds configured capacity" }
        cursor.beginBlock(changes, frames, initialValue)
        try {
            this.frames = frames
            startValue = initialValue
            val queue = changes.findQueue(definition.id)
            constant = queue < 0 || changes.pointCount(queue) == 0
            if (!constant) {
                for (frame in 0 until frames) curve[frame] = cursor.normalizedAt(frame)
            }
            active = true
        } catch (failure: Throwable) { cursor.abortBlock(); throw failure }
    }
    override fun normalizedAt(frame: Int): Double {
        check(active) { "Automation view is outside its processing callback" }
        require(frame in 0 until frames)
        return if (constant) startValue else curve[frame]
    }
    override fun plainAt(frame: Int): Double = definition.mapping.toPlain(normalizedAt(frame))
    fun finalNormalizedValue(): Double = cursor.finalNormalizedValue()
    fun release() { active = false; cursor.abortBlock() }
}
