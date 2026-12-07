@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package vst.sdk

import kotlinx.cinterop.COpaquePointer
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.DoubleVar
import kotlinx.cinterop.FloatVar

/** Borrowed ProcessData view. Do not retain buffers or allocate wrappers per sample. */
public interface ProcessData {
    public val processMode: ProcessMode
    public val symbolicSampleSize: SampleSize
    public val numSamples: Int
    public val numInputs: Int
    public val numOutputs: Int
    public fun input(index: Int): AudioBusBuffers
    public fun output(index: Int): AudioBusBuffers
    public val inputParameterChanges: IParameterChanges?
    public val outputParameterChanges: IParameterChanges?

    /** Borrowed SDK IEventList pointers; typed event support is outside the first version. */
    public val inputEvents: COpaquePointer?
    public val outputEvents: COpaquePointer?

    /** Borrowed SDK ProcessContext pointer; do not treat it as a Kotlin object. */
    public val processContext: COpaquePointer?
}

/** Per-bus buffer view. Input and output channel pointers may alias. */
public interface AudioBusBuffers {
    public val numChannels: Int
    public var silenceFlags: ULong

    /** Use only for FLOAT32 processing. Inactive channels may have no sample buffer. */
    public fun channelBuffers32(channel: Int): CPointer<FloatVar>?

    /** Use only for FLOAT64 processing. Inactive channels may have no sample buffer. */
    public fun channelBuffers64(channel: Int): CPointer<DoubleVar>?
}

/** Parameter queues preserve VST3 grouping; there is no global cross-parameter sort. */
public interface IParameterChanges {
    public fun getParameterCount(): Int
    public fun getParameterData(index: Int): IParamValueQueue?
    public fun addParameterData(id: ParamId, index: Out<Int>): IParamValueQueue?
}

public interface IParamValueQueue {
    public fun getParameterId(): ParamId
    public fun getPointCount(): Int

    /** Reads one normalized value and its offset within the current block. */
    public fun getPoint(index: Int, sampleOffset: Out<Int>, value: Out<Double>): VstResult
    public fun addPoint(sampleOffset: Int, value: Double, index: Out<Int>): VstResult
}
