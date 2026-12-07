package vst.parameter

import kotlin.test.*
import vst.component.*

class ParameterAutomationGroupTest {
    private fun store() = ProcessingParameterStore(ParameterSchema((1u..2u).map {
        ParameterDefinition(it, "P$it", LinearParameterMapping(), defaultNormalizedValue = 0.2)
    }))
    @Test fun retainsAllAutomationEvenWithoutQueriesAndReleasesQueues() {
        val store = store()
        val group = ParameterAutomationGroup(store).also { it.install(it.prepare(4)) }
        val fixture = Fixture()
        group.begin(fixture.context)
        assertEquals(0.3, group.views[0].normalizedAt(0), 1e-12)
        assertEquals(0.2, store.values[0])
        group.complete()
        group.release()
        assertEquals(0.6, store.values[0])
        assertEquals(0.8, store.values[1])
        assertFailsWith<IllegalStateException> { group.views[0].normalizedAt(0) }
    }
    @Test fun failedFinalReadPublishesNoPartialBatchAndFailedBindReleasesCursors() {
        val store = store()
        val group = ParameterAutomationGroup(store).also { it.install(it.prepare(4)) }
        val fixture = Fixture()
        group.begin(fixture.context)
        fixture.failQueue = 1
        assertFailsWith<IllegalStateException> { group.complete() }
        group.release()
        assertContentEquals(doubleArrayOf(0.2, 0.2), store.values)
        assertFailsWith<IllegalStateException> { group.begin(fixture.context) }
        assertFailsWith<IllegalStateException> { group.views[0].normalizedAt(0) }
        fixture.failQueue = -1
        group.begin(fixture.context)
        group.complete()
        group.release()
        assertContentEquals(doubleArrayOf(0.6, 0.8), store.values)
    }
    @Test fun zeroFrameFlushCommitsAndEmptySchemaWorks() {
        val store = store()
        val group = ParameterAutomationGroup(store).also { it.install(it.prepare(4)) }
        val fixture = Fixture(0)
        group.begin(fixture.context)
        group.complete()
        group.release()
        assertContentEquals(doubleArrayOf(0.6, 0.8), store.values)
        val empty = ParameterAutomationGroup(ProcessingParameterStore(ParameterSchema(emptyList())))
        empty.begin(fixture.context)
        empty.complete()
        empty.release()
    }

    private class Fixture(override val frames: Int = 4) : AudioBlock, ParameterChanges {
        var failQueue = -1
        val context = ProcessContext().also { it.bind(this, false, false) }
        override val format = SampleFormat.FLOAT32
        override val parameters: ParameterChanges get() = this
        override val count = 2
        override fun id(queue: Int) = (queue + 1).toUInt()
        override fun pointCount(queue: Int) = 1
        override fun readPoint(queue: Int, point: Int, destination: ParameterPoint): Boolean {
            if (queue == failQueue) return false
            destination.frame = if (frames == 0) 0 else frames - 1
            destination.value = if (queue == 0) 0.6 else 0.8
            return true
        }
        override fun hasInput(channels: Int) = false
        override fun hasOutput(channels: Int) = false
        override fun inputIsSilent(channel: Int) = error("No audio")
        override fun read(channel: Int, frame: Int): Float = error("No audio")
        override fun write(channel: Int, frame: Int, value: Float) = error("No audio")
        override fun setOutputSilent(channel: Int, silent: Boolean) = error("No audio")
    }
}
