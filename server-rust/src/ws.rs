//! WebSocket 连接处理。
//!
//! 非本机连接必须先过认证：要么用二维码里的配对码换一个信任位，
//! 要么用已配对私钥对 nonce 签名。USB（127.0.0.1）直接放行 ——
//! 物理接触本身已是最高权限，token 拦不住任何东西。
//!
//! 任何退出路径都必须走 release_all，否则手机一断线，
//! 电脑就卡在「Shift 一直按着」。

use std::sync::atomic::{AtomicUsize, Ordering};
use std::sync::{Arc, Mutex};
use std::time::Duration;

use futures_util::stream::{SplitSink, SplitStream};
use futures_util::{SinkExt, StreamExt};
use tokio::net::TcpStream;
use tokio_tungstenite::tungstenite::Message;
use tokio_tungstenite::WebSocketStream;

use crate::identity::Identity;
use crate::keymap;
use crate::pairing::{random_hex, Auth};
use crate::protocol::{ClientMessage, ServerMessage};
use crate::session::{Session, SharedInjector};
use crate::tui::UiHandle;
use crate::tui_log::{Fold, Level};

/// 认证握手的最长等待时间：超时就断开，避免半开连接一直占着。
const AUTH_TIMEOUT: Duration = Duration::from_secs(15);

type Sink = SplitSink<WebSocketStream<TcpStream>, Message>;
type Stream = SplitStream<WebSocketStream<TcpStream>>;

pub async fn handle_connection(
    stream: TcpStream,
    injector: SharedInjector,
    ui: UiHandle,
    udp_port: u16,
    clients: Arc<AtomicUsize>,
    auth: Arc<Mutex<Auth>>,
    identity: Arc<Identity>,
) {
    let peer_addr = stream.peer_addr().ok();
    let peer = peer_addr
        .map(|a| a.to_string())
        .unwrap_or_else(|| "unknown".into());
    // adb reverse 转发进来的连接源地址就是回环，据此免认证
    let is_local = peer_addr.map(|a| a.ip().is_loopback()).unwrap_or(false);

    let ws = match tokio_tungstenite::accept_async(stream).await {
        Ok(ws) => ws,
        Err(e) => {
            ui.log(Fold::None, Level::Error, format!("[WS] 握手失败 {peer}: {e}"));
            return;
        }
    };

    let (mut sink, mut incoming) = ws.split();

    if !is_local {
        match authenticate(&mut sink, &mut incoming, &auth, &identity, &peer, &ui).await {
            Ok(kind) => ui.log(
                Fold::None,
                Level::Info,
                format!("[AUTH] {peer} 认证通过（{kind}）"),
            ),
            Err(reason) => {
                ui.log(Fold::None, Level::Warn, format!("[AUTH] {peer} 被拒绝：{reason}"));
                let msg = serde_json::to_string(&ServerMessage::auth_fail(reason)).unwrap_or_default();
                let _ = sink.send(Message::Text(msg)).await;
                return;
            }
        }
    }

    ui.log(Fold::None, Level::Info, format!("[WS] 客户端接入 {peer}"));
    ui.clients(clients.fetch_add(1, Ordering::SeqCst) + 1);

    let hello =
        serde_json::to_string(&ServerMessage::hello(udp_port)).expect("Hello 序列化不可能失败");
    if let Err(e) = sink.send(Message::Text(hello)).await {
        ui.log(
            Fold::None,
            Level::Error,
            format!("[WS] Hello 发送失败 {peer}: {e}"),
        );
        ui.clients(clients.fetch_sub(1, Ordering::SeqCst).saturating_sub(1));
        return;
    }

    let mut session = Session::new(injector);
    while let Some(frame) = incoming.next().await {
        match frame {
            Ok(Message::Text(text)) => dispatch(&text, &mut session, &ui).await,
            Ok(Message::Ping(payload)) => {
                let _ = sink.send(Message::Pong(payload)).await;
            }
            Ok(Message::Close(_)) => break,
            Ok(_) => {}
            Err(e) => {
                ui.log(Fold::None, Level::Error, format!("[WS] 读取失败 {peer}: {e}"));
                break;
            }
        }
    }

    let held = session.held_count();
    session.release_all().await;
    ui.clients(clients.fetch_sub(1, Ordering::SeqCst).saturating_sub(1));
    if held > 0 {
        ui.log(
            Fold::None,
            Level::Info,
            format!("[WS] 客户端断开 {peer}，已释放 {held} 个按键"),
        );
    } else {
        ui.log(Fold::None, Level::Info, format!("[WS] 客户端断开 {peer}"));
    }
}

