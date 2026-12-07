package vst.component

/** Optional effect-specific rejection after structural validation and before DSP. */
public enum class ProcessingValidation { ACCEPTED, REJECTED }

/** Validates borrowed data without consuming events, mutating effect state or writing audio. */
internal class ProcessValidator {
    private val point = ParameterPoint()

    fun validate(block: AudioBlock, setup: ProcessingSetup?, buses: AudioBusState): Outcome {
        if (block.frames > 0) {
            if (block.format != setup?.format) return Outcome.REJECTED
            for (index in buses.inputs.indices) {
                val bus = buses.inputs[index]
                if (bus.active && !block.hasInput(index, bus.layout.channelCount)) return Outcome.INVALID_INPUT
            }
            for (index in buses.outputs.indices) {
                val bus = buses.outputs[index]
                if (bus.active && !block.hasOutput(index, bus.layout.channelCount)) return Outcome.INVALID_INPUT
            }
        }
        val changes = block.parameters
        if (changes.count < 0) return Outcome.INVALID_INPUT
        for (queue in 0 until changes.count) {
            val count = changes.pointCount(queue)
            if (count < 0) return Outcome.INVALID_INPUT
            var previousFrame = -1
            for (index in 0 until count) {
                if (!changes.readPoint(queue, index, point)) return Outcome.REJECTED
                if (!point.value.isFinite() || point.value !in 0.0..1.0) return Outcome.INVALID_INPUT
                val validPosition = if (block.frames == 0) point.frame == 0 else point.frame in 0 until block.frames
                if (!validPosition || point.frame < previousFrame) return Outcome.INVALID_INPUT
                previousFrame = point.frame
            }
        }
        return Outcome.SUCCESS
    }
}

/** A validated borrowed view; parameter data must remain stable for the entire processing call. */
public interface ValidatedParameterChanges {
    public val count: Int
    public fun id(queue: Int): UInt
    public fun pointCount(queue: Int): Int
    public fun readPoint(queue: Int, point: Int, destination: ParameterPoint)
}

/**
 * Processing view valid only during validation/DSP hooks. No copying or per-call allocation.
 * Only access audio when the corresponding hasAudio flag is true. Parameter-only calls remain valid.
 */
public class ProcessContext internal constructor(outputChannels: Int = 0) : ValidatedParameterChanges {
    private var borrowed: AudioBlock? = null
    private val block: AudioBlock get() = checkNotNull(borrowed) { "Processing view has expired" }
    public var hasAudioInput: Boolean = false
        private set
    public var hasAudioOutput: Boolean = false
        private set
    public val frames: Int get() = block.frames
    public val format: SampleFormat get() = block.format
    public val parameters: ValidatedParameterChanges get() = this

    private var inputCount = 0
    private var outputCount = 0
    /** Available channels in this call's bus 0; zero for inactive buses and parameter-only calls. */
    public val inputChannelCount: Int get() { block; return inputCount }
    public val outputChannelCount: Int get() { block; return outputCount }

    /** Sequential iteration, with no temporary collection or per-call callback allocation when inlined. */
    public inline fun forEachInputChannel(action: (Int) -> Unit) {
        for (channel in 0 until inputChannelCount) action(channel)
    }
    public inline fun forEachOutputChannel(action: (Int) -> Unit) {
        for (channel in 0 until outputChannelCount) action(channel)
    }

    private val channelViews = Array(outputChannels) { ProcessChannel(this, it) }

    /**
     * Visits outputs in index order with same-index input access. Missing/silent input reads as zero.
     * No up/downmixing or routing is inferred. Supports disjoint buffers and same-channel in-place
     * processing; cross-channel overlapping buffers require explicit staged processing instead.
     * Views are borrowed for this process call and must not be retained. Iteration does not set silence.
     */
    public inline fun forEachChannel(action: (ProcessChannel) -> Unit) {
        for (index in 0 until outputChannelCount) action(channelView(index))
    }

    @PublishedApi
    internal fun channelView(index: Int): ProcessChannel = channelViews[index]

    private var busState: AudioBusState? = null
    private var inputs: Array<ProcessInputBus> = emptyArray()
    private var outputs: Array<ProcessOutputBus> = emptyArray()
    public val inputBusCount: Int get() { block; return inputs.size }
    public val outputBusCount: Int get() { block; return outputs.size }
    public fun inputBus(index: Int): ProcessInputBus { block; return inputs[index] }
    public fun outputBus(index: Int): ProcessOutputBus { block; return outputs[index] }

    internal fun prepareBuses(buses: AudioBusState) {
        check(borrowed == null)
        inputs = Array(buses.inputs.size) { ProcessInputBus(this, it) }
        outputs = Array(buses.outputs.size) { ProcessOutputBus(this, it) }
    }
    internal fun bind(block: AudioBlock, buses: AudioBusState) {
        bind(block, block.frames > 0 && buses.inputs.firstOrNull()?.active == true,
            block.frames > 0 && buses.outputs.firstOrNull()?.active == true,
            buses.inputs.firstOrNull()?.layout?.channelCount ?: 0,
            buses.outputs.firstOrNull()?.layout?.channelCount ?: 0)
        busState = buses
    }
    internal fun busStatus(input: Boolean, index: Int): AudioBusStatus {
        block
        val state = checkNotNull(busState)
        return if (input) state.inputs[index] else state.outputs[index]
    }
    internal fun busChannels(input: Boolean, index: Int): Int {
        val status = busStatus(input, index)
        return if (status.active && frames > 0) status.layout.channelCount else 0
    }
    internal fun readBus(bus: Int, channel: Int, frame: Int): Float = block.read(bus, channel, frame)
    internal fun silentBus(bus: Int, channel: Int): Boolean = block.inputIsSilent(bus, channel)
    internal fun writeBus(bus: Int, channel: Int, frame: Int, value: Float): Unit = block.write(bus, channel, frame, value)
    internal fun setSilentBus(bus: Int, channel: Int, silent: Boolean): Unit = block.setOutputSilent(bus, channel, silent)

    internal fun bind(block: AudioBlock, hasInput: Boolean, hasOutput: Boolean,
                      inputChannels: Int = 0, outputChannels: Int = 0) {
        borrowed = block
        hasAudioInput = hasInput
        hasAudioOutput = hasOutput
        inputCount = if (hasInput) inputChannels else 0
        outputCount = if (hasOutput) outputChannels else 0
    }
    internal fun clear() {
        borrowed = null
        busState = null
        inputCount = 0
        outputCount = 0
        hasAudioInput = false
        hasAudioOutput = false
    }
    override val count: Int get() = block.parameters.count
    override fun id(queue: Int): UInt = block.parameters.id(queue)
    override fun pointCount(queue: Int): Int = block.parameters.pointCount(queue)
    override fun readPoint(queue: Int, point: Int, destination: ParameterPoint) {
        check(block.parameters.readPoint(queue, point, destination)) { "Validated parameter data changed during processing" }
    }
    public fun inputIsSilent(channel: Int): Boolean {
        check(hasAudioInput)
        return block.inputIsSilent(0, channel)
    }
    public fun read(channel: Int, frame: Int): Float {
        check(hasAudioInput)
        return block.read(0, channel, frame)
    }
    public fun write(channel: Int, frame: Int, value: Float) {
        check(hasAudioOutput)
        block.write(0, channel, frame, value)
    }
    public fun setOutputSilent(channel: Int, silent: Boolean) {
        check(hasAudioOutput)
        block.setOutputSilent(0, channel, silent)
    }
}
