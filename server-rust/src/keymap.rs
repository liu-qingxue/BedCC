//! 键名 → Linux evdev 键码，以及反向查询。
//!
//! 键名沿用 X11 / Linux 的叫法（Return、Prior、Super_L…），与前端 KeySpec.send 一致。
//! 表只写一份，正向注入与反向日志共用，避免两边漂移。

/// 单张表同时服务两个方向：改键位只改这里。
const KEYS: &[(&str, u16)] = &[
    // 字母区：QWERTY 物理扫描码，与字符大小写无关
    ("q", 16), ("w", 17), ("e", 18), ("r", 19), ("t", 20),
    ("y", 21), ("u", 22), ("i", 23), ("o", 24), ("p", 25),
    ("a", 30), ("s", 31), ("d", 32), ("f", 33), ("g", 34),
    ("h", 35), ("j", 36), ("k", 37), ("l", 38),
    ("z", 44), ("x", 45), ("c", 46), ("v", 47), ("b", 48),
    ("n", 49), ("m", 50),
    // 数字行：物理位置固定，Shift 由服务端施加
    ("1", 2), ("2", 3), ("3", 4), ("4", 5), ("5", 6),
    ("6", 7), ("7", 8), ("8", 9), ("9", 10), ("0", 11),
    ("Minus", 12), ("Equal", 13), ("Grave", 41),
    // 符号区
    ("BracketLeft", 26), ("BracketRight", 27), ("Backslash", 43),
    ("Semicolon", 39), ("Apostrophe", 40),
    ("Comma", 51), ("Dot", 52), ("Slash", 53),
    // 控制键
    ("Escape", 1), ("BackSpace", 14), ("Tab", 15), ("Return", 28),
    ("space", 57), ("CapsLock", 58),
    // 编辑簇
    ("Insert", 110), ("Delete", 111), ("Home", 102), ("End", 107),
    ("Prior", 104), // PageUp
    ("Next", 109),  // PageDown
    ("Print", 210),
    // 方向键
    ("Up", 103), ("Down", 108), ("Left", 105), ("Right", 106),
    // 修饰键：前端只发左侧，右侧留给真实键盘
    ("Shift_L", 42), ("Control_L", 29), ("Alt_L", 56), ("Super_L", 125),
    // 功能行
    ("F1", 59), ("F2", 60), ("F3", 61), ("F4", 62),
    ("F5", 63), ("F6", 64), ("F7", 65), ("F8", 66),
    ("F9", 67), ("F10", 68), ("F11", 87), ("F12", 88),
];

/// 查表失败返回 None，调用方负责记录并丢弃该事件 —— 未知键不该中断整条连接。
pub fn keycode(name: &str) -> Option<u16> {
    lookup(name).or_else(|| {
        // 前端只发小写，大写形式在这里兜底
        let lower = name.to_ascii_lowercase();
        if lower == name { None } else { lookup(&lower) }
    })
}

fn lookup(name: &str) -> Option<u16> {
    KEYS.iter().find(|(n, _)| *n == name).map(|(_, c)| *c)
}

/// 注册 uinput 设备时需要把所有可能用到的键码一次性报给内核。
/// Windows 侧不需要预先注册，键码按事件随时翻译，故仅 Linux 使用。
#[cfg(unix)]
pub fn all_keycodes() -> impl Iterator<Item = u16> {
    KEYS.iter().map(|(_, c)| *c)
}

/// 日志用：把键码还原成人类可读的名字。
pub fn name_of(code: u16) -> Option<&'static str> {
    KEYS.iter().find(|(_, c)| *c == code).map(|(n, _)| *n)
}

pub const BTN_LEFT: u16 = 0x110;
pub const BTN_RIGHT: u16 = 0x111;
pub const BTN_MIDDLE: u16 = 0x112;

pub fn button_code(name: &str) -> Option<u16> {
    match name {
        "left" => Some(BTN_LEFT),
        "right" => Some(BTN_RIGHT),
        "middle" => Some(BTN_MIDDLE),
        _ => None,
    }
}

pub fn button_name(code: u16) -> Option<&'static str> {
    match code {
        BTN_LEFT => Some("left"),
        BTN_RIGHT => Some("right"),
        BTN_MIDDLE => Some("middle"),
        _ => None,
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn letters_and_digits() {
        assert_eq!(keycode("a"), Some(30));
        assert_eq!(keycode("z"), Some(44));
        assert_eq!(keycode("0"), Some(11));
        assert_eq!(keycode("1"), Some(2));
    }

    #[test]
    fn uppercase_falls_back() {
        assert_eq!(keycode("A"), Some(30));
        assert_eq!(keycode("SHIFT_L"), None, "带后缀的名字不做折叠");
    }

    #[test]
    fn modifiers_keep_side() {
        assert_eq!(keycode("Shift_L"), Some(42));
        assert_eq!(keycode("Control_L"), Some(29));
        assert_eq!(keycode("Super_L"), Some(125));
    }

    #[test]
    fn named_keys_are_exact() {
        assert_eq!(keycode("space"), Some(57));
        assert_eq!(keycode("Return"), Some(28));
    }

    #[test]
    fn reverse_lookup_matches_forward() {
        for (name, code) in KEYS {
            assert_eq!(keycode(name), Some(*code), "正向查 {name} 失败");
            assert_eq!(name_of(*code), Some(*name), "反向查 {code} 失败");
        }
    }

    #[test]
    fn unknown_returns_none() {
        assert_eq!(keycode("NoSuchKey"), None);
        assert_eq!(name_of(9999), None);
        assert_eq!(button_code("fourth"), None);
    }

    #[test]
    fn buttons() {
        assert_eq!(button_code("left"), Some(BTN_LEFT));
        assert_eq!(button_code("middle"), Some(BTN_MIDDLE));
        assert_eq!(button_name(BTN_RIGHT), Some("right"));
    }
}
