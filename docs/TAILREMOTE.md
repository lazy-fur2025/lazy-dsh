# TailRemote 与 Lazy DSH

Lazy DSH 可作为 TailRemote 的 Android 浏览器控制端：用户在电脑运行 TailRemote Host，手机端通过 TailRemote Viewer 页面建立连接，再由 DSH Agent 使用现有屏幕能力操作 Viewer。

## 架构边界

```text
Windows / macOS / Omarchy PC
  └─ TailRemote Host（独立安装、独立运行）
       └─ HTTPS Viewer URL + WebRTC
            └─ Android browser / TailRemote Viewer
                 └─ Lazy DSH Agent
                      ├─ app_open_link
                      ├─ screen_read / screen_capture
                      └─ screen_tap / screen_swipe / screen_type / screen_key
```

这是一层 Agent 工作流集成，不是把 TailRemote Host 或 Tailscale 二进制嵌入 APK。TailRemote 负责远程桌面传输；Lazy DSH 负责让模型打开 Viewer、观察手机屏幕并通过 Android 屏幕控制能力发送触摸和键盘操作。

## 使用步骤

1. 在目标电脑安装并启动 TailRemote Host。
2. 在手机加入相同 Tailscale 网络；如果使用 Direct/LAN 模式，手机需位于可访问主机的同一 LAN/VPN。
3. 将 Host 展示的 Viewer URL 提供给 Lazy DSH。
4. 让 Agent 连接并检查 Viewer 状态。必要时由用户选择浏览器或确认 Android 系统提示。
5. Agent 使用 screen 工具操作 Viewer；每次重要操作后重新读取屏幕确认结果。

## 安全

- Direct/LAN URL 可能带有访问 token，应按密码处理。不要把完整 URL 写入日志、记忆、技能文件或公开 issue。
- 不索取 Tailscale 登录凭据或 auth key。
- 远程桌面具有完整主机操作能力。删除文件、安装软件、修改系统/网络安全设置、支付或账户安全操作等高影响动作必须先向用户说明并获得确认。
- 登录、验证码、UAC、系统权限提示交给用户处理，不尝试绕过。
- 若 Viewer 页面加载但 WebRTC 未连通，不应宣称已连接；先让用户在 Host 运行 `tailremote status` 并分享脱敏诊断。

## 当前限制

- Host 必须在电脑端单独安装运行；Lazy DSH 不会替用户安装或启动 Windows/macOS Host。
- DSH 的屏幕控制依赖 Android 无障碍服务及对应权限；部分设备可能需要 Shizuku。
- WebRTC 视频表面可能无法被某些 Android 版本完整截图；若 screen_capture 看不到远端画面，Agent 必须报告限制，不得伪造操作成功。
- `tailremote` CLI 是 Host 端命令，不可直接当作 Android 命令执行。

## 官方资料

- https://tailremote.com/
- https://tailremote.com/docs
- https://github.com/LewisOrton/tailremote
