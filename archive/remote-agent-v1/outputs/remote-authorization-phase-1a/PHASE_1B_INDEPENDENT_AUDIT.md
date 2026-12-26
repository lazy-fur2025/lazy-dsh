# Phase 1B-IA · 隔离原型独立验收报告

- **项目**：Lazy DSH × TailRemote Remote Agent V1.0
- **审查目录**：`experiments/remote-agent-v1-sandbox/`
- **审查性质**：独立静态代码与现有证据审查（未重新启动模拟器、未执行网络测试、未修改原型/生产代码或原始文档）

---

## 一、分项验收结论总览

| 编号 | 验收维度 | 结论 | 核心依据 |
| --- | --- | --- | --- |
| 1 | **隔离原型总验收** | **PASS WITH CONDITIONS**（有条件通过） | P1（模拟器范围）、P2、P4（自有发送器范围）及 P3 Windows 双端证据充分；跨平台 TLS（P3-A01）失败，TailRTC 真实出口仍未验证。 |
| 2 | **Android 身份隔离（P1）** | **PASS**（模拟器夹具范围） | 独立 UID（10148/10149/10150）、同 UID 对照、跨 UID 拒绝、OS 级 Binder 身份校验及同签名未登记 APK 拒绝均有有效代码与日志支撑。 |
| 3 | **跨平台 TLS 互通（P3）** | **FAIL**（未通过） | Windows 双端 Schannel TLS 1.3（P3-W01～06）通过，但 Android Conscrypt ↔ Windows Schannel（P3-A01）在双方交换 Hello 后于客户端证书校验前 EOF 失败。 |
| 4 | **撤销栅栏（P4）** | **PASS**（自有发送器范围） | `MediaFence.cs` 中 `R` 与 `C` 共享同一同步域，普通与模拟 RTX 共用最终提交门禁，真实回环竞争与异常退出验证有效；**不代表真实 TailRTC**。 |
| 5 | **是否建议进入专项技术整改** | **YES**（建议） | 仅针对跨平台 TLS EOF 根因定位及 TailRTC 最终提交门禁方案评估开展专项整改。 |
| 6 | **是否满足生产接入条件** | **NO**（不满足） | 跨平台 TLS 未打通、TailRTC 不可证明满足门禁、实体 Android 二次采集策略及 Windows 部署隔离均未验收，`REMOTE_VIEW` 保持关闭。 |

---

## 二、重点发现明细

