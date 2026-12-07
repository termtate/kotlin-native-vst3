package vst.sdk

/** Symbolic tresult values. The native bridge maps these to platform SDK constants. */
public enum class VstResult {
    OK, FALSE, NO_INTERFACE, INVALID_ARGUMENT, NOT_IMPLEMENTED,
    INTERNAL_ERROR, NOT_INITIALIZED, OUT_OF_MEMORY,
}

/** Reusable output argument; inspect value only when the call succeeds. */
public class Out<T>(public var value: T)

/** A 32-digit hexadecimal class identifier, converted to SDK TUID by the bridge. */
public data class ClassId(val hex: String)

public enum class MediaType { AUDIO, EVENT }
public enum class BusDirection { INPUT, OUTPUT }
public enum class BusType { MAIN, AUX }
public enum class IoMode { SIMPLE, ADVANCED, OFFLINE_PROCESSING }
public enum class SampleSize { FLOAT32, FLOAT64 }
public enum class ProcessMode { REALTIME, PREFETCH, OFFLINE }

/** SDK speaker-position bit mask, not a channel count. */
public typealias SpeakerArrangement = ULong
public typealias ParamId = UInt

public data class BusInfo(
    val mediaType: MediaType,
    val direction: BusDirection,
    val channelCount: Int,
    val name: String,
    val busType: BusType,
    /** SDK BusFlags bit mask. */
    val flags: UInt,
)

public data class RoutingInfo(val mediaType: MediaType, val busIndex: Int, val channel: Int)

public data class ProcessSetup(
    val processMode: ProcessMode,
    val symbolicSampleSize: SampleSize,
    val maxSamplesPerBlock: Int,
    val sampleRate: Double,
)

public data class ParameterInfo(
    val id: ParamId,
    val title: String,
    val shortTitle: String,
    val units: String,
    /** Zero for continuous values, one for a toggle. */
    val stepCount: Int,
    val defaultNormalizedValue: Double,
    val unitId: Int,
    /** SDK ParameterFlags bit mask; preserve all supported bits. */
    val flags: Int,
)
