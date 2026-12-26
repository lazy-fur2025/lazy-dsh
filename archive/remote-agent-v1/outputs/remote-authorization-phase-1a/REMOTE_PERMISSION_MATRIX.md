# Phase 1A · Remote Permission Matrix

> **适用状态。** [V1.0 MVP 规范](REMOTE_AGENT_V1_MVP_SPEC.md)是唯一实施入口。只按下文的 MVP 矩阵解释现有版本。后面的 Phase 1A 基准内容保留为历史，包含未获开放的设计。 [授权协议](REMOTE_AUTH_PROTOCOL.md#mvp-wire) · [R2 整改记录](PHASE_1A_REMEDIATION_R2.md)

<a id="mvp-permissions"></a>

## MVP 权限矩阵

| 申请 | 客户端及 Host 判定 | 获批后的能力 |
| --- | --- | --- |
| `{REMOTE_CONNECT}` | 可申请。前台 Broker 用户和 Host 本地用户均确认，原连接激活。 | 一条受管会话、自身最小状态、活性与停止。无屏幕及附加数据。 |
| `{REMOTE_CONNECT, REMOTE_VIEW}` | 可申请。额外要求可证明的 Android 数据边界、Windows 旧入口隔离、当前目标和已验收的媒体门禁。 | 单个已批准的普通 Windows 桌面及显示器，只向 Broker 原生查看器输出单向视频和必要渲染信息。 |
| 其余权限及组合 | 客户端不显示、不发送。Host 拒绝整个申请。空、仅 VIEW、重复、未知、冻结项与非 MVP 范围字段都在此列。 | 不签发、不激活、不输出，也不注册对应路由或执行器。 |

`REMOTE_MOUSE`、`REMOTE_KEYBOARD`、`REMOTE_CLIPBOARD`、`REMOTE_FILE`、`REMOTE_DISPLAY` 及 `REMOTE_AGENT_VISION` 均为 **OUT OF SCOPE（MVP）**。历史封闭七项枚举可供归档阅读。Vision 未进入历史枚举，亦未进入本版协议。SAS、wake、远程音频、上行、SCTP/数据通道、屏幕切换、旧输入清理等一律不给予能力。放大授权范围须先作废旧会话，再发起新连接和审批。

| 来源 / 状态 | 判定 |
| --- | --- |
| Broker 原生前台用户及配对 Host 本地用户 | 唯一允许的发起和双端确认来源。只使用 Broker 内生成的 `session_id` 与 `NATIVE_UI_USER`，并绑定实际 mTLS 连接。 |
| Engine、主 Agent、子 Agent、Automation、插件、MCP、Shell | 不可申请、确认、续期、观看或接收远程内容。合法 DSH APK 的可选 Binder 查询只返回静态可用性。 |
| DSH `ReadOnly` / `Ask` / `Full`、普通授权、工具列表 | 均不授予 Remote 权限，不证明正在确认或观看的是用户。 |
| 配对/连接失效、隔离证明未知、不同媒体代次、时钟/目标变化 | 拒绝或撤销。最新状态也不能让旧授权、媒体实例或缓存恢复。 |
| Broker 原生用户和 Windows 本地用户停止 | 两端独立停，Host 由 `R` 阻止后续最终网络提交。它不需要执行输入清理。 |

`VIEW` 不向模型、Agent、MCP、自动化、文件和任何导出提供屏幕像素、OCR 或衍生结果。媒体控制和状态消息是当前授权的元数据。`negotiation_id` 只用于媒体，历史 `op_seq` 对 MVP 不适用。 [协议字段、消息和撤销](REMOTE_AUTH_PROTOCOL.md#mvp-wire)

## Phase 1A 历史矩阵（OUT OF SCOPE 的能力保留）

下列较宽的授权包、主 Agent 调用、七项组合和按键/按钮释放保留作为设计档案。「V1」字样是当时的描述。MVP 的范围依本页前半部和规范入口。

本矩阵定义 V1 授权的最小组合。持有权限只是先决条件，执行还须通过[协议](REMOTE_AUTH_PROTOCOL.md)中的身份、会话、目标、活性、有效期、重放和撤销检查。矩阵中的能力都是设计范围。本阶段不开放任何一项。

## 1. 授权权限

| 权限 | 允许范围 | 必须同时持有 | 不包含 |
| --- | --- | --- | --- |
| `REMOTE_CONNECT` | 在授权后建立与维持该 Host 的一条受管远程会话，读取自身最小状态 | 无 | Host 枚举、图像、音频、元数据列表、输入；连接到配对服务完成认证和授权管理也不会自动得到此权限 |
| `REMOTE_VIEW` | 接收经批准的当前屏幕画面，以及渲染所需的尺寸和游标元数据，默认仅交付原生受管 UI | `REMOTE_CONNECT` | 生成屏幕截图文件、持久录像、音频、OCR、模型或 MCP 访问、显示切换、枚举其他屏幕 |
| `REMOTE_MOUSE` | 在已授权的普通交互桌面上执行指针移动、普通按钮和滚动 | `REMOTE_CONNECT`、`REMOTE_VIEW` | 键盘修饰、键盘模拟缩放、盲操作、安全桌面或锁屏控制 |
| `REMOTE_KEYBOARD` | 在已授权的普通交互桌面上发送明确支持的按键及文本输入 | `REMOTE_CONNECT`、`REMOTE_VIEW` | SAS、UAC、安全桌面、锁屏、通过剪贴板辅助粘贴。编辑或普通粘贴快捷键只能作用于目标桌面的既有本地内容，不能给客户端返回剪贴板数据 |
| `REMOTE_CLIPBOARD` | 对用户明确选择的方向进行剪贴板同步。V1 范围限纯文本，不开自动同步，设大小上限 | `REMOTE_CONNECT` | 反向同步、HTML、富文本、文件列表、虚拟文件、系统粘贴输入；与输入组合时分别检查 |
| `REMOTE_FILE` | 按明确方向操作本次授权内选择的文件或专用暂存目录。下载仅限 Host 本地用户明确选择的文件，上传仅限暂存和最终写入预算 | `REMOTE_CONNECT` | 枚举任意目录、执行文件、自动打开上传文件、覆盖已有文件、任意路径拖放、通过剪贴板接收文件 |
| `REMOTE_DISPLAY` | 在同一已授权桌面内，从批准的显示集合选择捕获目标 | `REMOTE_CONNECT`、`REMOTE_VIEW` | 枚举未批准显示、改系统分辨率、创建或移除虚拟屏、改变 OS 交互桌面或解锁 |

**范围独立于权限名。** `scope` 明确 Host、Windows 登录会话/交互桌面、允许的屏幕集合与当前屏幕、剪贴板方向、文件方向和文件引用或暂存根。缺少相应范围即拒绝。`REMOTE_MOUSE` / `REMOTE_KEYBOARD` 只在当前经授权的画面目标有效时启用。它们授予的是受管普通桌面的输入能力。Windows 的键盘投递仍受焦点和 OS 桌面语义影响。在没有可靠窗口级隔离前，界面按**可影响该已授权桌面**表述，不能声称键盘被硬隔离到某一显示器上的单一窗口。焦点、桌面或目标代次异常时停止输入。即使只允许鼠标，用户也可能通过点击 UI 改变远端状态。

**数据方向**用 `HOST_TO_ANDROID` / `ANDROID_TO_HOST` 表示。双向需要两项方向均经用户选择。音频、SAS、系统管理、任意 Shell/进程执行、系统级文件访问和剪贴板文件传输不属于 V1。对没有映射的动作执行默认拒绝。

## 2. 调用来源和模式

| 来源或状态 | 申请授权 | 使用已有授权 | 停止 |
| --- | --- | --- | --- |
| 用户已明确从 Android 原生界面启动的前台主会话 / 主 Agent | Broker 可以发起申请。Android 与 Windows 本地用户均须确认 | 仅能使用绑定该运行实例和原连接的授权，经两端校验 | Android 原生用户可停，Windows 本地用户可随时停 |
| 主 Agent，处于 `ReadOnly`、`Ask` 或 `Full` | 三者均不给予 Remote 授权。显式同意和 V1 约束完全相同 | 三者均不得扩权。DSH 本地禁止规则可以进一步拒绝工具调用 | 同上 |
| SessionMode 隐藏了 Remote 工具，或 Android Remote 总开关关闭 | 当前不可用 | 拒绝新动作并撤销受影响的活动授权 | 用户总能从受信任 UI 停止 |
| 子 Agent、后台 Automation、通用 MCP 服务、任意 Shell/插件、缺少可信身份 | 拒绝 | 拒绝，包括持有根会话 ID 或已有通用审批的情况 | 来源无权提交授权状态。用户或系统独立撤销不受此限制 |
| Windows 本地禁止、设备解除配对、过期、断开、目标丢失、状态不可验证 | 拒绝当前申请或要求重新配对 | 拒绝并进入清理；既有授权不得续用 | Host 的停止和清理不依赖 Android 或模型 |

示例授权包：

| 授权包 | 权限 | 需要说明给用户的效果 |
| --- | --- | --- |
| 连接 | `REMOTE_CONNECT` | 配对服务可确认连接状态。没有画面和输入权限。 |
| 只读 | `REMOTE_CONNECT` + `REMOTE_VIEW` | 可看选定屏幕。Host 拒绝输入、剪贴板、文件和显示目标变更。协议维持、画面读取和停止依然可用。 |
| 鼠标 | 只读 + `REMOTE_MOUSE` | 可通过鼠标改变普通交互桌面的状态。 |
| 鼠标及键盘 | 只读 + `REMOTE_MOUSE` + `REMOTE_KEYBOARD` | 可在普通交互桌面使用相应输入。 |
| 自选补充权限 | 按实际操作组合 `REMOTE_CLIPBOARD`、`REMOTE_FILE` 或 `REMOTE_DISPLAY` | 独立勾选方向和范围。任何附加能力均不得从「鼠标及键盘」推导出来。 |

只读指上述授权包，由 Host 强制。它不表示现有 DSH 的 `PermissionPreset.ReadOnly`，也不表示只在浏览器隐藏输入按钮。显示切换是显式扩权。单独授予剪贴板读取或文件下载会披露额外内容，同样不能沿用「只读」标签。

## 3. 操作映射与组合检查

`CONNECT` 是每行的共同先决条件。用于配对验证、申请和撤销的协议元数据属于管理面，仅对已认证的对应连接开放，不能作为读取 Host 数据的通道。

| 候选操作 | 除 `CONNECT` 外必须满足 | Host 最后检查点 |
| --- | --- | --- |
| 首帧、后续帧或画面关键帧请求 | `VIEW`，当前目标仍在批准范围；每条媒体通道只绑定一个授权 | 启用采集、发送前核对作用域和状态。到期后丢弃尚未发送的帧 |
| 指针、按钮、滚轮 | `VIEW` + `MOUSE` | 输入类别、目标桌面/屏幕代次、队列寿命、输入所有权 |
| 文本和按键 | `VIEW` + `KEYBOARD` | 按键类别、普通桌面、目标焦点状态；禁止安全桌面或特权动作 |
| 组合手势 | 其产生的全部动作权限，例如按键与滚轮同时发生时需要 `KEYBOARD` + `MOUSE` + `VIEW` | 整个组合预检，分段执行时再校验。缺任一权限时，首个副作用也不得发生 |
| 剪贴板读取或写入 | `CLIPBOARD` 和相应方向 | 内容类型、字节上限、作用域。V1 单次同步只读或写剪贴板，不触发系统粘贴 |
| 文件下载或上传 | `FILE` 和相应方向 | Host 用户选中的对象、文件引用或专用暂存根、数量和字节限制。后续阶段要验证符号链接、Windows 重解析点、路径竞态及最终写入前复核 |
| 显示切换 | `VIEW` + `DISPLAY` | 仅批准集合内的目标。成功切换递增目标代次，旧目标排队中的动作及画面缓存丢弃 |
| SAS、系统显示创建/移除、Host 管理、旧版输入、未知消息 | 无授权组合可以启用 | 拒绝。Host 不把请求转发到现有 TailRemote 副作用入口 |
| 撤销后的按键/按钮释放 | Host 内部清理路径，不是客户端可调用操作 | 仅释放该授权确认提交且仍由它持有的状态。无法安全区分时封锁控制并通知本地用户 |

矩阵中的简写 `VIEW` 等对应第一表的 `REMOTE_VIEW` 等。读链路也有副作用边界。文件和剪贴板的敏感内容在送出前必须复核授权状态。屏幕画面、接收到的文本和文件内容都是数据，不能提出授权、更改规则或代替用户操作。

## 4. 与现有路径对照

- `CapabilityHub` 的组开关、自动化名单及锁屏等待继续适用于 Android 设备能力。它们不能替代 Remote Broker 或 Windows Host 执行点。 [CapabilityHub](https://github.com/lazy-fur2025/lazy-dsh/blob/8d600a1f2596a315a280a7d9b20cabc716508859/app/src/main/java/io/github/lazy/dsh/core/capability/CapabilityHub.kt#L188-L219)
- 普通 `Full` 审批和子 Agent 的根会话 ID 归并只是既有 DSH 行为。不能把根会话 ID 当成实际调用方身份证明，也不能将 `AllowSession` 当作 Host 授权。 [SessionStore](https://github.com/lazy-fur2025/lazy-dsh/blob/8d600a1f2596a315a280a7d9b20cabc716508859/app/src/main/java/io/github/lazy/dsh/core/session/SessionStore.kt#L641-L674)
- Windows 原版的输入数据通道和 HTTP 副作用由不同代码处理。未来两类入口都须受相同权限矩阵约束，旧接口不能作为 V1 的可选兼容路径。 [Windows Session 输入](https://github.com/LewisOrton/tailremote/blob/38c2dde9fd7676e7f7ddf83206569d984089899f/windows/host/rtc/Session.cpp#L155-L199) · [Host 路由](https://github.com/LewisOrton/tailremote/blob/38c2dde9fd7676e7f7ddf83206569d984089899f/windows/host/HostSessionRoutes.cpp#L414-L571)
