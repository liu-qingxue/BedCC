//! 单个客户端连接的会话状态。
//!
//! 关键职责是「记住自己按下了什么」，断连时把这些全部松开，
//! 否则电脑端会卡在 Shift 一直按着的状态，用户只能去拔键盘。
//! 多个客户端共享同一套注入设备，因此每个会话只释放自己的集合，
//! 不能把别人按着的键一起松掉。

use std::collections::HashSet;
use std::sync::Arc;

use tokio::sync::Mutex;

use crate::inject::Injector;

pub type SharedInjector = Arc<Mutex<Box<dyn Injector>>>;

pub struct Session {
    injector: SharedInjector,
    held_keys: HashSet<u16>,
    held_buttons: HashSet<u16>,
}

impl Session {
    pub fn new(injector: SharedInjector) -> Self {
        Session {
            injector,
            held_keys: HashSet::new(),
            held_buttons: HashSet::new(),
        }
    }

    pub async fn key(&mut self, code: u16, down: bool) {
        if down {
            self.held_keys.insert(code);
        } else {
            self.held_keys.remove(&code);
        }
        self.injector.lock().await.key(code, down);
    }

    pub async fn button(&mut self, code: u16, down: bool) {
        if down {
            self.held_buttons.insert(code);
        } else {
            self.held_buttons.remove(&code);
        }
        self.injector.lock().await.button(code, down);
    }

    pub async fn move_rel(&mut self, dx: f32, dy: f32) {
        self.injector.lock().await.move_rel(dx, dy);
    }

    pub async fn scroll(&mut self, dy: f32) {
        self.injector.lock().await.scroll(dy);
    }

    /// 连接结束时调用。顺序上先松按钮再松键：
    /// 拖拽途中断开时，先松左键可以避免把拖动状态带到下一个操作。
    pub async fn release_all(&mut self) {
        let mut inj = self.injector.lock().await;
        for code in self.held_buttons.drain() {
            inj.button(code, false);
        }
        for code in self.held_keys.drain() {
            inj.key(code, false);
        }
    }

    pub fn held_count(&self) -> usize {
        self.held_keys.len() + self.held_buttons.len()
    }
}
