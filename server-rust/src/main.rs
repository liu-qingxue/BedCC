//! Axon 服务端：把手机上的触摸与按键事件注入到本机。
//!
//! 启动即接管终端，状态与事件流都在固定区域刷新，快捷键操作。
//! 当前处于 DryRun 阶段：协议、连接、UDP 全部真实工作，唯独不碰内核。

mod adb;
mod config;
mod console;
mod identity;
mod inject;
mod keymap;
mod net;
mod paths;
mod pairing;
mod protocol;
mod session;
mod tui;
mod tui_log;
mod tui_view;
mod udp;
mod update;
mod ws;

use std::sync::atomic::AtomicUsize;
use std::sync::{Arc, Mutex};

use tokio::net::{TcpListener, UdpSocket};
use tokio::sync::mpsc::unbounded_channel;

use session::SharedInjector;
use tui::{App, Mode, UiHandle};
use tui_log::{Fold, Level};

const DEFAULT_PORT: u16 = 6969;
/// 端口被占用时向后试探的次数
const PORT_SCAN_LIMIT: u16 = 50;

#[tokio::main]
async fn main() {
    console::init();
    // 清理上一次更新留下的 .old；失败无所谓，属于尽力而为
    update::cleanup_stale();
    let opts = parse_args();
    let start_port = opts.port;

    let cfg = config::load();
    let candidates = net::candidates(&cfg.ignore);
    if candidates.is_empty() {
        eprintln!("没有找到可用的局域网地址。");
        eprintln!("忽略规则来自：{}", cfg.describe());
        eprintln!("可在 {} 中调整 ignore 列表。", config::config_path().display());
        std::process::exit(1);
    }
    let chosen = candidates[0].clone();
    let ip = chosen.ip.to_string();

    let (listener, port) = match bind_tcp(start_port).await {
        Ok(v) => v,
        Err(e) => {
            eprintln!("TCP 端口绑定失败：{e}");
            std::process::exit(1);
        }
    };
    // TCP 与 UDP 端口空间独立，同号绑定互不影响，用户只需记一个数字
    let (udp_socket, udp_port) = match bind_udp(port).await {
        Ok(v) => v,
        Err(e) => {
            eprintln!("UDP 端口绑定失败：{e}");
            std::process::exit(1);
        }
    };

    let auth = Arc::new(Mutex::new(pairing::Auth::load(opts.code.clone())));
    let identity = Arc::new(identity::Identity::load_or_create());
    let hostkey_hex = identity.public_hex();

    let (tx, rx) = unbounded_channel();
    let ui = UiHandle::new(tx);
    // 默认真实注入；--dry-run 用于只看事件不碰系统
    let start_mode = if opts.dry_run { Mode::DryRun } else { Mode::Inject };
    let injector: SharedInjector = Arc::new(Mutex::new(inject::create(start_mode, ui.clone())));

    let clients = Arc::new(AtomicUsize::new(0));
    tokio::spawn(accept_loop(
        listener,
        injector.clone(),
        ui.clone(),
        udp_port,
        clients,
        auth.clone(),
        identity.clone(),
    ));
    tokio::spawn(udp::serve(udp_socket, injector.clone(), ui.clone()));

    adb::setup_reverse(port, &ui);

    if port != start_port {
        ui.log(
            Fold::None,
            Level::Warn,
            format!("[端口] {start_port} 被占用，改用 {port}"),
        );
    }
    if udp_port != port {
        ui.log(
            Fold::None,
            Level::Warn,
            format!("[端口] UDP {port} 被占用，改用 {udp_port}"),
        );
    }
    ui.log(
        Fold::None,
        Level::Info,
        format!(
            "[启动] {}:{}  UDP {}  忽略规则：{}",
            ip,
            port,
            udp_port,
            cfg.describe()
        ),
    );
    if identity.fresh {
        ui.log(
            Fold::None,
            Level::Warn,
            "[身份] 已生成新的电脑密钥，手机上已配对的设备需要重新扫码".to_string(),
        );
    }
    if port != DEFAULT_PORT {
        ui.log(
            Fold::None,
            Level::Warn,
            format!("[提示] 手动连接请写 {}:{}", ip, port),
        );
    }

    let app = App::new(
        start_mode,
        port,
        ip,
        chosen.iface.clone(),
        candidates,
        auth.clone(),
        hostkey_hex,
        injector.clone(),
        ui.clone(),
    );
    tui::run(app, rx).await;
}

