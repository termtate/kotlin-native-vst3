# 第一版能力范围与开发进度

最后核对：2026-11-20。本文是第一版的范围和验收依据；代码实现、测试通过与宿主验证分别记录，不互相替代。

## 第一版目标

为 VST3 C++ SDK 提供 Kotlin/Native 框架，让开发者主要通过 Kotlin 编写音频效果器。封装生命周期、Component/Processor/Controller、Bus/Channel、参数、状态与必要的宿主通信，并提供熟悉、易读的 Kotlin API。

普通效果器应只需声明插件信息、参数、总线和 DSP，不必复制 Controller 样板或修改插件专属 C++ 实现。需要绕过上层默认行为时，可以直接实现框架已有的 `vst.sdk` Kotlin 契约，并复用同一套原生桥接。

第一版完成不以接口数量为标准，而以“开发、构建、加载、处理、自动化、工程恢复”的完整链路为标准。

## 范围与限制

| 项目 | 第一版约定 |
|---|---|
| 平台 | Windows x64；其他平台后续研究 |
| 插件类型 | 音频效果器；音符事件、事件 bus、乐器不纳入第一版 |
| 音频格式 | Float32；Float64 明确不支持 |
| 界面 | 使用宿主通用参数界面；不提供自定义 GUI，不开展 Kotlin GUI 框架选型 |
| 总线 | 固定 bus 数量，支持布局协商、独立激活和多 bus 访问；不自动混音、上混、下混或推断路由 |
| 参数恢复 | 默认托管参数采用最新完整恢复状态，在处理入口应用，再处理本块自动化；Controller 恢复显示不依赖下一次音频处理 |
| 自定义状态 | 保留底层 Component 自定义能力；不自动管理采样库等资源切换或无缝预设过渡 |
| 底层出口 | 支持直接实现已有 Kotlin SDK 契约；不承诺访问全部 VST3 接口，不做通用原生扩展注册机制 |
| 实时性 | 减少处理路径中的分配、阻塞和调度，测量实际开销；不宣称 Kotlin/Native 硬实时保证 |
| 工程工具 | 普通构造函数、数据类、接口和 lambda 优先；不要求 DSL、KSP、注解生成或 DI 框架 |
| 其他 | 不提供 DSP 算法库、完整预设管理器或所有可选宿主扩展 |

原生扩展出口不在范围内，不代表无需 C++：框架自身仍必须实现 VST3 工厂、接口转发和对象生命周期桥接。

## 当前实现概况

当前有两条尚未接通的链路：

```text
原生示例：DAW → plugin/Gain.cpp → Gain.kt 的 processGain()
新框架：  vst.sdk → vst.adapter → Component / ManagedParameterComponent
                              → GainComponent / GainController
```

原生示例仍在 C++ 中维护参数、状态和 Stereo 总线，仅调用 Kotlin 乘法函数。编译或运行这个示例，不能证明新框架已经通过宿主验证。

状态含义：**已实现**指 Kotlin 侧已有相关实现；**局部实现**指仅有部分能力或接口声明；**待接通/验证**指尚未完成原生调用及宿主验收。下表中的已实现均不表示第一版能力已验收。

