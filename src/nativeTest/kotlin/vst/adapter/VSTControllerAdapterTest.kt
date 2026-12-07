package vst.adapter

import kotlin.coroutines.CoroutineContext
import kotlin.test.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import vst.component.ProcessingCharacteristics
import vst.gain.GainController
import vst.sdk.*

class VSTControllerAdapterTest {
    @Test
    fun dispatchesCoalescedLatencyChangesAndIgnoresTailAndInitialValues() {
        val fixture = Fixture()
        try {
            fixture.adapter.setComponentHandler(fixture.handler)
            fixture.ui.drain()
            assertEquals(0, fixture.handler.calls)
            fixture.source.value = ProcessingCharacteristics(0u, 100u)
            fixture.ui.drain()
            assertEquals(0, fixture.handler.calls)
            fixture.ui.onUi = false
            fixture.source.value = ProcessingCharacteristics(256u, 100u)
            fixture.source.value = ProcessingCharacteristics(512u, 200u)
            assertEquals(0, fixture.handler.calls)
            fixture.ui.onUi = true
            fixture.ui.drain()
            assertEquals(1, fixture.handler.calls)
            assertEquals(1 shl 3, fixture.handler.lastFlags)
            assertEquals(512u, fixture.handler.lastLatency)
            fixture.ui.onUi = false
            assertFailsWith<IllegalStateException> { fixture.adapter.flushPendingNotifications() }
            fixture.ui.onUi = true
        } finally { fixture.scope.cancel() }
    }

    @Test
    fun retainsDisconnectedAndFailedUpdatesForRetry() {
        val fixture = Fixture()
        try {
            // Change before the collector first runs and before a handler exists.
            fixture.source.value = ProcessingCharacteristics(128u)
            fixture.ui.drain()
            fixture.handler.result = VstResult.FALSE
            assertEquals(VstResult.OK, fixture.adapter.setComponentHandler(fixture.handler))
            assertEquals(1, fixture.handler.calls)
            fixture.handler.result = VstResult.OK
            assertEquals(VstResult.OK, fixture.adapter.flushPendingNotifications())
            assertEquals(2, fixture.handler.calls)
            fixture.adapter.flushPendingNotifications()
            assertEquals(2, fixture.handler.calls)
            fixture.adapter.setComponentHandler(null)
            fixture.source.value = ProcessingCharacteristics(256u)
            fixture.ui.drain()
            assertEquals(2, fixture.handler.calls)
            fixture.adapter.setComponentHandler(fixture.handler)
            assertEquals(3, fixture.handler.calls)
        } finally { fixture.scope.cancel() }
    }

    @Test
    fun terminationAndScopeCancellationPreventFurtherCallbacks() {
        val fixture = Fixture()
        fixture.adapter.setComponentHandler(fixture.handler)
        fixture.ui.drain()
        fixture.source.value = ProcessingCharacteristics(512u)
        assertEquals(VstResult.OK, fixture.adapter.terminate())
        fixture.ui.drain()
        assertEquals(0, fixture.handler.calls)
        assertEquals(VstResult.NOT_INITIALIZED, fixture.adapter.flushPendingNotifications())
        assertTrue(fixture.scope.isActive)
        fixture.scope.cancel()

        val cancelled = Fixture()
        cancelled.adapter.setComponentHandler(cancelled.handler)
        cancelled.scope.cancel()
        cancelled.source.value = ProcessingCharacteristics(512u)
        cancelled.ui.drain()
        assertEquals(VstResult.NOT_INITIALIZED, cancelled.adapter.flushPendingNotifications())
        assertEquals(0, cancelled.handler.calls)
    }

    private class Fixture {
        val ui = UiQueue()
        val scope = CoroutineScope(SupervisorJob() + ui)
        val source = MutableStateFlow(ProcessingCharacteristics())
        val handler = Handler(ui, source)
        val adapter = VSTControllerAdapter(GainController(), source, scope, ui)
    }

    private class UiQueue : CoroutineDispatcher(), HostUiContext {
        var onUi = true
        private val tasks = ArrayDeque<Runnable>()
        override val dispatcher: CoroutineDispatcher get() = this
        override fun isUiThread() = onUi
        override fun dispatch(context: CoroutineContext, block: Runnable) { tasks.addLast(block) }
        fun drain() { check(onUi); while (tasks.isNotEmpty()) tasks.removeFirst().run() }
    }

    private class Handler(val ui: UiQueue, val source: MutableStateFlow<ProcessingCharacteristics>) : IComponentHandler {
        var calls = 0
        var lastFlags = 0
        var lastLatency = 0u
        var result = VstResult.OK
        override fun restartComponent(flags: Int): VstResult {
            check(ui.onUi)
            calls++
            lastFlags = flags
            lastLatency = source.value.latencyFrames
            return result
        }
        override fun beginEdit(id: ParamId) = VstResult.OK
        override fun performEdit(id: ParamId, valueNormalized: Double) = VstResult.OK
        override fun endEdit(id: ParamId) = VstResult.OK
    }
}
