//! 线上协议定义：WebSocket 上的 JSON 消息与 UDP 上的二进制包。
//!
//! 前端只描述「发生了什么事件」，不携带任何字符或组合结果，
//! 大小写、快捷键效果都由本端根据当前按键状态自行推导。

use serde::{Deserialize, Serialize};

/// 协议版本，前端握手时校验；不兼容时前端应提示升级而不是硬连。
pub const PROTO_VERSION: u32 = 2;

/// 客户端 → 服务端。`type` 字段决定变体，多余字段被忽略。
#[derive(Debug, Deserialize)]
#[serde(tag = "type", rename_all = "lowercase")]
pub enum ClientMessage {
    /// 状态式按键：down=true 为按下，false 为释放。
    Key { key: String, down: bool },
    /// 状态式鼠标按钮：left / right / middle。
    Button { button: String, down: bool },
    /// 相对移动，UDP 不可用时回落到这里。
    Move { dx: f64, dy: f64 },
    /// 滚轮，UDP 不可用时回落到这里。
    Scroll { dy: f64 },
    /// 兼容旧客户端的整次点击。
    Click { button: String },
    Mousedown { button: String },
    Mouseup { button: String },
    /// 整段文本，走无状态路径，需自行维护 Shift 状态。
    Type { text: String },

    /// 首次配对：配对码来自二维码，配对成功后该码作废。
    /// nonce 是客户端生成的随机数，服务端必须对它签名，供客户端验证对面是真电脑
    Pair {
        pubkey: String,
        code: String,
        nonce: String,
        /// 客户端版本号，用于两端版本对比
        #[serde(default)]
        version: String,
    },
    /// 已配对设备的挑战应答：
    /// sig = 客户端私钥对服务端 nonce 的签名
    /// nonce = 客户端新生成的随机数，等对方签名回来
    Auth {
        pubkey: String,
        sig: String,
        nonce: String,
        /// 客户端版本号，用于两端版本对比
        #[serde(default)]
        version: String,
    },
}

/// 服务端 → 客户端。连接建立后立即推送 Hello，
/// 使客户端能确认对面确实是 Axon 并拿到 UDP 端口。
#[derive(Debug, Serialize)]
#[serde(tag = "type", rename_all = "lowercase")]
pub enum ServerMessage {
    Hello {
        app: &'static str,
        proto: u32,
        version: &'static str,
        udp: u16,
    },
    /// 认证挑战：带上服务端公钥供客户端核对（防中继冒充），
    /// 客户端必须对 nonce 签名
    Challenge { nonce: String, hostkey: String },
    /// 认证通过：sig 为服务端对客户端 nonce 的签名，
    /// 客户端用二维码里的 hostkey 验证，确认对面拿着对应的私钥
    AuthOk { sig: String },
    /// 认证失败，连接将被关闭
    AuthFail { reason: String },
}

impl ServerMessage {
    pub fn challenge(nonce: String, hostkey: String) -> Self {
        ServerMessage::Challenge { nonce, hostkey }
    }

    pub fn auth_ok(sig: String) -> Self {
        ServerMessage::AuthOk { sig }
    }

    pub fn auth_fail(reason: impl Into<String>) -> Self {
        ServerMessage::AuthFail {
            reason: reason.into(),
        }
    }

    pub fn hello(udp: u16) -> Self {
        ServerMessage::Hello {
            app: "bedcc",
            proto: PROTO_VERSION,
            version: env!("CARGO_PKG_VERSION"),
            udp,
        }
    }
}

/// UDP 数据报解析结果。
#[derive(Debug, Clone, Copy, PartialEq)]
pub enum UdpPacket {
    Move { dx: f32, dy: f32 },
    Scroll { dy: f32 },
}

