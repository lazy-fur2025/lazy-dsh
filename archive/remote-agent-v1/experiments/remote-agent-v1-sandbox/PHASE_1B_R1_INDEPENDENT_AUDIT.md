# Phase 1B-R1-IA · 专项整改独立验收报告

- **项目**：Lazy DSH × TailRemote Remote Agent V1.0
- **审查目录**：`experiments/remote-agent-v1-sandbox/`
- **审查性质**：独立静态代码与现有证据审查（未修改源码、未重跑网络实验、未启动模拟器、未连接真实 Host、未启用 `REMOTE_VIEW`）

---

## 一、核心验收结论总览

| 验收项 | 结论 | 关键依据 |
| --- | --- | --- |
| **IA-1B-01（跨平台 TLS 握手失败）是否关闭** | **是（隔离夹具范围内关闭）** | 根因已确认为原 Keystore alias 缺少 `DIGEST_NONE` 授权，Conscrypt 调用 `NONEwithECDSA` 返回 `INCOMPATIBLE_DIGEST (-13)`；切换为独立不可导出 TLS 专用 Keystore alias（`.tls-raw-r1`）后，两次 TLS 1.3 双向握手及负例拒绝均通过。 |
| **IA-1B-03（真实回环 R/C 竞态覆盖不足）是否关闭** | **是（自有发送器范围内关闭）** | `P4-OS03` 全部 220 次真实 UDP 回环实验 0 失败、R 后调用 0；受控 R 先行 40 次（普通/模拟 RTX 各 20 次）均为 0 次 `Socket.Send`、0 收包；100 次无屏障压力测试中 68 次观测到 R 先行且未发送。 |
| **TLS 专用密钥新增风险及限制** | **低–中风险（需隔离与生产前复核）** | `.tls-raw-r1` 增加 `KeyProperties.DIGEST_NONE` 摘要授权，理论上允许同进程持有该私钥句柄的代码对任意预计算 32 字节摘要执行 `NONEwithECDSA` 签名；目前仅限于 Broker 进程内 TLS 诊断夹具，未暴露给 Engine、Binder、模型或通用签名接口。 |
| **QEMU 独立路径 TLS 超时的阻塞级别** | **LOW（非当前整改阻塞项）** | `guestfwd` 路径的 98,304 字节双向传输已通过（`C-restricted-guestfwd`），且同一 `adb reverse` 路径上原 alias 失败、TLS 专用 alias 通过；QEMU 应用层 TLS 超时（`SocketTimeoutException: Read timed out`）属于独立传输夹具未定位问题，不影响 `INCOMPATIBLE_DIGEST` 根因结论，但不得将该路径计为 TLS 通过。 |
| **是否建议进入 Phase 1B-R2** | **YES（建议）** | IA-1B-01 与 IA-1B-03 在各自夹具范围内已关闭，可停在验收后由负责人决定进入下一阶段（如 TailRTC 最终提交门禁改造或受管单向视频传输方案评估）。 |
| **是否满足生产接入条件** | **NO（不满足）** | 未验证物理 Android 设备硬件 Keystore、生产身份与 Windows 服务 KSP/DPAPI、真实 TailRTC 发包/RTX/ICE 约束及二次采集隔离；`REMOTE_VIEW` 保持关闭。 |

---

## 二、IA-1B-01：TLS 整改独立核查

