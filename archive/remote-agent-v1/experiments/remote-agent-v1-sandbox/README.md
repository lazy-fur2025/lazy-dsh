# Remote Agent V1.0 Sandbox

独立隔离原型，用来验证 Android UID、TLS 1.3 双向认证和撤销栅栏。Windows 只使用本机临时回环端口与合成数据，Android 只使用新建的专用模拟器。受管远控与 `REMOTE_VIEW` 保持关闭。

- [实施计划](IMPLEMENTATION_PLAN.md)
- [架构与当前 TailRTC 源码对照](ARCHITECTURE.md)
- [逐项测试报告](TEST_REPORT.md)
- [已知限制](SECURITY_LIMITATIONS.md)

## Windows

在 Windows 11、PowerShell 7、支持 `net10.0` 的 SDK 下，从本目录运行：

```powershell
./run-tests.ps1
```

命令离线构建并执行模拟授权、R/C、Windows UDP 回环及 Schannel 双端 TLS 测试。运行结果写入独立的 `.local/windows-*` 目录。命令未访问任何用户服务。受限执行环境须明确允许 `127.0.0.1` 自建回环套接字，环境失败仍会返回失败状态。测试明细和二进制见各次输出路径。

## Android APK 与隔离测试

使用 JDK 17 或更新版、Python 3、Android SDK 35 完整的 `android.jar`、SDK/Google 的 `aapt2`、D8 所在 R8 或 AGP builder JAR 和 `apksig` JAR。运行：

```powershell
./build-android.ps1 -JavaHome $jdkPath -AndroidJar $api35Jar -Aapt2 $aapt2Path -D8Jar $d8Jar -ApkSigJar $apksigJar
./start-test-avd.ps1 -SdkRoot $androidSdk -Adb $adbPath
./run-android-isolation.ps1 -Connection $testAvdConnectionJson -ApkDirectory $apkOutput
```

`start-test-avd.ps1` 需要 Android Emulator、API 35 AOSP x86_64 系统镜像及 Windows 已有虚拟化。它创建专用 AVD 目录，无虚拟网卡，启动后要求模拟器标识及无默认路由。ADB 使用独立端口、明确指定测试模拟器，并排除 USB 与 mDNS 自动发现路径。`run-android-isolation.ps1` 安装三份试验包后触发其原生按钮，写出 `android-isolation.log` 和测试 Broker 公共证书。仅实验模拟器的 UI 层级用于定位按钮，不保存屏幕截图。

## 复现 Android ↔ Windows TLS

互通使用同一个临时 APK 签名会话完成两次编译。第一次运行 UID 夹具并生成 Android Keystore 测试身份。第二次只更新 Broker APK，保留该模拟器应用 UID 和 Keystore。两次调用 `build-android.ps1` 传同一 `-TestSigningSession` 和同一进程环境密码。不得使用 Android 调试、用户或生产密钥。

1. 生成会话名 `'android-signer-' + [Guid]::NewGuid().ToString('N')` 和仅进程使用的随机 24 字节十六进制 `REMOTE_SANDBOX_APK_SECRET`。用该会话生成三份 APK，执行 Android 隔离测试。
2. 使用 Windows 构建产物，传入新证据目录和模拟器在上一步导出的 `broker-public.cer`。保持该终端运行，夹具启动后只开放系统分配的回环临时端口。

   ```powershell
   dotnet $sandboxDll --android-interop $scratchDir $brokerPublicDer
   ```

3. 读取 `$scratchDir/port.txt`。再次构建，传同样的签名会话和新增的 `-TlsPublicFixture $scratchDir`。然后运行 `run-android-isolation.ps1 -Connection $testAvdConnectionJson -ApkDirectory $interopApks -TlsPort $p`。它只更新 Broker 包，并临时转发该端口。Windows `android-interop.json` 和 Android `android-tls-probe.log` 均通过才有互通证据。
4. 用 `run-android-isolation.ps1 -Connection $testAvdConnectionJson -Stop` 关闭该模拟器和专用 ADB。退出测试会话，删除临时 PKCS#12 签名者和任何保存的密码。预制源码、报告和去敏日志可以保留，`.local/` 中的 APK、工具、镜像与证书在回滚时可移除。

`run-android-tls.ps1` 可自动执行第 2–3 步，参数包括 Windows DLL、测试模拟器记录、现有临时签名会话及构建工具。本轮 Android ↔ Windows 测试在证书验证前遇到握手 EOF，脚本返回失败。 [互通失败记录](evidence/android-interop-failure.json)

更新 Broker 时若 Android 报签名不一致，用该实验的原临时签名重建，或重建专用模拟器。创建另一签名后的 APK 不应覆盖已安装的任何 App。

## 审查材料

逐项输入、预期、实际、状态和证据位置见 [测试报告](TEST_REPORT.md)。历史规范和第二轮审计存于原目录，所有原文件都保留。
