@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)
package vst.adapter

import kotlinx.cinterop.*
import kotlin.test.*
import vst.component.*
import vst.gain.GainComponent
import vst.gain.GainDefinition
import vst.sdk.*

class AudioBusAdapterTest {
    private val mono = ChannelLayout.MONO
    private val stereo = ChannelLayout.STEREO
    private fun adapter(component: Component) = VSTComponentAdapter(component, GainDefinition.controllerId)
    private val setup = ProcessSetup(ProcessMode.REALTIME, SampleSize.FLOAT32, 16, 48000.0)

    @Test fun gainNegotiatesMatchingLayoutsAndInstancesKeepIndependentState() {
        val first = GainComponent()
        val second = GainComponent()
        val host = adapter(first)
        host.initialize(null)
        second.initialize()
        val info = Out<BusInfo?>(null)
        val arrangement = Out(0uL)
        assertEquals(1, host.getBusCount(MediaType.AUDIO, BusDirection.INPUT))
        assertEquals(0, host.getBusCount(MediaType.EVENT, BusDirection.INPUT))
        for (layout in listOf(mono, stereo, ChannelLayout.SURROUND_5_1, ChannelLayout(ULong.MAX_VALUE))) {
            assertEquals(VstResult.OK, host.setBusArrangements(listOf(layout.speakers), listOf(layout.speakers)))
            assertEquals(VstResult.OK, host.getBusInfo(MediaType.AUDIO, BusDirection.INPUT, 0, info))
            assertEquals(layout.channelCount, info.value!!.channelCount)
            assertEquals(VstResult.OK, host.getBusArrangement(BusDirection.OUTPUT, 0, arrangement))
            assertEquals(layout.speakers, arrangement.value)
            assertEquals(layout.channelCount, first.outputChannels)
        }
        assertEquals(2, second.inputChannels)
        val before = first.audioBuses
        assertEquals(VstResult.FALSE, host.setBusArrangements(listOf(mono.speakers), listOf(stereo.speakers)))
        assertSame(before, first.audioBuses)
        assertEquals(VstResult.FALSE, host.setBusArrangements(listOf(0uL), listOf(0uL)))
        assertEquals(VstResult.INVALID_ARGUMENT, host.setBusArrangements(emptyList(), listOf(stereo.speakers)))
        assertEquals(VstResult.INVALID_ARGUMENT, host.activateBus(MediaType.AUDIO, BusDirection.INPUT, -1, true))
        assertEquals(VstResult.INVALID_ARGUMENT, host.getBusArrangement(BusDirection.OUTPUT, 1, arrangement))
        assertEquals(VstResult.INVALID_ARGUMENT, host.getBusInfo(MediaType.EVENT, BusDirection.INPUT, 0, info))
        assertSame(before, first.audioBuses)
    }

    @Test fun actualGainProcessingUsesNegotiatedMonoAndMultichannelBuffers() = memScoped {
        val gain = GainComponent()
        val host = adapter(gain)
        host.initialize(null)
        host.setupProcessing(setup)
        for (layout in listOf(mono, ChannelLayout.SURROUND_5_1)) {
            assertEquals(VstResult.OK, host.setBusArrangements(listOf(layout.speakers), listOf(layout.speakers)))
            host.activateBus(MediaType.AUDIO, BusDirection.INPUT, 0, true)
            host.activateBus(MediaType.AUDIO, BusDirection.OUTPUT, 0, true)
            assertEquals(VstResult.OK, host.setActive(true))
            assertEquals(VstResult.FALSE, host.setBusArrangements(listOf(stereo.speakers), listOf(stereo.speakers)))
            host.setProcessing(true)
            val buffers = Array(layout.channelCount) { channel -> allocArray<FloatVar>(1).also { it[0] = (channel + 1).toFloat() } }
            val bus = NativeBus(buffers)
            val packet = Packet(listOf(bus), listOf(bus), gain = 0.5)
            assertEquals(VstResult.OK, host.process(packet))
            for (channel in buffers.indices) assertEquals((channel + 1) * 0.5f, buffers[channel][0])
            assertEquals(0uL, bus.silenceFlags)
            host.setProcessing(false)
            host.setActive(false)
        }
    }

