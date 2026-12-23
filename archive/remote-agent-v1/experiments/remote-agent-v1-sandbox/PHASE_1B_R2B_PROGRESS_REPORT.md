# Phase 1B-R2-B 暂停进度与保全报告

**当前状态：暂停，等待负责人决定。** 已取得并核验指定版本的完整源码快照。独立实验 Git 目录已初始化，尚未签出基准提交。受管媒体门禁尚未写入代码，R2-B 没有新的编译产物、测试运行或发包证据。

## 1. Git 状态与全部未提交修改

| 检查项 | 实际结果 |
| --- | --- |
| 独立实验目录 | `work/tailrtc-managed-media-r2b/`，本地分支指向 `experiment/phase-1b-r2b`。外层任务目录没有 Git 根。 |
| Git HEAD | 尚未建立。`git rev-parse --verify HEAD` 返回 128，`git status --porcelain=v2` 显示 `# branch.oid (initial)`。Git 对象数为 0，没有远端配置。 |
| 已暂存、未暂存及未跟踪 | `git diff --cached`、`git diff`、`git ls-files` 均为空。工作树除了 `.git` 没有文件。**R2-B 无未提交代码可导出。** |
| 指定源码 | 独立下载目录的源码包与指定 Git 树逐个比对，573 个 blob 全部匹配，缺项、额外项及内容差异均为 0。按公开提交元数据重算的对象 ID 为 `f35f2523b973c085f096e1505306072e11428e99`。两次 Git fetch 未取得 pack，故「本地已签出指定 HEAD 且基准干净」仍未验收。 |
| Windows 编译准备 | LLVM-MinGW 与上游锁定的 Mbed TLS 3.6.4 发行包已按发布哈希核验。CMake 发行包超时，已收到 523,840 / 46,666,397 字节，已作为残件保存。尚未完成解包、编译探针及实际链接。 |

[Git 状态原始记录](checkpoints/phase-1b-r2b-pause-01/git-status.json) · [源码与工具核验记录](checkpoints/phase-1b-r2b-pause-01/preflight-evidence.json) · [指定上游提交](https://github.com/LewisOrton/tailremote/commit/f35f2523b973c085f096e1505306072e11428e99)

## 2. 已保存的代码与证据

独立保全点为 `checkpoints/phase-1b-r2b-pause-01/`。已逐项复算 SHA-256，共验证 19 项清单条目。原始下载、空实验 Git 目录与历史实验文件均保留在原处。

- **源码基线**含原始源码包、提交元数据、完整 Git 树和上游提交补丁。 [基线源码包](https://github.com/LewisOrton/tailremote/archive/f35f2523b973c085f096e1505306072e11428e99.zip)
- **环境及中断证据**含已验证的编译依赖、标记为 `.partial` 的 CMake 残件、下载结果和 Git 检查记录。 [保全清单及哈希](checkpoints/phase-1b-r2b-pause-01/manifest.json)
- **历史 R/C 证据**包含 R1 的发送器代码、复跑脚本、独立验收报告及逐次计数。R1 记录了 220 次自有发送器回环、0 次撤销后调用。该结果覆盖模拟 RTX，真实 TailRTC RTX 仍待测。 [保全的逐次证据](evidence/r1/p4-os03.json) · [R1 独立验收](PHASE_1B_R1_INDEPENDENT_AUDIT.md)

## 3. 任务进度

| 状态 | 范围 |
| --- | --- |
| 已完成 | 初始化独立实验 Git 目录。取得指定源码、匹配全部 blob、重算提交 ID。核验两个发行包。保存当前 Git 状态、源码基线、工具下载结果及历史测试证据。 |
| 进行中，已暂停 | 建立本地精确 HEAD。准备可用的 Windows 编译链接环境。两项都已有可恢复的输入。 |
| 未开始 | 受管上下文和单向状态转换。最终 `sendto` 与 R 的同步。九个出口接入。队列及 RTX 历史清理。ICE 路径冻结。RTP、真实 RTX、R/C 和故障测试。原任务的六份最终交付物待实现和测试后生成。 |

## 4. 恢复后完成 RTP、真实 RTX 和 R/C 闭环的最小工作

1. **恢复前置核验。** 从已验证的源码对象恢复独立检出，核对 HEAD 精确匹配、检出干净与 TailRTC blob 一致。补齐兼容的 Windows C 构建工具，先证明独立 TailRTC 库及回环夹具可编译链接。全套 Windows Host 和桌面采集组件无需纳入首轮。
2. **接入唯一最终出口。** 只在实验构建内增加回环受管上下文和受控提交函数。每包持同一同步域核验状态、期限、代次、冻结端点和包类别，再进入一次非阻塞 `sendto`。R 在同一域作废代次。重试重新核验。九个现有出口都要有可静态核查的许可或拒绝路径，音频、SCTP、数据通道以及未知类别默认拒绝。检查 `FIONBIO` 返回值。
3. **闭合真实 RTX 和队列。** 用合成 H.264 走现有 packetizer、slab、SRTP 和 pacing。用合成对端的有效 SRTCP NACK 触发现有 TailRTC RTX，回环核对 RTX payload type、SSRC 及原 RTP 序列号。覆盖旧代缓存、已保护槽、重传临时包、DTLS 待发与迟到回调。R 时逻辑失效，所有权释放后物理清理，分开记录两种完成状态。
4. **取得可审查的计数。** 先测普通 RTP 和真实 RTX 的正常接收，各做 R 先行和 C 先行。用受控发送适配器与独立回环接收交叉核对，分别记录 Gate 拒绝、实际 `sendto` 入口、成功、失败及收包。R 生效后旧代实际入口须为 0。再补队列各时点、并发背压、I/O 异常、过期、ICE 变化、重启与旧回调的负例。 [现有发送链路](TAILRTC_MEDIA_SEND_PATH.md#network-edges) · [门禁与验收设计](TAILRTC_REVOCATION_GATE_ANALYSIS.md#gate-verification)

**工作量判断。** 当前无法可靠读取剩余额度。若精确检出和 Windows 编译探针顺利，仍需要三块集中工作，依次是环境恢复、门禁与真实 RTX 接线、确定性回环取证。完整并发和异常矩阵另需一块。首个可审查节点是普通 RTP、真实 RTX 都能在合成回环被独立接收，同时两个 R 先行用例均为零系统调用。构建或该节点任一条件缺证时，结果继续记为未验证。

阶段停在保全点。`REMOTE_VIEW` 未启用，R2-IA 未开始。
