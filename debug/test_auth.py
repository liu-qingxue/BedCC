#!/usr/bin/env python3
"""认证流程验收脚本（双向握手）。

覆盖五条路径：
1. 未配对设备直接 auth      → 拒绝
2. 配对码错误               → 拒绝
3. 正确配对码配对           → 通过，且服务端签名可被 hostkey 验证
4. 已配对设备挑战应答       → 通过，且服务端签名可被 hostkey 验证
5. 服务端公钥一致性         → 两次连接返回的 hostkey 必须相同

用法: test_auth.py <配对码> <电脑IP>
"""

import asyncio
import json
import os
import sys

import websockets
from cryptography.hazmat.primitives.asymmetric.ed25519 import Ed25519PrivateKey
from cryptography.hazmat.primitives.serialization import Encoding, PublicFormat
from cryptography.exceptions import InvalidSignature

PORT = os.environ.get("AXON_PORT", "6969")
HOST = sys.argv[2] if len(sys.argv) > 2 else "127.0.0.1"
WS_URL = f"ws://{HOST}:{PORT}"


def keypair(seed: bytes):
    sk = Ed25519PrivateKey.from_private_bytes(seed)
    pk = sk.public_key().public_bytes(Encoding.Raw, PublicFormat.Raw).hex()
    return sk, pk


def verify(hostkey_hex, message, sig_hex):
    """用电脑公钥验证签名，失败抛 InvalidSignature。"""
    from cryptography.hazmat.primitives.asymmetric.ed25519 import Ed25519PublicKey

    pub = Ed25519PublicKey.from_public_bytes(bytes.fromhex(hostkey_hex))
    pub.verify(bytes.fromhex(sig_hex), message)


async def recv_json(ws, timeout=3):
    return json.loads(await asyncio.wait_for(ws.recv(), timeout=timeout))


seen_hostkeys = []


async def attempt(name, handler):
    """handler 收到 (ws, challenge) 后决定发什么；返回 (是否通过, 说明)。"""
    try:
        async with websockets.connect(WS_URL) as ws:
            first = await recv_json(ws)
            if first.get("type") != "challenge":
                return False, f"预期 challenge，实际 {first.get('type')}"
            seen_hostkeys.append(first["hostkey"])
            reply = await handler(ws, first["nonce"])
            msg = await recv_json(ws)

            if msg.get("type") != "authok":
                return False, str(msg.get("reason", msg))

            # 双向握手关键点：服务端必须对客户端 nonce 签名
            try:
                verify(first["hostkey"], reply.encode(), msg["sig"])
            except InvalidSignature:
                return False, "服务端签名无效"
            return True, "通过（已验服务端签名）"
    except Exception as e:
        return False, f"{type(e).__name__}: {e}"


def make_handler(sk, pk, code=None):
    """构造一个会生成自己的 nonce 的处理器。"""

    async def handler(ws, server_nonce):
        client_nonce = os.urandom(16).hex()
        if code is not None:
            await ws.send(
                json.dumps({"type": "pair", "pubkey": pk, "code": code, "nonce": client_nonce})
            )
        else:
            sig = sk.sign(server_nonce.encode()).hex()
            await ws.send(
                json.dumps(
                    {"type": "auth", "pubkey": pk, "sig": sig, "nonce": client_nonce}
                )
            )
        return client_nonce

    return handler


async def main():
    code = sys.argv[1] if len(sys.argv) > 1 else ""
    if not code:
        print("用法: test_auth.py <配对码> <电脑IP>")
        return 1

    stranger_sk, stranger_pk = keypair(b"\x11" * 32)
    device_sk, device_pk = keypair(b"\x22" * 32)

    cases = [
        ("未配对设备", make_handler(stranger_sk, stranger_pk), False),
        ("错误配对码", make_handler(stranger_sk, stranger_pk, code="deadbeefdeadbeef"), False),
        ("正确配对码", make_handler(device_sk, device_pk, code=code), True),
        ("已配对应答", make_handler(device_sk, device_pk), True),
    ]

    failures = []
    for name, handler, expect_ok in cases:
        ok, detail = await attempt(name, handler)
        mark = "✓" if ok == expect_ok else "✗"
        print(f"  {mark} {name}: {detail}")
        if ok != expect_ok:
            failures.append(name)

    # 服务端公钥必须稳定，否则手机会一直认为是新电脑
    if len(set(seen_hostkeys)) > 1:
        print("  ✗ 服务端公钥在同一次运行中发生变化")
        failures.append("hostkey 不稳定")
    else:
        print(f"  ✓ 服务端公钥稳定: {seen_hostkeys[0][:16]}…")

    print()
    if failures:
        print(f"未通过: {failures}")
        return 1
    print("全部符合预期")
    return 0


sys.exit(asyncio.run(main()))
