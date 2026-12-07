# Host-independent component contracts

Read `Contracts.kt`, then `Component.kt`. Ordinary parameter-only plugins should use
`ManagedParameterComponent`; direct Component subclasses retain full control over state and automation.

- `Configuration` declares immutable capabilities. `FixedStereoFloat32Configuration` is safe to share.
- `ComponentLifecycle` exposes six lifecycle entry points returning Outcome. Component owns the private state and implements these entries as final methods; no lifecycle delegate can be injected.
- The public `Processor` entry consumes raw borrowed `AudioBlock` views. Effect hooks receive a validated `ProcessContext`. No VST3 types or native pointers appear in either view.
- `StatePersistence`, `StateReader` and `StateWriter` define non-realtime persistence without a host stream dependency.
- `Component` delegates configuration queries and owns configuration, bus activation and the processing entry. Override protected Unit hooks to add effect behavior. State is read-only to callers.

## Hooks and outcomes

`state`, `processingSetup`, `inputActive` and `outputActive` expose read-only `StateFlow` values. Read `.value` synchronously or collect in a caller-owned coroutine scope. The component creates no background scope and its entry points remain synchronous.

These flows represent current values, not an event log, and update independently rather than as an atomic snapshot. Flow thread safety does not make concurrent lifecycle/process calls safe. Follow the host scheduling contract and do not re-enter component methods from collectors. This prototype accepts StateFlow locking and notification costs on lifecycle updates; it does not guarantee realtime-safe publication. Use a dispatching background/UI context for collectors and avoid `Unconfined` or other inline execution on the audio thread.

```kotlin
val currentState = component.state.value
val observation = scope.launch(Dispatchers.Default) {
    component.state.collect { state ->
        // Observe the latest state without calling back into the component.
    }
}
// Cancel observation when its owner is disposed, or cancel the owning scope.
observation.cancel()
```

The VST adapter calls initialize, activate(configured), deactivate, startProcessing, stopProcessing and terminate. Each entry validates the transition, invokes its protected onXXX() hook and commits state only after normal completion, returning Outcome.SUCCESS. Rejected calls do not invoke hooks. activate also checks the actual accepted setup, so passing true cannot bypass configuration.

`onConfigure` and `processBlock` still return Unit. Normal completion is mapped to SUCCESS by Component. `configure` first checks lifecycle, then requires a finite positive sample rate and a positive maximum frame count (INVALID_INPUT). `Configuration.accepts` is the single capability check for supported formats, rates, block sizes and processing modes (REJECTED when unsupported). Keep it free of side effects; prepare resources in `onConfigure`. Rejected configurations preserve the last accepted setup and do not invoke the hook. `validateProcessing` can reject an otherwise valid context before DSP; it must not mutate state or output.

The six hooks are onInitialize, onActivate, onDeactivate, onStartProcessing, onStopProcessing and onTerminate, all with no arguments and Unit return type. Their base implementations do nothing. Calling super is optional for those empty defaults, and does not control framework state updates. Hooks observe the previous state; onActivate can inspect processingSetup. Repeated successful requests for an already active/processing/stopped/deactivated/terminated state do not run the hook again; repeated initialize remains rejected.

Unexpected hook exceptions propagate without committing the framework transition. Custom resource changes are not automatically rolled back; clean up partially prepared resources when needed. Native ABI exception containment remains the future bridge's responsibility. Processing-start/stop hooks can run on the audio thread and must avoid blocking or allocation. Hooks must not re-enter lifecycle entry points. No hook implicitly resets DSP state or parameters.

```kotlin
override fun onStartProcessing() {
    // Perform non-failing, realtime-safe custom work here.
}
```

Bus activation is owned by Component through activateAudioBus(direction, index, active). The activeInputBus/deactivateInputBus/activeOutputBus/deactivateOutputBus helpers address bus 0. These return Outcome to preserve rejection while processing. inputActive/outputActive remain read-only outside Component. There is no domain Direction enum; the SDK BusDirection still belongs to the SDK adapter contract.

