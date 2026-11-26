# Android 可行性与云电脑环境审计报告（阶段 0）

> 本报告中的环境信息均为云电脑实测命令输出；构建要求来自 DSH Go 实际构建文件与任务书，不补充经验值。
> 无法在当前环境验证的事项明确标注，并列出需要用户提供的输入。

## 1. 云电脑环境实测

### 1.1 系统与硬件

| 项 | 实测值 |
|---|---|
| 操作系统 | Ubuntu 22.04.5 LTS（Jammy），x86_64 |
| 内核 | 6.6.95.bck.4-rc3-amd64 SMP |
| 主机名 | vefaas-...-sandbox |
| 内存 | 总计 3.9 GiB，无 Swap（Swap 0B） |
| 磁盘（/home/user 挂载点） | 容量 10T，已用 16G，可用约 10T |

### 1.2 已安装/缺失工具（实测）

| 工具 | 状态 | 实测细节 |
|---|---|---|
| git | 已装 | 2.34.1 |
| Java 运行时 | 已装但仅 JRE | OpenJDK 11.0.32；`/usr/lib/jvm/java-11-openjdk-amd64/bin` 只有 `java/keytool` 等，**无 javac**，不能编译 |
| JDK（完整开发包） | **缺失** | 无任何含 javac 的 JDK |
| Gradle | **缺失** | `gradle` 命令不存在 |
| Android SDK | **缺失** | `ANDROID_HOME/ANDROID_SDK_ROOT` 均为空；无 `~/Android`、`/usr/lib/android-sdk` |
| sdkmanager | **缺失** | 不在 PATH |
| adb | **缺失** | 不在 PATH |
| Kotlin 编译器 | **缺失** | 不在 PATH（Gradle 内可由插件提供，无需独立安装） |
| Flutter | 缺失（符合预期） | TaskWork 不使用 Flutter |
| Node.js | 已装 | v22（TaskWork 原生开发不需要，仅记录） |

### 1.3 网络

- `https://github.com` 返回 HTTP/2 200，可正常克隆（DSH、Phase 均已成功克隆）。
- `https://api.github.com` 返回 403（速率/访问限制）；不影响 git over https 克隆。
- DSH 构建文件已配置国内镜像：Gradle 发行版走腾讯云镜像，Maven 依赖默认走阿里云（google/central/gradle-plugin），对当前网络环境友好。

## 2. 构建工具链要求（来自 DSH 实测构建文件，作为 TaskWork 选型依据）

来源：`app/android/settings.gradle.kts`、`gradle-wrapper.properties`、`app/build.gradle.kts`。

| 组件 | DSH 使用版本 | 对 TaskWork 的参考 |
|---|---|---|
| Gradle | 9.3.1（wrapper，可自举下载） | TaskWork 同样用 Gradle Wrapper，无需预装系统 Gradle |
| Android Gradle Plugin | 9.1.0 | 阶段 1 建立项目时确定兼容版本 |
| Kotlin | 2.4.0 | 原生 Kotlin 栈 |
| JDK | 源码/目标兼容 Java 17 | **必须安装完整 JDK 17**（当前仅 JRE 11，不满足） |
| 最低 Android 版本 | DSH 为 minSdk 26 | TaskWork 按任务书定为 **minSdk 30（Android 11）** |

说明：以上为 DSH 已验证的版本组合，属可参照的事实；TaskWork 阶段 1 的最终版本号在建立工程时按兼容性确定，本报告不预设未经验证的数值。

## 3. 环境缺口与 Linux 构建方案

### 3.1 必须补齐的组件（当前缺失）

1. **完整 JDK（含 javac）**：构建文件要求 Java 17 级别，当前仅有 JRE 11，不满足编译。
2. **Android SDK command-line tools（sdkmanager）**：当前完全没有 Android SDK。
3. **Android 平台包与构建工具**：至少需要覆盖目标 compileSdk 的 platform 与对应 build-tools、platform-tools（含 adb）。具体版本号在阶段 1 工程文件确定后按其要求安装，本报告不臆造版本数字。
4. **Gradle**：通过项目自带 Gradle Wrapper 自举下载（参照 DSH 已用的 9.3.1 与镜像方式），不必系统预装。

### 3.2 建议的 Linux 构建流程（基于上述事实，非经验值）

1. 安装 JDK 17 并设置 `JAVA_HOME`，确认 `javac -version` 可用。
2. 安装 Android cmdline-tools，通过 sdkmanager 接受许可并安装 platform、build-tools、platform-tools；设置 `ANDROID_HOME`。
3. 在阶段 1 用 Gradle 初始化 TaskWork 原生工程（Kotlin + Compose），生成 Wrapper。
4. 配置与 DSH 同类的国内 Maven/Gradle 镜像以适配网络。
5. 命令行执行 Gradle 构建产出 APK；构建产物在阶段 8 再做签名与发布。

