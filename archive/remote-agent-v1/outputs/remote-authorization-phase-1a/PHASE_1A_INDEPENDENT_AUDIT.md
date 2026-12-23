# Phase 1A-IA · Independent Design Audit

- **审计对象**：Lazy DSH × TailRemote Remote Agent V1.0 MVP 设计文档集（Phase 1A 基准 + Phase 1A-R 整改答复）
- **审计角色**：独立安全审计员（非开发方）
- **审计范围**：仅基于静态文档与其中引用的固定版本源码证据进行审查，未执行代码、未启动服务、未修改任何代码、原始文档或生产配置。
- **被审文档**：
  1. [REMOTE_AUTH_PROTOCOL.md](REMOTE_AUTH_PROTOCOL.md)
  2. [REMOTE_PERMISSION_MATRIX.md](REMOTE_PERMISSION_MATRIX.md)
  3. [REMOTE_THREAT_MODEL.md](REMOTE_THREAT_MODEL.md)
  4. [REMOTE_PROTOCOL_TEST_PLAN.md](REMOTE_PROTOCOL_TEST_PLAN.md)
  5. [PHASE_1A_REVIEW_RESPONSE.md](PHASE_1A_REVIEW_RESPONSE.md)

---

## 最终审计结论：**PASS WITH CONDITIONS**

Phase 1A 与 Phase 1A-R 的整体安全架构方向正确：采用端到端 TLS 1.3 mTLS、Host 内存权威授权表、双端原生确认、`ISSUED → ACTIVE` 两阶段激活、连接级绑定、单调时钟硬截止，并将 V1.0 MVP 冻结在 `{REMOTE_CONNECT}` 与 `{REMOTE_CONNECT, REMOTE_VIEW}`，且诚实披露了既有代码中的同 UID 与旧入口风险。

**但当前设计尚不具备直接进入实现或部署的无条件放行条件。** 在以下 **阻塞条件（Conditions）** 完成闭环设计并取得对应验证证据前，**不得进入 Phase 1B 生产接入，也不得对任何生产 Host 启用 Agent Remote 或 `REMOTE_VIEW`**。

---

## 一、分项审计意见

### 1. Android 身份隔离

| 维度 | 内容 |
| --- | --- |
| **风险等级** | **HIGH（阻塞实现门槛）** |
| **证据** | 1. [REMOTE_AUTH_PROTOCOL.md §1](REMOTE_AUTH_PROTOCOL.md) 与 [PHASE_1A_REVIEW_RESPONSE.md R01](PHASE_1A_REVIEW_RESPONSE.md) 均确认：`EngineService` 使用 `android:process=":engine"`，无 `isolatedProcess=true`，与 DSH 主 App 共享 UID。独立进程本身不构成 Android Keystore UID 隔离。<br>2. [REMOTE_PROTOCOL_TEST_PLAN.md I06](REMOTE_PROTOCOL_TEST_PLAN.md) 仍保留「证明同 UID 或外部进程不能使用 Broker 凭据或调用通用签名」的原文表述，与 Android Keystore 按 UID 授权的安全模型矛盾（R01 冲突检查表已指出，但基准测试计划正文未修订）。<br>3. R01 推荐独立 Broker APK 并引入「可信会话协调器」验证前台上下文、根会话与实际主 Agent ID，但未给出 Node/JS 运行时如何向协调器提供**不可伪造的单一主 Agent 身份**的具体机制。<br>4. R04 证据指出 DSH 持有无障碍服务（`DshAccessibilityService`）、悬浮球（`FloatingBallService`）及 `screen_read` / `screen_capture` 等高权限二次采集通道。 |
| **整改建议** | 1. 冻结采用**独立 Broker APK（独立 UID、无共享 UID、最小权限）**作为唯一 MVP 路线，明确废弃同 UID `:broker` / `:engine` 方案。<br>2. 修订或以正式附录覆盖 `REMOTE_PROTOCOL_TEST_PLAN.md` 的 I06，区分「同 UID 无法靠 Keystore 隔离（已知限制）」与「跨 UID 必须拒绝访问」。<br>3. 明确可信协调器与 Broker 的跨 APK 窄 IPC 接口契约（含 `Binder.getCallingUid()`、签名与包名白名单、异步上下文绑定）以及受管运行期间对无障碍/悬浮球/Shell/Shizuku 的隔离策略。<br>4. 若无法从运行时层区分主 Agent 与子 Agent/插件，则在 MVP 中仅允许**用户从 Broker 原生 UI 直接发起**，不接受任何来自 `:engine` 的会话身份声明作为授权依据。 |
| **验收条件** | 1. **R01-V1 通过**：测试环境下验证 `:engine` UID 无法使用测试 Broker Keystore alias、会话引用或媒体通道；同签名但未列入白名单的 APK 被拒绝。<br>2. **R01-V2 通过**：伪造根会话 ID、子 Agent、Automation、MCP、被遮挡确认 UI 均无法发起或续用授权。<br>3. **R01-V3 通过**：Coordinator / Engine / Broker 任一死亡、退后台或切换会话后，待审批作废、画面清空、活性停止。 |

