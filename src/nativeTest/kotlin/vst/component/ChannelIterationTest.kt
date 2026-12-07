package vst.component

import kotlin.test.*

class ChannelIterationTest {
    @Test fun traversesConfiguredChannelsAndSkipsInactiveAndZeroFrameBuses() {
        val probe = Probe()
        probe.initialize()
        probe.configure(ProcessingSetup(48000.0, 16, SampleFormat.FLOAT32, ProcessingMode.REALTIME))
        probe.activeInputBus()
        probe.activeOutputBus()
        probe.activate(true)
        probe.startProcessing()
        assertEquals(Outcome.SUCCESS, probe.process(Block(2)))
        assertEquals(listOf(0, 1), probe.inputs)
        assertEquals(listOf(0, 1, 2), probe.outputs)
        probe.stopProcessing()
        probe.deactivateInputBus()
        probe.startProcessing()
        probe.process(Block(2))
        assertEquals(emptyList(), probe.inputs)
        assertEquals(listOf(0, 1, 2), probe.outputs)
        probe.process(Block(0))
        assertEquals(emptyList(), probe.inputs)
        assertEquals(emptyList(), probe.outputs)
        assertFailsWith<IllegalStateException> { probe.retained!!.forEachOutputChannel { error("Expired") } }
        probe.stopProcessing()
        probe.activeInputBus()
        probe.deactivateOutputBus()
        probe.startProcessing()
        probe.process(Block(2))
        assertEquals(listOf(0, 1), probe.inputs)
        assertEquals(emptyList(), probe.outputs)
    }
    @Test fun channelViewsMapSameIndexAndZeroMissingOrSilentInputs() {
        val context = ProcessContext(3)
        val block = Block(2)
        block.silentInput = 1
        context.bind(block, true, true, 2, 3)
        val seen = mutableListOf<Int>()
        var retained: ProcessChannel? = null
        context.forEachChannel { channel ->
            seen.add(channel.index)
            retained = channel
            var silent = true
            for (frame in 0 until context.frames) {
                val value = channel.read(frame) * 2
                channel.write(frame, value)
                silent = silent && value == 0f
            }
            channel.setOutputSilent(silent)
        }
        assertEquals(listOf(0, 1, 2), seen)
        assertContentEquals(floatArrayOf(2f, 4f), block.output[0])
        assertContentEquals(floatArrayOf(0f, 0f), block.output[1])
        assertContentEquals(floatArrayOf(0f, 0f), block.output[2])
        assertContentEquals(booleanArrayOf(false, true, true), block.silentOutput)
        context.forEachChannel { channel ->
            assertFailsWith<IllegalArgumentException> { channel.read(-1) }
            assertFailsWith<IllegalArgumentException> { channel.write(2, 1f) }
        }
        context.clear()
        assertFailsWith<IllegalStateException> { retained!!.read(0) }
        assertFailsWith<IllegalStateException> { retained!!.write(0, 1f) }
        assertFailsWith<IllegalStateException> { retained!!.setOutputSilent(true) }
        assertFailsWith<IllegalStateException> { context.forEachChannel { error("Expired") } }
    }

    @Test fun noInputProducesZerosAndNoOutputOrZeroFramesSkipsCallback() {
        val context = ProcessContext(3)
        val block = Block(2)
        context.bind(block, false, true, 2, 3)
        var visits = 0
        context.forEachChannel { channel ->
            visits++
            assertEquals(0f, channel.read(0))
            channel.write(0, 0.5f) // Generators may write without an audio input.
        }
        assertEquals(3, visits)
        assertTrue(block.output.all { it[0] == 0.5f })
        context.clear()
        context.bind(block, true, false, 2, 3)
        context.forEachChannel { error("No output") }
        context.clear()
        context.bind(Block(0), false, false, 2, 3)
        context.forEachChannel { error("Parameter-only call") }
        context.clear()
    }

    private class Probe : Component(object : Configuration by FixedStereoFloat32Configuration {
        override val inputChannels = 2
        override val outputChannels = 3
    }) {
        val inputs = mutableListOf<Int>()
        val outputs = mutableListOf<Int>()
        var retained: ProcessContext? = null
        override fun processBlock(context: ProcessContext) {
            retained = context
            inputs.clear(); outputs.clear()
            context.forEachInputChannel { inputs.add(it) }
            context.forEachOutputChannel { outputs.add(it) }
            val channelIndices = mutableListOf<Int>()
            context.forEachChannel { channelIndices.add(it.index) }
            assertEquals(outputs, channelIndices)
            assertEquals(inputs.size, context.inputChannelCount)
            assertEquals(outputs.size, context.outputChannelCount)
        }
        override fun loadState(reader: StateReader) = Outcome.SUCCESS
        override fun saveState(writer: StateWriter) = Outcome.SUCCESS
    }
    private class Block(override val frames: Int) : AudioBlock {
        var silentInput = -1
        val output = Array(3) { FloatArray(frames) { -99f } }
        val silentOutput = BooleanArray(3)
        override val format = SampleFormat.FLOAT32
        override val parameters = object : ParameterChanges {
            override val count = 0
            override fun id(queue: Int): UInt = error("Empty")
            override fun pointCount(queue: Int): Int = error("Empty")
            override fun readPoint(queue: Int, point: Int, destination: ParameterPoint): Boolean = error("Empty")
        }
        override fun hasInput(channels: Int) = channels == 2
        override fun hasOutput(channels: Int) = channels == 3
        override fun inputIsSilent(channel: Int): Boolean { check(channel in 0..1); return channel == silentInput }
        override fun read(channel: Int, frame: Int): Float { check(channel in 0..1 && channel != silentInput); return (frame + 1).toFloat() }
        override fun write(channel: Int, frame: Int, value: Float) { output[channel][frame] = value }
        override fun setOutputSilent(channel: Int, silent: Boolean) { silentOutput[channel] = silent }
    }
}
