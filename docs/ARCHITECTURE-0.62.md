# TaskWork 0.62.0 架构决策记录

## 状态

Accepted（代码边界已存在；本轮补充 Q 版角色资源、表情优先级测试与文档，不推翻执行内核）。

## 需求与边界

- 通用 Android 手机 Agent：理解自然语言、观察屏幕并操作常见 App，交付可核对结果。
- 百度地图仅是 MuMu 测试夹具；不为任何单一 App 建专用界面。
- 交互式手机任务必须先预览确认；执行结果与独立复核证据分开表达。
- 陪伴角色采用可爱 Q 版，但表现层不得改变执行状态、伪造动作或伪造复核。
- 高延迟可接受，不面向高强度游戏；登录、支付、发送、提交等敏感动作仍需明确确认。

## 当前结构

```mermaid
graph TD
    UI["ChatScreen / HomeScreen"] -->|"requestPhoneTask"| VM["ChatViewModel"]
    VM --> Preview["phonePreviewTask / PhoneTaskPreviewDialog"]
    Preview -->|"confirmPhoneTask"| VM
    VM --> Runner["AgentRunCoordinator（应用级单一任务）"]
    Runner --> Events["AgentEvent（含 Verification）"]
    Runner --> ResultMessage["结果消息 + 完成复核证据"]
    ResultMessage --> Card["PhoneTaskResultCard"]
    Events --> Card
    Events --> Persona["MascotPersona（仅展示）"]
    Persona --> Avatar["Q 版头像与 8 表情"]
    Runner --> Device["AccessibilityController / 目标 App"]
```

## ADR-062-01：交互式入口统一经过预览

**决定**：手动“手机操控”、快捷胶囊、自然语言发送后的 `ChatAgent` 路由、编辑重发和外部带入任务都通过 `ChatViewModel.requestPhoneTask` / `queuePhoneTaskPreview` / `openConversationAndPreview` 写入同一个 `PhoneTaskPreview`，由同一个预览弹窗确认。预览保存执行任务、用户原话、附件和“用户消息是否已存在”；自然语言路由取消时还原文字与附件。

**取舍**：多一次点击，换取统一的授权边界；避免快捷入口或模型路由绕过确认。受信任的非交互入口 `openConversationAndLaunch` 仍保留直接启动能力，不能把它误当成交互按钮。

## ADR-062-02：完成状态与独立复核证据分开

**决定**：`AgentRunCoordinator.appendResultMessage` 从 `AgentEvent.Verification` 写入“完成复核：通过/未通过 · Provider · model · feedback”；`PhoneTaskResultCard` 将该行解析为 `APPROVED / REJECTED / NOT_RECORDED`。

**取舍**：结果消息仍是当前跨层契约，优点是能兼容历史会话，缺点是文本解析不是长期结构化模型。后续可以新增结构化结果实体，但 UI 不得再把 `COMPLETED` 自动改写成“复核通过”；没有证据时显示“未记录”。

## ADR-062-03：Q 版表情只负责表现

**决定**：12 个表情使用同一位 Q 版角色的透明头像资源；`MascotAvatar` 以 `ContentScale.Fit` 完整显示。`MascotPersona` 的台词不发送给模型，也不进入设备执行器。

**取舍**：使用本地文案和固定表情能获得稳定、低延迟的陪伴感，但不会声称理解用户情绪。表情映射优先级为“安全确认 / 失败 / 复核未通过”先于“完成”，避免结果不可信时仍显示开心。

## ADR-062-04：不采用有残底的立绘

**决定**：新 Q 版头像与 12 表情通过 Alpha 校验后接入；成人角色稿、白底图以及带白边/黑边的全身去背候选不进入 App，首页继续沿用已有干净的 Q 版全身资源。

**取舍**：少换一次全身立绘，换取首页无残边的稳定效果。后续若重做全身资源，仍需在深色和奶油底上检查 Alpha 与发丝边缘。

## ADR-062-05：三层无进展制动（0.62.1–0.62.4）

**背景**：失败任务（读取 CPU 温度）在 0.62.0 耗尽 30 次模型请求才停；0.62.1 的页面级制动被「搜索框每次改词」骗过，仍耗尽预算。

**决定**：在 `PhoneAgent` 的每一步决策后串行检查三道独立的刹车，任意一道命中都以 `StopReason.NO_PROGRESS` 结束：

1. **动作签名级**（既有）：`MAX_REPEATED_ACTIONS = 5`，完全重复的动作签名。
2. **页面级**：`PageLoopDetector` 在最近 10 次观测中，当前页面出现 ≥4 次且窗口内不同页面数为 2–3 时判定「在少数页面来回震荡」。页面身份改用 `PageFingerprint` 的**结构指纹**——前台包名 + 活动窗口标题 + 元素数量 + 前 32 个节点的 `className:viewId:clickable:editable:scrollable` 哈希，**完全排除文字**。
3. **同字段改写级**：`InputRewriteDetector` 记录同一输入框的反复改写，并用 `ContentFingerprint`（非可编辑节点的文本/描述/checked/disabled）判断页面是否出现**没见过的新内容状态**；第 4 次仍无新状态则停止。

被动步骤（`Wait` / `Look` / `NoteAnswer` / `finish`）不计入，`NoteAnswer` 会重置页面窗口。

**取舍**：结构指纹牺牲了「同一页面文字变化即新页面」的敏感度，换取不被输入框改写欺骗；代价是同一页面上真正靠文字变化的进展只能由内容指纹与改写计数来体现。`NO_PROGRESS` 与 `BUDGET` 都是「没有完成」，但前者说明「页面没有新进展」，后者说明「预算耗尽」，不能合并成同一个状态。

**验证**：0.62.1 真机未命中（31 步 / 30 次请求）；0.62.2 真机第 5 步命中；0.62.4 真机第 6 步命中并显示 `SAD`。三层制动的误报边界（同一页多字段填写、列表频繁刷新、加载动画拼字）尚未用真实表单验证。

## ADR-062-06：停止态必须传导到角色语气

**背景**：0.62.2 结果卡已是 `NO_PROGRESS`，任务记录卡的角色仍在说中性俏皮台词，情绪与事实不一致。

**决定**：`TaskPlanSummary` 增加 `stopped`（`AgentEvent.Ended` 时 `!result.completed`，持久化摘要同理）；`ChatScreen` 在完成/失败计数之后追加 `!running && plan.stopped -> SAD`；`MascotPersona.expressionForMessage` 增加「没有进展 / NO_PROGRESS / 继续空转」→ `SAD`。角色的语气由**运行事实**驱动，而不是由「有没有失败步数」驱动——预算刹车和无进展刹车都可能一步失败都没有。

**取舍**：停止态统一收敛到 `SAD`，不做更细的「委屈 / 沮丧 / 生气」分级，避免表现层自己发明状态；代价是不同停止原因在语气上不可区分。

## ADR-062-07：英文手机任务的路由边界

**背景**：0.62.3 真机上，`Open Settings and read the CPU temperature in Celsius` 被模型当成 Windows 电脑问题直接回答，未进入统一预览。执行器的屏幕文本是中文，但用户目标可以是英文。

**决定**：两层同时修：
- `ChatAgent.systemPrompt` 明确「执行器运行在用户当前这台 Android 手机上」，英文手机目标同样调用 `phone_task`，不得解释为电脑操作。
- `PhoneTaskIntent` 增加英文动作词与英文设备名词的组合判定，`looksLikePhoneTask` 与 `looksLikeStrongPhoneTask` 都支持；纯英文知识问答（`What is a CPU temperature?`、`Explain how Android settings work`）仍留在聊天。