## Processing characteristics

`characteristics` exposes an immutable `ProcessingCharacteristics` snapshot through a read-only StateFlow. It starts with zero latency and zero tail. Subclasses update the protected `mutableCharacteristics`; equal snapshots are conflated. `latencyFrames` and `tailFrames` remain synchronous read-only getters for SDK adapters. A tail of `UInt.MAX_VALUE` represents an infinite tail. Gain uses the zero defaults.

Publishing metadata does not change DSP resources or wait for host compensation. Connect `VSTControllerAdapter` for latency notifications, and coordinate DSP resource switching separately. Characteristics are not automatically reset on termination; effects must update them when their processing configuration changes. Observers own their coroutine scopes.

```kotlin
// In a component subclass, after preparing the corresponding DSP configuration:
// Import kotlinx.coroutines.flow.update. The lambda can be retried: keep it side-effect free.
mutableCharacteristics.update { it.copy(latencyFrames = 512u, tailFrames = 96000u) }
// Outside the component:
val current = component.characteristics.value
```

## Processing validation

The entry checks lifecycle and frame count, then format and all active audio buffers according to the declared configuration. It validates every supplied parameter point, including points for unknown IDs: finite normalized value in 0..1, readable point, nondecreasing offset within the block. Zero-frame updates use offset zero and require no audio buffers. Zero-point queues are allowed; recognition of IDs remains the effect's responsibility.

Any malformed data rejects the whole call before parameter application or output writes. Values are not clamped and invalid output pointers are not cleared. This is an explicit strict validation policy, not an automatic recovery strategy. It changes the old Gain behavior that could apply a parameter before discovering an invalid buffer, or ignore an invalid earlier queue point.

After validation, a reused ProcessContext exposes valid parameter reads and explicit `hasAudioInput` / `hasAudioOutput` flags. Inactive buses and zero-frame calls remain legal and reach the effect. Audio reads/writes are only permitted when the corresponding flag is true. Callers must use valid channel/frame indices and must not retain the context. Data providers must remain stable between validation and processing; instability is a contract violation, not a normal control path.

Automation interpolation, selecting the last point, gain mapping, tail/silence behavior and whether an effect continues internal processing without output remain effect policies. The framework does not copy audio or allocate wrappers per call. Validation scans all parameter points once, adding work proportional to the event count.

Audio processing supports fixed multibus topology and negotiated layouts with float32 views, without typed transport/events or GUI. Parameter queue policy and silence propagation remain explicit in the effect. The coordinator assumes lifecycle and process calls are scheduled according to the host contract; it is not a locking mechanism.

The old `vst.api` declarations remain an unused historical draft. New components should use this package.

## Fixed managed parameter layer

`ManagedParameterComponent` finalizes processBlock/loadState/saveState. Subclasses supply a schema,
data-only ParameterStateCodec and processAudio implementation; obtain read-only automation readers
with parameter(id) during construction. The base applies pending restores, binds every parameter,
commits automation and releases borrowed queues. parameterSnapshot provides non-realtime logical
state including pending restores. See ../parameter/README.md for ordering and threading contracts.
There are no restore strategy callbacks or policy enums. Direct Component subclasses remain the
escape hatch for custom state/resource lifecycles. Controller display restoration remains separate.

## Channel iteration

ProcessContext.inputChannelCount/outputChannelCount describe available channels in this call's main
buses. Inactive buses and zero-frame parameter flushes report zero. forEachInputChannel and
forEachOutputChannel are inline sequential loops over these counts, with no collection creation or
thread dispatch. Counts and iteration reject expired contexts. This does not add multibus routing or
speaker-position semantics: channel is a bus-local index, interpreted using its configured layout.

Managed parameter readers support arbitrary frame order, so channel-major and multi-pass DSP can
share one parameter curve. Cross-channel effects must still read needed inputs before overwriting
aliased output buffers. The channel-wise convenience path does not guarantee cross-channel overlapping-buffer safety.

