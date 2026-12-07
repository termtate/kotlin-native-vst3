package vst.gain

import vst.component.*
import vst.parameter.ParameterValues

/** Data-only adapter; all state ownership and restore ordering belong to the managed component. */
internal object GainParameterStateCodec : ParameterStateCodec {
    override fun decode(reader: StateReader): ParameterValues? {
        val gain = GainStateCodec.read(reader) ?: return null
        return ParameterValues(GainParameters.schema, doubleArrayOf(gain))
    }
    override fun encode(writer: StateWriter, values: ParameterValues): Boolean =
        GainStateCodec.write(writer, values.normalizedValue(GainParameters.GAIN))
}
