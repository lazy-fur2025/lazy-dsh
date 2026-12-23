# Phase 1B-R1 · TLS 互通与 R/C 补测报告

**结果：IA-1B-01 在隔离 TLS 夹具中定位并修复。IA-1B-03 的真实回环覆盖缺口已补齐。** 本轮材料待独立验收。 [独立审计](../../outputs/remote-authorization-phase-1a/PHASE_1B_INDEPENDENT_AUDIT.md) · [TLS 矩阵](TLS_DIAGNOSTIC_MATRIX.md) · [R/C 报告](RC_CONCURRENCY_TEST_REPORT.md)

## 审计项与通过依据

| 审计项 | 结果 | 证据 |
| --- | --- | --- |
| IA-1B-01 · Conscrypt ↔ Schannel | 原 Keystore alias 不支持 Conscrypt 请求的预计算摘要签名，直接返回 `INCOMPATIBLE_DIGEST`。使用独立不可导出的 P-256 TLS 专用 Keystore alias 后，两次 TLS 1.3 双向握手通过。错误客户端证书、错误服务端固定值均按预期拒绝。新连接复核旧授权时已有可激活的独立授权，旧连接和新连接均拒绝旧引用。 | [Android 签名与握手阶段](evidence/r1/android-tls-matrix.log) · [Windows 回调、Record 与权限状态](evidence/r1/windows-tls-matrix.json) |
| IA-1B-03 · P4-OS03 | 220 次真实本机 UDP 回环运行全部通过。受控 R 先行时普通与模拟 RTX 各 20 次均为 0 次 `Socket.Send`、0 个收包。100 次非确定性压力测试中有 68 次 R 先行而未发送。全部样本 R 之后违规提交为 0。 | [逐次 R/C 顺序和计数](evidence/r1/p4-os03.json) |

## 已确认、已排除与仍开放

- **已确认根因。** 原 alias 可正常做 `SHA256withECDSA`，但对已经计算的摘要执行 `NONEwithECDSA` 时被 KeyMint 拒绝。原别名和失败记录保留。诊断内存密钥只作为控制组，最终通过组均使用 Android Keystore 并核验不可导出。 [TLS 矩阵 A 与 D](TLS_DIAGNOSTIC_MATRIX.md)
- **已排除的候选。** Windows 证书上下文不是原故障的必要条件。直接传入叶证书与离线上下文的内存对照均通过，原 alias 则在两种配置下均失败。相同 ADB 路径上恢复 Keystore TLS 签名能力后通过。ADB 映射建立、传输完整性和撤除另行验证。 [反向转发生命周期](evidence/r1/reverse-lifecycle.log) · [双向流完整性](evidence/r1/reverse-transport.json)
- **未通过或未执行。** 原 alias 的两组握手仍按预期失败。隔离 QEMU 路径在不使用 ADB reverse 时通过 98,304 字节双向传输，但 Broker 应用的 TLS 对照超时，原因尚未定位。TLS 1.3 握手后的密文 Alert 仅在平台已报告错误时可辨识。此轮未测试物理 Android 设备、生产身份、真实桌面或 TailRTC。 [QEMU 双向传输](evidence/r1/guestfwd-transport.json) · [QEMU 应用 TLS 对照](evidence/r1/guestfwd-tls-incomplete.log)
- **剩余阻塞。** P4-OS03 只验证自有 Windows 发送器。真实 TailRTC 的最终发包、重传提交和 ICE 路径约束仍未验证。`REMOTE_VIEW` 保持关闭。

## 交付与复跑

新增 `windows/RcConcurrency.cs`、`windows/TlsR1Host.cs`、`windows/R1Wire.cs`、`windows/R1RestrictedTransport.cs`、`android/broker/…/TlsR1.java` 及对应脚本。原 `MediaFence.cs` 和 `LoopbackDatagrams` 无改动。Android 诊断入口只编入 R1 专用 APK，需要原生前台按钮。

1. 在本目录运行 `$dll = ./build-r1.ps1`。
2. 运行 `./run-rc-r1.ps1 -SandboxDll $dll`，输出独立 P4-OS03 日志。需要本机回环权限。
3. 用 `start-test-avd.ps1` 新建无外部默认路由的专用 AVD。运行 `run-tls-r1.ps1`，传入连接记录、Windows DLL 和已有 APK 编译工具路径。该脚本在同一 Broker 进程中保留临时内存对照键，生成互不替代的叶证书，完成后自动清理本轮反向映射和实验 APK。
4. `test-r1-reverse.py` 复跑两次 ADB reverse 流完整性检查。`run-r1-guestfwd.ps1` 复跑不依赖 ADB reverse 的合成流对照，由独立专用 AVD 的受限 QEMU 静态转发通往 Windows 回环。两支均不会绑定外部监听接口。

原 P3-A01、P4-OS02、Phase 1B 历史报告与 Phase 1A 原始文档已核对未改动。生产代码、生产配置及 TailRTC 未修改，未访问真实 Host、物理 Android 或模型。测试结果、异常与捕获到的公开记录类型保存于 `evidence/r1/`。阶段停在独立验收。
