@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package vst.sdk

import kotlinx.cinterop.COpaquePointer

/** Byte stream corresponding to SDK IBStream; serialization format is chosen by the plug-in. */
public interface IBStream {
    /** Copies bytes into caller-owned memory; bytesRead reports partial reads. */
    public fun read(buffer: COpaquePointer, numBytes: Int, bytesRead: Out<Int>?): VstResult
    public fun write(buffer: COpaquePointer, numBytes: Int, bytesWritten: Out<Int>?): VstResult
    public fun seek(position: Long, mode: SeekMode, result: Out<Long>?): VstResult
    public fun tell(position: Out<Long>): VstResult
}

public enum class SeekMode { SET, CURRENT, END }
