# 归档范围与校验

[首页](README.md) · [项目记录](PROJECT_RECORD.md) · [停止位置](STOP_POINT.md) · [R2-B 原始清单说明](experiments/remote-agent-v1-sandbox/checkpoints/phase-1b-r2b-pause-01/README.md)

## 来源

| 材料 | 来源与处理 |
| --- | --- |
| 两份早期记录 | 来自 Lazy DSH 分支 `feature/tailremote-agent-bridge` 归档前的[固定提交](https://github.com/lazy-fur2025/lazy-dsh/commit/2e890f7c5654d9876e3c70ef7e4a8b42e8f70976)。[浏览器工作流原件](https://github.com/lazy-fur2025/lazy-dsh/blob/2e890f7c5654d9876e3c70ef7e4a8b42e8f70976/docs/TAILREMOTE.md)和[早期技能原件](https://github.com/lazy-fur2025/lazy-dsh/blob/2e890f7c5654d9876e3c70ef7e4a8b42e8f70976/app/src/main/assets/skills/tailremote-agent-bridge/SKILL.md)复制到 `background/`。后者以 `.txt` 保存，不新增可加载的技能。两份文件的 Git blob ID 均与原件一致。 |
| [Phase 0 审计](PHASE_0_AUDIT.md) | 从当时交付的完整答复恢复为 Markdown。只保留这份项目报告，未公开其他聊天、工具会话或个人信息。 |
| [设计与独立审查](outputs/remote-authorization-phase-1a/) | 保留本地归档时已有的 11 份文件，包含两轮设计审查和早期 Phase 1B 独立验收。MVP 权限以当时冻结的规范为准。 |
| [隔离原型](experiments/remote-agent-v1-sandbox/) | 包含 63 份项目文件，覆盖 16 份 Markdown、Android 与 Windows 源码、Manifest、构建及测试脚本、临时依赖配置、日志、JSON 和忽略规则。原有 `evidence/` 下的测试证据和原型源码按字节保留。 |
| [R2-B 保全点](experiments/remote-agent-v1-sandbox/checkpoints/phase-1b-r2b-pause-01/) | 另附 9 份历史文件，含原 19 项清单、空 HEAD 的引用、Git 检查、失败记录、上游提交与树信息、三组工具发行元数据。逐项对应见[索引](experiments/remote-agent-v1-sandbox/checkpoints/phase-1b-r2b-pause-01/README.md)。 |
| 本次新写的说明 | 归档首页、项目记录、停止位置、本页、保全点索引及校验清单。历史文档保留当时语态，本次没有加入新实验结论。 |

## 公开副本的调整

本地历史目录保持原样。83 份从设计、实验和保全点选取的文件中，77 份与本地版本字节一致，以下 6 份调整了路径或链接。

- `PHASE_1B_INDEPENDENT_AUDIT.md` 和 `PHASE_1B_R1_INDEPENDENT_AUDIT.md` 中的本机文件链接换成归档内相对链接，保留行号。
- `IMPLEMENTATION_PLAN.md` 中的两个原机盘符路径改为项目占位名。`git-status.json`、`preflight-evidence.json` 中的绝对工作根目录改为相对路径。
- `PHASE_1B_R2B_PROGRESS_REPORT.md` 指向上游固定版本和同一份 R1 逐次记录，避免复制第三方源码包和重复保全副本。原暂停报告所述的本地保全点与本次公开包范围不同。

证据目录沿用原有去敏结果。没有包含 `.local`、临时证书或签名密钥、设备和模拟器镜像、真实用户数据、构建缓存、APK、调试产物、Git 私有目录及无关项目。早期源码、工具包、上游补丁和下载残件的去向均列入保全点索引。第三方文件的在线可用性取决于各自上游。

## 如何核对

1. 从仓库中保存 `remote-agent-v1.zip` 及同目录的 `remote-agent-v1.zip.sha256`。在 Windows 可用 `Get-FileHash -Algorithm SHA256 -LiteralPath .\remote-agent-v1.zip` 比较完整包的 SHA-256。
2. 解压后进入 `remote-agent-v1/`。[SHA256SUMS.txt](SHA256SUMS.txt) 每行对应一个公开文件，列出哈希和相对路径。清单不包含自己、外层压缩包或外层压缩包校验文件。具备 GNU 工具的环境可用 `sha256sum --check SHA256SUMS.txt`。直接解压能避免 Git 检出时的自动换行转换。
3. [历史清单](experiments/remote-agent-v1-sandbox/checkpoints/phase-1b-r2b-pause-01/manifest.json)记录当时本地文件的哈希，包含第三方下载、重复副本和路径调整前的记录。校验公开文件请使用上一步的清单。哈希用于比对内容，独立审查结论仍以各轮报告及其适用范围为准。

阅读和校验归档无需启动任何实验脚本、连接设备或提供凭据。
