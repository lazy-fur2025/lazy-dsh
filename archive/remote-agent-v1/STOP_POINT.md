# 最后停在哪里

[总览](README.md) · [决策过程](PROJECT_RECORD.md) · [暂停当时的报告](experiments/remote-agent-v1-sandbox/PHASE_1B_R2B_PROGRESS_REPORT.md) · [保全索引](experiments/remote-agent-v1-sandbox/checkpoints/phase-1b-r2b-pause-01/README.md)

**最终状态为归档。** 负责人在 R2-B 准备阶段先要求保全，再决定不继续研究。最后实际完成的是上游源码快照比对和暂停取证。以下内容记录当时的障碍与未达成的验收目标，不安排后续开发。

## 一次撤销为什么难以证明

假设用户刚按下停止，编码器已经把一帧切成多个包，网络线程也可能正在补发丢失的旧包。即使应用不再接受新帧，发送队列和重传缓存仍可能产生网络提交。需要分清三个时刻。

1. **提出请求**。用户点击、连接失效或收到撤销信号。此时 Host 可能尚未处理。
2. **R 生效**。Host 在与发送方共用的同步域内使该授权和媒体代次失效，后续提交必须被拒绝。
3. **C 提交**。程序实际进入最终系统发送调用，成功、失败、背压均计一次调用。R 和 C 谁先进入这个顺序，决定了是否违规。

当 R 先行时，旧代次此后的 C 必须为零。若 C 已在 R 前发生，操作系统接收的包可能稍后到达。到包时间、清队列完成时间、连接析构时间都无法代替 C。代码中的 `packets_sent` 也无法单独说明调用次数。

[已有 220 次实验](experiments/remote-agent-v1-sandbox/evidence/r1/p4-os03.json)只在自有 C# 发送器上观察到这一性质。TailRTC 使用自己的 C 语言发送逻辑和重传历史。**IA-1B-02 的缺口是没有真实库在 R 生效后零新增系统提交的独立证据。**

## R2-A 找到的真实发送路径

