package vst.parameter

import vst.component.ProcessContext

/** Internal fixed membership: every schema parameter retains automation even if DSP never queries it. */
internal class ParameterAutomationGroup(private val store: ProcessingParameterStore) {
    val views = Array(store.schema.parameters.size) { ParameterAutomationBlock(store.schema.parameters[it]) }
    private val finalValues = DoubleArray(views.size)
    private var boundCount = 0
    // Stage allocation before the plugin configuration hook; install only after it succeeds.
    fun prepare(maxFrames: Int): Array<DoubleArray> = Array(views.size) { DoubleArray(maxFrames) }
    fun install(buffers: Array<DoubleArray>) {
        for (index in views.indices) views[index].install(buffers[index])
    }
    fun begin(context: ProcessContext) {
        try {
            for (index in views.indices) {
                views[index].begin(context.parameters, context.frames, store.values[index])
                boundCount++
            }
        } catch (failure: Throwable) { release(); throw failure }
    }
    fun complete() {
        // Validate every final read before changing any parameter.
        for (index in views.indices) finalValues[index] = views[index].finalNormalizedValue()
        finalValues.copyInto(store.values)
    }
    fun release() {
        for (index in 0 until boundCount) views[index].release()
        boundCount = 0
    }
}
