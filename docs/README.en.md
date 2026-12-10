<div align="center">

<h1>Bed Computer Control</h1>

**Turn your phone into a wireless keyboard and mouse for your PC.**

[![License: GPL v3](https://img.shields.io/badge/License-GPLv3-blue.svg)](https://www.gnu.org/licenses/gpl-3.0)
[![Rust](https://img.shields.io/badge/Rust-1.75+-000000?logo=rust)](https://www.rust-lang.org/)
[![Android](https://img.shields.io/badge/Android-Kotlin-3DDC84?logo=android&logoColor=white)](https://developer.android.com/)

*Read this in other languages: [中文](../README.md)*

</div>

---

## What it is

A phone app and a desktop server. The app sends **input events** — key down, key up, mouse move — and the server injects them into your computer as if they came from real hardware.

There is no screen streaming, no remote desktop, no character mapping. The app never decides what `Shift+2` produces; it just reports that Shift is held and `2` was pressed. The desktop figures out the rest. That is what makes it feel native.

> **BedCC** is short for **Bed Computer Control** — the binary and config directory still use that name.

## Features

- **State-based protocol** — keys and mouse buttons are reported as held/released, never as combined strings. Layout-independent by construction.
- **UDP for mouse movement** — pointer motion travels over UDP so a dropped frame doesn't stall the next one. Everything else goes over WebSocket.
- **Ed25519 pairing** — the phone holds its own keypair; the private key never leaves the device. The desktop verifies signatures, so a stranger on the same Wi-Fi cannot take control.
- **USB and Wi-Fi** — USB through `adb reverse` for the lowest latency, Wi-Fi for convenience.
- **Terminal UI** — live event stream, QR code for pairing, network interface picker. No config files to hand-edit.
- **Linux and Windows** — real input injection on both, not a shim.

## Architecture

```
┌──────────────┐   WebSocket :6969   ┌──────────────┐
│  Android app │ ──────────────────► │    Desktop   │
│  (Compose)   │   UDP :6969         │   (Rust)     │
│              │ ──────────────────► │              │
└──────────────┘                     └──────┬───────┘
                                            │
                                    ┌───────▼────────┐
                                    │ uinput /       │
                                    │ SendInput      │
                                    └────────────────┘
```

TCP and UDP share the same port number — they are independent protocol stacks, so there is nothing to conflict. You only ever remember one number.

| Path | Purpose |
|---|---|
| `android/` | Compose app — event generation, gestures, settings |
| `server-rust/` | Rust server — protocol, auth, injection, TUI |
| `server/` | Original Go server, kept for reference only |
| `debug/` | Test scripts for the protocol and auth flow |

## Getting started

### 1. Build the phone app

```bash
cd android
./gradlew :app:assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Requires JDK 17+ and the Android SDK. The app targets **Android 13 (API 33)** and above.

### 2. Build the server

```bash
cd server-rust
cargo build --release
./target/release/bedcc
```

Cross-compiling for Windows from Linux:

```bash
rustup target add x86_64-pc-windows-gnu
# needs mingw-w64-gcc installed
cargo build --target x86_64-pc-windows-gnu --release
```

### 3. Connect

Start the server. The terminal shows the address, the QR code, and a one-time pairing code.

**Wi-Fi** — scan the QR code, or type `IP:port` and the pairing code by hand.
**USB** — enable USB debugging, plug in the cable, pick USB mode in the app. No pairing code needed; a physical cable is authorization enough.

Pairing happens once. After that the phone proves its identity with its own key every time it connects.

## Keyboard

The keyboard is not fixed. There are 13 empty slots right of Esc and 8 on the far right, each taking any key or chord. Number and letter keys additionally carry four directional sub-keys, triggered by swiping.

```
┌──────────────┐
│F1         C+S│   ← swipe up for F1, right for Ctrl+Shift (color encodes modifiers)
│              │
│      q       │
│              │
│A            a│   ← swipe left for A, down for a
└──────────────┘
```

Edit under `Settings → Keyboard layout`: tap a cell to change its key, swipe toward a direction to change that direction's sub-key. Empty slots can also be tapped straight from the control screen.

Full details (gesture resolution, color rules, supported key names) in [docs/keyboard.md](keyboard.md).

## Server usage

```bash
bedcc                    # default: port 6969, real injection
bedcc --port 8080        # custom port (falls back automatically if taken)
bedcc --dry-run          # show events, do not touch the system
bedcc --code mycode      # fixed pairing code (debugging only)
```

### TUI shortcuts

| Key | Action |
|---|---|
| `Tab` | Switch between event stream and QR code |
| `G` | Toggle DryRun / real injection |
| `N` | Pick network interface |
| `R` | Rebuild the USB forwarding tunnel |
| `C` | Clear the event log |
| `Q` | Quit |

`R` matters: `adb reverse` is one-shot. It disappears when the adb server restarts, when you replug the cable, or when USB debugging is toggled. The phone cannot rebuild it — only the desktop can.

### Configuration

`~/.config/bedcc/config.toml` (Linux) or `%APPDATA%\bedcc\config.toml` (Windows):

```toml
# Interfaces to ignore when picking the address to display.
# Matched by name prefix.
ignore = ["Meta", "waydroid0", "docker0"]
```

Defaults already exclude loopback, link-local, Clash-style fake-IP ranges, and the usual virtual interfaces. The file only exists if you want to override that.

## Security model

```
Phone                                  Desktop
  ├─ private key  ← never transmitted   ├─ peers     (trusted public keys)
  └─ public key   ────── sent once ───► └─ host_key  (server identity)
```

Pairing: the QR code carries a one-time code. The phone sends its public key with that code; the desktop verifies and stores the key, then rotates the code.

Every subsequent connection:

```
desktop → challenge { nonce, hostkey }
phone   → auth { pubkey, sign(nonce), nonce' }
desktop → authok { sign(nonce') }
phone   → verifies the signature against the hostkey from the QR code
```

The last step is what stops a man-in-the-middle: an attacker can relay traffic, but cannot produce a valid signature for `nonce'` without the desktop's private key.

USB connections skip this entirely. A connection arriving from `127.0.0.1` is treated as local — someone who can plug in a cable and authorize USB debugging already has physical access, which no token can protect against.

**Revoking access**: delete the phone's line from `~/.config/bedcc/peers`. To rotate the server identity, delete `host_key` — every phone then needs to re-scan.

## Troubleshooting

**USB does not connect.** The forwarding tunnel is missing. Press `R` in the server TUI. Check that `adb devices` shows your device as `device` and not `unauthorized`.

**"Computer identity differs from last time."** The server's `host_key` changed (reinstall, new machine, or deleted config). If you did not do that, treat it as suspicious. To accept the new key, clear the stored host key in the app.

**Scanning succeeds but the connection is refused.** The phone and server disagree on the protocol version. Update both.

**Keys work but the mouse does not move.** UDP is being blocked. The client falls back to WebSocket automatically only when it knows UDP is unavailable; if the port is firewalled the packets just vanish. Check your firewall for the server port.

**Windows: some keys do nothing.** `SendInput` is filtered by some applications, notably games with anti-cheat. The server logs `[inject] key code N has no virtual key` if the mapping is missing.

**Windows: garbled text or broken QR code.** You are not in Windows Terminal. Install it — the server re-launches itself in a maximized Windows Terminal when double-clicked, but falls back to the legacy console if `wt.exe` is absent.

## License

GPL-3.0-only. See [LICENSE](LICENSE) for the full text and [NOTICE](NOTICE) for copyright and upstream attribution.

```
BedCC  Copyright (C) 2026  Liu Qingxue <242043327@qq.com>
```

### Upstream

Based on [Axon](https://github.com/Kaia-Alenia/Axon) by Alenia Studios, also released under GPL v3. Original copyright notices are retained as the license requires.

The upstream project ships audio and artwork under a separate license (Alenia Studios Standard, CC BY 4.0 + Additional Terms). **None of those assets are included in this fork** — there are no audio files and no bundled artwork beyond the standard Android launcher icon — so that license does not apply here.

---

<div align="center">

**BedCC** · [242043327@qq.com](mailto:242043327@qq.com)

Upstream: [contact.aleniastudios@gmail.com](mailto:contact.aleniastudios@gmail.com)

</div>
