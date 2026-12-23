# Phase 1A · Remote Authorization Protocol

> **规范入口。** [V1.0 MVP 规范](REMOTE_AGENT_V1_MVP_SPEC.md)定义权限、边界及启用条件。本文件的「MVP 线协议」为该规范的规范性引用。后面的 Phase 1A §1–§10 保留为历史设计，不用于实施 V1.0 MVP。 [R2 整改记录](PHASE_1A_REMEDIATION_R2.md) · [首次整改](PHASE_1A_REVIEW_RESPONSE.md)

<a id="mvp-wire"></a>

## MVP 线协议

**状态。** R2 设计，协议版本 `1`，新控制子协议标识 `dsh-remote-v1`。MVP 消息是下列封闭集合。除本章节明确采用的基准语义，历史消息、字段及宽权限均不适用。部署默认无实际能力。本章节仅定义未来符合性要求。

### 1. 控制传输和本地可信上下文

- Broker 与 Windows 受管授权服务使用专用 HTTPS WebSocket（WSS），终止 TLS 的对象就是 Host 授权表持有的真实连接。每条完整 TLS 握手后的底层连接只允许一次 WebSocket 升级和一条授权，不用连接池、代理身份头、旧 Cookie 或中间 TLS 终止。双方固定核对带外配对的完整证书指纹、证书用途和有效期，客户端校验 Host SAN。Host 本地证书、配对客户端证书及登记记录共同决定状态。停用 TLS 恢复和 0-RTT。 [TLS 1.3](https://datatracker.ietf.org/doc/html/rfc8446) · [WebSocket](https://datatracker.ietf.org/doc/html/rfc6455)
- **拟用于互通验收的配置。** 协议仅允许 TLS 1.3，候选栈为 Android 平台 JSSE/Conscrypt 与 Windows 11 / Server 2022 或更新版本的 Schannel/CNG。TLS 证书签名用 P-256 ECDSA 并由各自的非导出密钥完成，允许已标准化的 `TLS_AES_128_GCM_SHA256` 和 `TLS_AES_256_GCM_SHA384`。应用在处理任何控制消息前复核实际协商结果和完整双向握手。Android 平台可能无法通过套件设置关闭单个 TLS 1.3 套件，不能把调用设置方法当作证明。KSP、会话恢复关闭、服务端身份验证和 Android 证书持钥互通尚未验证。无法得到可检查的库行为时不部署。 [Android TLS 1.3](https://developer.android.com/about/versions/10/behavior-changes-all#tls-1.3) · [Windows 11 Schannel 套件](https://learn.microsoft.com/en-us/windows/win32/secauthn/tls-cipher-suites-in-windows-11-v22h2)
- **证书与离线。** R2 提议的部署上限为证书和配对租期各 30 天，实际截止取任一端本地登记租期及证书到期的较早值。轮换或到期须重新带外确认，不自动续期，不提供离线宽限。已知撤销和本地失去配对立即进入 `R`。另一端还未取得撤销消息时，只能依赖其自己的配对截止及活动连接活性约束。30 天是未传播的静态信任最长配置窗口，不是活动会话时长，也不表示断网可继续建立受管会话。沿用历史 §3 的用户范围 DPAPI、服务身份 KSP 及不恢复运行中授权的要求。
- `origin` 必须为 `NATIVE_UI_USER`。`session_id` 只指 Broker 内当前用户启动的原生交互生命周期，Broker 随机分配，任何外部值无效。MVP 线对象不接受 `agent_id`、DSH 根会话 ID 或 Android 侧声称已经批准的字段。Host 只能依赖已验证 Broker 的用户来源约束及自己的本地批准。Broker UI 生命周期、Coordinator 和窄 Binder 的契约见 [B1](PHASE_1A_REMEDIATION_R2.md#b1)。
- **解析、速率与背压。** 每条完整控制消息为一个 UTF-8 JSON 对象。WebSocket 业务数据只接收文本帧。单个数据帧和重组后的单消息均不超过 32 KiB，标准关闭、ping/pong 帧只作传输控制。WebSocket ping/pong 不能续授权。拒绝任何扩展压缩、重复/未知字段、版本或类型、截断 UTF-8 和超限。授权 ID、会话 ID、随机 nonce、事务 ID 和媒体代次等标识均为至少 128 位的独立随机值，线编码采用 32 个小写十六进制字符的 128 位值。计数只接受规定范围内的整数 JSON number。候选流量每方向每连接最多平均 16 条/秒且突发最多 16 条，整个普通控制面每方向最多平均 32 条/秒且突发最多 32 条。普通待发队列每方向至多 32 条且 128 KiB，保留独立的紧急控制处理/调度及有界写入路径，不以丢弃撤销来消化流量。如果字节流背压阻止安全控制或队列失效，先在本地执行失败关闭步骤，再断开。Host 的 `R` 和活性截止不依赖 ACK 或网络排队。已进入可靠字节流的数据无法任意插队。
- **时间与失效。** 保留 60 秒审批、签发到激活最多 15 秒、签发起硬上限 5 分钟、2 秒活性挑战周期和自最后有效挑战 Host 发出时起最多 6 秒的活性窗口。激活时立即发出首个挑战，初始活性截止以该次发出时间计算。Host 每个授权只保留一个未决挑战。等于截止即过期。收到有效 offer 后的协商窗口最长 10 秒，且绝不长于当前硬截止或配对有效期。活性只接受当前连接、当前授权和当前挑战的单次应答，不能延长硬截止。Host 使用包含睡眠的单调时钟（候选 `QueryInterruptTimePrecise`），并监测电源、会话锁屏/解锁、注销和桌面变化。Android 用 `elapsedRealtime`、设备锁定/屏灭及当前前台 Activity 生命周期判断。休眠/恢复、时钟回拨或失信、任一端锁定/失去用户上下文，均作废所有受影响的授权及待审批，不在解锁后续用。连续性还须在最终提交处检查。仅靠异步平台通知不能证明准确的截止或切换顺序。平台事件的可观察性、调度与计时须验收。 [Windows 中断时间](https://learn.microsoft.com/en-us/windows/win32/api/realtimeapiset/nf-realtimeapiset-queryinterrupttimeprecise) · [Windows 中断时间语义](https://learn.microsoft.com/en-us/windows/win32/sysinfo/interrupt-time) · [Windows 电源事件](https://learn.microsoft.com/en-us/windows/win32/power/wm-powerbroadcast) · [Windows 会话事件](https://learn.microsoft.com/en-us/windows/win32/api/wtsapi32/nf-wtsapi32-wtsregistersessionnotification) · [Android 单调时钟](https://developer.android.com/reference/android/os/SystemClock#elapsedRealtime())

### 2. 授权状态和线消息

封套每条均有 `version` 和 `type`。`HELLO` 只带预期 `host_id`，`HELLO_OK` 确认 `host_id`、`host_epoch`、`pairing_id`、`connection_id`。之后每条消息回显 `connection_id`。Host 以已认证的连接对象作为入口，严格比较所报 ID。Host 稳定的安装级 `host_id` 与每次服务启动重建的 `host_epoch` 均绑定配对证书。重启时运行态表为空。

| 消息 | 方向 | 附加字段、时机及规则 |
| --- | --- | --- |
| `AUTH_REQUEST` | Broker → Host | `request_id`、原生 `session_id`、`origin`、`permissions` 和 `scope`。只接受规范中的两个权限集合。CONNECT 的 `scope` 必须是空对象。VIEW 的请求 `scope` 只接受 `{"target_source":"HOST_LOCAL"}`，或 `{"target_source":"PAIRED_REFERENCE","target_ref":"<已确认引用>"}`。后者引用已由该配对信任的单个目标，依然由 Host 与用户复核。不得枚举未获授权的显示器或发送文件/剪贴板范围。 |
| `AUTH_CHALLENGE` / `AUTH_CONFIRM` | Host → Broker / Broker → Host | Host 存固定的申请快照并返回 `request_id`、一次性随机 `nonce`、审批截止 UTC 表示 `approval_expires_at` 与快照 `request_snapshot`。Broker 用户确认当前快照后只回 `request_id` 与 `nonce`。Host 也必须由本地用户明确同意同一申请。Host 原生 UI 可缩小到合法权限，且不能扩大。 |
| `AUTH_GRANTED` / `AUTH_DENIED` | Host → Broker | Host 原子消费挑战，返回已签发的授权副本 `authorization`，或按 `request_id` 关联的稳定拒绝原因 `reason`。`ISSUED` 不能分配任何受管会话或画面资源。 |
| `AUTH_ACTIVATE` / `AUTH_ACTIVE` | Broker → Host / Host → Broker | 请求包含 `authorization_id`、`state_revision` 和 `session_id`。Broker 对合法有效范围、Windows 选取的实际目标及前台连续性作最终确认。Host 在同一连接重新核验配对、期限、目标和隔离证明。`ACTIVE` 转换时创建 `host_session_id`，`AUTH_ACTIVE` 回复 `authorization_id`、`host_session_id` 和当前 `state_revision`。仅收到对应的 `AUTH_ACTIVE` 后才可申请媒体。激活拒绝通过终态通知或关闭连接。 |
| `LIVENESS_CHALLENGE` / `LIVENESS_RESPONSE` | Host → Broker / Broker → Host | 双方回显 `authorization_id`、`host_session_id`、一次性 `challenge_id`。Host 发出时记录单调时间，Binder 查询或 ICE/RTCP 活动均不能续期。 |
| `SESSION_STATUS` / `AUTH_STATE` | Broker → Host / Host → Broker | 查询只引用本连接的 `authorization_id` 和 `host_session_id`。`AUTH_STATE` 通知 `authorization_id`、当前 `revocation_status` 和 `state_revision`。已创建会话时带 `host_session_id`。终止处理中带 `reason`、`fenced` 和 `cleanup_status`。仅当前连接持有可观察状态，终态记录只做短期回执，不可再用。 |
| `REVOKE` / `REVOKE_ACK` | Broker → Host / Host → Broker | 撤销引用待审批 `request_id` 或已签发的 `authorization_id`，二选一。Host 在栅栏后回复对应引用、`state_revision`（未签发时为 0）、`fenced` 及 `cleanup_status`，`cleanup_status` 为 `PENDING`、`COMPLETE` 或 `FAILED`。已关闭的同一引用撤销幂等。Broker 先停本地。在等不到 Host 确认时显示「本地已停止，等待 Host 确认」。 |

`authorization` 只读副本包含 `authorization_id`、`host_id`、`host_epoch`、`pairing_id`、`connection_id`、`session_id`、`origin`、`permissions`、`scope`、`issued_at`、`expires_at`、`revocation_status` 和 `state_revision`。UTC 毫秒字段用于显示，Host 用可信单调时钟执行截止。Host 内部绑定实际证书、真实 TLS 对象、一次性审批记录、对应 `host_session_id`、硬/活性截止，以及目标、媒体与部署证明的当前代次。审批 `nonce` 只在审批信封和内部记录出现，不是后续凭据。VIEW 的批准范围仅含 `desktop_id`、`display_id`、`target_generation`，由 Host 本地选择或对已确认引用核对。返回的实际目标和权限集合须在 Broker 原生界面可读。双端均显示 Host 名称及 `host_id`、配对设备、权限、显示目标（无 VIEW 时标为无）、期限及停止入口。`PENDING` 属于尚未签发的申请。授权状态为 `ISSUED`、`ACTIVE`、`REVOKING` 或终态 `REVOKED`、`EXPIRED`、`DISCONNECTED`、`FAILED`。合法主路径是 `PENDING → ISSUED → ACTIVE → REVOKING → 终态`。待审批可以拒绝、超时或取消，未激活的授权也可直接作废，不分配受管资源。`state_revision` 为该授权的单调递增整数，签发时为 1。终态与已回收的代次不能恢复。

`request_id`、审批 `nonce`、活性 `challenge_id`、媒体 `negotiation_id` 是不同上下文的标识。`op_seq` 只属于历史 `OP_INTENT` 的操作顺序。MVP 不注册 `OP_*`，请求包含 `op_seq` 也拒绝。重复授权确认和重复协商都不得产生第二个执行机会。Android 侧的 `ipc_request_id` 和本地确认挑战完全独立，也不出现在此线协议。

**字段约束。** `request_snapshot` 使用冻结的 `session_id`、`origin`、`permissions` 和申请 `scope`，不含秘密和可变 UI 字符串。批准的 `scope` 与申请对象不是同一类型。已核配对的 Host 标签、设备名称等来自可信本地设置，交互式桌面和显示器名称如需显示只从同意对象取得，名称不是身份。所有 UTC 表示用非负整数 Unix 毫秒。`state_revision` 为 1 至 2^53−1 的整数，未签发撤销回执为 0。失效原因采用封闭枚举 `DENIED_IDENTITY`、`DENIED_SCOPE`、`INVALID_STATE`、`EXPIRED`、`REVOKED`、`DISCONNECTED`、`REPLAY`、`POLICY_UNAVAILABLE`、`TARGET_INVALID`、`MEDIA_UNSUPPORTED`、`MEDIA_FAILED`、`PATH_CHANGE`、`PROTOCOL_ERROR`、`LIMIT_EXCEEDED`。身份未知的请求只得到最小错误或连接关闭。复现合法重复的撤销回执不触发新的状态转换。解析错误、未知消息、越界或顺序错误依类型拒绝或终止受影响的连接，均不能刷新期限。

**授权状态验证。** Host 各层只使用自己保存的已认证连接、配对身份、会话/媒体引用和当前状态。客户端传入匹配字符串是必要回显，无法替代实物绑定。签发或激活后若本地停止、任一可信条件不成立或授权过期，Host 至少在后续释放数据前完成封锁。活动会话最终结束时不重用 `session_id`、`host_session_id`、`authorization_id` 或对应媒体事务。清理状态为 `FAILED` 时后端仍保持不可发送，后续启用须重新通过部署和后端健康核验。

```mermaid
stateDiagram-v2
    [*] --> Pending
    Pending --> Issued: 双端确认并消费审批挑战
    Pending --> Terminal: 拒绝 超时 或取消
    Issued --> Active: 原连接复核和激活
    Issued --> Terminal: 激活失败或超时
    Active --> Revoking: R 生效
    Revoking --> Terminal: 有限清理结束或失败
    Terminal --> [*]
```

<a id="mvp-media-wire"></a>

### 3. WebRTC 媒体绑定与消息

只有当前 CONNECT+VIEW 且 `ACTIVE` 的受管会话可创建一路媒体。媒体记录的主键是 Host 内部真实 TLS 对象、受管 Host 会话及不可变媒体实例。所有媒体信令共用 `host_id`、`host_epoch`、`pairing_id`、`connection_id`、`host_session_id`、`authorization_id`、`negotiation_id`。这些线字段只是查找提示，必须匹配权威对象。Host 记录还绑定双方 TLS 配对证书身份、`session_id`、桌面及 `target_generation`、Windows 隔离证明代次、`media_generation`、当前期限、双方 SDP 指纹、两端各自实际验证的 DTLS 对端及锁定的传输路径。对同一张客户端证书的两个 TLS 连接也照此区分。Host 的 `host_session_id` 不是 Broker 的 `session_id`。

| 消息 | 方向 | 必要字段与状态规则 |
| --- | --- | --- |
| `MEDIA_OFFER` | Broker → Host | 公共绑定字段、`sdp` 和 `broker_sdp_fingerprint`。Broker 为此唯一尝试生成 `negotiation_id` 及新 DTLS 端点。Host 在 `ACTIVE` 下先核对实际连接和授权，原子消费本授权唯一的协商槽。随后校验 SDP，并生成 `media_generation` 和新 DTLS 端点。 |
| `MEDIA_ANSWER` | Host → Broker | 公共绑定字段、`media_generation`、`sdp`、`host_sdp_fingerprint`。必须在原 mTLS 连接收到。两端校验显式字段与当前视频段的唯一有效 SDP 指纹一致。禁止互相冲突的指纹或算法。Host 答复只能是视频 `sendonly`，Broker offer 只能是视频 `recvonly`。SDP 每条上限 24 KiB。 |
| `MEDIA_CANDIDATE` / `MEDIA_CANDIDATES_END` | 双向 | 公共绑定字段、`media_generation`、`candidate_seq`。候选消息另含 `mid`、当前本端 ICE `ufrag`、`candidate`（最多 1024 字节）。双方只在 answer 后通过原连接交换初始媒体候选。`candidate_seq` 各方向从 1 严格递增，单端最多 64 个候选，结束消息使用下一个序号且只出现一次。MVP 使用独立候选消息，SDP 不携带候选或 end-of-candidates。候选、序号或 `ufrag` 与原 SDP/事务/路径不匹配即关闭受影响授权。已锁路径后再收到该授权的候选或重协商视为失效。 |
| `MEDIA_READY` / `MEDIA_ACTIVE` | Broker → Host / Host → Broker | 公共绑定字段与 `media_generation`。READY 只在双方的候选结束消息均已处理、Broker 已锁定自己的候选对并从实际 DTLS 握手验证 Host 指纹后发送。若 READY 先于 Host 完成本地校验，仅记录当前事务已收到确认，不发帧，待 Host 校验完成或期限关闭。Host 也须独立锁定候选对并验证 Broker 的 DTLS 证书与 offer 指纹匹配。两个指纹都由本端库提供实际验证结果，远端 READY 不替代 Host 本地验证。Host 通过原控制流发送带 `state_revision` 的 `MEDIA_ACTIVE`，只有该通告已交给控制流并且授权仍有效，才允许启动捕获并经媒体门禁发送视频。Broker 仅在处理对应 `MEDIA_ACTIVE` 且本地条件仍有效时渲染。先到的媒体丢弃。 |
| `MEDIA_DENIED` / `MEDIA_CLOSED` | Host → Broker | 公共绑定字段及稳定 `reason`，已创建对象时含 `media_generation` 和当前 `state_revision`。拒绝启动或通知曾建立的代次已作废。未知连接/引用仅获得最小协议错误或断开，不回显目标和其他会话。已知授权协商失败、超时、媒体失效或收到有效撤销后走 `R`，不在本授权重试。Broker 或 Windows 本地用户均可通过授权撤销停止。 |

**媒体约束。** 仅允许一条协商视频轨道、必要的 ICE/DTLS 和受限 RTCP。拒绝音频和上行媒体，包含标为 inactive 的多余媒体段，拒绝 `m=application`、SCTP、数据通道和额外轨道。后端也禁止建立这些收发器，收到违规媒体不能导向通用执行入口。初始候选与实际选中的路径必须位于 Host/Broker 受管网络白名单和已批准的 UDP 端口范围，不接受任意中继、额外目的地或另行指定的发现服务。候选处理只能建立受管传输关联，不能提前启用受保护输出。RTCP 不改变权限、目标及活性，RTCP 触发的重传仍走同一门禁。两个 SDP 指纹确认的是当前 DTLS 对端。配对 mTLS 证书确认的是长期配对主体，两者不能互换。 [JSEP](https://datatracker.ietf.org/doc/html/rfc9429) · [Trickle ICE](https://datatracker.ietf.org/doc/html/rfc8838) · [WebRTC 安全架构](https://datatracker.ietf.org/doc/html/rfc8827#section-4.3)

**路径冻结。** 双方只允许初始候选发现与提名，在任何受保护发送/渲染前锁定唯一候选对、UDP 端点与当前 DTLS 关联。允许初始建链用的标准探测。观察到已认证的路径变化、候选对或远端地址替换、媒体连接断开、ICE restart、DTLS 关联更换或重协商时，先失效再处理任何新路径。未验证来包直接丢弃，不把普通网络噪音视为迁移。V1.0 禁止媒体迁移。旧连接、旧 epoch、失效代次、用过的协商事务或旧对象回调无法绑到新的授权。重放旧信令信封因绑定失败而拒绝。新的信封本身也不能转移已关闭的 DTLS/SRTP 状态。两端的 SDP 由本次可信媒体对象产生，无外部 SDP 注入接口。故障后重新做完整 mTLS、双端同意、签发、激活与媒体协商，要重新生成两端媒体端点及 SRTP 上下文。IP、端口、证书重复出现均无复用授权的效果。

```mermaid
stateDiagram-v2
    [*] --> NoMedia
    NoMedia --> Negotiating: ACTIVE VIEW 和一次性 offer
    Negotiating --> Bound: answer 候选冻结且 DTLS 校验
    Bound --> Streaming: READY 且 MEDIA_ACTIVE
    Negotiating --> Fenced: R 超时或失效
    Bound --> Fenced: R 撤销或失效
    Streaming --> Fenced: R 撤销或失效
    Fenced --> Closed: 清空队列和缓存并销毁
    Closed --> [*]
```

<a id="mvp-revocation"></a>

### 4. 统一撤销栅栏 R 与最终网络提交 C

1. **单一顺序。** Host 以每条受管授权为一个最终提交域。普通包、重传包、任何该实例的受保护媒体输出及 `R` 都经过同一门禁。`C` 是立即向非阻塞 socket 提交一个有限包的系统调用入口，或等效已验明的最终平台提交点。编码完成、入队、获取发送许可、生成 SRTP 包均不是 `C`。在与 `R` 互斥的同一短临界区内从权威表复核 `ACTIVE`、VIEW、真实连接、已验证指纹、已锁路径、Host/目标/媒体/部署代次和期限，随即执行一次有界提交。每次只准一个包，提交之间不得复用许可。撤销请求或期限失效的可观察标记优先阻止新发送者取得门禁。原子布尔值单独检查后离开门禁再发送不符合。非阻塞返回待重试时，下一次必须重新进入门禁。队列或库不得把调用改成授权门禁不可见的更晚提交。
2. **R 的生效。** Windows 本地停止、Android 撤销、连接失效、权限/配置漂移、到期或目标变化触发同一 `R`。阻止新入场后，在上述门禁内将授权标为 `REVOKING` 并关闭入口、作废当前媒体对象与一切队列引用，立即拒绝新媒体提交、普通发送、重传和晚到回调。未提交的编码工作、待发包、受保护暂存槽、重传缓存及待处理反馈均在栅栏处被逻辑清空和隔离。门禁外停止捕获/编码、释放实际内存、清空重传历史并销毁实例。异步销毁失败保持终态和不可发送，不能重新激活。`R` 不等待线程退出、编解码、文件写入、网络 ACK 或模型结果。
3. **先后语义。** `R` 先于 `C`，该包的系统调用记录为零，正常发包及 RTX 同样处理。`C` 先于 `R`，最多该次有界提交已交给 OS，不能撤回。最终入口在每次提交前重新检查截止并优先处理失效。持续调度、时钟或期限判定失去可信性即停止。须验收最后状态读取到系统调用之间的调度行为和截止检查。若库会在这两步之间延迟提交，且无法在其最终出口复核，不能启用该路径或宣称实际到期保证。用独立活性截止约束网络分区，仅在 Host 正常调度且计时可信时适用 6 秒安全目标。Broker 在收到关闭前也可独立立即停画面、清未显示缓冲、停止活性，终态拒绝旧帧。
4. **启用前提。** 必须证明实际库或适配层在所有受保护输出的最终发送与地址替换前提供此门禁，并证明重传缓存可清理。源码中只发现上层 TailRTC 入队和关闭 API，见 [B3 证据](PHASE_1A_REMEDIATION_R2.md#b3)。当前未获证明，`REMOTE_VIEW` 保持关闭。替代可评审受管 Host 自有的受限单向视频传输，同样必须绑定控制连接的活授权并隔离背压。任何采用 TLS 流的方案若无法控制库缓冲的最终提交，也保持关闭。本规范未启用替代协议。已有 TailRemote 控制通道不得回退使用。

MVP 相关替身、并发顺序与平台证据要求见 [测试计划](REMOTE_PROTOCOL_TEST_PLAN.md#mvp-tests)。所有用例在 R2 仍未执行。

## Phase 1A 历史基准（OUT OF SCOPE 的内容保留）

以下保留首次审计所见的协议基准。原 `1、`4–`8 涉及的主 Agent 发起、七项权限及 `OP_*`，以及 `9 的按键/按钮残留处理，均不是 MVP 实施口径。MVP 的画面及授权清理以上述 `R` 为准。基准同时保留认证方案、配对及时间参数的来历。

状态：设计草案，提交项目负责人审查。协议版本：`1`。本阶段仅定义授权面，所有远控能力保持关闭。

**设计结论**：Android 与 Windows Host 使用双向 TLS 验证配对身份，Windows 在本地确认之后签发有状态、短期、单连接绑定的授权。Windows 执行端独立复核每一个副作用。使用方拿到的是授权记录的引用，只有在原认证连接上才能查表使用。V1 不需要共享 HMAC 密钥，也不需要能够脱离 Host 验证的签名令牌。

配套：[权限矩阵](REMOTE_PERMISSION_MATRIX.md) · [威胁模型](REMOTE_THREAT_MODEL.md) · [测试计划](REMOTE_PROTOCOL_TEST_PLAN.md)

## 1. 角色、边界和授权条件

| 角色 | 职责 |
| --- | --- |
| DSH 主会话与主 Agent | 提出远控请求。请求携带结构化意图，模型输出仅是候选动作。 |
| Android Remote Broker | 拥有配对信任记录、Keystore 身份和专用连接。可信运行时提供调用 Agent、根会话和发起来源。原生 UI 收集明确授权、展示会话状态并提供停止入口。 |
| Windows Host 授权服务 | 校验配对、连接与申请。通过受信任的 Windows 本地 UI 向用户确认，再签发授权。维护权威状态、有效期、重放检查和撤销。 |
| Windows Host 执行端 | 在输入、数据披露或其他副作用发生前核对授权。Windows 本地策略可以拒绝动作，Android 的判断不能覆盖它。 |

V1 只接受**用户在前台明确启动的、已识别的主 Agent 会话**。即使远控授权存在，Android 的本地禁止规则也可进一步拒绝请求。`SessionMode` 决定界面和工具可用性，`ReadOnly` / `Ask` / `Full` 决定现有 DSH 工具如何审批。在 Remote 路径上，两者的任何组合都只能提供额外限制，不能创建或升级 Remote 授权。V1 的主 Agent 限制同时覆盖查看和控制。子 Agent、Automation、通用 MCP 和无可信身份的调用者均不得创建、使用或续用授权。完整判定见[权限矩阵](REMOTE_PERMISSION_MATRIX.md)。

**必须先验证 Android 调用方边界。** 当前 `EngineService` 使用 `android:process=":engine"`。分进程本身不是 UID 隔离，不能据此保护 Keystore alias、连接或调用方元数据。建议将 Broker 及专用授权 UI 放进独立、非共享 UID 的组件，使用受 OS 身份约束的窄 IPC，绑定由可信运行时建立的任务和 Agent 身份。Broker 不提供通用签名、任意网络转发、任意 Host 选择或授信 API。隔离 Broker 仍不能让同一引擎进程内的恶意代码自动获得可信身份。Remote 会话应使用经验证的受管运行环境，排除不受信任的进程内插件、通用 MCP 和可访问配对凭据的执行通道。无法证明凭据与调用方隔离时，Agent 远控保持关闭。Windows 不能凭客户端声明分辨某个 Harness Agent，需依赖已配对、隔离并通过验收的 Broker 执行此边界。 [Lazy DSH Manifest](https://github.com/lazy-fur2025/lazy-dsh/blob/8d600a1f2596a315a280a7d9b20cabc716508859/app/src/main/AndroidManifest.xml#L196-L203) · [Android 进程模型](https://developer.android.com/guide/components/processes-and-threads#Processes) · [隔离服务说明](https://developer.android.com/guide/topics/manifest/service-element#isolated)

**必须控制 Windows 的所有入口。** V1 推荐独立的 Agent 接入端口，TLS 在 Host 授权服务终止。它只接受 V1 消息及受授权的媒体通道。只要 Agent 运行环境仍能以现有 TailRemote 方式对同一 Windows 目标建立普通控制会话，就无法保证 V1 边界。部署时须禁用该目标的旧入口，或从 Agent 及其代理服务的网络路径和身份上强制隔离。不能把同一 Host 的普通 TailRemote 控制凭据交给 Broker、Agent、浏览器或通用 MCP。 [TailRemote 连接认证](https://github.com/LewisOrton/tailremote/blob/38c2dde9fd7676e7f7ddf83206569d984089899f/windows/host/HostAuth.cpp#L248-L281) · [现有数据通道分派](https://github.com/LewisOrton/tailremote/blob/38c2dde9fd7676e7f7ddf83206569d984089899f/windows/host/rtc/Session.cpp#L155-L199)

## 2. 认证方案比较

| 方案 | 优点 | 局限和决定 |
| --- | --- | --- |
| HMAC-SHA-256，每对设备一个密钥 | 轻量，双方可借助平台密钥设施保护本地副本。 | 要安全交付同一秘密。持有密钥的任一方都能生成有效 MAC，不能仅靠 MAC 确认是哪一方签发。仍需另做 Host 绑定、过期、撤销和防重放。V1 不采用应用层 HMAC。 [RFC 2104](https://datatracker.ietf.org/doc/html/rfc2104) |
| 非对称签名授权，例如 JWS | Host 私钥留在 Host，其他服务可用公钥验证明确的发行方与授权内容。适合日后有跨进程或独立验证方的架构。 | 单靠签名不能阻止令牌复制，也不能即时撤销。还要单独设计持钥证明、受众校验、密钥轮换和撤销状态查询。V1 的发行者和最终验证者是同一个 Host，额外签名收益有限。 [RFC 7515](https://datatracker.ietf.org/doc/html/rfc7515) · [RFC 8705 `3](https://datatracker.ietf.org/doc/html/rfc8705#section-3) |
| **TLS 1.3 双向认证 + Host 内存授权表** | 两方通过标准库证明持钥，Host 查原连接的实时状态。断线或进程重启销毁授权，同一状态可用于撤销与执行的排序。 | 需要端到端 TLS 和可审查的配对流程。不能在失去连接后继续工作。V1 推荐。TLS 提供通道认证，应用层仍要验证会话和请求序号。 [RFC 8446](https://datatracker.ietf.org/doc/html/rfc8446) · [RFC 8705 `2–3](https://datatracker.ietf.org/doc/html/rfc8705#section-2) |

TLS 由受支持的平台或成熟 TLS 库完成。建议先验证 P-256 证书身份在 Android Keystore 和 Windows CNG 的互通，再冻结产品部署配置。客户端严查 Host 已登记证书与 SAN，服务端严查已登记客户端证书，两方均检查适用的证书有效期、用途和密钥策略。只允许对应配对记录的证书，公有 CA 或 tailnet 成员身份本身不能获得 Remote 身份。设备地址、普通 Direct 口令、会话 Cookie、转发代理传来的身份头均不能替代。V1 禁用 TLS 0-RTT、会话恢复和跨连接连接池复用。版本不兼容或 TLS 配置不可用时拒绝。 [TLS 1.3 早期数据](https://datatracker.ietf.org/doc/html/rfc8446#section-8) · [Android 网络信任配置](https://developer.android.com/privacy-and-security/security-config)

## 3. 配对与本地密钥

1. **本地初始化。** Broker 生成不可导出的 Android Keystore 客户端身份密钥。Windows 授权服务用独立服务身份生成 TLS Host 私钥，建立安装级 `host_id`。Host 标签和地址是展示及路由数据，`host_id` 只有在配对记录与证书匹配后才可信。
2. **带外验证。** 从本地 Windows 界面取 Host 地址、`host_id` 和证书或完整指纹，从 Android 原生界面取客户端证书或完整指纹。通过受信任的线下交换，例如本地显示二维码或本地导入配对文件，让两端操作者分别核对并确认。完整指纹使用标准 SHA-256 证书指纹，是未来 TLS 握手中匹配对端证书的依据。交换指纹不需要先连接未配对的 Host。两端只启用经带外确认的配对记录。
3. **存储信任。** Android 记录 `host_id`、预期 DNS 名称或 IP SAN、Host 证书身份。Windows 记录 `pairing_id`、客户端证书身份、设备标签及可授予的权限上限。交换和保存公开证书，不传输私钥。未完成双方确认的配对不接受授权申请。配对本身不提供查看或控制权限。
4. **轮换、遗失或恢复。** 证书变化、密钥失效、任一端解除配对时，先终止该端相应活跃授权并清除待确认请求，再要求重新验证配对。丢失 Android 设备时应在 Windows 本地撤销整条配对。断线一端的撤销不能被视为已更新另一端的长期信任记录。保持安装标识而更换密钥时仍须重新确认。镜像克隆和备份恢复不得携带可复用的 Host 身份，重新安装按新 Host 配对。若身份已被克隆，单靠 `host_id` 无法区分两个实例，必须废止旧配对。

**Android Keystore。** 私钥只用于 TLS 客户端身份，由 Broker 私有别名调用。优先使用硬件支持的密钥，使用 `KeyInfo` 确认安全级别，StrongBox 可用性不是默认假设。部署若允许软件支持的设备，需明确标记该安全级别。每次授权请求仍要先在前台确认，原生 UI 可按部署策略要求系统身份验证。V1 不假定 TLS 库能用需要逐次生物识别授权的 Keystore 密钥完成握手。应用身份验证与 TLS 持钥证明分别验收。Keystore 防止导出并不阻止已获相同 UID 权限的进程请求用密钥。 [Android Keystore](https://developer.android.com/privacy-and-security/keystore) · [Android 生物识别与 CryptoObject](https://developer.android.com/identity/sign-in/biometric-auth)

**Windows CNG 和 DPAPI。** 优先在 CNG KSP 中生成不可导出的 TLS Host 私钥，可用时采用 TPM 支持的 KSP。只允许远控授权服务身份使用密钥，运行模式切换须重新验证访问控制。DPAPI 用于保护该身份下的静态配对数据库或确实无法留在 KSP 中的密钥材料。后者仅能作为明确评审通过的较低保护级别，解密后材料会出现在服务内存中。DPAPI 使用固定服务身份、可用的用户配置文件、用户范围和受限文件 ACL。`CRYPTPROTECT_LOCAL_MACHINE` 允许同机其他用户在取得数据后解密，不作为 V1 默认方案。保留配对记录所需的持久状态，**不恢复运行中的授权、队列或连接句柄**。 [Windows CNG KSP](https://learn.microsoft.com/windows/win32/seccertenroll/cng-key-storage-providers) · [Windows 服务访问控制](https://learn.microsoft.com/en-us/windows/win32/services/service-security-and-access-rights) · [DPAPI 保护范围](https://learn.microsoft.com/en-us/windows/win32/api/dpapi/nf-dpapi-cryptprotectdata)

## 4. 数据流图

图中的 Host 执行端和画面出口是未来的接入点。Phase 1A 不启动或连接这些组件。

```mermaid
flowchart LR
    subgraph android["Android"]
        AUI["发起用户 · 原生确认与停止"]
        DSH["主 Agent · 提案"]
        EXT["子 Agent / Automation / 通用 MCP"]
        B["Remote Broker · 可信身份与本地门禁"]
        K["Android Keystore · 客户端 TLS 私钥"]
        P["配对记录 · Host 证书身份"]
        C["受管画面接收端"]
        DSH -->|"结构化请求 + 可信运行时上下文"| B
        EXT -->|"缺少 V1 允许的调用身份：拒绝"| B
        AUI -->|"确认范围 / 本地撤销"| B
        B --- K
        B --- P
        B -->|"仅交付当前被授权的画面"| C
    end
    subgraph windows["Windows Host"]
        H["V1 TLS 入口 · Host 身份与配对检查"]
        S["授权状态表 · 幂等撤销和活性挑战"]
        UI["Windows 本地用户 · 配对 / 确认 / 撤销"]
        Q["待执行队列 · 不携带执行许可"]
        F["执行前验证和撤销栅栏"]
        O["受管输入 / 数据操作 / 画面出口"]
        R["Host 清理器 · 释放输入和清理暂存"]
        HK["CNG 私钥 · DPAPI 保护配对记录"]
        H --- HK
        H -->|"申请 / 操作引用 / 活性应答"| S
        S -->|"展示固定申请范围"| UI
        UI -->|"确认 / 停止"| S
        S -->|"当前画面许可"| O
        S -->|"预校验通过"| Q
        Q --> F
        S -->|"当前权限 / 状态 / 目标 / 截止时间"| F
        F -->|"允许后提交一个受限处理单元"| O
        S -->|"撤销 / 到期 / 断线"| R
        R -->|"停止新副作用后清理"| O
        O -->|"受授权数据或结果"| H
        S -->|"授权引用与状态 / 挑战 / 停止确认"| H
    end
    AUI -.->|"带外互核两个证书身份"| UI
    B <-->|"端到端 mTLS · 同一连接上的请求与结果"| H
```

## 5. 数据模型

`RemotePermission` 是封闭枚举。V1 只接受 `REMOTE_CONNECT`、`REMOTE_VIEW`、`REMOTE_MOUSE`、`REMOTE_KEYBOARD`、`REMOTE_CLIPBOARD`、`REMOTE_FILE`、`REMOTE_DISPLAY`。使用集合语义，重复或未知值拒绝。具体动作及权限组合以[权限矩阵](REMOTE_PERMISSION_MATRIX.md)为准。

`RemoteAuthorization` 由 Host 创建并保存在连接生命周期内。Android 可以保有只读副本以显示和预判。**记录完整性来自受认证通道及 Host 查表。对方提交的记录、权限或状态字段不能代替 Host 状态。**

| 字段 | 语义与来源 |
| --- | --- |
| `authorization_id` | Host 生成的不透明随机 ID，至少 128 位随机性。授权引用只在单一 Host 实例、配对和连接上下文内有意义。 |
| `session_id` | DSH 根会话 ID，由可信运行时给 Broker。与远控的 `connection_id` 分开存储。 |
| `agent_id` | 当前主 Agent 的实际运行实例 ID，来源同上。主 Agent 重建、切换或结束后，旧授权失效。 |
| `host_id` | Windows 安装级 ID，与已登记的 Host TLS 身份绑定。 |
| `pairing_id` | Host 记录的配对关系 ID，关联客户端证书身份、权限上限和本地安全策略。 |
| `connection_id` / `host_epoch` | 在完整认证后生成的连接 ID 和 Host 进程启动时生成的代次 ID，分别是独立的不透明随机值。Host 依据服务端的真实连接对象确定关联，比较客户端的回显值。 |
| `permissions` | Windows 明确批准的权限集合，是 Android 请求、配对上限和 Host 本地策略的交集。 |
| `scope` | 已同意的 Windows 交互式桌面、允许的捕获屏幕及其初始目标，另包含剪贴板和文件允许的方向、选定暂存根或其他必需范围。未给出的范围一律关闭，未绑定目标不可随意替换。详见权限矩阵。 |
| `issued_at` | Host 签发时的 UTC 时间戳，整数 Unix 毫秒，用于展示与审计。 |
| `expires_at` | Host 硬截止的 UTC 表示，整数 Unix 毫秒。实际使用 Host 单调时钟执行硬截止，过期不受 Android 时钟影响。 |
| `nonce` | Host 发出的单次审批挑战，至少 128 位随机性，绑定原连接、请求及范围。签发、拒绝或超时后作废。激活后留作签发关联记录，不能作为操作凭据。 |
| `revocation_status` | Host 的可变状态 `ISSUED`、`ACTIVE`、`REVOKING` 或终态 `REVOKED`、`EXPIRED`、`DISCONNECTED`、`FAILED`。`ISSUED` 尚未激活。排队确认时尚未签发授权，见状态图。 |
| `state_revision` / `reason` | Host 单调增加的状态修订号和原因枚举，供客户端处理乱序通知与审计。 |
| `origin` | 通过 Broker 验证的前台用户发起主 Agent 上下文。Host 仅接受此来源。 |
| Host 内部字段 | 真实连接句柄、客户端证书身份、Host 单调硬截止和活性截止、期望的 `op_seq`、目标代次、取消信号、待执行队列、输入所有权和清理结果。 |

随机协议 ID、nonce 和运行代次由系统随机源生成。消息使用 UTF-8 JSON，每条消息一个对象，封套含 `version` 和 `type`，认证完成后的业务消息回显 `connection_id`。元数据和消息采用协议白名单与严格解析，拒绝缺字段、未知字段、重复 JSON 键、超长 ID、越界数值及未知版本。客户端请求不得携带可决定身份或权限的自由格式布尔标志。审批快照和 IPC 的调用方信息与模型参数分开，其完整性是上线前提。 [RFC 8259 `4](https://datatracker.ietf.org/doc/html/rfc8259#section-4)

`scope` 只使用受 Host 控制的资源引用。基本范围包括 `desktop_id`、`display_ids`、`initial_display_id`、`clipboard_directions`、`file_directions`、`file_refs` 和 `staging_root_ref`。其中方向字段是集合，未设置代表禁止该方向。`REMOTE_VIEW` 需要已绑定的桌面和初始显示，且初始显示在批准集合内。`REMOTE_FILE` 的每个方向必须有相应文件引用或专用的暂存根引用。不要把未经校验的路径或屏幕序号当成目标身份。具体显示可以由 Host 本地选择后在激活前冻结，见下节。

## 6. 消息与签发顺序

使用一个端到端认证的、可靠有序的 V1 控制流。可选传输实现是专用 mTLS WSS 子协议，必须绑定同一个 Host 活连接对象。下表是授权协议语义，实际输入数据格式及媒体传输留给后续阶段。每个连接只允许一个待确认请求和一条授权。重新申请、升级或降级须先撤销旧授权，再创建新连接并重新确认，避免旧请求沿用改变后的权限。

| 消息 | 方向 | 必要关联与 Host 处理 |
| --- | --- | --- |
| `HELLO` / `HELLO_OK` | A→H / H→A | 协议版本及预期 `host_id`。完成 TLS 双向认证后，Host 回复当前 `host_id`、`host_epoch`、`pairing_id`、`connection_id`。此阶段不得返回桌面画面、音频、文件、剪贴板或未授权显示清单。 |
| `AUTH_REQUEST` | A→H | `request_id`、连接上下文、受信任 `session_id` / `agent_id` / `origin`、申请权限和范围。Host 按配对策略预检，创建限时、一次性的 `nonce`，回复 `AUTH_CHALLENGE`。 |
| `AUTH_CHALLENGE` | H→A | `request_id`、`nonce`、审批截止和 Host 持有的申请快照。Android 对照自己的申请，确认显示内容未被替换。 |
| `AUTH_CONFIRM` | A→H | `request_id`、连接上下文和挑战 `nonce`。Broker 原生 UI 确认后才发出。Host 原生 UI 必须也确认同一申请的 Host、设备、主体、权限和目标。Host 界面可缩小范围；若缩小，Android 需核对实际授权，扩大请求范围须拒绝。 |
| `AUTH_GRANTED` / `AUTH_DENIED` | H→A | 消费该 `nonce` 与请求，返回只读授权副本（`ISSUED`）或安全的拒绝类别。签发动作原子检查连接仍存活、配对未撤销、确认快照相同、双端同意、必要权限已满足。Host 用户双击、重复包或并发确认只产生一次授权。 |
| `AUTH_ACTIVATE` / `AUTH_ACTIVE` | A→H / H→A | Android 检查返回确为对应申请，范围未扩大、主体仍在前台，以 `authorization_id` 和当前 `state_revision` 确认激活。若 Windows 本地选择了此前未指定的具体目标，Android 先由用户在原生 UI 确认实际目标。Host 复核有效期、连接和策略，必要时独占操作目标，原子转换到 `ACTIVE` 并确认。未获确认前 Android 不请求数据，`ISSUED` 状态下 Host 不入队、不分配远程会话资源、不输出数据。 |
| `OP_INTENT` / `OP_RESULT` | A→H / H→A | 请求含 `authorization_id`、`connection_id`、`session_id`、`agent_id`、`op_seq`、枚举操作及其参数、明确目标和目标代次。提交身份由 Broker 上下文绑定。Host 查表、判定权限、接收一次后排队，再于执行前复验。响应按原序号区分已拒绝、已排队、已提交、已完成、已取消、部分完成及结果未知。已排队不表示已执行。 |
| `OP_STATUS` | A→H | 同一连接和当前授权下按原 `op_seq` 查询短期状态，回复 `OP_RESULT`，没有执行语义。已淘汰的状态只报告未知。 |
| `LIVENESS_CHALLENGE` / `LIVENESS_RESPONSE` | H→A / A→H | Host 为当前授权生成一次性挑战，同一时刻仅一个未决。Broker 仍处于前台认可的活跃上下文才应答。Host 将活性截止锚定在该挑战的 Host 发出时间，重复、延迟、提前预送或旧连接应答不能续期。 |
| `REVOKE` / `REVOKE_ACK` | A→H / H→A | 当前连接的授权 ID 或待确认请求 ID。收到有效撤销后优先停止接收后续操作，撤销幂等。确认分别标记 `fenced` 和 `cleanup_status`，含当前 `state_revision`。Windows 本地停止触发同一状态转换，可发出相同语义的 `AUTH_STATE` 通知。 |

以下时序省略了拒绝分支。任何一步失败，都按独立的状态图终止。

```mermaid
sequenceDiagram
    actor AU as Android 用户
    participant B as Android Broker
    participant H as Windows Host
    actor WU as Windows 用户
    AU->>B: 从前台主会话发起申请
    B->>H: 双向 TLS 和 HELLO
    H-->>B: HELLO_OK，绑定本次连接
    B->>H: AUTH_REQUEST
    H-->>B: AUTH_CHALLENGE
    AU->>B: 确认原生界面的申请内容
    B->>H: AUTH_CONFIRM
    H->>WU: 展示固定申请与本地目标
    WU->>H: 批准允许的范围
    H-->>B: AUTH_GRANTED，状态 ISSUED
    B->>H: 核对范围后发送 AUTH_ACTIVATE
    H-->>B: AUTH_ACTIVE
    H-->>B: LIVENESS_CHALLENGE
    B->>H: LIVENESS_RESPONSE
    B->>H: OP_INTENT
    H->>H: 校验、受限入队、提交前复验
    H-->>B: OP_RESULT
    AU->>B: 停止，Broker 立即关闭本地出口
    B->>H: REVOKE
    H->>H: 关闭入队，执行撤销栅栏及清理
    H-->>B: REVOKE_ACK 或后续 AUTH_STATE
```

**`CONNECT` 的前置关系。** 认证通道建立只允许配对已完成的双方做授权管理，不产生 Remote 权限。启动实际远程会话资源依赖经明确授予的 `REMOTE_CONNECT`，其余六种权限均需同时持有 `REMOTE_CONNECT`。连接仅允许有限元数据及活性消息，不发送画面。任何可读内容和副作用都要匹配额外权限。Android 通过已配对的 Host 和经确认的目标引用发起申请，或请求由 Windows 本地操作者选择显示目标。未授权前不远程枚举显示器。Host 选择的具体目标在 Android 最终激活前展示并确认。

**防重放。** `nonce` 用于审批，一次性消费，即使重发相同确认也不重签。操作侧使用每个授权从 1 开始的严格递增 `op_seq`，范围 `1…2^53−1`。单个 Broker 发送器统一分配序号。Host 在入队前原子消费本次期望值，其生命周期持续到连接终止，计数不会回绕。低于期望值按重放拒绝，高于期望值按协议不同步拒绝并关闭该授权连接。队满、参数不合法、权限不足等对已识别且序号正确的操作给出明确拒绝，并消费该序号，避免旧请求延迟获准。队列条目持 Host 内部引用，执行前校验其消费与状态，执行线程不二次消费序号。丢失结果时查询原操作的状态或报告未知，不以另一序号自动重发。应用级探活与撤销优先于效果队列，不走操作序号。TLS 重连始终有新 `connection_id`，即使证书相同也需要新的 `nonce` 和双端确认。

**时间和队列参数。** 设计基线为审批窗口 60 秒、签发至激活最长 15 秒、从签发起授权硬上限 5 分钟、探活间隔 2 秒、有效活性窗口最长 6 秒、从 Host 收到请求起待执行操作驻留最长 1 秒。Host 在激活时设置初始活性截止并立即发出首个活性挑战。硬截止与活性截止取较早值。每个 Host 交互式桌面最多一条活动控制授权，待执行队列每授权最多 32 项。读数据也受其方向、资源和时间预算限制。以上是首轮验收目标，需经假时钟与设备能力验证后冻结。Host 使用包含睡眠或可在休眠恢复事件上主动失效的单调计时方案。Android 使用 `elapsedRealtime` 加同类前台、锁屏和休眠事件。签发时取一次 Host UTC/单调时钟配对。系统时钟回拨、休眠恢复、计时状态不可信或不可判定时关闭旧授权。探活不得改变硬截止。已在传输中的消息有顺序约束，撤销不能越过已发送的字节。协议限制单条消息大小和待发送数据量，文件与媒体大流量不占用控制线。网络阻塞时关闭本地连接，并依靠 Host 独立活性截止。 [Android SystemClock](https://developer.android.com/reference/android/os/SystemClock)

## 7. AuthorizationVerifier 的判定顺序

1. 确定经配对的 Host 和客户端证书身份、V1 版本与 Host 内部连接对象。来源缺失或控制面不可用直接拒绝。
2. 查 Host 授权记录。逐一检查 `host_id`、`host_epoch`、`pairing_id`、连接对象、`connection_id`、`session_id`、`agent_id`、`origin`。Android 还须当场核对实际调用方与前台根会话。Host 不信任请求自报的身份或权限。
3. 检查配对与授权均未撤销，状态为 `ACTIVE`，硬截止与活性截止都未到，当前桌面和显示目标依然有效。时间等于截止时即拒绝。
4. 从动作类别与数据方向推导权限，要求授权集合完整包含所需权限，并校验同意的目标范围。验证输入格式、长度和资源预算。
5. 对完整通过第 1–3 步、具有可识别协议封套和序号的操作，Host 在同一入场判定中原子检查并消费序号。第 4 步结果为拒绝或队满时不入队。临近副作用时按同一 Host 状态复核以上条件，校验队列条目的寿命、已消费序号及目标代次。候选动作与审批范围不可由中介替换。
6. 失败返回稳定类别，例如 `DENIED_IDENTITY`、`DENIED_SCOPE`、`EXPIRED`、`REVOKED`、`REPLAY`、`NOT_ADMITTED` 或 `STATE_UNAVAILABLE`。向未授权连接只返回最小必要信息。日志禁止记录凭据、输入内容或读取到的数据。

二进制输入、旧 TailRemote JSON 输入、未纳入策略的 HTTP 路由和直接连接旧输入端点都不能以 V1 身份进入执行端。若未来画面用独立媒体通道，该通道必须由受认证控制连接建立并由 Host 授权表绑定。在身份、生命周期和只读路由完成验收前，媒体通道保持关闭。流持续输出期间要复核状态，停止时丢弃未发出的帧和缓存。

## 8. 授权状态转换图

```mermaid
stateDiagram-v2
    [*] --> NO_CHANNEL
    NO_CHANNEL --> AUTHENTICATED: 双向 TLS 和配对匹配
    NO_CHANNEL --> CLOSED: 验证失败
    AUTHENTICATED --> PENDING: 收到有效授权申请
    AUTHENTICATED --> CLOSED: 连接或配对结束
    PENDING --> ISSUED: 双端同意并一次性消费挑战
    PENDING --> NO_GRANT: 拒绝或审批超时
    PENDING --> NO_GRANT: 停止或连接中断
    ISSUED --> ACTIVE: Android 复核范围，Host 确认激活
    ISSUED --> REVOKING: 启用前拒绝、过期、撤销或断线
    ACTIVE --> REVOKING: 本地停止或远端撤销
    ACTIVE --> REVOKING: 到期或活性丢失
    ACTIVE --> REVOKING: 断开或目标失效
    ACTIVE --> REVOKING: 验证状态不可用
    REVOKING --> REVOKED: 用户停止或解除配对
    REVOKING --> EXPIRED: 硬截止或活性截止
    REVOKING --> DISCONNECTED: 连接丢失
    REVOKING --> FAILED: 状态不可用或清理不完整
    NO_GRANT --> CLOSED
    REVOKED --> CLOSED
    EXPIRED --> CLOSED
    DISCONNECTED --> CLOSED
    FAILED --> CLOSED
    CLOSED --> [*]
```

`NO_CHANNEL`、`AUTHENTICATED`、`PENDING`、`NO_GRANT` 和 `CLOSED` 表示连接状态。只有 `ACTIVE` 能进入操作或媒体路径。审批前的协议错误或撤销走 `NO_GRANT` 或关闭。已签发后，显式停止、配对或策略撤销、目标丢失按 `REVOKED` 收尾；任一时间截止按 `EXPIRED`；连接丢失按 `DISCONNECTED`；执行状态不可验证或清理失败按 `FAILED`。并发终止采用栅栏先记录的原因，清理失败可在收尾时把结果升级为 `FAILED`。状态终止时不复用旧授权。重试从一条新连接开始。Host 进程异常退出时，内存授权整体丢弃，下一进程从无活动授权启动，先完成残留输入的本地核查。

## 9. AuthorizationRevocation 与竞态

**触发者。** Windows 本地用户停止、切换桌面或目标丢失、配对撤销、Host 策略收紧，均由 Host 独立触发。Android 用户停止、离开授权上下文、退至后台或锁屏、主 Agent 退出、会话切换、Broker 与 Engine 隔离通道失效时，Broker 立即封闭本地出口、停止活性应答并发送撤销。网络不可用时，Broker 仍停止发出操作与应答。Host 依据连接状态和独立活性截止兜底。两端都不等模型回复。

**两个时点。** Android 停止动作只证明本地已经停止发送。Windows 收到信号或自行判定失效后，将授权转入 `REVOKING`，关闭该授权的接收、画面出口和队列入场。每个受保护资源的实际提交和撤销栅栏在同一执行边界排序。

- `R` 为 Host 撤销栅栏在副作用边界生效的时点。`C` 为每次有限且不可撤销的 OS 提交或数据交付的时点。入队、预检通过、拿到任务或提前分配工作线程均不是 `C`。最后一次验证与提交要在同一短临界区内完成，不能跨等待或向其他队列预授许可。这里的短临界区不得持锁等待用户、网络或长文件 I/O。
- `R` 先于 `C` 时，已排队、等待权限或预处理过的任务不能启动副作用。`C` 先于 `R` 时，已交给 OS 或已披露的数据可能产生结果；报告已提交、部分完成或结果未知，禁止再次提交。跨多个步骤的动作每一处理单元都重新经过提交边界。不可分割或无法限界的操作不得接入 V1。
- Host 停止画面和最小必要的流式数据，取消未提交的暂存工作。`SendInput` 可能返回实际插入数量，只有已确认由该授权提交的按键或按钮才记入残留账本。清理器只允许针对这份账本做必要的释放，不注入新按下、字符或位置变化。不能安全区分本地用户状态、目标桌面丢失、返回值不确定或清理失败时，停止后续控制，在 Host 本地提示核查。优先清理输入及临时数据，不回滚已生效的剪贴板内容、已提交文件或已发送画面。 [SendInput 返回值和限制](https://learn.microsoft.com/en-us/windows/win32/api/winuser/nf-winuser-sendinput)
- Host 确认中分别给出栅栏是否已生效及清理完成状态。没有 Host 确认时，Android 显示「本地已停止，等待 Host 确认」。丢失连接且可能有未确认效果时，不标记为已撤回或不存在。按上述参数，失联后的安全目标为 Host 最后一次有效活性挑战的发出时间加最多 6 秒，前提是 Host 正常调度和时钟可信。超时检查独立于输入队列，并在最终提交处复核。若合规 Watchdog 能力或输入恢复能力未验证，不启用持续控制。
- 崩溃不能依赖相同进程清理。若后续平台支持，应由最小权限的 Host 本地守护组件监测并清理原会话的有限输入状态。无法确认清理的桌面应保持控制封锁，直到本地用户核验。守护器不得恢复授权、接受新的网络输入，或操作其他用户的桌面。

`cleanup_status` 为 `PENDING`、`COMPLETE` 或 `FAILED`。Host 可先发送 `fenced=true, cleanup_status=PENDING` 的确认，再以更新的 `state_revision` 发送终态。连接尚可用时才发送，ACK 丢失或无法送达按未确认处理。清理动作是 Host 自身受限职责，在撤销状态继续执行，仅处理该授权已有状态。

## 10. 评审门槛

1. 证实 Android Broker 的 UID、密钥、IPC 和可信主体来源能抵御同设备的非可信代码路径。仅证明工具名被隐藏不能通过。
2. 证实 Host 能识别配对客户端、限制所有副作用入口，并隔离可达的旧 TailRemote 控制路径。原版兼容性、端到端 TLS 库与证书配置还需验证。
3. 审定本地 Windows 确认入口、受控桌面策略和受保护输入的清理能力。探活、锁屏和恢复的资源截止用[测试计划](REMOTE_PROTOCOL_TEST_PLAN.md)验收。
4. 审定画面是否允许交给模型。V1 默认仅在原生受管界面显示，模型、MCP、日志和外部服务的出口均需单独产品决定及用户同意。若后续要支持 Agent 看图，须明确该数据流、额外确认范围和保存规则，再修改本设计。
5. 本阶段结束于此草案。协议边界、平台实验和具体接入方案均待负责人批准。
