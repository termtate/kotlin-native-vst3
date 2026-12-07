@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package vst.adapter

import kotlinx.cinterop.*
import kotlin.test.*
import vst.gain.GainComponent
import vst.gain.GainDefinition
import vst.sdk.*

class VSTComponentAdapterTest {
    @Test
    fun controllerRestoresDisplayWithoutAnyProcessCallAndProcessorCanSaveImmediately() {
        val component = GainComponent()
        val adapter = VSTComponentAdapter(component, GainDefinition.controllerId)
        val controller = vst.gain.GainController()
        adapter.initialize(null)
        controller.initialize(null)
        val bytes = ByteArray(12)
        bytes[0] = 1
        val bits = 0.25.toBits()
        for (index in 0..7) bytes[index + 4] = (bits ushr (index * 8)).toByte()
        val stream = object : IBStream {
            override fun read(buffer: COpaquePointer, numBytes: Int, bytesRead: Out<Int>?): VstResult {
                if (numBytes != bytes.size) return VstResult.FALSE
                val target = buffer.reinterpret<ByteVar>()
                for (index in bytes.indices) target[index] = bytes[index]
                bytesRead?.value = bytes.size
                return VstResult.OK
            }
            override fun write(buffer: COpaquePointer, numBytes: Int, bytesWritten: Out<Int>?): VstResult {
                if (numBytes != bytes.size) return VstResult.FALSE
                val source = buffer.reinterpret<ByteVar>()
                for (index in bytes.indices) assertEquals(bytes[index], source[index])
                bytesWritten?.value = bytes.size
                return VstResult.OK
            }
            override fun seek(position: Long, mode: SeekMode, result: Out<Long>?) = VstResult.NOT_IMPLEMENTED
            override fun tell(position: Out<Long>) = VstResult.NOT_IMPLEMENTED
        }
        assertEquals(VstResult.OK, adapter.setState(stream))
        assertEquals(VstResult.OK, controller.setComponentState(stream))
        assertEquals(0.25, controller.getParamNormalized(GainDefinition.parameterId))
        assertEquals(VstResult.OK, adapter.getState(stream))
    }

    @Test
    fun mapsLifecycleAndProcessesBorrowedNativeBuffers() = memScoped {
        val adapter = VSTComponentAdapter(GainComponent(), GainDefinition.controllerId)
        assertEquals(VstResult.NOT_INITIALIZED, adapter.setActive(true))
        assertEquals(VstResult.OK, adapter.initialize(null))
        assertEquals(VstResult.OK, adapter.setupProcessing(ProcessSetup(ProcessMode.REALTIME, SampleSize.FLOAT32, 16, 48000.0)))
        adapter.activateBus(MediaType.AUDIO, BusDirection.INPUT, 0, true)
        adapter.activateBus(MediaType.AUDIO, BusDirection.OUTPUT, 0, true)
        adapter.setActive(true)
        adapter.setProcessing(true)
        val left = allocArray<FloatVar>(2)
        val right = allocArray<FloatVar>(2)
        left[0] = 0.8f; left[1] = -0.2f
        right[0] = -0.4f; right[1] = 0.6f
        val bus = object : AudioBusBuffers {
            override val numChannels = 2
            override var silenceFlags = 0uL
            override fun channelBuffers32(channel: Int): CPointer<FloatVar>? = if (channel == 0) left else right
            override fun channelBuffers64(channel: Int): CPointer<DoubleVar>? = null
        }
        val queue = object : IParamValueQueue {
            override fun getParameterId() = GainDefinition.parameterId
            override fun getPointCount() = 1
            override fun getPoint(index: Int, sampleOffset: Out<Int>, value: Out<Double>): VstResult {
                sampleOffset.value = 0; value.value = 0.5
                return VstResult.OK
            }
            override fun addPoint(sampleOffset: Int, value: Double, index: Out<Int>) = VstResult.NOT_IMPLEMENTED
        }
        val changes = object : IParameterChanges {
            override fun getParameterCount() = 1
            override fun getParameterData(index: Int): IParamValueQueue? = queue
            override fun addParameterData(id: ParamId, index: Out<Int>): IParamValueQueue? = null
        }
        val data = object : ProcessData {
            override val processMode = ProcessMode.REALTIME
            override val symbolicSampleSize = SampleSize.FLOAT32
            override val numSamples = 2
            override val numInputs = 1
            override val numOutputs = 1
            override fun input(index: Int) = bus
            override fun output(index: Int) = bus
            override val inputParameterChanges: IParameterChanges? = changes
            override val outputParameterChanges: IParameterChanges? = null
            override val inputEvents: COpaquePointer? = null
            override val outputEvents: COpaquePointer? = null
            override val processContext: COpaquePointer? = null
        }
        assertEquals(VstResult.OK, adapter.process(data))
        assertEquals(0.4f, left[0])
        assertEquals(-0.2f, right[0])
        assertEquals(-0.1f, left[1])
        assertEquals(0.3f, right[1])
        adapter.setProcessing(false)
        adapter.setActive(false)
        assertEquals(VstResult.OK, adapter.terminate())
    }
}