/// 从首选端口开始向后找第一个可用端口。
///
/// 只对「端口被占用」做回退；其余错误（权限、地址不可用）直接上报，
/// 因为那些不是换个端口就能解决的。
async fn bind_tcp(preferred: u16) -> Result<(TcpListener, u16), String> {
    let mut last = String::new();
    for offset in 0..PORT_SCAN_LIMIT {
        let Some(port) = preferred.checked_add(offset) else {
            break;
        };
        match TcpListener::bind(("0.0.0.0", port)).await {
            Ok(l) => return Ok((l, port)),
            Err(e) if e.kind() == std::io::ErrorKind::AddrInUse => last = e.to_string(),
            Err(e) => return Err(format!("{port}: {e}")),
        }
    }
    Err(format!(
        "{preferred} 起连续 {PORT_SCAN_LIMIT} 个端口都不可用（{last}）"
    ))
}

async fn bind_udp(preferred: u16) -> Result<(UdpSocket, u16), String> {
    let mut last = String::new();
    for offset in 0..PORT_SCAN_LIMIT {
        let Some(port) = preferred.checked_add(offset) else {
            break;
        };
        match UdpSocket::bind(("0.0.0.0", port)).await {
            Ok(s) => return Ok((s, port)),
            Err(e) if e.kind() == std::io::ErrorKind::AddrInUse => last = e.to_string(),
            Err(e) => return Err(format!("{port}: {e}")),
        }
    }
    Err(format!(
        "{preferred} 起连续 {PORT_SCAN_LIMIT} 个 UDP 端口都不可用（{last}）"
    ))
}

async fn accept_loop(
    listener: TcpListener,
    injector: SharedInjector,
    ui: UiHandle,
    udp_port: u16,
    clients: Arc<AtomicUsize>,
    auth: Arc<Mutex<pairing::Auth>>,
    identity: Arc<identity::Identity>,
) {
    loop {
        // accept 失败通常是瞬时问题（如 fd 耗尽），记录后继续而不是退出
        match listener.accept().await {
            Ok((stream, _peer)) => {
                let injector = injector.clone();
                let ui = ui.clone();
                let clients = clients.clone();
                let auth = auth.clone();
                let identity = identity.clone();
                tokio::spawn(async move {
                    ws::handle_connection(stream, injector, ui, udp_port, clients, auth, identity)
                        .await;
                });
            }
            Err(e) => ui.log(Fold::None, Level::Error, format!("[TCP] accept 失败：{e}")),
        }
    }
}

struct Options {
    port: u16,
    code: Option<String>,
    dry_run: bool,
}

fn parse_args() -> Options {
    let mut port = DEFAULT_PORT;
    let mut code = None;
    let mut dry_run = false;
    let mut args = std::env::args().skip(1);

    while let Some(arg) = args.next() {
        match arg.as_str() {
            "--port" | "-p" => {
                port = match args.next().and_then(|v| v.parse().ok()) {
                    Some(p) => p,
                    None => {
                        eprintln!("--port 需要一个 0-65535 的端口号");
                        std::process::exit(2);
                    }
                }
            }
            "--code" => match args.next() {
                Some(c) if !c.is_empty() => code = Some(c),
                _ => {
                    eprintln!("--code 需要一个非空的配对码");
                    std::process::exit(2);
                }
            },
            "--dry-run" => dry_run = true,
            "-h" | "--help" => {
                print_help();
                std::process::exit(0);
            }
            "-V" | "--version" => {
                println!("bedcc {}", env!("CARGO_PKG_VERSION"));
                std::process::exit(0);
            }
            other => {
                eprintln!("未知参数：{other}");
                print_help();
                std::process::exit(2);
            }
        }
    }

    Options {
        port,
        code,
        dry_run,
    }
}

fn print_help() {
    println!("bedcc {}", env!("CARGO_PKG_VERSION"));
    println!();
    println!("用法: bedcc [选项]");
    println!();
    println!("选项:");
    println!("  -p, --port <端口>   TCP 与 UDP 共用端口，默认 {DEFAULT_PORT}（被占用时自动向后找）");
    println!("      --code <配对码>  固定配对码，仅供调试；不指定则每次启动随机");
    println!("      --dry-run        只在界面显示事件，不注入系统（排查问题用）");
    println!("  -h, --help          显示本帮助");
    println!("  -V, --version       显示版本");
    println!();
    println!("界面快捷键: Tab 切页  G 切换模式  N 选择网卡  U 检查更新  R 重建 USB 转发  C 清屏  Q 退出");
    println!("默认真实注入到系统；加 --dry-run 可只看事件不注入。");
}
