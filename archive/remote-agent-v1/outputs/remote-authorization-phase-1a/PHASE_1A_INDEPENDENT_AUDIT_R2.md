# Phase 1A-IA2 · 第二轮独立设计审查报告

- **项目**：Lazy DSH × TailRemote Remote Agent V1.0
- **审查范围**：当前目录全部 9 份 Markdown 文档，以 [REMOTE_AGENT_V1_MVP_SPEC.md](REMOTE_AGENT_V1_MVP_SPEC.md) 为唯一规范入口
- **审查性质**：独立静态设计审查（未修改原始文档、未连接真实 Host、未执行代码或远控操作、未进入 Phase 1B）

---

## 一、总体审查结论

| 评审维度 | 结论 | 说明 |
| --- | --- | --- |
| **是否通过设计审查** | **PASS**（通过设计审查） | 首轮 B1–B4 的设计/文档缺口均已闭环，MVP 边界、主体、状态机、媒体绑定、撤销时序与验收口径一致且诚实披露了尚未验证的平台能力。 |
| **是否建议批准隔离原型开发** | **YES**（建议批准） | 可在严格隔离的测试环境（测试证书、假 Host、记录型 sink、无真实远控）中启动原型开发，重点验证 **B 类（必须通过隔离原型验证）** 的平台与媒体库能力。 |
| **是否满足正式部署条件** | **NO**（不满足） | B1/B2/B3 的运行时与部署证据尚未取得，TailRTC 最终发包门禁未证明，受管目标与 `REMOTE_VIEW` 均须保持关闭。 |

---

## 二、首轮审计 B1～B4 关闭状态

