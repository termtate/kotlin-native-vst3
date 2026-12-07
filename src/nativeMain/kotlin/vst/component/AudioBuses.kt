package vst.component

/** Speaker-position mask, not a channel count. Preserved losslessly across the VST adapter. */
public data class ChannelLayout(public val speakers: ULong) {
    public val channelCount: Int get() = speakers.countOneBits()
    public companion object {
        public val MONO: ChannelLayout = ChannelLayout(1uL shl 19)
        public val STEREO: ChannelLayout = ChannelLayout(3uL)
        public val SURROUND_5_1: ChannelLayout = ChannelLayout(63uL)
    }
}
public enum class AudioBusRole { MAIN, AUX }
public enum class AudioBusDirection { INPUT, OUTPUT }

public data class AudioBusDefinition(
    public val name: String,
    public val defaultLayout: ChannelLayout,
    public val role: AudioBusRole = AudioBusRole.MAIN,
    public val defaultActive: Boolean = true,
) {
    init { require(name.isNotBlank()); require(defaultLayout.channelCount > 0) }
}

/** A complete input/output request; immutable lists retain bus indices including inactive buses. */
public class AudioBusLayouts(inputs: List<ChannelLayout>, outputs: List<ChannelLayout>) {
    public val inputs: List<ChannelLayout> = frozenList(inputs)
    public val outputs: List<ChannelLayout> = frozenList(outputs)
}

/** Pure capability predicate, called off the processing path. No audio routing is implied. */
public fun interface AudioLayoutSupport {
    public fun supports(layouts: AudioBusLayouts): Boolean

    public companion object {
        public fun fixed(layouts: AudioBusLayouts): AudioLayoutSupport = AudioLayoutSupport {
            it.inputs == layouts.inputs && it.outputs == layouts.outputs
        }
        public fun combinations(vararg layouts: AudioBusLayouts): AudioLayoutSupport {
            val accepted = layouts.copyOf()
            return AudioLayoutSupport { request -> accepted.any {
                it.inputs == request.inputs && it.outputs == request.outputs
            } }
        }
        /** Gain-style rule: any nonempty matching arrangement, within the explicit channel capacity. */
        public fun matchingMainPair(maxChannels: Int = 64): AudioLayoutSupport {
            require(maxChannels in 1..64)
            return AudioLayoutSupport {
                it.inputs.size == 1 && it.outputs.size == 1 && it.inputs[0] == it.outputs[0] &&
                    it.inputs[0].channelCount in 1..maxChannels
            }
        }
    }
}

/** Fixed bus topology, independently negotiable layouts. Main buses precede auxiliary buses. */
public class AudioBusConfiguration(
    inputs: List<AudioBusDefinition>,
    outputs: List<AudioBusDefinition>,
    support: AudioLayoutSupport? = null,
) {
    public val inputs: List<AudioBusDefinition> = frozenList(inputs)
    public val outputs: List<AudioBusDefinition> = frozenList(outputs)
    public val defaultLayouts: AudioBusLayouts = AudioBusLayouts(inputs.map { it.defaultLayout }, outputs.map { it.defaultLayout })
    private val support = support ?: AudioLayoutSupport.fixed(defaultLayouts)
    init {
        for (buses in listOf(this.inputs, this.outputs)) {
            var auxiliary = false
            for (bus in buses) {
                if (bus.role == AudioBusRole.AUX) auxiliary = true
                else require(!auxiliary) { "Main buses must precede auxiliary buses" }
            }
        }
        require(accepts(defaultLayouts)) { "Default layouts must be supported" }
    }
    public fun accepts(layouts: AudioBusLayouts): Boolean =
        layouts.inputs.size == inputs.size && layouts.outputs.size == outputs.size &&
            layouts.inputs.all { it.channelCount > 0 } && layouts.outputs.all { it.channelCount > 0 } &&
            support.supports(layouts)

    public companion object {
        /** Compatibility for existing count-only Configuration implementations. Prefer explicit layouts. */
        public fun fixedPair(inputChannels: Int, outputChannels: Int): AudioBusConfiguration {
            fun definition(name: String, count: Int): List<AudioBusDefinition> {
                require(count in 0..64)
                if (count == 0) return emptyList()
                val layout = when (count) {
                    1 -> ChannelLayout.MONO
                    64 -> ChannelLayout(ULong.MAX_VALUE)
                    else -> ChannelLayout((1uL shl count) - 1uL)
                }
                return listOf(AudioBusDefinition(name, layout))
            }
            return AudioBusConfiguration(definition("Input", inputChannels), definition("Output", outputChannels))
        }
    }
}

public data class AudioBusStatus(public val layout: ChannelLayout, public val active: Boolean)
/** Per-instance immutable state, replaced only under the host's serial control/lifecycle contract. */
public class AudioBusState internal constructor(inputs: List<AudioBusStatus>, outputs: List<AudioBusStatus>) {
    public val inputs: List<AudioBusStatus> = frozenList(inputs)
    public val outputs: List<AudioBusStatus> = frozenList(outputs)
}

internal fun <T> frozenList(source: List<T>): List<T> {
    val copy = source.toList()
    return object : AbstractList<T>() {
        override val size: Int get() = copy.size
        override fun get(index: Int): T = copy[index]
    }
}
