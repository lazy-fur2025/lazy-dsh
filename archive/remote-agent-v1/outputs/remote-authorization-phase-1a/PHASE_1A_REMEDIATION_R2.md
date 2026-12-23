# Phase 1A-R2 独立审计整改记录

本轮对照 [Antigravity 独立审计](PHASE_1A_INDEPENDENT_AUDIT.md) 的 B1–B4，以及 [Phase 1A-R 首次整改](PHASE_1A_REVIEW_RESPONSE.md)。所有决定均为设计，当前没有对应可用的 Broker、受管 Host 或远控接口。MVP 的唯一实施入口为 [REMOTE_AGENT_V1_MVP_SPEC.md](REMOTE_AGENT_V1_MVP_SPEC.md)。

证据来自 Phase 0 所用的 Lazy DSH `8d600a1f2596a315a280a7d9b20cabc716508859` 和 TailRemote `38c2dde9fd7676e7f7ddf83206569d984089899f`。按文件和行号引用的是固定版本源码。平台文档用来限定能力和设计，不能证明项目配置、设备行为、权限或媒体出口已经验收。 [Lazy DSH 快照](https://github.com/lazy-fur2025/lazy-dsh/tree/8d600a1f2596a315a280a7d9b20cabc716508859) · [TailRemote 快照](https://github.com/LewisOrton/tailremote/tree/38c2dde9fd7676e7f7ddf83206569d984089899f)

<a id="b1"></a>

## B1 · Android Broker 身份隔离

### 已有源码事实

| 检查点 | 路径与证据 |
| --- | --- |
| 进程、UID、密钥 | `EngineService` 是同一个 DSH APK 下的 `:engine`，`exported=false` 且没有 `isolatedProcess`。应用还持有网络和浮窗等声明。Android Keystore 的应用命名空间按 UID 及 alias 区分，硬件不可导出不等于同 UID 不能请求使用。 [AndroidManifest.xml:196–228](https://github.com/lazy-fur2025/lazy-dsh/blob/8d600a1f2596a315a280a7d9b20cabc716508859/app/src/main/AndroidManifest.xml#L196-L228) · [AndroidManifest.xml:5–21](https://github.com/lazy-fur2025/lazy-dsh/blob/8d600a1f2596a315a280a7d9b20cabc716508859/app/src/main/AndroidManifest.xml#L5-L21) · [AOSP Keystore](https://source.android.com/docs/security/features/keystore#access-control) |
| Engine 的进程内身份 | `IEngineService.start` / `EngineService` 把 capability socket FD 传给 Node。`EngineManager` 的另一端把桥消息分给 `CapabilityHub`，只能证实消息走该桥。`plugin-device` 将设备调用归入根会话并暴露通用桥请求。源码未展示能让 Broker 辨别同一 UID、同一运行时内的主 Agent 持有不可伪造主体的机制。`Full` 审批也沿根会话，不能填补身份边界。 [IEngineService.aidl:3–10](https://github.com/lazy-fur2025/lazy-dsh/blob/8d600a1f2596a315a280a7d9b20cabc716508859/app/src/main/aidl/io/github/lazy/dsh/core/engine/IEngineService.aidl#L3-L10) · [EngineService.kt:45–90](https://github.com/lazy-fur2025/lazy-dsh/blob/8d600a1f2596a315a280a7d9b20cabc716508859/app/src/main/java/io/github/lazy/dsh/core/engine/EngineService.kt#L45-L90) · [EngineManager.kt:262–282](https://github.com/lazy-fur2025/lazy-dsh/blob/8d600a1f2596a315a280a7d9b20cabc716508859/app/src/main/java/io/github/lazy/dsh/core/engine/EngineManager.kt#L262-L282) · [CapabilityHub.kt:151–219](https://github.com/lazy-fur2025/lazy-dsh/blob/8d600a1f2596a315a280a7d9b20cabc716508859/app/src/main/java/io/github/lazy/dsh/core/capability/CapabilityHub.kt#L151-L219) · [plugin-device/index.js:80–93](https://github.com/lazy-fur2025/lazy-dsh/blob/8d600a1f2596a315a280a7d9b20cabc716508859/js/packages/plugin-device/index.js#L80-L93) · [plugin-device/index.js:169–201](https://github.com/lazy-fur2025/lazy-dsh/blob/8d600a1f2596a315a280a7d9b20cabc716508859/js/packages/plugin-device/index.js#L169-L201) · [SessionStore.kt:641–674](https://github.com/lazy-fur2025/lazy-dsh/blob/8d600a1f2596a315a280a7d9b20cabc716508859/app/src/main/java/io/github/lazy/dsh/core/session/SessionStore.kt#L641-L674) |
| Accessibility Service | `DshAccessibilityService` 能读取窗口节点与捕获屏幕。`ScreenTools` 的屏幕动作也会调用无障碍点击或 Shizuku。仅保护像素不能证明授权界面不会被观察或操作。 [DshAccessibilityService.kt:74–97](https://github.com/lazy-fur2025/lazy-dsh/blob/8d600a1f2596a315a280a7d9b20cabc716508859/app/src/main/java/io/github/lazy/dsh/service/DshAccessibilityService.kt#L74-L97) · [DshAccessibilityService.kt:199–222](https://github.com/lazy-fur2025/lazy-dsh/blob/8d600a1f2596a315a280a7d9b20cabc716508859/app/src/main/java/io/github/lazy/dsh/service/DshAccessibilityService.kt#L199-L222) · [ScreenTools.kt:407–449](https://github.com/lazy-fur2025/lazy-dsh/blob/8d600a1f2596a315a280a7d9b20cabc716508859/app/src/main/java/io/github/lazy/dsh/core/capability/tools/ScreenTools.kt#L407-L449) |
| FloatingBallService | 悬浮球的打开路径可触发屏幕快照并填入 Quick 上下文。Quick 再把文本合入提示或把位图加入附件。悬浮覆盖和快照应分别验收。 [FloatingBallService.kt:532–546](https://github.com/lazy-fur2025/lazy-dsh/blob/8d600a1f2596a315a280a7d9b20cabc716508859/app/src/main/java/io/github/lazy/dsh/service/FloatingBallService.kt#L532-L546) · [QuickActivity.kt:161–168](https://github.com/lazy-fur2025/lazy-dsh/blob/8d600a1f2596a315a280a7d9b20cabc716508859/app/src/main/java/io/github/lazy/dsh/feature/quick/QuickActivity.kt#L161-L168) · [QuickActivity.kt:209–220](https://github.com/lazy-fur2025/lazy-dsh/blob/8d600a1f2596a315a280a7d9b20cabc716508859/app/src/main/java/io/github/lazy/dsh/feature/quick/QuickActivity.kt#L209-L220) |
| `screen_read`、`screen_capture` | 读取路径含无障碍树及 OCR 回退，捕获路径返回图像。`CapabilityHub` 有截图持久化和图像结果编码，`plugin-device` 可把结果转成模型附件。不得用工具名、插件配置或模型不支持图片当作隔离。 [ScreenTools.kt:133–169](https://github.com/lazy-fur2025/lazy-dsh/blob/8d600a1f2596a315a280a7d9b20cabc716508859/app/src/main/java/io/github/lazy/dsh/core/capability/tools/ScreenTools.kt#L133-L169) · [ScreenTools.kt:365–405](https://github.com/lazy-fur2025/lazy-dsh/blob/8d600a1f2596a315a280a7d9b20cabc716508859/app/src/main/java/io/github/lazy/dsh/core/capability/tools/ScreenTools.kt#L365-L405) · [CapabilityHub.kt:274–295](https://github.com/lazy-fur2025/lazy-dsh/blob/8d600a1f2596a315a280a7d9b20cabc716508859/app/src/main/java/io/github/lazy/dsh/core/capability/CapabilityHub.kt#L274-L295) · [CapabilityHub.kt:308–323](https://github.com/lazy-fur2025/lazy-dsh/blob/8d600a1f2596a315a280a7d9b20cabc716508859/app/src/main/java/io/github/lazy/dsh/core/capability/CapabilityHub.kt#L308-L323) · [plugin-device/index.js:95–134](https://github.com/lazy-fur2025/lazy-dsh/blob/8d600a1f2596a315a280a7d9b20cabc716508859/js/packages/plugin-device/index.js#L95-L134) |
| Shizuku 与 Shell | 引擎给工具配置 App 层审批，Android 产物没有独立的引擎 OS 沙箱设定。`adb_shell` 进入 `ShizukuShell` 的绑定服务，`ShellUserService.exec` 委托平台 shell。带系统权限的输入/捕获、Shell 可访问网络和调用代理的可能性须按各自环境验收。已存在普通 guard，不能用它证明其它路径被隔离。 [cordis.patch.yml:18–38](https://github.com/lazy-fur2025/lazy-dsh/blob/8d600a1f2596a315a280a7d9b20cabc716508859/js/packages/bundle-android/cordis.patch.yml#L18-L38) · [SystemTools.kt:381–392](https://github.com/lazy-fur2025/lazy-dsh/blob/8d600a1f2596a315a280a7d9b20cabc716508859/app/src/main/java/io/github/lazy/dsh/core/capability/tools/SystemTools.kt#L381-L392) · [ShizukuShell.kt:39–68](https://github.com/lazy-fur2025/lazy-dsh/blob/8d600a1f2596a315a280a7d9b20cabc716508859/app/src/main/java/io/github/lazy/dsh/core/platform/ShizukuShell.kt#L39-L68) · [ShellUserService.kt:44–61](https://github.com/lazy-fur2025/lazy-dsh/blob/8d600a1f2596a315a280a7d9b20cabc716508859/app/src/main/java/io/github/lazy/dsh/core/platform/ShellUserService.kt#L44-L61) · [plugin-guard/index.js:437–469](https://github.com/lazy-fur2025/lazy-dsh/blob/8d600a1f2596a315a280a7d9b20cabc716508859/js/packages/plugin-guard/index.js#L437-L469) |

### 新设计决定

1. **只采用独立 Broker APK。** Broker 独立包和 Android UID，无共享 UID。`:broker` / `:engine` 同 UID 隔离退出 MVP。私钥、配对和撤销状态、mTLS 连接及视频对象都属于 Broker。Keystore 禁止跨 UID grant，接口不导出 alias、句柄、文件描述符、连接、媒体或任意待签内容。私钥用于验证配对连接时的 TLS 内部签名。Engine、插件和外部协调程序没有自定义签名、代连接、代理或批准接口。硬件支持和导出限制按设备验收。
2. **主 Agent 身份无法证明，明确降级。** 不使用 Engine 传入的 `session_id`、`agent_id`、任务来源、Intent 参数或模式建立权限。MVP 只允许用户在 Broker 的前台原生 UI 直接发起。不向 Engine 暴露 Remote 发起、批准、撤销、接管、活性或观看方法。系统允许用户打开 Broker 主页面，但外部拉起和传参都不能选定 Host、预填授权、自动按确认或继续旧会话。子 Agent、Automation、MCP、Shell、插件以及冒充主 Agent 的调用都走相同拒绝。即使以后可信协调器能得到主 Agent 证明，也需重新评审扩展。
3. **原生生命周期和挑战。** Coordinator 是 Broker 自有的进程内可信状态机，绑定当前 Android 用户、原生活动窗口和生命周期代次。用户主动发起后生成随机 `session_id`、`local_request_id` 和一次性 `local_challenge`。它在 Broker 内存绑定当前 UI 实例、请求快照、Host、客户端配对、权限、目标和审批截止，最迟在协议 60 秒审批窗口内失效。只有仍在真实前台的匹配原生确认事件可原子消费。同一事件重复、失焦后回放、快照变化和 Activity 替换均拒绝；授权继续使用对应的 Host `request_id` / `nonce`，两组挑战不共享、不外发本地凭据。Android 复核目标才送激活，前台连续性失去后没有 DSH↔Broker 接力或后台恢复。
4. **故障归属。** Broker、Coordinator 或其可信生命周期状态退出、锁屏、失焦、重建、切换目标或可信计时/确认失效时，本地丢弃待审批、关闭原生画面和活性应答，并尽可能向 Host 发撤销。Coordinator 本身失效时由 Broker 独立监督路径判定。监督状态不可用时，活性处理和渲染门禁不得沿用上一次通过的状态。若整个 Broker 进程异常则仅由 Host 断线和独立截止兜底。Engine 不持有当前原生会话。Engine 或可用性查询通道死亡不会提供新权限或维持活性，也不成为原生会话的生存证明。若将来产品要求依赖 Engine 存活或鉴权，必须重新设计与复核。

#### Broker—Engine Binder 契约

允许一个可选跨 UID 只读发现接口 `queryAvailability(ipc_version, ipc_request_id)`。响应只有匹配的请求 ID、支持版本和静态可用性分类，不含 Host 列表、配对身份、会话状态、权限、截图或授权信息。它不能改变 Broker UI 或状态机。受管结论默认依赖独立原生界面，未部署此接口也可以使用同一规则。

- 入口在 Binder transaction 同步阶段调用 `Binder.getCallingUid()`，验证调用 UID 对应当前允许的 Android 用户，用 `PackageManager.getPackagesForUid()` 查调用 UID 关联包，再用已安装包的 `SigningInfo` 核对当前证书集合。另用 `PackageInfo.sharedUserId` 拒绝使用共享 UID 的调用包，不以过滤后只返回一个可见包推断不存在共享成员。校验显式允许的 `(Android 用户, 包名, 当前签名证书集合)`。拒绝系统调用方例外、签名不匹配、同签名未登记 APK、包不可见、未知 UID、共享 UID 多包歧义和未批准的签名轮换。签名级权限是附加条件，不能取代包和 UID 白名单。白名单身份来自安装及受信任设置，调用者自报包名、UID、PID 或证书无效。 [Android Binder](https://developer.android.com/reference/android/os/Binder#getCallingUid()) · [Android UID 到安装包](https://developer.android.com/reference/android/content/pm/PackageManager.html#getPackagesForUid(int)) · [Android 共享 UID 元数据](https://developer.android.com/reference/android/content/pm/PackageInfo#sharedUserId) · [Android 应用可见性](https://developer.android.com/training/package-visibility) · [Android 签名信息](https://developer.android.com/reference/android/content/pm/SigningInfo)
- 请求只许可确定版本与 128 位 `ipc_request_id`。服务在当前绑定和已验证调用上下文中做限频短期去重，重复只给相同静态结果或拒绝，绝不获得新的能力。以测试基线为每个 UID/绑定最多 16 个在途、按连接限量缓存 60 秒，请求或回复超过容量时拒绝。校验上下文先同步截取，再携带到异步回调，并核对绑定代次、活性及签名/包变更。进程死亡后作废旧绑定及晚到回复。在后台任务调用 `getCallingUid()` 取得的自身 UID 不作证明。
- 没有用于授权的跨 APK Binder transaction。授权请求、会话绑定、一次性挑战、撤销和渲染均为 Broker 私有，调用任何未定义操作直接拒绝。即使成功通过白名单，现有 DSH UID 下的 Engine 或受信任包内其他代码也只有查询能力。Binder 身份只代表 OS 看到的应用 UID。

#### 二次采集与确认保护

采用 Broker 内安全原生 Surface、`FLAG_SECURE`、前台原生确认防遮挡以及不泄露远程文本或像素的无障碍表示。Broker 无导出截图、录屏、分享、剪贴板、附件、内容 Provider、模型和 MCP 软件路径。受管设备或独立 Android 用户/设备必须能以有效 OS 策略限制 DSH 的无障碍交互、悬浮服务、Shizuku/ADB、录屏投屏、远程输入和代理，包含已授予权限及运行中的服务。策略须能持续检查并失败关闭。单独关掉工具开关、确认窗口防遮挡、`FLAG_SECURE` 或工作资料名称都不能证明全部机制有效。通用 Shell 必须评估其实际权限和代理能力，不能假定与系统 Shell 或 root 相同，也不能据应用层 guard 推定无旁路。若环境不能排除不可信输入对原生确认的影响，整个受管会话保持关闭；若不能排除二次采集，至少 VIEW 关闭。 [Android 安全窗口](https://developer.android.com/security/fraud-prevention/activities) · [Android 防遮挡确认](https://developer.android.com/privacy-and-security/risks/tapjacking) · [Android 设备策略](https://developer.android.com/reference/android/app/admin/DevicePolicyManager)

### 尚未实现与未验证

独立 APK、真实签名白名单、私钥使用范围、安全 Surface 和确认/生命周期隔离未构建、未验收。仅凭当前源码无法提供 Agent 级不可伪造身份。普通应用无法承诺控制已被 OS 管理员、root 或受信任 Broker 自身全面控制的设备。可实测的 MVP 目标是跨 UID 隔离、无可调用授权接口及受管平台上无二次采集。`I06` 的 MVP 测试已正式改为同 UID 限制对照、跨 UID 拒绝及同签名非白名单拒绝，旧句移入历史记录。对照 [测试计划](REMOTE_PROTOCOL_TEST_PLAN.md#mvp-tests) 的 B1-01 至 B1-04 和 I06。

<a id="b2"></a>

## B2 · Windows 旧入口隔离

### 已有源码事实及所需处置

| 旧入口 | 当前实现与 MVP 处置 |
| --- | --- |
| Tailnet listener / loopback Host / Serve | 旧 Host 在回环监听，授权处理识别本机或受信任 Tailscale 代理转入的对端，再走共享路由。停用旧 Host 二进制及对应本地监听和 Serve/代理映射。保留旧 loopback 后端会留下本地程序或转发可触达的风险。旧路由拒绝 Funnel 头，部署仍要检查不存在外部转发。 [Host.cpp:452–467](https://github.com/LewisOrton/tailremote/blob/38c2dde9fd7676e7f7ddf83206569d984089899f/windows/host/Host.cpp#L452-L467) · [HostAuth.cpp:248–278](https://github.com/LewisOrton/tailremote/blob/38c2dde9fd7676e7f7ddf83206569d984089899f/windows/host/HostAuth.cpp#L248-L278) |
| Direct HTTP | 启动加载持久 Direct 配置，构造独立的 HTTP listener，默认生产绑定路径可用全地址。初次绑定失败会按旧配置重试。Direct 使用口令/会话 Cookie 而非 MVP 配对。停掉服务与独立启动源，关闭 Direct、旧反向代理和旧端口规则。 [Host.cpp:64–71](https://github.com/LewisOrton/tailremote/blob/38c2dde9fd7676e7f7ddf83206569d984089899f/windows/host/Host.cpp#L64-L71) · [Host.cpp:238–252](https://github.com/LewisOrton/tailremote/blob/38c2dde9fd7676e7f7ddf83206569d984089899f/windows/host/Host.cpp#L238-L252) · [Host.cpp:517–529](https://github.com/LewisOrton/tailremote/blob/38c2dde9fd7676e7f7ddf83206569d984089899f/windows/host/Host.cpp#L517-L529) · [HostAuth.cpp:376–420](https://github.com/LewisOrton/tailremote/blob/38c2dde9fd7676e7f7ddf83206569d984089899f/windows/host/HostAuth.cpp#L376-L420) · [SECURITY.md:5–10](https://github.com/LewisOrton/tailremote/blob/38c2dde9fd7676e7f7ddf83206569d984089899f/SECURITY.md#L5-L10) |
| `/api/offer`、`/api/control-state` | 旧 offer 建通用 Session，非测试会调用 `wakeDisplay()`。后者请求系统/显示激活并调用 `SendInput`。旧 control-state 可结束匹配会话。两个路由均不注册，也不通过 HTTP 网关转发。另关闭旧网络唤醒、设备/状态、显示和管理路由。 [HostSessionRoutes.cpp:76–110](https://github.com/LewisOrton/tailremote/blob/38c2dde9fd7676e7f7ddf83206569d984089899f/windows/host/HostSessionRoutes.cpp#L76-L110) · [HostSessionRoutes.cpp:145–186](https://github.com/LewisOrton/tailremote/blob/38c2dde9fd7676e7f7ddf83206569d984089899f/windows/host/HostSessionRoutes.cpp#L145-L186) · [Service.cpp:372–390](https://github.com/LewisOrton/tailremote/blob/38c2dde9fd7676e7f7ddf83206569d984089899f/windows/host/Service.cpp#L372-L390) · [HostRoutes.cpp:356–420](https://github.com/LewisOrton/tailremote/blob/38c2dde9fd7676e7f7ddf83206569d984089899f/windows/host/HostRoutes.cpp#L356-L420) · [HostRoutes.cpp:615–645](https://github.com/LewisOrton/tailremote/blob/38c2dde9fd7676e7f7ddf83206569d984089899f/windows/host/HostRoutes.cpp#L615-L645) |
| WebRTC input / mouse，`SendInput`，SAS | 浏览器创建 input/mouse，Session 回调分派给 Windows 输入或本地 SAS 事件。服务循环接到 SAS 另走系统调用。关闭旧 UDP sockets、已有会话和 SAS 服务桥。MVP 收包没有对应回调或系统 API 路径。 [web/session.js:312–320](https://github.com/LewisOrton/tailremote/blob/38c2dde9fd7676e7f7ddf83206569d984089899f/web/session.js#L312-L320) · [Session.cpp:149–199](https://github.com/LewisOrton/tailremote/blob/38c2dde9fd7676e7f7ddf83206569d984089899f/windows/host/rtc/Session.cpp#L149-L199) · [Input.cpp:135–149](https://github.com/LewisOrton/tailremote/blob/38c2dde9fd7676e7f7ddf83206569d984089899f/windows/host/rtc/Input.cpp#L135-L149) · [Service.cpp:254–264](https://github.com/LewisOrton/tailremote/blob/38c2dde9fd7676e7f7ddf83206569d984089899f/windows/host/Service.cpp#L254-L264) · [Service.cpp:198–205](https://github.com/LewisOrton/tailremote/blob/38c2dde9fd7676e7f7ddf83206569d984089899f/windows/host/Service.cpp#L198-L205) |
| 剪贴板、文件传输与附带输入 | 旧读写剪贴板和上传/下载位于独立 HTTP 路由。剪贴板辅助操作可经文件 drop 的粘贴链进入输入。停用全部这些路由、会话引用、传输线程与 IPC 入口。 [HostSessionRoutes.cpp:414–462](https://github.com/LewisOrton/tailremote/blob/38c2dde9fd7676e7f7ddf83206569d984089899f/windows/host/HostSessionRoutes.cpp#L414-L462) · [HostSessionRoutes.cpp:464–524](https://github.com/LewisOrton/tailremote/blob/38c2dde9fd7676e7f7ddf83206569d984089899f/windows/host/HostSessionRoutes.cpp#L464-L524) · [HostSessionRoutes.cpp:546–566](https://github.com/LewisOrton/tailremote/blob/38c2dde9fd7676e7f7ddf83206569d984089899f/windows/host/HostSessionRoutes.cpp#L546-L566) · [DropTargetProbe.cpp:238–276](https://github.com/LewisOrton/tailremote/blob/38c2dde9fd7676e7f7ddf83206569d984089899f/windows/host/transfer/DropTargetProbe.cpp#L238-L276) |
| 启动、UDP 和防火墙 | 旧服务选择交互用户会话启动 Host 子进程，子进程退出时循环可重新启动。TailRTC 能绑定临时 UDP 端口，旧防火墙会维护匹配程序的宽 UDP 允许规则。停一条端口、当前退出进程或删一条配置项不足以证明持续隔离。 [Service.cpp:227–246](https://github.com/LewisOrton/tailremote/blob/38c2dde9fd7676e7f7ddf83206569d984089899f/windows/host/Service.cpp#L227-L246) · [Service.cpp:267–283](https://github.com/LewisOrton/tailremote/blob/38c2dde9fd7676e7f7ddf83206569d984089899f/windows/host/Service.cpp#L267-L283) · [tailrtc.c:267–308](https://github.com/LewisOrton/tailremote/blob/38c2dde9fd7676e7f7ddf83206569d984089899f/tailrtc/src/tailrtc.c#L267-L308) · [Firewall.cpp:293–304](https://github.com/LewisOrton/tailremote/blob/38c2dde9fd7676e7f7ddf83206569d984089899f/windows/host/Firewall.cpp#L293-L304) |
| Agent 域可达路径 | DSH 文件、工具审批和设备权限不覆盖所有网络代理。浏览器有独立打开和读取 HTTP 的路径，MCP 可走外部 HTTP 或 stdio，Automation 也可启动引擎。Host 不能以 UI 按钮、同网 Tailnet 身份或 guard 断言来区别人和代理。尚未验证实际环境中的任何旧口可达。 [BrowserTools.kt:87–130](https://github.com/lazy-fur2025/lazy-dsh/blob/8d600a1f2596a315a280a7d9b20cabc716508859/app/src/main/java/io/github/lazy/dsh/core/capability/tools/BrowserTools.kt#L87-L130) · [mcp.js:161–186](https://github.com/lazy-fur2025/lazy-dsh/blob/8d600a1f2596a315a280a7d9b20cabc716508859/js/packages/plugin-extensions/mcp.js#L161-L186) · [TriggerHub.kt:192–217](https://github.com/lazy-fur2025/lazy-dsh/blob/8d600a1f2596a315a280a7d9b20cabc716508859/app/src/main/java/io/github/lazy/dsh/core/trigger/TriggerHub.kt#L192-L217) |

### 新设计决定

**仅验收专用目标。** 该 Windows 目标默认不运行旧 TailRemote 安装的 Host/服务/面板和会重新暴露它们的启动方式。从允许的启动清单删除旧服务、人工入口、计划任务、启动项和恢复动作。部署若须保留共享的 Tailscale 守护进程、操作系统基础服务或诊断，须证明它们没有旧 Host 的 Serve/Funnel 映射、代理、升级触发、UDP 转发或旧凭据。允许保留受管 mTLS 服务、Windows 本地原生审批、限定为已批准普通交互桌面的采集进程及只读部署监视器。人工远控需要另一个目标和独立的设备、网络身份和证书。MVP 本目标不允许与旧服务共存，管理员身份也没有此例外。

**服务和网络策划。** Windows 授权服务使用独立服务身份，专用 listener 终止 mTLS 并维护授权表。服务/密钥 ACL 仅授权受信组件及部署管理员。交互用户本地确认与低权限采集组件在已绑定的用户会话内，通过固定消息、本地 ACL 和真实用户/会话检查与服务通信，不注册或链接旧路由、旧 Session、输入对象和 SAS 桥。不能把服务的 Session 0 或低权限账户单独当作无输入的证明。未授权桌面、安全桌面、锁屏、目标代次变化、捕获失败或需唤醒时停止。任何旧状态、会话和配置都不能迁入。 [Windows 交互服务](https://learn.microsoft.com/en-us/windows/win32/services/interactive-services) · [Windows 服务 ACL](https://learn.microsoft.com/en-us/windows/win32/services/service-security-and-access-rights) · [Windows 命名管道 ACL](https://learn.microsoft.com/en-us/windows/win32/ipc/named-pipe-security-and-access-rights)

| 计划规则，尚未下发 | 必须覆盖的边界 |
| --- | --- |
| Windows 有效入站策略 | 缺省阻断。只对受管程序/服务和指定接口、受管地址/网段、TCP 控制端口以及经批准的受管 UDP 媒体范围允许。旧程序及已知旧 listeners、端口、接口和代理路径保持阻断。不能使用按进程的旧宽 UDP allow 来支撑 VIEW。IPv4、IPv6、loopback 到代理，以及有效本地/GPO 配置均须核对。 |
| Tailnet/VPN、网关与代理 | 网络策略只允许 Broker 部署需用的新受管目的地。通过 mTLS 密钥识别 Broker，防火墙地址只减小可达面。Agent、浏览器和 MCP 代理均无老目标、旧网络身份、HTTP 回环代理、凭据或转发服务。共享手机/同 VPN 身份不能作为隔离依据。没有已批准中继，媒体只使用受管网络可核对的候选地址和端口。 |
| 启动与回退 | 由独立部署策略和本地守护进行纵深约束。授权服务启动即处于 `UNKNOWN`，没有可信证据不允许远程授权激活。旧程序启动被阻止，旧路由不兼容，不存在回滚到旧 listener 的运行选项。 |

### 配置漂移与失败关闭

1. **可信基线。** 预先登记专用 Host 的允许服务/程序身份和路径、启动/恢复/任务、有效防火墙与网络策略版本、允许的监听 PID/服务与接口/地址/端口、媒体范围、以及预期为空的旧 Serve/Funnel 或代理映射。收集本机有效策略而非只看持久配置，并从受管网络策略管理者取得可核验的当前记录。部署范围内登记浏览器和 MCP 代理域。非受管配置、无法枚举、无法证明入口端到端隔离和旧版本策略全部视为未知。 [Windows ActiveStore](https://learn.microsoft.com/en-us/powershell/module/netsecurity/get-netfirewallrule) · [Windows UDP 端点](https://learn.microsoft.com/en-us/powershell/module/nettcpip/get-netudpendpoint) · [Tailscale Serve 持久行为](https://tailscale.com/docs/reference/tailscale-cli/serve) · [Tailnet 策略](https://tailscale.com/docs/reference/syntax/policy-file)
2. **监督与快照。** 受管服务每次启动和从休眠恢复时从 `UNKNOWN` 开始，由独立于捕获进程和旧服务的只读可信监视器对比实际服务/进程、端点、有效策略、Serve/代理状态，并记录 `isolation_generation`。监视器不持有 TLS 密钥、画面或输入权限。其本地报告必须经服务身份、单调快照有效期和 IPC 活性校验。部署基线由授权服务本机保护，不从客户端或被检查的旧进程获取。服务、监听、网络/防火墙、配置或监视器发生变化时先判 `UNKNOWN` 再重新取证。验收参数为完整快照每秒尝试刷新，有效证据最多 2 秒，达到截止立即失效。周期检查只负责发现漂移，独立的默认阻断、程序执行和网络策略负责持续预防，不能把轮询间隙当成已经证明为零。
3. **授权与媒体门禁。** 只有 `CLEAN` 且当前代次的证据满足，才允许新受管会话激活或发送画面。恢复旧监听、Tailnet/Direct/UDP 可达、权限变化、证据过期、不匹配、监视器失联或启动回退均触发失效和 `R`。`UNKNOWN` 与 `DRIFT` 对门禁等价。代次切换和最终发包同一授权门禁排序，活动授权撤销，清空队列。发现漂移后本地定位和修复，重新核验基线与目标后只允许新连接和新授权。
4. **验收证据。** 未来在隔离测试环境，使用假旧服务和记录型后端分别从 Broker、普通浏览器、Agent 和 MCP 代理域检查旧端点无路径。保存有效配置来源、服务/监听归属、代次、受管拒绝、变更触发和各 sink 计数。覆盖初启动、规则覆写、重启、休眠后恢复旧暴露和检查器故障。不能由无连接响应单独推出静态隔离，也不能由本机快照推断所有代理域都已隔离。 [测试计划 B2-01 至 B2-04](REMOTE_PROTOCOL_TEST_PLAN.md#mvp-tests)

### 尚未实现与未验证

没有实际的受管服务、Windows 配置、服务账户、部署策略或监视器。现有源码能说明各旧路径及重暴露来源，不能证明计划目标默认被封锁，也不能证明未来所有网络策略变更均可同步失效。特别是管理面无法提供可信有效状态、服务/网络控制不独立或本地管理员已经全面受控时，不宣称部署隔离成立。B2 设计已定，目标环境验收仍为阻塞。

<a id="b3"></a>

## B3 · WebRTC 媒体绑定与撤销

### 已有源码事实

| 部位 | 固定版本能够证明的行为 |
| --- | --- |
| 旧信令与身份范围 | 旧网页向 `/api/offer` 提交 SDP，收到 `sessionID` 和应答。旧 `Active` 表保存 owner IP、Host IP、clientId、Direct 标志和 Session。它不使用真正的 mTLS 连接、Host 代次、一次性协商事务或独立授权记录。浏览器还有旧的自动重连路径。 [web/session.js:577–625](https://github.com/LewisOrton/tailremote/blob/38c2dde9fd7676e7f7ddf83206569d984089899f/web/session.js#L577-L625) · [web/session.js:180–209](https://github.com/LewisOrton/tailremote/blob/38c2dde9fd7676e7f7ddf83206569d984089899f/web/session.js#L180-L209) · [HostInternal.h:17–24](https://github.com/LewisOrton/tailremote/blob/38c2dde9fd7676e7f7ddf83206569d984089899f/windows/host/HostInternal.h#L17-L24) · [HostSessionRoutes.cpp:231–276](https://github.com/LewisOrton/tailremote/blob/38c2dde9fd7676e7f7ddf83206569d984089899f/windows/host/HostSessionRoutes.cpp#L231-L276) |
| SDP / DTLS / ICE | TailRTC 处理 SDP，在 mbedTLS 和 OpenSSL 实现均将实际 DTLS 证书与 SDP 指纹核对，再建立媒体密钥材料。应用数据段存在时可建立 SCTP。公共 API 不展示 V1 媒体信令和最终发送授权回调。现有库在初始 ICE 之外可以切换已验证远端地址。Host 再次处理 offer 时仅对特定 ICE 凭据变化拒绝，不能保证 V1 的路径锁。 [tailrtc.c:534–597](https://github.com/LewisOrton/tailremote/blob/38c2dde9fd7676e7f7ddf83206569d984089899f/tailrtc/src/tailrtc.c#L534-L597) · [dtls.c:488–546](https://github.com/LewisOrton/tailremote/blob/38c2dde9fd7676e7f7ddf83206569d984089899f/tailrtc/src/dtls.c#L488-L546) · [dtls_openssl.c:412–470](https://github.com/LewisOrton/tailremote/blob/38c2dde9fd7676e7f7ddf83206569d984089899f/tailrtc/src/dtls_openssl.c#L412-L470) · [tailrtc.h:18–30](https://github.com/LewisOrton/tailremote/blob/38c2dde9fd7676e7f7ddf83206569d984089899f/tailrtc/include/tailrtc.h#L18-L30) · [tailrtc_transport.c:100–124](https://github.com/LewisOrton/tailremote/blob/38c2dde9fd7676e7f7ddf83206569d984089899f/tailrtc/src/tailrtc_transport.c#L100-L124) · [tailrtc_transport.c:571–620](https://github.com/LewisOrton/tailremote/blob/38c2dde9fd7676e7f7ddf83206569d984089899f/tailrtc/src/tailrtc_transport.c#L571-L620) · [Session.cpp:314–356](https://github.com/LewisOrton/tailremote/blob/38c2dde9fd7676e7f7ddf83206569d984089899f/windows/host/rtc/Session.cpp#L314-L356) |
| 编码、入队和普通发包 | `Session::startVideoLocked` 将编码结果交到 TailRTC，写入发送 slab。网络发送路径保存 RTP 历史、保留受保护的临时槽，随后调用 `tailrtc_sendto`。只在编码器或入队前检查无法覆盖后续提交。 [Session.cpp:202–226](https://github.com/LewisOrton/tailremote/blob/38c2dde9fd7676e7f7ddf83206569d984089899f/windows/host/rtc/Session.cpp#L202-L226) · [tailrtc_send.c:81–135](https://github.com/LewisOrton/tailremote/blob/38c2dde9fd7676e7f7ddf83206569d984089899f/tailrtc/src/tailrtc_send.c#L81-L135) · [tailrtc_media.c:616–658](https://github.com/LewisOrton/tailremote/blob/38c2dde9fd7676e7f7ddf83206569d984089899f/tailrtc/src/tailrtc_media.c#L616-L658) |
| 重传与销毁 | RTCP NACK 触发重传，从历史环取包并由独立调用直接发出。原版体现的是独立发包路径和历史缓存，不能假定它有一个由 Host 控制的重传队列。`tailrtc_destroy` 设置停止标记、唤醒线程，退出后清理资源。源码没有将停机、已取包、普通发送与重传置于 Host 授权的同一提交门禁。 [tailrtc_media.c:338–361](https://github.com/LewisOrton/tailremote/blob/38c2dde9fd7676e7f7ddf83206569d984089899f/tailrtc/src/tailrtc_media.c#L338-L361) · [tailrtc_media.c:265–293](https://github.com/LewisOrton/tailremote/blob/38c2dde9fd7676e7f7ddf83206569d984089899f/tailrtc/src/tailrtc_media.c#L265-L293) · [tailrtc.c:374–408](https://github.com/LewisOrton/tailremote/blob/38c2dde9fd7676e7f7ddf83206569d984089899f/tailrtc/src/tailrtc.c#L374-L408) |
| 额外出口 | 网络线程还有 RTCP 发送和反馈处理。只保护某一个 RTP send 不能证明所有本会话的受保护输出受控。 [tailrtc_media.c:15–62](https://github.com/LewisOrton/tailremote/blob/38c2dde9fd7676e7f7ddf83206569d984089899f/tailrtc/src/tailrtc_media.c#L15-L62) · [tailrtc_transport.c:665–735](https://github.com/LewisOrton/tailremote/blob/38c2dde9fd7676e7f7ddf83206569d984089899f/tailrtc/src/tailrtc_transport.c#L665-L735) |

### 新设计决定

- [授权协议 MVP 媒体章节](REMOTE_AUTH_PROTOCOL.md#mvp-media-wire) 正式给出共用绑定字段、`MEDIA_OFFER`、`MEDIA_ANSWER`、初始候选、READY/ACTIVE、DENIED/CLOSED 和媒体状态图。媒体记录将真实连接、实际双向证书身份、`host_id`、`host_epoch`、`pairing_id`、`connection_id`、`host_session_id`、`authorization_id`、`media_generation`、双方 SDP 指纹、实际 DTLS 对端指纹和一次性 `negotiation_id` 绑定在一起。实例和每次回调携带不可变代次，原实例没有重新挂到新授权的接口。
- 只协商单向 Host 视频。禁止音频、上行媒体、数据通道/SCTP、旧会话和静默降级。首包前固定候选对、UDP 地址/端口及 DTLS 关联。初始候选仅可沿原授权的控制连接进入，结束后身份验证和地址冻结一起形成可发包条件。绑定后不迁移，不做 ICE restart。不一致时关闭实例与授权，同证书重连也须重新验证和批准。
- [统一撤销栅栏](REMOTE_AUTH_PROTOCOL.md#mvp-revocation) 覆盖新媒体提交、普通发包、重传、已取出/已保护待发包，以及该实例的受保护反馈输出。`R` 与最终非阻塞网络提交 `C` 在同一顺序内判断。`R` 先发生时，网络提交计数为零。逻辑上立即隔离待发、重传历史与缓存，再异步释放对象。旧对象的反馈、重传或生命周期回调不能恢复授权。只报告已经向 OS 提交的数据无法撤回，清理完成须有证据。
- **候选接入。** 支持最终提交可检查性及可冻结 ICE 的受管库或适配层才可能选用 WebRTC。若该能力无法验证，保持 `REMOTE_VIEW` 关闭。备选是独立可控的单向视频传输，由 Host 自持有最终网络队列与发送门禁，并绑定原控制连接与授权。采用可靠流还须解决流量隔离与库内部未提交缓存核对，后续单独评审；不把备选写成可用的回退。既有 TailRTC 与其入队或关闭 API 不能充当证明。

### 尚未实现与未验证

正式协议已经补足，当前 TailRTC 公共接口未证明可实现最终发送同步门禁、地址锁定、单独初始候选接入及已取重传包失效。没有在生产分支验证过派发、非阻塞系统调用、排队或 6 秒活性窗口的行为。即使控制连接可靠，完全被控制的配对 Broker 也无法证明会删除已接收画面。未选定支持库或替代传输；VIEW 保持关闭。测试覆盖编码前后、入队、普通发送、重传、地址变化、双连接、重放、重启及断网恢复，见 [B3 测试](REMOTE_PROTOCOL_TEST_PLAN.md#mvp-tests)。

<a id="b4"></a>

## B4 · V1.0 MVP 单一规范入口

### 新设计决定和原文状态

| 文件 | 作用及必须保持的界限 |
| --- | --- |
| [MVP 规范](REMOTE_AGENT_V1_MVP_SPEC.md) | 唯一实施入口。只有 `CONNECT` 或 `CONNECT+VIEW`，客户端不能提交冻结项，混入即整笔拒绝，VIEW 只给原生查看器。名为 V1.0 的历史方案不得扩大这个范围。 |
| [授权协议](REMOTE_AUTH_PROTOCOL.md#mvp-wire) | MVP 区域给出原生用户来源及线消息。`op_seq` 属于历史 `OP_INTENT`，MVP 拒绝这些字段和消息。`negotiation_id` 与 `candidate_seq` 仅用于媒体。基准七项、输入、清理流程及图保留在历史章节。 |
| [权限矩阵](REMOTE_PERMISSION_MATRIX.md#mvp-permissions) | 只映射两个合法集合及授权后的最小状态与画面。原枚举、未来包、旧调用来源与执行器均标为历史或 `OUT OF SCOPE`。 |
| [威胁模型](REMOTE_THREAT_MODEL.md#mvp-threats) | MVP 记录同 UID、伪造来源、旧监听、二次采集、网络最终提交及范围回归。原 T 表保留，用历史状态标明控制/文件/输入清理适用性。 |
| [测试计划](REMOTE_PROTOCOL_TEST_PLAN.md#mvp-tests) | 当前准入只看 MVP 验收。I06 换成可观察的同 UID 对照、跨 UID 拒绝及没有通用签名 API。旧控制正向和残留清理用例归历史。 |

### 补齐的独立审计意见

除四项阻塞条件，[审计原件](PHASE_1A_INDEPENDENT_AUDIT.md) 的第 3 和第 5 项提出互通、时间和确认细节。现在线协议包含专用控制传输、严格消息上限/背压、候选库与 TLS 1.3 套件、30 天配对上限、休眠/时钟/锁屏失效及双端确认展示字段。它清楚标记互通和部署仍待验证。默认要求原生 Broker 前台连续，跨 APK 切换不能继承已批准状态。相关 U01–U05、U13、I01、I02、I07 及 A-01 至 A-05 纳入当前设计检查。

**结论。** B4 的文档缺口已关闭。B1 的不可信主 Agent 识别、B2 的实际旧入口不可达和 B3 的最终发包门禁不能由文字推断。统一的术语、状态、链接和测试口径可提交下一轮独立审查。实施和部署条件见 [最终报告](PHASE_1A_REMEDIATION_R2_REPORT.md)。
