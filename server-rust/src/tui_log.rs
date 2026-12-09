//! 折叠日志缓冲。
//!
//! 鼠标移动每秒几十帧，逐条入列会把事件流刷满。
//! 因此连续同类事件合并成同一行并累加计数（显示为 ×N），
//! 一旦类别变化就另起一行，于是「拖了一下」和「点了十下」都能一眼读出。

use std::collections::VecDeque;

/// 折叠类别。相同类别的连续事件会被合并。
#[derive(Clone, PartialEq, Eq)]
pub enum Fold {
    Move,
    Scroll,
    Key(u16, bool),
    Button(u16, bool),
    /// 不参与折叠
    None,
}

#[derive(Clone, Copy, PartialEq, Eq)]
pub enum Level {
    Key,
    Button,
    Dim,
    Info,
    Warn,
    Error,
}

pub struct Line {
    pub text: String,
    pub level: Level,
    /// 1 表示单次；大于 1 时渲染为 ×N
    pub count: u64,
    fold: Fold,
}

pub struct Log {
    lines: VecDeque<Line>,
    cap: usize,
}

impl Log {
    pub fn new(cap: usize) -> Self {
        Log {
            lines: VecDeque::with_capacity(cap.min(1024)),
            cap,
        }
    }

    pub fn push(&mut self, fold: Fold, level: Level, text: String) {
        if fold != Fold::None {
            if let Some(last) = self.lines.back_mut() {
                if last.fold == fold {
                    // 折叠时保留最新的内容（坐标是实时值）并累加次数
                    last.count += 1;
                    last.text = text;
                    return;
                }
            }
        }

        if self.lines.len() >= self.cap {
            self.lines.pop_front();
        }
        self.lines.push_back(Line {
            text,
            level,
            count: 1,
            fold,
        });
    }

    pub fn lines(&self) -> impl DoubleEndedIterator<Item = &Line> {
        self.lines.iter()
    }

    pub fn len(&self) -> usize {
        self.lines.len()
    }

    pub fn clear(&mut self) {
        self.lines.clear();
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn log() -> Log {
        Log::new(10)
    }

    #[test]
    fn consecutive_same_fold_collapses() {
        let mut l = log();
        l.push(Fold::Move, Level::Dim, "m1".into());
        l.push(Fold::Move, Level::Dim, "m2".into());
        l.push(Fold::Move, Level::Dim, "m3".into());
        assert_eq!(l.len(), 1);
        let line = l.lines().next().unwrap();
        assert_eq!(line.count, 3);
        // 保留最新内容，便于看到实时坐标
        assert_eq!(line.text, "m3");
    }

    #[test]
    fn different_fold_starts_new_line() {
        let mut l = log();
        l.push(Fold::Move, Level::Dim, "m1".into());
        l.push(Fold::Scroll, Level::Dim, "s1".into());
        assert_eq!(l.len(), 2);
    }

    #[test]
    fn none_never_collapses() {
        let mut l = log();
        l.push(Fold::None, Level::Info, "a".into());
        l.push(Fold::None, Level::Info, "b".into());
        assert_eq!(l.len(), 2);
    }

    #[test]
    fn capacity_drops_oldest() {
        let mut l = Log::new(3);
        for i in 0..5 {
            l.push(Fold::None, Level::Info, format!("l{i}"));
        }
        assert_eq!(l.len(), 3);
        assert_eq!(l.lines().next().unwrap().text, "l2");
    }
}
