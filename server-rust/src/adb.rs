//! USB 连接支持。
//!
//! USB 模式并不额外开监听：靠 `adb reverse` 把手机的 127.0.0.1:port
//! 转发到电脑的同一个端口，于是手机侧连 127.0.0.1 就等于连到本机。
//! adb 不存在时静默跳过，不影响 WiFi 使用。
//!
//! 注意 adb reverse 只转发 TCP，UDP 无法通过它送达，
//! 因此 USB 模式下鼠标移动会回落到 WebSocket 的 move 消息。

use std::process::Command;

use crate::tui::UiHandle;
use crate::tui_log::{Fold, Level};

pub fn setup_reverse(port: u16, ui: &UiHandle) {
    let spec = format!("tcp:{port}");

    let output = match Command::new("adb")
        .arg("reverse")
        .arg(&spec)
        .arg(&spec)
        .output()
    {
        Ok(o) => o,
        Err(e) => {
            // 没装 adb 是常态，不值得报错
            if e.kind() != std::io::ErrorKind::NotFound {
                ui.log(Fold::None, Level::Error, format!("[ADB] 无法执行 adb：{e}"));
            }
            return;
        }
    };

    if output.status.success() {
        ui.log(
            Fold::None,
            Level::Info,
            format!("[ADB] 已建立 USB 转发 {spec} → 本机"),
        );
        return;
    }

    let stderr = String::from_utf8_lossy(&output.stderr);
    let msg = stderr.trim();
    if msg.is_empty() {
        ui.log(
            Fold::None,
            Level::Dim,
            "[ADB] 未建立 USB 转发（可能没有连接设备）".to_string(),
        );
    } else {
        ui.log(
            Fold::None,
            Level::Dim,
            format!("[ADB] 未建立 USB 转发：{msg}"),
        );
    }
}
