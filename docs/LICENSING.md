# 许可证与授权核查报告（阶段 0）

> 本报告依据实际克隆的 DSH Go（`d15858a2`）与为核查而单独克隆的 Phase（指定提交 `c209f6f`）撰写。
> 凡无法从公开材料确认的授权，一律标注"未确认"，不臆测许可范围。

## 1. 结论摘要（先读）

1. DSH Go 主项目许可证为 **GNU AGPL-3.0**，强 copyleft。
2. 手机操控核心代码（含三个指定文件）**派生自 Phase**，而 Phase 应用代码本身**没有任何开源许可证**，默认"保留所有权利"；DSH Go 是凭**作者个人许可**使用。
3. 该个人许可是针对 DSH Go 的授权，**没有证据表明其延伸至 TaskWork 或任何第三方**。
4. 因此在取得 CikeSeven 针对 TaskWork 的**书面授权之前，禁止复制 Phase 派生代码**（含 DSH 中对应文件）。默认方案：TaskWork 用 Kotlin 独立重写，仅研究公开代码的架构与 API 用法。
5. DSH Go 的名称、Logo、吉祥物不在 AGPL 授权范围，TaskWork 不得使用。

## 2. DSH Go 主许可证：AGPL-3.0

实测证据：根目录 `LICENSE` 共 661 行，开头为：

```
GNU AFFERO GENERAL PUBLIC LICENSE
Version 3, 19 November 2007
```

全文为标准 AGPL-3.0 文本（第 1-2 行、第 63 行对 "This License" 的定义等）。

对 TaskWork 的含义（基于许可证文本本身）：

- 若复用 AGPL 覆盖的代码并分发，或通过网络向用户提供服务，需向使用者提供对应完整源码（含修改），且衍生作品须以相同许可发布，不得移除版权与许可声明。
- 强 copyleft 会传染到整个衍生作品，这与 TaskWork 未来可能的商业分发存在冲突，需法务评估。
- 品牌资产与吉祥物明确不在 AGPL 范围（见第 5 节）。

## 3. Phase 授权核查（重点）

### 3.1 DSH 第三方声明的记载

`THIRD_PARTY_NOTICES.md` 第 12-42 行"Phase（经作者许可使用）"表格载明：

| 项 | 记载内容 |
|---|---|
| 项目 | Phase，https://github.com/CikeSeven/phase（基于提交 `c209f6f`） |
| 版权人 | Copyright (c) 2026 CikeSeven |
| 许可 | **经作者许可使用**（非标准开源许可证名称） |
| 用途 | 无障碍读屏与操作、控制浮层、特权虚拟屏 |

声明原文（38-42 行）：

```text
Portions of the phone control feature are derived from Phase
(https://github.com/CikeSeven/phase), Copyright (c) 2026 CikeSeven,
used with the author's permission.
```

每个 Phase 派生源文件的第 1 行均有同样的 `Portions derived from Phase ... used with the author's permission.` 头部。

### 3.2 对 Phase 仓库的独立核查（提交 c209f6f）

为核实其原始许可证，单独克隆了 https://github.com/CikeSeven/phase 到 `phase-inspect/`。该克隆 HEAD 即 `c209f6f64b89e507380a81a2c0ac03d05826c1c4`（与 DSH 引用的 `c209f6f` 一致）。

实测结果：

1. **仓库根目录没有 LICENSE / COPYING 等项目许可证文件**；README（`相月（Phase）`）说明其为"尚未发布、初版建设阶段"的应用，也未给出代码许可。
2. 全仓搜索 `license*/copying*/notice*`，仅找到两个**第三方组件**的许可文件，均不覆盖 Phase 自身应用代码：
   - `android/app/src/main/assets/linux/NOTICE.txt`：内嵌 PRoot（GPL-2.0）、libtalloc（LGPL-3.0）等运行时组件的声明。
   - `assets/provider_logos/LICENSE`：LobeHub 的 MIT（厂商 Logo 素材）。
3. Phase 的 Kotlin 源码（`android/app/src/main/kotlin/app/xiangyue/phase/...`）**文件头没有任何版权或许可证声明**，直接以 `package` 开始。
4. 在 `AGENTS.md`、`docs/`、`DESIGN.md` 中检索 license/版权/授权/许可，未发现任何针对 Phase 应用代码的开源授权条款；命中的"授权"均指 Android 运行时权限/通道，而非代码许可。

法律性质判定（基于上述事实，不做额外推断）：Phase 应用代码在公开仓库中**未授予任何使用许可**，按默认版权规则属于"**保留所有权利（All Rights Reserved）**"。公众可以阅读，但不获得复制、修改、再分发或衍生的权利。DSH Go 的使用权来自作者的**单独个人许可**。

### 3.3 授权是否覆盖 TaskWork

- 现有公开材料只证明 CikeSeven 许可 DSH Go 使用 Phase，**未出现**面向其他项目或"任何第三方"的授权表述。
- 因此不能据现有材料认定 TaskWork 可复用 Phase 代码。该项属**未确认**，需要单独取得授权。

### 3.4 Phase 派生文件清单（来自 THIRD_PARTY_NOTICES 23-34 行）

