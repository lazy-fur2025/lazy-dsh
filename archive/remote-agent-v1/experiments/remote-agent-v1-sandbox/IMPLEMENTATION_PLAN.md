# Phase 1B-Sandbox 实施计划

## 依据与起始状态

已核对 [IA2 独立审计](../../outputs/remote-authorization-phase-1a/PHASE_1A_INDEPENDENT_AUDIT_R2.md)、[MVP 规范](../../outputs/remote-authorization-phase-1a/REMOTE_AGENT_V1_MVP_SPEC.md)、[MVP 线协议](../../outputs/remote-authorization-phase-1a/REMOTE_AUTH_PROTOCOL.md#mvp-wire) 和 [测试计划](../../outputs/remote-authorization-phase-1a/REMOTE_PROTOCOL_TEST_PLAN.md#mvp-tests)。IA2 通过设计审查并建议隔离试验，生产启用门槛仍然有效。

| 检查 | 开始时的证据 |
| --- | --- |
| Lazy DSH | GitHub 默认分支 `main` 指向 `8d600a1f2596a315a280a7d9b20cabc716508859`，与此前审计一致。 [当前基准](https://github.com/lazy-fur2025/lazy-dsh/commit/8d600a1f2596a315a280a7d9b20cabc716508859) |
| TailRemote | GitHub 默认分支 `main` 指向 `f35f2523b973c085f096e1505306072e11428e99`，与 IA2 的 `38c2dde` 不同。按新提交重查公共回调、发包和 ICE 更新。 [当前基准](https://github.com/LewisOrton/tailremote/commit/f35f2523b973c085f096e1505306072e11428e99) |
| 本地 Git | 当前目录没有 Git 元数据。`<DSH>` 和 `<TailRemote>` 不存在。已知本地源码快照无 `.git`，因此无法证明用户本地分支或未提交变更，未使用这些快照写入或构建。GitHub 分支结果只代表核对时的远端。 |
| 工具与隔离 | 可用 Windows 原生 .NET 与 Python。检查到 ADB 工具和 JDK，未确认有完整 Android SDK、专用模拟器或隔离 VM。不会查询或连接物理设备。现有审计与 Phase 1A 文档先保存 SHA-256，结束时复核。 |

## 修改范围与模块

| 模块 | 文件范围 | 验证策略 |
| --- | --- | --- |
| P4 优先 | `windows/MediaFence.cs`、测试夹具 | 用同一个同步域排序 R 与最终发送。普通与 RTX 复用提交点。先用记录 sink 驱动确定性顺序和异常，再用进程内、操作系统分配端口的 IPv4 回环数据报 socket 测自有发送器的调用与收包。没有桌面、编码器、真实媒体或 TailRTC 执行。 |
| P2 模拟 Host | `windows/AuthorizationHost.cs`、测试夹具 | 内存状态表、原连接对象、Host 代次、一次性挑战、双端同意替身、单调截止、撤销及重放的正负例。仅模拟 CONNECT，不授予 VIEW。Windows 不安装服务、不加载生产协议或配置。 |
| P3 TLS | `windows/TlsLab.cs` 和 Android 专用试验入口 | Schannel 通过 .NET `SslStream` 跑测试证书的本机回环正负例，分别检查协商、链/用途/指纹、完整握手和断线后对象失效。准备 Android Conscrypt / Keystore 的测试端和单独的隔离互通步骤。Windows 双端或本地设置不能算 Android 互通结果。 |
| P1 Android | `android/` 下的独立 Broker 与 Engine 测试 APK、构建和平台用例 | Broker 自己持有 Android Keystore P-256 测试别名。独立进程同 UID 对照；同签名跨 UID 测试 APK 验证访问失败。Binder 上只给固定可用性查询，校验调用身份、包和签名。授权仅由 Broker 原生按钮触发。输出或未运行结论按平台条件记录。 |
| 审查材料 | 本目录下五份 Markdown、自动脚本及 `evidence/` | 每例记录输入、环境、期望、实际、状态与证据。区分记录 sink、真实回环系统调用和生产库能力。 |

## 隔离与回滚

只在新建的 `experiments/remote-agent-v1-sandbox/` 写文件。生成物和临时状态放入本目录 `.local/`。运行默认只用内存或当前测试进程自己的 `127.0.0.1` / 系统分配端口，不接受外部地址，不访问真实 Host、Tailnet、ADB 物理设备、生产凭据或模型。所有套接字和子进程用尽即关闭。Android 资产单独标识，后续只在专用仿真环境使用。不会修改已有分支、索引、审计、生产配置或代码。

回滚范围为此独立目录。关闭仍在运行的实验进程后，可归档或移除该目录。若以后在专用模拟器安装实验 APK，只清除该模拟器或其中的实验包、临时密钥和反向端口映射。无需还原 Lazy DSH、TailRemote、系统服务或防火墙。

## 尚未解决的风险

- 已知 TailRTC 公共接口未证明可以在普通发送、RTX 和地址替换前纳入同一个最终门禁。自有发送器的结果单独记载。
- Android SDK、隔离模拟器、系统级二次采集策略、Conscrypt ↔ Schannel、CNG/Keystore 密钥互通和 Native UI 的设备实测取决于可用夹具。缺证据标为未验证。
- Windows 的循环连接只证明试验端，本地服务、ActiveStore/Tailnet 及专用部署漂移属于 IA2-C，当前不会操作真实环境。
- 进程硬退出可能来不及产生 R 日志。用实际子进程退出、外部记录和重启代次分别判断，不把进程消失当作撤销 ACK。OS 接收的数据不能撤回，也没有硬实时运行保证。
