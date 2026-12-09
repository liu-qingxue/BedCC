//! 平台相关的路径与目录。
//!
//! 之前 config / pairing / identity 各自复制了一份
//! 「XDG_CONFIG_HOME 或 ~/.config」的推导，Windows 上这套约定并不成立。
//! 集中到这里，加平台时只改这一个文件。

use std::path::PathBuf;

/// 配置根目录：Linux 是 ~/.config/axon，Windows 是 %APPDATA%\axon。
pub fn config_dir() -> Option<PathBuf> {
    #[cfg(unix)]
    {
        let base = match std::env::var_os("XDG_CONFIG_HOME") {
            Some(v) if !v.is_empty() => PathBuf::from(v),
            _ => PathBuf::from(std::env::var_os("HOME")?).join(".config"),
        };
        Some(base.join("axon"))
    }

    #[cfg(windows)]
    {
        // Windows 没有 XDG 约定，配置放漫游 AppData
        let base = std::env::var_os("APPDATA")?;
        Some(PathBuf::from(base).join("axon"))
    }

    #[cfg(not(any(unix, windows)))]
    {
        None
    }
}

/// 已配对设备的公钥列表
pub fn peers_path() -> PathBuf {
    config_dir()
        .unwrap_or_else(|| PathBuf::from("."))
        .join("peers")
}

/// 服务端长期私钥
pub fn host_key_path() -> PathBuf {
    config_dir()
        .unwrap_or_else(|| PathBuf::from("."))
        .join("host_key")
}

/// 可选的配置文件（网卡忽略名单）
pub fn config_path() -> PathBuf {
    config_dir()
        .unwrap_or_else(|| PathBuf::from("."))
        .join("config.toml")
}

/// 把文件权限收紧到仅本用户可读。
///
/// Windows 没有 POSIX 权限位，ACL 设置成本高且默认已经隔离到用户目录，
/// 因此那里什么都不做。
pub fn restrict_to_owner(path: &std::path::Path) {
    #[cfg(unix)]
    {
        use std::os::unix::fs::PermissionsExt;
        std::fs::set_permissions(path, std::fs::Permissions::from_mode(0o600)).ok();
    }
    #[cfg(not(unix))]
    {
        let _ = path;
    }
}
