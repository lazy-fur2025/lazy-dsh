# Phase 1B-R1 证据索引

| 文件 | 对应记录 |
| --- | --- |
| [android-tls-matrix.log](android-tls-matrix.log) | 原 Keystore、内存、TLS 专用别名的固定测试签名结果，八轮握手和 Android 异常链。 |
| [windows-tls-matrix.json](windows-tls-matrix.json) | 八轮实际 Schannel 验证、记录类型及 Hello 摘要。 |
| [reverse-lifecycle.log](reverse-lifecycle.log) · [reverse-transport.json](reverse-transport.json) | TLS 转发生命周期及独立传输完整性。 |
| [guestfwd-transport.json](guestfwd-transport.json) · [guestfwd-tls-incomplete.log](guestfwd-tls-incomplete.log) | 独立 QEMU 网路下合成流通过、应用 TLS 未完成的结果。 |
| [p4-os03.json](p4-os03.json) | 220 次真实回环逐次记录，包含普通发送、模拟 RTX、R/C 时间顺序与接收端计数。 |

日志中保留公共握手元数据、平台返回的异常和计数。测试私钥、业务内容、TLS 密钥日志和原始网络捕获均不归档。历史 [P3-A01](../android-interop-failure.json) 与 [P4-OS02](../windows-results.json) 单独保留。
