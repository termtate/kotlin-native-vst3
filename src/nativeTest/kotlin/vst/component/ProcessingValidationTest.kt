package vst.component

import kotlin.test.*
import vst.gain.GainComponent

class ProcessingValidationTest {
    private val setup = ProcessingSetup(48000.0, 64, SampleFormat.FLOAT32, ProcessingMode.REALTIME)

    private fun <T : Component> start(component: T): T = component.also {
        assertEquals(Outcome.SUCCESS, it.initialize())
        assertEquals(Outcome.SUCCESS, it.configure(setup))
        it.activeInputBus()
        it.activeOutputBus()
        it.activate(true)
        it.startProcessing()
    }

    @Test
    fun invalidBuffersAndFormatsDoNotEnterDspOrWriteOutput() {
        val effect = start(Probe())
        for (block in listOf(Block(validInput = false), Block(validOutput = false), Block(format = SampleFormat.FLOAT64))) {
            assertNotEquals(Outcome.SUCCESS, effect.process(block))
            assertEquals(0, effect.calls)
            assertEquals(0, block.writes)
        }
    }

    @Test
    fun validatesEveryPointBeforeApplyingAnyGainChange() {
        val gain = start(GainComponent())
        val badPoints = listOf(
            listOf(0 to Double.NaN, 1 to 0.5),
            listOf(0 to 0.5, 1 to 2.0),
            listOf(-1 to 0.5), listOf(2 to 0.5),
            listOf(1 to 0.5, 0 to 0.25),
        )
        for (points in badPoints) {
            val block = Block(points = points)
            assertEquals(Outcome.INVALID_INPUT, gain.process(block))
            assertEquals(0, block.writes)
        }
        val valid = Block()
        assertEquals(Outcome.SUCCESS, gain.process(valid))
        assertEquals(1f, valid.lastOutput) // Rejected calls did not partially update gain.
    }

    @Test
    fun unreadablePointsRejectCallBeforeDsp() {
        val effect = start(Probe())
        assertEquals(Outcome.REJECTED, effect.process(Block(points = listOf(0 to 0.5), readable = false)))
        assertEquals(0, effect.calls)
    }

    @Test
    fun zeroFramesDoNotRequireAudioBuffersButStillValidateParameters() {
        val effect = Probe()
        effect.initialize()
        assertEquals(Outcome.SUCCESS, effect.process(Block(frames = 0, validInput = false, validOutput = false, points = listOf(0 to 0.5))))
        assertEquals(1, effect.calls)
        assertFalse(effect.hadInput)
        assertFalse(effect.hadOutput)
        assertEquals(Outcome.INVALID_INPUT, effect.process(Block(frames = 0, points = listOf(1 to 0.5))))
        assertEquals(1, effect.calls)
    }

    @Test
    fun customPreflightRejectsWithoutDspAndBorrowedViewExpires() {
        val effect = start(Probe())
        effect.reject = true
        assertEquals(Outcome.REJECTED, effect.process(Block()))
        assertEquals(0, effect.calls)
        effect.reject = false
        assertEquals(Outcome.SUCCESS, effect.process(Block()))
        assertEquals(1, effect.calls)
        assertFailsWith<IllegalStateException> { effect.retained!!.frames }
    }

    @Test
    fun unitHooksCommitOnlyAfterSuccessAndSupportCustomLimits() {
        val effect = Probe()
        effect.failInitialize = true
        assertFailsWith<IllegalStateException> { effect.initialize() }
        assertEquals(LifecycleState.CREATED, effect.state.value)
        effect.failInitialize = false
        assertEquals(Outcome.SUCCESS, effect.initialize())
        assertEquals(Outcome.REJECTED, effect.configure(setup.copy(sampleRate = 96000.0)))
        assertEquals(0, effect.configurations)
        assertEquals(Outcome.SUCCESS, effect.configure(setup))
        effect.failConfigure = true
        assertFailsWith<IllegalStateException> { effect.configure(setup.copy(maxFrames = 32)) }
        assertEquals(setup, effect.processingSetup.value)
        assertEquals(Outcome.SUCCESS, effect.terminate())
        assertEquals(1, effect.terminations)
    }

