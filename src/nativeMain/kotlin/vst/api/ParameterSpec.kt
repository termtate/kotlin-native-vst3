package vst.api

/** 参数定义可共享；参数当前值应保存在各实例中。 */
public data class ParameterSpec(
    /** 非负、插件内唯一；不能随属性顺序或名称变化。 */
    val id: Int,
    val name: String,
    val unit: String,
    val defaultNormalized: Double,
    val automatable: Boolean,
    val mapping: ParameterMapping,
)

/** 第一版连续参数；normalized 的有效范围是 0..1。 */
public interface ParameterMapping {
    public fun toPlain(normalized: Double): Double
    public fun toNormalized(plain: Double): Double

    /** 控制侧调用；不要在音频循环中格式化字符串。 */
    public fun format(normalized: Double): String

    /** 解析成功返回 0..1 的标准化值，失败返回 null。 */
    public fun parse(text: String): Double?
}
