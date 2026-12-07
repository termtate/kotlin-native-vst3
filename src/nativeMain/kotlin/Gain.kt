@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)
import kotlinx.cinterop.*

// Borrowed host memory: never retain or free these pointers.
// No collections, logging or intentional allocations in this DSP loop.
public fun processGain(input: CPointer<FloatVar>?, output: CPointer<FloatVar>?, count: Int, gain: Float) {
    if (input == null || output == null || count <= 0) return
    for (i in 0 until count) output[i] = input[i] * gain
}