| 编号与严重程度 | 源码路径及行号 | 测试证据位置 | 性质与发现说明 |
| --- | --- | --- | --- |
| **IA-1B-01 · HIGH** | [LoopbackTlsProbe.java](../../experiments/remote-agent-v1-sandbox/android/broker/dev/dsh/remote/sandbox/broker/LoopbackTlsProbe.java#L52-L87)；[AndroidInterop.cs](../../experiments/remote-agent-v1-sandbox/windows/AndroidInterop.cs#L52-L83) | [android-interop-failure.json](../../experiments/remote-agent-v1-sandbox/evidence/android-interop-failure.json#L1-L24)；[android-tls-probe.log](../../experiments/remote-agent-v1-sandbox/evidence/android-tls-probe.log#L1-L3) | **已确认事实**：Android Conscrypt 与 Windows Schannel 均交换了 1 次 Hello（`Psk=false`, `Early=false`），Android 记录 `client_alias_selected=true` 后报 `SSLHandshakeException ... I/O error during system call, No such file or directory`，Windows 报 `IOException: unexpected EOF` 且 `ValidationReached=false`。<br>**推测（非已确认根因）**：可能涉及 ① Keystore 私钥在 TLS 1.3 `CertificateVerify` 签名阶段异常；② Schannel `SslStreamCertificateContext`（`offline: true`）或 `CertificateRequest` 与 Conscrypt 互操作冲突；③ `adb reverse` 转发层在握手记录交互期间中断。 |
| **IA-1B-02 · HIGH** | [ARCHITECTURE.md](../../experiments/remote-agent-v1-sandbox/ARCHITECTURE.md#L33-L35) | [TEST_REPORT.md](../../experiments/remote-agent-v1-sandbox/TEST_REPORT.md#L40-L43) | **已确认事实**：当前原型中的 `MediaFence.cs` 与 `LoopbackDatagrams` 仅为自有合成发送器与模拟 RTX。TailRTC `f35f2523b973c085f096e1505306072e11428e99` 公开接口仍未暴露统一 `R`/`C` 同步门禁、RTX 历史清理与 ICE 路径冻结。**TailRTC 技术可行性判断**：仅靠现有公开 API **不可行**，必须选择「改造 TailRTC 内部发包出口」或「改用受管 Host 自控单向视频传输」。 |
| **IA-1B-03 · MEDIUM** | [MediaFence.cs](../../experiments/remote-agent-v1-sandbox/windows/MediaFence.cs#L39-L77) | [windows-results.json](../../experiments/remote-agent-v1-sandbox/evidence/windows-results.json#L86-L94) | **测试覆盖缺口**：`P4-OS02` 的 20 次真实回环并发中 `send before R=20; no send=0; post-R send calls=0`，虽然验证了“R 后零调用”，但未通过调度抖动稳定观测到“R 抢先于 C 导致 C=0”的真实回环样本（该路径仅在记录型夹具 `P4-RC03` 中出现 5 次）。 |
| **IA-1B-04 · MEDIUM** | [AvailabilityService.java](../../experiments/remote-agent-v1-sandbox/android/broker/dev/dsh/remote/sandbox/broker/AvailabilityService.java#L35-L59)；[SameUidProbe.java](../../experiments/remote-agent-v1-sandbox/android/broker/dev/dsh/remote/sandbox/broker/SameUidProbe.java#L11-L28)；[EngineProbeActivity.java](../../experiments/remote-agent-v1-sandbox/android/probe/dev/dsh/remote/sandbox/probe/EngineProbeActivity.java#L37-L110) | [android-isolation.log](../../experiments/remote-agent-v1-sandbox/evidence/android-isolation.log#L1-L12) | **已确认事实**：未发现假阳性。三包 Manifest 均无 `sharedUserId`；OS 分配 UID 分别为 `10148`（Broker）、`10149`（Engine）、`10150`（Outsider）；`AvailabilityService` 同步使用 `Binder.getCallingUid()`、用户 Handle、`getPackagesForUid()`、`sharedUserId == null` 及当前签名集合核对，未定义事务 `QUERY + 1` 被拒绝。<br>**保证边界**：证据仅覆盖无默认路由 AOSP 35 x86_64 模拟器，不覆盖实体设备硬件 Keystore、MDM 策略及 `DshAccessibilityService` / `FloatingBallService` / `Shizuku` 二次采集隔离。 |
| **IA-1B-05 · LOW** | [AuthorizationHost.cs](../../experiments/remote-agent-v1-sandbox/windows/AuthorizationHost.cs#L1-L243) | [windows-results.json](../../experiments/remote-agent-v1-sandbox/evidence/windows-results.json#L95-L139) | **已确认事实**：状态机、连接对象引用绑定（`ReferenceEqualityComparer.Instance`）、单次 `nonce`/`challenge`、四类期限、128 权限子集拒绝（仅 `REMOTE_CONNECT` 通过）及 `Fail()` 失败关闭均正确实现且无外部副作用。<br>**覆盖缺口**：未实现 WSS 帧解析、32 KiB/32 条背压及真实 Windows 服务 KSP/DPAPI。 |

---

## 三、隔离检查

- 未连接真实 Host、未访问真实用户桌面：符合（仅绑定 `127.0.0.1` 临时端口与合成标记）。
- 未启用 `REMOTE_VIEW`：符合（`AuthorizationHost.cs` 仅允许 `["REMOTE_CONNECT"]`）。
- 未修改生产代码、配置及 Phase 1A 原始文档：符合。
- 未使用生产证书：符合（仅临时 P-256 自签实验 CA 与一次性 APK 签名会话）。
- 未连接物理 Android 设备：符合（仅专用 AOSP 35 模拟器，无默认路由）。
- 实验临时资源清理：`.local/` 下存在实验构建与 AVD 目录，待负责人确认归档或清理。

---

## 四、跨平台 TLS 诊断建议与后续最小整改范围

1. **P3-A01 最小诊断实验计划（待负责人批准后执行）**：
   - 实验 A：在 Android `LoopbackTlsProbe` 中临时使用内存生成的 EC P-256 密钥对替代 `AndroidKeyStore`，对照验证是否因 Keystore 签名触发中止。
   - 实验 B：在 Windows `AndroidInterop` 中对照测试 `ServerCertificateContext`（`offline: true` vs 直接传 `ServerCertificate`），并在同一虚拟回环/直连（排除 `adb reverse`）上记录双方 TLS record 类型与 Alert 序列（不含私钥或业务载荷）。
2. **P4 最小整改建议**：
   - 在 `P4-OS02` 增加受控竞态样本，确保观测到至少数次 `R` 先于 `Socket.Send` 的真实回环样本。
   - 由负责人决策 `REMOTE_VIEW` 媒体底座路线：**改造 TailRTC 内部发包/RTX/ICE 路径**，或**立项受管 Host 自控单向视频传输**。