    @Test
    fun invalidSetupIsRejectedBeforeCapabilityChecksAndCanBeRetried() {
        var checks = 0
        val configuration = object : Configuration by FixedStereoFloat32Configuration {
            override fun accepts(setup: ProcessingSetup): Boolean { checks++; return true }
        }
        val effect = Probe(configuration)
        effect.initialize()
        val invalid = listOf(
            setup.copy(sampleRate = Double.NaN),
            setup.copy(sampleRate = Double.POSITIVE_INFINITY),
            setup.copy(sampleRate = Double.NEGATIVE_INFINITY),
            setup.copy(sampleRate = 0.0), setup.copy(sampleRate = -1.0),
            setup.copy(maxFrames = 0), setup.copy(maxFrames = -1),
        )
        for (candidate in invalid) assertEquals(Outcome.INVALID_INPUT, effect.configure(candidate))
        assertEquals(0, checks)
        assertEquals(0, effect.configurations)
        assertNull(effect.processingSetup.value)
        assertEquals(Outcome.SUCCESS, effect.configure(setup))
        for (candidate in invalid) assertEquals(Outcome.INVALID_INPUT, effect.configure(candidate))
        assertEquals(1, checks)
        assertEquals(1, effect.configurations)
        assertEquals(setup, effect.processingSetup.value)
        assertEquals(Outcome.SUCCESS, effect.activate(true))
        assertEquals(Outcome.SUCCESS, effect.startProcessing())
        assertEquals(Outcome.SUCCESS, effect.process(Block()))
    }

    @Test
    fun unsupportedSetupPreservesAcceptedSetupWithoutPreparingResources() {
        val effect = Probe()
        effect.initialize()
        assertEquals(Outcome.SUCCESS, effect.configure(setup))
        assertEquals(Outcome.REJECTED, effect.configure(setup.copy(format = SampleFormat.FLOAT64)))
        assertEquals(Outcome.REJECTED, effect.configure(setup.copy(sampleRate = 96000.0)))
        assertEquals(setup, effect.processingSetup.value)
        assertEquals(1, effect.configurations)
        assertEquals(Outcome.SUCCESS, effect.configure(setup.copy(maxFrames = 32)))
        assertEquals(2, effect.configurations)
    }

    @Test
    fun inactiveBusesDoNotPreventStateOnlyProcessing() {
        val effect = start(Probe())
        effect.stopProcessing()
        effect.deactivateInputBus()
        effect.deactivateOutputBus()
        effect.startProcessing()
        assertEquals(Outcome.SUCCESS, effect.process(Block(validInput = false, validOutput = false)))
        assertEquals(1, effect.calls)
        assertFalse(effect.hadInput)
        assertFalse(effect.hadOutput)
    }

    private object LimitedConfiguration : Configuration by FixedStereoFloat32Configuration {
        override fun accepts(setup: ProcessingSetup) =
            FixedStereoFloat32Configuration.accepts(setup) && setup.sampleRate <= 48000.0
    }

    private class Probe(configuration: Configuration = LimitedConfiguration) : Component(configuration) {
        var calls = 0
        var configurations = 0
        var terminations = 0
        var reject = false
        var failInitialize = false
        var failConfigure = false
        var hadInput = false
        var hadOutput = false
        var retained: ProcessContext? = null
        override fun onInitialize() { check(!failInitialize) }
        override fun onConfigure(setup: ProcessingSetup) { check(!failConfigure); configurations++ }
        override fun onTerminate() { terminations++ }
        override fun validateProcessing(context: ProcessContext) =
            if (reject) ProcessingValidation.REJECTED else ProcessingValidation.ACCEPTED
        override fun processBlock(context: ProcessContext) {
            calls++
            hadInput = context.hasAudioInput
            hadOutput = context.hasAudioOutput
            retained = context // Deliberate misuse, tested after the call.
        }
        override fun saveState(writer: StateWriter) = Outcome.SUCCESS
        override fun loadState(reader: StateReader) = Outcome.SUCCESS
    }

    private class Block(
        override val frames: Int = 2,
        override val format: SampleFormat = SampleFormat.FLOAT32,
        private val validInput: Boolean = true,
        private val validOutput: Boolean = true,
        points: List<Pair<Int, Double>> = emptyList(),
        readable: Boolean = true,
    ) : AudioBlock {
        var writes = 0
        var lastOutput = 0f
        override val parameters = object : ParameterChanges {
            override val count = if (points.isEmpty()) 0 else 1
            override fun id(queue: Int) = 100u
            override fun pointCount(queue: Int) = points.size
            override fun readPoint(queue: Int, point: Int, destination: ParameterPoint): Boolean {
                if (!readable) return false
                destination.frame = points[point].first
                destination.value = points[point].second
                return true
            }
        }
        override fun hasInput(channels: Int) = validInput
        override fun hasOutput(channels: Int) = validOutput
        override fun inputIsSilent(channel: Int) = false
        override fun read(channel: Int, frame: Int) = 1f
        override fun write(channel: Int, frame: Int, value: Float) { writes++; lastOutput = value }
        override fun setOutputSilent(channel: Int, silent: Boolean) = Unit
    }
}
