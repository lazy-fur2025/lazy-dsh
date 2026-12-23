# IA-1B-01 · TLS 1.3 专项诊断矩阵

**结论：已确认根因，使用独立 Android Keystore TLS 专用测试密钥后互通通过。** 原 P3-A01 的 APK 把测试密钥的授权摘要限为 SHA-256。Conscrypt 的 P-256 本地签名适配器已经计算摘要，调用 Keystore 时需要对该摘要执行 `NONEwithECDSA`。原密钥在该操作返回 `INCOMPATIBLE_DIGEST`，原握手在 Windows 客户端证书验证之前终止。对照维持 TLS 1.3 和验签策略。 [Android Keystore 摘要授权](https://developer.android.com/reference/android/security/keystore/KeyGenParameterSpec.Builder#setDigests(java.lang.String...)) · [Conscrypt 签名入口](https://github.com/google/conscrypt/blob/master/common/src/main/java/org/conscrypt/CryptoUpcalls.java#L62-L65) · [AOSP 运行日志](evidence/r1/android-tls-matrix.log)

## 环境及变量

AOSP 35 x86_64 专用模拟器，Conscrypt 提供者 `AndroidOpenSSL`。Windows 通过 .NET 10.0.15 使用 Schannel，目标是 Windows NT 10.0.26300。正向组共用临时 CA、同一服务端证书、客户端证书主题和 Client Authentication EKU、Digital Signature 用途、信任链校验、双端证书固定、SAN 核对及允许套件。Android 内存私钥仅留于 Broker 进程。Windows 为各公钥签发同模板的短期证书，按各自叶证书固定。叶公钥、序列号、签名和各组动态端口因此不同。

## A · Android 签名能力与密钥来源

| 对照密钥 | `SHA256withECDSA` | `NONEwithECDSA` 对预计算的 32 字节摘要 | 说明 |
| --- | --- | --- | --- |
| 原 Android Keystore `PURPOSE_SIGN` / SHA-256 | 签名并验证成功 | 失败，`InvalidKeyException → KeyStoreException INCOMPATIBLE_DIGEST (-13)` | 保留原 alias 作为对照。 |
| 进程内临时 P-256 | 签名并验证成功 | 签名并验证成功 | 只用于定位故障。无持久化、导出或生产替代。 |
| 独立 Keystore TLS 专用 alias | 签名并验证成功 | 签名并验证成功 | 整体仍为 P-256、`PURPOSE_SIGN`、非导出。该 alias 允许 Conscrypt 提交预计算的摘要，未增加任意签名 IPC。 |

## A/B · 密钥与 Windows 证书配置交叉对照

| 编号 | Android 密钥 | Schannel 传入证书 | 实际结果 |
| --- | --- | --- | --- |
| `B-context-original` | 原 Keystore | `ServerCertificateContext(offline: true)` | FAIL。Android 先验证 Host 固定证书并选择客户端证书，随后观察到本机 ECDSA 签名失败。Windows 在客户端验证回调前 EOF。 |
| `B-direct-original` | 原 Keystore | `ServerCertificate` | FAIL。同一阶段及异常链，切换传参方式不能解决原失败。 |
| `A-context-memory` | 临时内存 | `ServerCertificateContext(offline: true)` | PASS。双方证书校验及固定检查通过，完成合成标记收发。 |
| `A-direct-memory` | 临时内存 | `ServerCertificate` | PASS。同一合成标记交互通过。 |

同一密钥分别比较两种 Windows 证书选项，同一 Windows 选项下分别比较两种密钥来源。`offline: true` 在本样本中可成功协商，已排除为这次签名不兼容所需的条件。叶证书及固定值只随对应身份变化，未允许信任任意证书。 [离线证书上下文接口](https://learn.microsoft.com/en-us/dotnet/api/system.net.security.sslstreamcertificatecontext.create?view=net-10.0) · [Windows 分组记录](evidence/r1/windows-tls-matrix.json)

### 阶段、Record 与 Alert

原 Keystore 两组的客户端可见记录只到 `handshake`，服务端观察到 `handshake → change_cipher_spec → application_data_outer`。内存和修复后的正例向两端推进至加密的外层 `application_data`，收到 TLS 应用标记，服务端验证回调、链和 pin 都有证据。失败链分别在 Android 和 Windows 日志保留。

明文 Alert 在这些记录样本中未观察到。错误客户端证书例从 Android 的 TLS 栈看到 `TLSV1_ALERT_UNKNOWN_CA`，Windows 的应用实际记录为「链有效，固定值不匹配」。错误服务器证书例在 Android 明确触发固定值拒绝，Windows 收到认证异常。TLS 1.3 在 ServerHello 后加密内部握手和 Alert，外层记录类型不等于业务数据。无解密/密钥记录的情况下，内部 Alert 未能判明的组按不可观测登记。截断或无法识别的尾部只标记状态。 [TLS 1.3 Alert 与记录层](https://datatracker.ietf.org/doc/html/rfc8446#section-5) · [Android 异常链](evidence/r1/android-tls-matrix.log) · [Windows 可见 Record 序列](evidence/r1/windows-tls-matrix.json)

## C · 传输层排除

| 环境 | 输入与预期 | 实际及状态 |
| --- | --- | --- |
| 无外部默认路由 AVD，专用 `adb reverse` | 两次独立映射。每次每方向三块 32 KiB，检查字节和移除后映射 | PASS，两轮完整，撤销映射后为 0。TLS 八组使用的八条映射也全部移除。 [传输复测](evidence/r1/reverse-transport.json) · [映射生命周期](evidence/r1/reverse-lifecycle.log) |
| 第二个弃置 AVD，QEMU `restrict=on`、单一 `guestfwd` 到 Windows `127.0.0.1` | 禁绝可路由默认网络且不创建 ADB 映射。检查双向 98,304 字节 | PASS。Windows 核对三个完整块，Android 实测收到 98,304 字节，反向映射为零。此项只提供传输证据。 [隔离对照](evidence/r1/guestfwd-transport.json) · [QEMU 限制及 guestfwd 语义](https://www.qemu.org/docs/master/system/invocation.html) |
| 相同 QEMU 路径的应用层 TLS 对照 | Broker 使用同一证书策略连接独立转发 | 未完成。八组 Android 在认证阶段超时，Windows 未生成完整矩阵。测试未扩大接口暴露，不能把此组算作 TLS 互通通过。 [独立对照失败证据](evidence/r1/guestfwd-tls-incomplete.log) |

原故障和修复已经在同一 `adb reverse` 路径内复现。在独立签名测试中不需要网络即可得到同一 Keystore 限制，且传输路径不变时替换为兼容的签名授权即可通过。当前足以排除 `adb reverse` 作为 P3-A01 这一故障的必要条件。QEMU 路径的应用 TLS 超时原因仍未定位。

## D · 恢复 Keystore 后的验收

| 检查 | 实际证据 | 结果 |
| --- | --- | --- |
| TLS 1.3 双向证书验证、固定值和合成标记 | 两条新连接均由 `AndroidOpenSSL` 与 Schannel 协商 `TLS_AES_256_GCM_SHA384`。Android Host SAN/证书链及 pin 验证成功。Windows 见客户端证书且登记链与 pin 通过。 | PASS |
| 0-RTT 与会话恢复 | 每次新建客户端 TLS 上下文，禁用 session tickets。Schannel 设置 `AllowTlsResume=false`。两条连接双向的 Hello 都无 PSK 或 early-data，均再次运行证书验证。 | PASS，本夹具样本 |
| 错误客户端证书 | 同一 Keystore 私钥，使用同 CA 签发但未登记的另一叶证书。Windows 明确观察到链通过、pin 不匹配，应用标记往返被拒绝。 | PASS，按预期拒绝 |
| 错误服务端固定值 | 服务端证书与传输不变，Android 预期固定值故意错误。链核对后清楚记录 pin 拒绝，未交换标记。 | PASS，按预期拒绝 |
| 断连后旧授权 | 第一条状态为 `Disconnected`。第二条连接重新双向验证后已提出新的本地夹具授权，两条连接均拒绝旧引用，新授权可激活。 | PASS |

[Windows 证据](evidence/r1/windows-tls-matrix.json) · [Android 证据](evidence/r1/android-tls-matrix.log)

当前验证限本机 AOSP 模拟器和 Schannel 测试身份。实体硬件 Keystore、Windows 服务密钥保护、生产配置与独立 QEMU 路径上的应用 TLS 不在通过范围内。
