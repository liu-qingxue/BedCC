//! 终端界面：状态区 + 事件流 + 快捷键栏。
//!
//! 启动即接管整个终端（alternate screen + raw mode），
//! 所有输出改走消息通道，由这一个循环统一渲染，
//! 因此日志不会再把界面推着往上滚。

use crossterm::event::{Event, KeyCode, KeyEvent, KeyEventKind, KeyModifiers};
use crossterm::execute;
use crossterm::terminal::{
    disable_raw_mode, enable_raw_mode, EnterAlternateScreen, LeaveAlternateScreen,
};
use ratatui::backend::CrosstermBackend;
use ratatui::Terminal;
use tokio::sync::mpsc::{unbounded_channel, UnboundedReceiver, UnboundedSender};

use std::sync::{Arc, Mutex as StdMutex};

use crate::net::Candidate;
use crate::pairing::Auth;
use crate::session::SharedInjector;
use crate::tui_log::{Fold, Level, Log};

#[derive(Clone, Copy, PartialEq, Eq)]
pub enum Mode {
    DryRun,
    Inject,
}

impl Mode {
    pub fn label(&self) -> &'static str {
        match self {
            Mode::DryRun => "DryRun（只打印）",
            Mode::Inject => "注入到系统",
        }
    }
    pub fn toggle(&self) -> Mode {
        match self {
            Mode::DryRun => Mode::Inject,
            Mode::Inject => Mode::DryRun,
        }
    }
}

/// 主区域的两个同级页面，Tab 切换
#[derive(Clone, Copy, PartialEq, Eq)]
pub enum Page {
    Events,
    Qr,
}

impl Page {
    fn toggle(&self) -> Page {
        match self {
            Page::Events => Page::Qr,
            Page::Qr => Page::Events,
        }
    }
}

pub enum UiMsg {
    Log(Fold, Level, String),
    Mouse(f32, f32),
    Scroll(f32),
    Clients(usize),
    /// 更新检查完毕；Some 表示有待安装的新版本
    UpdateChecked(Option<crate::update::Release>),
    /// 更新安装结束；Ok 为安装后的路径
    UpdateInstalled(Result<String, String>),
}

/// 各处记录日志用的小句柄，克隆开销极低。
#[derive(Clone)]
pub struct UiHandle {
    tx: UnboundedSender<UiMsg>,
}

impl UiHandle {
    pub fn new(tx: UnboundedSender<UiMsg>) -> Self {
        UiHandle { tx }
    }

    pub fn log(&self, fold: Fold, level: Level, text: impl Into<String>) {
        let _ = self.tx.send(UiMsg::Log(fold, level, text.into()));
    }
    pub fn mouse(&self, dx: f32, dy: f32) {
        let _ = self.tx.send(UiMsg::Mouse(dx, dy));
    }
    pub fn scroll(&self, dy: f32) {
        let _ = self.tx.send(UiMsg::Scroll(dy));
    }
    pub fn clients(&self, n: usize) {
        let _ = self.tx.send(UiMsg::Clients(n));
    }
    pub fn set_pending_release(&self, release: crate::update::Release) {
        let _ = self.tx.send(UiMsg::UpdateChecked(Some(release)));
    }
    pub fn update_checked_none(&self) {
        let _ = self.tx.send(UiMsg::UpdateChecked(None));
    }
    pub fn update_installed(&self, result: Result<String, String>) {
        let _ = self.tx.send(UiMsg::UpdateInstalled(result));
    }
}

pub struct App {
    pub mode: Mode,
    pub port: u16,
    pub ip: String,
    pub iface: String,
    pub clients: usize,
    pub mouse: (f32, f32),
    pub move_frames: u64,
    pub last_scroll: f32,
    pub log: Log,
    pub candidates: Vec<Candidate>,
    pub picker: Option<usize>,
    pub quit: bool,
    /// U 键的更新请求正在进行，避免重复触发
    pub update_busy: bool,
    /// 已查到但尚未安装的新版本
    pub pending_release: Option<crate::update::Release>,
    pub page: Page,
    pub auth: Arc<StdMutex<Auth>>,
    /// 服务端公钥，写进二维码供手机核对身份
    pub hostkey: String,
    /// 真正干活的注入器，切模式时原地替换
    pub injector: SharedInjector,
    pub ui: UiHandle,
    /// 退出时把最终模式带回主流程，便于未来切换真实注入
    pub result: Mode,
}