### 3.3 资源约束与风险（实测）

- **内存仅 3.9GB、无 Swap**：运行 Gradle/AGP 构建偏紧，且本机不适合再跑 Android 模拟器（emulator 内存开销大）。
- 因此云电脑承担**代码编写与 APK 构建**；真机测试与模拟器类验证另行安排，阶段 8 以真机为主。
- 具体 Gradle JVM 内存参数等调优项在阶段 1 实际构建时根据实测调整，本报告不预设数值。

## 4. Android API 级别与所需能力映射（源码印证）

| 能力 | 依赖的 Android API/机制 | 源码依据 | 版本要求 |
|---|---|---|---|
| 无障碍服务、节点读取、手势 | `AccessibilityService`、`canRetrieveWindowContent`、`canPerformGestures` | PhoneA11yService、Actuator、res/xml 配置 | 基础能力，TaskWork 最低 API 30 |
| 无障碍显示截图 | `takeScreenshot(DEFAULT_DISPLAY,...)` | ScreenShooter 83-91 行 | API 30（Android 11）起 |
| 窗口截图 | `takeScreenshotOfWindow(...)` | ScreenShooter 84-86 行 | API 34（Android 14）起 |
| 安全窗口错误码 | `ERROR_TAKE_SCREENSHOT_SECURE_WINDOW` | ScreenShooter 187 行 | API 34 |
| 无障碍 InputMethod（焦点输入） | `onCreateInputMethod` | PhoneA11yService 36-41 行 | API 33 |
| 节点 stateDescription | `AccessibilityNodeInfo.stateDescription` | TreeCapture convert | API 30 |
| 节点 heading | `isHeading` | TreeCapture convert | API 28 |

结论：任务书设定的 minSdk 30 可覆盖"显示截图 + 节点 + 手势"主路径；窗口截图等增强能力在 API 34+ 设备上自动启用，与 DSH 的版本分支设计一致。

## 5. 最小闭环（A–F）可行性判定

| 编号 | 验证点 | 技术可行性（源码依据） | 当前环境端到端状态 | 解锁条件 |
|---|---|---|---|---|
| A | 屏幕截图 | 成立：API30 takeScreenshot / API34 窗口截图 | 未验证 | 真机 + 无障碍授权 + Android SDK |
| B | 无障碍节点获取 | 成立：windows/convert，2000 节点上限 | 未验证 | 真机 + SDK |
| C | 点击/滑动 | 成立：节点/父节点/dispatchGesture | 未验证 | 真机 + SDK |
| D | 模型接收真实截图 | 客户端 JPEG（最长边 1300、质量 80）已具备 | 未验证 | 视觉模型 API Key + 真机截图 |
| E | 模型返回结构化动作 | 固定工具 Schema + 密封动作 + JSON 解析已具备 | 未验证 | 真实模型回复 |
| F | 重截图并判断成功 | 验证截图 + 指纹 + 不可验证判定已具备 | 未验证 | 真机 |

判定：**技术路线在源码层成立，但当前云电脑缺少 JDK/Android SDK，且没有 Android 真机与模型 API Key，无法在阶段 0 完成真实端到端闭环。** 本报告不宣称闭环已跑通。

## 6. 明确的阻塞项与需要用户提供的输入

以下为继续推进所必需、当前缺失且不能自行填值的输入：

1. **构建环境授权与安装确认**：是否允许在云电脑安装 JDK 17 与 Android SDK（cmdline-tools、platform、build-tools）。
2. **真机安排**：阶段 2 起需要一台 Android 11+ 真机（任务书优先 Android 14/15/16、目标 Android 16），用于无障碍与截图实测；当前云电脑无可用设备/模拟器条件。
3. **视觉模型选择与 API Key**：阶段 4 需要一个支持图片输入 + 结构化/工具调用的模型及其 API Key；任务书要求先做单模型闭环，但未指定具体厂商与 Key，需用户提供，不能代填。
4. **许可证决策**：见 `LICENSING.md` 第 7 节（Phase 授权 / AGPL 合规 / ML Kit 是否使用）。

## 7. 阶段 0 可行性总结

1. 云电脑网络与磁盘满足开发与构建需要，但**当前缺少 JDK、Android SDK、Gradle 等关键构建组件，且内存偏小、无真机**。
2. 所需 Android 能力（无障碍、截图、手势、节点、窗口截图）均有标准公开 API 与 DSH 源码印证，minSdk 30 的技术路线成立。
3. 在补齐工具链、真机与模型 Key 之前，最小闭环仅能做源码级确认，不能做真机/真模型的端到端验证。
4. 建议阶段 1 先补齐 JDK 17 与 Android SDK 并建立可编译的原生工程，再逐步进入无障碍与截图实测。