| # | 核查项 | 结果 | 源码 / 日志证据 |
| --- | --- | --- | --- |
| 1 | `INCOMPATIBLE_DIGEST` 根因证据 | **充分** | [android-tls-matrix.log](evidence/r1/android-tls-matrix.log#L2-L4)：原 alias `SHA256withECDSA verified=true`，`NONEwithECDSA` 直接失败：`KeyStoreException: Incompatible digest (internal Keystore code: -13 ... Error::Km(r#INCOMPATIBLE_DIGEST))`；握手阶段 [L15-L16](evidence/r1/android-tls-matrix.log#L15-L16) 出现 `NativeCrypto: Could not sign message in EcdsaMethodDoSign!`。 |
| 2 | 内存密钥 vs 原 Keystore 密钥对照 | **有效** | [android-tls-matrix.log](evidence/r1/android-tls-matrix.log#L13-L31) 与 [windows-tls-matrix.json](evidence/r1/windows-tls-matrix.json#L5-L212)：原 alias 两组均在 `authenticate` 失败，内存对照两组均通过；`memoryKey` 仅存在于诊断进程内，未持久化、未导出，且未作为生产方案。 |
| 3 | Windows 证书上下文对照 | **支持排除结论** | `B-context-original`（`offline: true`）与 `B-direct-original`（`ServerCertificate`）均失败；`A-context-memory` 与 `A-direct-memory` 均通过（[TlsR1Host.cs](windows/TlsR1Host.cs#L15-L20)、[windows-tls-matrix.json](evidence/r1/windows-tls-matrix.json#L5-L212)）。`offline: true` 不是原故障必要条件。 |
| 4 | 新 TLS 专用 Keystore alias 不可导出 | **通过** | [TlsR1.java](android/broker/dev/dsh/remote/sandbox/broker/TlsR1.java#L44-L106)：`TLS_ALIAS = Wire.KEY_ALIAS + ".tls-raw-r1"`，使用 `AndroidKeyStore` 生成 P-256 `PURPOSE_SIGN` 密钥；运行日志确认 `original_nonexportable=true tls_profile_nonexportable=true`（[android-tls-matrix.log](evidence/r1/android-tls-matrix.log#L2)）。 |
| 5 | `NONEwithECDSA` 摘要授权风险 | **存在可控扩展** | [TlsR1.java](android/broker/dev/dsh/remote/sandbox/broker/TlsR1.java#L101) 设置 `.setDigests(KeyProperties.DIGEST_SHA256, KeyProperties.DIGEST_NONE)`，这是为满足 Conscrypt 预计算摘要签名需求；但它使该 alias 可对任意预计算摘要执行裸 ECDSA 签名，生产化时应保持与业务签名密钥严格分权。 |
| 6 | TLS 专用密钥隔离性 | **通过** | 全仓检索仅在 `TlsR1.java`（Broker 诊断类）内定义和使用 `tls-raw-r1`，未暴露给 Engine、Binder、模型或通用签名接口；`rawEntry()` 为 `private static`。 |
| 7 | TLS 1.3 双向认证、链、SAN、pin 与错误证书拒绝 | **有效** | [TlsR1.java](android/broker/dev/dsh/remote/sandbox/broker/TlsR1.java#L204-L212) 强制 `TLSv1.3` + `HTTPS` 端点校验 + `PinnedTrust`；[TlsR1Host.cs](windows/TlsR1Host.cs#L76-L99) 校验客户端链、EKU、P-256 及 SHA-256 pin。正例 `D-context-keystore-tls1/2` 均协商 `TLS_AES_256_GCM_SHA384`；负例 `D-context-wrong-client` 记录 `ChainVerified=true, PinMatched=false` 并拒绝，`D-context-wrong-server-pin` 在 Android 端明确记录 `server_pin=DENIED` 并拒绝。 |
| 8 | 0-RTT、会话恢复与旧授权拒绝 | **夹具范围内有效** | 客户端 `SSLSockets.setUseSessionTickets(socket, false)`，服务端 `AllowTlsResume = false`；全部样本 `Hello` 均为 `Count=1, Psk=false, Early=false`。`D-context-keystore-tls2` 记录 `PriorDisconnected=true, OldGrantRejected=true`（[windows-tls-matrix.json](evidence/r1/windows-tls-matrix.json#L280-L281)）。 |
| 9 | QEMU 独立路径 TLS 超时影响 | **不影响当前结论** | [guestfwd-transport.json](evidence/r1/guestfwd-transport.json#L1-L10) 确认双向 98,304 字节通过；[guestfwd-tls-incomplete.log](evidence/r1/guestfwd-tls-incomplete.log#L1-L11) 显示 8 组全部在 `authenticate` 超时（含 `A-context-memory`），说明超时与 Keystore 签名机制无关，属未定位的独立夹具传输异常。 |

---

## 三、IA-1B-03：R/C 竞态独立核查（P4-OS03）

核对 [RcConcurrency.cs](windows/RcConcurrency.cs#L1-L190) 与 [p4-os03.json](evidence/r1/p4-os03.json#L1-L120)：

- **样本总数与分布**：共 **220 次**试验，**0 失败**，**0 次 R 后调用**：
  - 受控 C 先行：普通 20 次、模拟 RTX 20 次（均 `CBeforeR=20, OsCalls=20, PostRCalls=0`）。
  - 受控 R 先行：普通 20 次、模拟 RTX 20 次（均 `RBeforeAttemptWithNoC=20, OsCalls=0, NormalReceived=0, RtxReceived=0, PostRCalls=0`）。
  - 受控并发（屏障起跑）：普通 20 次（C 先行 18 / R 先行 2）、模拟 RTX 20 次（C 先行 19 / R 先行 1）。
  - 无屏障压力测试：普通 50 次（C 先行 16 / R 先行 34）、模拟 RTX 50 次（C 先行 16 / R 先行 34），合计 68 次 R 先行未发送。
- **独立计数与收包校验**：`MeasuredSender` 透明记录普通与 RTX 调用次数，与 `LoopbackDatagrams.SystemCalls`（紧邻非阻塞 `Socket.Send`）及接收端实收报文（`524300` / `524301`）逐次比对一致。
- **撤销后重新提交拒绝**：每次试验在 R 后显式重提原包、新普通包及新 RTX 包，均验证 `lateAccepted.Sum() == 0 && PostRCalls == 0`。
- **RTX 准备包排除**：模拟 RTX 组先发送并校验 1 个普通准备包（`priming = 1`），后续统计统一 `Skip(priming)` 或扣除 `priming`，排除逻辑正确。
- **屏障与原实现不变性**：同步屏障仅置于调用者线程，未在 `MediaFence` 内部添加等待点；`MediaFence.cs` 与 `LoopbackDatagrams` 保持原有同步域与门禁语义不变。
- **结论边界**：上述结果仅适用于自有 Windows 发送器与模拟 RTX，**不得推广为真实 TailRTC 安全保证**。

---

## 四、停止声明

本报告仅基于静态代码与既有日志证据完成，未修改源码、未重跑实验、未启动模拟器、未连接真实 Host、未启用 `REMOTE_VIEW`。本次任务到此停止，不自行进入 Phase 1B-R2。