**取舍**：本地强信号只做「明确设备动作 + 明确设备对象」的组合，不用单个英文动词触发，避免 `read` / `open` 这类泛动词劫持正常英文问答。模型仍是主路由，本地信号只在模型判为 `CHAT` 时兜底。

## 风险与验证

- 当前结果卡仍解析文本；单元测试覆盖“复核通过、未通过、未记录”和 Markdown 清理，但不等于真机完成了一次新的成功任务。
- 新增 `MascotPersonaTest` 用例锁定：`COMPLETED + 复核未通过` 不显示开心；`COMPLETED + 复核通过` 保持开心。
- Debug/Release 编译成功；0.62.4 为 108 套件 / 790 用例全部通过，Release APK 已安装到 MuMu（`versionCode=131`，SHA-256 `842B58213B5529769211CF38432F5772AFFF60C4F3E6E8A6F43E75BA21AF3E07`）。
- 0.62.6 为 108 套件 / 798 用例全部通过；Release APK 已安装到 MuMu（`versionCode=133`，213,801,256 bytes，SHA-256 `8DA5AE13FE26CCAEA377FBB5030A22D7FC2A6DD02C756F931FA7CFE5A9242E75`）。真机截图覆盖悬浮问候、空态时段问候、自动眨眼、点击换脸换话和 11 点档“在听”状态；逐时段视觉核对仍未完成。
- 首页、空聊天页、表情切换、快捷预览、自然语言预览和取消还原均已截图；取消后没有 `AgentTaskService`。
- 发布记录见 `docs/GENERAL-APP-AGENT-0.62.md`，截图与 XML 位于 `TaskWork-test/tw062_*`、`tw0621_*`、`tw0622_*`、`tw0623_*`、`tw0624_*`。
- 已完成两条低风险端到端任务：读取当前 Wi‑Fi 名称（3 步、复核通过）和开启深色主题（5 步、复核通过）；写任务已录屏并在验收后恢复主题。
- 失败路径已在 0.62.4 真机取得可复核结果：同一不可完成任务在第 6 步以 `NO_PROGRESS` 停止，`复核 未记录`，`content-desc=任务状态：SAD`。
- 系统状态与 UI 证据相互独立：深色主题任务同时核对 Settings 开关 `checked=true`、`Night mode: yes`、结果卡复核证据和录屏。
- 完整测试、Release 构建和 MuMu 截图只证明其各自范围，不外推为“所有 App 都能操作”；仍未覆盖写入后的失败矩阵、登录、支付或提交类流程。
- 三层无进展制动只在「少数页面震荡」和「同字段反复改写」两类真机场景验证过；同一页多字段填写、列表刷新和加载动画尚未验证，不能据此声称零误报。
- 回退角色资源时可独立替换；回退预览模型时必须同步恢复 `ChatScreen` 的消费类型，不能只把 `PhoneTaskPreview` 改回 String。回退 `TaskPlanSummary` 时必须同时处理 `stopped` 的持久化与 UI 消费，否则停止态会重新变成中性表情。
## ADR-062-08：表情是表现层的单一事实来源，状态优先于情绪

## Status
Accepted（0.62.5）

## Context

角色已从 8 个表情扩到 12 个，并新增空态轮换与顶栏状态文案。风险不在于「图够不够可爱」，而在于三处容易分裂：表情枚举与 drawable 对不上、台词与表情错位、停止/失败态被更「讨喜」的表情覆盖。用户在真机上看的是同一张脸在不同状态下的变化，任何一处错位都会让角色显得随机而不是「活着」。

## Decision

- 一个表情 = 一个枚举 = 一个 drawable = 一组台词。MascotExpression 携带资源，MascotPersona.quotes 用 getValue 强取，缺台词直接失败，不允许静默回退到中性。
- 空态轮换用 idleExpressions 作为唯一列表，表情与同一索引的台词一起切换，避免「换脸不换话」。
- 状态优先级固定：复核未通过 / 失败 / 停止 > 完成 > 运行中 > 闲聊。新增 SMUG 只在「完成且有过重计划」时出现，stopped 仍然压过 completed。
- 台词只属于表现层，不发给模型或执行器；台词不得宣称设备动作或复核结果。

## Alternatives Considered

- **按消息文本自由挑表情**：现有 xpressionForMessage 继续用，但只作为「没有计划摘要时」的兜底；它无法表达「完成但绕路」这种计划级事实。
- **把台词交给模型生成**：会让语气随模型波动，还可能编造动作，放弃。
- **只加图不加台词与状态**：用户在真机上只会看到同一句「在线」，图再可爱也不像活人。

## Consequences

- 正向：状态、表情、台词一一对应；新增表情的接入成本固定为「一张图 + 一组台词 + 一个枚举」。
- 负向：枚举与资源的耦合更硬，删图会直接编译失败——这是有意为之。
- 验证方式：MascotPersonaTest 锁定空态轮换与台词数量，真机按 	w0625_* 逐张核对；SMUG 的完成态映射仍缺一次真实绕路任务做端到端证据。

## ADR-062-09：陪伴台词与任务台词分池（0.62.6）

## Status
Accepted（0.62.6）

## Context

0.62.5 的台词池只按表情分组，空聊天和普通聊天的点击轮换会抽出 WINK 的「我去看一眼屏幕」。此时没有确认任务、也没有设备执行器在跑，表现层却暗示了动作已经开始；这违反「角色不宣称未发生的动作」，也让用户误以为后台在操作手机。与此同时，用户把优先级转到「人物陪伴」：希望角色能按时间打招呼、接住用户的疲惫/晚安/在吗、自己眨眼，并且点击时持续有新台词。

## Decision

- `MascotPersona.quotes` 保留给任务状态和运行态，只在这些语义下使用。
- 新增 `MascotPersona.companionQuotes`，覆盖 8 个空态/闲聊表情，只写陪伴、打气、撒娇和轻吐槽，不写「完成」「复核」「正在」「已经」「我去」等动作或结果断言。
- 对话陪伴条只有在 `semantic == PLAYFUL`（普通闲聊）时读取 `companionQuotes`；`THINKING / DELIGHTED / SAD / SURPRISED` 等任务语义仍走任务台词。
- 新增 `momentForHour(hour)` 与 `companionMoments(hour)`，按 05–08、09–11、12–13、14–17、18–21、22–23、00–04 七个时段生成时段问候，再接 10 条日常陪伴片段。
- 空聊天首次进入显示时段问候；点击人物或台词后进入 8 个 idle 表情轮换。大角色呼吸、轻摆、眨眼与悬浮角色主动问候都只属于表现层。
- 本地情绪回声 `reactionToUserMessage` 只判断关键词，不调用模型；「累/谢谢/晚安/早安/在吗/笑/加油」可触发对应表情与台词。

## Alternatives Considered

- **给每条表情只加更多台词**：无法阻止空闲场景抽到任务执行句，问题仍会复现。
- **让模型生成陪伴台词**：会产生延迟、成本和不可控的事实断言，放弃。
- **所有场景共用一套安全台词**：会削弱任务运行、完成和失败时的状态区分，放弃。

## Consequences

- 正向：普通聊天不再暗示未确认的屏幕动作；任务态仍能保留「探路 / 复核 / 停止」等明确语气。
- 正向：陪伴内容与任务状态解耦，后续可以继续扩写 `companionQuotes` 而不触碰执行语义。
- 负向：台词维护从一套变成两套，新增表情需要同时检查两个池是否都有内容；未映射的表情回退到任务台词池。
- 验证：`MascotPersonaTest` 新增 `idle companion copy never claims a task action`，逐条拒绝「完成 / 复核 / 步骤 / 正在 / 已经 / 我去 / 盯着」；0.62.6 共 108 套件 / 798 用例通过。真机已核对时段问候、自动眨眼、点击换脸换话、悬浮问候和时段状态标签；逐时段和关闭系统动画仍需单独核对。
## ADR-062-10：问候池按分钟取词，摸头只做本地表现（0.62.7）

