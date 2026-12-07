@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package vst.adapter

import kotlinx.cinterop.COpaquePointer
import vst.component.*
import vst.sdk.*

/** VST3 mapping for declared audio buses and negotiated layouts (float32 processing); C++ ABI bridging remains a separate concern. */
public class VSTComponentAdapter(
    private val component: Component,
    private val controllerId: ClassId,
) : IComponent, IAudioProcessor {
    init {
        require(component.sampleFormat == SampleFormat.FLOAT32) { "The audio bridge currently supports Float32 only" }
    }
    private val block = VSTProcessBlock()
    override fun initialize(context: COpaquePointer?): VstResult = component.initialize().toVst()
    override fun terminate(): VstResult = component.terminate().toVst()
    override fun getControllerClassId(classId: Out<ClassId?>): VstResult { classId.value = controllerId; return VstResult.OK }
    override fun setIoMode(mode: IoMode): VstResult = VstResult.OK
    private fun definitions(direction: BusDirection): List<AudioBusDefinition> =
        if (direction == BusDirection.INPUT) component.busConfiguration.inputs else component.busConfiguration.outputs
    private fun statuses(direction: BusDirection): List<AudioBusStatus> =
        if (direction == BusDirection.INPUT) component.audioBuses.inputs else component.audioBuses.outputs
    override fun getBusCount(type: MediaType, direction: BusDirection): Int =
        if (type == MediaType.AUDIO) definitions(direction).size else 0
    override fun getBusInfo(type: MediaType, direction: BusDirection, index: Int, info: Out<BusInfo?>): VstResult {
        if (type != MediaType.AUDIO || index !in definitions(direction).indices) return VstResult.INVALID_ARGUMENT
        val definition = definitions(direction)[index]
        info.value = BusInfo(type, direction, statuses(direction)[index].layout.channelCount, definition.name,
            if (definition.role == AudioBusRole.MAIN) BusType.MAIN else BusType.AUX,
            if (definition.defaultActive) 1u else 0u)
        return VstResult.OK
    }
    // No event/audio relationship or internal DSP routing is inferred from bus indices.
    override fun getRoutingInfo(input: RoutingInfo, output: Out<RoutingInfo?>): VstResult = VstResult.NOT_IMPLEMENTED
    override fun activateBus(type: MediaType, direction: BusDirection, index: Int, state: Boolean): VstResult {
        if (type != MediaType.AUDIO || index !in definitions(direction).indices) return VstResult.INVALID_ARGUMENT
        return component.activateAudioBus(
            if (direction == BusDirection.INPUT) AudioBusDirection.INPUT else AudioBusDirection.OUTPUT,
            index, state).toVst()
    }
    override fun setActive(state: Boolean): VstResult =
        (if (state) component.activate(component.processingSetup.value != null) else component.deactivate()).toVst()
    override fun setProcessing(state: Boolean): VstResult =
        (if (state) component.startProcessing() else component.stopProcessing()).toVst()
    override fun setBusArrangements(inputs: List<SpeakerArrangement>, outputs: List<SpeakerArrangement>): VstResult =
        component.setBusLayouts(AudioBusLayouts(inputs.map { ChannelLayout(it) }, outputs.map { ChannelLayout(it) })).toVst()
    override fun getBusArrangement(direction: BusDirection, index: Int, arrangement: Out<SpeakerArrangement>): VstResult {
        if (index !in statuses(direction).indices) return VstResult.INVALID_ARGUMENT
        arrangement.value = statuses(direction)[index].layout.speakers
        return VstResult.OK
    }
    override fun canProcessSampleSize(size: SampleSize): VstResult = if (size == SampleSize.FLOAT32) VstResult.OK else VstResult.FALSE
    override fun setupProcessing(setup: ProcessSetup): VstResult = component.configure(ProcessingSetup(
        setup.sampleRate, setup.maxSamplesPerBlock,
        if (setup.symbolicSampleSize == SampleSize.FLOAT32) SampleFormat.FLOAT32 else SampleFormat.FLOAT64,
        when (setup.processMode) {
            ProcessMode.REALTIME -> ProcessingMode.REALTIME
            ProcessMode.PREFETCH -> ProcessingMode.PREFETCH
            ProcessMode.OFFLINE -> ProcessingMode.OFFLINE
        },
    )).toVst()
    override fun getLatencySamples(): UInt = component.latencyFrames
    override fun getTailSamples(): UInt = component.tailFrames
    override fun process(data: ProcessData): VstResult {
        block.bind(data)
        return try { component.process(block).toVst() } finally { block.clear() }
    }
    override fun getState(state: IBStream): VstResult = component.saveState(VSTStateStream(state)).toVst()
    override fun setState(state: IBStream): VstResult = component.loadState(VSTStateStream(state)).toVst()
}

private fun Outcome.toVst(): VstResult = when (this) {
    Outcome.SUCCESS -> VstResult.OK
    Outcome.REJECTED -> VstResult.FALSE
    Outcome.INVALID_INPUT -> VstResult.INVALID_ARGUMENT
    Outcome.NOT_INITIALIZED -> VstResult.NOT_INITIALIZED
}
