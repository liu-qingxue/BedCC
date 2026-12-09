//! 配对与信任库。
//!
//! 认证是单向的：只验客户端有没有私钥。服务端不持密钥对，
//! 因为二维码来自用户自己的屏幕，本身就是可信渠道；
//! 需要防的是「局域网里别人也能连进来」，而不是「手机连错电脑」。
//!
//! 信任库持久化在 ~/.config/axon/peers，每行一个 Ed25519 公钥。
//! 配对码只活在一次运行里，配对成功即换新，用完不落盘。

use std::path::PathBuf;

use ed25519_dalek::{Signature, VerifyingKey};
use rand_core::{OsRng, RngCore};

pub struct Auth {
    code: String,
    peers: Vec<VerifyingKey>,
    peers_path: PathBuf,
}

impl Auth {
    /// 未指定 code 时随机生成；显式指定仅供调试，会削弱一次性配对的意义。
    pub fn load(code: Option<String>) -> Self {
        let peers_path = peers_path();
        let peers = read_peers(&peers_path);
        Auth {
            code: code.unwrap_or_else(|| random_hex(8)),
            peers,
            peers_path,
        }
    }

    pub fn code(&self) -> &str {
        &self.code
    }

    pub fn peer_count(&self) -> usize {
        self.peers.len()
    }

    /// 首次配对：配对码正确就把公钥入库，并立刻换一个新码。
    pub fn try_pair(&mut self, pubkey_hex: &str, code: &str) -> Result<(), String> {
        if code != self.code {
            return Err("配对码不正确".into());
        }
        let key = parse_pubkey(pubkey_hex)?;
        if self.peers.iter().any(|k| k == &key) {
            // 重复配对不报错，但也要换码，避免旧码被反复使用
            self.code = random_hex(8);
            return Ok(());
        }
        self.peers.push(key);
        if let Err(e) = write_peers(&self.peers_path, &self.peers) {
            return Err(format!("公钥入库失败：{e}"));
        }
        self.code = random_hex(8);
        Ok(())
    }

    /// 已配对设备的挑战应答：公钥必须在库里，且签名要对得上。
    pub fn verify(&self, pubkey_hex: &str, message: &[u8], sig_hex: &str) -> Result<(), String> {
        let key = parse_pubkey(pubkey_hex)?;
        if !self.peers.iter().any(|k| k == &key) {
            return Err("该设备未配对".into());
        }
        let sig_bytes = hex_decode(sig_hex).ok_or("签名不是合法十六进制")?;
        let sig_arr: [u8; 64] = sig_bytes
            .try_into()
            .map_err(|_| format!("签名长度应为 64 字节，实际 {}", sig_hex.len() / 2))?;
        let sig = Signature::from_bytes(&sig_arr);
        key.verify_strict(message, &sig)
            .map_err(|_| "签名校验失败".to_string())
    }
}

pub fn random_hex(bytes: usize) -> String {
    let mut buf = vec![0u8; bytes];
    OsRng.fill_bytes(&mut buf);
    hex_encode(&buf)
}

fn parse_pubkey(hex: &str) -> Result<VerifyingKey, String> {
    let raw = hex_decode(hex).ok_or("公钥不是合法十六进制")?;
    let arr: [u8; 32] = raw
        .try_into()
        .map_err(|_| format!("公钥长度应为 32 字节，实际 {}", hex.len() / 2))?;
    VerifyingKey::from_bytes(&arr).map_err(|e| format!("公钥格式错误：{e}"))
}

pub fn hex_encode(bytes: &[u8]) -> String {
    let mut s = String::with_capacity(bytes.len() * 2);
    for b in bytes {
        s.push_str(&format!("{b:02x}"));
    }
    s
}

pub fn hex_decode(s: &str) -> Option<Vec<u8>> {
    if s.len() % 2 != 0 {
        return None;
    }
    (0..s.len())
        .step_by(2)
        .map(|i| u8::from_str_radix(&s[i..i + 2], 16).ok())
        .collect()
}

