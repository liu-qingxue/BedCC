//! 控制台初始化。
//!
//! Windows 上默认控制台有三处不适：代码页是 GBK（中文乱码）、
//! 旧 conhost 显示不好 Unicode 块字符（二维码糊掉）、窗口尺寸偏小。
//!
//! 处理方式：
//! - 代码页强制 UTF-8
//! - 双击启动（独占一个新控制台）时，用 wt.exe 在最大化窗口里重启自己一次
//! - 从命令行启动（与父进程共享控制台）时不重启，尊重用户已经在用的终端
//!
//! 重启只允许发生一次：环境变量 BEDCC_RELAUNCHED 存在时绝不再试。
//! 没有这道守卫，一旦 wt 启动失败就会无限开窗口。

pub fn init() {
    #[cfg(windows)]
    windows_setup();
}

#[cfg(windows)]
fn windows_setup() {
    use std::io::Write;

    set_utf8();

    // 守卫 1：已经在 Windows Terminal 里，无需处理
    if std::env::var_os("WT_SESSION").is_some() {
        return;
    }

    // 守卫 2：本次是从上一次启动重开出来的，无论成败都就地运行
    if std::env::var_os("BEDCC_RELAUNCHED").is_some() {
        warn_fallback();
        return;
    }

    // 与父进程共享控制台说明是从命令行启动的，不夺走用户当前的窗口
    if shares_console() {
        return;
    }

    if relaunch_in_terminal() {
        std::process::exit(0);
    }

    // wt.exe 不可用：留在当前控制台，只是窗口尺寸与字形会差一些
    warn_fallback();
    let _ = std::io::stdout().flush();
    std::thread::sleep(std::time::Duration::from_millis(800));
}

/// 当前控制台是否与其他进程共享（即由父进程继承而来）。
///
/// 双击启动的 console 程序会独占一个新建的控制台；
/// 从 cmd / PowerShell 启动时则继承父进程那个控制台。
#[cfg(windows)]
fn shares_console() -> bool {
    use windows_sys::Win32::System::Console::GetConsoleProcessList;

    let mut pids = [0u32; 8];
    let count = unsafe { GetConsoleProcessList(pids.as_mut_ptr(), pids.len() as u32) };
    count > 1
}

#[cfg(windows)]
fn relaunch_in_terminal() -> bool {
    use std::process::Command;

    let Ok(exe) = std::env::current_exe() else {
        return false;
    };
    let Some(dir) = exe.parent() else {
        return false;
    };

    // BEDCC_RELAUNCHED 会随环境传给子进程，从而阻止它再次重启
    Command::new("wt.exe")
        .arg("--maximized")
        .arg("-d")
        .arg(dir)
        .arg(&exe)
        .env("BEDCC_RELAUNCHED", "1")
        .spawn()
        .is_ok()
}

#[cfg(windows)]
fn warn_fallback() {
    use std::io::Write;
    println!();
    println!("  提示：未能切换到 Windows Terminal，二维码与边框可能显示不佳。");
    println!("  继续启动…");
    println!();
    let _ = std::io::stdout().flush();
}

#[cfg(windows)]
fn set_utf8() {
    use windows_sys::Win32::System::Console::{SetConsoleCP, SetConsoleOutputCP};
    const UTF8_CODEPAGE: u32 = 65001;
    unsafe {
        SetConsoleOutputCP(UTF8_CODEPAGE);
        SetConsoleCP(UTF8_CODEPAGE);
    }
}
