//! 事件注入抽象。
//!
//! 三个实现：
//! - DryRun   把动作送进界面，不碰系统（--dry-run，也用于排查问题）
//! - Linux    通过 /dev/uinput 建虚拟设备，从内核层面伪装成真实硬件
//! - Windows  通过 SendInput 合成输入（第二阶段）
//!
//! 上层只认 Injector，切换实现不需要改协议层半分代码。

#[cfg(unix)]
mod linux;

#[cfg(unix)]
pub use linux::Uinput;

#[cfg(windows)]
mod windows;

#[cfg(windows)]
pub use windows::WinInput;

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

/// 按模式创建注入器。
///
/// 请求真实注入但设备建不起来时，退回 DryRun 并明确告知 ——
/// 直接崩溃会让用户以为手机坏了，而实际上只是本机缺权限。
pub fn create(mode: Mode, ui: UiHandle) -> Box<dyn Injector> {
    match mode {
        Mode::DryRun => Box::new(DryRun::new(ui)),
        Mode::Inject => match build_native(ui.clone()) {
            Ok(dev) => {
                ui.log(
                    Fold::None,
                    Level::Info,
                    "[注入] 虚拟设备已就绪，事件将真实送到系统".to_string(),
                );
                dev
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

#[cfg(unix)]
fn build_native(ui: UiHandle) -> Result<Box<dyn Injector>, String> {
    Ok(Box::new(Uinput::new(ui)?))
}

#[cfg(windows)]
fn build_native(ui: UiHandle) -> Result<Box<dyn Injector>, String> {
    Ok(Box::new(WinInput::new(ui)?))
}

/// 其他平台暂不支持真实注入，一律退回 DryRun。
#[cfg(not(any(unix, windows)))]
fn build_native(_ui: UiHandle) -> Result<Box<dyn Injector>, String> {
    Err("当前平台暂不支持真实注入".into())
}
