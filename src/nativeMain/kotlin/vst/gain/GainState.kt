package vst.gain

import vst.adapter.VSTStateStream
import vst.sdk.*

/** Controller-side VST stream mapping; processor and controller share the same state codec. */
internal object GainState {
    fun read(stream: IBStream, gain: Out<Double>): VstResult {
        val value = GainStateCodec.read(VSTStateStream(stream)) ?: return VstResult.FALSE
        gain.value = value
        return VstResult.OK
    }
    fun write(stream: IBStream, gain: Double): VstResult =
        if (GainStateCodec.write(VSTStateStream(stream), gain)) VstResult.OK else VstResult.FALSE
}