## Status

Accepted

## Context

0.62.6 的时段问候只有一句，同一时段反复打开会重复同一句话；首页全身立绘完全静态；空态大角色只能单击，缺少“被回应”的触感。用户把优先级放在人物陪伴，功能边角问题后置。

## Decision

- `momentsForHour(hour)` 为每个时段提供 3 条问候，`momentForHour(hour, minute)` 用分钟数取词；空聊天和悬浮角色传入实际分钟。
- 首页 `HomeHero` 的全身立绘加入 2.6 秒呼吸和 3.4 秒轻摆，读取系统 `ANIMATOR_DURATION_SCALE`，关闭动画时静态。
- 空态大角色使用 `combinedClickable`：单击换表情/台词，长按触发 `patReaction` 的 5 条本地反应，状态临时显示“被摸到了”，2.8 秒恢复。
- `reactionToUserMessage` 增加无聊、开心、饿、加班、周末、生气、失败、想你等本地关键词分支，全部只做表现层回声。

## Alternatives Considered

- **继续每时段一句话**：无法解决重复感，放弃。
- **让模型生成问候和摸头反应**：增加延迟与不可控断言，放弃。
- **给悬浮小头像也接长按**：与拖拽手势冲突，容易吞掉拖动；先只做空态大头像，保留悬浮的点击轮换。
- **用新全身立绘替换首页图**：当前去背候选仍有残边，不能把半成品当正式资产，继续使用既有母版。

## Consequences

- 正向：同一时段多次进入会有不同问候；首页角色有持续微动；长按给用户一个“摸到角色”的即时反馈。
- 正向：所有新增内容仍是本地表现层，不进入模型请求、设备执行或任务结果。
- 负向：问候池和摸头池需要同步维护；新增时段或表情时容易漏写文案，已由单测覆盖“非空、不重复、不宣称任务”。
- 验证：0.62.7 共 108 套件 / 800 用例通过；Release APK `versionCode=134`、213,801,260 bytes、SHA-256 `71C1146A089E0F8898A5AE9369C3E25A6D81DA988F00AE5D2F998A1D691EE72D`，已安装到 MuMu。真机核对 14:02 问候、摸头反应与首页全身角色；逐时段和关闭动画仍未逐项核对。
## ADR-062-11：悬浮摸头复用点击/拖拽手势，首页 Hero 用独立短句（0.62.8）

## Status

Accepted

## Context

0.62.7 的空态大角色已经支持长按摸头，但首页悬浮小头像仍然只能点击和拖动。用户把陪伴优先级继续前置，希望首页 Hero 也像“在陪着”，同时不能把首页改成高装饰插画页。悬浮头像已有 `detectDragGestures`，直接叠加 `detectTapGestures` 会互相吞事件。

## Decision

- 悬浮头像把 `.clickable` 换成 `.combinedClickable`：单击换表情/台词，长按触发 `patReaction`，2.8 秒后收起；拖拽继续由原有 `detectDragGestures` 处理。
- 拖动超过触摸阈值会取消点击/长按，松手后仍贴边回弹；不新增第二套手动指针协程。
- 首页 Hero 新增 `MascotPersona.presenceLine(hour)` 七时段短句，在副标题下方以绿点 + 一句带引号短句展示；它不复用悬浮角色的 21 条问候，避免同屏重复同一句。
- Hero 的呼吸/轻摆保留，不增加卡片、插画或整页装饰。

## Alternatives Considered

- **在悬浮头像上叠加 `detectTapGestures`**：与拖拽手势竞争，容易吞掉拖动或长按，放弃。
- **手写 `awaitEachGesture` 统一识别点击/长按/拖拽**：可控但复杂度和回归风险更高；`combinedClickable` 已验证可用，暂不引入。
- **首页 Hero 复用 21 条问候**：会与悬浮角色的问候重复，且长句会挤压 CTA，放弃。
- **给 Hero 加强气泡覆盖角色**：会遮挡面部或按钮，破坏克制版式，放弃；改为一行短句。

## Consequences

- 正向：悬浮头像与空态大角色拥有同一套“被摸到”的反应；点击、长按、拖拽三者可共存。
- 正向：首页 Hero 有一句随时段变化的“在场感”，但不增加新的卡片层级。
- 负向：Hero 短句和 21 条问候是两套文案，新增时段需要同时维护；已由单测锁定 7 条非空、短句、不宣称任务。
- 验证：0.62.8 共 108 套件 / 801 用例通过；Release APK `versionCode=135`、213,801,260 bytes、SHA-256 `ADAD73A5CE2299708DED26B5F028819AB7E11F504889AB02B8AF18569ADE132A`，已安装到 MuMu。真机核对 14:27 Hero 短句、悬浮长按、拖动和单击。
## ADR-062-12：用新版 Q 版全身替换首页 Hero，保留旧图可回退（0.62.9）

## Status

Accepted

## Context

0.62.8 的 `mascot_full.png` 为 647×1400、约 5 头身，腿长脸窄，和用户反复强调的“可爱 Q 版陪伴形象”仍有差距。用户已选择 Seedream 5.5，并要求实际推进而不是继续只改代码。此前通用抠图在全身图上出现白斑或黑边，不能直接沿用。

## Decision

- 用 `image_edit` + `seedream_5.5`，以既有透明头像和旧全身立绘为身份参考，生成 1152×2048 的约 2.5–3 头身绿幕立绘。
- 不使用通用抠图；用确定性绿幕处理：边框取背景色、RGB 距离 + 绿色主导生成 Alpha、边缘 despill、1px 腐蚀、按包围盒裁切。输出 794×1491 RGBA。
- 只替换 `res/drawable-nodpi/mascot_full.png`；`MascotFullBody`、HomeHero 的 226–246dp 高度、呼吸/轻摆逻辑不变。旧图不包含在公开仓库。
- 不重做头像/12 表情；聊天页与悬浮头像继续使用 0.62.8 的表情组。

## Alternatives Considered

- **继续用 MediaKit 通用去背**：此前全身图出现白斑/黑边，双掩膜交集仍有残边；本次绿幕对比度高，确定性处理更可控，放弃通用抠图。
- **直接用 `image_gen` 透明输出**：无法实传两个身份母版，角色脸和服装容易漂移，放弃。
- **同时重做头像和表情 sheet**：会扩大本轮范围，且新表情需要重新切图、命名和接入；先验证全身在首页的实际比例，再决定是否做同源头像。
- **保留旧 5 头身立绘**：与用户审美方向冲突，放弃。

## Consequences

- 正向：首页 Hero 变成头大身小、圆脸短腿的 Q 版形象，和“陪伴型”目标一致；不挤压 CTA，不需要改布局。
- 正向：旧图保留备份，可回退；绿幕处理可重复、无外部模型依赖。
- 负向：新全身与旧头像有轻微画风差异；全分辨率深色底仍有极淡边缘线，App 尺寸不可见。若要做同源头像/表情，需要下一轮单独生成与切图。
- 验证：0.62.9 共 108 套件 / 801 用例通过；Release APK `versionCode=136`、214,000,224 bytes、SHA-256 `5F256AF7BADB3623201A5733F3553B9DD7AC961B016DF5F61AE24CA5E499E89D`，已安装到 MuMu。真机核对 14:42 首页与 14:43 聊天空态；新版立绘未遮挡 CTA，Hero 短句正常。
## ADR-062-13：用 4×4 同源表情总表统一头像，并把表情扩到 16 个（0.62.10）

## Status

Accepted

## Context