/// UDP 包固定 9 字节：1 字节类型 + 两个大端 f32。
///
/// 类型 0（移动）时两个 f32 依次是 dx、dy；
/// 类型 1（滚动）时第一个 f32 才是 dy，第二个位置留空 —— 这是前端既有布局，
/// 服务端必须按同样的偏移读取，不能「顺手」当成 dx。
pub fn parse_udp(buf: &[u8]) -> Option<UdpPacket> {
    if buf.len() != 9 {
        return None;
    }
    let first = f32::from_be_bytes([buf[1], buf[2], buf[3], buf[4]]);
    let second = f32::from_be_bytes([buf[5], buf[6], buf[7], buf[8]]);
    match buf[0] {
        0 => Some(UdpPacket::Move { dx: first, dy: second }),
        1 => Some(UdpPacket::Scroll { dy: first }),
        _ => None,
    }
}

/// 比较两个语义化版本号，只取前三段数字，忽略预发布后缀。
/// 无法解析时返回 None，调用方应当静默跳过而不报错。
pub fn compare_versions(a: &str, b: &str) -> Option<std::cmp::Ordering> {
    fn parse(v: &str) -> Option<(u32, u32, u32)> {
        let core = v.trim().trim_start_matches(['v', 'V']);
        let core = core.split(['-', '+']).next()?;
        let mut parts = core.split('.');
        let major = parts.next()?.parse().ok()?;
        let minor = parts.next().unwrap_or("0").parse().ok()?;
        let patch = parts.next().unwrap_or("0").parse().ok()?;
        Some((major, minor, patch))
    }
    Some(parse(a)?.cmp(&parse(b)?))
}

#[cfg(test)]
mod version_tests {
    use super::compare_versions;
    use std::cmp::Ordering;

    #[test]
    fn compares_numeric_parts() {
        assert_eq!(compare_versions("0.2.0", "0.1.9"), Some(Ordering::Greater));
        assert_eq!(compare_versions("1.0.0", "1.0.0"), Some(Ordering::Equal));
        assert_eq!(compare_versions("0.1.0", "0.10.0"), Some(Ordering::Less));
    }

    #[test]
    fn tolerates_prefix_and_suffix() {
        assert_eq!(compare_versions("v0.2.0", "0.2.0"), Some(Ordering::Equal));
        assert_eq!(compare_versions("0.2.0-beta", "0.2.0"), Some(Ordering::Equal));
        assert_eq!(compare_versions("1", "1.0.0"), Some(Ordering::Equal));
    }

    #[test]
    fn rejects_garbage() {
        assert_eq!(compare_versions("", "1.0.0"), None);
        assert_eq!(compare_versions("abc", "1.0.0"), None);
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn key_message_parses() {
        let m: ClientMessage =
            serde_json::from_str(r#"{"type":"key","key":"Shift_L","down":true}"#).unwrap();
        match m {
            ClientMessage::Key { key, down } => {
                assert_eq!(key, "Shift_L");
                assert!(down);
            }
            other => panic!("预期 Key，实际 {other:?}"),
        }
    }

    #[test]
    fn button_message_parses() {
        let m: ClientMessage =
            serde_json::from_str(r#"{"type":"button","button":"left","down":false}"#).unwrap();
        assert!(matches!(m, ClientMessage::Button { down: false, .. }));
    }

    #[test]
    fn udp_move_roundtrip() {
        // 类型 0 + dx=1.5 + dy=-2.0，均大端
        let mut buf = [0u8; 9];
        buf[0] = 0;
        buf[1..5].copy_from_slice(&1.5f32.to_be_bytes());
        buf[5..9].copy_from_slice(&(-2.0f32).to_be_bytes());
        assert_eq!(
            parse_udp(&buf),
            Some(UdpPacket::Move { dx: 1.5, dy: -2.0 })
        );
    }

    #[test]
    fn udp_scroll_reads_first_slot() {
        let mut buf = [0u8; 9];
        buf[0] = 1;
        buf[1..5].copy_from_slice(&3.0f32.to_be_bytes());
        assert_eq!(parse_udp(&buf), Some(UdpPacket::Scroll { dy: 3.0 }));
    }

    #[test]
    fn udp_rejects_wrong_length() {
        assert_eq!(parse_udp(&[0u8; 8]), None);
    }
}
