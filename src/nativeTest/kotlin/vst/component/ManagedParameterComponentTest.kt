@file:OptIn(kotlin.native.concurrent.ObsoleteWorkersApi::class, kotlin.concurrent.atomics.ExperimentalAtomicApi::class)
package vst.component

import kotlin.test.*
import kotlin.native.concurrent.Worker
import kotlin.native.concurrent.TransferMode
import kotlin.concurrent.atomics.AtomicInt
import kotlin.time.TimeSource
import kotlin.time.Duration.Companion.seconds
import vst.parameter.*

class ManagedParameterComponentTest {
    @Test fun loadAndSaveBeforeProcessingUsesLatestCompleteRestore() {
        val component = Probe()
        component.loadState(Bytes(80, 90))
        component.loadState(Bytes(30, 40))
        assertEquals(0, component.calls)
        assertEquals(0.3, component.parameterSnapshot().normalizedValue(1u))
        val saved = Bytes()
        assertEquals(Outcome.SUCCESS, component.saveState(saved))
        assertContentEquals(byteArrayOf(30, 40), saved.data)
        assertEquals(Outcome.REJECTED, component.loadState(Bytes(120, 0)))
        component.run(Block())
        assertEquals(0.3, component.observedA)
        assertEquals(0.4, component.observedB)
    }
    @Test fun restoreThenAutomationOnlyOverridesItsOwnParameter() {
        val component = Probe()
        component.loadState(Bytes(80, 90))
        component.run(Block(automation = 0.5))
        assertEquals(0.5, component.observedA)
        assertEquals(0.9, component.observedB)
        assertEquals(0.5, component.parameterSnapshot().normalizedValue(1u))
        component.run(Block())
        assertEquals(0.5, component.observedA) // The same restore is not replayed.
    }
    @Test fun restoreDuringProcessingSurvivesOldBlockPublication() {
        val component = Probe()
        component.duringAudio = {
            assertEquals(Outcome.SUCCESS, component.loadState(Bytes(70, 80)))
            val saved = Bytes()
            component.saveState(saved)
            assertContentEquals(byteArrayOf(70, 80), saved.data)
        }
        component.run(Block(automation = 0.5))
        assertEquals(0.5, component.observedA)
        assertEquals(0.2, component.observedB)
        assertEquals(0.7, component.parameterSnapshot().normalizedValue(1u))
        component.duringAudio = {}
        component.run(Block())
        assertEquals(0.7, component.observedA)
        assertEquals(0.8, component.observedB)
    }
    @Test fun failureReleasesQueuesAndPreservesRestoreWithoutPartialAutomation() {
        val component = Probe()
        component.loadState(Bytes(80, 90))
        component.duringAudio = { error("DSP failure") }
        assertFailsWith<IllegalStateException> { component.run(Block(automation = 0.5)) }
        assertEquals(0.8, component.parameterSnapshot().normalizedValue(1u))
        component.duringAudio = {}
        component.run(Block())
        assertEquals(0.8, component.observedA)
        assertEquals(0.9, component.observedB)
    }
    @Test fun zeroFrameFlushRetainsAutomationWithoutDspQueries() {
        val component = Probe()
        component.loadState(Bytes(80, 90))
        component.run(Block(frames = 0, automation = 0.3))
        assertEquals(0.3, component.parameterSnapshot().normalizedValue(1u))
        assertEquals(0.9, component.parameterSnapshot().normalizedValue(2u))
    }
    @Test fun invalidProcessingDoesNotConsumeRestore() {
        val component = Probe()
        component.loadState(Bytes(80, 90))
        assertEquals(Outcome.INVALID_INPUT, component.process(Block(frames = -1)))
        assertEquals(0.8, component.parameterSnapshot().normalizedValue(1u))
        component.run(Block())
        assertEquals(0.8, component.observedA)
    }
    @Test fun actualConcurrentLoadAndSaveDoNotMutateInFlightDsp() {
        val component = Probe()
        val entered = AtomicInt(0)
        val release = AtomicInt(0)
        component.duringAudio = {
            entered.store(1)
            awaitFlag(release)
        }
        val worker = Worker.start()
        try {
            val future = worker.execute(TransferMode.SAFE, { component }) { it.run(Block()) }
            try {
                awaitFlag(entered)
                assertEquals(Outcome.SUCCESS, component.loadState(Bytes(70, 80)))
                val saved = Bytes()
                component.saveState(saved)
                assertContentEquals(byteArrayOf(70, 80), saved.data)
            } finally { release.store(1) }
            future.result
            assertEquals(0.1, component.observedA)
            assertEquals(0.2, component.observedB)
            assertEquals(0.7, component.parameterSnapshot().normalizedValue(1u))
            component.duringAudio = {}
            component.run(Block())
            assertEquals(0.7, component.observedA)
        } finally { release.store(1); worker.requestTermination().result }
    }

