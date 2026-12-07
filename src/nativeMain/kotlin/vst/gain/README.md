# Gain composition

`GainComponent()` and `GainComponentFactory.create()` each create an independent managed component.
Gain declares its schema and `GainParameterStateCodec`, obtains its gain reader once, and only
implements audio DSP. The managed base owns restore ordering, automation lifetime and persistence.
Inspect `component.parameterSnapshot()` from the serial non-realtime control context. This logical
snapshot includes pending restores; it is not a direct view of the active DSP array.

GainController retains independent display state and shares the schema and versioned codec.
Its setComponentState updates display values without waiting for processor execution.
The version-1 12-byte state format is unchanged. Gain defaults to stereo float32 audio and negotiates any identical nonempty input/output arrangement
up to 64 channels using AudioLayoutSupport.matchingMainPair(). It uses per-frame linear
automation in normalized space (0..1, default 1, ID 100), zero latency/tail and no custom GUI.

Restore requests are applied at the next validated processing entry, followed by that block's
automation. Unconsumed complete restores coalesce to the latest. Save-before-process preserves the
new restore. No generic resource switching, smoothing or custom conflict policy is provided.
