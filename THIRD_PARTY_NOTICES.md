# TaskWork 第三方组件与许可证声明（NOTICE）

- 应用：TaskWork（包名 `com.taskwork`）
- 本文件登记 TaskWork 直接依赖的第三方组件及其许可证。具体许可证文本以各项目官方仓库为准；
  下表为截至构建时的组件清单，版本统一在 `gradle/libs.versions.toml` 中管理。

## 一、打包进应用的组件（implementation）

下列组件均为 **Apache License 2.0**（以各项目官方仓库声明为准）。

| 组件 | 用途 |
|---|---|
| AndroidX Core KTX | 平台 Kotlin 扩展 |
| AndroidX Lifecycle（runtime / runtime-compose / viewmodel-compose） | 生命周期与 ViewModel |
| AndroidX Activity Compose | Compose Activity 承载 |
| Jetpack Compose（BOM / UI / Graphics / Material3 / Material Icons / Tooling） | 原生声明式 UI |
| AndroidX Navigation Compose | 页面导航 |
| AndroidX Room（runtime / ktx） | 本地数据库 |
| AndroidX DataStore Preferences | 偏好设置存储 |
| AndroidX Security Crypto | 安全存储支撑 |
| Kotlinx Coroutines | 协程并发 |
| Kotlinx Serialization JSON | JSON 序列化 |
| OkHttp + Logging Interceptor | HTTP / SSE 网络传输 |
| Retrofit + kotlinx-serialization converter | 已纳入依赖；当前网络层直接基于 OkHttp 实现，**未实际调用 Retrofit API** |
| MCP Kotlin SDK Client | 官方 Model Context Protocol Kotlin 多平台 SDK；远程 MCP 工具发现与调用（Apache License 2.0） |
| Ktor Client OkHttp | MCP Streamable HTTP 传输的 HTTP 引擎适配（Apache License 2.0） |

> 说明：Retrofit 虽在依赖清单中，但阶段 4 起网络与流式均由 OkHttp 直接实现，Retrofit 未被引用。
> 若后续确认不再需要，可在依赖清理时移除。

## 一·补充、本地 OCR（离线推理）

| 组件 | 版本 | 许可证 | 用途 |
|---|---|---|---|
| ONNX Runtime for Android | 1.31.1 | MIT | 在设备上执行 ONNX 推理图（本地 AAR，`app/libs/onnxruntime-android-1.31.1.aar`） |
| PP-OCRv5 mobile det（`det_ppocrv5_mobile.onnx`） | RapidOCR 打包版 v3.10.0 | Apache License 2.0 | 屏幕文本区域检测 |
| PP-OCRv5 mobile rec（`rec_ppocrv5_mobile.onnx`） | RapidOCR 打包版 v3.10.0 | Apache License 2.0 | 中英文文本行识别 |
| ppocrv5 字典（`ppocrv5_dict.txt`，18,383 字） | RapidOCR 打包版 v3.10.0 | Apache License 2.0 | CTC 解码字符表 |

下载来源（均由服务端 SHA-256 校验后入库）：

```text
https://www.modelscope.cn/models/RapidAI/RapidOCR/resolve/v3.10.0/onnx/PP-OCRv5/det/ch_PP-OCRv5_det_mobile.onnx
  SHA-256 4d97c44a20d30a81aad087d6a396b08f786c4635742afc391f6621f5c6ae78ae  (4,819,576 bytes)
https://www.modelscope.cn/models/RapidAI/RapidOCR/resolve/v3.10.0/onnx/PP-OCRv5/rec/ch_PP-OCRv5_rec_mobile.onnx
  SHA-256 5825fc7ebf84ae7a412be049820b4d86d77620f204a041697b0494669b1742c5  (16,631,306 bytes)
https://www.modelscope.cn/models/RapidAI/RapidOCR/resolve/v3.10.0/paddle/PP-OCRv5/rec/ch_PP-OCRv5_rec_mobile/ppocrv5_dict.txt
  SHA-256 d1979e9f794c464c0d2e0b70a7fe14dd978e9dc644c0e71f14158cdf8342af1b  (74,012 bytes)
https://repo1.maven.org/maven2/com/microsoft/onnxruntime/onnxruntime-android/1.31.1/onnxruntime-android-1.31.1.aar
  SHA-256 d4d50660300ed2c4f38ffdfd5ab5bfa3a22f995f282dda24f42ea3ea55467b49  (55,138,794 bytes)
```

