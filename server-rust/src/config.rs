//! 配置：只保存一条信息 —— 显示 IP 时应该忽略哪些网卡。
//!
//! 存在的意义是消除歧义：机器上常有 Clash 的 TUN（198.18.x.x）、
//! Waydroid、docker 网桥，自动挑 IP 时很容易挑到手机根本连不上的那个。
//! 文件不存在时静默使用内置默认，不生成文件。

use std::path::PathBuf;

/// 按名称前缀匹配，所以写 "br-" 就能一次排掉所有网桥。
const DEFAULT_IGNORE: &[&str] = &[
    "lo",
    "docker",
    "veth",
    "br-",
    "virbr",
    "tun",
    "tap",
    "Meta",     // Clash TUN
    "waydroid", // Waydroid 容器
];

#[derive(serde::Deserialize)]
struct FileConfig {
    ignore: Option<Vec<String>>,
}

pub enum Source {
    Builtin,
    File(PathBuf),
    /// 文件存在但读不了或解析失败：退回内置默认，同时把原因告诉用户
    Broken(PathBuf, String),
}

pub struct Config {
    pub ignore: Vec<String>,
    pub source: Source,
}

pub fn load() -> Config {
    let Some(path) = config_path() else {
        return builtin();
    };
    if !path.exists() {
        return builtin();
    }

    let text = match std::fs::read_to_string(&path) {
        Ok(t) => t,
        Err(e) => {
            return Config {
                ignore: defaults(),
                source: Source::Broken(path, e.to_string()),
            }
        }
    };

    match toml::from_str::<FileConfig>(&text) {
        Ok(cfg) => Config {
            ignore: cfg.ignore.unwrap_or_else(defaults),
            source: Source::File(path),
        },
        Err(e) => Config {
            ignore: defaults(),
            source: Source::Broken(path, e.to_string()),
        },
    }
}

pub fn config_path() -> Option<PathBuf> {
    let base = match std::env::var_os("XDG_CONFIG_HOME") {
        Some(v) if !v.is_empty() => PathBuf::from(v),
        _ => PathBuf::from(std::env::var_os("HOME")?).join(".config"),
    };
    Some(base.join("axon").join("config.toml"))
}

fn builtin() -> Config {
    Config {
        ignore: defaults(),
        source: Source::Builtin,
    }
}

fn defaults() -> Vec<String> {
    DEFAULT_IGNORE.iter().map(|s| s.to_string()).collect()
}

impl Config {
    pub fn describe(&self) -> String {
        match &self.source {
            Source::Builtin => "内置默认".into(),
            Source::File(p) => format!("{}", p.display()),
            Source::Broken(p, e) => format!("{} 读取失败（{e}），已用内置默认", p.display()),
        }
    }
}
