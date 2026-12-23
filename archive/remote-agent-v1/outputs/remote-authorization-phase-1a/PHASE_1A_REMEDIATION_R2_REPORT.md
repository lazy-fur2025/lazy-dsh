# Phase 1A-R2 独立审计整改报告

**建议进入第二轮独立设计审查。** Antigravity 首轮结论为 `PASS WITH CONDITIONS`。本轮完成 B1–B4 的设计与文档整改；B1、B2、B3 的实际安全属性仍缺验收证据，不能标记为已关闭的实施或部署门槛。Phase 1B 以及生产启用仍待项目负责人和独立审计结论。 [独立审计原件](PHASE_1A_INDEPENDENT_AUDIT.md) · [MVP 规范](REMOTE_AGENT_V1_MVP_SPEC.md) · [整改记录](PHASE_1A_REMEDIATION_R2.md)

## 1. B1–B4 逐项裁定

| 项目 | 设计整改结果 | 实施与启用状态 |
| --- | --- | --- |
| B1 · 身份隔离 | **架构缺口已关闭。** 固定独立 APK/UID 与白名单 Binder 唯一查询接口。现有 Node/JS 无法证明主 Agent 实例，正式降级为仅 Broker 原生用户发起。I06 已换成同 UID 限制对照和跨 UID 拒绝。用户会话由 Broker 维持，Engine 进程存活不参与授权或探活。 | **未验证。** 无独立 APK、密钥、真实 Binder 和二次采集的实测。主 Agent 鉴权在本 MVP 不可用。 [B1 证据和契约](PHASE_1A_REMEDIATION_R2.md#b1) · [I06 新口径](REMOTE_PROTOCOL_TEST_PLAN.md#mvp-i06) |
| B2 · 旧入口 | **已明确禁用与失效规则。** 专用 Host 停掉全部旧监听、UDP 媒体和旧会话。启动、持续漂移和重新启用均要求可信隔离证明。无可信证据则拒绝激活，撤销已有 VIEW。 | **未验证。** 没有目标部署、有效策略、代理域可达性或零副作用结果。实际旧入口隔离问题尚未关闭。 [B2 入口盘点及约束](PHASE_1A_REMEDIATION_R2.md#b2) |
| B3 · 媒体与撤销 | **协议已完成。** 线消息含当前授权的信令、媒体代次、双端指纹与只读协商。统一 `R` 在最终网络提交前同时覆盖普通发送、重传和待发送缓存。 | **实现未证明。** TailRTC 公开接口没有给出所需的最终发包门禁和路径冻结保证。VIEW 保持关闭，替代传输也未获选定或验证。 [协议媒体绑定](REMOTE_AUTH_PROTOCOL.md#mvp-media-wire) · [撤销顺序](REMOTE_AUTH_PROTOCOL.md#mvp-revocation) |
| B4 · MVP 规范 | **文档缺口已关闭。** 唯一实施入口只允许 `CONNECT` 或 `CONNECT+VIEW`，冻结能力和 Vision 全部超出范围。历史七项、输入清理、操作序号及用例标明适用状态。 | 文档一致性已核对，运行时拒绝规则仍须按 B4 用例验收。 [MVP 权限](REMOTE_AGENT_V1_MVP_SPEC.md#allowed) · [当前权限矩阵](REMOTE_PERMISSION_MATRIX.md#mvp-permissions) |

## 2. 关键源码证据

| 项目 | 固定版本证据 |
| --- | --- |
| B1 | Manifest `EngineService` 的 `:engine` 是普通同包进程。Kotlin 通过 socket FD 接入引擎，`plugin-device` 将设备调用归到根会话。这些路径不提供可验证的独立 Agent 主体。 [AndroidManifest.xml:196–228](https://github.com/lazy-fur2025/lazy-dsh/blob/8d600a1f2596a315a280a7d9b20cabc716508859/app/src/main/AndroidManifest.xml#L196-L228) · [EngineService.kt:45–90](https://github.com/lazy-fur2025/lazy-dsh/blob/8d600a1f2596a315a280a7d9b20cabc716508859/app/src/main/java/io/github/lazy/dsh/core/engine/EngineService.kt#L45-L90) · [plugin-device/index.js:80–93](https://github.com/lazy-fur2025/lazy-dsh/blob/8d600a1f2596a315a280a7d9b20cabc716508859/js/packages/plugin-device/index.js#L80-L93) |
| B1 · 数据/授权表面 | 无障碍取树和截图，以及 `screen_read`/`screen_capture` 的工具输出，能与模型/助手链路交接。独立 UID 不会自动切断系统级这些路径。 [DshAccessibilityService.kt:74–97](https://github.com/lazy-fur2025/lazy-dsh/blob/8d600a1f2596a315a280a7d9b20cabc716508859/app/src/main/java/io/github/lazy/dsh/service/DshAccessibilityService.kt#L74-L97) · [ScreenTools.kt:365–405](https://github.com/lazy-fur2025/lazy-dsh/blob/8d600a1f2596a315a280a7d9b20cabc716508859/app/src/main/java/io/github/lazy/dsh/core/capability/tools/ScreenTools.kt#L365-L405) · [plugin-device/index.js:95–134](https://github.com/lazy-fur2025/lazy-dsh/blob/8d600a1f2596a315a280a7d9b20cabc716508859/js/packages/plugin-device/index.js#L95-L134) |
| B2 | `/api/offer` 的非测试路径唤醒并经 `SendInput`。Direct 在启动读取旧配置且可重试。旧服务可重新启动交互会话中的 Host。剪贴板和文件走独立 HTTP 路由。 [HostSessionRoutes.cpp:76–110](https://github.com/LewisOrton/tailremote/blob/38c2dde9fd7676e7f7ddf83206569d984089899f/windows/host/HostSessionRoutes.cpp#L76-L110) · [Service.cpp:372–390](https://github.com/LewisOrton/tailremote/blob/38c2dde9fd7676e7f7ddf83206569d984089899f/windows/host/Service.cpp#L372-L390) · [Host.cpp:517–529](https://github.com/LewisOrton/tailremote/blob/38c2dde9fd7676e7f7ddf83206569d984089899f/windows/host/Host.cpp#L517-L529) · [Service.cpp:227–246](https://github.com/LewisOrton/tailremote/blob/38c2dde9fd7676e7f7ddf83206569d984089899f/windows/host/Service.cpp#L227-L246) · [HostSessionRoutes.cpp:414–462](https://github.com/LewisOrton/tailremote/blob/38c2dde9fd7676e7f7ddf83206569d984089899f/windows/host/HostSessionRoutes.cpp#L414-L462) · [HostSessionRoutes.cpp:464–524](https://github.com/LewisOrton/tailremote/blob/38c2dde9fd7676e7f7ddf83206569d984089899f/windows/host/HostSessionRoutes.cpp#L464-L524) |
| B3 | `tailrtc_send_video_frame_ex` 先入队，普通与重传分别调用网络发送。ICE 能独立更新已验证远端地址。只有上层回调和关闭能力不足以据此证明最终发包前授权。 [tailrtc_send.c:81–135](https://github.com/LewisOrton/tailremote/blob/38c2dde9fd7676e7f7ddf83206569d984089899f/tailrtc/src/tailrtc_send.c#L81-L135) · [tailrtc_media.c:616–658](https://github.com/LewisOrton/tailremote/blob/38c2dde9fd7676e7f7ddf83206569d984089899f/tailrtc/src/tailrtc_media.c#L616-L658) · [tailrtc_media.c:265–293](https://github.com/LewisOrton/tailremote/blob/38c2dde9fd7676e7f7ddf83206569d984089899f/tailrtc/src/tailrtc_media.c#L265-L293) · [tailrtc_transport.c:571–620](https://github.com/LewisOrton/tailremote/blob/38c2dde9fd7676e7f7ddf83206569d984089899f/tailrtc/src/tailrtc_transport.c#L571-L620) |
| B4 | 旧媒体 Session 同时注册数据输入回调，HTTP 还有音频、显示等操作。MVP 不允许把旧 Session 或七项能力当作发布清单。 [Session.cpp:60–74](https://github.com/LewisOrton/tailremote/blob/38c2dde9fd7676e7f7ddf83206569d984089899f/windows/host/rtc/Session.cpp#L60-L74) · [HostSessionRoutes.cpp:316–355](https://github.com/LewisOrton/tailremote/blob/38c2dde9fd7676e7f7ddf83206569d984089899f/windows/host/HostSessionRoutes.cpp#L316-L355) |

完整函数、行号和限定在 [整改记录](PHASE_1A_REMEDIATION_R2.md)。使用 Phase 0 固定版本的源码快照，未在运行中的设备或服务上复现。

## 3. 文件与文档一致性

| 文件 | 变更 |
| --- | --- |
| [REMOTE_AGENT_V1_MVP_SPEC.md](REMOTE_AGENT_V1_MVP_SPEC.md) | 新增唯一实施入口，冻结权限、主体、部署默认和启用门槛。 |
| [PHASE_1A_REMEDIATION_R2.md](PHASE_1A_REMEDIATION_R2.md) | 新增逐项证据、决定、仍未实现与证据缺口。 |
| [REMOTE_AUTH_PROTOCOL.md](REMOTE_AUTH_PROTOCOL.md#mvp-wire) | 增加 MVP 规范章节，涵盖消息、媒体绑定、状态、期限及 `R` 与最终提交 `C` 的排序。 |
| [REMOTE_PERMISSION_MATRIX.md](REMOTE_PERMISSION_MATRIX.md#mvp-permissions) | 新增当前权限和来源矩阵，将七项语义及历史操作包明确归档。 |
| [REMOTE_THREAT_MODEL.md](REMOTE_THREAT_MODEL.md#mvp-threats) | 新增 MVP 威胁和控制，保留旧 T 编号。 |
| [REMOTE_PROTOCOL_TEST_PLAN.md](REMOTE_PROTOCOL_TEST_PLAN.md#mvp-tests) | 新增替身、竞态和平台验收设计，正文正式替换旧 I06 口径并保留历史原句。 |
| [PHASE_1A_REMEDIATION_R2_REPORT.md](PHASE_1A_REMEDIATION_R2_REPORT.md) | 本报告。 |

核对项目包括两个合法权限集合、禁止权限的整笔拒绝、原生用户来源、VIEW 的唯一交付边界、媒体事务和历史 `op_seq` 的区别、以及 `R` 的定义与验收。四份基准原文置于历史章节，旧 I06 加失效标识。Antigravity 原件与首次整改保留为独立历史证据。MVP 区域的交叉链接以规范、协议、矩阵、威胁模型和测试计划的新锚点为准。

## 4. 新增测试设计与未解决风险

| 测试设计 | 仍需取得的证据 |
| --- | --- |
| B1-01 至 B1-04，含 I06-A/B/C | 同 UID 是限制对照，独立 UID 是拒绝通过条件。验证包/签名白名单、伪造主身份、重复挑战、Coordinator/Broker 故障、无障碍/悬浮/工具和 Shell 的确认及二次采集路径。现有 Engine 无主 Agent 证明。 |
| B2-01 至 B2-04 | 冷启动、旧服务/规则复现及检查器失效时关闭，证明从浏览器、MCP 和 Agent 域不可达。Windows 实际安装、服务权限、有效防火墙、代理和漂移持续约束尚未确认。 |
| B3-01 至 B3-08 | 编码前后、入队后、普通发送与重传、地址变化、双连接、旧 SDP、Host 重启及断网恢复。需要选定能验证最终门禁的库，并证明所有待发/重传路径清理。6 秒是 Host 正常调度且计时可信条件下的失联设计目标。 |
| B4-01 至 B4-03 | 验证历史七项的 128 个子集、未知/Vision、零模型接收和零冻结执行器，媒体与历史序号职责分立。 |
| A-01 至 A-05 | 验收 TLS 1.3 / Keystore / CNG 实际互通、背压、休眠和计时、证书及配对有效期、双端 UI 和生命周期。候选库、30 天配对上限和控制消息容量均为待审设计决定，当前无平台结果。 |

测试用例全未执行。本轮只核验源码路径/行号、文档互链、历史保留和规格一致性，没有修改生产代码、Manifest、Windows 服务配置、TailRemote 上游或 Harness。未连接真实 Host，未进行远控操作或创建 PR。

**审查建议。** 提交第二轮独立设计审查，请复核用户原生发起的降级边界、专用 Host 的默认关闭策略和实际可落实的最终媒体门禁。Phase 1B、实际连接及生产开放均无批准。