| 能力 | 当前代码状态与入口 | 尚缺内容 |
|---|---|---|
| 生命周期 | 已实现：[Component](src/nativeMain/kotlin/vst/component/Component.kt)，包含配置、激活、处理和状态校验 | 原生转发、宿主调用顺序验证 |
| 音频处理 | 已实现：[ProcessValidation](src/nativeMain/kotlin/vst/component/ProcessValidation.kt)、[VSTProcessBlock](src/nativeMain/kotlin/vst/adapter/VSTProcessBlock.kt)，支持 Float32、静音、缓冲区与声道访问 | 原生 ProcessData 包装与真实缓冲区验证 |
| Bus/Channel | 已实现：[AudioBuses](src/nativeMain/kotlin/vst/component/AudioBuses.kt)、[ProcessBus](src/nativeMain/kotlin/vst/component/ProcessBus.kt)，声明、规则、实例状态、多总线访问 | 宿主布局协商和激活实测 |
| 参数定义与转换 | 局部实现：[ParameterSchema](src/nativeMain/kotlin/vst/parameter/ParameterSchema.kt)、[ParameterMapping](src/nativeMain/kotlin/vst/parameter/ParameterMapping.kt)，已有元数据、映射接口和线性映射 | 常用布尔、离散、枚举映射及 bypass 约定 |
| 参数自动化 | 已实现：[parameter 包](src/nativeMain/kotlin/vst/parameter/README.md)，前向 Cursor 与预分配曲线自由读取 | 原生参数队列接入、DAW 自动化验证及基础开销测量 |
| 状态保存恢复 | 已实现：[ManagedParameterComponent](src/nativeMain/kotlin/vst/component/ManagedParameterComponent.kt) 与状态交接；已有 Gain 编解码器 | 原生流桥接、通用默认参数编解码、工程恢复实测 |
| Controller | 局部实现：[GainController](src/nativeMain/kotlin/vst/gain/GainController.kt) 实现参数查询、转换、更新与恢复 | 原生 Controller 桥接、Schema 驱动的通用 Controller |
| 宿主通知 | 局部实现：[VSTControllerAdapter](src/nativeMain/kotlin/vst/adapter/VSTControllerAdapter.kt) 有延迟通知逻辑；已有 Handler 契约和尾音模型 | 真实宿主回调、HostUiContext 实现、Component/Controller 关联与必要通信 |
| 时间上下文 | 仅有底层原始指针：[ProcessData](src/nativeMain/kotlin/vst/sdk/ProcessData.kt) | Kotlin 可读的速度、播放状态、位置及字段有效性 |
| 参数输出 | 底层已有输出队列契约 | 原生队列桥接与使用验证；高层便利 API 按实际需求决定 |
| 插件工厂和打包 | 局部实现：[Gain.cpp](plugin/Gain.cpp)、[Gradle](build.gradle.kts)、[CMake](CMakeLists.txt)，面向旧 Gain 示例 | 新框架实例创建/释放、通用桥接、可复用构建入口 |
| 底层 Kotlin 出口 | 已声明：[vst.sdk](src/nativeMain/kotlin/vst/sdk/README.md) | 验证直接实现接口也能使用桥接，不依赖具体 Component 类 |
| 文档与公共入口 | 各模块已有说明；顶层 README 仍描述旧示例；`vst.api` 是早期草稿 | 统一文档、模板和正式 API 入口，清理或明确废弃旧路径 |

### 已有测试与证据边界

- `src/nativeTest/kotlin/vst` 覆盖生命周期、参数映射、自动化、托管状态、声道遍历、bus 协商和 Adapter 等。
- 本次文档整理依据已有本地测试报告：合计 66 个测试，失败和错误均为 0；本次未重新运行测试。
- 尚无新 Kotlin 框架原生构建、SDK validator 或 DAW 验收完成的证据，以下对应验收项保持未完成。
- 当前自动化曲线限制为每实例 64 MiB 曲线载荷，由参数数量与最大块长度校验；这不是插件总内存上限。
- 不可变 bus 状态不代表任意并发安全；布局/激活仍遵循控制与生命周期调用约定。缓冲区、队列和处理视图不能跨处理回调保留。

## 开发阶段与验收清单

复选框表示阶段目标已经实现并完成对应验证；“已有局部代码”不应提前勾选。

### 阶段一：新框架 Gain 完整链路（下一步）

先复用现有 GainController，不等待通用 Controller、动态延迟通知或 GUI 系统完成。参数、状态和布局判断必须进入 Kotlin 实现，避免保留两份业务逻辑。

- [ ] 原生工厂创建、持有、释放 Kotlin Component 和 Controller 实例。
- [ ] 转发生命周期、音频处理、bus、参数与状态接口。
- [ ] 桥接音频缓冲区、参数队列和状态流，明确借用期限和引用所有权。
- [ ] 转换结果码、枚举和字符串；避免 Kotlin 异常越过原生边界。
- [ ] 构建并打包使用 GainComponent 的完整 `.vst3` 与 Kotlin DLL。
- [ ] 运行 SDK validator，处理失败项并记录结果。
- [ ] DAW 扫描、加载成功，宿主参数界面显示正确。
- [ ] Gain 调节与自动化正确影响音频。
- [ ] 保存工程并重开后恢复正确；停止播放时恢复参数显示也正确。
- [ ] 验证多个实例独立、反复加载与销毁、宿主支持场景下的 Mono/Stereo。

