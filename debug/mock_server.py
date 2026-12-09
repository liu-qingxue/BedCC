#!/usr/bin/env python3
"""
Axon 协议调试服务器。

用途：第二阶段验证「安卓端发出的字段是否符合预期」。
它不模拟任何输入行为，只把手机端发来的东西原样打出来。

监听：
  - TCP 6969  WebSocket（键盘 / 鼠标点击事件，JSON 文本）
  - UDP 6970  二进制高速通道（鼠标移动 / 滚动，9 字节）

鼠标移动频率很高，按 500ms 窗口累加后汇总打印，不逐帧刷屏。

用法：
  python3 debug/mock_server.py

手机端连接：
  ws://<本机局域网 IP>:6969/ws
"""

import asyncio
import json
import struct
import sys
from datetime import datetime

WS_PORT = 6969
UDP_PORT = 6970
MOVE_FLUSH_SECONDS = 0.5

TAG_COLOR = {
    "move": "\033[36m",
    "scroll": "\033[35m",
    "click": "\033[33m",
    "mousedown": "\033[33m",
    "mouseup": "\033[33m",
    "button": "\033[33m",
    "type": "\033[32m",
    "key": "\033[32m",
    "keycombo": "\033[32m",
}
RESET = "\033[0m"

# 当前处于按下状态的键 / 按钮，用来直观看出修饰键是否真的生效
PRESSED = set()


def ts() -> str:
    return datetime.now().strftime("%H:%M:%S.%f")[:-3]


class MoveAccumulator:
    """把高频移动帧累加成一行，指定周期汇总输出"""

    def __init__(self):
        self.dx = 0.0
        self.dy = 0.0
        self.count = 0

    def add(self, dx: float, dy: float):
        self.dx += dx
        self.dy += dy
        self.count += 1

    def flush(self):
        if self.count == 0:
            return
        color = TAG_COLOR["move"]
        print(
            f"[{ts()}] {color}[UDP] move     {RESET}"
            f"累计 dx={self.dx:+7.1f} dy={self.dy:+7.1f}  ({self.count} 帧)"
        )
        self.dx = 0.0
        self.dy = 0.0
        self.count = 0


MOVE_ACC = MoveAccumulator()


def format_ws(data: dict) -> str:
    t = data.get("type", "?")
    color = TAG_COLOR.get(t, "\033[37m")

    # 状态式事件：显示按下/松开方向，并实时回显当前按住的键
    if t in ("key", "button"):
        name = data.get("key") or data.get("button") or "?"
        down = bool(data.get("down"))
        if down:
            PRESSED.add(name)
        else:
            PRESSED.discard(name)
        arrow = "\u2193按下" if down else "\u2191松开"
        held = "+".join(sorted(PRESSED)) if PRESSED else "-"
        return f"{color}[WS ] {t:<8}{RESET} {name:<12} {arrow}   [按住: {held}]"

    body = {k: v for k, v in data.items() if k != "type"}
    return f"{color}[WS ] {t:<8}{RESET} {json.dumps(body, ensure_ascii=False)}"


async def ws_handler(ws):
    peer = ws.remote_address
    print(f"\033[90m[{ts()}] 连接  {peer[0]}:{peer[1]}\033[0m")
    try:
        async for message in ws:
            try:
                data = json.loads(message)
            except json.JSONDecodeError:
                print(f"[WS ] 非 JSON: {message!r}")
                continue
            print(f"[{ts()}] {format_ws(data)}")
    except Exception as exc:
        if "ConnectionClosed" not in type(exc).__name__:
            print(f"\033[31m[WS ] 异常: {exc}\033[0m")
    finally:
        MOVE_ACC.flush()
        if PRESSED:
            print(f"\033[31m[{ts()}] 警告：断连时仍有按键未释放: {', '.join(sorted(PRESSED))}\033[0m")
            PRESSED.clear()
        print(f"\033[90m[{ts()}] 断开  {peer[0]}:{peer[1]}\033[0m")


class UdpProtocol(asyncio.DatagramProtocol):
    """UDP 包：1 字节类型 + 4 字节 float dx + 4 字节 float dy（大端）"""

    def datagram_received(self, data, addr):
        if len(data) < 9:
            print(f"[{ts()}] \033[31m[UDP] 长度异常 {len(data)}: {data!r}\033[0m")
            return
        kind, dx, dy = struct.unpack(">Bff", data[:9])
        if kind == 0:
            MOVE_ACC.add(dx, dy)
        else:
            color = TAG_COLOR["scroll"]
            print(f"[{ts()}] {color}[UDP] scroll   {RESET}dy={dy:+.2f}")


async def move_flusher():
    while True:
        await asyncio.sleep(MOVE_FLUSH_SECONDS)
        MOVE_ACC.flush()


async def main():
    loop = asyncio.get_running_loop()

    await loop.create_datagram_endpoint(
        UdpProtocol, local_addr=("0.0.0.0", UDP_PORT)
    )
    print(f"UDP  监听 0.0.0.0:{UDP_PORT}")

    flusher = asyncio.create_task(move_flusher())

    import websockets
    async with websockets.serve(ws_handler, "0.0.0.0", WS_PORT):
        print(f"WS   监听 0.0.0.0:{WS_PORT}")
        print(f"\n手机端填写: ws://<本机局域网IP>:{WS_PORT}/ws")
        print("鼠标移动每 %dms 汇总一次；按 Ctrl+C 停止\n%s"
              % (MOVE_FLUSH_SECONDS * 1000, "-" * 60))
        try:
            await asyncio.Future()
        finally:
            flusher.cancel()


if __name__ == "__main__":
    try:
        asyncio.run(main())
    except KeyboardInterrupt:
        print("\n已停止")
    except OSError as exc:
        print(f"启动失败: {exc}", file=sys.stderr)
        print("端口 6969/6970 可能被占用，先停掉旧的 axon 服务。", file=sys.stderr)
        sys.exit(1)
