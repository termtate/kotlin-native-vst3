# Managed parameter state

Ordinary plugins extend `ManagedParameterComponent`, supply a `ParameterSchema` and data-only
`ParameterStateCodec`, obtain parameter readers once with `parameter(id)`, and implement `processAudio`.
The framework prepares and releases automation for every schema parameter, including parameters that DSP
never queries. Continuous parameters use LINEAR interpolation; discrete parameters use HOLD.
There is no configurable restore policy. Custom resource/state switching belongs in a direct
`Component` subclass; schema, mappings and standalone cursors remain reusable.

## Fixed restore and automation order

`loadState` decodes and validates a complete immutable `ParameterValues` on the control thread.
It publishes a restore request without writing the active processing array. Multiple unconsumed
restores coalesce to the latest complete state; partial patches are not supported. A codec must
return null for malformed/unsupported data, and must use the component's schema instance.

At each validated processing entry (including zero-frame flushes), the managed component applies
the latest request once, binds automation using the restored values, calls DSP, then commits all
final automation values. A restore arriving after the entry's request read waits for the next entry.
No automation queue means the restored/current value is retained. Queue references are always
released. If DSP or a final queue read fails, automation is not committed; an already-applied
restore remains accepted and is published. Audio output is not rolled back. Rejected input never
enters this flow and cannot consume a pending restore.

## Ownership and snapshots

`ProcessingParameterStore` is an internal array with one serial processing owner. It has no CAS,
per-parameter revisions, public writable repository, or snapshot allocation on each parameter write.
`ParameterAutomationCursor` only reconstructs automation from an explicit block-start value and
returns its final value; it never publishes state. Managed DSP receives `ParameterAutomation`, a
read-only query interface whose lifetime is the processAudio callback.

`parameterSnapshot()` is a non-realtime **logical** snapshot, not a direct view of the active array.
Like `saveState`, it returns the newest accepted restore if that restore has not yet been published
by processing; otherwise it returns the most recent completed publication. Loading then immediately
saving therefore works even if the host never calls process. Snapshots are detached and immutable.
All load/save/snapshot calls must be serialized on the control side; an atomic fail-fast guard
rejects overlapping or reentrant control calls. They may overlap processing. Processing itself must
remain serial and non-reentrant, as required by the underlying Component/borrowed context contract.

A private three-buffer exchange transfers published values and their applied-restore sequence together.
The reader owns one buffer, the writer owns one, and an atomic middle index transfers ownership.
The producer copies into its own preallocated buffer and exchanges once, without waiting or allocating
snapshots. The reader copies on the control side, retaining its buffer until its next exchange.
A control thread retaining a returned snapshot cannot prevent processing from publishing new values.
Kotlin/Native runtime/GC and the entire SDK bridge have not been proven hard-realtime safe.

## Controller and custom implementations

Controller parameters remain separate. Restore UI values through VST3 setComponentState, even before
processing begins. Never drive the UI by unconditionally feeding old DSP snapshots back into it.
The same data format/schema can be shared between controller and processor; mutable values are not.

The old `AtomicParameterRepository`, `ReadOnlyParameterRepository`, revisions and compareAndWrite
API have been removed. Use `component.parameterSnapshot()` for control-side inspection. Standalone
cursor users now pass an initial value to beginBlock, collect endBlock's returned value themselves,
and own all synchronization. They can choose interpolation directly when constructing the cursor.

Schema IDs must be stable and unique; mappings must be immutable/thread-safe. Step counts describe
metadata, not automatic quantization. Controller formatting and host notifications stay outside
parameter storage. The old `vst.api.ParameterSpec` remains an unused historical draft.

## Random-access automation views

Managed `parameter(id)` returns a stable `ParameterAutomation` block view. During processAudio,
normalizedAt/plainAt allow any valid frame order and repeated passes across channels or DSP stages.
The underlying forward-only ParameterAutomationCursor remains a separate standalone tool and no
longer implements this random-access interface. It is used internally to prepare block curves.

During configure, the managed layer stages one DoubleArray(maxFrames) per parameter, calls the
plugin's onConfigureAudio hook, then installs those buffers. Managed subclasses now override
onConfigureAudio rather than onConfigure; the latter is final so preparation cannot be bypassed.
A throwing hook retains the prior setup and curve buffers. References obtained with parameter(id)
remain stable across configuration changes.

Only parameters with nonempty automation queues expand to per-frame normalized values. Missing/empty
queues return a constant without filling the reserved curve. Curves are shared across all channels;
plain conversion remains on demand. Zero-frame calls retain the final automation point without
accessing curve elements. All views reject access after the processing callback, and indices outside
0 until frames. Readers must finish before the callback returns; no asynchronous lifetime is provided.

Curve arrays are allocated outside processing and reused. The managed layer rejects configurations
whose aggregate curve payload exceeds 64 MiB per instance (parameter count * maxFrames * 8), using
widened arithmetic before allocation. This is a framework budget, not a VST3 block-size limit.
It excludes object overhead and other state; transactional reconfiguration temporarily retains old
and new buffers. Capacity is reserved even for currently constant parameters. No performance benchmark
has yet been run; random access trades preparation work and memory for simpler DSP traversal.
