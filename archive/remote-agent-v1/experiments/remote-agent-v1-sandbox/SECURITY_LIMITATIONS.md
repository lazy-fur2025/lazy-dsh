# 已知限制与启用阻塞

| 事项 | 实际限制 |
| --- | --- |
| P4 · TailRTC | 记录型 sink 和 Windows 回环通过时，仅证明自有发送器。现版本 TailRTC 缺最终发包门禁的证据。实际 WebRTC 的首包门禁、路径固定、地址变化与重传缓存清理仍未验证。保持 `REMOTE_VIEW` 关闭。 |
| P4 · 截止与崩溃 | 最终调用前仍可被 OS 调度。此前由操作系统接收的包无法撤回。硬退出可能没有 R 或 ACK。生产 watchdog、网络分区时限和媒体库崩溃后的收尾不在本地夹具证明中。 |
| P1 · Android | 仅专用 AOSP 模拟器适用。未验收实体设备的硬件密钥存储、MDM、完整防录屏/无障碍/FloatingBall/Shizuku 策略和设备厂商差异。安全窗口及生命周期取消是原型实现，不能替代部署证明。 |
| P2 · Windows | 未实现完整 WSS、生产 Host 本地同意、控制背压或真实服务预检。没有操作实际 Windows 服务配置、ActiveStore、Tailnet 旧路由或部署监视。 |
| P3 · TLS | 当前只使用短期测试证书、受限双向固定和实验密钥。不代表服务账户 CNG/TPM KSP/DPAPI 适用；有限握手观察不代表所有系统配置的 0-RTT 或恢复保证。 |
| P3 · Android 与 Windows | 真实 AOSP Conscrypt ↔ Windows Schannel 通过回环转发到达握手，但在证书验证前 EOF。两端可见 Hello 已记录，实际跨平台双向认证、标记和重连尚未通过。Windows 双端的通过结果仅适用于 Windows 夹具。 |
| Git 证据 | 核对 GitHub 远端当前分支。没有可用的本地 Git checkout，不能判断真实本地分支或未提交改动。 |

只有独立验收及项目负责人继续批准才能进入部署。具体证据见 [测试报告](TEST_REPORT.md)。
