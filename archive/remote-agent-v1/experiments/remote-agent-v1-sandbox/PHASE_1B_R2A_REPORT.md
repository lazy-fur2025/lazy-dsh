# Phase 1B-R2-A · TailRTC 媒体架构审计裁决

**建议方案 A · FEASIBLE WITH MODIFICATIONS。** 锁定快照的普通 RTP 和真实 RTX 分别调用 `sendto`，都在同一个 I/O 线程上使用 TailRTC 自己的媒体 UDP socket。内部存在可改造的提交边界，现有公开接口没有受管撤销门禁。现阶段 IA-1B-02 的真实 TailRTC 撤销保证继续未关闭，`REMOTE_VIEW` 保持关闭。 [普通发送:631–638](https://github.com/LewisOrton/tailremote/blob/f35f2523b973c085f096e1505306072e11428e99/tailrtc/src/tailrtc_media.c#L631-L638) · [RTX 发送:285–293](https://github.com/LewisOrton/tailremote/blob/f35f2523b973c085f096e1505306072e11428e99/tailrtc/src/tailrtc_media.c#L285-L293) · [公开接口:18–30、82–177](https://github.com/LewisOrton/tailremote/blob/f35f2523b973c085f096e1505306072e11428e99/tailrtc/include/tailrtc.h#L18-L177) · [IA-1B-02](../../outputs/remote-authorization-phase-1a/PHASE_1B_INDEPENDENT_AUDIT.md)

## 基准与证据范围

| 项目 | 审计结果 |
| --- | --- |
| 历史与当前版本 | 原始 Phase 0 / 1A 审计基准为 `38c2dde9fd7676e7f7ddf83206569d984089899f`。本轮核对到的上游 `main` HEAD 为 `f35f2523b973c085f096e1505306072e11428e99`。现版较历史多 105 个提交，与 1B 原型引用一致。 [两版本对照](https://github.com/LewisOrton/tailremote/compare/38c2dde9fd7676e7f7ddf83206569d984089899f...f35f2523b973c085f096e1505306072e11428e99) · [1B 实施基准](IMPLEMENTATION_PLAN.md) |
| 当前工作区 | 可访问路径未发现 TailRemote 本地检出。无法核对本地分支、HEAD、工作区修改或已构建 DLL/EXE。当前审计以锁定的公开源码快照为准。 |
| 源码与依赖 | TailRTC 在上游 `tailrtc/` 并由 Windows 静态链接。当前提交树未截断，`tailrtc/src/` 的 23 个源文件和头文件全部核对 blob SHA。Windows 构建脚本锁定 Mbed TLS 3.6.4。源码另有 OpenSSL ≥ 3.0 入口，Windows 常规目标为 DTLS server-only。 [文件、版本与依赖详表](TAILRTC_MEDIA_SEND_PATH.md#source-baseline) |
| 既有运行证据 | R1-IA 已确认隔离夹具 TLS 1.3 双向认证与自有发送器的普通、模拟 RTX 回环结果。P4-OS03 共 220 次，R 后提交为 0，受控 R 先行 40 次均无系统调用和收包。TailRTC 媒体 DTLS、原生查看器和真实 RTX 仍待验证。 [R1 独立验收](PHASE_1B_R1_INDEPENDENT_AUDIT.md) · [回环记录](RC_CONCURRENCY_TEST_REPORT.md) |

## 七项裁决

判定中的 `FEASIBLE WITH MODIFICATIONS` 表示固定版本源码支持一种内部改造路径，实际编译和平台行为仍需验收。

| # | 问题 | 裁决 | 证据与边界 |
| --- | --- | --- | --- |
| 1 | 当前 TailRTC 是否存在可用的最终提交门禁？ | **NOT FEASIBLE** | 现有公开 API 只有配置、回调、协商、入队、统计、销毁等功能。`tailrtc_sendto` 直接转调 Winsock，缺少授权、代次与 R 同步。它是内部改造候选。 [公开 API:18–30、82–177](https://github.com/LewisOrton/tailremote/blob/f35f2523b973c085f096e1505306072e11428e99/tailrtc/include/tailrtc.h#L18-L177) · [Windows 平台封装:50–54](https://github.com/LewisOrton/tailremote/blob/f35f2523b973c085f096e1505306072e11428e99/tailrtc/src/tailrtc_platform.h#L50-L54) |
| 2 | 是否需要修改内部 RTP Sender？ | **FEASIBLE WITH MODIFICATIONS** | **需要修改普通 RTP 的内部发送路径。** `tailrtc_drain_tx_slab` 的实际送包、已保护槽重试与入队代次必须接入门禁。可保留 `write_rtp_header`、NAL 分片及 codec packetizer。 [普通发送与重试:584–705](https://github.com/LewisOrton/tailremote/blob/f35f2523b973c085f096e1505306072e11428e99/tailrtc/src/tailrtc_media.c#L584-L705) · [现有 RTP 封装:112–183](https://github.com/LewisOrton/tailremote/blob/f35f2523b973c085f096e1505306072e11428e99/tailrtc/src/rtp_rtcp.c#L112-L183) |
| 3 | 是否需要修改 RTX 模块？ | **FEASIBLE WITH MODIFICATIONS** | **需要。** `handle_nack_retransmissions` 有独立 `sendto`，共用 pacing token，却不经普通 slab。须覆盖当前 NACK、历史环、已组装临时包、最终调用与撤销清理。`tailrtc_rtp_build_rtx_packet` 的报文格式可复用。 [RTX 调用链:204–323](https://github.com/LewisOrton/tailremote/blob/f35f2523b973c085f096e1505306072e11428e99/tailrtc/src/tailrtc_media.c#L204-L323) · [RTX 封装:553–581](https://github.com/LewisOrton/tailremote/blob/f35f2523b973c085f096e1505306072e11428e99/tailrtc/src/rtp_rtcp.c#L553-L581) |
| 4 | 是否需要修改 ICE / Transport 层？ | **FEASIBLE WITH MODIFICATIONS** | **需要。** 现有 `set_active_peer` 会替换正在使用的远端地址，经验证的 STUN 响应可以触发已建连路径迁移。现版同时拥有独立的 STUN、DTLS 出站。须冻结初始路径，限制信令并绑定终态及所有实际出站。 [地址写入:100–119](https://github.com/LewisOrton/tailremote/blob/f35f2523b973c085f096e1505306072e11428e99/tailrtc/src/tailrtc_transport.c#L100-L119) · [DTLS 回调:180–199](https://github.com/LewisOrton/tailremote/blob/f35f2523b973c085f096e1505306072e11428e99/tailrtc/src/tailrtc_transport.c#L180-L199) · [STUN 迁移:471–544](https://github.com/LewisOrton/tailremote/blob/f35f2523b973c085f096e1505306072e11428e99/tailrtc/src/tailrtc_transport.c#L471-L544) |
| 5 | 是否能够保证撤销后无新的网络提交？ | **FEASIBLE WITH MODIFICATIONS** | 对**已线性化的 Host R 与同一不可复用媒体代次**，可用共享同步域包住每次最终非阻塞调用实现。现版缺该边界，也不检查 `FIONBIO` 的返回。真实库的 C、调度与硬截止均待证明。R 前已经交给 OS 的包可能稍后到达。 [当前非阻塞设置:117–128](https://github.com/LewisOrton/tailremote/blob/f35f2523b973c085f096e1505306072e11428e99/tailrtc/src/tailrtc.c#L117-L128) · [当前销毁:374–408](https://github.com/LewisOrton/tailremote/blob/f35f2523b973c085f096e1505306072e11428e99/tailrtc/src/tailrtc.c#L374-L408) · [R/C 规范](../../outputs/remote-authorization-phase-1a/REMOTE_AUTH_PROTOCOL.md#mvp-revocation) · [Winsock 交付语义](https://learn.microsoft.com/en-us/windows/win32/api/winsock2/nf-winsock2-sendto#remarks) |
| 6 | 是否存在无法控制的底层发送路径？ | **INSUFFICIENT EVIDENCE** | 固定源码中，找到的媒体 socket 出站均在自有代码里，可纳入改造。真实独立出口包括 SRTCP、音频、DTLS/SCTP 和 ICE。静态证据无法判定未取得的部署产物或系统数据路径，OS 已接受的包也超出用户态回收边界。 [九个直接调用点及范围](TAILRTC_MEDIA_SEND_PATH.md#network-edges) |
| 7 | 推荐 A 还是 B？ | **FEASIBLE WITH MODIFICATIONS** | **推荐 A。** 完整可见的 socket 调用、静态链接、既有 pacing 与真实 RTX，支持有限范围的内部改造及验收。A 不能通过最终门禁与路径核验时，再提交 B 供负责人评审。B 应采用自有最后一跳发送，需另证替代协议及 Android 查看器。 [静态链接:78–95](https://github.com/LewisOrton/tailremote/blob/f35f2523b973c085f096e1505306072e11428e99/windows/CMakeLists.txt#L78-L95) · [业务回调接线:194–216](https://github.com/LewisOrton/tailremote/blob/f35f2523b973c085f096e1505306072e11428e99/windows/host/rtc/Session.cpp#L194-L216) · [技术选型表](REMOTE_MEDIA_TRANSPORT_COMPARISON.md#transport-options) |

## 仍需关闭的技术阻塞

- **真实最终提交未验证。** 需要观察实际 Windows 构建的每个出口，复测普通、真实 RTX、SRTCP、DTLS 和 ICE 在撤销前后的调用计数。清理历史、pacing、已保护槽、当前工作和重试的统一机制尚属设计。 [门禁分层与验证设计](TAILRTC_REVOCATION_GATE_ANALYSIS.md#gate-verification)
- **现有协商与 V1 不兼容。** 旧 Host 在 initial offer 后启动采集，候选随 SDP，DTLS 就绪可直接发布 `connected`，配置还允许旧音频和 SCTP。V1 需要独立受管信令、互认实际 DTLS 指纹、锁定路径、Broker READY 与 Host 本地校验和 `MEDIA_ACTIVE` 后才允许媒体启动。上游 Android 原生查看器集成能力及本地路径/接口证明待查。 [Host 启动:312–341](https://github.com/LewisOrton/tailremote/blob/f35f2523b973c085f096e1505306072e11428e99/windows/host/rtc/Session.cpp#L312-L341) · [候选:208–232](https://github.com/LewisOrton/tailremote/blob/f35f2523b973c085f096e1505306072e11428e99/tailrtc/src/sdp_answer.c#L208-L232) · [DTLS 就绪:315–342](https://github.com/LewisOrton/tailremote/blob/f35f2523b973c085f096e1505306072e11428e99/tailrtc/src/tailrtc_transport.c#L315-L342) · [媒体规范](../../outputs/remote-authorization-phase-1a/REMOTE_AUTH_PROTOCOL.md#mvp-media-wire)
- **故障时序和真实配置仍待证明。** Windows 非阻塞设置结果、线程调度和硬截止间隙、网络分区与恢复、旧代不可恢复、目标部署的旧入口隔离及缺失的本地构建来源均是验收条件。 [MVP 启用条件](../../outputs/remote-authorization-phase-1a/REMOTE_AGENT_V1_MVP_SPEC.md) · [故障与清理分析](TAILRTC_REVOCATION_GATE_ANALYSIS.md)

## 交付与阶段状态

| 文件 | 内容 |
| --- | --- |
| [TAILRTC_MEDIA_SEND_PATH.md](TAILRTC_MEDIA_SEND_PATH.md) | 版本、依赖、Mermaid 调用链、A/B/C/D 线程与队列、九个真实 socket 出口。 |
| [TAILRTC_REVOCATION_GATE_ANALYSIS.md](TAILRTC_REVOCATION_GATE_ANALYSIS.md) | 十项门禁分析、R/C 时序图、清理与验证设计。 |
| [REMOTE_MEDIA_TRANSPORT_COMPARISON.md](REMOTE_MEDIA_TRANSPORT_COMPARISON.md) | 两方案对照、最小修改范围、维护与验证成本。 |
| `PHASE_1B_R2A_REPORT.md` | 七项裁决、证据范围、阻塞及选型结论。 |

本轮完成静态审计，提交项目负责人审查。TailRTC 实际构建、媒体测试和生产接入验证均未执行。R2-B 待负责人批准。
