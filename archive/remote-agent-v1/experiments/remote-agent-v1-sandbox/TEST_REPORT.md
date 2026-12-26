# Phase 1B-Sandbox 测试报告

独立原型和执行脚本见 [README](README.md)。范围包括 IA2-B1～B3 的实验室证据。Windows 实验环境报告为 NT 10.0.26300 x64、.NET 10.0.15。Android 为独立 AOSP 35 x86_64 模拟器，专用 ADB，无默认网络路由。只使用临时实验签名、合成包和固定测试标记。

## A. 已通过的模拟测试

| 编号 | 环境 | 输入 | 预期 | 实际 | 结果 | 证据 |
| --- | --- | --- | --- | --- | --- | --- |
| P4-RC01 | Windows / 记录夹具 | 取出普通包后先撤销 | R 后 0 提交 | R 生效，C=0 | PASS | [JSON 记录](evidence/windows-results.json) |
| P4-RC02 | Windows / 记录夹具 | 先提交普通包再撤销 | 只允许 R 前单次提交 | C=1，R 后 0 | PASS | [JSON 记录](evidence/windows-results.json) |
| P4-RC03 | Windows / 记录夹具 | 两线程竞争，64 次 | 每次 R 后 0 提交 | R 先发生或无 C=5，C 先发生=59，R 后 C=0 | PASS | [JSON 记录](evidence/windows-results.json) |
| P4-RC04 | Windows / 记录夹具 | 编码前、后及入队工作 | 无新编码、入队或提交 | 三处均拒绝，队列清空 | PASS | [JSON 记录](evidence/windows-results.json) |
| P4-RC05 | Windows / 记录夹具 | 已有历史且 RTX 待发 | RTX 不发，清缓存 | 前序普通 C=1，RTX C=0，缓存为零 | PASS | [JSON 记录](evidence/windows-results.json) |
| P4-RC06 | Windows / 记录夹具 | 撤销请求与断连并发 | 前序单次完成，随后禁止 | 先前 C=1，断连后 0 | PASS | [JSON 记录](evidence/windows-results.json) |
| P4-RC07 | Windows / 记录夹具 | R 后销毁前终止自有子进程 | 旧进程退出，新进程不接受旧代次 | 已观测 R，子进程被终止，新应用进程拒绝旧上下文 | PASS | [JSON 记录](evidence/windows-results.json) |
| P4-RC08 | Windows / 记录夹具 | 旧代次、截止、模拟路径变更 | 旧对象、过期与改地址不发送 | 三种失效均拒绝 | PASS | [JSON 记录](evidence/windows-results.json) |
| P2-H01 | Windows / 记录夹具 | 双端审批及状态转换 | 按序进入终态 | Pending→Issued→Active→Revoking→Revoked | PASS | [JSON 记录](evidence/windows-results.json) |
| P2-H02 | Windows / 记录夹具 | 同证书双连接和授权重放 | 拒绝跨对象和旧上下文 | 同证书跨连接依旧拒绝，挑战不重复使用 | PASS | [JSON 记录](evidence/windows-results.json) |
| P2-H03 | Windows / 记录夹具 | 假时钟期限与活性挑战 | 截止即失效，挑战只用一次 | 60 秒审批、15 秒激活、6 秒活性和 300 秒硬截止通过 | PASS | [JSON 记录](evidence/windows-results.json) |
| P2-H04 | Windows / 记录夹具 | 128 个权限子集及非原生来源 | 仅 CONNECT 能进入审批 | 共 128 组合，唯一仅 CONNECT 通过 | PASS | [JSON 记录](evidence/windows-results.json) |
| P2-H05 | Windows / 记录夹具 | 断连、故障、Host 重启 | 异常后不可复活 | 断开/失败终止，重启无原授权 | PASS | [JSON 记录](evidence/windows-results.json) |

## B. 已通过的真实平台隔离测试

