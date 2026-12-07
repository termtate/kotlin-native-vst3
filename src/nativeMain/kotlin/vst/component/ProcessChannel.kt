package vst.component

/**
 * Borrowed output channel with optional same-index input. Instances are preallocated per component.
 * Valid only during its ProcessContext call; do not retain or use asynchronously.
 */
public class ProcessChannel internal constructor(
    private val context: ProcessContext,
    public val index: Int,
) {
    public fun read(frame: Int): Float {
        validateFrame(frame)
        return if (index >= context.inputChannelCount || context.inputIsSilent(index)) 0f
        else context.read(index, frame)
    }

    public fun write(frame: Int, value: Float) {
        validateFrame(frame)
        context.write(index, frame, value)
    }

    /** Declare whether the entire output channel for this block is silent. */
    public fun setOutputSilent(silent: Boolean) {
        validateChannel()
        context.setOutputSilent(index, silent)
    }

    private fun validateChannel() {
        check(index < context.outputChannelCount) { "Output channel is unavailable" }
    }
    private fun validateFrame(frame: Int) {
        validateChannel()
        require(frame in 0 until context.frames) { "Frame is outside the processing block" }
    }
}
