//! 电脑端手动更新。
//!
//! 只做「查 + 下载 + 替换文件」，不自动重启进程 ——
//! 用户下次启动就是新版本。这样避免在 Linux 上 exec 自己、
//! 在 Windows 上处理进程占用那套麻烦事。
//!
//! 触发方式由 TUI 的 U 键决定，结果写进事件流。

use std::path::{Path, PathBuf};

const RELEASES_API: &str = "https://api.github.com/repos/liu-qingxue/BedCC/releases/latest";
const USER_AGENT: &str = "BedCC-Server-Updater";

#[derive(Clone)]
pub struct Release {
    pub version: String,
    pub url: String,
    pub size: u64,
}

/// 查询最新版本。返回 Ok(None) 表示已是最新。
pub fn check() -> Result<Option<Release>, String> {
    let agent = ureq::AgentBuilder::new()
        .timeout(std::time::Duration::from_secs(10))
        .user_agent(USER_AGENT)
        .build();

    let resp = match agent
        .get(RELEASES_API)
        .set("Accept", "application/vnd.github+json")
        .call()
    {
        Ok(r) => r,
        // 仓库还没发布过任何 release：不是错误，只是没有可更新的东西
        Err(ureq::Error::Status(404, _)) => return Ok(None),
        Err(e) => return Err(format!("{e}")),
    };

    let body: serde_json::Value = resp
        .into_json()
        .map_err(|e| format!("响应不是合法 JSON：{e}"))?;

    let tag = body["tag_name"].as_str().unwrap_or_default();
    if tag.is_empty() {
        return Err("响应里没有 tag_name".into());
    }

    let current = env!("CARGO_PKG_VERSION");
    match crate::protocol::compare_versions(tag, current) {
        Some(std::cmp::Ordering::Greater) => {}
        Some(_) => return Ok(None),
        None => return Err(format!("无法解析版本号 {tag}")),
    }

    let want = asset_name();
    let assets = body["assets"].as_array().cloned().unwrap_or_default();
    let asset = assets
        .iter()
        .find(|a| a["name"].as_str() == Some(want.as_str()))
        .ok_or_else(|| format!("release 里没有名为 {want} 的产物"))?;

    Ok(Some(Release {
        version: tag.trim_start_matches(['v', 'V']).to_string(),
        url: asset["browser_download_url"]
            .as_str()
            .unwrap_or_default()
            .to_string(),
        size: asset["size"].as_u64().unwrap_or(0),
    }))
}

/// 下载并替换当前可执行文件。
///
/// 替换用「先改名走旧文件、再写入新的」：这是唯一在
/// 运行中的 Linux 与 Windows 上都成立的方式 ——
/// 两个平台都不允许直接覆盖正在执行的二进制。
pub fn install(release: &Release) -> Result<PathBuf, String> {
    let exe = std::env::current_exe().map_err(|e| format!("找不到自身路径：{e}"))?;
    let new_path = exe.with_extension("new");
    let old_path = exe.with_extension("old");

    let _ = std::fs::remove_file(&new_path);

    let agent = ureq::AgentBuilder::new()
        .timeout(std::time::Duration::from_secs(120))
        .user_agent(USER_AGENT)
        .build();
    let resp = agent
        .get(&release.url)
        .call()
        .map_err(|e| format!("下载失败：{e}"))?;

    let mut reader = resp.into_reader();
    let mut file =
        std::fs::File::create(&new_path).map_err(|e| format!("无法写入 {}：{e}", new_path.display()))?;
    let written = std::io::copy(&mut reader, &mut file).map_err(|e| format!("写入失败：{e}"))?;
    drop(file);

    if release.size > 0 && written != release.size {
        let _ = std::fs::remove_file(&new_path);
        return Err(format!(
            "下载不完整：期望 {} 字节，实际 {written}",
            release.size
        ));
    }

    #[cfg(unix)]
    {
        use std::os::unix::fs::PermissionsExt;
        std::fs::set_permissions(&new_path, std::fs::Permissions::from_mode(0o755))
            .map_err(|e| format!("设置执行权限失败：{e}"))?;
    }

    // 旧文件先挪走；运行中的二进制允许 rename，不允许覆盖
    let _ = std::fs::remove_file(&old_path);
    std::fs::rename(&exe, &old_path).map_err(|e| format!("无法移动旧文件：{e}"))?;

    if let Err(e) = std::fs::rename(&new_path, &exe) {
        // 换不上就退回去，别把用户留在一个没有可执行文件的状态
        let _ = std::fs::rename(&old_path, &exe);
        return Err(format!("替换失败（已回滚）：{e}"));
    }

    Ok(exe)
}

/// GitHub release 里本平台对应的产物名。
fn asset_name() -> String {
    let os = std::env::consts::OS;
    let arch = std::env::consts::ARCH;
    let ext = if os == "windows" { ".exe" } else { "" };
    format!("bedcc-{os}-{arch}{ext}")
}

/// 清理上次更新留下的 .old 文件，启动时调用即可。
pub fn cleanup_stale() {
    let Ok(exe) = std::env::current_exe() else {
        return;
    };
    let old = exe.with_extension("old");
    remove_quietly(&old);
}

fn remove_quietly(path: &Path) {
    let _ = std::fs::remove_file(path);
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn asset_name_matches_platform() {
        let name = asset_name();
        assert!(name.starts_with("bedcc-"));
        assert!(name.contains(std::env::consts::OS));
    }
}