0.62.9 只替换了首页全身立绘，聊天头像和 12 表情仍是 0.62.8 的旧画风，用户能直接看到两种脸型/发型差异。用户确认新版全身方向正确，并要求继续增加表情和对话，让角色更活。

## Decision

- 以 0.62.9 新版全身立绘为唯一身份基准，旧头像仅用于核对五官，生成 4×4 共 16 格的胸像总表；实际输出 1536×1536、每格 384×384。
- 16 格包含旧 12 表情和 4 个新表情（LAUGH / SHY / CURIOUS / MISCHIEF）；12 个旧文件名原位替换，4 个新增 drawable。
- 每格独立做确定性绿幕去背、despill、Alpha 腐蚀、裁切，再放入 512×512 透明画布；neutral 放大为 768×768 的 `mascot_avatar.png`。
- 切片后发现 cheer 底部带入相邻格的一小段 ahoge；用 8 邻域连通域只保留最大主体，清掉碎发后重新构建。旧头像组不包含在公开仓库。
- `MascotPersona` 扩到 16 表情：每个新表情 8 条任务台词 + 8 条陪伴台词；`idleExpressions` 12 个、`chatterExpressions` 10 个、`patReaction` 8 条；`statusLabel` 增加四个新状态。
- 首页布局、任务执行、无障碍服务和手机操控链路不改。

## Alternatives Considered

- **只生成 4 个新表情，保留旧 12 个**：头像仍会与首页全身不一致，放弃。
- **逐张生成 16 个 768×768 头像**：可控但调用次数多、身份漂移风险大；4×4 总表一次成型，便于统一，采用总表方案。
- **继续用旧 12 表情 + 新全身**：用户已经明确看出画风差异，不符合本轮目标，放弃。
- **用通用抠图处理总表**：此前全身图出现白斑/黑边；逐格绿幕处理更可控，采用确定性方案。
- **直接保留切片底部的碎发**：会在聊天头像下缘露出红线，实际截图已复现；用连通域清理，不靠裁边掩盖。

## Consequences

- 正向：首页全身、头部头像、聊天空态和悬浮头像现在是同一套 Q 版身份；新增四个表情让“笑、害羞、好奇、小坏笑”可直接出现。
- 正向：每个新表情都有独立台词池，不依赖模型生成；摸头和情绪回声也有新表情可用。
- 负向：总表单格只有 384×384，放大到 512×512 后不如 768 母版锐利；若要求更高清，需要下一轮分批生成 768 单格。
- 负向：新增 4 个枚举值后，`statusLabel` 必须穷举；新增 idle 表情必须同时写 `companionQuotes`，否则单测会失败；已用测试锁定。
- 验证：0.62.10 共 108 套件 / 801 用例通过；Release APK `versionCode=137`、214,086,556 bytes、SHA-256 `B949A45BE7B199D6B37C986C8B438885197321E9F6789CC67EEFEA7E9E5CFFE7`，已安装到 MuMu。真机核对首页、聊天空态、LAUGH/SHY/CURIOUS/MISCHIEF 和悬浮摸头第一条；其余表情与 7 条摸头反应由单测覆盖，未逐张截图。
## ADR-062-14：任务运行态表情分层与悬浮双击（0.62.11）

## Status

Accepted

## Context

0.62.10 的 16 表情已经统一，但任务卡运行中始终显示 `WINK`，缺少“思考 → 改线 → 打气”的变化；悬浮头像只有单击和长按，用户想要更轻的一次互动。任务卡的表情选择原先散在 `ChatScreen` 的 `when` 里，新增状态时容易漏掉优先级。

## Decision

- 把任务卡表情选择抽成 `MascotPersona.expressionForTask(...)`，完成/复核/失败优先，运行态再分 `THINKING / CURIOUS / CHEER`；`ChatScreen` 只传参，不再维护第二套 `when`。
- 运行中 0 步用 `THINKING`，改过路线用 `CURIOUS`，正常运行用 `CHEER`；暂停仍用 `SURPRISED`，停止用 `SAD`。
- 悬浮 `CompanionWidget` 增加 `onDoubleClick`，使用 8 条 `doubleTapReaction`；单击、长按、拖拽全部保留。
- 气泡超时从监听 `patTick` 改为监听 `patMoment`，让摸头和双击共享 2.8 秒收起逻辑。
- 新增两条单测：双击 8 条独立且不冒充任务；任务状态 10 种分支的优先级。

## Alternatives Considered

- **继续在 `ChatScreen` 里写 `when`**：改动少，但任务状态会继续散在 UI，新增分支容易破坏完成/失败优先级；抽函数并单测更稳。
- **运行中继续用 `WINK`**：少改一处，但“在听”不符合持续执行；改成分层后更像在干活。
- **双击复用摸头反应**：代码更少，但双击和长按失去手势差异；单独 8 条更符合“轻互动”。
- **双击时也走单击换台词**：会让一次双击产生两次状态变化，气泡和表情可能闪；只走双击分支，单击仍由系统判定后触发。

## Consequences

- 正向：任务运行中能出现“正在想 / 好奇 / 有干劲”，比固定 `WINK` 更有生命感；完成与失败优先级由单测锁住。
- 正向：悬浮头像现在有单击、双击、长按三种不同反馈，手势区分清楚。
- 负向：`combinedClickable` 的单击会等待双击判定窗口，单次点击比原来略慢；这是系统手势语义。
- 负向：运行态新表情尚未真机截图；当前无障碍服务未连接，只能由单测覆盖。
- 验证：0.62.11 / 138，APK 214,086,556 bytes，SHA-256 `6D8C51A86C09CD214F708CE55DB74001E8CF516D5D61602D5A3551557933B868`，108 套件 / 803 用例通过；真机验证双击 `LAUGH` 与长按 `DELIGHTED` 共存。
## ADR-062-15：任务阶段抽象、节点主动台词与任务卡短动效（0.62.12）

## Status

Accepted

## Context

0.62.11 已经让任务卡按完成、失败、暂停、运行等状态换表情，但表情仍是静态的：任务起步没有开场句，运行中没有“我在看屏幕”的主动反馈，暂停/失败也没有明显的身体动作。用户明确要求先优化人物陪伴，让角色在任务节点“活起来”，而不是只做状态显示。

如果继续在 `ChatScreen` 里按 `running/paused/completed/failed` 组合写 `when`，每新增一个节点就要同时改表情、台词和动画三处，容易破坏“完成/失败”优先级；如果交给模型生成任务节点台词，会增加延迟和不可控断言，也不适合当前本地表现层。

## Decision

- 在 `MascotPersona` 中抽出 `TaskCompanionPhase`：`IDLE / STARTING / RUNNING / REPLANNING / PAUSED / COMPLETED / DETOUR / FAILED / FAILED_SEVERE / STOPPED`。
- `phaseForTask(...)` 统一任务状态到阶段的优先级；`expressionForPhase(...)` 负责阶段到表情；`expressionForTask(...)` 委托 phase，保留原测试接口，避免 UI 与人格层各维护一套映射。
- 新增 `taskBeat(phase, seed)`：每个阶段 3 条本地主动台词，`IDLE` 返回 null；`STARTING` 的主动气泡固定 `CHEER`，气泡收起后静态回到 `THINKING`。
- `TaskPlanPanel` 只在阶段变化时播 2.8 秒主动气泡；初次进入已完成历史不播“刚完成”假气泡，初次 `STARTING` 允许播“出发”气泡。
- 任务卡 54dp 头像增加短动效：完成/绕路放大弹回，失败/停止下沉缩身，起步/运行/改线短促弹一下，暂停歪头；不改卡片布局。
- 不改任务执行器、无障碍服务、任务计划数据与首页布局；所有新增内容只做表现层。

## Alternatives Considered

