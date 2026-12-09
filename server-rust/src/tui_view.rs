//! 界面渲染。只读 App，不改状态。

use qrcode::render::unicode;
use qrcode::QrCode;
use ratatui::layout::{Constraint, Direction, Layout, Rect};
use ratatui::style::{Color, Modifier, Style};
use ratatui::text::{Line, Span};
use ratatui::widgets::{Block, Borders, Clear, List, ListItem, Paragraph};
use ratatui::Frame;

use crate::tui::{App, Mode, Page};
use crate::tui_log::Level;

pub fn draw(f: &mut Frame, app: &App) {
    let chunks = Layout::default()
        .direction(Direction::Vertical)
        .constraints([
            Constraint::Length(5),
            Constraint::Min(3),
            Constraint::Length(1),
        ])
        .split(f.area());

    draw_status(f, app, chunks[0]);
    match app.page {
        Page::Events => draw_log(f, app, chunks[1]),
        Page::Qr => draw_qr(f, app, chunks[1]),
    }
    draw_hints(f, app, chunks[2]);

    if let Some(selected) = app.picker {
        draw_picker(f, app, selected);
    }
}

fn draw_status(f: &mut Frame, app: &App, area: Rect) {
    let mode_style = match app.mode {
        Mode::DryRun => Style::default().fg(Color::Yellow),
        Mode::Inject => Style::default().fg(Color::Green),
    };
    let (code, peers) = app.pair_state();

    let line0 = Line::from(vec![
        Span::styled("● ", Style::default().fg(Color::Green)),
        Span::styled("运行中", Style::default().fg(Color::Green)),
        Span::raw("   模式 "),
        Span::styled(app.mode.label(), mode_style),
        Span::raw("   端口 "),
        Span::styled(app.port.to_string(), Style::default().fg(Color::Cyan)),
        Span::raw("   客户端 "),
        Span::styled(app.clients.to_string(), Style::default().fg(Color::Cyan)),
    ]);

    let line1 = Line::from(vec![
        Span::styled("网卡 ", Style::default().fg(Color::DarkGray)),
        Span::styled(
            format!("{}  {}", app.iface, app.ip),
            Style::default().add_modifier(Modifier::BOLD),
        ),
    ]);

    let line2 = Line::from(vec![
        Span::styled("配对码 ", Style::default().fg(Color::DarkGray)),
        Span::styled(
            code,
            Style::default()
                .fg(Color::Magenta)
                .add_modifier(Modifier::BOLD),
        ),
        Span::styled("  已配对 ", Style::default().fg(Color::DarkGray)),
        Span::styled(format!("{peers} 台"), Style::default().fg(Color::Cyan)),
        Span::styled("  鼠标 ", Style::default().fg(Color::DarkGray)),
        Span::styled(
            format!("{:+.1},{:+.1}", app.mouse.0, app.mouse.1),
            Style::default().fg(Color::DarkGray),
        ),
        Span::styled("  帧 ", Style::default().fg(Color::DarkGray)),
        Span::styled(
            app.move_frames.to_string(),
            Style::default().fg(Color::DarkGray),
        ),
    ]);

    let block = Block::default()
        .borders(Borders::ALL)
        .border_style(Style::default().fg(Color::DarkGray))
        .title(Span::styled(
            " BEDCC SERVER ",
            Style::default().fg(Color::Cyan).add_modifier(Modifier::BOLD),
        ));

    f.render_widget(
        Paragraph::new(vec![line0, line1, line2]).block(block),
        area,
    );
}

fn draw_log(f: &mut Frame, app: &App, area: Rect) {
    let visible = area.height.saturating_sub(2) as usize;
    let total = app.log.len();

    // 只渲染最后 visible 条，最新的贴底
    let items: Vec<ListItem> = app
        .log
        .lines()
        .rev()
        .take(visible)
        .collect::<Vec<_>>()
        .into_iter()
        .rev()
        .map(|line| {
            let mut spans = vec![Span::styled(line.text.clone(), level_style(line.level))];
            if line.count > 1 {
                spans.push(Span::styled(
                    format!("  ×{}", line.count),
                    Style::default()
                        .fg(Color::Yellow)
                        .add_modifier(Modifier::BOLD),
                ));
            }
            ListItem::new(Line::from(spans))
        })
        .collect();

    let title = format!(" 事件流  {total} ");
    let block = Block::default()
        .borders(Borders::ALL)
        .border_style(Style::default().fg(Color::DarkGray))
        .title(Span::styled(title, Style::default().fg(Color::DarkGray)));

    f.render_widget(List::new(items).block(block), area);
}

