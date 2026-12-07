package vst.adapter

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collect
import vst.component.ProcessingCharacteristics
import vst.sdk.IComponentHandler
import vst.sdk.IEditController
import vst.sdk.VstResult

/**
 * Adds host notifications to an existing controller. Construct and call control methods on host UI.
 * The supplied scope owns observation; terminate cancels only this adapter's observer.
 * The source must mirror the associated processor (a local StateFlow is sufficient in-process).
 */
public class VSTControllerAdapter(
    private val controller: IEditController,
    private val characteristics: StateFlow<ProcessingCharacteristics>,
    scope: CoroutineScope,
    private val hostUi: HostUiContext,
) : IEditController by controller {
    private var handler: IComponentHandler? = null
    private var reportedLatency: UInt = characteristics.value.latencyFrames
    private var terminated: Boolean = false
    private val observer: Job

    init {
        check(hostUi.isUiThread()) { "Create the controller adapter on the host UI thread" }
        observer = scope.launch(hostUi.dispatcher, start = CoroutineStart.LAZY) {
            characteristics.collect { flushPendingNotifications() }
        }
        observer.start()
    }

    override fun setComponentHandler(handler: IComponentHandler?): VstResult {
        checkUiThread()
        if (terminated) return VstResult.NOT_INITIALIZED
        val result = controller.setComponentHandler(handler)
        if (result == VstResult.OK) {
            this.handler = handler
            // Handler installation succeeded even if the optional restart request fails.
            flushPendingNotifications()
        }
        return result
    }

    /**
     * Retries the latest pending latency notification on host UI; failures remain pending.
     * Call after reconnect or from a UI retry/timer callback. No busy retry is scheduled.
     * OK acknowledges delivery only, not completion of host reconfiguration.
     */
    public fun flushPendingNotifications(): VstResult {
        checkUiThread()
        if (terminated || !observerIsActive()) return VstResult.NOT_INITIALIZED
        val latency = characteristics.value.latencyFrames
        if (latency == reportedLatency) return VstResult.OK
        val target = handler ?: return VstResult.NOT_INITIALIZED
        val result = target.restartComponent(LATENCY_CHANGED)
        if (result == VstResult.OK && handler === target && !terminated) reportedLatency = latency
        return result
    }

    override fun terminate(): VstResult {
        checkUiThread()
        if (terminated) return VstResult.NOT_INITIALIZED
        val result = controller.terminate()
        if (result == VstResult.OK) {
            terminated = true
            handler = null
            observer.cancel()
        }
        return result
    }

    private fun checkUiThread(): Unit {
        check(hostUi.isUiThread()) { "Host callbacks require the host UI thread" }
    }

    private fun observerIsActive(): Boolean = observer.isActive

    private companion object {
        // Steinberg::Vst::kLatencyChanged. VST3 has no corresponding tail-change restart flag.
        const val LATENCY_CHANGED: Int = 1 shl 3
    }
}
