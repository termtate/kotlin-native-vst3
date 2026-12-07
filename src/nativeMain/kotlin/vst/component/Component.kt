package vst.component

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Coordinates domain capabilities and per-instance state without depending on a host SDK. */
public abstract class Component(
    configuration: Configuration,
    public val busConfiguration: AudioBusConfiguration = AudioBusConfiguration.fixedPair(configuration.inputChannels, configuration.outputChannels),
) : Configuration by configuration, ComponentLifecycle, Processor, StatePersistence {
    private val lifecycleState = MutableStateFlow(LifecycleState.CREATED)
    final override val state: StateFlow<LifecycleState> = lifecycleState.asStateFlow()
    private val processValidator = ProcessValidator()
    public var audioBuses: AudioBusState = AudioBusState(
        busConfiguration.defaultLayouts.inputs.map { AudioBusStatus(it, false) },
        busConfiguration.defaultLayouts.outputs.map { AudioBusStatus(it, false) },
    )
        private set
    final override val inputChannels: Int get() = audioBuses.inputs.firstOrNull()?.layout?.channelCount ?: 0
    final override val outputChannels: Int get() = audioBuses.outputs.firstOrNull()?.layout?.channelCount ?: 0
    private var processContext = ProcessContext(outputChannels).also { it.prepareBuses(audioBuses) }
    private val mutableProcessingSetup = MutableStateFlow<ProcessingSetup?>(null)
    /** The last accepted setup; null before configuration and after termination. */
    public val processingSetup: StateFlow<ProcessingSetup?> = mutableProcessingSetup.asStateFlow()
    private val mutableInputActive = MutableStateFlow(false)
    public val inputActive: StateFlow<Boolean> = mutableInputActive.asStateFlow()
    private val mutableOutputActive = MutableStateFlow(false)
    public val outputActive: StateFlow<Boolean> = mutableOutputActive.asStateFlow()

    /**
     * Publish metadata matching the prepared DSP configuration. update lambdas must be side-effect free.
     * Publication does not switch DSP resources or wait for host compensation; StateFlow is not realtime-safe.
     */
    protected val mutableCharacteristics: MutableStateFlow<ProcessingCharacteristics> =
        MutableStateFlow(ProcessingCharacteristics())
    /** Latest reported characteristics; observation does not notify or synchronize the host. */
    public val characteristics: StateFlow<ProcessingCharacteristics> = mutableCharacteristics.asStateFlow()
    public val latencyFrames: UInt get() = characteristics.value.latencyFrames
    public val tailFrames: UInt get() = characteristics.value.tailFrames

    final override fun initialize(): Outcome {
        if (state.value != LifecycleState.CREATED) return Outcome.REJECTED
        onInitialize()
        lifecycleState.value = LifecycleState.INITIALIZED
        return Outcome.SUCCESS
    }

    final override fun activate(configured: Boolean): Outcome {
        if (state.value == LifecycleState.CREATED) return Outcome.NOT_INITIALIZED
        if (!configured || processingSetup.value == null || state.value == LifecycleState.PROCESSING) return Outcome.REJECTED
        if (state.value == LifecycleState.ACTIVE) return Outcome.SUCCESS
        onActivate()
        lifecycleState.value = LifecycleState.ACTIVE
        return Outcome.SUCCESS
    }

    final override fun deactivate(): Outcome {
        if (state.value == LifecycleState.CREATED) return Outcome.NOT_INITIALIZED
        if (state.value == LifecycleState.PROCESSING) return Outcome.REJECTED
        if (state.value == LifecycleState.INITIALIZED) return Outcome.SUCCESS
        onDeactivate()
        lifecycleState.value = LifecycleState.INITIALIZED
        return Outcome.SUCCESS
    }

    final override fun startProcessing(): Outcome {
        if (state.value != LifecycleState.ACTIVE && state.value != LifecycleState.PROCESSING) return Outcome.REJECTED
        if (state.value == LifecycleState.PROCESSING) return Outcome.SUCCESS
        onStartProcessing()
        lifecycleState.value = LifecycleState.PROCESSING
        return Outcome.SUCCESS
    }

    final override fun stopProcessing(): Outcome {
        if (state.value != LifecycleState.ACTIVE && state.value != LifecycleState.PROCESSING) return Outcome.REJECTED
        if (state.value == LifecycleState.ACTIVE) return Outcome.SUCCESS
        onStopProcessing()
        lifecycleState.value = LifecycleState.ACTIVE
        return Outcome.SUCCESS
    }

    /** Successful termination clears setup and bus activation, not affect parameter values. */
    final override fun terminate(): Outcome {
        if (state.value == LifecycleState.ACTIVE || state.value == LifecycleState.PROCESSING) return Outcome.REJECTED
        if (state.value != LifecycleState.CREATED) onTerminate()
        lifecycleState.value = LifecycleState.CREATED
        mutableProcessingSetup.value = null
        audioBuses = AudioBusState(audioBuses.inputs.map { it.copy(active = false) }, audioBuses.outputs.map { it.copy(active = false) })
        mutableInputActive.value = false
        mutableOutputActive.value = false
        return Outcome.SUCCESS
    }

    /** Hooks run before state is committed. Normal completion is mapped to SUCCESS. */
    protected open fun onInitialize(): Unit = Unit
    protected open fun onActivate(): Unit = Unit
    protected open fun onDeactivate(): Unit = Unit

    /** May run on the audio thread; avoid allocation and blocking. */
    protected open fun onStartProcessing(): Unit = Unit
    protected open fun onStopProcessing(): Unit = Unit
    protected open fun onTerminate(): Unit = Unit

    public fun configure(setup: ProcessingSetup): Outcome {
        if (state.value == LifecycleState.CREATED) return Outcome.NOT_INITIALIZED
        if (state.value != LifecycleState.INITIALIZED) return Outcome.REJECTED
        if (!setup.sampleRate.isFinite() || setup.sampleRate <= 0 || setup.maxFrames <= 0)
            return Outcome.INVALID_INPUT
        if (!accepts(setup)) return Outcome.REJECTED
        onConfigure(setup)
        mutableProcessingSetup.value = setup
        return Outcome.SUCCESS
    }

    /** Prepare before committing setup; an exception must leave previous resources usable. */
    protected open fun onConfigure(setup: ProcessingSetup): Unit = Unit

    /** Accept the complete request or leave all bus state unchanged. Never negotiate while active. */
    public fun setBusLayouts(layouts: AudioBusLayouts): Outcome {
        if (state.value == LifecycleState.CREATED) return Outcome.NOT_INITIALIZED
        if (state.value != LifecycleState.INITIALIZED) return Outcome.REJECTED
        if (layouts.inputs.size != audioBuses.inputs.size || layouts.outputs.size != audioBuses.outputs.size)
            return Outcome.INVALID_INPUT
        if (!busConfiguration.accepts(layouts)) return Outcome.REJECTED
        if (layouts.inputs == audioBuses.inputs.map { it.layout } && layouts.outputs == audioBuses.outputs.map { it.layout })
            return Outcome.SUCCESS
        val next = AudioBusState(
            layouts.inputs.mapIndexed { index, layout -> AudioBusStatus(layout, audioBuses.inputs[index].active) },
            layouts.outputs.mapIndexed { index, layout -> AudioBusStatus(layout, audioBuses.outputs[index].active) },
        )
        val nextContext = ProcessContext(next.outputs.firstOrNull()?.layout?.channelCount ?: 0).also { it.prepareBuses(next) }
        onBusLayoutsChanging(layouts)
        audioBuses = next
        processContext = nextContext
        return Outcome.SUCCESS
    }

    /** Off-thread preparation before commit. On failure retain resources for the previous layout. */
    protected open fun onBusLayoutsChanging(layouts: AudioBusLayouts): Unit = Unit

    public fun activateAudioBus(direction: AudioBusDirection, index: Int, active: Boolean): Outcome {
        if (state.value == LifecycleState.PROCESSING) return Outcome.REJECTED
        val buses = if (direction == AudioBusDirection.INPUT) audioBuses.inputs else audioBuses.outputs
        if (index !in buses.indices) return Outcome.INVALID_INPUT
        val updated = buses.mapIndexed { i, bus -> if (i == index) bus.copy(active = active) else bus }
        audioBuses = if (direction == AudioBusDirection.INPUT) AudioBusState(updated, audioBuses.outputs)
            else AudioBusState(audioBuses.inputs, updated)
        mutableInputActive.value = audioBuses.inputs.firstOrNull()?.active ?: false
        mutableOutputActive.value = audioBuses.outputs.firstOrNull()?.active ?: false
        return Outcome.SUCCESS
    }
    public fun activeInputBus(): Outcome = activateAudioBus(AudioBusDirection.INPUT, 0, true)
    public fun deactivateInputBus(): Outcome = activateAudioBus(AudioBusDirection.INPUT, 0, false)
    public fun activeOutputBus(): Outcome = activateAudioBus(AudioBusDirection.OUTPUT, 0, true)
    public fun deactivateOutputBus(): Outcome = activateAudioBus(AudioBusDirection.OUTPUT, 0, false)

    final override fun process(block: AudioBlock): Outcome {
        if (state.value == LifecycleState.CREATED) return Outcome.NOT_INITIALIZED
        val setup = processingSetup.value
        if (block.frames < 0 || (block.frames > 0 &&
            (state.value != LifecycleState.PROCESSING || setup == null || block.frames > setup.maxFrames)))
            return Outcome.INVALID_INPUT
        val validation = processValidator.validate(block, setup, audioBuses)
        if (validation != Outcome.SUCCESS) return validation
        processContext.bind(block, audioBuses)
        return try {
            if (validateProcessing(processContext) == ProcessingValidation.REJECTED) Outcome.REJECTED
            else {
                processBlock(processContext)
                Outcome.SUCCESS
            }
        } finally {
            processContext.clear()
        }
    }

    /** Optional preflight; do not mutate parameters, DSP state or output here. */
    protected open fun validateProcessing(context: ProcessContext): ProcessingValidation = ProcessingValidation.ACCEPTED

    /** Receives validated data; automation and silence policy remain effect responsibilities. */
    protected abstract fun processBlock(context: ProcessContext)
}