说明：

1. 模型与字典仅用于**本机**文字检测/识别；OCR 结果不会因为识别本身离开设备，是否把文字或截图
   发给所选 AI 服务商仍由用户的「屏幕截图上传」设置和模型请求决定。
2. 推理前先应用 `PrivacyMask`：密码框、验证码、支付字段所在区域在本机涂黑后才进入识别流程。
3. 本应用不复制 PaddleOCR / RapidOCR 的源代码，只加载其公开发布的 ONNX 权重与字典文件。

## 一·补充二、离线语音（Vosk）

| 组件 | 版本 | 许可证 | 用途 |
|---|---|---|---|
| Vosk Android（`vosk-android-0.3.47.aar`） | 0.3.47 | Apache License 2.0 | 在设备上执行 Kaldi 流式识别（本地 AAR） |
| JNA（`jna-5.13.0.aar`） | 5.13.0 | Apache License 2.0 / LGPL 2.1 双许可（本项目按 Apache 2.0 使用） | Vosk 的 JNI 桥接 |
| `vosk-model-small-cn-0.22` | 0.22 | Apache License 2.0 | 中文离线声学/语言模型（解包后 68,292,271 bytes） |

下载来源（均由服务端 SHA-256 校验后入库）：

```text
https://maven.aliyun.com/repository/public/com/alphacephei/vosk-android/0.3.47/vosk-android-0.3.47.aar
  SHA-256 E3B82BB877753569F5E5F007807E4BC6165C34BA04E772D1DF93552AF0D27FFA  (12,297,565 bytes)
https://maven.aliyun.com/repository/public/net/java/dev/jna/jna/5.13.0/jna-5.13.0.aar
  SHA-256 3A03DAF5A7212201C3A9B44F734DFC9BABB3ADDCB5CBFA639F9F535E887925C0  (517,278 bytes)
https://alphacephei.com/vosk/models/vosk-model-small-cn-0.22.zip
  SHA-256 3AF8B0E7E0F835AE9D414CE5DF580237A3CFB08D586C9FBBB0F7FF29AD5B14BA  (43,898,754 bytes)
```

说明：

1. 语音识别完全在本机进行，录音不会上传给 TaskWork 或任何第三方；是否把识别出的文字发给所选 AI 服务商，
   与聊天/Agent 请求本身一致。
2. 模型首次使用时解包到应用私有目录（`getFilesDir()/speech/vosk-cn-small`）；清除应用数据会重新解包。
3. 系统语音识别（可选的「系统」模式）与朗读（TTS）由手机操作系统提供，不随 APK 分发。
## 二、仅用于测试的组件（不打包进发布产物）


| 组件 | 许可证 | 用途 |
|---|---|---|
| JUnit 4 | Eclipse Public License 1.0 | 单元测试框架 |
| Kotlinx Coroutines Test | Apache 2.0 | 协程测试调度 |
| AndroidX Test Ext JUnit | Apache 2.0 | 仪器测试 |
| AndroidX Espresso | Apache 2.0 | 仪器测试 |
| Compose UI Test（junit4 / manifest） | Apache 2.0 | Compose UI 测试 |

## 三、系统与平台

- 运行平台：Android（minSdk 30 / targetSdk 36），使用 Android 系统公开的 AccessibilityService、
  MediaProjection 之外的无障碍截图 API 等公开能力；不包含任何专有或来源不明的二进制代码。
- 字体、图标：使用 Compose / Material 自带资源与 Material Icons，未捆绑第三方字体。

## 四、声明

1. TaskWork 自身代码为 clean-room 独立编写，来源说明见 `docs/SOURCE_ORIGIN.md`。
2. 本应用不直接复制任何第三方组件的源码，依赖均通过 Gradle 以编译依赖方式引入。
3. 如某组件许可证信息与官方仓库不一致，以官方仓库为准；发现偏差可据此文件定位修正。


