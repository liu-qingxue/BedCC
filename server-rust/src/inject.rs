//! 事件注入抽象。
//!
//! 两个实现：
//! - DryRun 把动作送进界面，不碰内核（--dry-run，也用于排查问题）
//! - Uinput  通过 /dev/uinput 建一个虚拟设备，真实按键与移动
//!
//! 上层只认 Injector，切换模式不需要改协议层半分代码。

use evdev::uinput::VirtualDevice;
use evdev::{AttributeSet, EventType, InputEvent, KeyCode, RelativeAxisCode};

use crate::keymap::{all_keycodes, button_name, name_of};
use crate::tui::{Mode, UiHandle};
use crate::tui_log::{Fold, Level};

pub trait Injector: Send {
    fn key(&mut self, code: u16, down: bool);
    fn button(&mut self, code: u16, down: bool);
    fn move_rel(&mut self, dx: f32, dy: f32);
    fn scroll(&mut self, dy: f32);
}

/// 只记录，不产生任何系统副作用。
pub struct DryRun {
    ui: UiHandle,
}

impl DryRun {
    pub fn new(ui: UiHandle) -> Self {
        DryRun { ui }
    }
}

impl Injector for DryRun {
    fn key(&mut self, code: u16, down: bool) {
        let name = name_of(code).unwrap_or("?");
        let verb = if down { "down" } else { "up" };
        self.ui.log(
            Fold::Key(code, down),
            Level::Key,
            format!("[KEY] {name}({code}) {verb}"),
        );
    }

    fn button(&mut self, code: u16, down: bool) {
        let name = button_name(code).unwrap_or("?");
        let verb = if down { "down" } else { "up" };
        self.ui.log(
            Fold::Button(code, down),
            Level::Button,
            format!("[BTN] {name}({code:#x}) {verb}"),
        );
    }

    // 移动与滚动连续发生，交给日志层折叠成 ×N
    fn move_rel(&mut self, dx: f32, dy: f32) {
        self.ui
            .log(Fold::Move, Level::Dim, format!("[MOVE] dx={dx:+.2} dy={dy:+.2}"));
        self.ui.mouse(dx, dy);
    }

    fn scroll(&mut self, dy: f32) {
        self.ui
            .log(Fold::Scroll, Level::Dim, format!("[SCROLL] dy={dy:+.2}"));
        self.ui.scroll(dy);
    }
}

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
        for btn in [
            crate::keymap::BTN_LEFT,
            crate::keymap::BTN_RIGHT,
            crate::keymap::BTN_MIDDLE,
        ] {
            keys.insert(KeyCode::new(btn));
        }

        let mut axes = AttributeSet::<RelativeAxisCode>::new();
        axes.insert(RelativeAxisCode::REL_X);
        axes.insert(RelativeAxisCode::REL_Y);
        axes.insert(RelativeAxisCode::REL_WHEEL);
        axes.insert(RelativeAxisCode::REL_HWHEEL);

        let device = VirtualDevice::builder()
            .map_err(|e| format!("无法访问 uinput：{e}"))?
            .name("Axon Virtual Input")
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
            self.ui.log(
                Fold::None,
                Level::Error,
                format!("[注入] 写入失败：{e}"),
            );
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

/// 按模式创建注入器。
///
/// 请求真实注入但设备建不起来时，退回 DryRun 并明确告知 ——
/// 直接崩溃会让用户以为手机坏了，而实际上只是本机缺权限。
pub fn create(mode: Mode, ui: UiHandle) -> Box<dyn Injector> {
    match mode {
        Mode::DryRun => Box::new(DryRun::new(ui)),
        Mode::Inject => match Uinput::new(ui.clone()) {
            Ok(dev) => {
                ui.log(
                    Fold::None,
                    Level::Info,
                    "[注入] 虚拟设备已就绪，事件将真实送到系统".to_string(),
                );
                Box::new(dev)
            }
            Err(e) => {
                ui.log(
                    Fold::None,
                    Level::Error,
                    format!("[注入] {e}，已退回 DryRun"),
                );
                Box::new(DryRun::new(ui))
            }
        },
    }
}
