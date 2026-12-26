# Remote Agent V1.0 MVP 规范

**状态：Phase 1A-R2 设计基线，待第二轮独立审查。** 本页是 V1.0 MVP 的唯一实施规范入口。本文冻结范围、主体与启用条件。线消息、状态和提交顺序由本文引用的协议 MVP 规范段定义。历史 Phase 1A 章节记录较宽的设计范围，对 MVP 没有规范效力。任何文档歧义均以本文的权限、主体与启用条件为准。

| 需要查阅 | 适用入口 |
| --- | --- |
| 授权与媒体的规范性定义 | [授权协议 MVP 章节](REMOTE_AUTH_PROTOCOL.md#mvp-wire) |
| 权限和调用来源的速查 | [权限矩阵 MVP 章节](REMOTE_PERMISSION_MATRIX.md#mvp-permissions) |
| 安全假设、威胁与残余风险 | [威胁模型 MVP 章节](REMOTE_THREAT_MODEL.md#mvp-threats) |
| 验收用例和证据要求 | [测试计划 MVP 章节](REMOTE_PROTOCOL_TEST_PLAN.md#mvp-tests) |
| B1–B4 的证据和架构整改 | [整改记录](PHASE_1A_REMEDIATION_R2.md) · [独立审计原件](PHASE_1A_INDEPENDENT_AUDIT.md) |

<a id="allowed"></a>

## 1. 权限和范围

| 申请 | 规则 |
| --- | --- |
| `{REMOTE_CONNECT}` | 双端确认后，建立当前配对的一条受管会话，可查询自身最小状态、响应活性挑战和停止。没有屏幕、音频、剪贴板、文件或桌面列表。 |
| `{REMOTE_CONNECT, REMOTE_VIEW}` | 在 CONNECT 基础上，仅将双端批准的单一普通 Windows 交互桌面及指定显示器的视频、最小渲染信息交给 Broker 原生查看器。锁屏、目标变化、连接失效即停止。 |
| 所有其他集合 | 拒绝整笔请求。空集合、单独 VIEW、未知值、重复值，以及混入任何冻结权限或范围字段均拒绝。Android 在发送前校验，Host 在申请、签发及激活时独立校验，并在画面出口复核。已合法的申请可由 Host 缩小到另一合法集合，实际范围须经 Android 用户核对后激活。 |

**OUT OF SCOPE（MVP）**。`REMOTE_MOUSE`、`REMOTE_KEYBOARD`、`REMOTE_CLIPBOARD`、`REMOTE_FILE`、`REMOTE_DISPLAY` 和 `REMOTE_AGENT_VISION` 全部冻结。历史 Phase 1A 枚举包含前五项，Vision 则是后续候选。两者都不能成为客户端申请项、Host 允许项、工具、路由、兼容回退或启用开关。SAS、唤醒/注入输入、显示切换、音频、上行媒体、SCTP、数据通道、任意代理，以及旧的按键/按钮清理机制均超出 MVP。MVP 撤销只清理授权、会话和媒体。

**查看器数据边界。** Agent、模型、插件、Automation、MCP 和外部服务不得接收远端画面、截图、帧、OCR、屏幕树或可还原内容的衍生数据。也不得通过日志、通知、会话历史、文件、缓存、截图附件或二次采集桥间接取得。判断 VIEW 是否可启用，须覆盖 Broker 进程以外的采集能力。平台保护无法验证时，保持 VIEW 关闭。

<a id="mvp-subject"></a>

## 2. 什么主体可以建立会话

- Android 唯一允许的发起者是当前前台 Broker 原生界面内作出明确确认的用户。Broker 是独立 APK、独立 UID，持有自己的 Keystore TLS 私钥。弃用同 UID 的 `:broker` / `:engine` 安全隔离设想。
- 现有 Node/JS Engine 无法向 Broker 证明单个主 Agent 身份。MVP 不接受 Engine 发起或续期。`session_id` 由 Broker 为自己的当前原生 UI 生命周期生成，`origin` 固定为 `NATIVE_UI_USER`，MVP 请求不得提供 `agent_id`。DSH 会话 ID、普通审批、模式、子 Agent、Automation、MCP、Shell 和插件均不具备授权能力。
- 跨 UID Binder 仅提供可选的能力可用性查询。UID、Android 用户、包名与当前签名经 OS 证据核对。审批、挑战、配对、密钥、连接和观看内容留在 Broker 可信边界。原生界面失去确认连续性、Coordinator 无法证明存活或 Broker 退出时，清除本地审批和画面并停止活性应答。Windows 独立决定拒绝、撤销、过期以及终止。

<a id="mvp-host"></a>

## 3. Host 默认部署

V1.0 只在专用 Windows 目标上验收。该目标的旧 TailRemote Host、旧 Tailnet/Direct HTTP 暴露、旧 UDP 媒体与已有旧会话全部停用。目标内不共存人工 Legacy 远控。需要人工远控时可使用另一独立、不可从 Agent 域触达的目标和信任域。

受管授权服务、普通交互会话中的本地确认和只读采集进程各依其职责隔离。受管服务没有通往旧 Session、唤醒、SAS、输入、文件、剪贴板或显示管理的路径。网络与服务约束在启动时即生效。Host 必须验证有效防火墙、监听/进程、服务重启策略和 Tailnet 暴露状态。缺少或失去可信隔离证明时，拒绝新的受管会话和 VIEW 激活，撤销已有受管授权并停发画面。具体检测、降级以及审计证据见 B2。

<a id="mvp-media"></a>

## 4. 会话、媒体和退出

- 使用端到端 TLS 1.3 mTLS，禁用恢复和 0-RTT。同一认证连接仅有一条授权，Host 保存权威状态。双端原生确认后先签发为 `ISSUED`，再以实际范围、目标、修订号和原连接激活为 `ACTIVE`。配对、建立 TLS 或进入 `ISSUED` 都不能启动采集并交付画面。
- WebRTC 在当前 `ACTIVE` 的 CONNECT+VIEW 授权下创建单个媒体实例。绑定原 mTLS 实际连接、配对与 Host 身份、Host 会话、授权、媒体代次、一次性协商事务、双方 SDP 指纹和实际校验的 DTLS 对端。锁定一个初始 ICE 传输路径。禁止重新协商、路径迁移、ICE restart、音频、上行媒体和 SCTP。断开、路径变化或 Host 重启后须新建连接及授权。旧媒体实例不可重新激活。
- `request_id` / `nonce` 关联授权申请和 Host 的一次性审批。`negotiation_id` 只关联一个媒体协商事务。`candidate_seq` 各端在该事务内独立排序初始候选。`op_seq` 是历史 `OP_INTENT` 操作序号术语，MVP 不接收该字段或任何 `OP_*` 消息。媒体、活性、撤销、授权均不消耗 `op_seq`。
- `R` 为 Host 撤销栅栏，`C` 为实际网络提交。普通发送和重传必须使用同一授权、代次与最终提交门禁。`R` 先于相应 `C` 时，不得调用网络提交；门禁立即让所有待发和重传缓存失效并随后释放。之前已交给系统或屏幕的数据无法回收。
- 媒体与控制不能共用无隔离的可阻塞队列。任何 WebRTC 库若不能在最终出口执行统一门禁或不能在首包前锁定路径，`REMOTE_VIEW` 保持关闭，不使用旧协议作为回退。

<a id="mvp-gates"></a>

## 5. 审查与启用条件

| 门槛 | 必须具备的证据 | R2 状态 |
| --- | --- | --- |
| B1 · 身份隔离 | 独立 UID、Keystore 使用范围、白名单 IPC、原生确认来源、生命周期失效和无二次采集 | 架构已冻结，平台验收未执行。 |
| B2 · 旧入口隔离 | 有效策略、启动封锁、无旧端点可达、可审计的持续检测和零副作用 | 部署约束已定义，目标环境未验证。 |
| B3 · 媒体提交与撤销 | 被选库或适配器的最终发包门禁、重传缓存失效、地址锁定、期限和故障测试 | 协议已定义，现有 TailRTC 接口未证明可满足，VIEW 关闭。 |
| B4 · 单一规范入口 | 文档仅从本页进入 MVP，基准设计已标历史，冻结权限从申请到实际出口一致拒绝 | 文档范围已统一，协议行为测试未执行。 |

本次只交付设计。生产代码、Host 配置及实际运行能力维持当前状态。部署与 Phase 1B 待负责人及独立审计确认。
