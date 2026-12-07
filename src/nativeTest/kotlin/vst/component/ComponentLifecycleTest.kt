package vst.component

import kotlin.test.*
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield

class ComponentLifecycleTest {
    private val setup = ProcessingSetup(48000.0, 64, SampleFormat.FLOAT32, ProcessingMode.REALTIME)

    @Test
    fun stateCollectionObservesCommitsAndCanBeCancelled() = runBlocking {
        val effect = Probe()
        val observed = mutableListOf<LifecycleState>()
        val observer = launch(start = CoroutineStart.UNDISPATCHED) {
            effect.state.collect { observed.add(it) }
        }
        try {
            assertEquals(listOf(LifecycleState.CREATED), observed)
            effect.initialize()
            yield()
            assertEquals(listOf(LifecycleState.CREATED, LifecycleState.INITIALIZED), observed)
            assertEquals(Outcome.REJECTED, effect.activate(true))
            yield()
            assertEquals(2, observed.size)
            effect.configure(setup)
            effect.activate(true)
            yield()
            assertEquals(LifecycleState.ACTIVE, observed.last())
        } finally {
            observer.cancelAndJoin()
        }
        effect.startProcessing()
        yield()
        assertEquals(LifecycleState.PROCESSING, effect.state.value)
        assertEquals(LifecycleState.ACTIVE, observed.last())
    }

    @Test
    fun allSixHooksObservePreviousStateAndRepeatedTransitionsDoNotRepeatHooks() {
        val effect = Recording()
        effect.initialize()
        effect.configure(setup)
        effect.activate(true)
        effect.activate(true)
        effect.startProcessing()
        effect.startProcessing()
        effect.stopProcessing()
        effect.stopProcessing()
        effect.deactivate()
        effect.deactivate()
        effect.terminate()
        effect.terminate()
        assertEquals(listOf(
            "initialize:CREATED", "activate:INITIALIZED", "start:ACTIVE",
            "stop:PROCESSING", "deactivate:ACTIVE", "terminate:INITIALIZED",
        ), effect.events)
        assertEquals(LifecycleState.CREATED, effect.state.value)
    }

    @Test
    fun failedHooksLeaveFrameworkStateAndConfigurationUncommitted() {
        val effect = Recording()
        effect.fail = "initialize"
        assertFailsWith<IllegalStateException> { effect.initialize() }
        assertEquals(LifecycleState.CREATED, effect.state.value)
        effect.fail = null
        effect.initialize()
        effect.configure(setup)
        effect.activeInputBus()
        effect.fail = "activate"
        assertFailsWith<IllegalStateException> { effect.activate(true) }
        assertEquals(LifecycleState.INITIALIZED, effect.state.value)
        effect.fail = null
        effect.activate(true)
        effect.fail = "start"
        assertFailsWith<IllegalStateException> { effect.startProcessing() }
        assertEquals(LifecycleState.ACTIVE, effect.state.value)
        effect.fail = null
        effect.startProcessing()
        effect.fail = "stop"
        assertFailsWith<IllegalStateException> { effect.stopProcessing() }
        assertEquals(LifecycleState.PROCESSING, effect.state.value)
        effect.fail = null
        effect.stopProcessing()
        effect.fail = "deactivate"
        assertFailsWith<IllegalStateException> { effect.deactivate() }
        assertEquals(LifecycleState.ACTIVE, effect.state.value)
        effect.fail = null
        effect.deactivate()
        effect.fail = "terminate"
        assertFailsWith<IllegalStateException> { effect.terminate() }
        assertEquals(LifecycleState.INITIALIZED, effect.state.value)
        assertEquals(setup, effect.processingSetup.value)
        assertTrue(effect.inputActive.value)
    }

    private class Recording : Component(FixedStereoFloat32Configuration) {
        val events = mutableListOf<String>()
        var fail: String? = null
        private fun record(name: String) {
            check(fail != name)
            events.add("$name:${state.value}")
        }
        override fun onInitialize() = record("initialize")
        override fun onActivate() = record("activate")
        override fun onDeactivate() = record("deactivate")
        override fun onStartProcessing() = record("start")
        override fun onStopProcessing() = record("stop")
        override fun onTerminate() = record("terminate")
        override fun processBlock(context: ProcessContext) = Unit
        override fun saveState(writer: StateWriter) = Outcome.SUCCESS
        override fun loadState(reader: StateReader) = Outcome.SUCCESS
    }

    @Test
    fun hooksRunOnlyAfterValidationAndBeforeStateCommit() {
        val effect = Probe()
        val lifecycle: ComponentLifecycle = effect
        assertEquals(Outcome.NOT_INITIALIZED, lifecycle.activate(true))
        assertEquals(Outcome.SUCCESS, lifecycle.initialize())
        assertEquals(Outcome.REJECTED, lifecycle.activate(true))
        assertEquals(0, effect.activations)
        effect.configure(setup)
        assertEquals(Outcome.REJECTED, lifecycle.activate(false))
        assertEquals(Outcome.SUCCESS, lifecycle.activate(true))
        assertEquals(1, effect.activations)
        assertEquals(LifecycleState.ACTIVE, effect.state.value)
        assertEquals(Outcome.SUCCESS, lifecycle.startProcessing())
        assertEquals(Outcome.REJECTED, lifecycle.deactivate())
        assertEquals(Outcome.REJECTED, lifecycle.terminate())
        assertEquals(Outcome.SUCCESS, lifecycle.stopProcessing())
        assertEquals(Outcome.SUCCESS, lifecycle.deactivate())
        assertEquals(Outcome.SUCCESS, lifecycle.terminate())
        assertEquals(LifecycleState.CREATED, effect.state.value)
        assertNull(effect.processingSetup.value)
    }

    @Test
    fun separateBusCommandsPreserveRejectionAndInstanceIsolation() {
        val first = Probe()
        val second = Probe()
        first.initialize()
        first.configure(setup)
        first.activeInputBus()
        first.activeOutputBus()
        assertTrue(first.inputActive.value)
        assertTrue(first.outputActive.value)
        assertFalse(second.inputActive.value)
        assertFalse(second.outputActive.value)
        first.activate(true)
        first.startProcessing()
        assertEquals(Outcome.REJECTED, first.deactivateInputBus())
        assertEquals(Outcome.REJECTED, first.deactivateOutputBus())
        assertTrue(first.inputActive.value)
        assertTrue(first.outputActive.value)
        first.stopProcessing()
        assertEquals(Outcome.SUCCESS, first.deactivateInputBus())
        assertEquals(Outcome.SUCCESS, first.deactivateOutputBus())
        assertFalse(first.inputActive.value)
        assertFalse(first.outputActive.value)
    }

    private class Probe : Component(FixedStereoFloat32Configuration) {
        var activations = 0
        override fun onActivate() { activations++ }
        override fun processBlock(context: ProcessContext) = Unit
        override fun saveState(writer: StateWriter) = Outcome.SUCCESS
        override fun loadState(reader: StateReader) = Outcome.SUCCESS
    }
}
