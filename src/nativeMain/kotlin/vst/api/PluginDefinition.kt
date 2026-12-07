package vst.api

/** 不可变的插件定义；DSL 最终构建此接口的实现。 */
public interface PluginDefinition {
    public val description: PluginDescription
    public val audioLayout: AudioLayout
    public val parameters: List<ParameterSpec>

    /** 每次返回独立实例，不能共享可变的 DSP/参数状态。 */
    public fun createProcessor(): PluginProcessor
}

public data class PluginDescription(
    /** 32 位十六进制字符串；发布后保持稳定。 */
    val processorId: String,
    val controllerId: String,
    val name: String,
    val vendor: String,
    val version: String,
)

/** 第一版仅支持固定布局的 float32 音频效果器。 */
public data class AudioLayout(
    val inputs: List<AudioBusSpec>,
    val outputs: List<AudioBusSpec>,
)

public data class AudioBusSpec(val name: String, val channelCount: Int)