| 编号 | 议题 | 设计层面状态 | 运行/部署层面状态 | 依据文档与位置 |
| --- | --- | --- | --- | --- |
| **B1** | Android Broker 身份隔离 | **已关闭** | 未验证（归入 B/C 类） | [REMOTE_AGENT_V1_MVP_SPEC.md §2](REMOTE_AGENT_V1_MVP_SPEC.md#L25-L30)；[PHASE_1A_REMEDIATION_R2.md §B1](PHASE_1A_REMEDIATION_R2.md#L9-L41)；[REMOTE_PROTOCOL_TEST_PLAN.md I06](REMOTE_PROTOCOL_TEST_PLAN.md#L13-L23) |
| **B2** | Windows 旧入口隔离 | **已关闭** | 未验证（归入 C 类） | [REMOTE_AGENT_V1_MVP_SPEC.md §3](REMOTE_AGENT_V1_MVP_SPEC.md#L32-L37)；[PHASE_1A_REMEDIATION_R2.md §B2](PHASE_1A_REMEDIATION_R2.md#L43-L76) |
| **B3** | WebRTC 媒体绑定与撤销 | **已关闭**（协议层） | 未验证（归入 B 类，VIEW 关闭） | [REMOTE_AUTH_PROTOCOL.md §3–§4](REMOTE_AUTH_PROTOCOL.md#L58-L94)；[PHASE_1A_REMEDIATION_R2.md §B3](PHASE_1A_REMEDIATION_R2.md#L78-L99) |
| **B4** | 单一规范入口与口径一致 | **已关闭** | 待运行时拒绝测试（B4-01～03） | [REMOTE_AGENT_V1_MVP_SPEC.md](REMOTE_AGENT_V1_MVP_SPEC.md#L1-L64)；四份基准文档顶部声明 |

---

## 三、三类问题分类汇总

### A. 设计层面的阻塞问题

**无（0 项）。** 当前 9 份文档在权限冻结、主体降级、状态机、媒体绑定、撤销顺序和历史文档标注上不存在未解决的设计级阻塞缺陷。

---

### B. 必须通过隔离原型才能验证的问题

| 编号与严重程度 | 文档名称、章节与行号 | 判断依据 | 整改建议 | 验收条件 |
| --- | --- | --- | --- | --- |
| **IA2-B1 · HIGH** | [REMOTE_AUTH_PROTOCOL.md](REMOTE_AUTH_PROTOCOL.md#L84-L94)（MVP §4）；[PHASE_1A_REMEDIATION_R2.md](PHASE_1A_REMEDIATION_R2.md#L82-L99)（§B3） | 协议要求在最终非阻塞网络提交 `C` 与撤销栅栏 `R` 处统一门禁普通发包、重传（RTX）及受保护反馈，并在首包前锁定 ICE 路径。现有 TailRTC 公开接口未暴露该同步门禁与重传缓存清理保证。 | 在隔离原型中评估 TailRTC 适配改造或自控单向视频传输方案；在证明完成前保持 `REMOTE_VIEW` 关闭，不回退到旧协议。 | 通过 `B3-04`、`B3-05`、`B3-08`：`R` 先于 `C` 时普通与 RTX 的最终网络系统调用计数均为 `0`，且绑定后地址变化立即终止。 |
| **IA2-B2 · MEDIUM** | [PHASE_1A_REMEDIATION_R2.md](PHASE_1A_REMEDIATION_R2.md#L27-L41)（§B1）；[REMOTE_PROTOCOL_TEST_PLAN.md](REMOTE_PROTOCOL_TEST_PLAN.md#L15-L31)（I06、B1-01～04） | 独立 Broker APK/UID、Keystore P-256 不可导出密钥、`Binder.getCallingUid()` + `SigningInfo` + `sharedUserId` 白名单及 `FLAG_SECURE` 在工程上可行，但实际设备上的行为及非 MDM 普通手机对无障碍/悬浮球/Shizuku 的隔离能力尚未实测。 | 在隔离 Android 测试夹具中实测跨 UID 拒绝与二次采集限制；在普通非受管设备上若无法证明 OS 级采集隔离，保持 `REMOTE_VIEW` 关闭并明确平台前提。 | 通过 `I06-A/B/C` 与 `B1-01～04`：同 UID 对照记录限制，跨 UID 与同签名非白名单 APK 均被拒绝，唯一标记在非授权出口计数为 `0`。 |
| **IA2-B3 · MEDIUM** | [REMOTE_AUTH_PROTOCOL.md](REMOTE_AUTH_PROTOCOL.md#L14-L18)（MVP §1）；[REMOTE_PROTOCOL_TEST_PLAN.md](REMOTE_PROTOCOL_TEST_PLAN.md#L69-L73)（A-01～A-03） | Android 平台 JSSE/Conscrypt 与 Windows 11/Server 2022 Schannel/CNG 的 TLS 1.3 P-256 mTLS 互通、禁用会话恢复/0-RTT、以及 `QueryInterruptTimePrecise` / `elapsedRealtime` 在休眠恢复与时钟回拨下的实际表现尚未验证。 | 在隔离回环/虚拟网络原型中使用临时测试证书完成双向握手、套件检查、背压上限（32 KiB / 32 条）与休眠/时钟异常注入。 | 通过 `A-01`、`A-02`、`A-03`：确认禁用 0-RTT 与恢复，休眠/回拨后旧授权作废，控制面拥塞不阻塞本地停止与 `R`。 |

---

### C. 正式部署前必须完成的问题

| 编号与严重程度 | 文档名称、章节与行号 | 判断依据 | 整改建议 | 验收条件 |
| --- | --- | --- | --- | --- |
| **IA2-C1 · HIGH** | [REMOTE_AGENT_V1_MVP_SPEC.md](REMOTE_AGENT_V1_MVP_SPEC.md#L32-L37)（§3）；[PHASE_1A_REMEDIATION_R2.md](PHASE_1A_REMEDIATION_R2.md#L56-L76)（§B2） | 专用 Windows 目标的旧 TailRemote 服务/Direct HTTP/Serve/UDP 停用、独立服务身份、有效防火墙策略（ActiveStore）及配置漂移检测尚未在真实目标环境部署与验证。 | 正式部署前按 B2 基线完成目标主机加固、策略下发与跨网络域（Agent/浏览器/MCP）可达性实测。 | 通过 `B2-01`～`B2-04`：所有副作用 sink 计数为 `0`，配置漂移/证据过期时自动进入 `UNKNOWN/DRIFT` 并触发 `R`。 |
| **IA2-C2 · LOW** | [PHASE_1A_REMEDIATION_R2.md](PHASE_1A_REMEDIATION_R2.md#L72-L75)（§B2 监督与快照） | 监视器每秒全量刷新 `ActiveStore` 防火墙、监听端点与 Tailscale Serve 状态且有效期仅 2 秒，在生产 Windows 主机上可能产生较高轮询开销或因瞬时调度延迟导致误判 `DRIFT`。 | 在原型调优后评估结合事件触发（或适当放宽稳态刷新/超时阈值并保留启动与变更校验），避免误断开正常会话。 | 在持续运行压测下记录监视器 CPU/延迟与误报率，同时在注入规则覆写后能在约定窗口内稳定触发 `DRIFT` 与 `R`。 |

---

## 四、其余重点核查项简评

1. **授权协议状态机与异常处理**：`PENDING → ISSUED → ACTIVE → REVOKING → 终态` 与媒体状态机 `NoMedia → Negotiating → Bound → Streaming → Fenced → Closed` 完整闭环；`state_revision`（签发为 1，未签发撤销回执为 0）、`nonce`、`host_epoch`、`connection_id`、`host_session_id`、`negotiation_id`、`candidate_seq` 职责清晰，已与历史 `op_seq` 彻底分离。
2. **当前规范与历史基准冲突**：无规范性冲突。4 份基准文档顶部均已声明以 [REMOTE_AGENT_V1_MVP_SPEC.md](REMOTE_AGENT_V1_MVP_SPEC.md) 为唯一入口，历史宽权限与旧 `I06` 均已标注为历史/失效。
3. **测试计划可观测性**：[REMOTE_PROTOCOL_TEST_PLAN.md](REMOTE_PROTOCOL_TEST_PLAN.md) 的 `B1–B4`、`I06-A/B/C`、`A-01～A-05` 均给出了明确的通过/失败判据（sink 计数、相对时序 `R`/`C`、UID/签名标签、状态修订号），且诚实标明当前全部未执行。
4. **MVP 与原始 AI 远控目标差距**：MVP 仅允许 `NATIVE_UI_USER` 发起 `{REMOTE_CONNECT}` 与 `{REMOTE_CONNECT, REMOTE_VIEW}` 且画面仅交付 Broker 原生查看器，不包含 AI Agent 发起、`REMOTE_AGENT_VISION` 及键鼠/文件/剪贴板/显示控制。该差距已在文档中明确披露，属于安全分阶段收敛的有意设计取舍，而非缺陷。
5. **可合理简化的部分**：
   - 可选的跨 UID `queryAvailability` Binder IPC（[PHASE_1A_REMEDIATION_R2.md](PHASE_1A_REMEDIATION_R2.md#L33-L37)）在首轮隔离原型中可直接省略，以进一步缩小攻击面与实现复杂度。
   - Windows 1 秒轮询 + 2 秒过期策略可参考 **IA2-C2** 在原型阶段按实测开销优化。
   - 后续阶段可将 4 份文档内的 Phase 1A 历史正文归档至单独目录，降低研发阅读负担（非阻塞）。

---

## 五、审计声明

本报告仅新增 [PHASE_1A_INDEPENDENT_AUDIT_R2.md](PHASE_1A_INDEPENDENT_AUDIT_R2.md)，未修改任何既有文档、源码或配置，未执行网络探测、远控操作或 Phase 1B 实现工作。
