//! 服务端长期身份。
//!
//! 没有它，手机只能证明「自己有私钥」，无法证明「对面是那台电脑」——
//! 局域网里一次 ARP 中继就能让手机连上假服务端并交出配对码。
//! 加入服务端密钥对后，握手变成双向：
//!   手机验电脑的签名（二维码里带了电脑公钥），电脑验手机的签名。
//!
//! 私钥存 ~/.config/axon/host_key，权限 600，与 peers 同目录。

use std::path::PathBuf;

use ed25519_dalek::{Signature, Signer, SigningKey, VerifyingKey};

use crate::pairing::{hex_decode, hex_encode};

pub struct Identity {
    signing: SigningKey,
    /// 本次启动是否新建（新建时手机需要重新扫码）
    pub fresh: bool,
}

impl Identity {
    pub fn load_or_create() -> Self {
        let path = key_path();

        if let Ok(text) = std::fs::read_to_string(&path) {
            if let Some(raw) = hex_decode(text.trim()) {
                if let Ok(arr) = <[u8; 32]>::try_from(raw.as_slice()) {
                    {
                        let signing = SigningKey::from_bytes(&arr);
                        return Identity {
                            signing,
                            fresh: false,
                        };
                    }
                }
            }
            // 文件损坏时不要静默覆盖，否则手机上已存的公钥会莫名其妙失配
            eprintln!(
                "服务端密钥文件 {} 无法解析，将重新生成（手机需重新扫码）",
                path.display()
            );
        }

        let signing = SigningKey::generate(&mut rand_core::OsRng);
        if let Err(e) = write_key(&path, &signing) {
            eprintln!("服务端密钥保存失败（本次仍可运行）：{e}");
        }
        Identity {
            signing,
            fresh: true,
        }
    }

    pub fn public_hex(&self) -> String {
        hex_encode(&self.signing.verifying_key().to_bytes())
    }

    pub fn sign_hex(&self, message: &[u8]) -> String {
        hex_encode(&self.signing.sign(message).to_bytes())
    }

    /// 供测试使用：用给定种子构造
    #[cfg(test)]
    pub fn from_seed(seed: u8) -> Self {
        Identity {
            signing: SigningKey::from_bytes(&[seed; 32]),
            fresh: false,
        }
    }
}

/// 客户端侧校验服务端签名。服务端自身不走这条路，
/// 保留它作为协议参考实现，也方便将来写集成测试。
#[allow(dead_code)]
pub fn verify_host(public_hex: &str, message: &[u8], sig_hex: &str) -> Result<(), String> {
    let raw = hex_decode(public_hex).ok_or("电脑公钥不是合法十六进制")?;
    let arr: [u8; 32] = raw
        .try_into()
        .map_err(|_| "电脑公钥长度应为 32 字节")?;
    let key = VerifyingKey::from_bytes(&arr).map_err(|e| format!("电脑公钥格式错误：{e}"))?;

    let sig_raw = hex_decode(sig_hex).ok_or("签名不是合法十六进制")?;
    let sig_arr: [u8; 64] = sig_raw.try_into().map_err(|_| "签名长度应为 64 字节")?;
    key.verify_strict(message, &Signature::from_bytes(&sig_arr))
        .map_err(|_| "电脑签名校验失败".to_string())
}

fn config_dir() -> Option<PathBuf> {
    let base = match std::env::var_os("XDG_CONFIG_HOME") {
        Some(v) if !v.is_empty() => PathBuf::from(v),
        _ => PathBuf::from(std::env::var_os("HOME")?).join(".config"),
    };
    Some(base.join("axon"))
}

fn key_path() -> PathBuf {
    config_dir()
        .unwrap_or_else(|| PathBuf::from("."))
        .join("host_key")
}

fn write_key(path: &PathBuf, signing: &SigningKey) -> std::io::Result<()> {
    use std::io::Write;
    if let Some(dir) = path.parent() {
        std::fs::create_dir_all(dir)?;
    }
    let mut file = std::fs::File::create(path)?;
    file.write_all(hex_encode(&signing.to_bytes()).as_bytes())?;
    file.write_all(b"\n")?;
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

    #[test]
    fn sign_and_verify_roundtrip() {
        let id = Identity::from_seed(7);
        let pubhex = id.public_hex();
        let msg = b"nonce-abc";
        let sig = id.sign_hex(msg);
        assert!(verify_host(&pubhex, msg, &sig).is_ok());
        assert!(verify_host(&pubhex, b"tampered", &sig).is_err());
    }

    #[test]
    fn wrong_host_key_rejects() {
        let id = Identity::from_seed(8);
        let other = Identity::from_seed(9);
        let sig = id.sign_hex(b"m");
        assert!(verify_host(&other.public_hex(), b"m", &sig).is_err());
    }
}
