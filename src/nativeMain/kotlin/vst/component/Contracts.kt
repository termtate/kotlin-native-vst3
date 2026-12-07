package vst.component

import kotlinx.coroutines.flow.StateFlow

/** Domain outcomes; adapters choose the corresponding protocol return code. */
public enum class Outcome { SUCCESS, REJECTED, INVALID_INPUT, NOT_INITIALIZED }
public enum class SampleFormat { FLOAT32, FLOAT64 }
public enum class ProcessingMode { REALTIME, PREFETCH, OFFLINE }
public enum class LifecycleState { CREATED, INITIALIZED, ACTIVE, PROCESSING }

/**
 * Processing capabilities. Count properties provide legacy default bus declarations only;
 * pass explicit AudioBusConfiguration to Component for layout semantics or multiple buses.
 * Component overrides its count getters with the current bus-0 layout counts.
 */
public interface Configuration {
    public val inputChannels: Int
    public val outputChannels: Int
    public val sampleFormat: SampleFormat
    /** Checks supported formats and limits without side effects. Component validates numeric inputs first. */
    public fun accepts(setup: ProcessingSetup): Boolean
}

public object FixedStereoFloat32Configuration : Configuration {
    override val inputChannels: Int = 2
    override val outputChannels: Int = 2
    override val sampleFormat: SampleFormat = SampleFormat.FLOAT32
    override fun accepts(setup: ProcessingSetup): Boolean =
        setup.format == sampleFormat
}

public data class ProcessingSetup(val sampleRate: Double, val maxFrames: Int, val format: SampleFormat, val mode: ProcessingMode)

/** Framework lifecycle entry points. Component performs validation, hooks and state commits. */
public interface ComponentLifecycle {
    /** Latest lifecycle state; slow collectors may skip intermediate transitions. */
    public val state: StateFlow<LifecycleState>
    public fun initialize(): Outcome
    public fun activate(configured: Boolean): Outcome
    public fun deactivate(): Outcome
    public fun startProcessing(): Outcome
    public fun stopProcessing(): Outcome
    public fun terminate(): Outcome
}

public interface Processor {
    public fun process(block: AudioBlock): Outcome
}

/** Non-realtime persistence; implementations must safely publish state to the audio thread. */
public interface StatePersistence {
    public fun saveState(writer: StateWriter): Outcome
    public fun loadState(reader: StateReader): Outcome
}

public interface StateReader { public fun readExactly(destination: ByteArray): Boolean }
public interface StateWriter { public fun writeExactly(source: ByteArray): Boolean }

/** Reusable output cursor; do not retain a cursor owned by another caller. */
public class ParameterPoint(public var frame: Int = 0, public var value: Double = 0.0)

/** Borrowed queues, stable for the whole processing call; values use 0..1 and offsets are nondecreasing. */
public interface ParameterChanges {
    public val count: Int
    public fun id(queue: Int): UInt
    public fun pointCount(queue: Int): Int
    public fun readPoint(queue: Int, point: Int, destination: ParameterPoint): Boolean
}

/** Raw borrowed audio access for adapters. Input/output may alias; views expire when process returns. */
public interface AudioBlock {
    public val frames: Int
    public val format: SampleFormat
    public val parameters: ParameterChanges
    /** Checks accessible buffers without copying audio or modifying output. */
    public fun hasInput(channels: Int): Boolean
    public fun hasOutput(channels: Int): Boolean
    public fun inputIsSilent(channel: Int): Boolean
    public fun read(channel: Int, frame: Int): Float
    public fun write(channel: Int, frame: Int, value: Float)
    public fun setOutputSilent(channel: Int, silent: Boolean)

    // Bus-aware operations. Defaults preserve existing single-bus AudioBlock implementations.
    public fun hasInput(bus: Int, channels: Int): Boolean = bus == 0 && hasInput(channels)
    public fun hasOutput(bus: Int, channels: Int): Boolean = bus == 0 && hasOutput(channels)
    public fun inputIsSilent(bus: Int, channel: Int): Boolean { require(bus == 0); return inputIsSilent(channel) }
    public fun read(bus: Int, channel: Int, frame: Int): Float { require(bus == 0); return read(channel, frame) }
    public fun write(bus: Int, channel: Int, frame: Int, value: Float) { require(bus == 0); write(channel, frame, value) }
    public fun setOutputSilent(bus: Int, channel: Int, silent: Boolean) { require(bus == 0); setOutputSilent(channel, silent) }
}