- **继续在 `ChatScreen` 中写状态 `when`**：改动少，但阶段、表情、台词、动画会继续散在 UI，新增节点容易破坏优先级；抽 phase 并单测更稳。
- **让模型生成任务节点台词**：会增加请求延迟，且模型可能说出未发生的完成/复核结论；本地 `taskBeat` 更可控。
- **始终显示同一句“我在看屏幕”**：实现简单，但不同节点没有差异，用户会觉得是死循环；按阶段分池更有生命感。
- **给整个任务卡加动画**：会改变布局和点击区域，风险高；只动 54dp 头像，保持卡片稳定。
- **开场句一直保留到任务结束**：会覆盖运行/失败等更重要的阶段；只保留 2.8 秒，再回到静态状态。

## Consequences

- 正向：任务卡现在有“起步—运行—暂停—完成/失败—停止”的阶段语言和身体反应，人物不再只是换脸。
- 正向：阶段优先级由 `phaseForTask` 单测锁定，完成/失败不会被运行态台词盖掉。
- 正向：动画只作用头像，任务卡布局、步骤列表和确认按钮都不动，回归面小。
- 负向：阶段、表情、台词、动画是四层映射，新增阶段需要同时补枚举、`expressionForPhase`、`taskBeat` 和动效分支。
- 负向：真实任务从 `STARTING` 进入 `RUNNING` 很快时，开场“出发”气泡会被运行台词替换；本轮真机只抓到 `RUNNING` 台词。若要让开场句稳定可见，需要下一轮增加最短停留时间。
- 验证：0.62.12 / 139，APK 214,102,940 bytes，SHA-256 `59D11568F912A1355A1F5EFB59CB9AD07E570B2FA532A7D34AF57D5AE8A29163`，108 套件 / 805 用例通过；真机拿到 `RUNNING`“别急，我盯着屏幕呢。”、`PAUSED` `SURPRISED`、`FAILED_SEVERE` `ANGRY` +“这里一直不通，我不硬来。”三段证据。完成态、绕路完成态与逐帧动效仍未验证。
## ADR-062-16：任务卡露出、开场气泡最短停留与完成卡保留（0.62.13）

## Status

Accepted

## Context

0.62.12 的任务阶段抽象已经能把“起步、运行、暂停、完成、失败、停止”映射为表情和主动台词，但真实任务暴露了三个时序问题：

- 第 1 步通常在一开始后几百毫秒内到达，`TaskPlanPanel` 首次组合时阶段可能已经是 `RUNNING`，`STARTING` 首帧不存在，开场“出发”被直接跳过。
- 任务卡是 `LazyColumn` 的第 0 项，发送任务后 `autoFollow` 仍然把列表滚到末条；任务卡、开场气泡和步骤条都在视口之外，用户只看到顶栏“停止任务”。
- 运行结束后协调器清空事件缓冲，`ChatViewModel` 无条件写入空列表，任务卡从聊天里消失；角色在完成节点的 `DELIGHTED` 和完成台词没有稳定落点。

如果只把“开场气泡 2.8 秒”写进 `LaunchedEffect(taskPhase)`，阶段变化会取消计时；如果只保留卡片不处理滚动，完成卡仍然在屏幕外；如果为了看卡片把任务卡改成常驻悬浮层，会遮挡聊天输入和结果。需要一个小范围的时序决定，而不是重做任务页。

## Decision

- `TaskPlanPanel` 把主动气泡的**设置**与**清除**拆成两个 effect：`LaunchedEffect(taskPhase)` 负责阶段进入时设置，独立 `LaunchedEffect(taskBeat)` 负责 2.8 秒后清除；阶段变化不取消当前 beat 的计时。
- `keepStarting` 在 `STARTING → RUNNING/REPLANNING` 时保留仍在显示的开场 beat，不让第 1 步的 `RUNNING` 台词立刻覆盖。
- 新增 `observedRunning` 上升沿：新任务开始且 `plan.stepCount <= 1` 时主动播一次 `STARTING` beat，即使首次组合已经看到第 1 步；`stepCount > 1` 的恢复任务不补播，避免伪造开场。
- `ChatScreen` 在任务从“未运行”进入“运行”时做一次 260ms 延迟的 `animateScrollToItem(0)`，并关闭 `autoFollow`；只在开始执行一次，不跟随每个步骤把用户拽回顶部。
- `ChatViewModel` 在运行结束时保留最后一次非空 `events`，让 `TaskPlanPanel` 仍能构建完成计划并显示完成卡；新任务、切换会话、删除会话仍显式清空。

## Alternatives Considered

- **把任务卡做成吸顶/悬浮层**：任何时候都可见，但会长期占用聊天视口，遮挡输入区或结果卡，且改变点击层级；当前用户只需要在任务开始和完成时看到人物，不需要常驻。
- **把任务时间线移到列表底部**：`autoFollow` 天然可见，但会破坏“先任务、后对话”的阅读顺序，也会把结果卡推到任务卡下面；不符合用户参考图里的任务卡在上、聊天在下的结构。
- **每个步骤都滚到任务卡**：用户看不到后续结果，且自动滚动会打断阅读；只做开始一次。
- **把事件行持久化到数据库**：能跨进程重启保留任务卡，但需要新表、迁移和清理策略，超出本轮表现层范围；当前会话内保留已解决主要问题。
- **把开场句写死到任务卡静态文案里**：最简单，但会让暂停、失败、完成时仍然显示“出发”；只应作为一次性 beat。

## Consequences

- 正向：开场“先看清屏幕，再动手。”在真实任务中可见，且第 1 步先到也不会被 `RUNNING` 覆盖；任务卡自动出现在视口顶部，用户不再只看到“停止任务”。
- 正向：完成卡在当前会话内保留，角色可以显示 `DELIGHTED`、完成句和“共 N 步 · 完成…”，结果卡仍在下方。
- 负向：自动滚到任务卡会让列表离开结果卡；用户需要“回到最新”或手动滚动查看完整结果。
- 负向：2.8 秒结束帧未在真机前台抓到；任务在约 1.5s 后切到 Settings，只能以 0.55s / 1.2s 两帧和独立计时代码作为证据。
- 负向：完成卡仅在当前进程/会话保留，进程重启后仍依赖 `savedTaskSummary`，不保证完整步骤行。
- 验证：0.62.13 / 140，APK 214,102,940 bytes，SHA-256 `3E924C4670B96B0FFC2FF9A080CFD454F26EBA6CCD842AB99C429D05A372DDB6`，108 套件 / 805 用例通过；真机抓到开场 `CHEER` +“先看清屏幕，再动手。”、完成卡 `DELIGHTED` +“太好啦，我把结果给你带回来了。”、3 步 / 完成 3，任务 `COMPLETED`。
## ADR-062-17：任务状态台词驻留与完成卡露出（0.62.14）

## Status

Accepted

## Context

0.62.13 给所有主动台词统一了 2.8 秒清除。这个时长适合“出发”“运行中”这类过程提示，但不适合完成、失败、停止、暂停这类**用户仍处在其中**的状态：用户从 Settings 回来时，完成台词已经消失，任务卡又回到普通 quote；虽然 0.62.13 保留了完成卡，但角色对结果的即时反应没有留在屏幕上。

同时，0.62.13 只在任务开始时滚到任务卡。任务结束、结果卡插入后，长结果会把任务卡推到视口外；用户回到 App 第一眼是结果文字，不是角色。需要把“完成”这一刻也作为一次一次性露出。

## Decision

