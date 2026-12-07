package vst.api

/** 非实时状态写入；数字使用小端序，建议首先写入自定义格式版本。 */
public interface StateWriter {
    public fun writeInt(value: Int)
    public fun writeDouble(value: Double)

    /** 仅写指定区间，不自动写长度；失败由实现报告，桥接层转为错误码。 */
    public fun writeBytes(source: ByteArray, offset: Int, count: Int)
}

/** 与 StateWriter 对称；读取不足或格式错误应报告失败，不能默默补零。 */
public interface StateReader {
    public fun readInt(): Int
    public fun readDouble(): Double

    /** 恰好读取 count 字节到目标区间；长度和格式校验由实现负责。 */
    public fun readBytes(destination: ByteArray, offset: Int, count: Int)
}
