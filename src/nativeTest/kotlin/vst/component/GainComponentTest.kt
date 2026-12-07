package vst.component

import kotlin.test.*
import vst.gain.GainComponent
import vst.gain.GainParameters
import vst.gain.GainComponentFactory

class GainComponentTest {
    private val setup = ProcessingSetup(48000.0, 256, SampleFormat.FLOAT32, ProcessingMode.REALTIME)

    private fun running(): GainComponent = GainComponent().also {
        assertEquals(Outcome.SUCCESS, it.initialize())
        assertEquals(Outcome.SUCCESS, it.configure(setup))
        it.activeInputBus()
        it.activeOutputBus()
        assertEquals(Outcome.SUCCESS, it.activate(true))
        assertEquals(Outcome.SUCCESS, it.startProcessing())
    }

    @Test
    fun factoryCreatesIndependentManagedState() {
        val first = GainComponentFactory.create()
        val second = GainComponentFactory.create()
        first.initialize()
        second.initialize()
        assertEquals(Outcome.SUCCESS, first.process(Block(0, 0.25)))
        assertEquals(0.25, first.parameterSnapshot().normalizedValue(GainParameters.GAIN))
        assertEquals(1.0, second.parameterSnapshot().normalizedValue(GainParameters.GAIN))
        val saved = Bytes()
        assertEquals(Outcome.SUCCESS, first.saveState(saved))
        assertEquals(Outcome.SUCCESS, second.loadState(saved))
        assertEquals(0.25, second.parameterSnapshot().normalizedValue(GainParameters.GAIN))
    }

    @Test
    fun validatesLifecycleAndKeepsAcceptedConfiguration() {
        val gain = GainComponent()
        assertEquals(Outcome.NOT_INITIALIZED, gain.process(Block(0)))
        gain.initialize()
        assertEquals(Outcome.REJECTED, gain.activate(true))
        assertEquals(Outcome.SUCCESS, gain.configure(setup))
        assertEquals(Outcome.INVALID_INPUT, gain.configure(setup.copy(sampleRate = Double.NaN)))
        assertEquals(setup, gain.processingSetup.value)
        gain.activate(true)
        assertEquals(Outcome.REJECTED, gain.configure(setup))
        assertEquals(Outcome.INVALID_INPUT, gain.process(Block(1)))
        gain.startProcessing()
        assertEquals(Outcome.INVALID_INPUT, gain.process(Block(257)))
        assertEquals(Outcome.REJECTED, gain.terminate())
        gain.stopProcessing()
        gain.deactivate()
        assertEquals(Outcome.SUCCESS, gain.terminate())
        assertNull(gain.processingSetup.value)
        assertFalse(gain.inputActive.value)
    }

    @Test
    fun processesInPlaceAndKeepsInstancesIndependent() {
        val first = running()
        val second = running()
        val block = Block(2, 0.5, inPlace = true)
        block.input[0][0] = 0.8f
        block.input[1][0] = -0.4f
        assertEquals(Outcome.SUCCESS, first.process(block))
        assertEquals(0.4f, block.output[0][0])
        assertEquals(-0.2f, block.output[1][0])
        val other = Block(1)
        other.input[0][0] = 0.8f
        second.process(other)
        assertEquals(0.8f, other.output[0][0])
    }

    @Test
    fun parameterFlushAndStateRoundTripWorkWithoutAudio() {
        val first = running()
        assertEquals(Outcome.SUCCESS, first.process(Block(0, 0.25)))
        val saved = Bytes()
        assertEquals(Outcome.SUCCESS, first.saveState(saved))
        assertEquals(12, saved.bytes.size)
        val second = running()
        assertEquals(Outcome.SUCCESS, second.loadState(saved))
        val block = Block(1)
        block.input[0][0] = 1f
        second.process(block)
        assertEquals(0.25f, block.output[0][0])
        saved.bytes[0] = 99
        assertEquals(Outcome.REJECTED, second.loadState(saved))
        second.process(block)
        assertEquals(0.25f, block.output[0][0])
    }

    @Test
    fun processesRampPerFrameAndKeepsSilenceFlagsForTheWholeBlock() {
        val gain = running()
        val block = Block(4, points = listOf(0 to 0.0, 3 to 1.0))
        block.input.forEach { it.fill(1f) }
        assertEquals(Outcome.SUCCESS, gain.process(block))
        for (frame in 0..3) assertEquals(frame / 3f, block.output[0][frame], 1e-6f)
        assertFalse(block.silent[0])
        val fade = Block(4, points = listOf(0 to 1.0, 3 to 0.0))
        fade.input.forEach { it.fill(1f) }
        gain.process(fade)
        assertFalse(fade.silent[0])
        val next = Block(1)
        next.input.forEach { it.fill(1f) }
        gain.process(next)
        assertEquals(0f, next.output[0][0])
        assertTrue(next.silent[0])
    }

    @Test
    fun inactiveInputProducesSilenceWithoutResettingGain() {
        val gain = running()
        gain.process(Block(0, 0.5))
        gain.stopProcessing()
        gain.deactivateInputBus()
        gain.startProcessing()
        val block = Block(1)
        block.output[0][0] = 9f
        assertEquals(Outcome.SUCCESS, gain.process(block))
        assertEquals(0f, block.output[0][0])
        assertTrue(block.silent[0])
        gain.stopProcessing()
        gain.activeInputBus()
        gain.startProcessing()
        block.input[0][0] = 1f
        gain.process(block)
        assertEquals(0.5f, block.output[0][0])
    }

    @Test
    fun zeroGainSilencesNonFiniteInputOnBothChannels() {
        val gain = running()
        val block = Block(2, 0.0, inPlace = true)
        block.input[0].fill(Float.NaN)
        block.input[1].fill(Float.POSITIVE_INFINITY)
        assertEquals(Outcome.SUCCESS, gain.process(block))
        assertContentEquals(floatArrayOf(0f, 0f), block.output[0])
        assertContentEquals(floatArrayOf(0f, 0f), block.output[1])
        assertTrue(block.silent.all { it })
    }

    private class Bytes : StateReader, StateWriter {
        var bytes = ByteArray(0)
        override fun writeExactly(source: ByteArray): Boolean { bytes = source.copyOf(); return true }
        override fun readExactly(destination: ByteArray): Boolean {
            if (bytes.size != destination.size) return false
            bytes.copyInto(destination)
            return true
        }
    }

    private class Block(override val frames: Int, gain: Double? = null, inPlace: Boolean = false,
        points: List<Pair<Int, Double>> = if (gain == null) emptyList() else listOf(0 to gain),
    ) : AudioBlock {
        val input = Array(2) { FloatArray(frames) }
        val output = if (inPlace) input else Array(2) { FloatArray(frames) }
        val silent = BooleanArray(2)
        override val format = SampleFormat.FLOAT32
        override val parameters = object : ParameterChanges {
            override val count = if (points.isEmpty()) 0 else 1
            override fun id(queue: Int) = GainParameters.GAIN
            override fun pointCount(queue: Int) = points.size
            override fun readPoint(queue: Int, point: Int, destination: ParameterPoint): Boolean {
                destination.frame = points[point].first
                destination.value = points[point].second
                return true
            }
        }
        override fun hasInput(channels: Int) = channels == 2
        override fun hasOutput(channels: Int) = channels == 2
        override fun inputIsSilent(channel: Int) = false
        override fun read(channel: Int, frame: Int) = input[channel][frame]
        override fun write(channel: Int, frame: Int, value: Float) { output[channel][frame] = value }
        override fun setOutputSilent(channel: Int, silent: Boolean) { this.silent[channel] = silent }
    }
}
