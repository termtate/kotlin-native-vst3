package vst.component

/** Immutable processing metadata; frame counts apply equally to all channels. */
public data class ProcessingCharacteristics(
    /** Algorithmic signal delay, not the time spent executing process. */
    public val latencyFrames: UInt = 0u,
    /** Tail duration after input ends; UInt.MAX_VALUE represents an infinite tail. */
    public val tailFrames: UInt = 0u,
)
