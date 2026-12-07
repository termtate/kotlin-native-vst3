@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package vst.adapter

import kotlinx.cinterop.*
import vst.component.StateReader
import vst.component.StateWriter
import vst.sdk.*

/** Non-realtime stream adapter. No extra framing is added to the component's state format. */
internal class VSTStateStream(private val stream: IBStream) : StateReader, StateWriter {
    override fun readExactly(destination: ByteArray): Boolean = transfer(destination, false)
    override fun writeExactly(source: ByteArray): Boolean = transfer(source, true)
    private fun transfer(bytes: ByteArray, writing: Boolean): Boolean {
        if (bytes.isEmpty()) return true
        return bytes.usePinned { pinned ->
            val count = Out(0)
            var done = 0
            while (done < bytes.size) {
                count.value = 0
                val result = if (writing) stream.write(pinned.addressOf(done), bytes.size - done, count)
                             else stream.read(pinned.addressOf(done), bytes.size - done, count)
                if (result != VstResult.OK || count.value <= 0 || count.value > bytes.size - done) return@usePinned false
                done += count.value
            }
            true
        }
    }
}
