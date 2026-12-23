# Sandbox 架构

此目录是独立实验。唯一测试网络数据是 TLS 一字节标记与 UDP 四字节合成包。没有生产协议路由、画面获取与交付、键鼠、剪贴板、文件、远程应用控制或模型调用。 [IA2 审计](../../outputs/remote-authorization-phase-1a/PHASE_1A_INDEPENDENT_AUDIT_R2.md) · [MVP 线协议](../../outputs/remote-authorization-phase-1a/REMOTE_AUTH_PROTOCOL.md#mvp-wire)

| 模块 | 结构 |
| --- | --- |
| Android Broker APK | 独立应用 ID/UID。前台原生按钮决定触发。使用不可导出的 Android Keystore P-256 测试密钥。`:same_uid_test` 服务不同进程、同 UID、不导出，仅自检固定消息，返回 UID、PID 和布尔状态。 |
| Android Engine、Outsider | 两个独立 UID，与 Broker 使用同一短期 APK 签名以固定测试变量。分别检查自己的 Keystore 和对 Broker 私有 Binder 的访问。公开 Binder 同步校验调用 UID、Android 用户、实际包名、当前签名及共享 UID 元数据。它只返回静态 `SANDBOX_ONLY`。 |
| Windows 授权表 | 内存状态替身。实际连接对象、Host 代次、一次性挑战、双端确认替身和修订号共同约束 CONNECT。单调假时钟负责授权与活性截止。没有 WSS、服务安装或生产路径。 |
| 撤销发送器 | 普通与 RTX 提交使用同一个临界区，与撤销线性排序。队列与历史在 R 处失效。已取的包在最终提交前重检所属媒体对象。记录型 sink 可控制先后与竞争。另一实现使用单次、同步、非阻塞的 Windows 回环 `Socket.Send`。 |
| TLS 互通夹具 | Windows 双端 `SslStream` 使用 Schannel、独立 P-256 测试 CA、证书固定和显式验证。Android 测试包用 Conscrypt 与 Keystore，限定到模拟器本机回环。Windows 实验仅绑定 `127.0.0.1` 临时端口。Android 所用 ADB reverse 仅属于专用测试模拟器并在测试后移除。 |

```mermaid
sequenceDiagram
    participant T as 普通或 RTX 测试线程
    participant G as 同一提交门禁
    participant S as 记录或回环发送
    participant R as 撤销线程
    T->>G: 带媒体代次的候选包
    alt C 先取得门禁
        G->>S: 单次有限的最终提交 C
        R->>G: 生效 R 并清空队列和历史
    else R 先取得门禁
        R->>G: 生效 R 并清空队列和历史
        G-->>T: 拒绝，最终提交数为零
    end
    T->>G: 普通包或 RTX 晚到
    G-->>T: 当前对象已封禁
```

TLS 测试只解析本夹具握手的公开 hello 元数据，记录 PSK 和 early-data 是否出现。原始握手、私钥材料和签名不会写入证据。Windows 临时测试证书不会写入系统信任存储，Schannel 使用用户范围短期密钥并随证书对象处置。

## TailRTC 当前实现

在 `f35f2523b973c085f096e1505306072e11428e99` 仍只能从公开接口观察上层状态、入队和销毁。普通发送与 RTX 分别调用 `tailrtc_sendto`，ICE 可以更新已验证的远端绑定。未发现可从现有公开接口把这些出口统一排序到 Host 授权撤销的机制。当前提交未被编译到原型或进行实际媒体试验。 [tailrtc.h:18–30](https://github.com/LewisOrton/tailremote/blob/f35f2523b973c085f096e1505306072e11428e99/tailrtc/include/tailrtc.h#L18-L30) · [tailrtc.h:162–177](https://github.com/LewisOrton/tailremote/blob/f35f2523b973c085f096e1505306072e11428e99/tailrtc/include/tailrtc.h#L162-L177) · [普通发包 tailrtc_media.c:596–638](https://github.com/LewisOrton/tailremote/blob/f35f2523b973c085f096e1505306072e11428e99/tailrtc/src/tailrtc_media.c#L596-L638) · [RTX tailrtc_media.c:283–293](https://github.com/LewisOrton/tailremote/blob/f35f2523b973c085f096e1505306072e11428e99/tailrtc/src/tailrtc_media.c#L283-L293) · [ICE tailrtc_transport.c:525–540](https://github.com/LewisOrton/tailremote/blob/f35f2523b973c085f096e1505306072e11428e99/tailrtc/src/tailrtc_transport.c#L525-L540)
