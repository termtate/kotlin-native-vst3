# 第一版 Kotlin 接口

- `PluginDefinition`：不可变描述、固定音频布局、参数列表和处理器工厂。
- `ParameterSpec` / `ParameterMapping`：连续参数定义、标准化值转换和控制侧文字显示。
- `PluginProcessor`：准备、重置、按块处理、状态读写和释放。
- `ProcessBlock`：借用的 float32 音频视图与带采样偏移的参数事件。
- `StateReader` / `StateWriter`：非实时二进制状态 IO。

这些是 Kotlin 内部接口，不是可直接供 C++ 调用的 C ABI。当前 Gain.kt / Gain.cpp 保持原样，新接口尚未接入运行链路。

实现顺序建议：参数映射 → Gain 处理器 → 插件定义 → 缓冲区/状态适配 → 原生桥接。DSL 后续再构建上述定义与实例。

原生桥接实现时提供固定的版本查询、描述/参数枚举、实例创建/销毁、prepare/reset/process、状态读写入口。跨边界使用数值、指针、长度和不透明句柄；不要直接暴露本目录的 Kotlin List 或接口对象。字符串、句柄的释放规则与错误码需在实际桥接 API 中明确；所有异常在 Kotlin 边界内转换，不向 C++ 传播。

运行库需验证 ID 唯一性、描述格式、默认值范围和音频布局。控制侧状态与处理器状态分开；不可直接跨线程修改处理器参数。process 需要按事件偏移更新参数，即使 frameCount=0 也要消费参数变化。

这里仅定义接口契约，不包含 DSL、控制器实现、原生导出入口或线程同步实现。
