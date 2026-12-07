package vst.component

import kotlin.test.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.collect
import vst.adapter.VSTComponentAdapter
import vst.gain.GainDefinition

class ProcessingCharacteristicsTest {
    @Test
    fun publishesOneSnapshotAndAdapterReadsLatestValues() = runBlocking {
        val effect = Probe()
        val other = Probe()
        val adapter = VSTComponentAdapter(effect, GainDefinition.controllerId)
        val observed = mutableListOf<ProcessingCharacteristics>()
        val observer = launch(start = CoroutineStart.UNDISPATCHED) {
            effect.characteristics.collect { observed.add(it) }
        }
        try {
            assertEquals(listOf(ProcessingCharacteristics()), observed)
            assertEquals(0u, adapter.getLatencySamples())
            assertEquals(0u, adapter.getTailSamples())
            val next = ProcessingCharacteristics(512u, 96000u)
            effect.publish(next)
            yield()
            assertEquals(listOf(ProcessingCharacteristics(), next), observed)
            assertEquals(512u, adapter.getLatencySamples())
            assertEquals(96000u, adapter.getTailSamples())
            effect.publish(next.copy())
            yield()
            assertEquals(2, observed.size)
            assertEquals(ProcessingCharacteristics(), other.characteristics.value)
            effect.publish(next.copy(tailFrames = UInt.MAX_VALUE))
            yield()
            assertEquals(UInt.MAX_VALUE, adapter.getTailSamples())
        } finally {
            observer.cancelAndJoin()
        }
    }

    private class Probe : Component(FixedStereoFloat32Configuration) {
        fun publish(value: ProcessingCharacteristics) { mutableCharacteristics.value = value }
        override fun processBlock(context: ProcessContext) = Unit
        override fun saveState(writer: StateWriter) = Outcome.SUCCESS
        override fun loadState(reader: StateReader) = Outcome.SUCCESS
    }
}
