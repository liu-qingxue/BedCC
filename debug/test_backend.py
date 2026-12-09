#!/usr/bin/env python3
"""后端 DryRun 阶段的验收脚本。

覆盖三件事：
1. 连接后必须立刻收到 hello，且 app 字段为 axon
2. key / button / UDP 三类事件都能被解析并打印
3. 客户端断开时，按住的键被服务端释放（日志里应出现 Ctrl up）

用法：先启动 ./target/debug/axon，再运行本脚本。
"""

import asyncio
import json
import socket
import struct

WS_URL = "ws://127.0.0.1:6969"
UDP_ADDR = ("127.0.0.1", 6970)


def udp_move(dx, dy):
    return struct.pack(">Bff", 0, dx, dy)


def udp_scroll(dy):
    # 滚动时 dy 放在第一个 float 位置，与前端 UdpClient 一致
    return struct.pack(">Bff", 1, dy, 0.0)


async def main():
    async with __import__("websockets").connect(WS_URL) as ws:
        hello = json.loads(await asyncio.wait_for(ws.recv(), timeout=2))
        print("收到 hello:", hello)
        assert hello.get("app") == "axon", "对面不是 Axon"
        assert hello.get("proto") == 2, "协议版本不匹配"

        events = [
            {"type": "key", "key": "Shift_L", "down": True},
            {"type": "key", "key": "a", "down": True},
            {"type": "key", "key": "a", "down": False},
            {"type": "key", "key": "Shift_L", "down": False},
            {"type": "key", "key": "Return", "down": True},
            {"type": "key", "key": "Return", "down": False},
            {"type": "button", "button": "left", "down": True},
            {"type": "button", "button": "left", "down": False},
            {"type": "key", "key": "NoSuchKey", "down": True},
        ]
        for ev in events:
            await ws.send(json.dumps(ev))
            await asyncio.sleep(0.04)

        sock = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
        sock.sendto(udp_move(12.5, -3.25), UDP_ADDR)
        sock.sendto(udp_scroll(2.0), UDP_ADDR)
        sock.close()
        await asyncio.sleep(0.2)

        # 故意不松开 Ctrl，验证服务端断连时会替我们松开
        await ws.send(json.dumps({"type": "key", "key": "Control_L", "down": True}))
        await asyncio.sleep(0.15)

    print("客户端已断开")


asyncio.run(main())
