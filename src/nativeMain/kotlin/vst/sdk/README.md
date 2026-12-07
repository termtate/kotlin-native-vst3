# Kotlin VST3 contracts

This package mirrors the core VST3 component, processor, controller and stream contracts. It contains declarations only: no reset policy, DSP convenience API, DSL, native exports or bridge implementation.

Implement `IComponent` and `IAudioProcessor` on the processing component, and `IEditController` on the controller. The C++ bridge must invoke the matching methods, preserve SDK lifecycle/thread rules, and translate results. `setActive` and `setProcessing` are distinct; neither implicitly calls reset or restores parameter defaults.

## Scope and representation

- Kotlin interfaces are not native C++ vtables. Factory exports, FUnknown ownership/querying and C ABI entry points remain bridge responsibilities.
- `VstResult` is symbolic: never pass its ordinal as a native tresult. Map enum values explicitly. Other enums also require explicit bridge mapping.
- `Out<T>` replaces SDK output references. Reuse output holders and queue/buffer adapters on processing paths. String outputs must respect the SDK UTF-16 buffer capacity.
- Buffer pointers and ProcessData fields are borrowed for the current call. Respect the sample format, bus activation, pointer aliasing and silence flags. Outputs must contain valid samples even when marked silent.
- Input parameter queues are read-only in practice; queue mutation methods are for writable output queues. Preserve sample offsets and per-parameter queue structure.
- IEventList, ProcessContext and IPlugView currently use opaque native pointers. This is not a typed event, transport or GUI API. Return null from createView when no native view implementation exists.
- State methods can overlap audio processing. Use a safe state transfer/snapshot design; do not assume audio has stopped.
- Optional SDK extensions and factory interfaces are not mirrored in this first version.

The `vst.component` package contains the host-independent contracts and coordinator. `vst.adapter.VSTComponentAdapter` maps those contracts to this package. The existing `vst.api` package is an unused earlier draft. The original C++/Gain.kt processing path remains unchanged and is not wired to the new Kotlin adapter yet.

## SDK references

- https://steinbergmedia.github.io/vst3_doc/vstinterfaces/classSteinberg_1_1Vst_1_1IComponent.html
- https://steinbergmedia.github.io/vst3_doc/vstinterfaces/classSteinberg_1_1Vst_1_1IAudioProcessor.html
- https://steinbergmedia.github.io/vst3_doc/vstinterfaces/classSteinberg_1_1Vst_1_1IEditController.html
- https://steinbergmedia.github.io/vst3_dev_portal/pages/FAQ/Processing.html