- 在 `MascotPersona` 增加纯函数 `taskBeatHolds(phase)`：`PAUSED`、`REPLANNING`、`COMPLETED`、`DETOUR`、`FAILED`、`FAILED_SEVERE`、`STOPPED` 为驻留状态；`STARTING`、`RUNNING` 继续 2.8 秒短暂；`IDLE` 不播。
- `ChatScreen` 的独立 `LaunchedEffect(taskBeat)` 在驻留状态下直接返回，不启动清除计时；非驻留状态仍保留 2.8 秒计时。新阶段会替换旧台词，不需要用户手动关闭。
- `ChatScreen` 增加 `completionCardRevealed` 与 `LaunchedEffect(isTaskRunning, taskEvents.size)`：运行中重置标记；运行结束且事件仍非空时，延迟 220ms、关闭 `autoFollow`、`animateScrollToItem(0)` 一次。
- 完成露出不依赖“运行结束”的可见 transition，因此用户从 Settings 回来、任务已在后台完成时也能触发；只要当前会话仍有任务事件。

## Alternatives Considered

- **把 2.8 秒统一改成 6 秒**：完成/失败可能看到了，但暂停、重规划仍会衰减；而且所有过程提示都被拉长，运行中会显得话多。按状态区分更准确。
- **完成气泡一直悬浮在聊天上方**：会遮挡结果和输入区；现在驻留的是任务卡内的一行，不新增浮层。
- **只在任务结束 transition 时滚到顶部**：用户从 Settings 回来时 `isTaskRunning` 可能已经是 false，transition 已经错过；改为“运行结束且事件非空”的幂等一次性露出，覆盖回前台场景。
- **完成时把结果卡折叠成摘要**：会隐藏用户要看的结果；保留结果卡，只把任务卡带回视口。
- **把驻留状态持久化到数据库**：需要额外迁移和清理，当前只影响会话内表现；跨进程的完整任务卡留待后续。

## Consequences

- 正向：完成/失败/停止/暂停的主动台词持续可用，不再在 3 秒后变成普通 quote；完成卡在从 Settings 返回时自动出现在视口。
- 正向：REPLANNING 长时间等待时保持“我在重新找路”，不会显示“没事”的普通句。
- 负向：驻留台词会一直停在折叠任务卡上，直到新任务/下一步；用户不能通过计时让它自动消失。
- 负向：完成自动露出会把长结果推到下方，需要用户滚动查看全文；这是角色优先的取舍。
- 验证：0.62.14 / 141，APK 214,102,940 bytes，SHA-256 `3066F5D98A0937001CE30364D97CDDE06E2130BAC7BC4DB2E06E7DCF96B9028F`，108 套件 / 806 用例通过；真机完成 55 秒后仍显示 `DELIGHTED` +“这一步走完，可以检查了。”，2 步 / 完成 2。
## ADR-062-18：运行态参考式任务面板与证据预览（0.62.15）

## Status

Accepted

## Context

用户在 0.62.14 之后再次提供两张旧参考图，明确希望“任务栏”做出奶油桃色、磨砂大卡片、屏幕预览、Q 版角色贴身站立、步骤轨道、暂停/继续操作的效果，但不要求一模一样。

现有 `TaskPlanPanel` 在运行中仍是一张紧凑记录卡：54dp 头像、标题/统计行、步骤条。它的问题是：

- 看不出“正在看什么屏幕”，用户在 Settings/地图/其他 App 之间切换时缺少锚点；
- 角色只是头像，不能形成参考图那种“人站在屏幕旁边陪你办事”的层次；
- 运行、暂停、完成、停止全用同一张卡，操作和状态不够直接。

同时源码里已有一版未构建的 `TaskRunPanel.kt`，注释明确写着参考式大卡片。需要把它接入，并解决一个证据可见性 bug：用户从目标 App 回到 TaskWork 时，最后一次观察的前台包是 `com.taskwork`，旧的 `previewAllowed` 守卫会把预览藏掉，出现大片空白；如果不处理，TaskWork 自己的界面还会被当作任务证据，预览变成“聊天 UI 套聊天 UI”。

## Decision

- `TaskPlanPanel` 只在 `running` 时渲染 `TaskRunPanel`；完成、停止、失败回到紧凑记录卡。运行态大面板、历史记录小卡，两种信息密度分开。**0.62.16 起完成态改由 `TaskCompletionPanel` 承接；停止、失败和历史摘要仍用紧凑卡。**
- `TaskRunPanel` 结构：磨砂奶油渐变外卡、44dp 头像/标题/步数、按完成位置计算的进度条、214dp 预览、`MascotFullBody`、步骤轨道、说明句、暂停/单步/停止按钮、可展开执行明细。
- 预览只读 `TaskEvidenceStore` 里本任务最近的已脱敏证据；没有证据时显示“正在读取屏幕/等待你的确认”和扫描线，不画假地图、不画假 Settings。
- `AgentEnvironment` 保存任务证据时跳过 `foregroundPackage == "com.taskwork"` 的帧；`ChatScreen` 删除 `lastObserved / previewAllowed`，改为 `showPreview = recordId != null`。这样回到前台/暂停时，最后一次真实目标 App 画面仍然保留。
- 进度公式从“当前步/总步数”改为按位置：`completed -> 1f`；`lastStepNo <= 0 -> 0f`；否则 `(current - (lastDone ? 1f : 0.55f)) / total`，clamp `0.02–0.98`。避免第 1 步就满格。
- 角色 2.6 秒呼吸缩放（0.986–1.0）；暂停时约 -2.2° 倾身；`TransformOrigin(0.5f, 1f)` 让脚底不动。
- 预览加载 `inSampleSize = 1`，底部用暖奶油渐变而不是黑色 scrim；可读性和暖色调之间取了中间值。

## Alternatives Considered

- **继续用紧凑记录卡**：信息最少、最稳，但无法承载“屏幕预览 + 角色站位 + 步骤轨道”的参考式层次；用户已明确要这种任务栏。
- **把参考图里的地图直接做成背景**：会变成假地图/假 App，违反“不伪造任务内容”；而且 TaskWork 是通用 Agent，不应为百度地图建专用界面。
- **完成/停止也强制用大面板**：每个历史任务都会变成大 Hero，长结果被推得更远；当前选择是运行态大、完成态小。
- **预览始终显示最后一帧，不管前台包**：会把 TaskWork 自己的聊天界面存进证据，出现递归预览；在采集端跳过 TaskWork 比在 UI 端猜更可靠。
- **去掉预览、只显示文字状态**：回到 0.62.12 之前的“看不到屏幕”问题；也与参考图方向相反。
- **用 MediaKit/生图补一张“更好看”的假屏幕**：预览必须来自真实脱敏证据；假图不能作为任务状态。

## Consequences

- 正向：运行/暂停时用户能同时看到真实屏幕、角色、步骤位置和操作；回到前台暂停时预览不再消失。
- 正向：证据采集端过滤 TaskWork，避免聊天 UI 进入自己的预览；预览与任务记录使用同一份脱敏证据。
- 正向：完成/停止仍紧凑，长结果和角色能同屏；历史任务不会全部膨胀。
- 正向：用户已认可 0.62.15 运行/暂停面板的视觉方向；完成/停止的紧凑卡保留。
- 负向：214dp 预览 + 角色 + 6 步轨道让运行卡较高，聊天视口被压缩；步骤多时轨道需要横向滚动，标签可能拥挤。
- 负向：预览为了暖色/底部可读性有奶油叠加，部分截图会偏柔、偏灰；`inSampleSize = 1` 的大图内存开销未测量。
- 负向：最终版只验证到暂停/停止，未在最终版复跑完整成功任务；运行中真实预览、失败/严重失败大面板未逐项截图。
- 验证：0.62.15 / 142，APK 214,119,324 bytes，SHA-256 `8E3A6F82684F775656F0498BC7F2B1D08B3744B57DBEDA441B12D375F2EB7E66`，108 套件 / 806 用例通过；最终版真机暂停在 6/6，真实预览 Settings“网络和互联网”，未修改设置；停止后紧凑记录卡显示 `CANCELLED`。