    @Test fun managedViewSupportsMultiplePassesAndReconfigurationKeepsReaderIdentity() {
        val component = Probe()
        component.duringAudio = {
            for (frame in listOf(3, 0, 2, 1, 3, 0)) assertEquals(0.6, component.valueAt(frame))
        }
        component.run(Block(frames = 4, automation = 0.6))
        assertFailsWith<IllegalStateException> { component.valueAt(0) }
        component.stopProcessing()
        component.deactivate()
        val previous = component.processingSetup.value!!
        assertEquals(Outcome.REJECTED, component.configure(previous.copy(maxFrames = Int.MAX_VALUE)))
        assertEquals(previous, component.processingSetup.value)
        component.failConfigure = true
        assertFailsWith<IllegalStateException> { component.configure(previous.copy(maxFrames = 2)) }
        assertEquals(previous, component.processingSetup.value)
        component.failConfigure = false
        assertEquals(Outcome.SUCCESS, component.configure(previous.copy(maxFrames = 8)))
        component.activate(true)
        component.startProcessing()
        component.run(Block(frames = 8))
        assertEquals(0.6, component.observedA)
    }

    private class Probe : ManagedParameterComponent(FixedStereoFloat32Configuration, schema, codec) {
        private val a = parameter(1u)
        private val b = parameter(2u)
        var failConfigure = false
        fun valueAt(frame: Int) = a.normalizedAt(frame)
        override fun onConfigureAudio(setup: ProcessingSetup) { check(!failConfigure) }
        var observedA = -1.0
        var observedB = -1.0
        var calls = 0
        var duringAudio: () -> Unit = {}
        init {
            initialize()
            configure(ProcessingSetup(48000.0, 256, SampleFormat.FLOAT32, ProcessingMode.REALTIME))
            activate(true)
            startProcessing()
        }
        fun run(block: AudioBlock) { check(process(block) == Outcome.SUCCESS) }
        override fun processAudio(context: ProcessContext) {
            calls++
            duringAudio()
            if (context.frames > 0) {
                observedA = a.normalizedAt(0)
                observedB = b.normalizedAt(0)
            }
        }
    }
    private class Bytes(vararg values: Int) : StateReader, StateWriter {
        var data = ByteArray(values.size) { values[it].toByte() }
        override fun readExactly(destination: ByteArray): Boolean {
            if (data.size != destination.size) return false
            data.copyInto(destination)
            return true
        }
        override fun writeExactly(source: ByteArray): Boolean { data = source.copyOf(); return true }
    }
    private class Block(override val frames: Int = 1, val automation: Double? = null) : AudioBlock {
        override val format = SampleFormat.FLOAT32
        override val parameters = object : ParameterChanges {
            override val count = if (automation == null) 0 else 1
            override fun id(queue: Int) = 1u
            override fun pointCount(queue: Int) = 1
            override fun readPoint(queue: Int, point: Int, destination: ParameterPoint): Boolean {
                destination.frame = 0
                destination.value = automation!!
                return true
            }
        }
        override fun hasInput(channels: Int) = false
        override fun hasOutput(channels: Int) = false
        override fun inputIsSilent(channel: Int) = error("No audio")
        override fun read(channel: Int, frame: Int): Float = error("No audio")
        override fun write(channel: Int, frame: Int, value: Float) = error("No audio")
        override fun setOutputSilent(channel: Int, silent: Boolean) = error("No audio")
    }
    companion object {
        private val schema = ParameterSchema(listOf(
            ParameterDefinition(1u, "A", LinearParameterMapping(), defaultNormalizedValue = 0.1),
            ParameterDefinition(2u, "B", LinearParameterMapping(), defaultNormalizedValue = 0.2),
        ))
        private val codec = object : ParameterStateCodec {
            override fun decode(reader: StateReader): ParameterValues? {
                val data = ByteArray(2)
                if (!reader.readExactly(data) || data.any { it.toInt() !in 0..100 }) return null
                return ParameterValues(schema, DoubleArray(2) { data[it] / 100.0 })
            }
            override fun encode(writer: StateWriter, values: ParameterValues): Boolean =
                writer.writeExactly(byteArrayOf((values.normalizedValue(1u) * 100).toInt().toByte(),
                    (values.normalizedValue(2u) * 100).toInt().toByte()))
        }
        private fun awaitFlag(flag: AtomicInt) {
            val start = TimeSource.Monotonic.markNow()
            while (flag.load() == 0) check(start.elapsedNow() < 10.seconds) { "Worker rendezvous timed out" }
        }
    }
}
