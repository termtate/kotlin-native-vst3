package vst.component

/** Borrowed main or auxiliary input bus. Inactive buses keep their indices but expose no samples. */
public class ProcessInputBus internal constructor(private val context: ProcessContext, public val index: Int) {
    public val layout: ChannelLayout get() = context.busStatus(true, index).layout
    public val channelCount: Int get() = context.busChannels(true, index)
    public val active: Boolean get() = context.busStatus(true, index).active
    public inline fun forEachChannel(action: (Int) -> Unit) { for (channel in 0 until channelCount) action(channel) }
    public fun isSilent(channel: Int): Boolean {
        require(channel in 0 until channelCount)
        return context.silentBus(index, channel)
    }
    public fun read(channel: Int, frame: Int): Float {
        require(channel in 0 until channelCount && frame in 0 until context.frames)
        return if (context.silentBus(index, channel)) 0f else context.readBus(index, channel, frame)
    }
}

/** Explicit output access; no pairing or routing to input buses is inferred. */
public class ProcessOutputBus internal constructor(private val context: ProcessContext, public val index: Int) {
    public val layout: ChannelLayout get() = context.busStatus(false, index).layout
    public val channelCount: Int get() = context.busChannels(false, index)
    public val active: Boolean get() = context.busStatus(false, index).active
    public inline fun forEachChannel(action: (Int) -> Unit) { for (channel in 0 until channelCount) action(channel) }
    public fun write(channel: Int, frame: Int, value: Float) {
        require(channel in 0 until channelCount && frame in 0 until context.frames)
        context.writeBus(index, channel, frame, value)
    }
    public fun setSilent(channel: Int, silent: Boolean) {
        require(channel in 0 until channelCount)
        context.setSilentBus(index, channel, silent)
    }
}
