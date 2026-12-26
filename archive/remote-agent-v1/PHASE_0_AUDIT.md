# Phase 0 审计报告｜Lazy DSH × TailRemote

**结论：现有代码可作为 Remote Agent V1.0 的集成基础，但不能直接提供独立远控授权或由 Windows Host 强制执行的只读会话。** DSH 的工具审批、Android 权限和 TailRemote 的连接认证各管一层。V1.0 需要在 DSH 发起远控操作时检查授权，也需要由 Windows Host 在产生输入或其他副作用前独立检查。

本次只读核对了 Lazy DSH `8d600a1`、TailRemote `38c2dde`，以及 DSH 锁定的 Harness `0.2.1-rc.5` 中可取得的工具运行时和 MCP 客户端。未找到《Remote Agent V1.0》正文，所以下文的设计冲突以本次任务列出的要求为准。未运行设备或远控测试。 [Lazy DSH 快照](https://github.com/lazy-fur2025/lazy-dsh/tree/8d600a1f2596a315a280a7d9b20cabc716508859) · [TailRemote 快照](https://github.com/LewisOrton/tailremote/tree/38c2dde9fd7676e7f7ddf83206569d984089899f) · [Harness 版本锁定](https://github.com/lazy-fur2025/lazy-dsh/blob/8d600a1/js/engine/package.json#L5-L14)

## 必须回答的问题

| 问题 | 源码结论 |
|---|---|
| 是否存在绕过统一权限检查的工具调用入口？ | **存在不经过同一检查层的执行路径。** 固定步骤自动化直接调用 `CapabilityHub`，不经过 Harness 工具审批。MCP 通过 Harness 执行，但不经过 `CapabilityHub`。现有架构里没有一个覆盖所有副作用的统一入口。这不等于已验证能绕过一个已部署的 Remote Guard。 |
| Full 模式是否能够覆盖独立权限？ | **当前 Full 会自动批准普通审批请求。** `SessionStore.approve()` 的例外只有 `sms_send` 和 `notification_reply`。如果远控确认复用这条通用审批链，Full 会把确认跳过。Full 不会解除设备组限制、Shizuku 系统授权或命令硬拦截，也不应被当成远控授权。 |
| 子智能体是否能继承主会话的远控授权？ | **现有实现会继承根会话的模式和审批归属，但没有独立远控授权可继承。** `plugin-device` 发送给 App 的 `sessionId` 已归一为根会话。若未来只用该字段做授权判断，就无法在最终执行点区分主 Agent 和子 Agent。 |
| MCP 是否可能绕过 Remote Guard？ | **如果 Remote Guard 只在 `CapabilityHub` 或一组远控工具名上检查，就有覆盖缺口。** 已配置的 MCP 工具经过 Harness，但服务端实际动作在 MCP 服务进程执行。按服务开启「调用前询问」也会受 Full 的普通审批逻辑影响。没有发现已接入 TailRemote 的 MCP，因此没有验证实际远控效果。 |
| Windows Host 是否能在执行输入前拒绝未经授权的事件？ | **现有 Host 会拒绝不满足连接认证的请求，也会忽略关闭会话的输入，但未发现针对已连接会话的逐项控制授权。** 数据通道回调处理输入和 SAS 时没有查询只读角色、控制授权或授权到期状态。 |
| TailRemote 是否支持真正的只读会话？ | **在审查的 Windows Host 版本中，未发现 Host 强制的只读会话。** 前端不发送输入只能约束该前端。剪贴板、文件传输和显示控制还走独立 HTTP 路由，必须纳入同一只读策略。 |
| 是否需要修改 TailRemote 上游代码？ | **若 V1.0 直接复用 TailRemote Windows Host 服务 Agent 客户端，需要改 Host 端。** 可以在自有 fork 实现，是否合入上游不影响 V1.0 落地。若改用独立的观测或输入服务，需要由该服务承担 Windows 端授权，并确保 Agent 只持有该服务范围内的权限。 |

## 实际调用链与关键源码

| 链路 | 代码走向和权限检查 |
|---|---|
| **Harness Tool Calling** | Android `SessionStore.prompt()` 先发送权限 preset 和 mode，再发 SDK `session/prompt`。Harness Agent loop 从模型回复取工具调用，交给工具运行时。锁定版 `dsh-tools` 的构建源码 `lib/index.js:3321、3390–3427` 显示 `tools/pre-execute` 后进入工具分派，实际调用定义的 `execute`。上游源码可对照 Agent loop 和 pipeline，文件结构与锁定包不同。 [SessionStore 315–330](https://github.com/lazy-fur2025/lazy-dsh/blob/8d600a1/app/src/main/java/io/github/lazy/dsh/core/session/SessionStore.kt#L315-L330) · [上游 Agent loop 568–575](https://github.com/deepseek-ai/deepseek-harness/blob/9e7a095/packages/core/agent-loop/src/agent.ts#L568-L575) · [上游 pipeline 298–343](https://github.com/deepseek-ai/deepseek-harness/blob/9e7a095/packages/core/tools/src/pipeline.ts#L298-L343) |
| **`plugin-mode` / `plugin-guard`** | `plugin-mode` 按根会话生成作用于 Agent 工具注册表的 deny 列表。`plugin-guard` 处理普通询问、部分自动批准和 Shell 硬拦截。注册到 `ctx.tools.guard()` 的执行后备检查在该版本只复核 `hardlineVerdict`。App 同步 preset 或 mode 出错时记录告警，因此远控授权不能依赖同步成功的假设。 [mode 分类与限制 99–112、262–312](https://github.com/lazy-fur2025/lazy-dsh/blob/8d600a1/js/packages/plugin-mode/index.js#L262-L312) · [guard 437–469](https://github.com/lazy-fur2025/lazy-dsh/blob/8d600a1/js/packages/plugin-guard/index.js#L437-L469) · [SessionStore 499–558](https://github.com/lazy-fur2025/lazy-dsh/blob/8d600a1/app/src/main/java/io/github/lazy/dsh/core/session/SessionStore.kt#L499-L558) |
| **`CapabilityHub` / preset / 子 Agent** | `plugin-device` 将设备风险映射到普通审批，随后通过 `capability/invoke` 发送参数。Hub 检查设备组、会话 mode、规则允许列表和锁屏条件，在调用设备工具前检查取消。`SessionMode` 决定可见工具与初始 preset，普通审批由 `SessionStore` 决定。子 Agent 的审批归根会话，设备调用桥接也使用根会话 ID。 [plugin-device 80–93、190–206、306–320](https://github.com/lazy-fur2025/lazy-dsh/blob/8d600a1/js/packages/plugin-device/index.js#L190-L206) · [CapabilityHub 188–219](https://github.com/lazy-fur2025/lazy-dsh/blob/8d600a1/app/src/main/java/io/github/lazy/dsh/core/capability/CapabilityHub.kt#L188-L219) · [SessionMode 34–75](https://github.com/lazy-fur2025/lazy-dsh/blob/8d600a1/app/src/main/java/io/github/lazy/dsh/core/model/SessionMode.kt#L34-L75) · [SessionStore 641–674](https://github.com/lazy-fur2025/lazy-dsh/blob/8d600a1/app/src/main/java/io/github/lazy/dsh/core/session/SessionStore.kt#L641-L674) · [SDK 子 Agent 路由补丁 24–36、69–89](https://github.com/lazy-fur2025/lazy-dsh/blob/8d600a1/js/patches/08-sdk-approval-user-questions.patch#L69-L89) |
| **MCP 注册与执行** | `McpConfig` 生成 `@deepseek-ai/dsh-mcp-client` 配置，支持 Streamable HTTP 和 stdio。锁定版客户端 `lib/index.js:129–153` 执行 `listTools`、注册 `mcp__…`、调用 `client.callTool`。`plugin-mode` 将其归为 `extensions`，`plugin-guard` 有按服务的可选询问。 [McpConfig 138–200](https://github.com/lazy-fur2025/lazy-dsh/blob/8d600a1/app/src/main/java/io/github/lazy/dsh/core/extensions/McpConfig.kt#L138-L200) · [扩展工具分类与询问 169–179](https://github.com/lazy-fur2025/lazy-dsh/blob/8d600a1/js/packages/plugin-extensions/index.js#L169-L179) · [上游 MCP 工具实现 194–277](https://github.com/deepseek-ai/deepseek-harness/blob/9e7a095/packages/mcp/mcp-client/src/tools.ts#L194-L277) |
| **Automation 后台执行** | `RuleMonitorService` 和 `TriggerReceiver` 提供事件，`TriggerHub` 匹配条件，创建 `auto_…` 会话。`Steps` 直达 Hub，`Agent` 走 `SessionStore.prompt()`。Hub 检查自动化的设备工具名单。Agent 路径的普通审批检查出现在 `approve()`，所以不能据此推断所有不触发审批的引擎工具也受该名单约束。`RuleValidation` 接受引擎工具名，并把固定步骤的工具并入名单。 **直接启动 TailRemote 未见现成入口，间接启动的可能性取决于已安装 App、扩展、规则和 Host 连接条件。** [RuleMonitorService 33–106](https://github.com/lazy-fur2025/lazy-dsh/blob/8d600a1/app/src/main/java/io/github/lazy/dsh/core/trigger/RuleMonitorService.kt#L33-L106) · [TriggerHub 192–215](https://github.com/lazy-fur2025/lazy-dsh/blob/8d600a1/app/src/main/java/io/github/lazy/dsh/core/trigger/TriggerHub.kt#L192-L215) · [RuleValidation 72–86](https://github.com/lazy-fur2025/lazy-dsh/blob/8d600a1/app/src/main/java/io/github/lazy/dsh/core/trigger/RuleValidation.kt#L72-L86) |
| **Shell / Shizuku** | 引擎的 Shell 工具受 guard 检查，Android 配置明确采用应用层审批，未配置 OS 沙箱。`adb_shell` 经引擎检查、设备桥和 `SystemTools`，再经 `ShizukuShell` 调用 `ShellUserService` 的 `sh -c`。`adb_shell` 对直接规则步骤有显式阻断。专用设备工具也可内部调用 Shizuku，这些内部动作不会各自再经过一次 Harness Tool Calling。 [Android 引擎配置 18–38](https://github.com/lazy-fur2025/lazy-dsh/blob/8d600a1/js/packages/bundle-android/cordis.patch.yml#L18-L38) · [SystemTools 381–392](https://github.com/lazy-fur2025/lazy-dsh/blob/8d600a1/app/src/main/java/io/github/lazy/dsh/core/capability/tools/SystemTools.kt#L381-L392) · [ShizukuShell 39–68](https://github.com/lazy-fur2025/lazy-dsh/blob/8d600a1/app/src/main/java/io/github/lazy/dsh/core/platform/ShizukuShell.kt#L39-L68) · [ShellUserService 44–61](https://github.com/lazy-fur2025/lazy-dsh/blob/8d600a1/app/src/main/java/io/github/lazy/dsh/core/platform/ShellUserService.kt#L44-L61) |
| **Android 屏幕与独立屏** | `AgentScreen` 按会话管理 Shizuku 虚拟屏。`ScreenTools` 读取无障碍树或画面，执行动作时可用无障碍或 Shizuku。独立屏不可用时，部分路径会回退到用户主屏。若 V1.0 把指定屏幕当成授权边界，目标丢失时必须拒绝操作。 [AgentScreen 124–175](https://github.com/lazy-fur2025/lazy-dsh/blob/8d600a1/app/src/main/java/io/github/lazy/dsh/core/capability/AgentScreen.kt#L124-L175) · [ScreenTools 365–449](https://github.com/lazy-fur2025/lazy-dsh/blob/8d600a1/app/src/main/java/io/github/lazy/dsh/core/capability/tools/ScreenTools.kt#L365-L449) |
| **Windows Host 输入** | Host 先做 Tailnet 或 Direct 连接认证，`/api/offer` 创建 `Session`。浏览器创建输入和鼠标数据通道。`Session` 回调分派到 `Input::receiveBinary` / `receive`，最终走 `SendInput`。SAS 有单独的服务调用分支，因此只在 `SendInput` 前设门禁也不够。HTTP 剪贴板、传输、显示等路由同样要覆盖。 [HostAuth 248–278](https://github.com/LewisOrton/tailremote/blob/38c2dde/windows/host/HostAuth.cpp#L248-L278) · [HostSessionRoutes 145–186](https://github.com/LewisOrton/tailremote/blob/38c2dde/windows/host/HostSessionRoutes.cpp#L145-L186) · [Web Session 313–317](https://github.com/LewisOrton/tailremote/blob/38c2dde/web/session.js#L313-L317) · [Session 155–199](https://github.com/LewisOrton/tailremote/blob/38c2dde/windows/host/rtc/Session.cpp#L155-L199) · [Input 135–143](https://github.com/LewisOrton/tailremote/blob/38c2dde/windows/host/rtc/Input.cpp#L135-L143) · [HTTP 剪贴板及文件路由 414–571](https://github.com/LewisOrton/tailremote/blob/38c2dde/windows/host/HostSessionRoutes.cpp#L414-L571) |

## 已确认冲突与建议修改文件

1. **远控授权不能复用 Full、普通 `AllowSession` 或工具可见性。** 新增独立远控授权记录，区分调用 Agent、根会话、目标 Host、目标屏幕、允许动作和有效期。未知身份、撤销或证据缺失时拒绝。建议新增独立的授权组件，并接入 `SessionStore.kt`、`CapabilityHub.kt`、`plugin-device/index.js` 和 `plugin-guard/index.js`。`SessionMode.kt` / `plugin-mode/index.js` 负责产品入口和工具可见性。
2. **子 Agent 和后台规则不能靠已有根会话或规则名单自动获得控制权限。** 桥接保留真实调用方身份。V1.0 若只允许交互式远控，后台拒绝应同时覆盖规则创建校验、运行时和最终授权检查。建议修改 `TriggerHub.kt`、`RuleValidation.kt`；`McpConfig.kt` 和 `plugin-extensions/index.js` 用于收紧受管远控连接的配置与可见范围。
3. **Windows 端要在副作用发生前强制只读。** 建议修改 `windows/host/HostSessionRoutes.cpp`、`rtc/Session.{h,cpp}` 和 `rtc/Input.{h,cpp}`，在会话建立时绑定角色，并让数据通道、SAS 和 HTTP 副作用路由使用同一策略。还需审查 `HostRoutes.cpp` 的显示及管理路由。`web/session.js` 可同步展示会话权限。
4. **授权目标不可静默切换。** Android 若提供受限的独立屏观察或控制，建议在 `AgentScreen.kt` 和 `ScreenTools.kt` 为此类调用使用严格目标解析。Windows 会话的显示切换也应重新检查授权范围。

## 尚未验证

- V1.0 正文、计划部署的 TailRemote tag 或 fork、实际 Windows 安装模式，以及 DSH 到 Host 的客户端接入方式。
- 当前打包 APK 的全部锁定依赖与源码映射，尤其是 SDK / Agent loop 的构建产物。本次以可见 Android 补丁、已读锁定包及明确标注的 Harness 上游源码交叉核对。
- 子 Agent 嵌套、父会话退出、授权撤销与排队输入之间的竞态；各类后台触发器和扩展组合下的实际行为；Windows 锁屏、服务模式和真实管理路由的运行结果。
- 实际环境中是否配置了任何可以间接触达 TailRemote 的 MCP、插件或浏览器路径。源码可识别授权覆盖范围，不能证明特定设备已具备这些连接条件。

## Phase 1 测试建议

| 层级 | 验收重点 |
|---|---|
| DSH 单元测试 | 对 `ReadOnly` / `Ask` / `Full` 分别验证无远控授权、只读授权、有效控制授权、撤销、过期、错误 Host 和错误屏幕。覆盖主 Agent、子 Agent、缺失身份、固定步骤和后台 Agent。断言拒绝发生在发出副作用请求之前。 |
| Harness / Android 集成测试 | 使用假的 Windows Host 和 MCP 服务，分别走正常工具调用、设备 bridge、MCP 和两类自动化。验证 Full、工具动态注册或重连、取消、App 权限同步失败和独立屏丢失均不会扩大授权。 |
| Windows 单元测试 | 扩展 `windows/tests/test_input.cpp` 的输入记录 sink。验证只读、失效和撤销的会话在输入链及 SAS 分支均不会产生系统动作，并验证撤销会清理已按下的键或按钮。对 HTTP 路由用假的剪贴板、文件和显示后端做同样的无副作用断言。 [现有记录 sink](https://github.com/LewisOrton/tailremote/blob/38c2dde/windows/tests/test_input.cpp#L30-L76) |
| 端到端集成测试 | 在获批的隔离环境中验证：只读会话仍能接收画面；允许控制后仅对授权目标生效；降级、撤销、断线重连或会话切换后，旧授权不能再产生输入或其他副作用。 |

**Phase 0 到此停止。** 没有修改文件或配置，没有创建分支、提交或 PR。等待项目负责人批准 Phase 1。