| 编号 | 环境 | 输入 | 预期 | 实际 | 结果 | 证据 |
| --- | --- | --- | --- | --- | --- | --- |
| P4-OS01 | Windows / 回环 | 实际 UDP，先发一包，普通和 RTX 待发 | R 后 Socket.Send 为 0，接收端只见前序包 | 前序 1 次、R 后 0 次。只收到前序合成包 | PASS | [JSON 记录](evidence/windows-results.json) |
| P4-OS02 | Windows / 回环 | 实际 UDP，20 次并发 | 系统调用、接收与顺序一致 | 先发=20，不发=0，R 后调用=0 | PASS | [JSON 记录](evidence/windows-results.json) |
| P3-W01 | Windows / 回环 | 短期 P-256 测试证书正例 | 双向证书通过、TLS 1.3、无观察到的 PSK 或 early-data | TLS_AES_256_GCM_SHA384；P-256 双向认证和标记成功；观察到 PSK=0、early-data=0 | PASS | [JSON 记录](evidence/windows-results.json) |
| P3-W02 | Windows / 回环 | 错误服务端证书指纹 | 命中服务端 pin 拒绝 | 客户端验证点到达，应用交互拒绝 | PASS | [JSON 记录](evidence/windows-results.json) |
| P3-W03 | Windows / 回环 | 未登记客户端证书 | 证书已呈现，服务端拒绝 | 服务端验证点到达，应用交互拒绝 | PASS | [JSON 记录](evidence/windows-results.json) |
| P3-W04 | Windows / 回环 | 缺客户端证书 | 服务端确认无证书并拒绝 | 服务端观察到缺证书，拒绝应用交互 | PASS | [JSON 记录](evidence/windows-results.json) |
| P3-W05 | Windows / 回环 | Host IP SAN 不符 | 客户端 SAN 拒绝 | 证书固定正确但名称不匹配，拒绝应用交互 | PASS | [JSON 记录](evidence/windows-results.json) |
| P3-W06 | Windows / 回环 | 同证书建立两条新 TLS 连接 | 两次新握手，拒绝复用原授权 | 两次完整握手样本，旧会话授权拒绝 | PASS | [JSON 记录](evidence/windows-results.json) |
| I06-A | AOSP 35 | Broker 中生成 P-256 别名，内部不同进程自检 | 私钥不可导出。同 UID 对照可做固定签名 | Broker 自检、同 UID、不同 PID 及固定签名均为 true | PASS | [Android 日志](evidence/android-isolation.log) |
| I06-B | AOSP 35 | Engine 和 Outsider 查自己的 alias 与私有服务 | UID 独立，查不到密钥，不能绑定私有服务 | Broker 10148、Engine 10149、Outsider 10150。两负例均拒绝 | PASS | [Android 日志](evidence/android-isolation.log) |
| I06-C | AOSP 35 | 同签名登记包与未登记包发起 Binder 查询 | Engine 仅静态查询成功，Outsider 拒绝 | Engine allowed=true，Outsider rejected=true。未注册事务均拒绝 | PASS | [Android 日志](evidence/android-isolation.log) |

## C. 尚未验证的底层能力

| 编号 | 环境 | 输入 | 预期 | 实际 | 结果 | 证据 |
| --- | --- | --- | --- | --- | --- | --- |
| P3-A01 · 跨平台 | AOSP 35 Conscrypt + Windows Schannel，专用回环转发 | Broker Keystore 测试证书，两次应为新 TLS 1.3 双向握手 | 双方验证固定证书、收发标记，且无 PSK / early-data | 首次 ClientHello / ServerHello 已出现，双方在握手过程中报告 EOF，Windows 未到达客户端证书校验。第二次握手未执行 | FAIL | [Windows 互通记录](evidence/android-interop-failure.json) · [Android 端](evidence/android-tls-probe.log) |
| IA2-B1 / B3-08 | 当前 TailRTC `f35f252` 静态复核 | 普通、RTX、ICE 改地址及缓存源路径 | 实际库全部最终出口纳入同一 R/C | 公共接口未提供可证明的门禁，未运行库 | NOT RUN | [当前源码对照](ARCHITECTURE.md) |
| B1-04 部署项 | 实体/受管 Android | Accessibility、FloatingBall、采集、Shizuku 和系统级确认保护 | 二次采集出口全部为零 | 无实际画面，无设备策略或硬件隔离验收 | NOT RUN | [已知限制](SECURITY_LIMITATIONS.md) |
| IA2-B3 的部署项 | 隔离平台后续环境 | 休眠、回拨、故障调度和正式控制流背压 | 当前授权按实际截止关闭 | 假时钟已验，物理休眠、平台计时、WSS 背压及正式服务 KSP 未验 | NOT RUN | [已知限制](SECURITY_LIMITATIONS.md) |
| IA2-C1 / IA2-C2 | 部署前环境 | 真实目标的旧路由隔离 / 防火墙和配置漂移 | 不可达，证据失效会关闭 | 未连接真实 Host，未改服务配置 | NOT RUN | [实施计划](IMPLEMENTATION_PLAN.md) |

## D. 已发现的阻塞与执行偏差

- **TailRTC 最终提交接口。** 在当前提交的公开 API 内仍无法证明能拦截普通、RTX、缓存和 ICE 地址替换。真实媒体验证仍阻塞，`REMOTE_VIEW` 保持关闭。
- **Conscrypt ↔ Schannel 互通。** 基础转发在同一连接完成两轮合成标记交换。TLS 双方 Hello 可见，Android 记录选择了测试证书，Windows 未到达客户端证书验证回调。修正资源打包、Windows 证书上下文及 Android 套接字方式后仍在握手期 EOF。未定位是 TLS 提交还是转发对该次握手的中断，证书信任检查未放宽。 [Android 端证据](evidence/android-tls-probe.log)
- **已处理的夹具问题。** 默认执行环境 TCP 回环被拒，UDP 收包不符。仅为回环测试取得进程权限后重跑，未改断言。Schannel 不接受最初纯内存叶证书密钥句柄，改用处置后清理的用户范围短期密钥。最早的证书负例在错误阶段终止，不作证据。
- 独立审查只接收本目录已归档结果。要求可复核的用例编号、平台限制和条件缺口维持原义。生产代码、现有配置及十份 Phase 1A 历史文档均保持原样。
