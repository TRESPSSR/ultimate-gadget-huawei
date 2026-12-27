#!/usr/bin/env python3
"""Minimal CLI for UltimateGadget's loopback Huawei P2P HTTP/SSE bridge (Play flavor).

Reads the bearer token from --token or the BRIDGE_TOKEN environment variable.
Connects strictly to 127.0.0.1 (default port 18421).
"""

import argparse
import json
import os
import sys
import urllib.error
import urllib.request


def make_headers(bearer_value: str, content_type: str = None):
    headers = {"Authorization": f"Bearer {bearer_value}"}
    if content_type:
        headers["Content-Type"] = content_type
    return headers


def do_request(base_url: str, path: str, bearer_value: str, method: str = "GET", body: bytes = None, content_type: str = None):
    req = urllib.request.Request(
        f"{base_url}{path}",
        data=body,
        headers=make_headers(bearer_value, content_type),
        method=method,
    )
    try:
        with urllib.request.urlopen(req, timeout=30) as resp:
            print(resp.read().decode("utf-8", errors="replace"))
    except urllib.error.HTTPError as e:
        sys.stderr.write(f"HTTP {e.code}: {e.read().decode('utf-8', errors='replace')}\n")
        sys.exit(1)


def stream_events(base_url: str, bearer_value: str):
    req = urllib.request.Request(
        f"{base_url}/v1/events",
        headers=make_headers(bearer_value),
        method="GET",
    )
    try:
        with urllib.request.urlopen(req, timeout=None) as resp:
            for raw_line in resp:
                line = raw_line.decode("utf-8", errors="replace").rstrip("\r\n")
                if line:
                    print(line, flush=True)
    except KeyboardInterrupt:
        pass


def main():
    parser = argparse.ArgumentParser(description="UltimateGadget local Huawei P2P bridge client")
    parser.add_argument("--port", type=int, default=18421, help="Loopback server port (default 18421)")
    parser.add_argument("--token", default=os.environ.get("BRIDGE_TOKEN", ""), help="Bearer value (or set BRIDGE_TOKEN)")
    sub = parser.add_subparsers(dest="cmd", required=True)

    sub.add_parser("status", help="GET /v1/status")
    sub.add_parser("events", help="Stream GET /v1/events (SSE)")

    p_send = sub.add_parser("send", help="POST /v1/p2p/send")
    p_send.add_argument("watch_package")
    p_send.add_argument("payload", help="UTF-8 string or JSON payload")
    p_send.add_argument("--fingerprint", default="")

    p_ping = sub.add_parser("ping", help="POST /v1/p2p/ping")
    p_ping.add_argument("watch_package")

    p_inst = sub.add_parser("install", help="POST /v1/apps/install")
    p_inst.add_argument("bin_path")
    p_inst.add_argument("--method", choices=["standard", "devassist"], default="standard")

    args = parser.parse_args()
    if not args.token:
        sys.stderr.write("Provide --token or set BRIDGE_TOKEN in your environment.\n")
        sys.exit(2)

    base_url = f"http://127.0.0.1:{args.port}"
    if args.cmd == "status":
        do_request(base_url, "/v1/status", args.token)
    elif args.cmd == "events":
        stream_events(base_url, args.token)
    elif args.cmd == "send":
        body = {"watchPackage": args.watch_package, "data": args.payload}
        if args.fingerprint:
            body["watchFingerprint"] = args.fingerprint
        do_request(
            base_url,
            "/v1/p2p/send",
            args.token,
            method="POST",
            body=json.dumps(body).encode("utf-8"),
            content_type="application/json",
        )
    elif args.cmd == "ping":
        body = {"watchPackage": args.watch_package}
        do_request(
            base_url,
            "/v1/p2p/ping",
            args.token,
            method="POST",
            body=json.dumps(body).encode("utf-8"),
            content_type="application/json",
        )
    elif args.cmd == "install":
        with open(args.bin_path, "rb") as f:
            data = f.read()
        do_request(
            base_url,
            f"/v1/apps/install?method={args.method}",
            args.token,
            method="POST",
            body=data,
            content_type="application/octet-stream",
        )


if __name__ == "__main__":
    main()
