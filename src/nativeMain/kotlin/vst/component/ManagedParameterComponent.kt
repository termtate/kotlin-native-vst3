@file:OptIn(kotlin.concurrent.atomics.ExperimentalAtomicApi::class)
package vst.component

import kotlin.concurrent.atomics.AtomicInt
import vst.parameter.*

/** Non-realtime, data-only codec. Return null for malformed/unsupported states. */
public interface ParameterStateCodec {
    public fun decode(reader: StateReader): ParameterValues?
    public fun encode(writer: StateWriter, values: ParameterValues): Boolean
}

/**
 * Fixed parameter-only policy: latest complete restore, then this block's automation.
 * loadState/saveState/parameterSnapshot are serial control operations; processing may overlap them.
 * Controller UI state is separate and must be restored through setComponentState, never DSP snapshots.
 * Use Component directly for custom state/resource switching. No custom restore hooks are provided.
 */
public abstract class ManagedParameterComponent(
    configuration: Configuration,
    public val parameterSchema: ParameterSchema,
    private val stateCodec: ParameterStateCodec,
    buses: AudioBusConfiguration = AudioBusConfiguration.fixedPair(configuration.inputChannels, configuration.outputChannels),
) : Component(configuration, buses) {
    private val store = ProcessingParameterStore(parameterSchema)
    private val exchange = ParameterStateExchange(parameterSchema)
    private val automations = ParameterAutomationGroup(store)
    private val controlBusy = AtomicInt(0)
    private var processing = false
    private var appliedSequence = 0L

    private val audioConfiguration = configuration

    // Bound aggregate reserved curve memory per instance, including parameters currently constant.
    // Reject oversized configurations before allocation; arithmetic is widened before multiplication.
    final override fun accepts(setup: ProcessingSetup): Boolean =
        audioConfiguration.accepts(setup) && setup.maxFrames > 0 &&
            parameterSchema.parameters.size.toLong() * setup.maxFrames <= MAX_CURVE_BYTES / 8

    final override fun onConfigure(setup: ProcessingSetup) {
        val buffers = automations.prepare(setup.maxFrames)
        onConfigureAudio(setup)
        automations.install(buffers)
    }

    /** Prepare plugin DSP resources here. Throwing retains the previous automation capacity. */
    protected open fun onConfigureAudio(setup: ProcessingSetup): Unit = Unit

    /** Bind once during construction. This view is valid only inside processAudio. */
    protected fun parameter(id: ParameterId): ParameterAutomation = automations.views[parameterSchema.slot(id)]

    /** Non-realtime logical snapshot: includes accepted restores even before the next process call. */
    public fun parameterSnapshot(): ParameterValues {
        return withControl {
            exchange.snapshot()
        }
    }

    final override fun loadState(reader: StateReader): Outcome {
        return withControl {
            val values = stateCodec.decode(reader)
            if (values == null || values.schema !== parameterSchema) Outcome.REJECTED
            else { exchange.request(values); Outcome.SUCCESS }
        }
    }

    final override fun saveState(writer: StateWriter): Outcome {
        return withControl {
            if (stateCodec.encode(writer, exchange.snapshot())) Outcome.SUCCESS else Outcome.REJECTED
        }
    }

    private inline fun <T> withControl(block: () -> T): T {
        check(controlBusy.compareAndSet(0, 1)) { "Control operations must be serialized and non-reentrant" }

        return try {
            block()
        } finally {
            controlBusy.store(0)
        }
    }
    final override fun processBlock(context: ProcessContext) {
        check(!processing) { "Processing must be non-reentrant" }
        processing = true
        try {
            val restore = exchange.pending()
            if (restore != null && restore.sequence != appliedSequence) {
                store.restore(restore.values)
                appliedSequence = restore.sequence
            }
            automations.begin(context)
            processAudio(context)
            automations.complete()
        } finally {
            automations.release()
            // On failure the accepted restore survives, but incomplete automation is not committed.
            exchange.publish(store.values, appliedSequence)
            processing = false
        }
    }
    protected abstract fun processAudio(context: ProcessContext)

    private companion object {
        const val MAX_CURVE_BYTES = 64L * 1024 * 1024
    }
}