## ADR-062-19：完成态大面板与真实结果同屏（0.62.16）

## Status

Accepted

## Context

用户认可 0.62.15 的运行/暂停参考式面板后，要求把**完成态**也做成同一套视觉：Q 版角色、真实结果、步骤轨道和后续动作同屏。0.62.15 的完成态仍是紧凑记录卡，角色只剩头像，结果长文与角色不在同一个视觉层；如果直接套用运行卡，又会把每个历史任务都撑成大 Hero。

已完成任务的真实结果是两层：复核后的 `PhoneTaskResultUi` 和 `TaskPlanSummary`。完成卡只应承接**当前这轮**的结果，不能把上一轮结果或历史摘要混进来。

## Decision

- `TaskPlanPanel` 增加 `result: PhoneTaskResultUi?`、`onViewResult`、`onNewTask`；仅当 `plan.completed && events.isNotEmpty()` 时渲染 `TaskCompletionPanel`。`savedSummary`（历史恢复）和停止/失败仍走紧凑记录卡。
- `ChatScreen` 从 `visibleMessages` 最后一条可解析的手机任务结果得到 `latestTaskResultIndex / latestTaskResult`；完成卡只接受 `reason == "COMPLETED"` 且 `steps == null || steps == plan.stepCount`，避免旧任务结果泄漏到新计划。
- `TaskCompletionPanel` 复用 `TaskRunPanel` 的视觉零件：`TaskStepRail`、`TaskPillButton` 改为 `internal`；完成卡新增结果摘要（最多 4 行）、复核 pill、步骤轨道、174×100dp `MascotFullBody`、呼吸动画和当前陪伴台词。
- 完成卡不硬编码“只读”，因为 TaskWork 也支持写操作；只显示真实 `conclusion` 和真实 `plan.stepCount / doneCount`。当前页面标题不强行提炼为大标题，完整结果仍在下方结果卡。
- `TaskStepRail` 增加 `settled`：`plan.completed` 时非 `FAILED` 节点统一为 `MintGreen` 完成色并打勾；运行/暂停保持原有琥珀重试、粉色当前步语义。
- 完成卡和步骤轨道不裸露包名：`friendlyAppName / friendlyStepLabel` 把 `com.android.settings` 映射为“设置”，并覆盖 Chrome、微信、淘宝、支付宝、抖音、小红书、哔哩哔哩、应用商店；未知包取最后一段首字母大写。
- 两个动作：`onViewResult` 滚动到 `latestTaskResultIndex + 1`；`onNewTask` 请求输入框焦点。两者只做接入，真机点击已验证滚动/焦点。

## Alternatives Considered

- **所有完成/停止都用大面板**：历史任务全部膨胀，长结果被推得更远；与 0.62.15 已认可的“运行大、历史小”冲突。
- **完成卡只显示结果，不显示角色**：回到普通结果卡，失去“角色与结果同屏”的陪伴目标。
- **把结果全文塞进完成卡**：卡片过高，底部动作和结果卡都被推走；当前限定 4 行摘要，完整内容保留在下方结果卡。
- **把“只读”写成所有完成任务的固定标签**：TaskWork 支持写操作，这样会伪造事实。
- **用概念图替代真机截图**：概念图有重复步骤轨道等模型瑕疵；验收必须以真实 `PhoneTaskResultUi` 和真机任务为准。

## Consequences

- 正向：完成态同时有真实结果、复核状态、Q 版角色、步骤轨道和后续动作，视觉与运行卡同一家族。
- 正向：历史恢复和停止/失败仍紧凑，不会把每次任务都变成大 Hero。
- 正向：完成态步骤轨道不再出现“任务已完成但第一步还是琥珀”的误导。
- 负向：完成卡较高，首次自动落地只显示上半部分，需要滚动才能看到底部按钮；`回到最新` 浮层可能压住步骤轨道。
- 负向：完成卡结果只取 `conclusion` 前 4 行，完整内容依赖下方结果卡；用户若只看完成卡，可能错过细节。
- 验证：0.62.16 / 143，`:app:assembleRelease :app:testDebugUnitTest` 通过；APK 214,135,704 bytes，SHA-256 `A06D775D6303C6807D22D39E50B72CB9D3156E31D61D7EE60C855A032507CAB7`；真机 `Open Settings and tell me what page is displayed` 为 `COMPLETED`，页面“设置主页”，2 步 / 完成 2 / 复核通过，未修改设置；完成卡卡头“设置 · 共 2 步 · 完成 2”，步骤“打开「设置」/ 完成”全绿，`查看完整记录` 可滚动到结果，`再做一件事` 可聚焦输入框。较早一次 3 步只读任务也在 `settled` 修复后全绿。

## ADR-062-20：完成卡自动落地与完成态节点收口（0.62.17）

## Status

Accepted

## Context

0.62.16 的完成卡已经承接真实结果、角色、复核和动作，但真机返回时还有两类“没落地”的表现：

- `completionCardRevealed` 是布尔值。短任务可能在旧的标记重置前就结束，自动露出没有按结果消息触发，列表仍停在下方长结果卡；即使触发，聊天列表上方的**整段任务结果通知**仍会把完成卡压到视口下半部。
- `TaskStepNode` 的颜色判断把 `status == FAILED` 放在 `settled` 之前。一个曾经失败、后来重试成功的步骤，在任务已完成时仍显示红色步骤号；卡头写“完成 3 / 共 4 步”，看起来像任务没有真正完成。

## Decision

- 用 `completionRevealId: Long?` 按结果消息 id 记录已自动露出的完成卡；只在**当前结果消息第一次出现**时执行一次 `autoFollow = false`、`suppressAutoFollowUntil = now + 1600ms`、延迟 260ms 后 `scrollToItem(0)`。
- 增加 `completionHeroOnScreen`（完成态 + 列表首项为 0），「回到最新」浮层的显示条件加入 `!completionHeroOnScreen`，避免遮挡步骤轨道。
- 增加 `completionNoticeSuppressed`：本轮结果为 `COMPLETED` 时不再渲染列表上方的整段结果通知。完成卡已经承担结果摘要和后续动作；失败、停止、复核未通过仍保留通知。
- `TaskStepNode` 引入 `failed = status == FAILED && !settled`，让 `settled` 优先于失败色；完成态节点统一 `MintGreen` 并打勾。运行/暂停态仍保留失败红、重试琥珀和当前步粉色。
- `TaskCompletionPanel` 在 `plan.failedCount > 0` 时增加“其中 N 步失败后重试，任务最终完成。”小字。卡头继续如实显示 `doneCount / stepCount`，不把重试事实抹掉。

## Alternatives Considered

- **只把 `scrollToItem(0)` 提前/重复执行**：不解决上方长通知占位的问题，卡片仍会被压到下半屏。
- **把通知改成两行截断**：能缓解高度，但完成卡与通知内容重复；完成态直接隐藏更干净，失败态仍保留完整通知。
- **完成态继续显示红节点**：真实但不适合“任务完成”的视觉语义，用户会误判任务失败；采用绿色 + 重试说明的折中。
- **把 `doneCount` 直接改成 `stepCount`**：会伪造完成统计；卡头仍保留真实 `完成 3`。
- **为完成卡单独做一套新的视觉**：不必要；本轮只修落地与语义，不扩张视觉层。

## Consequences

