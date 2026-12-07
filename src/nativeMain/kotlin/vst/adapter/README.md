# VST adapters

`VSTComponentAdapter` exposes processor interfaces and queries the component's current latency and tail synchronously. `VSTControllerAdapter` wraps an existing `IEditController` and observes the corresponding processing characteristics on a supplied host UI dispatcher.

Construct the controller wrapper on host UI before connecting its component handler. Pass the wrapper to the bridge as the controller, so `setComponentHandler` and `terminate` go through it:

```kotlin
val component = GainComponent()
val processor = VSTComponentAdapter(component, GainDefinition.controllerId)
val controller = VSTControllerAdapter(
    GainController(), component.characteristics, controllerScope, hostUiContext,
)
```

The scope belongs to the controller lifetime, not the editor window. `HostUiContext` must dispatch to the actual host UI thread and accurately identify it. A worker pool or Unconfined dispatcher is not a replacement. The C++ platform bridge that supplies this context is not implemented yet. In a separated processor/controller environment, supply a StateFlow mirror transported through that environment's communication mechanism instead of sharing the component directly.

The initial latency is the baseline. Subsequent changes are coalesced to the latest value and reported with `kLatencyChanged`. Tail-only updates produce no restart request; VST3 has no equivalent tail-change flag. Handler absence or a failed restart leaves the latest latency pending. A successful handler installation and later characteristic changes attempt delivery; `flushPendingNotifications()` explicitly retries on host UI without a busy loop. Handler installation returns its own result, independently of restart delivery. A successful restart result means the request was delivered, not that the host has completed compensation or resource switching.

Successful termination cancels the adapter's observer and releases its handler reference without cancelling the caller's scope. Cancelling the scope also stops notification delivery. SDK entry points remain subject to their original threading/lifecycle contract; this wrapper only dispatches its asynchronous observation and checks its own control entry points.

## Audio bus adaptation

The processor adapter enumerates Component.busConfiguration and reports the current audioBuses state.
Names, Main/Aux roles, default-active hints, channel counts and arrangement masks are no longer
hardcoded to a stereo pair. Event bus count remains zero: event processing is not implemented here.
setBusArrangements submits one complete AudioBusLayouts request. A supported request updates all
layouts, unsupported requests preserve state, and malformed bus counts return INVALID_ARGUMENT.
Matching an existing supported layout is successful. getBusInfo and getBusArrangement use the same
instance state. Gain accepts identical nonempty input/output masks, not just enumerated constants.

VSTProcessBlock accesses each declared bus by its original index. Validation checks all active bus
buffers before DSP and allows unavailable buffers for inactive buses without compacting indices.
Only Float32 audio is bridged; Float64 is still explicitly rejected. Silence flags belong to each
output bus. No internal audio routing or getRoutingInfo mapping is inferred.

This Kotlin adapter is separate from the original C++ demo bridge; these changes do not retrofit
plugin/Gain.cpp or constitute a DAW integration test of the Kotlin component framework.
