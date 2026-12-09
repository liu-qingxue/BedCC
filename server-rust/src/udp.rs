//! UDP 通道：鼠标移动与滚动。
//!
//! 单独走 UDP 是因为移动事件频率高，走 TCP 会队头阻塞导致光标拖影；
//! 丢一帧无所谓，下一帧会覆盖，这正是 UDP 的语义。
//! 收包不做来源白名单：端口只监听局域网，且伪造移动事件无实际收益。

use tokio::net::UdpSocket;

use crate::protocol::{parse_udp, UdpPacket};
use crate::session::{lock_injector, SharedInjector};
use crate::tui::UiHandle;
use crate::tui_log::{Fold, Level};

pub async fn serve(socket: UdpSocket, injector: SharedInjector, ui: UiHandle) {
    // 协议包固定 9 字节，留余量让超长包也能被读出来诊断
    let mut buf = [0u8; 64];

    loop {
        let (len, peer) = match socket.recv_from(&mut buf).await {
            Ok(v) => v,
            Err(e) => {
                ui.log(Fold::None, Level::Error, format!("[UDP] 接收失败: {e}"));
                continue;
            }
        };

        let mut inj = lock_injector(&injector);
        match parse_udp(&buf[..len]) {
            Some(UdpPacket::Move { dx, dy }) => inj.move_rel(dx, dy),
            Some(UdpPacket::Scroll { dy }) => inj.scroll(dy),
            None => ui.log(
                Fold::None,
                Level::Warn,
                format!("[UDP] 丢弃 {len} 字节的非法包（来自 {peer}）"),
            ),
        }
    }
}
