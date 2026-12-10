<div align="center">

<h1>Bed Computer Control</h1>

**把手机变成电脑的无线键盘和鼠标。**

[![License: GPL v3](https://img.shields.io/badge/License-GPLv3-blue.svg)](https://www.gnu.org/licenses/gpl-3.0)
[![Rust](https://img.shields.io/badge/Rust-1.75+-000000?logo=rust)](https://www.rust-lang.org/)
[![Android](https://img.shields.io/badge/Android-Kotlin-3DDC84?logo=android&logoColor=white)](https://developer.android.com/)

*其他语言：[English](docs/README.en.md)*

</div>

---

## **BedCC**(**Bed Computer Control**)是什么

一个手机 App 加一个电脑端服务端。App 发送**输入事件** —— 按键按下、按键抬起、鼠标移动 —— 服务端把它们像真实硬件一样注入到你的电脑里。

没有屏幕串流，没有远程桌面，没有字符映射。App 从不决定 `Shift+2` 该打出什么，它只报告「Shift 按着」和「2 被按了一下」，剩下的交给电脑自己算。这正是它手感原生的原因。

## 特性

- **状态式协议** —— 按键和鼠标汇报的是「按住 / 松开」，而不是拼好的字符串。从设计上就和键盘布局无关。
- **鼠标移动走 UDP** —— 丢一帧不影响下一帧，不会拖影。其余事件全部走 WebSocket。
- **Ed25519 配对** —— 手机自持密钥对，私钥永不离开设备。电脑验签，所以同一 Wi-Fi 下的陌生人无法接管你的电脑。
- **USB 与 Wi-Fi** —— USB 通过 `adb reverse` 获得最低延迟，Wi-Fi 图方便。
- **终端界面** —— 实时事件流、配对二维码、网卡选择，不用手改配置文件。
- **Linux 与 Windows** —— 两端都是真实注入，不是模拟。
- **键盘可配置** —— 空槽位填任意键或组合键，字母数字还能挂四个方向的副键。详见 [键盘布局](docs/keyboard.md)。

## 架构

```
┌──────────────┐   WebSocket :6969   ┌──────────────┐
│   安卓 App    │ ──────────────────► │    电脑端     │
│  (Compose)   │   UDP :6969         │   (Rust)     │
│              │ ──────────────────► │              │
└──────────────┘                     └──────┬───────┘
                                            │
                                    ┌───────▼────────┐
                                    │ uinput /       │
                                    │ SendInput      │
                                    └────────────────┘
```

TCP 与 UDP 共用同一个端口号 —— 6969端口被占据时，往后顺，安卓端找不到，只需更改一个端口

| 目录 | 作用 |
|---|---|
| `android/` | Compose 应用 —— 事件生成、手势、设置 |
| `server-rust/` | Rust 服务端 —— 协议、认证、注入、终端界面 |
| `debug/` | 协议与认证流程的测试脚本 |
| `docs/keyboard.md` | 键盘布局：槽位、方向副键、颜色规则 |
## 开始使用

### 1. 编译手机端

```bash
cd android
./gradlew :app:assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

需要 JDK 17+ 和 Android SDK。最低支持 **Android 13（API 33）**。

### 2. 编译服务端

```bash
cd server-rust
cargo build --release
./target/release/bedcc
```

在 Linux 上交叉编译 Windows 版本：

```bash
rustup target add x86_64-pc-windows-gnu
# 需要安装 mingw-w64-gcc
cargo build --target x86_64-pc-windows-gnu --release
```

### 3. 连接

启动服务端。终端会显示地址、二维码，以及一个一次性配对码。

**Wi-Fi** —— 扫码，或者手动输入「IP:端口」和配对码。
**USB** —— 打开 USB 调试，插上线，在 App 里选 USB 模式。不需要配对码(能插上线本身就意味着物理授权)

配对只需一次。此后每次连接，手机都用自己的密钥证明身份。

## 键盘

键盘不是固定的。Esc 右边有 13 个空槽位，最右侧有 8 个，都能填任意键或组合键；数字和字母键还能挂四个方向的副键，滑一下就触发。

```
┌──────────────┐
│F1         C+S│   ← 上滑 F1，右滑 Ctrl+Shift（颜色表示修饰键）
│              │
│      q       │
│              │
│A            a│   ← 左滑大写 A，下滑 a
└──────────────┘
```

改布局在 `设置 → 键盘布局`，点格子改主键，往某个方向滑改那个方向的副键。空槽位在控制页直接点一下也能进。

完整说明（含手势判定、颜色规则、支持的键名）见 [docs/keyboard.md](docs/keyboard.md)。

## 服务端用法

```bash
bedcc                    # 默认：端口 6969，真实注入
bedcc --port 8080        # 自定义端口（被占用时自动向后找）
bedcc --dry-run          # 只显示事件，不碰系统
bedcc --code mycode      # 固定配对码（仅供调试）
```
!!注意: `linux`下应确保在input组中,命令为:``

### 终端快捷键

| 按键 | 作用 |
|---|---|
| `Tab` | 在事件流与二维码之间切换 |
| `G` | 切换 DryRun / 真实注入 |
| `N` | 选择网卡 |
| `R` | 重建 USB 转发隧道 |
| `C` | 清空事件日志 |
| `Q` | 退出 |

`R` 很关键：`adb reverse` 是一次性的。adb server 重启、拔插数据线、开关 USB 调试，都会让它消失。手机端没有权限重建，只能由电脑端补。

### 配置文件

`~/.config/bedcc/config.toml`（Linux）或 `%APPDATA%\bedcc\config.toml`（Windows）：

```toml
# 选择显示地址时要忽略的网卡，按名字前缀匹配
ignore = ["Meta", "waydroid0", "docker0"]
```

默认已经排除了回环、link-local、Clash 那类 fake-IP 网段，以及常见的虚拟网卡。只有想覆盖这份默认时才需要这个文件。

## 安全模型

```
手机                                    电脑
  ├─ 私钥  ← 永不传输                   ├─ peers     （受信任的公钥）
  └─ 公钥  ────── 只发一次 ───────────► └─ host_key  （服务端身份）
```

配对：二维码里带着一次性配对码。手机连同自己的公钥一起发过去，电脑校验配对码、存下公钥，然后换一个新码。

此后每次连接：

```
电脑 → challenge { nonce, hostkey }
手机 → auth { pubkey, sign(nonce), nonce' }
电脑 → authok { sign(nonce') }
手机 → 用二维码里的 hostkey 验证这个签名
```

最后一步是防中间人的关键：攻击者能转发流量，但没有电脑的私钥就签不出 `nonce'`。

USB 连接完全跳过这套流程。来自 `127.0.0.1` 的连接被视为本地 —— 能插上线并授权 USB 调试的人已经拥有物理访问权，那是任何 token 都防不住的东西。

**撤销授权**：从 `~/.config/bedcc/peers` 里删掉对应那行。想更换服务端身份，删掉 `host_key`，之后所有手机都要重新扫码。

## 故障排查

**USB 连不上。** 转发隧道没了。在服务端终端按 `R`。确认 `adb devices` 里你的设备显示为 `device` 而不是 `unauthorized`。

**提示「电脑身份与上次不一致」。** 服务端的 `host_key` 变了（重装、换机器、删了配置）。如果不是你做的，当作可疑信号处理。确认无误后，在 App 里清除已存的电脑公钥。

**扫码成功但连接被拒。** 手机与服务端的协议版本对不上，两端都更新一下。

**按键有效但鼠标不动。** UDP 被拦了。客户端只有在明确知道 UDP 不可用时才会回落到 WebSocket，端口被防火墙静默丢弃时它并不知道。检查防火墙对服务端端口的放行。

**Windows：某些键没反应。** `SendInput` 会被部分程序过滤，尤其是带反作弊的游戏。如果是对应关系缺失，服务端会打印 `[注入] 键码 N 在 Windows 上没有对应虚拟键`。

**Windows：文字乱码或二维码糊掉。** 你不在 Windows Terminal 里。装一个 —— 双击启动时服务端会自动在最大化的 Windows Terminal 里重启自己，但 `wt.exe` 不存在时只能退回旧控制台。

## 许可证

GPL-3.0-only。完整条文见 [LICENSE](../LICENSE)，版权与上游署名见 [NOTICE](../NOTICE)。

```
BedCC  Copyright (C) 2026  Liu Qingxue <242043327@qq.com>
```

### 上游项目

本项目基于 [Axon](https://github.com/Kaia-Alenia/Axon)，原作者 Alenia Studios，同样以 GPL v3 发布。依据许可证要求，保留原始版权声明。

上游项目附带的音频与美术素材采用另一套许可（Alenia Studios Standard，CC BY 4.0 + 附加条款）。**这些素材并未包含在本 fork 中** —— 仓库里没有任何音频文件，除 Android 启动器图标外也没有附带美术资源 —— 因此那套条款不适用于本项目。

---

<div align="center">

**BedCC** · [242043327@qq.com](mailto:242043327@qq.com)

上游仓库：[contact.aleniastudios@gmail.com](mailto:contact.aleniastudios@gmail.com)

</div>
