package vst.api

/** 每个宿主插件实例独立持有一个处理器。 */
public interface PluginProcessor {
    /** 停止处理时调用，可重复配置；在这里预分配 DSP 缓冲区。 */
    public fun prepare(config: ProcessingConfig)

    /** 清空滤波器/延迟历史，保留参数；与 process 串行调用。 */
    public fun reset()

    /** 填满所有输出；避免分配、阻塞、文件 IO 和日志。 */
    public fun process(block: ProcessBlock)

    /** 非实时调用；运行库必须协调状态访问，避免与 process 数据竞争。 */
    public fun saveState(writer: StateWriter)
    public fun loadState(reader: StateReader)

    /** 停止回调后释放资源；调用后不再使用此实例。 */
    public fun close()
}

public data class ProcessingConfig(
    val sampleRate: Double,
    val maxFrames: Int,
    val mode: ProcessingMode,
)

public enum class ProcessingMode { REALTIME, OFFLINE }
