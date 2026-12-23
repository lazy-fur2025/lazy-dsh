# TailRTC 最终撤销门禁分析

本文区分现有行为、候选改造和待验证性质。源码统一引用 TailRemote `f35f2523b973c085f096e1505306072e11428e99`。授权边界沿用 Phase 1A 的 MVP。 [版本核对](TAILRTC_MEDIA_SEND_PATH.md#source-baseline) · [授权与撤销规范](../../outputs/remote-authorization-phase-1a/REMOTE_AUTH_PROTOCOL.md#mvp-revocation)

<a id="gate-levels"></a>

## 1. 现状和门禁层级

| 层级 | 已有行为 | 与 R/C 的关系 |
| --- | --- | --- |
| 应用层 | `Session::closeSession` 设置 `closed_` 并关闭输入对象。`Session::~Session` 停音视频并销毁 TailRTC。销毁可能在其他引用释放后发生。 | 应用关闭可以成为撤销触发源。其完成时点没有和每次媒体提交建立共同顺序。 [Session.cpp:83–120](https://github.com/LewisOrton/tailremote/blob/f35f2523b973c085f096e1505306072e11428e99/windows/host/rtc/Session.cpp#L83-L120) · [HTTP 会话回收:288–308](https://github.com/LewisOrton/tailremote/blob/f35f2523b973c085f096e1505306072e11428e99/windows/host/HostSessionRoutes.cpp#L288-L308) |
| RTP 层 | `tailrtc_send_video_frame_ex` 检查连通性和媒体开关并将 RTP 入 slab。`tailrtc_srtp_protect_rtp` 在 I/O 内就地保护包。 | 拒绝新帧能减轻负载，已经入 slab、已保护的普通包、历史与当前 NACK 仍须分别受控。 [RTP 入队:139–208](https://github.com/LewisOrton/tailremote/blob/f35f2523b973c085f096e1505306072e11428e99/tailrtc/src/tailrtc_send.c#L139-L208) · [保护与提交:584–638](https://github.com/LewisOrton/tailremote/blob/f35f2523b973c085f096e1505306072e11428e99/tailrtc/src/tailrtc_media.c#L584-L638) |
| Transport 层 | `io_thread_main` 使用 ICE、DTLS、`connected`、`stop_flag` 与 transport 定时检查。`set_active_peer` 管理当前目的地址。 | Transport 连接状态可作为授权输入。检查分散在循环和函数入口，Host 的 mTLS 对象、授权期限、媒体代次和路径冻结未进入同一临界区。 [transport 线程:595–724](https://github.com/LewisOrton/tailremote/blob/f35f2523b973c085f096e1505306072e11428e99/tailrtc/src/tailrtc_transport.c#L595-L724) · [地址更新:100–119](https://github.com/LewisOrton/tailremote/blob/f35f2523b973c085f096e1505306072e11428e99/tailrtc/src/tailrtc_transport.c#L100-L119) |
| 最终网络提交 | Windows `tailrtc_sendto` 直接调用 Winsock `sendto`，接收 socket、数据和地址。普通 RTP 与 RTX 在不同位置调用。公开配置只提供通知回调与选项。 | 这是共同的系统提交边界候选。当前封装无权威授权、代次或与 R 共用的同步机制，公开 API 也未暴露受管出站钩子。 [最终封装:50–54](https://github.com/LewisOrton/tailremote/blob/f35f2523b973c085f096e1505306072e11428e99/tailrtc/src/tailrtc_platform.h#L50-L54) · [普通提交:631–638](https://github.com/LewisOrton/tailremote/blob/f35f2523b973c085f096e1505306072e11428e99/tailrtc/src/tailrtc_media.c#L631-L638) · [RTX 提交:285–293](https://github.com/LewisOrton/tailremote/blob/f35f2523b973c085f096e1505306072e11428e99/tailrtc/src/tailrtc_media.c#L285-L293) · [公开配置:18–30](https://github.com/LewisOrton/tailremote/blob/f35f2523b973c085f096e1505306072e11428e99/tailrtc/include/tailrtc.h#L18-L30) · [公开 API:82–177](https://github.com/LewisOrton/tailremote/blob/f35f2523b973c085f096e1505306072e11428e99/tailrtc/include/tailrtc.h#L82-L177) |

<a id="gate-questions"></a>

## 2. 十项可行性核对

| 问题 | 源码事实和工程判定 |
| --- | --- |
| 1. RTP / RTX 是否有共同的最终位置 | 两者都走 `tailrtc_sendto` / `sendto`，共享一个 `rtc->sock`。同一个 I/O worker 降低了调度分支数量。共同封装的参数没有会话上下文，必须在调用它之前收拢每个媒体 socket 出口。 [普通:631–638](https://github.com/LewisOrton/tailremote/blob/f35f2523b973c085f096e1505306072e11428e99/tailrtc/src/tailrtc_media.c#L631-L638) · [RTX:285–293](https://github.com/LewisOrton/tailremote/blob/f35f2523b973c085f096e1505306072e11428e99/tailrtc/src/tailrtc_media.c#L285-L293) · [封装:50–54](https://github.com/LewisOrton/tailremote/blob/f35f2523b973c085f096e1505306072e11428e99/tailrtc/src/tailrtc_platform.h#L50-L54) |
| 2. 能否在最终提交前查授权 | 库内有可改造位置。由专用受管传输实例把授权域、媒体代次、目的及包类别传到唯一提交函数，直接包住实际 Winsock 调用。公开 `tailrtc_send_video_frame_ex` 只交付 slab。在 C++ 视频回调或外部 socket 统计层加检查无法完成该属性。 [公开 API:162–177](https://github.com/LewisOrton/tailremote/blob/f35f2523b973c085f096e1505306072e11428e99/tailrtc/include/tailrtc.h#L162-L177) · [slab 发布:59–78](https://github.com/LewisOrton/tailremote/blob/f35f2523b973c085f096e1505306072e11428e99/tailrtc/src/tailrtc_send.c#L59-L78) · [最终封装:50–54](https://github.com/LewisOrton/tailremote/blob/f35f2523b973c085f096e1505306072e11428e99/tailrtc/src/tailrtc_platform.h#L50-L54) |
| 3. R / C 能否共用同步域 | 可以设计每条受管授权独占的同步域，共用在每个 C 和 Host R 的线性化点。现有 `send_lock` 串行化 RTP 生产者，最终 `sendto` 不持这个锁。另一个先决条件是确认媒体 socket 已进入 nonblocking。现有 `set_nonblocking` 丢弃 `FIONBIO` 设置结果，受管模式必须检查失败并停止。 [入队锁:152–208](https://github.com/LewisOrton/tailremote/blob/f35f2523b973c085f096e1505306072e11428e99/tailrtc/src/tailrtc_send.c#L152-L208) · [普通提交:631–645](https://github.com/LewisOrton/tailremote/blob/f35f2523b973c085f096e1505306072e11428e99/tailrtc/src/tailrtc_media.c#L631-L645) · [设置非阻塞模式:117–128](https://github.com/LewisOrton/tailremote/blob/f35f2523b973c085f096e1505306072e11428e99/tailrtc/src/tailrtc.c#L117-L128) · [初始化调用:310–315](https://github.com/LewisOrton/tailremote/blob/f35f2523b973c085f096e1505306072e11428e99/tailrtc/src/tailrtc.c#L310-L315) · [Winsock ioctlsocket 返回约定](https://learn.microsoft.com/en-us/windows/win32/api/winsock2/nf-winsock2-ioctlsocket) |
| 4. RTX 历史是否可清 | `rtp_history` 是 I/O 私有的固定数组，公开 API 无单独清理。可在 R 作废整代引用，I/O 所属线程停止访问后清历史，再释放实例。需覆盖已经从历史拷贝到栈并完成保护的包。当前 `tailrtc_drain_tx_slab` 非连接分支清的是 slab 以及若干 pacing 标志。 [私有历史:561–578](https://github.com/LewisOrton/tailremote/blob/f35f2523b973c085f096e1505306072e11428e99/tailrtc/src/tailrtc_internal.h#L561-L578) · [历史读取与临时包:239–293](https://github.com/LewisOrton/tailremote/blob/f35f2523b973c085f096e1505306072e11428e99/tailrtc/src/tailrtc_media.c#L239-L293) · [普通清理:510–519](https://github.com/LewisOrton/tailremote/blob/f35f2523b973c085f096e1505306072e11428e99/tailrtc/src/tailrtc_media.c#L510-L519) |
| 5. 已在 pacing 队列的包 | `tx_slab` 可保留已保护槽等待下一轮，当前会推进 `tail` 或按背压和包龄处理。建议 R 立即让旧代次整队失效。消费者退订 `protected_slot_idx`、重试条件和 pacing 状态，生产者拒绝晚到回调。物理清理要等生产和消费方交还所有权。 [slab 所有权交接:15–74](https://github.com/LewisOrton/tailremote/blob/f35f2523b973c085f096e1505306072e11428e99/tailrtc/src/slab.c#L15-L74) · [保护槽和背压:631–705](https://github.com/LewisOrton/tailremote/blob/f35f2523b973c085f096e1505306072e11428e99/tailrtc/src/tailrtc_media.c#L631-L705) |
| 6. 已进入 I/O 的工作 | `io_thread_main` 在若干点观察 `stop_flag`。处理 SRTCP、NACK、定时器和 ready socket 后仍会同步走发包。候选改造对进入函数的旧工作也复核代次和权限，每次重试重新入门禁。唤醒仅加快清理。 [I/O drain、反馈与定时:610–724](https://github.com/LewisOrton/tailremote/blob/f35f2523b973c085f096e1505306072e11428e99/tailrtc/src/tailrtc_transport.c#L610-L724) · [NACK 循环:245–309](https://github.com/LewisOrton/tailremote/blob/f35f2523b973c085f096e1505306072e11428e99/tailrtc/src/tailrtc_media.c#L245-L309) |
| 7. ICE restart 或地址变化 | Windows 再协商拒绝变化的非空 ICE 凭据，已建立的 native 实例仍可在 `handle_rx_stun` 中接纳经验证的新对端地址。门禁必须在地址更新与首次发送前同域验证。V1 锁定一个初始候选对，已认证的替换触发旧授权 R，恢复须新连接、新审批及新实例。 [Windows restart 检查:342–359](https://github.com/LewisOrton/tailremote/blob/f35f2523b973c085f096e1505306072e11428e99/windows/host/rtc/Session.cpp#L342-L359) · [ICE 地址替换:525–543](https://github.com/LewisOrton/tailremote/blob/f35f2523b973c085f096e1505306072e11428e99/tailrtc/src/tailrtc_transport.c#L525-L543) · [V1 路径规则](../../outputs/remote-authorization-phase-1a/REMOTE_AUTH_PROTOCOL.md#mvp-media-wire) |
| 8. DTLS / SRTP 独立发送出口 | SRTP/SRTCP 算法在调用者缓冲区内处理数据。SRTCP SR 有独立调用点，DTLS 的两套 BIO 经 UDP 回调发握手与可能的 SCTP 应用流量，STUN 自发请求和回复。源码中这些分支共用媒体 socket，绕开的是普通 RTP drain。 [SRTP:585–664](https://github.com/LewisOrton/tailremote/blob/f35f2523b973c085f096e1505306072e11428e99/tailrtc/src/srtp_wrap.c#L585-L664) · [SRTCP:758–798](https://github.com/LewisOrton/tailremote/blob/f35f2523b973c085f096e1505306072e11428e99/tailrtc/src/srtp_wrap.c#L758-L798) · [SRTCP SR:18–61](https://github.com/LewisOrton/tailremote/blob/f35f2523b973c085f096e1505306072e11428e99/tailrtc/src/tailrtc_media.c#L18-L61) · [DTLS 出口与 SCTP 适配:180–208](https://github.com/LewisOrton/tailremote/blob/f35f2523b973c085f096e1505306072e11428e99/tailrtc/src/tailrtc_transport.c#L180-L208) · [九个实际提交点](TAILRTC_MEDIA_SEND_PATH.md#network-edges) |
| 9. 多线程与异步回调 | MF 输出在采集线程或异步工作队列，RTP 走 slab，I/O 里的普通与 RTX 是不同的同步调用分支。独立的 Host 控制线程可在任一阶段请求撤销，发布之后也可能收到旧回调。候选改造要求对象所有权、固定代次及每包复验。 [MFT 回调队列:44–54](https://github.com/LewisOrton/tailremote/blob/f35f2523b973c085f096e1505306072e11428e99/windows/host/media/EncoderFrame.cpp#L44-L54) · [MFT 异步处理:83–134](https://github.com/LewisOrton/tailremote/blob/f35f2523b973c085f096e1505306072e11428e99/windows/host/media/EncoderFrame.cpp#L83-L134) · [I/O 时序:610–724](https://github.com/LewisOrton/tailremote/blob/f35f2523b973c085f096e1505306072e11428e99/tailrtc/src/tailrtc_transport.c#L610-L724) |
| 10. 销毁后有无延迟提交 | `stop_flag` 可以在 `sendto` 前的上一处检查刚通过后被其他线程置位。外部线程正常销毁会等待 worker 结束再关 socket，自销毁延迟到 I/O 循环退出，两者都没有把调用起点当作禁止新提交的栅栏。已交给 OS 的数据可能在 R 后送达。SDK、网络驱动和物理送达未验证。 [TailRTC 停止与 join:374–408](https://github.com/LewisOrton/tailremote/blob/f35f2523b973c085f096e1505306072e11428e99/tailrtc/src/tailrtc.c#L374-L408) · [延后释放:716–731](https://github.com/LewisOrton/tailremote/blob/f35f2523b973c085f096e1505306072e11428e99/tailrtc/src/tailrtc_transport.c#L716-L731) · [实际关 socket:153–175](https://github.com/LewisOrton/tailremote/blob/f35f2523b973c085f096e1505306072e11428e99/tailrtc/src/tailrtc.c#L153-L175) · [Winsock 提交及交付语义](https://learn.microsoft.com/en-us/windows/win32/api/winsock2/nf-winsock2-sendto#remarks) |

另有两个生命周期信号需要纳入验证。`io_wait_events` 出错时 I/O 循环可直接退出，路径未调用 `notify_disconnected_once`。consent 超时是在本轮接收分发之后检查，NACK 处理发生在分发阶段。受管版须对 I/O 异常退出关闭授权，并在每次提交检查 Host 权威期限。 [断连回调:272–283](https://github.com/LewisOrton/tailremote/blob/f35f2523b973c085f096e1505306072e11428e99/tailrtc/src/tailrtc_transport.c#L272-L283) · [循环错误与接收:610–653](https://github.com/LewisOrton/tailremote/blob/f35f2523b973c085f096e1505306072e11428e99/tailrtc/src/tailrtc_transport.c#L610-L653) · [consent 检查:657–672](https://github.com/LewisOrton/tailremote/blob/f35f2523b973c085f096e1505306072e11428e99/tailrtc/src/tailrtc_transport.c#L657-L672)

## 3. 候选实现边界

1. **授权与路径在 Host 内绑定。** 每个媒体对象独占 socket 和不可复用的 `media_generation`。绑定实际 mTLS 连接对象、`host_id`、`host_epoch`、`pairing_id`、`connection_id`、`host_session_id`、`authorization_id`、一次性 `negotiation_id`、目标和部署代次、期限、双方 SDP / 实际 DTLS 指纹，以及初始 ICE 候选对。本地绑定必须能核实实际选用的接口、地址和端口。远端 IP 或同一证书不足以确认仍是原授权。协商超时、媒体失效或已验证的路径变化统一作废该代。现有 wildcard bind 和可变远端地址需要收紧。入站 RTCP 也须先校验冻结路径，再进入反馈处理。当前 I/O 分流将 RTCP 字节交给处理函数，后者验证 SRTCP，没有收到对端地址参数。 [MVP 信令与绑定](../../outputs/remote-authorization-phase-1a/REMOTE_AUTH_PROTOCOL.md#mvp-media-wire) · [原 bind:265–311](https://github.com/LewisOrton/tailremote/blob/f35f2523b973c085f096e1505306072e11428e99/tailrtc/src/tailrtc.c#L265-L311) · [原活动地址:100–119](https://github.com/LewisOrton/tailremote/blob/f35f2523b973c085f096e1505306072e11428e99/tailrtc/src/tailrtc_transport.c#L100-L119) · [RTCP 分流:638–653](https://github.com/LewisOrton/tailremote/blob/f35f2523b973c085f096e1505306072e11428e99/tailrtc/src/tailrtc_transport.c#L638-L653) · [SRTCP 校验与反馈:325–365](https://github.com/LewisOrton/tailremote/blob/f35f2523b973c085f096e1505306072e11428e99/tailrtc/src/tailrtc_media.c#L325-L365)
2. **受管信令单独适配。** 只经原 mTLS 控制连接处理 V1 offer、answer、按序候选消息和 READY/ACTIVE。TailRTC 当前从 offer SDP 读候选并把自己的候选写进 answer，而且 DTLS 完成就可发布 `connected`。需要拆出初始候选登记和开始媒体的时点。在 V1 的双方候选结束、路径验证、DTLS 指纹匹配及 `MEDIA_ACTIVE` 交给原控制流之后才启动合成实验的帧源或引入任何待发画面。拒绝额外媒体段（含 inactive）、音频、上行媒体、SCTP 和数据通道。禁用旧 HTTP `Session` 的唤醒、输入、音频与数据通道接线，以专用受管 Host 对象承接传输。 [V1 媒体约束](../../outputs/remote-authorization-phase-1a/REMOTE_AUTH_PROTOCOL.md#mvp-media-wire) · [offer 候选:521–550](https://github.com/LewisOrton/tailremote/blob/f35f2523b973c085f096e1505306072e11428e99/tailrtc/src/tailrtc.c#L521-L550) · [answer 候选:208–232](https://github.com/LewisOrton/tailremote/blob/f35f2523b973c085f096e1505306072e11428e99/tailrtc/src/sdp_answer.c#L208-L232) · [旧媒体启动:323–341](https://github.com/LewisOrton/tailremote/blob/f35f2523b973c085f096e1505306072e11428e99/windows/host/rtc/Session.cpp#L323-L341) · [原连接就绪:315–342](https://github.com/LewisOrton/tailremote/blob/f35f2523b973c085f096e1505306072e11428e99/tailrtc/src/tailrtc_transport.c#L315-L342) · [旧 HTTP 点亮显示:127–130](https://github.com/LewisOrton/tailremote/blob/f35f2523b973c085f096e1505306072e11428e99/windows/host/HostSessionRoutes.cpp#L127-L130)
3. **出口收拢。** 库内只有一个受管媒体 UDP 提交函数直接访问 socket。普通视频、RTX 和授权内必要的 SRTCP 都在这里逐包执行同一门禁。初始 ICE/DTLS 控制包在同一同步域按协商状态、候选白名单和当前期限单独分类准入。ACTIVE 阶段只允许锁定路径所需的协议流量。R 起关闭该媒体实例的整个 UDP 出口，撤销确认仍经独立控制流。受管实例既不创建音频/SCTP，出口也拒绝这些或未知类别，DTLS backend 的重试和回调同样受控。Windows server-only 和可选 backend 分别核对入口覆盖，禁用的构建形态不得被分发到受管入口。 [实际出口清单](TAILRTC_MEDIA_SEND_PATH.md#network-edges) · [后端 BIO 回调:132–143](https://github.com/LewisOrton/tailremote/blob/f35f2523b973c085f096e1505306072e11428e99/tailrtc/src/dtls.c#L132-L143) · [可选 BIO:95–108](https://github.com/LewisOrton/tailremote/blob/f35f2523b973c085f096e1505306072e11428e99/tailrtc/src/dtls_openssl.c#L95-L108)
4. **R 与每一次 C 排序。** 可观察的失效或撤销请求优先阻止新发送者入场。R 在短临界区内将授权置为 `REVOKING`，关闭队列入口并作废当前代次。发送方在同一域复核权威对象、`ACTIVE`、VIEW、批准类别、路径、期限和代次，并在持有门禁时立即进入一次经验证的非阻塞 `sendto`。调用入口计作 C，成功、背压与异常另记。临界区内禁止外部回调、线程 join、网络等待或一次批量预授权。C 的返回若需重试，下次必须重新过门禁。一旦 R 生效，该媒体代次永久失效。 [R/C 严格语义](../../outputs/remote-authorization-phase-1a/REMOTE_AUTH_PROTOCOL.md#mvp-revocation) · [现有重试:636–680](https://github.com/LewisOrton/tailremote/blob/f35f2523b973c085f096e1505306072e11428e99/tailrtc/src/tailrtc_media.c#L636-L680)
5. **两段清理。** R 逻辑隔离尚未编码或完成编码的输出、slab、已保护槽、I/O 临时包、接收反馈、RTX 历史和任何 DTLS 待发。受管版应在普通包成功提交后才将其历史发布为可重传，保持历史项目与代次匹配。现版建立历史早于 C。门禁外停止采集和编码，由各自拥有者清可访问的缓冲，清理状态与栅栏状态分别报告。禁止因回调、NACK、重连或 socket 句柄重用重新激活旧对象。关闭时先让 R 生效，再销毁传输。安全时序不依赖析构完成。 [上游编码器停机:124–169](https://github.com/LewisOrton/tailremote/blob/f35f2523b973c085f096e1505306072e11428e99/windows/host/media/Encoder.cpp#L124-L169) · [历史和已保护槽:561–578](https://github.com/LewisOrton/tailremote/blob/f35f2523b973c085f096e1505306072e11428e99/tailrtc/src/tailrtc_internal.h#L561-L578) · [原历史发布顺序:596–638](https://github.com/LewisOrton/tailremote/blob/f35f2523b973c085f096e1505306072e11428e99/tailrtc/src/tailrtc_media.c#L596-L638) · [DTLS 待发:760–822](https://github.com/LewisOrton/tailremote/blob/f35f2523b973c085f096e1505306072e11428e99/tailrtc/src/dtls.c#L760-L822) · [MVP 清理和确认](../../outputs/remote-authorization-phase-1a/REMOTE_AUTH_PROTOCOL.md#mvp-revocation)

```mermaid
sequenceDiagram
    participant H as Host 控制与授权
    participant P as I/O 普通或 RTX 路径
    participant G as 同一授权同步域
    participant OS as Winsock
    alt R 先于发送候选
        H->>G: R 作废该代次和待发送引用
        P->>G: 尝试提交当前包
        G-->>P: 拒绝，无系统调用
    else C 先于 R
        P->>G: 逐包复核并持有门禁
        G->>OS: C 调用一次非阻塞 sendto
        OS-->>G: 返回
        G-->>P: 释放门禁
        H->>G: R 作废该代次
        P->>G: 后续包或重试
        G-->>P: 拒绝，无系统调用
    end
```

**保证与计时上限。** 若 R 已线性化，之后的 C 对同一媒体代次必须为零。C 已先交给系统时，OS 缓冲、网卡、网络和接收端可能延后交付，Broker 应独立停止本地显示并清未显示缓冲。通常的用户态互斥能给离散事件排序，线程在最后核验与 Winsock 入口之间仍可被调度挂起。硬截止、休眠、失联与平台状态失信后的保证须单独验证。现有源码无证据可证明通用 Windows 调度下的严格墙钟截止，也无证据可撤回 OS 已接纳数据。若编译配置、socket 模式、最终入口或时钟条件无法证明，受管媒体保持关闭。 [协议对调度及硬截止的约束](../../outputs/remote-authorization-phase-1a/REMOTE_AUTH_PROTOCOL.md#mvp-revocation) · [Winsock 交付说明](https://learn.microsoft.com/en-us/windows/win32/api/winsock2/nf-winsock2-sendto#remarks)

<a id="gate-verification"></a>

## 4. 后续验证设计

下表为验收设计，本阶段没有运行 TailRTC、采集桌面或发送媒体。已知上游用例可作为夹具参考，历史迁移用例描述旧行为。改造时保留独立的受管测试预期。 [上游测试目标](https://github.com/LewisOrton/tailremote/blob/f35f2523b973c085f096e1505306072e11428e99/tailrtc/CMakeLists.txt#L149-L170) · [上游真实 RTX 用例:189–247](https://github.com/LewisOrton/tailremote/blob/f35f2523b973c085f096e1505306072e11428e99/tailrtc/tests/test_session.c#L189-L247) · [上游迁移用例:573–611](https://github.com/LewisOrton/tailremote/blob/f35f2523b973c085f096e1505306072e11428e99/tailrtc/tests/test_session_dualstack.c#L573-L611)

| 测试设计 | 输入与验收证据 |
| --- | --- |
| 单元：准入、状态、路径 | 用合成授权对象覆盖状态、过期、缺字段、错误真实连接、旧 epoch、旧媒体代次、错误本地接口、证书或 SDP 绑定。拒绝路径在最终发送 sink 的计数为零。覆盖 `FIONBIO` 初始化失败以及提交返回背压、下一次重试。 |
| 单元：队列和缓存 | 分别在编码前、编码后、入 slab 后、生成已保护槽后、历史命中并完成 RTX 组包后触发 R。旧代在实际发送入口零次调用，清理终态不复活。单独核验当前 NACK 栈批次、并发回调、SRTCP SR 和已保留的 retry slot。 |
| 集成：真实库的 R/C | 仅在批准后的合成回环测试使用锁定 Windows 构建。在门禁外用同步屏障排出 C 先行、R 先行、普通和真实 RTX 并发，并运行随机并发压力。验证真实库生成的 RTX，经单元出口计数、最终 Winsock 调用观测与接收包计数交叉核验。已进入 Winsock 并返回失败也计一次调用。R 先行时调用为零。内部 `packets_sent` 仅用于对照。 |
| 集成：全部出口和断连 | 在合成路径检查普通、RTX、SRTCP、已排队 DTLS/STUN、既有媒体上的地址变化、ICE restart、断网、重连、I/O 错误退出、Host crash/restart、到期和 mTLS 活性损失。需阻止旧代发包与恢复，验证以新会话开始才可能生成独立新对象。每个支持的 backend 重做出口核对，确认禁用的音频、上行、SCTP 及旧 Host 服务不可达。 |
| 平台：调度与负载 | 注入最后一次状态读取到 Winsock 入口间的调度暂停、背压、睡眠和计时异常。分开记录 R 生效时点、调用入口和返回、sockets 回收及 OS 已纳入但仍在路上的数据。验证门禁响应上限、硬截止证据和清理完成状态。 |

Phase 1B-R1 的 220 次 Windows 回环共记录 0 次 R 后提交，其中 40 次受控 R 先行均是 0 调用和 0 收包。该证据来自自有 `Socket.Send` 发送器和模拟 RTX。它可复用测试口径。真实 TailRTC 的网络门禁、库内 RTX 竞态和计时上限均未获实测证明。 [R1 独立审计](PHASE_1B_R1_INDEPENDENT_AUDIT.md) · [R/C 历史补测](RC_CONCURRENCY_TEST_REPORT.md)

[媒体发送链路](TAILRTC_MEDIA_SEND_PATH.md) · [技术选型](REMOTE_MEDIA_TRANSPORT_COMPARISON.md) · [阶段裁决](PHASE_1B_R2A_REPORT.md)