fn draw_qr(f: &mut Frame, app: &App, area: Rect) {
    let (code, _) = app.pair_state();
    // 手机扫码后把地址、UDP 端口和配对码一起带走
    // pk 是电脑公钥：手机存下它，之后每次连接都核对，中继无法冒充
    let url = format!(
        "bedcc://{}:{}?udp={}&code={}&pk={}",
        app.ip, app.port, app.port, code, app.hostkey
    );

    let block = Block::default()
        .borders(Borders::ALL)
        .border_style(Style::default().fg(Color::Cyan))
        .title(Span::styled(
            " 扫码配对 ",
            Style::default().fg(Color::Cyan),
        ));

    let inner = block.inner(area);
    f.render_widget(block, area);

    let mut lines: Vec<Line> = Vec::new();
    match render_qr(&url) {
        Ok(qr) => {
            // 二维码需要黑白分明，反色会导致部分扫码器识别失败
            for row in qr {
                lines.push(Line::from(Span::styled(
                    row,
                    Style::default().fg(Color::Black).bg(Color::White),
                )));
            }
        }
        Err(e) => lines.push(Line::from(Span::styled(
            format!("二维码生成失败：{e}"),
            Style::default().fg(Color::Red),
        ))),
    }
    lines.push(Line::from(""));
    // 公钥太长，只展示前缀，完整值在 URL 里
    lines.push(Line::from(vec![
        Span::styled("电脑公钥 ", Style::default().fg(Color::DarkGray)),
        Span::styled(
            format!("{}…", &app.hostkey[..app.hostkey.len().min(16)]),
            Style::default().fg(Color::DarkGray),
        ),
        Span::styled("   配对码 ", Style::default().fg(Color::DarkGray)),
        Span::styled(&code, Style::default().fg(Color::Magenta)),
    ]));

    // 底部留出最近事件：配对成功、认证失败都发生在本页，
    // 否则用户看着二维码完全不知道连接是否成功
    let used = lines.len() as u16;
    let spare = inner.height.saturating_sub(used);
    if spare > 2 {
        lines.push(Line::from(""));
        lines.push(Line::from(Span::styled(
            "── 最近事件 ──",
            Style::default().fg(Color::DarkGray),
        )));
        let take = (spare - 2) as usize;
        for line in app.log.lines().rev().take(take).collect::<Vec<_>>().into_iter().rev() {
            let mut spans = vec![Span::styled(line.text.clone(), level_style(line.level))];
            if line.count > 1 {
                spans.push(Span::styled(
                    format!("  ×{}", line.count),
                    Style::default().fg(Color::Yellow),
                ));
            }
            lines.push(Line::from(spans));
        }
    }

    f.render_widget(Paragraph::new(lines), inner);
}

fn render_qr(text: &str) -> Result<Vec<String>, qrcode::types::QrError> {
    let code = QrCode::new(text.as_bytes())?;
    Ok(code
        .render::<unicode::Dense1x2>()
        .quiet_zone(true)
        .build()
        .lines()
        .map(str::to_string)
        .collect())
}

fn draw_hints(f: &mut Frame, app: &App, area: Rect) {
    let page_hint = match app.page {
        Page::Events => "[Tab] 二维码",
        Page::Qr => "[Tab] 事件流",
    };
    let hints = Line::from(vec![
        Span::styled("[G]", Style::default().fg(Color::Cyan)),
        Span::raw(" 模式  "),
        Span::styled("[N]", Style::default().fg(Color::Cyan)),
        Span::raw(" 网卡  "),
        Span::styled("[U]", Style::default().fg(Color::Cyan)),
        Span::raw(" 更新  "),
        Span::styled("[R]", Style::default().fg(Color::Cyan)),
        Span::raw(" USB  "),
        Span::styled("[C]", Style::default().fg(Color::Cyan)),
        Span::raw(" 清屏  "),
        Span::styled(page_hint, Style::default().fg(Color::Cyan)),
        Span::raw("  "),
        Span::styled("[Q]", Style::default().fg(Color::Cyan)),
        Span::raw(" 退出"),
    ]);
    f.render_widget(Paragraph::new(hints), area);
}

fn draw_picker(f: &mut Frame, app: &App, selected: usize) {
    let width = 46.min(f.area().width.saturating_sub(4));
    let height = (app.candidates.len() as u16 + 4).min(f.area().height.saturating_sub(2));
    let x = (f.area().width.saturating_sub(width)) / 2;
    let y = (f.area().height.saturating_sub(height)) / 2;
    let area = Rect::new(x, y, width, height);

    f.render_widget(Clear, area);

    let items: Vec<ListItem> = app
        .candidates
        .iter()
        .enumerate()
        .map(|(i, c)| {
            let style = if i == selected {
                Style::default()
                    .fg(Color::Black)
                    .bg(Color::Cyan)
                    .add_modifier(Modifier::BOLD)
            } else {
                Style::default()
            };
            ListItem::new(Line::from(Span::styled(c.label(), style)))
        })
        .collect();

    let block = Block::default()
        .borders(Borders::ALL)
        .border_style(Style::default().fg(Color::Cyan))
        .title(Span::styled(" 选择网卡 ", Style::default().fg(Color::Cyan)));

    f.render_widget(List::new(items).block(block), area);

    let hint = Line::from(Span::styled(
        "↑↓ 选择   Enter 确认   Esc 取消",
        Style::default().fg(Color::DarkGray),
    ));
    let hint_area = Rect::new(area.x + 2, area.y + area.height - 2, area.width, 1);
    f.render_widget(Paragraph::new(hint), hint_area);
}

fn level_style(level: Level) -> Style {
    match level {
        Level::Key => Style::default().fg(Color::Green),
        Level::Button => Style::default().fg(Color::Blue),
        Level::Dim => Style::default().fg(Color::DarkGray),
        Level::Info => Style::default().fg(Color::Cyan),
        Level::Warn => Style::default().fg(Color::Yellow),
        Level::Error => Style::default().fg(Color::Red),
    }
}