Managed subclasses prepare DSP resources in onConfigureAudio. The managed base's final onConfigure
prepares parameter curve capacity around this hook; direct Component subclasses still use onConfigure.

### Paired channel convenience

`context.forEachChannel { channel -> ... }` visits each available output channel, in order.
`ProcessChannel.index` is its output index. `read(frame)` reads the same-index input, returning zero
without accessing audio memory when that input is missing or marked silent. It does not duplicate
mono input into additional outputs, downmix, or infer routing. `write(frame, value)` and
`setOutputSilent(silent)` target this output. Authors still declare whole-block output silence.

Views are preallocated when Component is constructed, and borrowed only during the current processing
call. Iteration is inline/sequential and does not allocate channel objects per block. Reads/writes
validate frame bounds; access after the context expires is rejected. Do not retain these reusable views
across calls or use them asynchronously. Zero-frame calls and unavailable outputs invoke no callbacks.

Gain now processes a complete channel inside each callback, sharing its random-access automation
curve and using a local silence flag. No per-channel scratch arrays are needed. This path supports
disjoint buffers and corresponding-channel in-place processing. For cross-channel overlapping buffers
or algorithms that mix channels, use explicit context reads/writes and stage required inputs before
writing. The index-only input/output iterators remain available for custom routing.

## Audio bus declaration and negotiation

Component(configuration, busConfiguration) separates format/processing capabilities from audio port
metadata. ManagedParameterComponent accepts the same declaration via its optional buses argument.
AudioBusDefinition declares name, Main/Aux role, default layout and default-active host hint. Main
buses precede Aux buses. Topology/list indices are fixed; layouts and activation are per-instance.
All buses begin inactive even when the default-active hint is true. activateAudioBus changes actual
activation; stopping/restarting processing preserves it, and terminate clears it.

ChannelLayout holds a 64-bit speaker mask, deriving channel count by counting bits. It includes Mono,
Stereo and 5.1 constants and can preserve other host masks. It is not a comprehensive validator of
speaker semantics; custom support rules can restrict arrangements to those the DSP understands.
Empty arrangements are rejected by this first version; deactivate a bus instead of removing its index.

AudioBusConfiguration without a support predicate permits only its default full layout. Supply
AudioLayoutSupport.combinations(...) for a whitelist, matchingMainPair(maxChannels) for equal
input/output layouts, or an AudioLayoutSupport lambda for custom full-request validation. These rules
express capability only, not mixing/routing. The defaults must pass the same rule. Lists are copied
and exposed through immutable views. Gain uses one main input/output and matchingMainPair(64).

setBusLayouts runs only while INITIALIZED/inactive and returns NOT_INITIALIZED before initialization.
It validates the entire request, prepares new reusable process views, then calls onBusLayoutsChanging
before committing. The hook receives the proposed layouts while getters still expose the old state;
it must preserve old resources if it throws. Activation flags and the existing processing setup are
preserved. Plugins with layout-dependent DSP buffers must prepare them in this hook (using
processingSetup if already configured), and/or onConfigure/onConfigureAudio. No extra host setup call
is assumed after layout negotiation. Configuration/lifecycle operations follow serial host scheduling;
these state transitions are not synchronized against arbitrary simultaneous process calls.

Current inputChannels/outputChannels and inputActive/outputActive are bus-0 conveniences. Prefer
explicit bus declarations to the legacy count-only fixedPair fallback, which synthesizes masks from
counts (Mono uses M; other counts use low-order speaker bits). Do not use that fallback to describe
special surround positions.

During DSP, context.inputBus(index)/outputBus(index) expose layout, activation, available channel
count, and indexed samples. Inactive buses and zero-frame calls expose no accessible channels but
retain their indices and declared layouts. Input reads honor silence flags. Views expire with the
process call and are preallocated off the processing path. The existing context.forEachChannel is
only a bus-0 input/output shortcut; it does not pair sidechains or auxiliary outputs automatically.
Raw AudioBlock now also has bus-indexed overloads; defaults preserve old single-bus block providers.