---

### 2. Windows 旧入口隔离

| 维度 | 内容 |
| --- | --- |
| **风险等级** | **HIGH（阻塞部署门槛）** |
| **证据** | 1. [PHASE_1A_REVIEW_RESPONSE.md R02](PHASE_1A_REVIEW_RESPONSE.md) 静态复核确认：旧 TailRemote 存在 Tailnet/Direct HTTP listener、`/api/offer`（非测试路径调用 `wakeDisplay()`，含鼠标输入）、`/api/control-state`、剪贴板、文件传输及 WebRTC `input`/`mouse` 数据通道与 SAS 服务事件。<br>2. 旧入口不识别 V1 `RemoteAuthorization`，且 Direct Web 与信令为明文 HTTP。<br>3. R02 指出：同一手机的浏览器与 DSH Agent 若共享同一 IP 或 Tailnet 身份，Windows 防火墙或 Tailnet ACL 无法区分两者。<br>4. 目前尚无落地的 Windows 服务账户规划、监听端口隔离方案、防火墙规则模板或配置漂移检测机制。 |
| **整改建议** | 1. MVP 专用 Windows 目标**默认停用**旧 TailRemote Direct listener、Tailnet Serve 暴露、旧 UDP 媒体端口及既有旧会话复用。<br>2. 若确需保留人工远控与受管 Agent 并存，必须在设计中强制规定**双域独立网络身份**（不同设备/证书/ACL），并给出可审计的漂移检测逻辑（检测到旧入口意外可达时拒绝激活 `REMOTE_VIEW`）。<br>3. 受管采集端应运行于独立的交互用户低权限进程，禁止连接旧 `registerCommonRoutes`、输入、剪贴板、文件、SAS 或 `wakeDisplay()` 路径。 |
| **验收条件** | 1. **R02-V1 / V2 通过**：针对受管端与模拟旧入口的负例测试中，`SendInput`、SAS、`wakeDisplay`、剪贴板、文件、显示切换 sink 计数均为 `0`。<br>2. **R02-V3 通过**：隔离部署验收中证实旧入口不可从 Agent/MCP/浏览器域触达，配置漂移时受管 `VIEW` 自动拒绝激活。 |

---

### 3. mTLS 与会话绑定

