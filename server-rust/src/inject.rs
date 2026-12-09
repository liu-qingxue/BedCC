//! 事件注入抽象。
//!
//! 本阶段只有 DryRun：把要注入的动作送进界面，不碰内核。
//! 后续加入 Uinput 实现，通过模式切换在两者间选择，
//! 于是协议层和注入层可以分别验收，出错时也能一眼判断是哪一层。

use crate::keymap::{button_name, name_of};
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

/// 按模式创建注入器。Inject 尚未实现，先一律回落到 DryRun。
pub fn create(mode: Mode, ui: UiHandle) -> Box<dyn Injector> {
    match mode {
        Mode::DryRun => Box::new(DryRun::new(ui)),
        Mode::Inject => Box::new(DryRun::new(ui)),
    }
}