固定 [TailRemote f35f2523b973c085f096e1505306072e11428e99](https://github.com/LewisOrton/tailremote/tree/f35f2523b973c085f096e1505306072e11428e99)。[逐函数、线程与队列图](experiments/remote-agent-v1-sandbox/TAILRTC_MEDIA_SEND_PATH.md)和[出口表](experiments/remote-agent-v1-sandbox/TAILRTC_MEDIA_SEND_PATH.md#network-edges)给出了行号及上下游。

| 已知路径 | 静态发现 | 对撤销的影响 |
| --- | --- | --- |
| 普通视频 RTP | 编码回调、分包、`tx_slab`、节奏控制和 SRTP 保护之后，由 [tailrtc_drain_tx_slab 第 636 行](https://github.com/LewisOrton/tailremote/blob/f35f2523b973c085f096e1505306072e11428e99/tailrtc/src/tailrtc_media.c#L631-L638)提交。 | 已保护槽、背压重试和已取出的包都可能晚于生产者停止。 |
| 视频 RTX | NACK 到达后从 2048 槽历史中选择数据，重组并保护临时包，由 [handle_nack_retransmissions 第 291 行](https://github.com/LewisOrton/tailremote/blob/f35f2523b973c085f096e1505306072e11428e99/tailrtc/src/tailrtc_media.c#L285-L293)独立提交。 | 与普通发送共享预算和套接字，绕开普通发送队列。只有清空队列不能覆盖重传。 |
| 其余七处 | 视频 SRTCP、音频 SRTCP、音频 RTP、DTLS 默认出口、DTLS 待定对端、STUN 主动请求和 STUN 响应。 | 每个出口都需要明确允许或拒绝，受管设计禁止音频、上行媒体、SCTP、数据通道、输入控制和未知类别。 |
| 路径与状态 | 审计发现 `set_active_peer` 可以改变活动对端，Windows 非阻塞初始化的 `FIONBIO` 结果未核验。 | 同一连接上的目的地也可能变化。仅在连接创建时批准一次无法保证路径始终有效。 |

九处调用共用底层发送封装，公开 API 缺少逐包复核授权与撤销的最终检查。[静态裁决](experiments/remote-agent-v1-sandbox/PHASE_1B_R2A_REPORT.md)把内部改造列为有条件可行。它没有宣称修改成功或排除了其他部署路径。

## R2-B 具体卡点

| 前置条件 | 最后留下的事实 | 状态 |
| --- | --- | --- |
| 上游版本正确 | 归档源码与 Git 树 573 个 blob 逐项比对，缺失、多余、差异均为 0。根据公开提交元数据与补丁时区重算的对象 ID 和目标一致。 | 文件内容已核对 |
| 独立 Git 工作树有精确 HEAD | 初始化了 `experiment/phase-1b-r2b`。第一次获取连接超时且没有 pack，第二次传输过慢中止。Git 对象总数 0，HEAD 验证返回 128，分支为 initial。没有已暂存、未暂存或未跟踪的门禁代码。 | 未满足 |
| Windows 构建可用 | LLVM-MinGW 与 Mbed TLS 3.6.4 下载哈希相符。CMake 3.31.12 下载超时，仅 523,840 / 46,666,397 字节。未完成工具链解包、编译探针或链接。 | 未满足 |
| 受管库与合成媒体闭环 | 没有 TailRTC 门禁补丁、可测构建、合成视频回环、真实 NACK 重传或系统提交观测。 | 未开始 |

[Git 检查输出](experiments/remote-agent-v1-sandbox/checkpoints/phase-1b-r2b-pause-01/git-status.json) · [完整失败摘要和字节数](experiments/remote-agent-v1-sandbox/checkpoints/phase-1b-r2b-pause-01/preflight-evidence.json) · [本地保全的历史清单](experiments/remote-agent-v1-sandbox/checkpoints/phase-1b-r2b-pause-01/manifest.json)

本次 GitHub 提交发生在 **Lazy DSH 已有实验分支**。上述空分支是当时单独用于 TailRTC 实验的本地目录。能提交本归档不改变先前未签出 TailRTC 的事实。

## 当时想验证的最小闭环

以下全部属于**未实施的 R2-B 目标**。

- 一次授权对应单调前进的媒体实例。计划状态为 `CREATED → NEGOTIATING → ACTIVE → REVOKING → REVOKED`，异常进入不可恢复的 `FAILED`。上下文含授权状态、代次、期限、允许的包类别、冻结的本地及远端端点、撤销状态和提交统计。
- 每一次非阻塞 `sendto` 与 R 在同一同步域排序，核对当前状态、代次、路径、期限和类别。每次重试重新判断。禁止整批预授权。未经批准的地址变化、接口变化、初始化失败、连接失效或旧代复用都必须拒绝。
- 在 R 关闭旧代入队与提交，另行记录清理完成。清理对象包括 `tx_slab`、`protected_slot_idx`、节奏控制重试、`rtp_history`、RTX 临时包、DTLS `pending_tx` 和迟到的编码回调。
- 只用本机回环与合成媒体。普通 RTP 与由有效 NACK 触发的 TailRTC 真实 RTX 都要有正向接收证据，再验证 R 先行和 C 先行。分别计数门禁拒绝、系统调用、发送成功、发送失败和回环接收，用独立观测或受控适配器交叉核对。

| R2-B 原始验收组 | 原计划观察 | 最终结果 |
| --- | --- | --- |
| A 正常发送 | 普通 RTP 与真实 RTX 的接收，含重传类型、SSRC、原序列号 | 未运行 |
| B R 先行 | 两条路径实际 `sendto` 均为零 | 未运行 |
| C C 先行 | 先提交的调用可完成，R 生效后旧代零新增调用 | 未运行 |
| D 队列撤销 | 编码前后、入队后、保护后、重传组包后分别撤销 | 未运行 |
| E 并发压力 | 随机撤销、发送、NACK、背压与旧代提交计数 | 未运行 |
| F 异常恢复 | 套接字或线程故障、ICE 地址变化、过期、重启和迟到回调 | 未运行 |

因此没有生成 `MANAGED_MEDIA_GATE_DESIGN.md`、`MANAGED_MEDIA_GATE_IMPLEMENTATION.md`、`RTP_RTX_GATE_TEST_REPORT.md`、`REVOCATION_CONCURRENCY_REPORT.md`、`NETWORK_EGRESS_COVERAGE.md` 和 `PHASE_1B_R2B_REPORT.md` 六份原计划最终成果。本归档包含实际存在的暂停报告，所有未测数值保持未知。

## 仍不能给出的保证

实体 Android 硬件密钥、Windows 服务密钥保护、旧入口重启与配置漂移、二次采集隔离、原生查看器、真实 DTLS 与授权绑定、网络分区、系统调度下的硬截止均缺少部署证据。独立 QEMU 路径的应用层 TLS 超时也未定位。没有进入 R2-IA、生产集成或任何真实远控阶段。研究在此结束。