    @Test fun sidechainAndAuxiliaryOutputsKeepIndicesAcrossActivationChanges() = memScoped {
        val definition = AudioBusConfiguration(
            listOf(AudioBusDefinition("Main", mono), AudioBusDefinition("Sidechain", mono, AudioBusRole.AUX, false)),
            listOf(AudioBusDefinition("Main", mono), AudioBusDefinition("Monitor", mono, AudioBusRole.AUX, false)),
        )
        val component = object : Probe(definition) {
            override fun processBlock(context: vst.component.ProcessContext) {
                assertEquals(2, context.inputBusCount)
                assertEquals(2, context.outputBusCount)
                val main = context.inputBus(0).read(0, 0)
                val sideBus = context.inputBus(1)
                val side = if (sideBus.channelCount == 0) 0f else sideBus.read(0, 0)
                context.outputBus(0).write(0, 0, main + side)
                val monitor = context.outputBus(1)
                monitor.forEachChannel { monitor.write(it, 0, side); monitor.setSilent(it, side == 0f) }
            }
        }
        val host = adapter(component)
        host.initialize(null)
        val info = Out<BusInfo?>(null)
        host.getBusInfo(MediaType.AUDIO, BusDirection.INPUT, 1, info)
        assertEquals("Sidechain", info.value!!.name)
        assertEquals(BusType.AUX, info.value!!.busType)
        assertEquals(0u, info.value!!.flags)
        assertFalse(component.audioBuses.inputs[0].active) // Default-active is a hint, not activation.
        for (direction in BusDirection.entries) for (index in 0..1)
            assertEquals(VstResult.OK, host.activateBus(MediaType.AUDIO, direction, index, true))
        host.setupProcessing(setup)
        host.setActive(true)
        host.setProcessing(true)
        fun bus(value: Float): NativeBus = NativeBus(arrayOf(allocArray<FloatVar>(1).also { it[0] = value }))
        val main = bus(0.25f)
        val side = bus(0.5f)
        val output = bus(-1f)
        val monitor = bus(-1f)
        assertEquals(VstResult.OK, host.process(Packet(listOf(main, side), listOf(output, monitor))))
        assertEquals(0.75f, output.channelBuffers32(0)!![0])
        assertEquals(0.5f, monitor.channelBuffers32(0)!![0])
        output.channelBuffers32(0)!![0] = -99f
        assertEquals(VstResult.INVALID_ARGUMENT, host.process(Packet(listOf(main), listOf(output, monitor))))
        assertEquals(-99f, output.channelBuffers32(0)!![0]) // Validation rejects before DSP.
        assertEquals(VstResult.FALSE, host.activateBus(MediaType.AUDIO, BusDirection.INPUT, 1, false))
        host.setProcessing(false)
        host.activateBus(MediaType.AUDIO, BusDirection.INPUT, 1, false)
        host.setProcessing(true)
        assertEquals(VstResult.OK, host.process(Packet(listOf(main), listOf(output, monitor))))
        assertEquals(0.25f, output.channelBuffers32(0)!![0])
        assertEquals(0f, monitor.channelBuffers32(0)!![0])
        assertEquals(1uL, monitor.silenceFlags)
        assertEquals(2, host.getBusCount(MediaType.AUDIO, BusDirection.INPUT))
        host.setProcessing(false)
        host.setActive(false)
        host.terminate()
        assertTrue(component.audioBuses.inputs.none { it.active })
        assertTrue(component.audioBuses.outputs.none { it.active })
    }

    @Test fun generatorHasNoInputAndInactiveOutputDoesNotShiftAuxIndex() = memScoped {
        val config = AudioBusConfiguration(emptyList(), listOf(
            AudioBusDefinition("Main", mono), AudioBusDefinition("Aux", mono, AudioBusRole.AUX, false)))
        var retained: ProcessOutputBus? = null
        val component = object : Probe(config) {
            override fun processBlock(context: vst.component.ProcessContext) {
                assertEquals(0, context.inputBusCount)
                assertEquals(0, context.inputChannelCount)
                assertEquals(2, context.outputBusCount)
                assertEquals(0, context.outputBus(0).channelCount)
                context.forEachChannel { error("Main output is inactive") }
                val output = context.outputBus(1)
                retained = output
                output.write(0, 0, 0.75f)
                output.setSilent(0, false)
            }
        }
        val host = adapter(component)
        host.initialize(null)
        assertEquals(0, host.getBusCount(MediaType.AUDIO, BusDirection.INPUT))
        assertEquals(VstResult.OK, host.setBusArrangements(emptyList(), listOf(mono.speakers, mono.speakers)))
        host.activateBus(MediaType.AUDIO, BusDirection.OUTPUT, 1, true)
        host.setupProcessing(setup)
        host.setActive(true)
        host.setProcessing(true)
        val sample = allocArray<FloatVar>(1)
        sample[0] = -1f
        val output = NativeBus(arrayOf(sample))
        assertEquals(VstResult.OK, host.process(Packet(emptyList(), listOf(NativeBus(emptyArray()), output))))
        assertEquals(0.75f, sample[0])
        assertFailsWith<IllegalStateException> { retained!!.write(0, 0, 0f) }
        Unit
    }