结束条件：能证明 DAW 实际调用新框架 GainComponent，而非旧 processGain 示例路径。

### 阶段二：依据实测修正模型与桥接边界

- [ ] 核对真实宿主调用顺序，修正过严或不足的生命周期校验。
- [ ] 验证零采样块、参数刷新、停用 bus、缺失缓冲区及原地处理边界。
- [ ] 验证 Controller 与 Component 独立创建/销毁时的行为。
- [ ] 明确并验证 Kotlin 引用、DLL 与 runtime 生命周期。
- [ ] 验证借用的队列、缓冲区没有跨回调保留。
- [ ] 使用直接实现 `vst.sdk` 契约的实现验证同一套桥接，不依赖 GainComponent 或 Component 继承关系。

结束条件：桥接有明确契约，上层模型调整有宿主证据，底层 Kotlin 出口可用。

### 阶段三：完成普通插件的默认封装

- [ ] 提供 ParameterSchema 驱动的通用 Controller。
- [ ] 复用参数枚举、归一化转换、文本转换和恢复逻辑。
- [ ] 补齐布尔、离散、枚举参数便利能力。
- [ ] 明确并实现 bypass 参数声明与处理约定。
- [ ] 提供可替换的默认参数状态编解码，保留自定义状态能力。
- [ ] 统一插件描述、Component/Controller 工厂和实例创建入口。

结束条件：新增简单效果器只需编写声明与 DSP，不复制 GainController，也不修改插件专属 C++。

### 阶段四：补齐效果器宿主上下文与通信

- [ ] 提供带有效性信息的速度、播放位置、播放状态等 Kotlin 处理上下文。
- [ ] 实现真实宿主 UI 线程调度入口。
- [ ] 完成参数编辑手势及必要变更通知封装。
- [ ] 完成延迟变化通知与尾音查询接入。
- [ ] 完成处理器与 Controller 必要的信息传递，不依赖隐含的共享对象假设。
- [ ] 接通并验证底层参数输出队列。
- [ ] 用简单侧链效果器验证多 bus；用简单延迟效果器验证相关上下文和延迟/尾音能力。

结束条件：第一版约定的宿主通信具有真实接入与示例验证，不仅有 Kotlin 接口声明。

### 阶段五：第一版公开交付

- [ ] 提供统一构建入口和可复制的效果器模板。
- [ ] 清理或明确废弃旧 `vst.api` 草稿与旧处理路径。
- [ ] 更新顶层 README、入门教程、生命周期/线程/借用对象及底层接口文档。
- [ ] 明确插件 ID、参数 ID、状态格式的兼容约定。
- [ ] 在主测 DAW 完整验证，在另一个宿主完成基本兼容性检查。
- [ ] 检查桥接分配、自动化曲线开销、多实例和不同块大小，不以未经测量的假设宣称实时性能。
- [ ] 记录版本、构建工具、宿主版本、验证步骤、结果及已知限制。

结束条件：其他开发者能按文档用 Kotlin 编写、构建并运行一个新效果器，使用参数、自动化和工程恢复，并能选择已有底层 Kotlin 接口。

## 后续版本候选（不阻塞第一版）

- 音符事件、事件 bus 与乐器开发。
- Kotlin GUI 选型、自定义编辑器接入与界面框架。
- 其他操作系统、Float64。
- 更多 VST3 可选接口及通用原生扩展机制。
- 按实际使用需求增加 DSL、代码生成、预设工具和更完整的性能基准。

## 进度维护方式

1. 实现变化时更新“当前实现概况”；阶段验收完成后再勾选对应项目。
2. 每次测试记录命令、日期和结果；宿主验证记录宿主版本与具体操作，不把单元测试当成 DAW 验证。
3. 未执行的验证明确标记未执行；失败项记录原因与后续动作。
4. 调整第一版范围时同步修改范围表和阶段清单，避免后续候选功能隐式成为发布门槛。
5. 更新核对日期；不因已有旧报告而宣称当前代码重新通过测试。
