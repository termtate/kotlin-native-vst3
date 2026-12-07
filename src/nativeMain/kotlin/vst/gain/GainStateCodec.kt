package vst.gain

import vst.component.StateReader
import vst.component.StateWriter

/** Non-realtime versioned state: little-endian Int32 version and Float64 normalized gain. */
internal object GainStateCodec {
    fun read(reader: StateReader): Double? {
        val bytes = ByteArray(12)
        if (!reader.readExactly(bytes)) return null
        var version = 0
        for (i in 0..3) version = version or ((bytes[i].toInt() and 255) shl (i * 8))
        if (version != 1) return null
        var bits = 0L
        for (i in 0..7) bits = bits or ((bytes[i + 4].toLong() and 255L) shl (i * 8))
        val value = Double.fromBits(bits)
        return value.takeIf { it.isFinite() && it in 0.0..1.0 }
    }
    fun write(writer: StateWriter, gain: Double): Boolean {
        val bytes = ByteArray(12)
        bytes[0] = 1
        val bits = gain.toBits()
        for (i in 0..7) bytes[i + 4] = (bits ushr (i * 8)).toByte()
        return writer.writeExactly(bytes)
    }
}