fn config_dir() -> Option<PathBuf> {
    let base = match std::env::var_os("XDG_CONFIG_HOME") {
        Some(v) if !v.is_empty() => PathBuf::from(v),
        _ => PathBuf::from(std::env::var_os("HOME")?).join(".config"),
    };
    Some(base.join("axon"))
}

fn peers_path() -> PathBuf {
    config_dir()
        .unwrap_or_else(|| PathBuf::from("."))
        .join("peers")
}

fn read_peers(path: &PathBuf) -> Vec<VerifyingKey> {
    let Ok(text) = std::fs::read_to_string(path) else {
        return Vec::new();
    };
    text.lines()
        .map(str::trim)
        .filter(|l| !l.is_empty() && !l.starts_with('#'))
        .filter_map(|l| parse_pubkey(l).ok())
        .collect()
}

fn write_peers(path: &PathBuf, peers: &[VerifyingKey]) -> std::io::Result<()> {
    use std::io::Write;
    if let Some(dir) = path.parent() {
        std::fs::create_dir_all(dir)?;
    }
    let mut text = String::from("# Axon 已配对设备公钥（每行一个，可手动删除以撤销）\n");
    for key in peers {
        text.push_str(&hex_encode(&key.to_bytes()));
        text.push('\n');
    }
    let mut file = std::fs::File::create(path)?;
    file.write_all(text.as_bytes())?;
    // 只有本用户可读：公钥本身不敏感，但列表会暴露哪些设备配对过
    #[cfg(unix)]
    {
        use std::os::unix::fs::PermissionsExt;
        std::fs::set_permissions(path, std::fs::Permissions::from_mode(0o600)).ok();
    }
    Ok(())
}

#[cfg(test)]
mod tests {
    use super::*;
    use ed25519_dalek::Signer;

    fn signed(seed: u8) -> (ed25519_dalek::SigningKey, String) {
        let key = ed25519_dalek::SigningKey::from_bytes(&[seed; 32]);
        let pubhex = hex_encode(&key.verifying_key().to_bytes());
        (key, pubhex)
    }

    fn auth() -> Auth {
        Auth {
            code: "abcd1234".into(),
            peers: Vec::new(),
            peers_path: std::env::temp_dir().join("axon_test_peers"),
        }
    }

    #[test]
    fn pair_with_wrong_code_rejected() {
        let mut a = auth();
        let (_k, pubhex) = signed(1);
        assert!(a.try_pair(&pubhex, "wrong").is_err());
    }

    #[test]
    fn pair_then_verify_signature() {
        let mut a = auth();
        let (key, pubhex) = signed(2);
        let code = a.code.clone();
        a.try_pair(&pubhex, &code).unwrap();

        let nonce = b"nonce-123";
        let sig = hex_encode(&key.sign(nonce).to_bytes());
        assert!(a.verify(&pubhex, nonce, &sig).is_ok());
        // 换个消息签名就不对了
        assert!(a.verify(&pubhex, b"other", &sig).is_err());
    }

    #[test]
    fn unpaired_device_rejected() {
        let a = auth();
        let (_k, pubhex) = signed(3);
        assert!(a.verify(&pubhex, b"m", &"00".repeat(64)).is_err());
    }

    #[test]
    fn code_rotates_after_pairing() {
        let mut a = auth();
        let (_k, pubhex) = signed(4);
        let before = a.code.clone();
        a.try_pair(&pubhex, &before).unwrap();
        assert_ne!(a.code, before, "配对成功后应换新码");
    }

    #[test]
    fn hex_roundtrip() {
        let bytes = [0u8, 1, 15, 16, 255];
        assert_eq!(hex_decode(&hex_encode(&bytes)).unwrap(), bytes);
        assert!(hex_decode("abc").is_none());
        assert!(hex_decode("zz").is_none());
    }
}
