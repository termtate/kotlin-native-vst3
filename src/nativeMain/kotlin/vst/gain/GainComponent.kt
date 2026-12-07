package vst.gain

import vst.component.*

/** Gain uses the fixed managed parameter policy; only its DSP is effect-specific. */
public class GainComponent : ManagedParameterComponent(
    FixedStereoFloat32Configuration, GainParameters.schema, GainParameterStateCodec,
    AudioBusConfiguration(
        listOf(AudioBusDefinition("Input", ChannelLayout.STEREO)),
        listOf(AudioBusDefinition("Output", ChannelLayout.STEREO)),
        AudioLayoutSupport.matchingMainPair(),
    ),
) {
    private val gainAutomation = parameter(GainParameters.GAIN)

    override fun processAudio(context: ProcessContext) {
        context.forEachChannel { channel ->
            var silent = true
            for (frame in 0 until context.frames) {
                val gain = gainAutomation.plainAt(frame).toFloat()
                val sample = if (gain == 0f) 0f else channel.read(frame) * gain
                channel.write(frame, sample)
                silent = silent && sample == 0f
            }
            channel.setOutputSilent(silent)
        }
    }
}
