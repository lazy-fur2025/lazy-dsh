# Lazy DSH × TailRemote · Remote Agent V1.0 研究归档

**项目已终止研究。最后停在 Phase 1B-R2-B 的构建准备，未进入 TailRTC 门禁开发。** 本目录保存了最初的想法、权限设计、独立审查、隔离实验源码、成功与失败的记录。没有可部署的远控版本，`REMOTE_VIEW` 从未在本项目的受管原型中启用。

[下载归档 ZIP](https://github.com/lazy-fur2025/lazy-dsh/blob/feature/tailremote-agent-bridge/archive/remote-agent-v1/remote-agent-v1.zip?raw=true) · [项目目标与决策过程](PROJECT_RECORD.md) · [停工详情与未验证项](STOP_POINT.md) · [当时的暂停报告](experiments/remote-agent-v1-sandbox/PHASE_1B_R2B_PROGRESS_REPORT.md) · [文件校验清单](SHA256SUMS.txt)

## 最初想做什么

设想是在 Android 手机上向 Lazy DSH 说出要办的事，让它借助 TailRemote 连接自己的 Windows 电脑。在用户同意的范围内查看远端状态、协助操作，用户随时能收回权限，电脑也能独立拒绝。最早的[浏览器方案](background/TAILREMOTE.md)考虑过让 Agent 操作手机上的 Viewer。

审查把这个愿景拆成了更小的 V1.0 目标。由用户在独立的 Android 原生应用中发起，电脑端再确认。只申请连接，或申请连接并由本人查看指定画面。**允许人看画面，不等于允许模型看画面。** 模型、Agent 和 MCP 都不能接收画面。键鼠、剪贴板、文件、显示控制也全部冻结。这个受管查看器停留在设计阶段。

## 结果和边界

| 问题 | 已留下的证据 | 能得出的结论 |
| --- | --- | --- |
| 手机端怎样区分调用者 | [Android 测试日志](experiments/remote-agent-v1-sandbox/evidence/android-isolation.log) | 模拟器中同 UID 的另一进程可以完成固定签名。分开 UID 后，Engine 和未登记应用无法使用 Broker 的私有能力。 |
| 手机与电脑能否相互验证身份 | [原始握手失败](experiments/remote-agent-v1-sandbox/evidence/android-interop-failure.json) 和 [R1 对照矩阵](experiments/remote-agent-v1-sandbox/TLS_DIAGNOSTIC_MATRIX.md) | 在 AOSP 模拟器与 Windows 本机夹具之间，换用独立的 Keystore 测试密钥后两次 TLS 1.3 双向认证通过。另一条 QEMU 对照路径的应用握手仍然超时。 |
| 用户撤销后还能否发包 | [220 次逐次记录](experiments/remote-agent-v1-sandbox/evidence/r1/p4-os03.json) 和 [统计口径](experiments/remote-agent-v1-sandbox/RC_CONCURRENCY_TEST_REPORT.md) | 自有 Windows 回环发送器在撤销生效后新增调用 0 次。重传由夹具模拟。真实 TailRTC 没有这项实测结论。 |
| 为什么没有继续 | [Git 状态](experiments/remote-agent-v1-sandbox/checkpoints/phase-1b-r2b-pause-01/git-status.json) 和 [下载及构建准备记录](experiments/remote-agent-v1-sandbox/checkpoints/phase-1b-r2b-pause-01/preflight-evidence.json) | 上游快照 573 个文件核对一致。两次 Git 获取未成功，实验目录没有基准提交。CMake 下载中断，未完成编译链接。负责人决定到此归档。 |

最关键的遗留问题是 **IA-1B-02**。普通视频与真实重传分别向系统提交数据，真实库没有经过验证的统一撤销检查。撤销按钮、停止编码、销毁连接，都不能单独证明旧数据不会继续发出。

## 按阶段查阅

| 阶段 | 材料 |
| --- | --- |
| 最初方案与 Phase 0 | [早期工作流说明](background/TAILREMOTE.md) · [早期 Agent 指令文本](background/BRIDGE_SKILL.txt) · [完整源码审计报告](PHASE_0_AUDIT.md) |
| Phase 1A 设计 | [V1.0 范围基线](outputs/remote-authorization-phase-1a/REMOTE_AGENT_V1_MVP_SPEC.md) · [授权协议](outputs/remote-authorization-phase-1a/REMOTE_AUTH_PROTOCOL.md) · [权限矩阵](outputs/remote-authorization-phase-1a/REMOTE_PERMISSION_MATRIX.md) · [威胁模型](outputs/remote-authorization-phase-1a/REMOTE_THREAT_MODEL.md) · [测试计划](outputs/remote-authorization-phase-1a/REMOTE_PROTOCOL_TEST_PLAN.md) |
| 设计整改及审查 | [首次答复](outputs/remote-authorization-phase-1a/PHASE_1A_REVIEW_RESPONSE.md) · [第一次审查](outputs/remote-authorization-phase-1a/PHASE_1A_INDEPENDENT_AUDIT.md) · [R2 整改](outputs/remote-authorization-phase-1a/PHASE_1A_REMEDIATION_R2.md) · [整改报告](outputs/remote-authorization-phase-1a/PHASE_1A_REMEDIATION_R2_REPORT.md) · [第二次审查](outputs/remote-authorization-phase-1a/PHASE_1A_INDEPENDENT_AUDIT_R2.md) |
| Phase 1B 隔离原型 | [原型说明](experiments/remote-agent-v1-sandbox/README.md) · [计划](experiments/remote-agent-v1-sandbox/IMPLEMENTATION_PLAN.md) · [架构](experiments/remote-agent-v1-sandbox/ARCHITECTURE.md) · [实测](experiments/remote-agent-v1-sandbox/TEST_REPORT.md) · [限制](experiments/remote-agent-v1-sandbox/SECURITY_LIMITATIONS.md) · [独立验收](outputs/remote-authorization-phase-1a/PHASE_1B_INDEPENDENT_AUDIT.md) |
| Phase 1B-R1 | [专项报告](experiments/remote-agent-v1-sandbox/PHASE_1B_R1_REPORT.md) · [原始证据](experiments/remote-agent-v1-sandbox/evidence/README.md) · [补测证据](experiments/remote-agent-v1-sandbox/evidence/r1/README.md) · [独立验收](experiments/remote-agent-v1-sandbox/PHASE_1B_R1_INDEPENDENT_AUDIT.md) |
| Phase 1B-R2-A | [发送链路与图](experiments/remote-agent-v1-sandbox/TAILRTC_MEDIA_SEND_PATH.md) · [撤销分析](experiments/remote-agent-v1-sandbox/TAILRTC_REVOCATION_GATE_ANALYSIS.md) · [技术选型](experiments/remote-agent-v1-sandbox/REMOTE_MEDIA_TRANSPORT_COMPARISON.md) · [静态审计裁决](experiments/remote-agent-v1-sandbox/PHASE_1B_R2A_REPORT.md) |
| Phase 1B-R2-B | [停止位置](STOP_POINT.md) · [历史暂停报告](experiments/remote-agent-v1-sandbox/PHASE_1B_R2B_PROGRESS_REPORT.md) · [19 项保全记录与公开副本的对应关系](experiments/remote-agent-v1-sandbox/checkpoints/phase-1b-r2b-pause-01/README.md) |

## 归档说明

- 本页记录最终决定。旧文档中的“待批准”“恢复后”和早期操作说明仅保留历史语境。此次归档没有复跑实验、创建部署或进入 R2-IA。
- 仓库的 `archive/remote-agent-v1/` 同时提供逐文件阅读版和 `remote-agent-v1.zip`。ZIP 内的 `remote-agent-v1/` 对应阅读版，`SHA256SUMS.txt` 覆盖其中除清单自身外的全部文件。仓库旁附 `remote-agent-v1.zip.sha256` 校验 ZIP 本身。
- 公开副本保留项目源码、脚本、测试输入说明、去敏日志和失败记录。原型没有打包证书、私钥、用户环境、模拟器镜像和生成物。上游源码及工具包按版本、来源、长度和哈希登记。早期指令只作为文本存档。详见[归档核对说明](ARCHIVE_NOTES.md)。