/// 返回认证方式说明，用于日志。
async fn authenticate(
    sink: &mut Sink,
    incoming: &mut Stream,
    auth: &Arc<Mutex<Auth>>,
    identity: &Arc<Identity>,
    peer: &str,
    ui: &UiHandle,
) -> Result<&'static str, String> {
    let nonce = random_hex(16);
    // 带上服务端公钥：客户端据此核对对面是不是二维码里那台电脑
    let challenge =
        serde_json::to_string(&ServerMessage::challenge(nonce.clone(), identity.public_hex()))
            .map_err(|e| e.to_string())?;
    sink.send(Message::Text(challenge))
        .await
        .map_err(|e| format!("发送挑战失败：{e}"))?;

    let frame = tokio::time::timeout(AUTH_TIMEOUT, incoming.next())
        .await
        .map_err(|_| "认证超时".to_string())?
        .ok_or("连接在认证前关闭")?
        .map_err(|e| format!("读取认证消息失败：{e}"))?;

    let text = match frame {
        Message::Text(t) => t,
        _ => return Err("认证阶段只接受文本帧".into()),
    };

    let cmd: ClientMessage =
        serde_json::from_str(&text).map_err(|e| format!("认证消息无法解析：{e}"))?;

    // 客户端自生成的随机数，随后由服务端签名回传，供它确认对面是真电脑
    let client_nonce = match &cmd {
        ClientMessage::Pair { nonce, .. } | ClientMessage::Auth { nonce, .. } => nonce.clone(),
        _ => return Err("认证阶段必须先发送 pair 或 auth".into()),
    };
    if client_nonce.len() < 16 {
        return Err("客户端 nonce 过短，无法防止重放".into());
    }

    // 版本对比只做提示，不断开连接：两端版本不一致时，
    // 告诉用户该更新哪一边 —— 总是版本低的那一边。
    let client_version = match &cmd {
        ClientMessage::Pair { version, .. } | ClientMessage::Auth { version, .. } => {
            version.clone()
        }
        _ => String::new(),
    };
    if !client_version.is_empty() {
        let ours = env!("CARGO_PKG_VERSION");
        match crate::protocol::compare_versions(&client_version, ours) {
            Some(std::cmp::Ordering::Less) => ui.log(
                Fold::None,
                Level::Warn,
                format!("[版本] 手机端 v{client_version} 低于电脑端 v{ours}，建议更新手机 App"),
            ),
            Some(std::cmp::Ordering::Greater) => ui.log(
                Fold::None,
                Level::Warn,
                format!("[版本] 手机端 v{client_version} 高于电脑端 v{ours}，建议更新电脑端"),
            ),
            _ => {}
        }
    }

    // 锁只在同步的校验过程中持有，避免 MutexGuard 跨 await
    let (paired, peer_count) = {
        let mut guard = auth.lock().map_err(|_| "信任库被污染".to_string())?;
        match &cmd {
            ClientMessage::Pair { pubkey, code, .. } => {
                guard.try_pair(pubkey, code)?;
                (true, guard.peer_count())
            }
            ClientMessage::Auth { pubkey, sig, .. } => {
                guard.verify(pubkey, nonce.as_bytes(), sig)?;
                (false, 0)
            }
            _ => unreachable!("前面已过滤"),
        }
    };

    if paired {
        ui.log(
            Fold::None,
            Level::Info,
            format!("[PAIR] 新设备已配对 {peer}，当前共 {peer_count} 台"),
        );
    }

    // 对客户端 nonce 签名：手机验证通过才说明对面握着 host_key 私钥
    let ok = serde_json::to_string(&ServerMessage::auth_ok(
        identity.sign_hex(client_nonce.as_bytes()),
    ))
    .unwrap_or_default();
    let _ = sink.send(Message::Text(ok)).await;

    Ok(if paired { "扫码配对" } else { "已配对设备" })
}

async fn dispatch(text: &str, session: &mut Session, ui: &UiHandle) {
    let msg: ClientMessage = match serde_json::from_str(text) {
        Ok(m) => m,
        Err(e) => {
            ui.log(
                Fold::None,
                Level::Warn,
                format!("[WARN] 无法解析 {text}: {e}"),
            );
            return;
        }
    };

    match msg {
        ClientMessage::Key { key, down } => match keymap::keycode(&key) {
            Some(code) => session.key(code, down).await,
            None => warn_unknown(ui, "键名", &key),
        },
        ClientMessage::Button { button, down } => match keymap::button_code(&button) {
            Some(code) => session.button(code, down).await,
            None => warn_unknown(ui, "按钮", &button),
        },
        ClientMessage::Move { dx, dy } => session.move_rel(dx as f32, dy as f32).await,
        ClientMessage::Scroll { dy } => session.scroll(dy as f32).await,
        ClientMessage::Click { button } => match keymap::button_code(&button) {
            Some(code) => {
                session.button(code, true).await;
                session.button(code, false).await;
            }
            None => warn_unknown(ui, "按钮", &button),
        },
        ClientMessage::Mousedown { button } => match keymap::button_code(&button) {
            Some(code) => session.button(code, true).await,
            None => warn_unknown(ui, "按钮", &button),
        },
        ClientMessage::Mouseup { button } => match keymap::button_code(&button) {
            Some(code) => session.button(code, false).await,
            None => warn_unknown(ui, "按钮", &button),
        },
        ClientMessage::Type { text } => {
            ui.log(
                Fold::None,
                Level::Warn,
                format!("[WARN] type 消息暂不支持，请改用 key 事件: {text:?}"),
            );
        }
        // 已认证后再发认证消息属于异常，记录但不中断
        ClientMessage::Pair { .. } | ClientMessage::Auth { .. } => {
            ui.log(
                Fold::None,
                Level::Warn,
                "[WARN] 连接已认证，忽略重复的认证消息".to_string(),
            );
        }
    }
}

fn warn_unknown(ui: &UiHandle, kind: &str, name: &str) {
    ui.log(Fold::None, Level::Warn, format!("[WARN] 未知{kind} {name:?}"));
}