下列 DSH 文件与 Phase 上游存在来源对应，在授权确认前均**不得直接复制**：

| DSH 文件 | Phase 上游 |
|---|---|
| `a11y/Actuator.kt` | accessibility/AccessibilityDriver.kt、vision/VisualDriver.kt |
| `a11y/ControlOverlay.kt` | accessibility/TaskOverlay.kt |
| `a11y/MainScreenDriver.kt` | accessibility/AccessibilityDriver.kt |
| `a11y/PhoneA11yService.kt` | accessibility/PhaseAccessibilityService.kt |
| `a11y/ScreenShooter.kt` | vision/VisualDriver.kt |
| `background/PrivilegedDisplayCore.kt`、`PrivilegedDisplayEntry.kt` | shizuku/ShizukuDeviceService.kt 等 |
| `background/PrivilegedProtocol.kt`、`background/ShizukuStarter.kt` | 对应失败码集合、ShizukuConnection.kt |
| `res/xml/phone_accessibility_service.xml` | accessibility_service.xml |

## 4. 其它第三方组件许可（实测自 THIRD_PARTY_NOTICES）

| 组件 | 许可证 | 与 TaskWork 关系 |
|---|---|---|
| PiPilot（同作者 CikeSeven） | MIT | 主要是 Flutter/Dart 聊天 UI，TaskWork 原生栈基本用不到 |
| DeepSeek Harness | MIT | DSH 运行时相关，TaskWork 不采用 |
| DS Bot | Apache-2.0（已修改） | Dart 侧逻辑/配色，不采用 |
| ds-harness-remote | MIT | 远程连接，TaskWork 明确禁止该方向 |
| DSHA、discourse_docker | MIT | 与手机操控无关 |
| Phosphor Icons | MIT；Material Icons | Apache-2.0 |
| JetBrains Mono | SIL OFL 1.1 | 字体 |
| 原生库（WebRTC、Conscrypt、Bouncy Castle、XZ for Java、flutter_webrtc 等） | BSD/Apache/Bouncy Castle/0BSD 等 | 多为 DSH 远程/运行时依赖，TaskWork 不引入 |
| Google ML Kit Text Recognition | 其专有条款（见文末 874 行起） | DSH 本地 OCR 使用；TaskWork 是否使用需另行评估 |
| Linux 运行时（PRoot/libtalloc/Ubuntu 包等） | GPL-2.0/LGPL 等 | TaskWork 不内嵌 Linux 运行时 |

说明：MIT/Apache/BSD 等宽松许可的组件，若 TaskWork 确实需要，可在**保留原始版权与许可声明**的前提下按其条款使用；但上表与手机操控核心相关者基本都在 Dart/Flutter 或被剔除方向，第一版不会复用。

## 5. 品牌与素材（ASSETS.md 实测）

`ASSETS.md` 第 3 行明确：DSH Go 源码虽以 AGPL-3.0 发布，但品牌与美术素材**不在 AGPL 授权范围**，版权归 ccch1mneyyy（DSH-TUI）所有，保留所有权利；并要求"以修改版或衍生作品身份再发布，请换成自己的名称和素材"。

受限素材包括：

- DSH Go 品牌标识（鱼尾与气泡）、启动图标。
- 吉祥物 Deepy 小鲸鱼、鲸娘表情。
- 鲸鱼尾巴图形（其中 DeepSeek 官方图标商标归 DeepSeek）。
- 官网首页、README 展示素材中的品牌图形。

因此 TaskWork：不使用 DSH Go 名称、Logo、吉祥物及任何品牌素材；自身名称、图标、视觉标识独立设计。

## 6. TaskWork 复用规则（执行口径）

在未取得新授权前，开发阶段强制执行：

1. **不复制**第 3.4 节列出的 Phase 派生文件，也不逐行翻译其代码（避免产生衍生作品）。
2. 允许阅读公开源码，理解其**思路、架构与对 Android 公开 API 的调用方式**，由开发者基于 Android 官方 API 文档独立编写 Kotlin 实现；记录重写来源与设计参考。
3. 若决定复用任何 AGPL 代码：保留版权/许可声明、履行源码提供与同许可发布义务，并先做合规评估。
4. 复用宽松许可（MIT/Apache/BSD）组件：保留版权与许可文本，登记来源。
5. 不使用 DSH 名称、Logo、吉祥物。
6. 建立独立的授权与来源登记表，任何"经授权复用"的代码单独记录授权凭证。

## 7. 需要用户/权利人确认的未决事项

以下事项现有资料无法确认，需补充，不能自行填值：

1. **是否、以及如何取得 CikeSeven（Phase 作者）针对 TaskWork 的书面授权**；若无法取得，则确认采用"完全独立重写、不复制 Phase 代码"的方案。
2. 若 TaskWork 计划以 AGPL 代码为基础并商业分发，需确认是否接受 AGPL 的源码开放与 copyleft 义务（需法务/用户决策）。
3. 是否使用 Google ML Kit 等带专有条款的组件（DSH 本地 OCR 依赖它），需用户确认后再定。

在以上事项明确前，本项目按"独立 Kotlin 重写 + 不复制 Phase 派生代码 + 自有品牌"的默认方案推进。
