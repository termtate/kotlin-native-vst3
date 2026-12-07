@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package vst.sdk

import kotlinx.cinterop.COpaquePointer

/** IPluginBase lifecycle. The bridge owns FUnknown queries and reference counting. */
public interface IPluginBase {
    /** Receives the host FUnknown context. Retention requires bridge-managed ownership. */
    public fun initialize(context: COpaquePointer?): VstResult

    /** Releases component resources after processing has stopped. */
    public fun terminate(): VstResult
}