impl App {
    pub fn new(
        mode: Mode,
        port: u16,
        ip: String,
        iface: String,
        candidates: Vec<Candidate>,
        auth: Arc<StdMutex<Auth>>,
        hostkey: String,
        injector: SharedInjector,
        ui: UiHandle,
    ) -> Self {
        App {
            mode,
            port,
            ip,
            iface,
            clients: 0,
            mouse: (0.0, 0.0),
            move_frames: 0,
            last_scroll: 0.0,
            log: Log::new(500),
            candidates,
            picker: None,
            quit: false,
            update_busy: false,
            pending_release: None,
            page: Page::Events,
            auth,
            hostkey,
            injector,
            ui,
            result: mode,
        }
    }

    /// 当前配对码与已配对设备数，供状态栏与二维码页使用
    pub fn pair_state(&self) -> (String, usize) {
        match self.auth.lock() {
            Ok(a) => (a.code().to_string(), a.peer_count()),
            Err(_) => (String::new(), 0),
        }
    }

    /// U 键：已查到新版就直接装，否则先查。
    ///
    /// 网络请求是阻塞的，一律丢到阻塞线程池，结果通过事件流回来 ——
    /// TUI 的重绘与按键不能被一次连接超时卡住。
    fn handle_update(&mut self) {
        if self.update_busy {
            self.log.push(
                Fold::None,
                Level::Warn,
                "[更新] 正在处理上一个请求，请稍候".to_string(),
            );
            return;
        }

        // 已有待装的版本：这次直接安装
        if let Some(release) = self.pending_release.take() {
            self.log.push(
                Fold::None,
                Level::Info,
                format!("[更新] 正在下载 v{}…", release.version),
            );
            self.update_busy = true;
            let ui = self.ui.clone();
            tokio::spawn(async move {
                let result =
                    tokio::task::spawn_blocking(move || crate::update::install(&release)).await;
                match result {
                    Ok(Ok(path)) => {
                        ui.log(
                            Fold::None,
                            Level::Info,
                            format!("[更新] 已安装到 {}，重启后生效", path.display()),
                        );
                        ui.update_installed(Ok(path.display().to_string()));
                    }
                    Ok(Err(e)) => {
                        ui.log(Fold::None, Level::Error, format!("[更新] {e}"));
                        ui.update_installed(Err(e));
                    }
                    Err(e) => {
                        let msg = format!("任务异常：{e}");
                        ui.log(Fold::None, Level::Error, format!("[更新] {msg}"));
                        ui.update_installed(Err(msg));
                    }
                }
            });
            return;
        }

        self.log
            .push(Fold::None, Level::Info, "[更新] 正在检查…".to_string());
        self.update_busy = true;
        let ui = self.ui.clone();
        tokio::spawn(async move {
            let result = tokio::task::spawn_blocking(crate::update::check).await;
            match result {
                Ok(Ok(Some(release))) => {
                    let version = release.version.clone();
                    ui.log(
                        Fold::None,
                        Level::Warn,
                        format!(
                            "[更新] 发现新版本 v{version}（当前 v{}），再次按 U 下载并安装",
                            env!("CARGO_PKG_VERSION")
                        ),
                    );
                    ui.set_pending_release(release);
                }
                Ok(Ok(None)) => {
                    ui.log(
                        Fold::None,
                        Level::Info,
                        format!("[更新] 已是最新版本（v{}）", env!("CARGO_PKG_VERSION")),
                    );
                    ui.update_checked_none();
                }
                Ok(Err(e)) => {
                    ui.log(Fold::None, Level::Warn, format!("[更新] 检查失败：{e}"));
                    ui.update_checked_none();
                }
                Err(e) => {
                    ui.log(Fold::None, Level::Error, format!("[更新] 任务异常：{e}"));
                    ui.update_checked_none();
                }
            }
        });
    }

    fn apply(&mut self, msg: UiMsg) {
        match msg {
            UiMsg::Log(fold, level, text) => self.log.push(fold, level, text),
            UiMsg::Mouse(dx, dy) => {
                self.mouse = (dx, dy);
                self.move_frames += 1;
            }
            UiMsg::Scroll(dy) => self.last_scroll = dy,
            UiMsg::Clients(n) => self.clients = n,
            UiMsg::UpdateChecked(release) => {
                self.update_busy = false;
                self.pending_release = release;
            }
            UiMsg::UpdateInstalled(result) => {
                self.update_busy = false;
                if let Err(e) = result {
                    self.log.push(Fold::None, Level::Error, format!("[更新] {e}"));
                }
            }
        }
    }