    @Test fun fixedAndEnumeratedRulesAreAtomicAndPreparationFailureKeepsOldState() {
        val fixed = Probe(AudioBusConfiguration(listOf(AudioBusDefinition("In", stereo)), listOf(AudioBusDefinition("Out", stereo))))
        fixed.initialize()
        assertEquals(Outcome.REJECTED, fixed.setBusLayouts(AudioBusLayouts(listOf(mono), listOf(mono))))
        val rule = AudioLayoutSupport.combinations(
            AudioBusLayouts(listOf(mono), listOf(mono)), AudioBusLayouts(listOf(stereo), listOf(stereo)))
        val config = AudioBusConfiguration(listOf(AudioBusDefinition("In", stereo)), listOf(AudioBusDefinition("Out", stereo)), rule)
        val component = Probe(config)
        component.initialize()
        component.activeInputBus()
        val old = component.audioBuses
        component.failLayout = true
        assertFailsWith<IllegalStateException> { component.setBusLayouts(AudioBusLayouts(listOf(mono), listOf(mono))) }
        assertSame(old, component.audioBuses)
        component.failLayout = false
        assertEquals(Outcome.SUCCESS, component.setBusLayouts(AudioBusLayouts(listOf(mono), listOf(mono))))
        assertTrue(component.audioBuses.inputs[0].active)
        assertEquals(2, old.inputs[0].layout.channelCount)
        assertEquals(Outcome.REJECTED, component.setBusLayouts(AudioBusLayouts(listOf(mono), listOf(stereo))))
        assertEquals(1, component.outputChannels)
    }

    @Test fun declarationCopiesListsAndRejectsAuxBeforeMain() {
        val definitions = mutableListOf(AudioBusDefinition("Main", stereo))
        val config = AudioBusConfiguration(definitions, definitions)
        definitions.clear()
        assertEquals(1, config.inputs.size)
        assertFailsWith<IllegalArgumentException> {
            AudioBusConfiguration(listOf(AudioBusDefinition("Aux", mono, AudioBusRole.AUX), AudioBusDefinition("Main", stereo)), emptyList())
        }
    }

    private open class Probe(buses: AudioBusConfiguration) : Component(FixedStereoFloat32Configuration, buses) {
        var failLayout = false
        override fun onBusLayoutsChanging(layouts: AudioBusLayouts) { check(!failLayout) }
        override fun processBlock(context: vst.component.ProcessContext) = Unit
        override fun saveState(writer: StateWriter) = Outcome.SUCCESS
        override fun loadState(reader: StateReader) = Outcome.SUCCESS
    }
    private class NativeBus(private val buffers: Array<CPointer<FloatVar>>) : AudioBusBuffers {
        override val numChannels: Int get() = buffers.size
        override var silenceFlags = 0uL
        override fun channelBuffers32(channel: Int): CPointer<FloatVar>? = buffers.getOrNull(channel)
        override fun channelBuffers64(channel: Int): CPointer<DoubleVar>? = null
    }
    private class Packet(val inputs: List<AudioBusBuffers>, val outputs: List<AudioBusBuffers>, gain: Double? = null) : ProcessData {
        override val processMode = ProcessMode.REALTIME
        override val symbolicSampleSize = SampleSize.FLOAT32
        override val numSamples = 1
        override val numInputs: Int get() = inputs.size
        override val numOutputs: Int get() = outputs.size
        override fun input(index: Int) = inputs[index]
        override fun output(index: Int) = outputs[index]
        override val inputParameterChanges: IParameterChanges? = if (gain == null) null else object : IParameterChanges {
            private val queue = object : IParamValueQueue {
                override fun getParameterId() = 100u
                override fun getPointCount() = 1
                override fun getPoint(index: Int, sampleOffset: Out<Int>, value: Out<Double>): VstResult {
                    sampleOffset.value = 0; value.value = gain; return VstResult.OK
                }
                override fun addPoint(sampleOffset: Int, value: Double, index: Out<Int>) = VstResult.NOT_IMPLEMENTED
            }
            override fun getParameterCount() = 1
            override fun getParameterData(index: Int): IParamValueQueue? = queue
            override fun addParameterData(id: ParamId, index: Out<Int>): IParamValueQueue? = null
        }
        override val outputParameterChanges: IParameterChanges? = null
        override val inputEvents: COpaquePointer? = null
        override val outputEvents: COpaquePointer? = null
        override val processContext: COpaquePointer? = null
    }
}
