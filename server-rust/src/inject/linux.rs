//! Linux 注入：通过 /dev/uinput 建一个虚拟设备。
//!
//! 它在**内核设备层**伪装成真实硬件，因此程序无法区分这些事件与物理键盘
//! 发出来的 —— 这也是为什么游戏和反作弊对 uinput 基本不设防。

use evdev::uinput::VirtualDevice;
use evdev::{AttributeSet, EventType, InputEvent, KeyCode, RelativeAxisCode};

use super::Injector;
use crate::keymap::{all_keycodes, BTN_LEFT, BTN_MIDDLE, BTN_RIGHT};
use crate::tui::UiHandle;
use crate::tui_log::{Fold, Level};

/// 真实注入：建一个同时具备键盘与相对鼠标能力的虚拟设备。
pub struct Uinput {
    device: VirtualDevice,
    ui: UiHandle,
    /// 相对移动是整数事件，慢速滑动的不足 1 像素要先攒起来，
    /// 否则每次都被截断成 0，手指缓慢移动时光标纹丝不动
    accum_x: f32,
    accum_y: f32,
    accum_scroll: f32,
}

impl Uinput {
    pub fn new(ui: UiHandle) -> Result<Self, String> {
        let mut keys = AttributeSet::<KeyCode>::new();
        for code in all_keycodes() {
            keys.insert(KeyCode::new(code));
        }
        for btn in [BTN_LEFT, BTN_RIGHT, BTN_MIDDLE] {
            keys.insert(KeyCode::new(btn));
        }

        let mut axes = AttributeSet::<RelativeAxisCode>::new();
        axes.insert(RelativeAxisCode::REL_X);
        axes.insert(RelativeAxisCode::REL_Y);
        axes.insert(RelativeAxisCode::REL_WHEEL);
        axes.insert(RelativeAxisCode::REL_HWHEEL);

        let device = VirtualDevice::builder()
            .map_err(|e| format!("无法访问 uinput：{e}"))?
            .name("BedCC Virtual Input")
            .with_keys(&keys)
            .map_err(|e| format!("注册按键失败：{e}"))?
            .with_relative_axes(&axes)
            .map_err(|e| format!("注册相对轴失败：{e}"))?
            .build()
            .map_err(|e| format!("创建虚拟设备失败：{e}（检查 /dev/uinput 权限）"))?;

        Ok(Uinput {
            device,
            ui,
            accum_x: 0.0,
            accum_y: 0.0,
            accum_scroll: 0.0,
        })
    }

    fn emit(&mut self, events: &[InputEvent]) {
        if let Err(e) = self.device.emit(events) {
            // 界面里提示一次即可，不必中断整条连接
            self.ui
                .log(Fold::None, Level::Error, format!("[注入] 写入失败：{e}"));
        }
    }
}

impl Injector for Uinput {
    fn key(&mut self, code: u16, down: bool) {
        let value = if down { 1 } else { 0 };
        self.emit(&[InputEvent::new(EventType::KEY.0, code, value)]);
    }

    fn button(&mut self, code: u16, down: bool) {
        let value = if down { 1 } else { 0 };
        self.emit(&[InputEvent::new(EventType::KEY.0, code, value)]);
    }

    fn move_rel(&mut self, dx: f32, dy: f32) {
        self.accum_x += dx;
        self.accum_y += dy;
        let ix = self.accum_x.trunc();
        let iy = self.accum_y.trunc();
        if ix == 0.0 && iy == 0.0 {
            return;
        }
        self.accum_x -= ix;
        self.accum_y -= iy;

        let mut events = Vec::new();
        if ix != 0.0 {
            events.push(InputEvent::new(
                EventType::RELATIVE.0,
                RelativeAxisCode::REL_X.0,
                ix as i32,
            ));
        }
        if iy != 0.0 {
            events.push(InputEvent::new(
                EventType::RELATIVE.0,
                RelativeAxisCode::REL_Y.0,
                iy as i32,
            ));
        }
        self.emit(&events);
    }

    fn scroll(&mut self, dy: f32) {
        self.accum_scroll += dy;
        let steps = self.accum_scroll.trunc();
        if steps == 0.0 {
            return;
        }
        self.accum_scroll -= steps;
        self.emit(&[InputEvent::new(
            EventType::RELATIVE.0,
            RelativeAxisCode::REL_WHEEL.0,
            steps as i32,
        )]);
    }
}
