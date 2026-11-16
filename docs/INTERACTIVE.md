# Interactive view (互动窗口)

The model can answer with a small, manipulable scene instead of a paragraph. It writes one
self-contained HTML page and the app renders it directly in the conversation in a sandboxed
WebView. Buttons, dragging and JavaScript work without leaving the conversation; full screen is optional.

## Tools

One device tool, `interactive_view` (`ToolGroup.Interactive`, risk read):

| argument | meaning |
|---|---|
| `html` | the complete HTML document; inline CSS/JS, no external URLs, at most 256 KB |
| `title` | short window title |
| `id` | reuse an artifact id to update an existing scene |
| `open` | optional immediate full-screen window (default `false`); the scene is always shown inline |
| `interaction` | optional opt-in lab channel: `lab-memory`, `lab-observer`, `lab-drawing`; omitted for ordinary sandbox pages |

The call writes `files/interactive/<id>.html` + `<id>.json` and returns
`{"id","title","bytes","opened"}`. Only an explicit `open=true` launches the activity through
`ActivityStarts.tryStart` (the same PendingIntent path as the floating ball), so a foreground
conversation can open it immediately and a background start is not treated as a failure—the inline
scene still works. Leaving `open` out never navigates away from chat.

## The window

`feature/interactive/InteractiveActivity.kt` is a separate `@AndroidEntryPoint` activity (not a nav
destination), so a tool call opens it without touching the conversation back stack. It uses the
normal `DshTheme`, a glass top bar with Reload/Close, and a full-height WebView.

Sandbox:

- JavaScript and DOM storage on; media gestures required.
- `blockNetworkLoads` / `blockNetworkImage` on, file and content access off. Ordinary pages have no JavaScript bridge; opt-in lab pages get only the restricted interface below.
- Navigation away from the page (http/https/file/intent…) is refused; `about:`, `data:`, `blob:`,
  `javascript:` and same-document links are allowed.
- `shouldOverrideUrlLoading` uses the modern `WebResourceRequest` overload.

## Viewport units

Some Android WebViews resolve CSS `vh`/`vw` against a 0×0 first layout when the document arrives via
`loadDataWithBaseURL`, even though `window.innerHeight` is correct later. AI pages use `100vh` and
`max-height:74vh` constantly, which collapsed bottom sheets to their padding.

`core/interactive/ViewportUnits.kt` bakes `vh`/`vw` (including `dvh/svh/lvh` and `dvw/svw/lvw`) into
pixels using the current WebView size before loading. `InteractiveActivity` also waits for a real
height and reloads once after layout. Rotation recreates the activity and redoes the rewrite.

## In the conversation

`ToolPresentation` maps `interactive_view` to `BodyKind.Interactive`. `ToolRows` renders the scene
title, an optional **Full screen** button and `InlineInteractive`:

- under the expanded tool row,
- under a collapsed step group (`GroupInlineInteractive`), so the scene is never hidden by a group,
- and below the row when it is collapsed.

The inline viewport is 360.dp high and fills the available card width. HTML is read on the IO
dispatcher; loading and missing content are separate states with stable bounds. A change of id or
tool-result revision recreates that state so old content is not shown for a new scene. The WebView
loads only after a nonzero layout, rewrites viewport units against its actual size, and is stopped
and destroyed when released. It shares the full-screen viewer’s network/file sandbox.

## Tests

- `core/interactive/InteractiveArtifactsTest.kt`: save/read/update, unsafe ids, size cap, intent
  shape, viewport-unit rewriting.
- `CapabilityListTest` includes the tool and its descriptor budget.
- Device: a Snapdragon die diagram opened, its bottom sheet reacted to block taps, and a fresh
  Chinese card rendered 测试卡片 / 你好世界 / 等待操作 / 点我 correctly.

## Optional lab interactions

The source-backed memory manager, execution observatory and finger-drawing plugins can request an
explicit lab channel. InteractiveArtifacts persists the channel in the sidecar and clears it on an
ordinary update. Inline and full-screen viewers attach DSHLab only for a supported channel:

| Channel | Allowed operations | Destination |
|---|---|---|
| lab-memory | memory.list, memory.change | installed plugin SDK extensions android/lab/memory/list and android/lab/memory/change |
| lab-observer | trace.snapshot | installed plugin SDK extension android/lab/trace/snapshot |
| lab-drawing | drawing.save | DrawingFiles, generated PNG filename under files/drawings |

DSHLab.postMessage accepts a bounded JSON envelope {id, op, args}; replies arrive as the
dsh-lab-response DOM event {id, result} or {id, error}. There is no generic tool/RPC, network,
file-path or shell access. Writes require native confirmation; a pending dialog/request has an
18-second deadline (the client waits 20 seconds), and the bridge scope closes with the WebView.
Direct user UI edits are distinct from model tool calls; they are not routed through model tool
approvals. Node memory mutations still enforce store revision checks. A plugin must be installed
and enabled for its SDK extensions to resolve.

DrawingFiles validates the PNG signature, decoded dimensions and size, re-encodes it, and saves
with a random UUID. Quotas: 50 PNGs, 25 MiB total, 2 MiB per file, each dimension <= 2048 and
<= 4 million pixels. It never accepts a destination path or deletes older artwork. Saved files can
be listed by the drawing_list plugin tool and explicitly read via read_image. Pages do not post
images or scores into the conversation automatically.

Opt-in lab pages skip the full-screen delayed recovery reload to protect initial interaction state;
ordinary pages retain it. Page state is local to each WebView: a reload, activity recreation or
switching between inline and full-screen discards unsaved strokes. Save before leaving a drawing.

Tests: LabDrawingTest covers channel persistence/removal, operation allowlists, invalid PNGs,
generated private paths and quota enforcement. Runtime JavaScript tests live with the lab suite.

JavaScript confirmation dialogs are enabled through a default WebChromeClient. Without one,
Android silently cancels confirm(), so canvas clearing and memory deletion never proceed. The
default client does not grant file, network, media, geolocation or new-window permissions.
LabDrawingTest checks the client is installed while network and file isolation remain enabled.
