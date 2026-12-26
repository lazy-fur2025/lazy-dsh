# Remote Agent V1.0 · Phase 1A-R 整改答复

**文档已具备提交独立审查的条件。** 实现、部署和 Phase 1B 仍待负责人批准。 V1.0 MVP 的授权集合冻结为 `{REMOTE_CONNECT}` 或 `{REMOTE_CONNECT, REMOTE_VIEW}`。View 只向受管的 Android 原生界面交付，`REMOTE_AGENT_VISION` 是待选设计。两端保留 Phase 1A 规定的双向 TLS、Host 权威授权表、双端确认、连接绑定和撤销语义。

证据基线为 Phase 0 使用的 Lazy DSH `8d600a1f2596a315a280a7d9b20cabc716508859` 和 TailRemote `38c2dde9fd7676e7f7ddf83206569d984089899f`。本文基于源码静态复核。下文分别标明「现状」「建议」与「待验证」，未把协议草案当成已上线能力。 [Lazy DSH 固定版本](https://github.com/lazy-fur2025/lazy-dsh/tree/8d600a1f2596a315a280a7d9b20cabc716508859) · [TailRemote 固定版本](https://github.com/LewisOrton/tailremote/tree/38c2dde9fd7676e7f7ddf83206569d984089899f)

本文对照本对话中的 Phase 0 审计报告及四份 Phase 1A 基准文档。V1.0 MVP 的范围见 [R03](#mvp-scope)。 [授权协议](REMOTE_AUTH_PROTOCOL.md) · [权限矩阵](REMOTE_PERMISSION_MATRIX.md) · [威胁模型](REMOTE_THREAT_MODEL.md) · [测试计划](REMOTE_PROTOCOL_TEST_PLAN.md)

## R01｜Android Broker 身份隔离

**结论。** 当前普通 `:engine` 进程与 DSH App 使用同一应用 UID。另开进程、设为不导出、把 alias 藏在某个类里，都不能把该 UID 内的密钥使用权隔开。若 Broker 与 Engine 同 UID，且当前 OS、SELinux 和密钥使用条件允许，Engine 内执行的代码可以请求使用该密钥，即使得不到私钥原始字节。现有 Engine 不能直接成为受管 Broker 的可信授权调用方。

### 设计依据

| 边界 | 固定版本中的现状 |
| --- | --- |
| 进程、UID 与权限 | Manifest 将 `EngineService` 配到同包的 `:engine`，`exported=false`，没有 `isolatedProcess=true`。普通子进程使用同一应用 UID 和已授予的应用权限，例如 `INTERNET`。App 的无障碍服务另有系统绑定条件，其能力仍可经 DSH 的桥接使用。引擎配置以 App 审批约束工具，未建立独立的 Android OS 沙箱。 [AndroidManifest.xml:5–21](https://github.com/lazy-fur2025/lazy-dsh/blob/8d600a1f2596a315a280a7d9b20cabc716508859/app/src/main/AndroidManifest.xml#L5-L21) · [AndroidManifest.xml:196–228](https://github.com/lazy-fur2025/lazy-dsh/blob/8d600a1f2596a315a280a7d9b20cabc716508859/app/src/main/AndroidManifest.xml#L196-L228) · [cordis.patch.yml:18–38](https://github.com/lazy-fur2025/lazy-dsh/blob/8d600a1f2596a315a280a7d9b20cabc716508859/js/packages/bundle-android/cordis.patch.yml#L18-L38) · [Android 应用沙箱](https://source.android.com/docs/security/app-sandbox) |
| 启动 IPC 与能力桥 | `IEngineService.start()` 返回 SDK 管道和 capability socket 的文件描述符。`EngineService` 创建 socketpair，把 FD 交给同进程 Node；`EngineManager` 将对端绑定到 `SessionStore` 和 `CapabilityHub`。桥接可以表明消息来自引擎边界，不能表明每条消息来自实际主 Agent。`viaEngine` 只是 Kotlin 桥接路径标记。 [IEngineService.aidl:3–10](https://github.com/lazy-fur2025/lazy-dsh/blob/8d600a1f2596a315a280a7d9b20cabc716508859/app/src/main/aidl/io/github/lazy/dsh/core/engine/IEngineService.aidl#L3-L10) · [EngineService.kt:45–90](https://github.com/lazy-fur2025/lazy-dsh/blob/8d600a1f2596a315a280a7d9b20cabc716508859/app/src/main/java/io/github/lazy/dsh/core/engine/EngineService.kt#L45-L90) · [EngineManager.kt:262–282](https://github.com/lazy-fur2025/lazy-dsh/blob/8d600a1f2596a315a280a7d9b20cabc716508859/app/src/main/java/io/github/lazy/dsh/core/engine/EngineManager.kt#L262-L282) · [CapabilityHub.kt:151–219](https://github.com/lazy-fur2025/lazy-dsh/blob/8d600a1f2596a315a280a7d9b20cabc716508859/app/src/main/java/io/github/lazy/dsh/core/capability/CapabilityHub.kt#L151-L219) |
| Agent 身份与 App 审批 | `plugin-device` 对子 Agent 解析根会话，并向桥接送该根 `sessionId`。现有 `androidBridge` 还提供通用请求函数。`SessionStore.approve()` 的审批归根会话，`Full` 自动同意多数工具。它们均无法提供同一引擎进程内单个 Agent 的 OS 级身份，也不能作为独立 Remote 授权。 [plugin-device/index.js:80–93](https://github.com/lazy-fur2025/lazy-dsh/blob/8d600a1f2596a315a280a7d9b20cabc716508859/js/packages/plugin-device/index.js#L80-L93) · [plugin-device/index.js:169–201](https://github.com/lazy-fur2025/lazy-dsh/blob/8d600a1f2596a315a280a7d9b20cabc716508859/js/packages/plugin-device/index.js#L169-L201) · [SessionStore.kt:641–674](https://github.com/lazy-fur2025/lazy-dsh/blob/8d600a1f2596a315a280a7d9b20cabc716508859/app/src/main/java/io/github/lazy/dsh/core/session/SessionStore.kt#L641-L674) |
| Keystore 边界 | 常规应用密钥按调用 UID 和 alias 寻址。硬件支持、不可导出、用途和用户验证策略可以约束密钥使用，但不会按进程名、JS 插件、Harness Agent 或对话隔离。用户验证条件可能在具体时刻拒绝操作，不能证明同 UID 的 Engine 永远不能调用。Broker 的部署不得向 Engine 显式授予跨 UID 密钥使用权或交付可代理密钥操作的服务。 [AOSP Keystore 访问控制](https://source.android.com/docs/security/features/keystore#access-control) · [Android Keystore 防提取与授权](https://developer.android.com/privacy-and-security/keystore#SecurityFeatures) |

### 实现建议

1. **首选独立安装的 Broker 组件。** Broker APK 使用自己的应用 UID，不声明共享 UID。其原生授权界面、证书、Keystore 客户端私钥、mTLS 连接、配对表、媒体解码和展示归 Broker 管理。只申请所需网络权限，不带 Shell、Shizuku、无障碍控制、通用文件访问或 MCP。既有 Engine 及其子进程不接收 Broker 私钥、认证连接、可用句柄、原始帧或退出后可复用的授权。不要将任何这些数据放入 `EngineManager.environment()`、共享 DSH 路径或 SDK 工具结果。 [EngineManager.kt:449–467](https://github.com/lazy-fur2025/lazy-dsh/blob/8d600a1f2596a315a280a7d9b20cabc716508859/app/src/main/java/io/github/lazy/dsh/core/engine/EngineManager.kt#L449-L467)
2. **MVP 的申请由原生界面发起。** 用户通过受管前台界面启动绑定主会话的 VIEW，不注册供 Engine、Automation 或通用 MCP 调用的授权/观看工具。若需要传入会话关联，普通 DSH 发送的标识仅用于定位显示，由可信会话协调器独立核对前台上下文、根会话、实际主 Agent 实例、运行代次及调用来源。可信协调器应位于 Broker 或另一个 Engine 无权模拟的安全主体。建议由其分配专用任务，使用受管生命周期适配器登记实际主 Agent ID。引擎发来的 `sessionId`、`agentId`、scope、Intent extras 或「用户已同意」字段不能单独作为依据。现有桥接无法提供这种证明时，保持功能关闭。
3. **IPC 必须窄且来源可证。** Broker 的签名、配对、审批和媒体表面默认不对外。确需跨 APK 的生命周期 IPC 时，仅向明确受信任的协调器开放必要方法。必要时加签名级权限，再在 Binder 入口校验实际调用 UID、Android 用户及允许包的签名归属，并将后续异步处理绑定到已验过的连接及运行代次。签名相同的应用也不自动入信任名单。PID、包名参数及 `getCallingUid()` 在异步回调中的默认自身 UID 不能代替入口校验。Broker 不提供「代签任意数据」「代发任意网络请求」或内容转发 API。 [Android Binder 调用身份](https://developer.android.com/reference/android/os/Binder#getCallingUid()) · [Android 签名权限](https://developer.android.com/guide/topics/manifest/permission-element#plevel)
   原生确认只在可验证的用户前台界面收集。启用系统支持的防遮挡措施，并要求受管运行期间有效隔离 DSH 的无障碍、自动化输入、Shell、Shizuku 等能操作确认 UI 的通路。若无法证实确认来源，保持关闭。防遮挡只解决部分界面覆盖风险。 [Android 确认界面防遮挡](https://developer.android.com/privacy-and-security/risks/tapjacking)
4. **对照路线。** 可以让 Broker 留在可信 App 主体内，另将整个不受信任执行环境放入独立 UID。`isolatedProcess` 没有 App 自身权限，现有 Engine 依赖私有目录、启动资源和网络，不能只改 manifest 就假定可用。若采用这一方向，须验证其完整替换栈及子进程/代理约束。单独开 `:broker` 进程仍同 UID，不能满足本项。 [Android 隔离服务](https://developer.android.com/guide/topics/manifest/service-element#isolated)
5. 主 Agent 退出或重建、切换会话、配对撤销、锁屏、失去已验证的前台上下文或可信 IPC 消失时，Broker 关闭显示和数据出口并发出撤销。独立 Activity 切换若无法证明 Phase 1A 的前台及会话条件仍满足，应关闭或拒绝激活。Broker 死亡、失联和时钟异常按原 Host 截止机制处理。

**风险与保证边界。** 不同 UID 可以隔离凭据和缓冲，不能令同一 Engine 里的任意脚本成为可证明的主 Agent。正常 Binder 验证也无法为 Node 子调用提供内在身份，须约束专用执行链。已控制 Android OS、Broker、系统级捕获或受信任协调器的场景不在保证内。现有 DSH 无障碍权限可能读到其他 App 的界面，媒体隔离还需通过 R04。硬件级别、跨 APK 用户体验、生命周期证据与 Android 版本兼容性均未实测。

**验证方法。**

| 编号 | 方法与通过条件 |
| --- | --- |
| R01-V1 | 在未来获批的 Android 测试环境，以不同 UID、同签名但未允许 UID、一般 `:engine` 同 UID 进程分别验证假密钥与假 IPC。观测调用 UID、权限和可用性。硬件不可导出与密钥调用是两项独立断言。独立 UID 的 Engine 不能使用真实部署方案下的测试 Broker alias、会话引用和数据通道。 |
| R01-V2 | 以假的根会话、子 Agent、Automation、通用 MCP 和普通插件验证入口。伪造根 ID、来源或同意声明、新旧运行代次混用都不能创建或续用授权。覆盖受遮挡确认及具有本地 UI 操作权限的来源。合法用户在可信 UI 中为已验明的活动实例发起申请。 |
| R01-V3 | 模拟 Coordinator/Engine/Broker 死亡、切后台或切换会话，检查待审批作废、停止发请求、清空画面与活性停止。跨 APK 前后台边界不明确时结果必须拒绝。 |

## R02｜旧 TailRemote 入口隔离

**结论。** 假如 Agent 或它可调用的代理能触达同一目标的旧 TailRemote 服务并满足其普通连接条件，独立的 DSH Remote Guard 即使正确执行，也不是这些旧入口的拦截点。源码已确认这两条信任链分立，尚未验证任何实际部署可被绕过。V1.0 必须用 Windows 侧入口与权限主体隔离解决，不能依赖模型守约、客户端隐藏按钮或 HTTP 前置层单独挡住输入。

### 设计依据

| 现有入口 | 固定版本中的实际行为 |
| --- | --- |
| Tailnet / Direct HTTP | Tailnet 入口有 Host、本地/代理来源、已知 tailnet peer、同源和 body 检查。Direct 入口另用口令/会话 Cookie 和同源策略，上游文档说明 Direct Web 与信令是明文 HTTP。两个模式都没有将远程身份分类为「人」或「Agent」，也不认 V1 `RemoteAuthorization`。 [HostAuth.cpp:248–278](https://github.com/LewisOrton/tailremote/blob/38c2dde9fd7676e7f7ddf83206569d984089899f/windows/host/HostAuth.cpp#L248-L278) · [HostAuth.cpp:376–420](https://github.com/LewisOrton/tailremote/blob/38c2dde9fd7676e7f7ddf83206569d984089899f/windows/host/HostAuth.cpp#L376-L420) · [Host.cpp:238–252](https://github.com/LewisOrton/tailremote/blob/38c2dde9fd7676e7f7ddf83206569d984089899f/windows/host/Host.cpp#L238-L252) · [SECURITY.md:5–10](https://github.com/LewisOrton/tailremote/blob/38c2dde9fd7676e7f7ddf83206569d984089899f/SECURITY.md#L5-L10) |
| HTTP 信令与既有副作用 | `/api/offer` 走旧 HTTP 信任链创建通用 `Session`。在非测试路径，它还调用 `wakeDisplay()`，其中包括一次鼠标输入调用。独立的 `/api/control-state` POST 能结束匹配的旧会话，显示切换、虚拟显示管理及经 Tailnet 的网络唤醒也有各自路由。将旧 offer 代理给 VIEW 并不满足「无输入与无附加副作用」。 [HostSessionRoutes.cpp:76–110](https://github.com/LewisOrton/tailremote/blob/38c2dde9fd7676e7f7ddf83206569d984089899f/windows/host/HostSessionRoutes.cpp#L76-L110) · [HostSessionRoutes.cpp:145–186](https://github.com/LewisOrton/tailremote/blob/38c2dde9fd7676e7f7ddf83206569d984089899f/windows/host/HostSessionRoutes.cpp#L145-L186) · [Service.cpp:372–390](https://github.com/LewisOrton/tailremote/blob/38c2dde9fd7676e7f7ddf83206569d984089899f/windows/host/Service.cpp#L372-L390) · [HostSessionRoutes.cpp:316–355](https://github.com/LewisOrton/tailremote/blob/38c2dde9fd7676e7f7ddf83206569d984089899f/windows/host/HostSessionRoutes.cpp#L316-L355) · [HostRoutes.cpp:615–645](https://github.com/LewisOrton/tailremote/blob/38c2dde9fd7676e7f7ddf83206569d984089899f/windows/host/HostRoutes.cpp#L615-L645) · [HostRoutes.cpp:356–420](https://github.com/LewisOrton/tailremote/blob/38c2dde9fd7676e7f7ddf83206569d984089899f/windows/host/HostRoutes.cpp#L356-L420) |
| WebRTC 输入与 SAS | 网页建立 `input` 和 `mouse` 数据通道。Host 在 `Session` 回调接受输入，进入 `Input` 后由 `SendInput` 提交，SAS 另走本地服务事件。关闭检查、速率限制或 Windows 服务是否存在，都不能证明一个已建立会话具备控制许可。 [web/session.js:312–320](https://github.com/LewisOrton/tailremote/blob/38c2dde9fd7676e7f7ddf83206569d984089899f/web/session.js#L312-L320) · [Session.cpp:149–199](https://github.com/LewisOrton/tailremote/blob/38c2dde9fd7676e7f7ddf83206569d984089899f/windows/host/rtc/Session.cpp#L149-L199) · [Input.cpp:135–149](https://github.com/LewisOrton/tailremote/blob/38c2dde9fd7676e7f7ddf83206569d984089899f/windows/host/rtc/Input.cpp#L135-L149) · [Service.cpp:254–264](https://github.com/LewisOrton/tailremote/blob/38c2dde9fd7676e7f7ddf83206569d984089899f/windows/host/Service.cpp#L254-L264) · [Service.cpp:198–205](https://github.com/LewisOrton/tailremote/blob/38c2dde9fd7676e7f7ddf83206569d984089899f/windows/host/Service.cpp#L198-L205) |
| 剪贴板、文件和组合输入 | 读写剪贴板及文件上传、下载均是独立旧 HTTP 路由。剪贴板文件流程还能进入 `pasteAtDropPoint()`，后者也调用输入 API。不能只给 WebRTC 数据通道装门禁。 [HostSessionRoutes.cpp:414–462](https://github.com/LewisOrton/tailremote/blob/38c2dde9fd7676e7f7ddf83206569d984089899f/windows/host/HostSessionRoutes.cpp#L414-L462) · [HostSessionRoutes.cpp:464–524](https://github.com/LewisOrton/tailremote/blob/38c2dde9fd7676e7f7ddf83206569d984089899f/windows/host/HostSessionRoutes.cpp#L464-L524) · [HostSessionRoutes.cpp:546–566](https://github.com/LewisOrton/tailremote/blob/38c2dde9fd7676e7f7ddf83206569d984089899f/windows/host/HostSessionRoutes.cpp#L546-L566) · [DropTargetProbe.cpp:238–276](https://github.com/LewisOrton/tailremote/blob/38c2dde9fd7676e7f7ddf83206569d984089899f/windows/host/transfer/DropTargetProbe.cpp#L238-L276) |
| DSH 可到达面 | 浏览器工具可以打开网页或读取 HTTP 内容，普通扩展支持外部 HTTP / stdio MCP。后台规则既可直接走 capability，也可启动引擎。是否能完成旧连接仍取决于可达性、认证与实际客户端能力。`Full`、工具导航限制及 MCP 的「调用前询问」都不能代替 Host 身份隔离。 [BrowserTools.kt:87–130](https://github.com/lazy-fur2025/lazy-dsh/blob/8d600a1f2596a315a280a7d9b20cabc716508859/app/src/main/java/io/github/lazy/dsh/core/capability/tools/BrowserTools.kt#L87-L130) · [mcp.js:161–186](https://github.com/lazy-fur2025/lazy-dsh/blob/8d600a1f2596a315a280a7d9b20cabc716508859/js/packages/plugin-extensions/mcp.js#L161-L186) · [TriggerHub.kt:192–217](https://github.com/lazy-fur2025/lazy-dsh/blob/8d600a1f2596a315a280a7d9b20cabc716508859/app/src/main/java/io/github/lazy/dsh/core/trigger/TriggerHub.kt#L192-L217) · [plugin-guard/index.js:437–469](https://github.com/lazy-fur2025/lazy-dsh/blob/8d600a1f2596a315a280a7d9b20cabc716508859/js/packages/plugin-guard/index.js#L437-L469) |

### 实现建议

1. **受管 Agent 入口独立。** 使用不同的 Windows 服务/进程身份、专用监听和端到端 mTLS，关联独立配对与状态表。只注册所需的授权消息、会话最小状态和视频专用信令。视频由受限采集端读取已确认桌面和显示器，没有通往旧 `registerCommonRoutes`、远程解锁服务、输入、剪贴板、文件、显示管理或通用代理的调用能力。本地确认 UI 和捕获工作进程建议在已批准的交互用户会话运行，采用常规用户权限。授权服务不从 Session 0 直接接管交互桌面。捕获工作进程只通过本地、按会话和服务身份受 ACL 约束的窄 IPC 提供已批准输出。捕获 API 的访问被拒绝或进程会话不符时停止。只使用当前可读的普通桌面，锁屏、需要唤醒或源失效时暂停释放画面并终止相应授权，不回退到别的屏幕。 [Windows 服务访问控制](https://learn.microsoft.com/en-us/windows/win32/services/service-security-and-access-rights) · [Windows 命名管道访问控制](https://learn.microsoft.com/en-us/windows/win32/ipc/named-pipe-security-and-access-rights) · [Windows 服务与交互会话](https://learn.microsoft.com/en-us/windows/win32/services/interactive-services) · [Desktop Duplication 权限](https://learn.microsoft.com/en-us/windows/win32/api/dxgi1_2/nf-dxgi1_2-idxgioutput1-duplicateoutput)
2. **优先对 MVP 专用 Windows 目标停用旧入口。** 受管部署审核服务并确认旧 Direct listener、Tailnet Serve 暴露、旧 UDP 媒体和可复用的已存在旧会话无法从 Agent 域使用。检测到漂移或无法确认时，不激活受管 VIEW。执行配置变更需后续另批。
3. **需要人工远控时做双域部署。** 旧入站只准独立、明确登记的人工接入域。Agent Broker、普通 DSH、Agent 能调用的 MCP/代理以及共享手机浏览环境均不能借人工网络身份或旧凭据访问旧入口。Windows 防火墙的 listener/程序限定和 Tailnet/VPN 同等明确的身份规则应共同验证。不同端口只是路由划分。同一手机的浏览器和 Agent 若共享同一网络身份，Host 的 IP 或 Tailnet ACL 不会自动区分它们。此时须把人工端移到独立身份或独立目标，无法做到则该目标停用旧入口。［人工远控］使用其独立的人工信任域，［受管 Agent］只使用 V1 认证。两边都不复用对方的 Cookie、会话 ID、证书或媒体对象。 [Windows 防火墙规则](https://learn.microsoft.com/en-us/windows/security/operating-system-security/network-security/windows-firewall/rules) · [Tailnet 策略语法](https://tailscale.com/docs/reference/syntax/policy-file)
4. **不把旧端口当作备用。** 即使独立代理能过滤 HTTP，请求若仍落到旧 offer 或可控制的 RTC 对象，旧执行路径仍存在。若保留 TailRemote 媒体组件，后续必须在经批准的实现中证明受管对象不会注册输入/SAS 回调，不共享旧控制状态，也不会在 offer 或捕获切换时唤醒或注入输入。接入方式可选独立服务，或后续经批准在自有分支构建专用 Host 接入层。现有旧 Host 无法直接充当受管入口，是否向上游合入由之后的评审决定。

**风险与保证边界。** 未验证 Windows 当前服务模式、旧端口和策略。外部代理可能处于人工可达域，不代表其一定不可达，需逐项盘点。Agent 若已经拥有另一套远程控制能力或同一 Windows 的管理权限，该能力不由 V1 协议约束。低权限普通用户账户也不能单独证明进程无法向同完整性级别的桌面应用注入。当前设计依靠独立实现、无输入分派、旧控制通路不可达及最小权限共同约束。若要声称能抵御受信任捕获进程已被任意代码完全控制，还需单独建立 OS 隔离证明。网络隔离是部署前提，不能由一次静态审计替代。 [Windows SendInput 完整性限制](https://learn.microsoft.com/en-us/windows/win32/api/winuser/nf-winuser-sendinput)

**验证方法。**

| 编号 | 方法与通过条件 |
| --- | --- |
| R02-V1 | 未来用路由表与假旧 Host 覆盖两监听及所有角色组合。合法受管会话只能进入 V1，通用 MCP、Shell/浏览器、错误身份、未知路由均不能获得普通 session、旧 SDP 或会话状态。分别核查 TCP 信令与 UDP 媒体路径。 |
| R02-V2 | 用替身记录 `SendInput`、SAS、`wakeDisplay`、剪贴板、文件和显示后端调用。一次成功的 VIEW 加上所有禁用路径的负例，相关 sink 计数均为 0。尤其校验控制状态切换和剪贴板与粘贴的组合。 |
| R02-V3 | 对将来获准的隔离部署验证人工端可达、受管端隔离、代理无旁路、既存会话已处理。测试停用条件及配置漂移后拒绝。没有证明同源/同网身份可区分时，不允许两域共存。 |

<a id="mvp-scope"></a>

## R03｜V1.0 功能冻结

**结论。** 用户已决定冻结范围。仅允许 `REMOTE_CONNECT` 和 `REMOTE_VIEW`。其它五个能力在 MVP 上不得发布、授予、注册或分派。原 Phase 1A 枚举及说明继续作为历史协议设计，不能当作 MVP 交付清单。

### 设计依据与规则

| 权限或能力 | MVP 处理 |
| --- | --- |
| `REMOTE_CONNECT` | 双端确认后只建立一条已配对的受管会话，提供自身必要状态、活性与停止。mTLS 建连本身仍不获得该权限。 |
| `REMOTE_VIEW` | 必须同时持有 `REMOTE_CONNECT`。只向 Android 受管界面交付经双端确认的一块当前屏幕的画面和最小渲染信息。Windows 用户本地选择首屏属于确认范围，授权后的远程切换不属于 VIEW。 |
| `REMOTE_MOUSE` / `REMOTE_KEYBOARD` | 拒绝。包含全部鼠标、滚轮、键盘和文本注入、组合事件、SAS、锁屏控制与唤醒时的输入。 |
| `REMOTE_CLIPBOARD` / `REMOTE_FILE` | 拒绝。包含只读取剪贴板、上传、下载、文件列表、拖放、剪贴板文件与辅助粘贴。 |
| `REMOTE_DISPLAY` | 拒绝。包含会话内换屏、枚举未批准目标、改显示模式及创建或删除虚拟显示。目标变化须重新申请。 |
| 其他能力，包括 Vision 候选、音频和旧 Host 管理路由 | 不在此 profile 的允许集合内。 |

原栈 `Session` 同时注册媒体与数据通道回调，Windows 旧会话另有管理路由。Android `ReadOnly`、`Ask`、`Full` 仍是既有审批规则，不改变上述名单。 [Session.cpp:60–74](https://github.com/LewisOrton/tailremote/blob/38c2dde9fd7676e7f7ddf83206569d984089899f/windows/host/rtc/Session.cpp#L60-L74) · [HostSessionRoutes.cpp:564–572](https://github.com/LewisOrton/tailremote/blob/38c2dde9fd7676e7f7ddf83206569d984089899f/windows/host/HostSessionRoutes.cpp#L564-L572) · [SessionStore.kt:641–674](https://github.com/lazy-fur2025/lazy-dsh/blob/8d600a1f2596a315a280a7d9b20cabc716508859/app/src/main/java/io/github/lazy/dsh/core/session/SessionStore.kt#L641-L674)

### 实现建议

- Android 只展示 CONNECT/VIEW，Host 的受管 profile 再单独强制。申请只有 `{REMOTE_CONNECT}` 或 `{REMOTE_CONNECT, REMOTE_VIEW}` 两种合法非空集合。仅 VIEW、混合任何冻结项或未知权限都拒绝整笔申请。不允许先接受非法集合再悄悄剔除。通过 profile 校验后，Host 按原合同可对合法申请缩小有效范围，最后仍须满足权限依赖并经 Android 核对。
- 对冻结能力**不提前编写或接通执行器、工具、路由、媒体数据通道、插件绑定或可将其启用的配置**。保持 Host 可执行名单为封闭集合，默认拒绝未知动作。MVP 终止时要停止采集、丢弃待发送画面和释放连接，不引入真实输入队列或输入清理执行器。
- 预检、签发、激活和 Host 最终画面出口执行同一 profile。使用固定桌面和显示目标。资源不在范围或目标丢失即停止，无「默认主屏」回退。

**风险。** 旧协议文档含未来可表达的能力，自动生成的工具清单或测试若使用整个枚举可能误开放。即使成功获得画面，旧式截图导出、自动音频或回退信令也会扩大接收面。视图的静态冻结必须由 Host 后端实际行为支持。

**验证方法。** R03-V1 枚举七个原始权限的全部 128 个子集，加上未知值、重复字段和 Vision 候选。只有上述两个集合可继续到双端审批。R03-V2 同时在 Android 清单与 Host 路由/后端检查冻结项无法被调用，任何冻结项 sink 调用为 0。R03-V3 证明 CONNECT 无视频，VIEW 在原授权范围输出视频，桌面切换或撤销后两端都不会复用缓存或回退到其他会话。对任意模式、子 Agent、Automation 与普通 MCP 重复覆盖。

## R04｜Agent Vision 独立授权

**结论。** 用户在 Broker 原生查看器里看见 Windows 画面，和模型接收到源画面或衍生内容，是两个授权边界。MVP 只允许前者。拟议的 `REMOTE_AGENT_VISION` 不属于现有线协议七值枚举，在本次整改中不签发、不开放、不注册为工具。后续选项需负责人决定。

### 设计依据

| 数据 | 固定版本中的实际路径 |
| --- | --- |
| TailRemote 视频帧 | Windows `RtcMedia` 读取选定显示源的帧，`Session` 的编码回调交 TailRTC 发送。旧网页在 `ontrack` 把远端视频流设为 `video.srcObject`。这是现有用户观看链路，源码证据没有实现拟议的 Android Broker 或模型授权。 [RtcMedia.cpp:313–350](https://github.com/LewisOrton/tailremote/blob/38c2dde9fd7676e7f7ddf83206569d984089899f/windows/host/rtc/RtcMedia.cpp#L313-L350) · [Session.cpp:202–226](https://github.com/LewisOrton/tailremote/blob/38c2dde9fd7676e7f7ddf83206569d984089899f/windows/host/rtc/Session.cpp#L202-L226) · [web/session.js:526–537](https://github.com/LewisOrton/tailremote/blob/38c2dde9fd7676e7f7ddf83206569d984089899f/web/session.js#L526-L537) |
| DSH 截图到模型 | `screen_capture` 产生 Base64 图像结果。`CapabilityHub` 可保存截图预览并将图像编码成桥接响应。`plugin-device` 对支持图片输入的模型调用 `attachments.saveImage` 并回传结果。模型接受图片只是输入能力，不能证明允许披露受管帧。 [ScreenTools.kt:365–405](https://github.com/lazy-fur2025/lazy-dsh/blob/8d600a1f2596a315a280a7d9b20cabc716508859/app/src/main/java/io/github/lazy/dsh/core/capability/tools/ScreenTools.kt#L365-L405) · [CapabilityHub.kt:274–295](https://github.com/lazy-fur2025/lazy-dsh/blob/8d600a1f2596a315a280a7d9b20cabc716508859/app/src/main/java/io/github/lazy/dsh/core/capability/CapabilityHub.kt#L274-L295) · [CapabilityHub.kt:308–323](https://github.com/lazy-fur2025/lazy-dsh/blob/8d600a1f2596a315a280a7d9b20cabc716508859/app/src/main/java/io/github/lazy/dsh/core/capability/CapabilityHub.kt#L308-L323) · [ShotStore.kt:12–26](https://github.com/lazy-fur2025/lazy-dsh/blob/8d600a1f2596a315a280a7d9b20cabc716508859/app/src/main/java/io/github/lazy/dsh/core/capability/ShotStore.kt#L12-L26) · [plugin-device/index.js:95–134](https://github.com/lazy-fur2025/lazy-dsh/blob/8d600a1f2596a315a280a7d9b20cabc716508859/js/packages/plugin-device/index.js#L95-L134) · [plugin-device/index.js:209–217](https://github.com/lazy-fur2025/lazy-dsh/blob/8d600a1f2596a315a280a7d9b20cabc716508859/js/packages/plugin-device/index.js#L209-L217) |
| DSH OCR、界面树和文字到模型 | `screen_read` 会读无障碍树，必要时截图并用本地 ML Kit 识别。识出的文本及位置可以进入工具文本结果。即使未传图，识别出的密码提示、地址和会话文字也会披露屏幕信息。无障碍树、内容描述和摘要也属于此边界。 [ScreenTools.kt:133–169](https://github.com/lazy-fur2025/lazy-dsh/blob/8d600a1f2596a315a280a7d9b20cabc716508859/app/src/main/java/io/github/lazy/dsh/core/capability/tools/ScreenTools.kt#L133-L169) · [ScreenTools.kt:365–405](https://github.com/lazy-fur2025/lazy-dsh/blob/8d600a1f2596a315a280a7d9b20cabc716508859/app/src/main/java/io/github/lazy/dsh/core/capability/tools/ScreenTools.kt#L365-L405) · [ScreenOcr.kt:21–45](https://github.com/lazy-fur2025/lazy-dsh/blob/8d600a1f2596a315a280a7d9b20cabc716508859/app/src/main/java/io/github/lazy/dsh/core/capability/ScreenOcr.kt#L21-L45) · [DshAccessibilityService.kt:74–97](https://github.com/lazy-fur2025/lazy-dsh/blob/8d600a1f2596a315a280a7d9b20cabc716508859/app/src/main/java/io/github/lazy/dsh/service/DshAccessibilityService.kt#L74-L97) · [DshAccessibilityService.kt:199–222](https://github.com/lazy-fur2025/lazy-dsh/blob/8d600a1f2596a315a280a7d9b20cabc716508859/app/src/main/java/io/github/lazy/dsh/service/DshAccessibilityService.kt#L199-L222) |
| 悬浮球、附件与会话 | 悬浮球可以触发屏幕快照。`QuickActivity` 可把屏幕上下文合入提示，或把位图加入附件。`SessionStore` 的正常提示与会话内 steer 也可携带图片。仅隔离查看器的解码缓冲，仍需验证通用采集和附件入口。 [FloatingBallService.kt:532–546](https://github.com/lazy-fur2025/lazy-dsh/blob/8d600a1f2596a315a280a7d9b20cabc716508859/app/src/main/java/io/github/lazy/dsh/service/FloatingBallService.kt#L532-L546) · [QuickActivity.kt:161–168](https://github.com/lazy-fur2025/lazy-dsh/blob/8d600a1f2596a315a280a7d9b20cabc716508859/app/src/main/java/io/github/lazy/dsh/feature/quick/QuickActivity.kt#L161-L168) · [QuickActivity.kt:209–220](https://github.com/lazy-fur2025/lazy-dsh/blob/8d600a1f2596a315a280a7d9b20cabc716508859/app/src/main/java/io/github/lazy/dsh/feature/quick/QuickActivity.kt#L209-L220) · [SessionStore.kt:318–332](https://github.com/lazy-fur2025/lazy-dsh/blob/8d600a1f2596a315a280a7d9b20cabc716508859/app/src/main/java/io/github/lazy/dsh/core/session/SessionStore.kt#L318-L332) · [SessionStore.kt:254–268](https://github.com/lazy-fur2025/lazy-dsh/blob/8d600a1f2596a315a280a7d9b20cabc716508859/app/src/main/java/io/github/lazy/dsh/core/session/SessionStore.kt#L254-L268) |

### 实现建议

1. **MVP 只允许显示链路。** Host 发送受权显示源的受限视频，Broker 在自己 UID 内解码到无导出接口的原生安全 Surface。查看器不提供截图、导出、录屏、复制、保存、分享或 OCR 接口，也不向无障碍树放入从远端画面提取出的文本。帧、图像元数据中可能的内容、OCR、无障碍文本及模型可还原的衍生数据均不得流入 DSH 桥、`ShotStore`、附件、提示、工具结果、会话历史、MCP、日志、遥测或崩溃附件。
2. **评估二次采集通道。** 使用 `FLAG_SECURE`，并在受管部署验收中验证系统截图、投屏/录屏、无障碍、悬浮球、Shell、Shizuku 及其他已启用的特权采集路径。受管查看期间应由应用边界阻断重采集及导出链，并由受管设备策略隔离或停用可绕开应用限制的采集权限。仅隐藏工具或依靠 Engine 自报禁用不足。若设备版本、权限或操作状态无法建立所需保护，受管 VIEW 保持关闭。 [Android 安全窗口及限制](https://developer.android.com/security/fraud-prevention/activities)
3. **未来独立授予。** 如负责人决定开放，建议设计独立的 Vision 授权记录和对应的 `REMOTE_AGENT_VISION` 权限。记录绑定处于 `ACTIVE` 的 CONNECT+VIEW 父授权、当前配对和 Host 代次、实际控制连接、媒体代次、显示目标代次、根会话和主 Agent 实例。原生确认应固定使用用途、数据类型、屏幕区域、最大次数/帧率/字节数、截止时间、接收的模型与提供方、是否离开设备，以及提供方的保存和训练使用政策。子授权截止不得晚于父授权，任何子 Agent、操作模式、插件、MCP、模型看图能力或用户正在观看都不能代替这次确认。用户应在发送前明确看见将共享的范围。更换接收方、目标、用途或采样方式需重新授权，禁用静默回退至其他模型。
4. **在真正的模型发送边界执行。** Broker 隔离的出站网关才可以释放已批准的数据。生成快照、OCR 或摘要前检查，实际模型请求出站前再次核对活跃媒体、范围、接收方、预算和有效期，并与撤销排在同一提交边界。撤销 Vision 时取消未发请求、清缓存和待处理衍生数据，除非父授权也结束，否则用户可以继续观看。断线、父授权结束、离开前台、目标变化及模型更换等立即关闭模型出口。默认不进入提示历史、自动重发、后续轮次或模型切换。发送完成的数据无法靠本地撤销回收。

| 选项 | 拟提供的产品行为 | 安全代价与限制 |
| --- | --- | --- |
| A · 仅用户观看 | 保持 MVP 当前冻结范围，模型不接收任何屏幕内容 | 数据暴露最小，模型无法按屏幕内容给出建议。仍须证明查看器不会被 DSH 的通用采集或上传路径读到。 |
| B · 手动确认单帧 | 用户预览、裁剪并确认一帧，按次发送到明确的模型接收方 | 单次泄露范围较小。用户可能漏掉旁侧敏感信息，图片一旦发到外部提供方即有副本和保留风险。 |
| C · 独立授权的限量采样 | 允许短时、固定区域、有帧数和速率上限的采样 | 可能暴露弹窗、通知和画面变化，更难逐帧预览。并发撤销、排队、限流和提供方侧缓存需额外审查。 |
| D · 本地处理 | 屏幕留在 Broker 隔离域，由本地 OCR 或另行授权的端侧模型分析。任何文本或摘要离开隔离域前再按目标授权 | 减少传出的原始像素。OCR、摘要能保留秘密，不能把它们自动视为脱敏数据。端侧模型读取画面也属于模型访问，仍需 Vision 同意。外部模型接收衍生文本还需确认披露。 |

A 是本阶段的冻结基线。B、C、D 均为未批准的备选设计。**风险。** 可信 OS、设备管理员和授权人对屏幕的物理观察或手动转述，超出协议可控制的范围。受管 UI 的保护效果需在支持的 Android 版本和权限组合上证明。授权也不能保证外部模型删除已发数据，或阻止屏幕内容作为模型输入时造成提示注入。

### 验证方法

| 编号 | 拟验证内容和通过条件 |
| --- | --- |
| R04-V1 | 在模拟视频和模拟无障碍树分别放入唯一的图像标记、可 OCR 文字及节点文本。用户观看可见。正常提示、steer、工具、Quick、附件、MCP、日志、遥测、文件和历史的记录出口均无标记、像素或可还原数据。覆盖受管设备采集限制和不支持保护时自动关闭。 |
| R04-V2 | 若未来批准 Vision，使用假模型提供方验证 VIEW 单独授权仍为零出站，同时覆盖错误显示目标、用途、模型、提供方、子 Agent、越界区域、超额、过期、目标换代、回退及跨轮重发。只批准的接收方在批准次数内收到指定数据。 |
| R04-V3 | 人为停在生成、预览确认、排队、OCR 后、实际出站之前各阶段，再撤销 Vision 或父授权。未提交的转发全部被丢弃。撤销前已提交的数据在记录中可区分，不报告为已回收。 |

## R05｜媒体通道与 mTLS 会话绑定

**结论。** 建议沿用 Phase 1A 的真实 mTLS 连接绑定，在受管 Host 内把 WebRTC 协商、实际 DTLS 对端、选定画面和该连接的活动授权绑定到同一媒体实例。旧 HTTPS 会话 ID、来源 IP、重连后的同一证书或一个 DTLS 指纹都不能单独授权画面。现有 TailRemote 已有媒体传输保护，尚无此项受管授权绑定。

### 设计依据

| 层 | 固定版本中的实际路径 |
| --- | --- |
| 信令与会话记录 | 浏览器创建输入数据通道，给视频设 `recvonly`，把 SDP 发到旧 `/api/offer`，从应答取 `sessionID` 并设远端 SDP。旧 Host 以连接来源地址作为 `owner`，保存 `Active{owner, hostIP, clientId, direct, session}`，会话路由检查 `owner`。`clientId` 用于会话替换等逻辑，不是配对证书、Agent 身份或独立授权。网页存在自动重连。 [web/session.js:312–320](https://github.com/LewisOrton/tailremote/blob/38c2dde9fd7676e7f7ddf83206569d984089899f/web/session.js#L312-L320) · [web/session.js:577–625](https://github.com/LewisOrton/tailremote/blob/38c2dde9fd7676e7f7ddf83206569d984089899f/web/session.js#L577-L625) · [web/session.js:180–209](https://github.com/LewisOrton/tailremote/blob/38c2dde9fd7676e7f7ddf83206569d984089899f/web/session.js#L180-L209) · [HostSessionRoutes.cpp:76–110](https://github.com/LewisOrton/tailremote/blob/38c2dde9fd7676e7f7ddf83206569d984089899f/windows/host/HostSessionRoutes.cpp#L76-L110) · [HostSessionRoutes.cpp:145–186](https://github.com/LewisOrton/tailremote/blob/38c2dde9fd7676e7f7ddf83206569d984089899f/windows/host/HostSessionRoutes.cpp#L145-L186) · [HostSessionRoutes.cpp:231–276](https://github.com/LewisOrton/tailremote/blob/38c2dde9fd7676e7f7ddf83206569d984089899f/windows/host/HostSessionRoutes.cpp#L231-L276) · [HostInternal.h:17–24](https://github.com/LewisOrton/tailremote/blob/38c2dde9fd7676e7f7ddf83206569d984089899f/windows/host/HostInternal.h#L17-L24) |
| SDP、DTLS 与媒体 | TailRTC 解析 SDP 指纹，按 SDP 选择视频、可选音频和 SCTP，创建 DTLS 实例并在 answer 给出本地指纹。在所核对的两个 DTLS 后端代码中，都会对照 SDP 指纹校验对端证书，再交付导出的媒体密钥材料给 SRTP。没有验证实际部署采用的构建选项。 [sdp.c:482–506](https://github.com/LewisOrton/tailremote/blob/38c2dde9fd7676e7f7ddf83206569d984089899f/tailrtc/src/sdp.c#L482-L506) · [tailrtc.c:534–597](https://github.com/LewisOrton/tailremote/blob/38c2dde9fd7676e7f7ddf83206569d984089899f/tailrtc/src/tailrtc.c#L534-L597) · [dtls.c:488–546](https://github.com/LewisOrton/tailremote/blob/38c2dde9fd7676e7f7ddf83206569d984089899f/tailrtc/src/dtls.c#L488-L546) · [dtls_openssl.c:412–470](https://github.com/LewisOrton/tailremote/blob/38c2dde9fd7676e7f7ddf83206569d984089899f/tailrtc/src/dtls_openssl.c#L412-L470) · [tailrtc_transport.c:314–340](https://github.com/LewisOrton/tailremote/blob/38c2dde9fd7676e7f7ddf83206569d984089899f/tailrtc/src/tailrtc_transport.c#L314-L340) |
| 数据通道和路径变化 | SCTP 消息进入通用回调时，没有把流 ID 和 PPID 传给 Host 应用回调，通道名不构成权限边界。`Session::answer` 对部分已填写的 ICE 凭据在重邀时发生变化的情况拒绝。传输实现接受经 ICE 校验的候选提名并设定远端地址。现有检查不足以表达受管连接的授权代次或会话迁移策略。 [tailrtc_transport.c:210–232](https://github.com/LewisOrton/tailremote/blob/38c2dde9fd7676e7f7ddf83206569d984089899f/tailrtc/src/tailrtc_transport.c#L210-L232) · [Session.cpp:314–356](https://github.com/LewisOrton/tailremote/blob/38c2dde9fd7676e7f7ddf83206569d984089899f/windows/host/rtc/Session.cpp#L314-L356) · [tailrtc_transport.c:571–620](https://github.com/LewisOrton/tailremote/blob/38c2dde9fd7676e7f7ddf83206569d984089899f/tailrtc/src/tailrtc_transport.c#L571-L620) |
| 实际发包 | 编码后提交先进入 TailRTC 队列。网络线程再保护和发送媒体，重传有独立出口。旧 `Session::closeSession()` 切会话状态并停止若干资源，不构成与 V1.0 权威授权表统一排序的发包边界。 [tailrtc_send.c:81–135](https://github.com/LewisOrton/tailremote/blob/38c2dde9fd7676e7f7ddf83206569d984089899f/tailrtc/src/tailrtc_send.c#L81-L135) · [tailrtc_media.c:629–659](https://github.com/LewisOrton/tailremote/blob/38c2dde9fd7676e7f7ddf83206569d984089899f/tailrtc/src/tailrtc_media.c#L629-L659) · [tailrtc_media.c:265–293](https://github.com/LewisOrton/tailremote/blob/38c2dde9fd7676e7f7ddf83206569d984089899f/tailrtc/src/tailrtc_media.c#L265-L293) · [Session.cpp:84–121](https://github.com/LewisOrton/tailremote/blob/38c2dde9fd7676e7f7ddf83206569d984089899f/windows/host/rtc/Session.cpp#L84-L121) |

WebRTC 的认证信令保护 SDP 中的媒体端指纹，实际 DTLS 对端须与指纹匹配。控制连接证书表达已配对的安装主体，媒体 DTLS 证书用来证明当前 WebRTC 端点，职责不同。ICE 负责连接和候选选择。DTLS-SRTP 的传输保护不能代替应用的会话、权限、过期和撤销判定。沿用标准实现，不引入自定义签名、媒体密码算法或第二个可转交凭证。 [RFC 8827 §4.3](https://datatracker.ietf.org/doc/html/rfc8827#section-4.3) · [RFC 9429 WebRTC 协商](https://datatracker.ietf.org/doc/html/rfc9429) · [RFC 8445 ICE](https://datatracker.ietf.org/doc/html/rfc8445) · [RFC 5764 DTLS-SRTP](https://datatracker.ietf.org/doc/html/rfc5764) · [RFC 8831 WebRTC 数据通道](https://datatracker.ietf.org/doc/html/rfc8831)

### 实现建议

1. **控制连接。** Broker 与 Windows 受管授权服务直接建立 Phase 1A 定义的 TLS 1.3 mTLS 连接。依据登记的配对证书校验两端，Host 凭实际连接对象、对端证书身份和 Host 内部 `connection_id` 查表。禁用 TLS 会话恢复和 0-RTT。不从转发头、旧 cookie 或请求正文重建 TLS 身份。双端确认后，由 Host 在当前连接的 `ACTIVE` 状态检查 CONNECT+VIEW、桌面和显示目标，再分配媒体资源。 [RFC 8446 §8](https://datatracker.ietf.org/doc/html/rfc8446#section-8)
2. **媒体绑定。** Host 在授权表旁存放只用于当前连接的媒体记录。它关联 `host_id`、`host_epoch`、`pairing_id`、实际 mTLS 连接及其配对证书身份、Host 分配的受管 `host_session_id`、`authorization_id`、根 `session_id` 和主 `agent_id` 的运行代次、桌面和显示目标及目标代次。每次授权只允许一个媒体实例。记录还关联一次性协商事务、媒体代次、双方 SDP 指纹、实际通过 DTLS 校验的对端指纹和生效截止。指纹及验收结果由该媒体对象持有，旧媒体对象不能凭当前连接提交的 ID 更新自己的绑定。`host_session_id` 及媒体代次是 Host 内部标识，不代替基准协议的 `session_id`，也不赋予持有者权限。
3. **端到端信令与数据方向。** 两端为该次协商创建新媒体对象与新 DTLS 身份，不沿用旧 DTLS 或 SRTP 会话。offer、answer 和需要交换的初始 ICE 候选都走原 mTLS 信令连接，与一次性协商事务绑定。Host 校验当前授权引用、基准协议的防重放状态、范围和 SDP，仅接受经约定方向的一条视频。拒绝额外轨道、上行媒体、音频、`m=application`、SCTP 及旧数据通道。Host 返回的 answer 也限定该对象和显示目标。Broker 在渲染前检查 answer 的事务、方向、代次和 DTLS 对端，Host 发送前检查实际媒体对端已绑定。RTCP 只做媒体反馈，不能续期、撤销或改变授权。重复 offer 不建立第二个实例。协商不能完成时停止该授权的画面尝试，重试走新授权。
4. **断线、迁移和重放。** MVP 允许初始 ICE 候选收集和选定。绑定后不允许媒体连接迁移或未经重新批准的更换远端地址、候选对、桌面、DTLS 对端、重新协商或 ICE restart。控制连接或媒体关联真正断开、迁移、恢复或身份失效时关闭本次媒体，并废弃旧授权。即使重连仍是同一个配对证书，也必须使用新控制连接、受管 Host 会话、授权记录和 nonce、媒体对象、DTLS 关联及 SRTP 上下文。原样重放的 SDP 和候选事件仍带旧信令事务。旧队列与回调持有旧媒体对象，均不得挂到新授权。新协商只绑定该连接刚建立的媒体端点，重复提交 SDP 文本本身不能迁移旧的 DTLS 关联。引用另一连接授权 ID 一律拒绝。端口偶然复用时仍使用新的 DTLS 关联及 SRTP 上下文，不把旧报文交到新会话的媒体解码。SRTP 自带的重放保护仍独立启用。Host 若无法在受检发包前识别并拒绝路径变化，独立 WebRTC 保持关闭。由原认证连接承载画面属于备选传输。直接在原控制流发送媒体会与基准 §6 的队列和控制消息隔离要求冲突，须另行评审传输与流量隔离方案。 [RFC 3711 SRTP](https://datatracker.ietf.org/doc/html/rfc3711)
5. **撤销到最后一个媒体出口。** 采集、编码回调和入队携带授权及媒体代次，网络层在每次实际提交前复核活动状态、当前连接、已验证媒体对端、目标代次和两项截止。最终媒体发送及重传与撤销栅栏在同一执行边界排序，网络提交使用有界的非阻塞路径，栅栏生效后不再向网络提交旧帧。停止采集，取消队列、待发包和重传缓存，销毁媒体对象。Broker 同时关闭显示、清待解码帧并拒绝旧回调。遵循基准 2 秒活性挑战、6 秒失联安全目标及既有硬截止。无 Host 确认时仅显示本地停止。应用已经交给系统发出的包、已解码的数据或用户已经看见的内容无法回收。

### 拟议媒体绑定时序

```mermaid
sequenceDiagram
    participant B as Android Broker
    participant H as Windows 授权服务
    participant M as 本授权的 Host 媒体实例
    B->>H: 已配对证书，TLS 1.3 mTLS
    Note over B,H: 双端确认后 Host 置为 ACTIVE，范围含 CONNECT 和 VIEW
    B->>H: 在原连接提交一次性媒体协商及 Broker 的 SDP 指纹
    H->>H: 按实际连接、Host 会话、授权和目标查表
    H->>M: 创建专属媒体代次，绑定预期对端指纹
    H-->>B: 在原连接答复，包含 Host 媒体指纹
    B->>M: 建立该代次的 DTLS 关联
    Note over B,M: 两端校验实际对端，Host 复核授权和资源
    M-->>B: 仅发送所选屏幕视频
    H->>M: 撤销、超时或断开，作废该媒体代次
    Note over B,M: 旧对象停止发送与渲染。重连须重新审批
```

### 风险与验证方法

**风险。** 旧版媒体库存在设置新传输远端的路径，仍需证明受管接入层能在任何受保护发包之前观察并阻止该变更，也需证明普通发送与重传均经过同一撤销边界。网络分区期间的 Host 终止仍依赖 Host 独立调度及截止检查。保守的迁移规则会使网络切换或丢失媒体关联时需要重新审批。控制面身份的可信度仍受 R01 的运行主体隔离和配对失效管理约束。Host 能验证当前媒体实例的对端与认证信令一致，无法证明被完全控制的配对 Broker 会丢弃自己的旧密钥或不转发已收到的画面。

| 编号 | 拟验证内容和通过条件 |
| --- | --- |
| R05-V1 | 用测试证书和模拟传输创建两个 Host、两份配对以及同一证书的两条并发 mTLS 连接。交叉提交授权引用、Host 会话 ID、协商应答、媒体回调和显示目标。即使自报字段匹配，任一实际连接、授权、对端或资源代次不符均无媒体发送和渲染。合法连接仅收到批准目标的视频。 |
| R05-V2 | 在离线替身注入重复或迟到的 offer、answer、候选和控制消息，在新信令事务中使用模拟的旧 DTLS 对端或旧媒体报文，并覆盖不匹配的流类型。验证拒绝重放、重复分配、音频、上行媒体和数据通道，候选或反馈不延长授权截止。 |
| R05-V3 | 模拟控制断线、媒体断线、候选对变化、休眠、锁屏、Host 重启、同证书重连和证书撤销。新连接须通过新审批，旧对象不能渲染或发送。测试在编码、排队、发送及重传处插入撤销和截止，校验栅栏先发生时最后发包出口记录为零。已先交给网络的包单独记账。 |
| R05-V4 | 在支持的媒体库构建与受管客户端上验证首个媒体包前已校验两端媒体身份，mTLS 不使用恢复或早期数据，媒体发送与重传可同步关闭。无法验证其中任一项时，保持 VIEW 关闭。 |

## 与 Phase 1A 四份文档的冲突检查

| 基准文档 | 对照结果 | 整改裁定及适用范围 |
| --- | --- | --- |
| [`REMOTE_AUTH_PROTOCOL.md`](REMOTE_AUTH_PROTOCOL.md) | §1、§3 的可信主体及配对边界与 R01/R02 一致。§5–§7 定义七个可表达权限并保留独立媒体为待审项。§9 包含输入清理，§10.4 已把模型接收交给后续决定。 | MVP 只允许 R03 两种权限集合，无输入账本或获准控制。保留双端确认、`ISSUED` 到 `ACTIVE`、连接绑定、撤销排序与期限。R05 提交可审查的媒体扩展候选，尚未增加协议消息或线字段。若评估在原控制连接承载媒体，须单独处理 §6 对媒体流量和控制线隔离的要求。 |
| [`REMOTE_PERMISSION_MATRIX.md`](REMOTE_PERMISSION_MATRIX.md) | §1–§3 中输入、剪贴板、文件、显示能力及相应授权包，有以「V1」描述的原文。将这些条目用作 MVP 可授予清单会与 R03 冲突。原 VIEW 已排除模型、MCP 与 OCR。 | 原矩阵描述协议能够表达的范围。按 R03 收窄 MVP 的授予和发布口径，额外能力的条目不作为可选包。VISION 不并入矩阵既有七值，也不改变 VIEW 语义。 |
| [`REMOTE_THREAT_MODEL.md`](REMOTE_THREAT_MODEL.md) | T02、T03、T06–T08、T10、T11、T13 的控制目标一致。T05 的明确允许控制、T09 的残留输入、T13 的文件和输入目标描述了较宽的基准能力范围。 | MVP 保留威胁用例，控制类条目改由不接入和零副作用证明。R01、R02、R04、R05 补齐同 UID、旧通路、画面衍生数据和媒体代次的验收边界。 |
| [`REMOTE_PROTOCOL_TEST_PLAN.md`](REMOTE_PROTOCOL_TEST_PLAN.md) | U06–U09、U12、I04–I05 中如含正向输入/文件/显示测试或输入清理，不能作为 MVP 的实现要求。I06 写有「证明同 UID 或外部进程不能使用 Broker 凭据」，其中对同 UID 的绝对保证不成立。 | 正向控制与残留输入测试保留给未来独立授权阶段。MVP 对相同攻击面做拒绝与零调用测试，仍验证显示目标、撤销与队列清理。I06 在 MVP 应按 R01 验收：分别展示同 UID 隔离失效的限制、独立 UID 的拒绝和无通用代签接口，不声称 Android Keystore 能隔离同 UID。 |

四份基准仅补充指向本整改答复的交叉引用。以上范围裁定和 I06 的验收解释供独立审查确认。本文未更改基准枚举、消息语义或原有测试条文。

## 尚未解决的风险与独立审查

| 待验证或待选择 | 后续验收及启用条件 |
| --- | --- |
| Android 可信主 Agent 的身份及 Android UI 的二次采集限制 | 证明独立 UID、受控 Binder 边界、可信协调器的生命周期来源、前台联动以及支持设备上的画面对 Engine 不可达。现有同 UID 设计无法证明该属性。 |
| Windows 专用入口、只读采集和人工路由的部署边界 | 确认 Windows 实际部署版本、服务身份及会话/网络模式。证明受管采集不触发唤醒输入，也无法触达旧副作用端点或复用已有会话。不能隔离就不启用该目标。 |
| 媒体协商、撤销和路径迁移 | 选择并验证底层实现可以在首次交付前建立实际连接绑定，能够拒绝跨代次和路径变化，并能在最终发送及重传执行撤销栅栏。用替身记录最末端结果。 |
| Agent Vision | 由负责人决定是否维持关闭，或选择并另行审查单帧、限量采样或端侧处理。模型接收边界、用户确认、保留和实际出站验收未决定。 |

**独立设计审查可开始。** 五项有可追溯的源码证据、拟议整改、风险和验证标准。本阶段为静态源码与文本复核，表中用例尚未运行，所有实现或部署门槛仍待验证。完成本答复后等待负责人审查。Phase 1B 无批准。
