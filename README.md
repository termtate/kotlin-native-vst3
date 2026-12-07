# Kotlin Native → VST3 最小骨架

第一版目标、当前实现情况、限制和分阶段验收清单见 [开发路线图](ROADMAP.md)。下文构建说明描述原始 C++ Gain → Kotlin DSP 示例；新 Kotlin Component/Controller 框架尚未接入该原生链路，进度以路线图为准。

Windows x64，Kotlin 2.2.20，Gradle 8.14.3。用 IDEA 打开本目录，选择 Gradle JVM 为 JDK 17 或 21，等待 Gradle 导入。Kotlin 源码位于 src/nativeMain/kotlin/Gain.kt。

链路：DAW → C++ VST3 Processor → 自动生成的 C API → Kotlin/Native DSP。
这里不使用 JVM / JNI。IDEA 负责 Kotlin 与 Gradle；C++ 用 Visual Studio 2022 Build Tools 编译。

## 首次构建

准备 JDK 17/21（JAVA_HOME）、Git、CMake >=3.25、Visual Studio 2022 的“使用 C++ 的桌面开发”工作负载和 Windows SDK。首次 Gradle 构建会下载 Kotlin/Native 工具链，需要网络。

在项目目录 PowerShell 执行：

```powershell
.\gradlew.bat linkReleaseSharedNative
git clone --branch v3.8.0_build_66 --recurse-submodules https://github.com/steinbergmedia/vst3sdk.git vendor/vst3sdk
cmake -S . -B build/vst3 -G "Visual Studio 17 2022" -A x64
cmake --build build/vst3 --config Release
```

Kotlin 产物：build/bin/native/releaseShared/gaincore.dll 和 gaincore_api.h。
VST3 bundle 通常位于 build/vst3/VST3/Release/KotlinGain.vst3；可递归查找 KotlinGain.vst3。gaincore.dll 会复制到插件二进制同目录。必须保留完整 bundle，不能只复制内部单个文件。

构建完成后，手动将完整 bundle 放入宿主支持的 VST3 扫描目录，重新扫描。项目不会自动安装插件或操作 DAW。

## 最小功能与验证

- 双声道 float32 音频；Gain 0～1，默认 1，不做增益提升。
- 没有自定义 GUI，通过 DAW 的插件参数面板调 Gain。
- 支持参数自动化与工程状态保存。当前自动化只取每个 block 最后一个值，没有逐采样自动化或平滑，快速调整可能产生点击声。
- 用相同音频比对 Gain=1（原电平）、0.5（约 -6.02 dB）、0（静音）；保存工程后重开检查参数恢复。
- Kotlin runtime 使用 GC，不能因为 DSP 循环没有显式分配就声称满足硬实时。初始化做预热，但音频线程首次进入 runtime 和 GC 暂停仍需测量。DLL 为避免后台 runtime 线程卸载问题保留至宿主退出；修改 DLL 前先退出宿主。
- 当前交付为源码骨架，未完成本机编译、SDK validator 或 DAW 运行验证，不是可发布成品。

## 阅读顺序

1. Gain.kt：借用宿主 float 指针，将每个 sample 乘以 gain。
2. build.gradle.kts：mingwX64 + sharedLib 生成 DLL 和 C 头文件。
3. plugin/Gain.cpp：独立 Processor / Controller、DLL 加载、参数与音频处理、状态序列化。
4. CMakeLists.txt：Steinberg SDK 构建 VST3 并打包 DLL。

C++ 使用 LoadLibraryExW + GetProcAddress 调用生成的 gaincore_symbols，避免 MSVC 直接链接 MinGW import library 的差异，也不依赖实验性的 @CName。

官方参考：
- https://kotlinlang.org/docs/native-dynamic-libraries.html
- https://github.com/steinbergmedia/vst3sdk

SDK 与 Kotlin/Native 的许可分别以各自上游文件为准。