    fn handle_key(&mut self, key: KeyEvent) {
        // Ctrl+C 与 q 都退出，保持与普通 CLI 习惯一致
        if key.modifiers.contains(KeyModifiers::CONTROL) && key.code == KeyCode::Char('c') {
            self.quit = true;
            return;
        }

        // 网卡选择弹窗独占按键
        if let Some(selected) = self.picker {
            match key.code {
                KeyCode::Esc => self.picker = None,
                KeyCode::Up => self.picker = Some(selected.saturating_sub(1)),
                KeyCode::Down => {
                    if selected + 1 < self.candidates.len() {
                        self.picker = Some(selected + 1);
                    }
                }
                KeyCode::Enter => {
                    if let Some(c) = self.candidates.get(selected) {
                        self.iface = c.iface.clone();
                        self.ip = c.ip.to_string();
                        self.log.push(
                            Fold::None,
                            Level::Info,
                            format!("切换网卡 → {} {}", c.iface, c.ip),
                        );
                    }
                    self.picker = None;
                }
                _ => {}
            }
            return;
        }

        match key.code {
            KeyCode::Tab => self.page = self.page.toggle(),
            KeyCode::Char('q') | KeyCode::Char('Q') => self.quit = true,
            KeyCode::Char('g') | KeyCode::Char('G') => {
                self.mode = self.mode.toggle();
                self.result = self.mode;
                // 原地替换注入器：设备建不起来时 create 会退回 DryRun 并记一条错误
                {
                    let mut guard = crate::session::lock_injector(&self.injector);
                    *guard = crate::inject::create(self.mode, self.ui.clone());
                }
                self.log.push(
                    Fold::None,
                    Level::Info,
                    format!("切换模式 → {}", self.mode.label()),
                );
            }
            KeyCode::Char('n') | KeyCode::Char('N') => {
                if self.candidates.len() <= 1 {
                    self.log.push(
                        Fold::None,
                        Level::Warn,
                        "只有一个可用网卡，无需切换".into(),
                    );
                } else {
                    self.picker = Some(
                        self.candidates
                            .iter()
                            .position(|c| c.iface == self.iface)
                            .unwrap_or(0),
                    );
                }
            }
            // USB 隧道是一次性的：adb server 重启、拔插、手机重开调试都会让它消失。
            // 手机端无法自行重建（它没有执行 adb 的权限），只能由这里补上。
            KeyCode::Char('r') | KeyCode::Char('R') => {
                self.log.push(
                    Fold::None,
                    Level::Info,
                    format!("重建 USB 转发 tcp:{}…", self.port),
                );
                crate::adb::setup_reverse(self.port, &self.ui);
            }
            KeyCode::Char('c') | KeyCode::Char('C') => self.log.clear(),
            // 更新：U 键两段式。先查，发现新版后再按一次才下载安装。
            // 查网络要阻塞，放到阻塞线程池，结果通过事件流回来。
            KeyCode::Char('u') | KeyCode::Char('U') => self.handle_update(),
            _ => {}
        }
    }
}

/// 启动键盘读取线程，按键通过 channel 回到主循环。
fn spawn_key_reader() -> UnboundedReceiver<KeyEvent> {
    let (tx, rx) = unbounded_channel();
    std::thread::spawn(move || loop {
        match crossterm::event::read() {
            Ok(Event::Key(k)) => {
                // 只收「按下」。系统会把按住不放拆成一串 Repeat 事件，
                // 而 TUI 里的快捷键都是切换型，重复执行会让页面疯狂闪烁。
                // 这只是过滤事件类型，不引入任何按键状态管理。
                if k.kind != KeyEventKind::Press {
                    continue;
                }
                if tx.send(k).is_err() {
                    break;
                }
            }
            Ok(_) => {}
            Err(_) => break,
        }
    });
    rx
}

pub async fn run(mut app: App, mut rx: UnboundedReceiver<UiMsg>) {
    if let Err(e) = run_inner(&mut app, &mut rx).await {
        // 终端状态由 run_inner 的 guard 恢复，这里只报告原因
        eprintln!("界面异常退出：{e}");
    }
}

async fn run_inner(app: &mut App, rx: &mut UnboundedReceiver<UiMsg>) -> std::io::Result<()> {
    enable_raw_mode()?;
    let mut stdout = std::io::stdout();
    execute!(stdout, EnterAlternateScreen)?;
    let mut terminal = Terminal::new(CrosstermBackend::new(stdout))?;

    let mut keys = spawn_key_reader();
    let mut ticker = tokio::time::interval(std::time::Duration::from_millis(120));

    let outcome = loop {
        if let Err(e) = terminal.draw(|f| crate::tui_view::draw(f, app)) {
            break Err(e);
        }
        if app.quit {
            break Ok(());
        }

        tokio::select! {
            Some(msg) = rx.recv() => app.apply(msg),
            Some(key) = keys.recv() => app.handle_key(key),
            _ = ticker.tick() => {}
        }
    };

    disable_raw_mode().ok();
    execute!(terminal.backend_mut(), LeaveAlternateScreen).ok();
    terminal.show_cursor().ok();
    outcome
}
