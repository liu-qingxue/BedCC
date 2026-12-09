//! Windows 注入：通过 SendInput 合成输入。
//!
//! 与 Linux 的 uinput 有个本质差异：uinput 在**内核设备层**伪装成真实硬件，
//! 程序无法区分；SendInput 是**用户态**告诉系统「有人按了键」，
//! 带反作弊的程序可以识别并忽略。对刷网页、看视频、写代码没有影响。
//!
//! 键码在这里做一次转换：本项目内部统一用 Linux evdev 码值，
//! Windows 需要对应的虚拟键码（VK）。

use std::mem::size_of;

use windows_sys::Win32::UI::Input::KeyboardAndMouse::{
    SendInput, INPUT, INPUT_0, INPUT_KEYBOARD, INPUT_MOUSE, KEYBDINPUT, KEYEVENTF_KEYUP,
    MOUSEINPUT, MOUSEEVENTF_LEFTDOWN, MOUSEEVENTF_LEFTUP, MOUSEEVENTF_MIDDLEDOWN,
    MOUSEEVENTF_MIDDLEUP, MOUSEEVENTF_MOVE, MOUSEEVENTF_RIGHTDOWN, MOUSEEVENTF_RIGHTUP,
    MOUSEEVENTF_WHEEL,
};

use super::Injector;
use crate::keymap::{BTN_LEFT, BTN_MIDDLE, BTN_RIGHT};
use crate::tui::UiHandle;
use crate::tui_log::{Fold, Level};

pub struct WinInput {
    ui: UiHandle,
    accum_scroll: f32,
}

impl WinInput {
    pub fn new(ui: UiHandle) -> Result<Self, String> {
        Ok(WinInput {
            ui,
            accum_scroll: 0.0,
        })
    }

    fn send(&mut self, events: &[INPUT]) {
        if events.is_empty() {
            return;
        }
        let sent = unsafe {
            SendInput(
                events.len() as u32,
                events.as_ptr(),
                size_of::<INPUT>() as i32,
            )
        };
        if sent as usize != events.len() {
            self.ui.log(
                Fold::None,
                Level::Error,
                format!(
                    "[注入] SendInput 只送达 {sent}/{} 个事件（可能被 UIPI 拦截，尝试以管理员运行）",
                    events.len()
                ),
            );
        }
    }
}

impl Injector for WinInput {
    fn key(&mut self, code: u16, down: bool) {
        let Some(vk) = vk_from_evdev(code) else {
            self.ui.log(
                Fold::None,
                Level::Warn,
                format!("[注入] 键码 {code} 在 Windows 上没有对应虚拟键"),
            );
            return;
        };
        self.send(&[key_input(vk, down)]);
    }

    fn button(&mut self, code: u16, down: bool) {
        let flag = match (code, down) {
            (c, true) if c == BTN_LEFT => MOUSEEVENTF_LEFTDOWN,
            (c, false) if c == BTN_LEFT => MOUSEEVENTF_LEFTUP,
            (c, true) if c == BTN_RIGHT => MOUSEEVENTF_RIGHTDOWN,
            (c, false) if c == BTN_RIGHT => MOUSEEVENTF_RIGHTUP,
            (c, true) if c == BTN_MIDDLE => MOUSEEVENTF_MIDDLEDOWN,
            (c, false) if c == BTN_MIDDLE => MOUSEEVENTF_MIDDLEUP,
            _ => return,
        };
        self.send(&[mouse_input(0, 0, 0, flag)]);
    }

    fn move_rel(&mut self, dx: f32, dy: f32) {
        // 鼠标移动本身就是整数像素，这里不做累加：
        // SendInput 的 dx/dy 是增量，直接取整即可，残差留到下一帧
        let ix = dx.round() as i32;
        let iy = dy.round() as i32;
        if ix == 0 && iy == 0 {
            return;
        }
        self.send(&[mouse_input(ix, iy, 0, MOUSEEVENTF_MOVE)]);
    }

    fn scroll(&mut self, dy: f32) {
        self.accum_scroll += dy;
        let steps = self.accum_scroll.trunc();
        if steps == 0.0 {
            return;
        }
        self.accum_scroll -= steps;
        // Windows 滚轮以 120 为一格（WHEEL_DELTA，windows-sys 未导出此常量），
        // 正数向上
        let amount = (steps * 120.0) as i32;
        self.send(&[mouse_input(0, 0, amount as u32, MOUSEEVENTF_WHEEL)]);
    }
}