| 维度 | 内容 |
| --- | --- |
| **风险等级** | **MEDIUM** |
| **证据** | 1. [REMOTE_AUTH_PROTOCOL.md §2–§3](REMOTE_AUTH_PROTOCOL.md) 正确选择 TLS 1.3 mTLS + Host 内存权威授权表，禁用 0-RTT 与会话恢复，带外交换 SHA-256 完整证书指纹，不依赖共享 HMAC 或可离线转交的 JWT/JWS。<br>2. Windows 侧明确优先 CNG/TPM KSP，DPAPI 采用用户范围而非 `CRYPTPROTECT_LOCAL_MACHINE`，且不持久化运行中授权。<br>3. **不足点**：① 未冻结具体 TLS 库与 P-256 互通方案；② 未明确控制流传输选型（如 WSS 子协议）的帧大小上限与背压策略；③ 未明确 Windows 休眠恢复检测的具体单调时钟/系统事件机制（如休眠后是否强制销毁所有授权）；④ 离线状态下的证书轮换与吊销有效期未给出量化上限。 |
| **整改建议** | 1. 冻结 TLS 1.3 最低版本、密码套件及 Android Keystore ↔ Windows CNG P-256 互通原型验证计划。<br>2. 明确控制通道的帧/消息字节上限、JSON 严格解析规则（拒绝重复键与未知字段）及连接级速率限制。<br>3. 明确 Windows 与 Android 在休眠/唤醒、锁屏、系统时间回拨时**强制失效现有授权**的实现接口与行为。<br>4. 定义配对证书有效期与强制重新带外确认周期。 |
| **验收条件** | 1. **U01 / U02 / I01 / I02 通过**：错误 SAN、未登记证书、跨 Host/跨配对/跨连接引用均被拒绝且无数据泄露；确认禁用 TLS 0-RTT 与会话恢复。<br>2. 休眠恢复、Host 重启、证书轮换后旧授权不可恢复，必须重新建立连接并完成双端确认。 |

---

### 4. WebRTC 撤销机制与媒体绑定

| 维度 | 内容 |
| --- | --- |
| **风险等级** | **HIGH（阻塞 `REMOTE_VIEW` 启用门槛）** |
| **证据** | 1. [PHASE_1A_REVIEW_RESPONSE.md R05](PHASE_1A_REVIEW_RESPONSE.md) 要求将媒体实例绑定到 `host_id`、`host_epoch`、`pairing_id`、实际 mTLS 连接、`host_session_id`、`authorization_id`、媒体代次、SDP 指纹与 DTLS 对端指纹，并禁止媒体迁移、ICE restart、重新协商、音频、上行媒体与 SCTP/数据通道。<br>2. 上游代码（`tailrtc_send.c`、`tailrtc_media.c`、`tailrtc_transport.c`）显示：编码提交进入队列后由独立网络线程发送，**重传（retransmission）有独立出口**，且存在 ICE 提名后更新远端地址的路径。<br>3. 目前 R05 的 `host_session_id`、媒体代次与媒体信令消息尚未正式合入 [REMOTE_AUTH_PROTOCOL.md §5–§6](REMOTE_AUTH_PROTOCOL.md) 的线协议 schema 与状态机。<br>4. 尚未证明撤销栅栏 `R` 可以在不阻塞控制面的前提下，**同步封锁普通发包与重传队列**。 |
| **整改建议** | 1. 将 R05 的 `host_session_id`、媒体代次、一次性协商事务 ID 及媒体拒绝/关闭消息正式写入授权协议规范（或发布 v1.1 增量规范）。<br>2. 在媒体传输层明确**单一撤销栅栏 `R`** 的实现位置，确保普通发送与重传发包前均检查同一原子状态与授权/媒体代次，并在 `R` 生效后立即清空待发包与重传缓存。<br>3. 在首个受保护媒体包发出前，显式锁死初始 ICE 候选对与远端地址；检测到地址变化或 DTLS 对端不匹配时直接销毁媒体对象。<br>4. 若底层 WebRTC 库无法满足上述发包前门禁与同步撤销要求，则保持 `REMOTE_VIEW` 关闭，或另行评审基于原认证控制通道隔离方案的受控传输。 |
| **验收条件** | 1. **R05-V1 ~ V4 通过**：并发同证书双连接交叉引用、重放 offer/answer/候选、音频/上行/SCTP/数据通道均被拒绝。<br>2. 在编码、入队、普通发送与重传路径注入撤销/到期事件，证实 `R` 先于最终发包时网络提交计数为 `0`。<br>3. 断网分区下，Host 仍能在最后有效活性挑战发出后不超过 `6s`（设计基线）内终止媒体发送。 |

---

### 5. 双端确认与状态机

