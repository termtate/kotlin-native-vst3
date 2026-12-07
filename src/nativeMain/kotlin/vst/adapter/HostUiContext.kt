package vst.adapter

import kotlinx.coroutines.CoroutineDispatcher

/** Supplied by the platform bridge; dispatch must target the host UI thread, not a worker pool. */
public interface HostUiContext {
    public val dispatcher: CoroutineDispatcher
    public fun isUiThread(): Boolean
}