fn key_input(vk: u16, down: bool) -> INPUT {
    INPUT {
        r#type: INPUT_KEYBOARD,
        Anonymous: INPUT_0 {
            ki: KEYBDINPUT {
                wVk: vk,
                wScan: 0,
                dwFlags: if down { 0 } else { KEYEVENTF_KEYUP },
                time: 0,
                dwExtraInfo: 0,
            },
        },
    }
}

fn mouse_input(dx: i32, dy: i32, data: u32, flags: u32) -> INPUT {
    INPUT {
        r#type: INPUT_MOUSE,
        Anonymous: INPUT_0 {
            mi: MOUSEINPUT {
                dx,
                dy,
                mouseData: data,
                dwFlags: flags,
                time: 0,
                dwExtraInfo: 0,
            },
        },
    }
}

/// Linux evdev 码 → Windows 虚拟键码。
///
/// 只翻译本项目实际会发的键；返回 None 时调用方会记一条警告并丢弃，
/// 不会中断连接。
fn vk_from_evdev(code: u16) -> Option<u16> {
    Some(match code {
        // 字母（evdev 扫描码 → VK_A..VK_Z）
        16 => 0x51, // q
        17 => 0x57, // w
        18 => 0x45, // e
        19 => 0x52, // r
        20 => 0x54, // t
        21 => 0x59, // y
        22 => 0x55, // u
        23 => 0x49, // i
        24 => 0x4F, // o
        25 => 0x50, // p
        30 => 0x41, // a
        31 => 0x53, // s
        32 => 0x44, // d
        33 => 0x46, // f
        34 => 0x47, // g
        35 => 0x48, // h
        36 => 0x4A, // j
        37 => 0x4B, // k
        38 => 0x4C, // l
        44 => 0x5A, // z
        45 => 0x58, // x
        46 => 0x43, // c
        47 => 0x56, // v
        48 => 0x42, // b
        49 => 0x4E, // n
        50 => 0x4D, // m

        // 数字
        2 => 0x31,  // 1
        3 => 0x32,  // 2
        4 => 0x33,  // 3
        5 => 0x34,  // 4
        6 => 0x35,  // 5
        7 => 0x36,  // 6
        8 => 0x37,  // 7
        9 => 0x38,  // 8
        10 => 0x39, // 9
        11 => 0x30, // 0

        // 符号（OEM 键）
        12 => 0xBD, // Minus
        13 => 0xBB, // Equal
        41 => 0xC0, // Grave
        26 => 0xDB, // BracketLeft
        27 => 0xDD, // BracketRight
        43 => 0xDC, // Backslash
        39 => 0xBA, // Semicolon
        40 => 0xDE, // Apostrophe
        51 => 0xBC, // Comma
        52 => 0xBE, // Dot
        53 => 0xBF, // Slash

        // 控制键
        1 => 0x1B,   // Escape
        14 => 0x08,  // BackSpace
        15 => 0x09,  // Tab
        28 => 0x0D,  // Return
        57 => 0x20,  // space
        58 => 0x14,  // CapsLock

        // 编辑簇
        110 => 0x2D, // Insert
        111 => 0x2E, // Delete
        102 => 0x24, // Home
        107 => 0x23, // End
        104 => 0x21, // Prior / PageUp
        109 => 0x22, // Next / PageDown
        210 => 0x2C, // Print / PrintScreen

        // 方向键
        103 => 0x26, // Up
        108 => 0x28, // Down
        105 => 0x25, // Left
        106 => 0x27, // Right

        // 修饰键（用左右区分的版本，避免误触另一侧）
        42 => 0xA0,  // Shift_L
        29 => 0xA2,  // Control_L
        56 => 0xA4,  // Alt_L
        125 => 0x5B, // Super_L

        // 功能行
        59 => 0x70, // F1
        60 => 0x71, // F2
        61 => 0x72, // F3
        62 => 0x73, // F4
        63 => 0x74, // F5
        64 => 0x75, // F6
        65 => 0x76, // F7
        66 => 0x77, // F8
        67 => 0x78, // F9
        68 => 0x79, // F10
        87 => 0x7A, // F11
        88 => 0x7B, // F12

        _ => return None,
    })
}
