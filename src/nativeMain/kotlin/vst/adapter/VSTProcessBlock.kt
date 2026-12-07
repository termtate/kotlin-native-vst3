@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package vst.adapter

import kotlinx.cinterop.*
import vst.component.*
import vst.sdk.*

/** One reusable view per adapter; never retain it outside a process call. */
internal class VSTProcessBlock : AudioBlock, ParameterChanges {
    private var borrowed: ProcessData? = null
    private val data get() = checkNotNull(borrowed)
    private val offset = Out(0)
    private val value = Out(0.0)
    fun bind(data: ProcessData) { borrowed = data }
    fun clear() { borrowed = null }
    override val frames get() = data.numSamples
    override val format get() = if (data.symbolicSampleSize == SampleSize.FLOAT32) SampleFormat.FLOAT32 else SampleFormat.FLOAT64
    override val parameters: ParameterChanges get() = this
    override val count get() = data.inputParameterChanges?.getParameterCount() ?: 0
    override fun id(queue: Int) = data.inputParameterChanges?.getParameterData(queue)?.getParameterId() ?: UInt.MAX_VALUE
    override fun pointCount(queue: Int) = data.inputParameterChanges?.getParameterData(queue)?.getPointCount() ?: 0
    override fun readPoint(queue: Int, point: Int, destination: ParameterPoint): Boolean {
        val q = data.inputParameterChanges?.getParameterData(queue) ?: return false
        if (q.getPoint(point, offset, value) != VstResult.OK) return false
        destination.frame = offset.value
        destination.value = value.value
        return true
    }
    override fun hasInput(channels: Int): Boolean = hasInput(0, channels)
    override fun hasOutput(channels: Int): Boolean = hasOutput(0, channels)
    override fun hasInput(bus: Int, channels: Int): Boolean {
        if (bus !in 0 until data.numInputs || data.input(bus).numChannels != channels) return false
        for (channel in 0 until channels) if (data.input(bus).channelBuffers32(channel) == null) return false
        return true
    }
    override fun hasOutput(bus: Int, channels: Int): Boolean {
        if (bus !in 0 until data.numOutputs || data.output(bus).numChannels != channels) return false
        for (channel in 0 until channels) if (data.output(bus).channelBuffers32(channel) == null) return false
        return true
    }
    override fun inputIsSilent(channel: Int): Boolean = inputIsSilent(0, channel)
    override fun inputIsSilent(bus: Int, channel: Int): Boolean = (data.input(bus).silenceFlags and (1uL shl channel)) != 0uL
    override fun read(channel: Int, frame: Int): Float = read(0, channel, frame)
    override fun read(bus: Int, channel: Int, frame: Int): Float = data.input(bus).channelBuffers32(channel)!![frame]
    override fun write(channel: Int, frame: Int, value: Float): Unit = write(0, channel, frame, value)
    override fun write(bus: Int, channel: Int, frame: Int, value: Float) { data.output(bus).channelBuffers32(channel)!![frame] = value }
    override fun setOutputSilent(channel: Int, silent: Boolean): Unit = setOutputSilent(0, channel, silent)
    override fun setOutputSilent(bus: Int, channel: Int, silent: Boolean) {
        val output = data.output(bus)
        val bit = 1uL shl channel
        output.silenceFlags = if (silent) output.silenceFlags or bit else output.silenceFlags and bit.inv()
    }
}
