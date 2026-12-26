---
name: tailremote-agent-bridge
description: Connect Lazy DSH to a TailRemote remote desktop viewer and operate the remote computer through Android screen-control tools.
category: automation
risk: high
source: original
tags: [tailremote, remote-desktop, browser, screen-control, agent]
---

# TailRemote Agent Bridge

Use this skill only when the user asks to connect to or operate a computer through TailRemote.

## What this integration does

Lazy DSH runs on Android; TailRemote Host runs separately on the computer being controlled (Windows 10/11 x64, macOS Apple Silicon, or supported Omarchy/Arch Linux). The phone is the browser viewer. This skill connects the two using Lazy DSH's existing app-link and screen-control capabilities. It does not bundle the TailRemote host, Tailscale, or their binaries into the APK, and it does not create a new remote-control protocol.

Official references:
- TailRemote: https://tailremote.com/
- TailRemote docs: https://tailremote.com/docs
- TailRemote source/releases: https://github.com/LewisOrton/tailremote

## Connection workflow

1. Ask the user for the TailRemote viewer URL shown by the host, unless it is already present in the current conversation.
2. Confirm the network path:
   - Tailscale mode: the phone must be signed into the same tailnet and have access to the host.
   - Direct/LAN mode: the phone must be on the same LAN or VPN as the host. A Direct URL may contain a query-string access token.
3. Treat the full viewer URL as a credential if it contains a token. Use it only to open the viewer. Do not repeat it in replies, write it to files, store it in memory, or include it in diagnostics. Never ask the user to paste Tailscale auth keys or other account credentials.
4. Open the supplied URL with `app_open_link` on the agent screen when available; otherwise use the user's main screen. If Android asks which browser to use or requests a one-time confirmation, hand that choice to the user.
5. Use `screen_read` to inspect the viewer. If the remote desktop surface is not represented in the accessibility tree, use `screen_capture` for visual inspection.
6. Operate the viewer with `screen_tap`, `screen_swipe`, `screen_type`, and `screen_key`. Re-read or capture the screen after meaningful actions. The phone's touch input is relayed by the TailRemote viewer to the host.
7. If the viewer cannot connect, do not guess at the cause. Ask the user to check that TailRemote Host is running and that the phone can reach the displayed URL. For deeper host diagnostics, ask the user to run `tailremote status` on the host and share a redacted output.

## Safety and boundaries

- This is full remote-computer control. Before destructive, financial, account-security, permission, or system-administration actions, explain the action and obtain explicit confirmation.
- Do not bypass OS login, UAC, screen locks, browser warnings, or access controls. If a sign-in, CAPTCHA, OS permission, or security prompt appears, use `hand_to_user`.
- Do not change firewall, VPN, router, Tailscale ACL, or host security settings without explicit user approval.
- Do not assume a browser page is connected merely because it loaded. Verify the viewer's connection state before sending input.
- Do not claim that CLI commands such as `tailremote status` can run on Android; they belong on the host computer.
- If the viewer's video surface cannot be captured or touch input is not relayed, report the limitation and stop rather than pretending the remote action succeeded.

## Example requests

- "连接我的电脑，打开 TailRemote。"
- "通过 TailRemote 帮我检查电脑上的项目。"
- "远程电脑上打开 VS Code。"

The user remains in control of the connection URL, network membership, host permissions, and any sensitive action.