| 维度 | 内容 |
| --- | --- |
| **风险等级** | **MEDIUM** |
| **证据** | 1. [REMOTE_AUTH_PROTOCOL.md §6–§8](REMOTE_AUTH_PROTOCOL.md) 定义了完整的 `AUTH_REQUEST → AUTH_CHALLENGE → AUTH_CONFIRM → AUTH_GRANTED (ISSUED) → AUTH_ACTIVATE → AUTH_ACTIVE` 流程。`nonce` 至少 128 位单次消费，`ISSUED` 阶段不分配资源也不输出数据，Host 可缩小范围但不能扩大范围，设计严谨。<br>2. **不足点**：① 在独立 Broker APK 架构下，用户在 DSH 与 Broker 之间切换 Activity 时，如何严格证明「同一前台用户会话未中断」仍未定型；② 基准协议 §6 规定严格递增 `op_seq` 且失步即关闭连接，但未明确 MVP 下媒体协商信令（`offer`/`answer`/候选）是否消耗 `op_seq` 或使用独立事务序号。 |
| **整改建议** | 1. 明确跨 APK 确认 UI 的前台生命周期判定规则，对任何无法证实连续性的切换执行**失败关闭**。<br>2. 在协议中明确区分 `OP_INTENT` 的 `op_seq` 与媒体协商的一次性事务 ID，防止重试或并发边界引发误关连接或重放漏洞。<br>3. 在双端确认 UI 强制展示：Host 名称与 `host_id`、配对设备、唯一允许的权限集合（MVP 仅 `CONNECT` 或 `CONNECT + VIEW`）、选定屏幕、有效期及显式「停止」入口。 |
| **验收条件** | 1. **U03 / U04 / U13 / I07 通过**：缺任一端确认、异步双击、批准后篡改范围、过期/重放 `nonce`、`ISSUED` 阶段请求数据、错误 `state_revision` 均被拒绝。<br>2. Android 本地点击停止后立即关闭画面出口，未收到 Host `REVOKE_ACK` 前 UI 仅显示「本地已停止，等待 Host 确认」。 |

---

### 6. 文档一致性与范围冻结（治理检查）

| 维度 | 内容 |
| --- | --- |
| **风险等级** | **LOW–MEDIUM** |
| **证据** | [PHASE_1A_REVIEW_RESPONSE.md R03/R04](PHASE_1A_REVIEW_RESPONSE.md) 已正确将 MVP 冻结为 `{REMOTE_CONNECT}` 与 `{REMOTE_CONNECT, REMOTE_VIEW}`，并排除 `REMOTE_AGENT_VISION`。但四份 Phase 1A 基准文档仍保留完整七项权限、正向输入清理与旧 I06 描述，仅在顶部添加交叉引用提示。 |
| **整改建议** | 在进入 Phase 1B 前，发布一份精简的 **V1.0 MVP 冻结规范（单源真相 / Single Source of Truth）**，或在基准文档中将非 MVP 权限、输入清理及 I06 旧表述明确标记为 `OUT OF SCOPE (MVP)`，防止开发期误读或误开放枚举。 |
| **验收条件** | **R03-V1 ~ V3 通过**：枚举七项原始权限全部 128 个子集及未知权限/Vision 候选，仅 `{REMOTE_CONNECT}` 与 `{REMOTE_CONNECT, REMOTE_VIEW}` 可进入双端审批，其余全部整笔拒绝。 |

---

## 二、放行前阻塞清单（Conditions Summary）

在进入 Phase 1B 实现或任何目标环境联调前，必须先关闭以下 **4 项阻塞条件**：

1. **[B1 · Android]** 确认独立 Broker APK（独立 UID）架构、窄 IPC 契约及主 Agent 身份来源，修订 I06 测试口径。
2. **[B2 · Windows]** 确认 MVP 目标停用旧 TailRemote 入口（或建立可审计的双域独立身份隔离）及漂移检测方案。
3. **[B3 · WebRTC]** 将 R05 媒体绑定字段与消息正式并入协议规范，并设计单一撤销栅栏 `R` 覆盖普通发包、重传队列及 ICE 地址锁定。
4. **[B4 · Docs]** 固化 V1.0 MVP 冻结规范（`CONNECT` / `VIEW`），消除与基准文档中七项权限、输入清理及 `op_seq` 的口径歧义。

> **审计声明**：本结论仅代表设计阶段审查意见。当前所有 `U`、`I` 及 `R01–R05` 测试用例状态均为**未执行**；静态设计审查不能替代后续隔离测试环境中的实测与平台能力验收。
