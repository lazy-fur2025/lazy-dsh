# 从手机操作电脑的设想到只读授权原型

[归档首页](README.md) · [最后一次尝试](STOP_POINT.md) · [证据与来源](ARCHIVE_NOTES.md)

## 最初想解决的问题

手机上的 Lazy DSH 已经可以调用 Android 工具。电脑端有 TailRemote Host，手机浏览器可以打开它的 Viewer。最早的设想是让用户只需在手机上说明目标，Agent 便能在得到许可后打开远端桌面，识别当前界面，进行必要操作，再核对结果。电脑仍由用户掌控。Host 单独安装，登录、验证码和系统权限确认由本人完成。

这个构想在仓库中留下了[浏览器工作流说明](background/TAILREMOTE.md)和[Agent 指令存档](background/BRIDGE_SKILL.txt)。两份记录描述如何组合现有工具。它们没有提供专用授权协议，也没有证明实际设备可以安全执行该流程。后来的 V1.0 把可信授权与可撤销性放在首位，排除了模型看屏及操作电脑。

## 01 · 先查清谁实际拥有权限

[Phase 0 完整审计](PHASE_0_AUDIT.md)核对的是 [Lazy DSH 8d600a1](https://github.com/lazy-fur2025/lazy-dsh/tree/8d600a1f2596a315a280a7d9b20cabc716508859)、[TailRemote 38c2dde](https://github.com/LewisOrton/tailremote/tree/38c2dde9fd7676e7f7ddf83206569d984089899f) 和 DSH 锁定的 Harness `0.2.1-rc.5` 可取得部分。几项发现改变了设计。

- **执行入口分散。** 部分自动化步骤可以直接调 Android 能力，MCP 服务在另一个进程执行。仅在一个工具注册点显示审批无法覆盖它们。Full 会自动同意普通审批，远控须另行授权。
- **主会话身份不够。** 工具桥会把子 Agent 的会话归入根会话。Engine 传来的字符串无法证明请求由哪个实例发起。Shell、Shizuku、无障碍、悬浮控件和屏幕工具也需要单独考虑。
- **连接和操作需要分开判断。** 旧 Host 有连接认证，控制、剪贴板、文件和显示等副作用分布在不同入口。只读必须由电脑强制执行。审计没有对真实设备做绕过实验。

## 02 · 把用户授权写成可拒绝、可到期的协议

Phase 1A 的[授权协议](outputs/remote-authorization-phase-1a/REMOTE_AUTH_PROTOCOL.md)记录了身份和配对、认证方案取舍、授权范围、一次性挑战、过期与撤销。原始七项权限枚举保留了设计历史。适用范围最终由 [V1.0 MVP](outputs/remote-authorization-phase-1a/REMOTE_AGENT_V1_MVP_SPEC.md) 收窄。

| 需求 | 冻结后的设计 | 截止归档的证据 |
| --- | --- | --- |
| 确认谁发起 | Broker 独立 APK、UID 和 Keystore 私钥。仅原生前台用户可发起。Engine 只能查询静态可用性。 | 模拟器测试了同 UID 对照、不同 UID、包及签名检查。独立的主 Agent 身份证明缺失，禁止 Engine 代发和续期。 |
| 确认谁批准 | 双端确认，Windows 持有权威授权表并能否决。未验证的身份、过期和状态异常均拒绝。 | Windows 内存状态机和临时身份已测试。真实 Windows 服务与密钥托管未验证。 |
| 确认谁能看 | 只允许 `REMOTE_CONNECT` 或 `REMOTE_CONNECT + REMOTE_VIEW`。VIEW 限原生用户查看器中一个获批桌面和显示器。 | 测试 Host 更窄，仅允许 CONNECT 进入审批。没有桌面采集、媒体解码到用户界面或模型看屏。 |
| 拒绝扩大范围 | 单独 VIEW、未知值、混入禁用项均整单拒绝。Full、子 Agent、Automation、MCP、Shell、插件都不自动获得 Remote。 | 模型接收截图、视频帧和 OCR 的权限未开放。旧输入清理条款不授予输入权。 |
| 保证同一条连接 | 绑定 Host 启动代次、配对、连接、Host 会话、授权、媒体代次、一次性协商 ID 和双端指纹。控制操作序号 `op_seq` 不用于 MVP 媒体协商。 | 同证书跨连接和旧授权拒绝有夹具证据。真实 DTLS、ICE、媒体代次与 mTLS 的完整绑定尚无实测。 |
| 保证可以停止 | 撤销、断连、过期、变更目标和异常触发失效，用户不用等模型回复。新连接需要新授权和新媒体实例。 | 模拟授权表与自有回环发送器有数据。真实媒体库的最终提交检查缺失。 |

[首次整改](outputs/remote-authorization-phase-1a/PHASE_1A_REVIEW_RESPONSE.md)逐项处理 Broker、旧入口、MVP、Agent 视觉和媒体绑定。[首轮独立审查](outputs/remote-authorization-phase-1a/PHASE_1A_INDEPENDENT_AUDIT.md)给出 `PASS WITH CONDITIONS`。四项条件分别落在 [B1 主体隔离](outputs/remote-authorization-phase-1a/PHASE_1A_REMEDIATION_R2.md#b1)、[B2 专用 Host 与旧入口隔离](outputs/remote-authorization-phase-1a/PHASE_1A_REMEDIATION_R2.md#b2)、[B3 媒体绑定与撤销](outputs/remote-authorization-phase-1a/PHASE_1A_REMEDIATION_R2.md#b3)、[B4 统一权限范围](outputs/remote-authorization-phase-1a/PHASE_1A_REMEDIATION_R2.md#b4)。[第二轮审查](outputs/remote-authorization-phase-1a/PHASE_1A_INDEPENDENT_AUDIT_R2.md)通过了设计，建议做隔离原型，明确不具备部署条件。

## 03 · 做到哪一步，哪些测试失败过

原型源码保存在 [Android](experiments/remote-agent-v1-sandbox/android/) 与 [Windows](experiments/remote-agent-v1-sandbox/windows/)。[原型说明](experiments/remote-agent-v1-sandbox/README.md)列出脚本与当时的运行条件。这里汇总既有记录，本次归档没有重新执行实验。

| 记录 | 观察及局限 |
| --- | --- |
| [P1 · Android](experiments/remote-agent-v1-sandbox/evidence/android-isolation.log) | AOSP 35 模拟器中，Broker 的同 UID 不同进程可用固定消息证明。Engine、Outsider 看不到私钥别名，调用私有服务失败。白名单仅能查询静态信息，未登记的同签名包仍被拒绝。不能推断真实设备的硬件密钥隔离或防二次采集已经成立。 |
| [P2 / P3 / P4 · 第一轮](experiments/remote-agent-v1-sandbox/evidence/windows-results.json) | Windows 记录有 13 个模拟用例、8 个平台回环或 Schannel 用例。授权表覆盖双端审批替身、挑战、期限、跨连接、重启、断连和失败。128 种权限组合里只允许 CONNECT。 |
| [P3-A01 · 失败](experiments/remote-agent-v1-sandbox/evidence/android-interop-failure.json) | Android 与 Windows 初次 TLS 握手发生 EOF，Windows 未进入客户端证书验证。保留原始失败记录。 |
| [P4-OS02 · 证据不足](experiments/remote-agent-v1-sandbox/RC_CONCURRENCY_TEST_REPORT.md) | 早期真实回环 20 次都先发送再撤销，缺少撤销先行的受控样本。 |
| [首次独立验收](outputs/remote-authorization-phase-1a/PHASE_1B_INDEPENDENT_AUDIT.md) | 有条件通过。IA-1B-01 是跨平台 TLS 失败，IA-1B-02 是真实 TailRTC 证据缺失，IA-1B-03 是竞态覆盖不足。 |

### R1 如何缩小故障范围

[八轮握手对照](experiments/remote-agent-v1-sandbox/TLS_DIAGNOSTIC_MATRIX.md)交叉比较旧 Keystore 密钥、内存密钥和两种 Windows 证书配置。旧密钥在两种服务端配置下都失败，内存对照都成功。独立签名探针显示旧别名缺少 `DIGEST_NONE`，Conscrypt 请求 `NONEwithECDSA` 时得到 `INCOMPATIBLE_DIGEST (-13)`。内存密钥只用于诊断。

换用独立、不可导出的 P-256 TLS 专用实验别名后，两次 Android Conscrypt 与 Windows Schannel 双向认证协商到 TLS 1.3 和 `TLS_AES_256_GCM_SHA384`。记录覆盖证书固定、错误客户端、错误服务端固定值、旧连接授权失效，样本未观察到 PSK 恢复或早期数据。[Android 日志](experiments/remote-agent-v1-sandbox/evidence/r1/android-tls-matrix.log)和 [Windows 矩阵](experiments/remote-agent-v1-sandbox/evidence/r1/windows-tls-matrix.json)保留了每轮差异。

`adb reverse` 的[两次建立和拆除](experiments/remote-agent-v1-sandbox/evidence/r1/reverse-transport.json)通过。隔离 QEMU `guestfwd` 的[双向合成流](experiments/remote-agent-v1-sandbox/evidence/r1/guestfwd-transport.json)每方向 98,304 字节通过，但[应用层 TLS](experiments/remote-agent-v1-sandbox/evidence/r1/guestfwd-tls-incomplete.log)超时，原因未确认。

### R1 的 220 次回环究竟证明了什么

[原始 220 项记录](experiments/remote-agent-v1-sandbox/evidence/r1/p4-os03.json)来自自有 [MediaFence](experiments/remote-agent-v1-sandbox/windows/MediaFence.cs) 和 [RcConcurrency](experiments/remote-agent-v1-sandbox/windows/RcConcurrency.cs)。发送的是本机 UDP 合成标记。模拟 RTX 的建历史预发送另行核对，不计入下表。

| 场景 | 样本 | 先提交 | 撤销先行且无提交 | 撤销生效后新增提交 |
| --- | ---: | ---: | ---: | ---: |
| 确定提交先行 | 40 | 40 | 0 | 0 |
| 确定撤销先行 | 40 | 0 | 40 | 0 |
| 同步起跑 | 40 | 37 | 3 | 0 |
| 无屏障压力 | 100 | 32 | 68 | 0 |
| 合计 | 220 | 109 | 111 | 0 |

普通发送 54 次、模拟重传 55 次，分别收到 54 和 55 个合成包。受控撤销先行的普通组与模拟重传组各 20 次，系统发送和收包均为零。[R1 独立验收](experiments/remote-agent-v1-sandbox/PHASE_1B_R1_INDEPENDENT_AUDIT.md)据此在限定范围内关闭 IA-1B-01 与 IA-1B-03。**真实 TailRTC 的 IA-1B-02 仍未关闭。**

## 04 · 从实验室结果走到停止决定

[R2-A 静态审计](experiments/remote-agent-v1-sandbox/PHASE_1B_R2A_REPORT.md)重新锁定了较早期基准多 105 个提交的 TailRemote `f35f252`。[对比报告](experiments/remote-agent-v1-sandbox/REMOTE_MEDIA_TRANSPORT_COMPARISON.md)记录两条路线。方案 A 沿用现有编码、节奏控制和重传，代价是修改并维护 TailRTC 内部路径。方案 B 自管单向传输，需承担拥塞、丢包、带宽、延迟、接收端及 Host 集成。审计推荐 A，条件是改造后取得每个真实出口的证据。

R2-B 原计划用合成视频和本机回环检验这个条件。工作在基线检出及工具链准备期间暂停，之后由负责人决定结束研究。详见[停止位置、未完成的验收与影响](STOP_POINT.md)。