- 正向：短任务也会按结果消息触发一次落地，完成卡完整出现在顶部；「回到最新」不再压住步骤轨道。
- 正向：完成态步骤轨道统一绿色，失败后重试不再显示红圈；重试事实通过小字说明保留。
- 正向：结果通知与完成卡不再重复占位；失败/停止仍能收到通知。
- 负向：完成卡高度未降低，长结果、多步骤、失败/停止、历史恢复下的落点仍未逐项回归。
- 负向：4 步 / 完成 3 的失败后重试场景在修复前复现，但修复后的最终构建**没有重新复跑**该场景；只验证了 2 步正常完成。
- 验证：0.62.17 / 144，`:app:assembleRelease :app:testDebugUnitTest` 通过（`BUILD SUCCESSFUL in 2m 49s`，81 actionable tasks）；APK 214,135,708 bytes，SHA-256 `84ACE427873285785D9A275D266DCDF51CCED0FED769E8648990B78B70183EC8`；真机 `Open Settings and tell me what page is displayed` 为 `COMPLETED`，Settings 主页，2 步 / 完成 2 / 复核通过；完成卡完整落在顶部，无长结果通知、无「回到最新」，步骤全绿；点击“查看完整记录”滚动到真实结果卡。

## ADR-062-21：只降低确定性等待，不降低真实观察与复核（0.62.18）

## Status

Accepted

## Context

用户反馈“反应速度有点慢，识别屏幕的速度可以快一点”。0.62.17 的真实任务记录给出了可核对基线：

- 第 1 步：`读屏 1.1s · 模型 5.3s · 执行 363ms · 图片 55KB`。
- 第 2 步：`控件 63 个 · 有截图 · 本地 OCR 1 行/8 字 375ms`。
- 整条任务：2 步 / 完成 2 / 复核通过 / 13,725 tokens。

链路里存在三类确定性等待：明确手机命令仍先走 `ChatAgent.decide` 路由；Settings 这类“控件多、标签完整”的页面仍跑低收益 OCR；文本已由无障碍树提供的页面仍按 1024 长边编码截图。

## Decision

- `ChatViewModel` 只对**无附件 + 无障碍已连接 + `looksLikeStrongPhoneTask` 强信号**直接进入 `queuePhoneTaskPreview`；模糊任务、问答、带附件仍走原模型路由。确认弹窗和 `PhoneAgent` 的只读/敏感动作边界不变。
- `OcrTrigger.hasLegibleTree` 以“≥6 个带文字节点、总文字 ≥80 字、无大图”为可读树信号；命中时 `shouldRun` 返回 false。图像题、画布、WebView 仍走 OCR。
- `ImageScaling.TEXT_RICH_MAX_EDGE = 832`：仅当 `needOcr == false` 且可读树命中时，截图长边从 1024 降到 832；OCR 与图像页面保持完整边长。`AccessibilityController` 的 `workingEdge / jpegMaxEdge / CachedImage.maxEdge / 缓存命中` 统一使用 `captureEdge`，防止缓存键不一致导致重复截图。
- 完成复核仍是独立 Provider 请求，本轮不删除、不并行伪装；模型往返仍是最大延迟。

## Alternatives Considered

- **全局降低所有截图到 832 或更低**：可能损伤小字/图标理解，且对图像题不公平；本轮只对文本充足页面生效。
- **直接删除 OCR**：会破坏图像题、画布题和 WebView；本轮保留原触发条件作为兜底。
- **所有手机命令都跳过路由**：会绕过模型对模糊任务的消歧和只读/危险动作的归一化提示；本轮只接受强信号。
- **为提速去掉完成复核**：破坏真实性与安全边界；明确拒绝。
- **用 Mock 结果证明提速**：用户明确禁止；本轮只用真实任务记录和真机复测。

## Consequences

- 正向：同一句 Settings 任务在 0.62.18 真机中确认弹窗 0.9s 内出现；第 1 步读屏 713ms、图片 42KB；第 2 步 OCR 未运行；任务仍 2 步 / 完成 2 / 复核通过，结果准确。
- 正向：OCR 与截图降边的收益集中在最常见“打开 App / 改设置”页面，图像页面保持原有观察能力。
- 负向：强信号判断可能误把带隐含上下文的短命令直接送进确认；本轮只接受已有测试覆盖的无歧义句式，仍需更多真实任务样本。
- 负向：只做了 1 次同条件真机复测，模型 4.0s 与基线 5.3s 的差异不能作为代码因果；OCR 跳过与 832 长边的准确率边界尚未做图像题/小字专项验证。
- 验证：0.62.18 / 145，`:app:assembleRelease :app:testDebugUnitTest` 通过（`BUILD SUCCESSFUL in 3m 9s`，81 actionable tasks）；APK 214,135,708 bytes，SHA-256 `D982AA81E0B5E7ECE43B9F6304A206DE6187372D1A19F72303460D956DCE363A`；真机任务 12,330 tokens、证据 29KB、2 步 / 完成 2 / 复核通过，未点击 Settings 条目或开关。详见 `PERFORMANCE-0.62.18.md`。

## ADR-062-22：输入法可视区由根 Scaffold 统一负责（0.62.19）

## Status

Accepted

## Context

用户反馈输入法打开时聊天页出现大片空白、对话不可见；键盘关闭时上下固定区域过大，中部对话区被压缩。源码核对确认：

- `MainActivity` 未显式声明 `windowSoftInputMode`，MuMu 实际为 `adjustPan`，键盘弹出时整窗上推。
- 根 `TaskWorkNavHost` 的 `Scaffold` 只应用 `imePadding()`，没有 `fillMaxSize()`，Scaffold 按内容包裹，键盘高度的 padding 留在底部形成空白条。
- 底部导航没有随 IME 隐藏，与输入栏同时占位。

## Decision

- `MainActivity` 统一使用 `adjustResize`，由系统缩短 Activity 可视区。
- 根 `Scaffold` 使用 `Modifier.fillMaxSize().imePadding()`；`fillMaxSize` 必须在 `imePadding` 之前。
- `showBottomBar` 在 `WindowInsets.isImeVisible` 为 true 时关闭；输入法打开时隐藏底部导航与聊天页角色浮层，键盘关闭后恢复。
- `ChatScreen` 的 `Column` + `weight(1f)` + `LazyColumn` 结构保持不变，避免在页面级重复消费 IME inset。

## Alternatives Considered

- **只加 `imePadding()` 不 `fillMaxSize()`**：0.62.19 之前的状态，Scaffold 包裹内容，底部仍可能留空白；否决。
- **只改 `adjustResize` 不改根布局**：窗口缩短后 Scaffold 仍可能按内容测量，无法保证填满可视区；否决。
- **在 `ChatScreen` 内部再加一层 `imePadding()`**：会与根 Scaffold 重复消费 inset，出现双倍底部留白；否决。
- **IME 打开时保留底部导航**：会直接压缩聊天区，与用户反馈冲突；本轮选择隐藏，键盘关闭后恢复。

## Consequences

- 正向：真实键盘验证中输入栏底边距可视区底边仅 25px，聊天列表保留 837px 高度；键盘关闭后导航恢复，列表 894px，无残留 padding。
- 正向：输入法处理集中在根 Scaffold，聊天页只负责内容布局，后续新增页面不需要各自修 IME。
- 负向：IME 打开时底部导航不可见，属于有意取舍；用户若要求保留导航，需要重新评估聊天区高度。
- 负向：只在 MuMu 1080×1920 + Simple Keyboard 验证；用户 1260×2800 真机、手势导航与安全区未复测。
- 验证：0.62.19 / 146，`:app:assembleRelease :app:testDebugUnitTest` 通过（`BUILD SUCCESSFUL in 2m 40s`，81 actionable tasks）；APK 214,135,732 bytes，SHA-256 `9EDF05366E0EB22201AAF8F49C8BC7A7A3764F171E53ACE578B3C1E6279C1E13`。详见 `UI-LAYOUT-0.62.19.md`。