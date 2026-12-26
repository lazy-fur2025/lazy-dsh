# R2-B 暂停保全点的公开索引

[归档首页](../../../../README.md) · [停止位置](../../../../STOP_POINT.md) · [当时的暂停报告](../../PHASE_1B_R2B_PROGRESS_REPORT.md)

[manifest.json](manifest.json) 是暂停时形成的本地清单，共 19 项、198,809,522 字节。整理公开副本时重新核对了本地 19 项的字节数和 SHA-256，并确认六份 R1 备份当时与项目目录中的对应文件相同。表中序号与清单顺序一致。

| 项 | 清单中的文件 | 公开副本或原始来源 |
| --- | --- | --- |
| 1 | `source/tailremote.zip` | [TailRemote 固定提交源码包](https://github.com/LewisOrton/tailremote/archive/f35f2523b973c085f096e1505306072e11428e99.zip)。原包 2,067,486 字节。保留原包摘要和第 3 项的逐文件标识。 |
| 2 | `source/commit.json` | [上游公开提交元数据](source/commit.json) |
| 3 | `source/tree.json` | [上游 Git 树清单](source/tree.json)，含 573 个 blob。 |
| 4 | `source/upstream.patch` | [对应的上游提交补丁](https://github.com/LewisOrton/tailremote/commit/f35f2523b973c085f096e1505306072e11428e99.patch)。这是上游已有改动，项目未生成 TailRTC 门禁补丁。 |
| 5 | `dependencies/llvm-mingw-win-x64.zip` | [LLVM-MinGW 20260908 UCRT x86_64](https://github.com/mstorsjo/llvm-mingw/releases/download/20260908/llvm-mingw-20260908-ucrt-x86_64.zip)，190,677,197 字节。历史下载哈希通过。 |
| 6 | `dependencies/llvm-mingw.json` | [LLVM-MinGW 发行元数据](dependencies/llvm-mingw.json) |
| 7 | `dependencies/mbedtls-3.6.4.tar.bz2` | [Mbed TLS 3.6.4](https://github.com/Mbed-TLS/mbedtls/releases/download/mbedtls-3.6.4/mbedtls-3.6.4.tar.bz2)，5,099,459 字节。历史下载哈希通过。 |
| 8 | `dependencies/mbedtls.json` | [Mbed TLS 发行元数据](dependencies/mbedtls.json) |
| 9 | `dependencies/cmake.json` | [CMake 发行元数据](dependencies/cmake.json) |
| 10 | `dependencies/cmake-win-x64.zip.partial` | 仅保留下载失败的字节数和哈希。[CMake 3.31.12 完整发行包](https://github.com/Kitware/CMake/releases/download/v3.31.12/cmake-3.31.12-windows-x86_64.zip)应有 46,666,397 字节，实际只收到 523,840 字节。清单中这一行的哈希属于残件。 |
| 11 | `state/unborn-head.txt` | [当时的分支引用](state/unborn-head.txt)。尚无提交。 |
| 12 | `historical-r1/RC_CONCURRENCY_TEST_REPORT.md` | [R1 并发报告](../../RC_CONCURRENCY_TEST_REPORT.md) |
| 13 | `historical-r1/p4-os03.json` | [220 项逐次记录](../../evidence/r1/p4-os03.json) |
| 14 | `historical-r1/PHASE_1B_R1_INDEPENDENT_AUDIT.md` | [R1 独立验收](../../PHASE_1B_R1_INDEPENDENT_AUDIT.md)，本机链接已转为相对路径。 |
| 15 | `historical-r1/windows-results.json` | [原始 Windows 结果](../../evidence/windows-results.json) |
| 16 | `historical-r1/MediaFence.cs` | [自有发送器](../../windows/MediaFence.cs) |
| 17 | `historical-r1/run-rc-r1.ps1` | [当时的测试脚本](../../run-rc-r1.ps1) |
| 18 | `git-status.json` | [独立实验目录 Git 状态](git-status.json)，工作目录使用相对路径。 |
| 19 | `preflight-evidence.json` | [基准与工具准备、网络错误、失败摘要](preflight-evidence.json)，工作目录使用相对路径。 |

第 1、4、5、7、10 项保留来源及哈希，未将第三方下载另行发布。上游自动生成的压缩文件字节可能变化，原始比对记录按 Git 文件内容核对。第 12 至 17 项引用同一批 R1 材料，避免将历史夹具计作 R2-B 新实验。第 14、18、19 项公开字节经路径调整，公开副本校验值在[归档清单](../../../../SHA256SUMS.txt)。
