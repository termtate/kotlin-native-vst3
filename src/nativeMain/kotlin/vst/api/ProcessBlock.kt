package vst.api

/** 借用宿主内存，仅本次回调有效；实现应复用视图而非复制音频。 */
public interface ProcessBlock {
    /** 可能为 0（仅参数更新）；不超过 prepare 的 maxFrames。 */
    public val frameCount: Int
    public val inputs: AudioInputs
    public val outputs: AudioOutputs
    public val parameterChanges: ParameterChanges
}

public interface AudioInputs {
    public val busCount: Int
    public operator fun get(bus: Int): AudioInput
}

public interface AudioOutputs {
    public val busCount: Int
    public operator fun get(bus: Int): AudioOutput
}

public interface AudioInput {
    public val channelCount: Int

    /** channel/frame 从 0 开始；被宿主标记静音的输入应读为 0。 */
    public operator fun get(channel: Int, frame: Int): Float
}

public interface AudioOutput {
    public val channelCount: Int

    /** 输入输出可能共用内存；算法需兼容原地处理。 */
    public operator fun set(channel: Int, frame: Int, value: Float)
}

/** 按 sampleOffset 非递减排列的只读事件视图；避免每次获取事件分配对象。 */
public interface ParameterChanges {
    public val count: Int
    public fun parameterId(index: Int): Int
    public fun normalizedValue(index: Int): Double

    /** 在该帧处理前生效；零帧块中的更新约定为 offset=0。 */
    public fun sampleOffset(index: Int): Int
}
