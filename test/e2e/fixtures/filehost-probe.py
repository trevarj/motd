#!/usr/bin/env python3
"""Prove Soju FILEHOST accepts and serves an empty audio upload."""

from __future__ import annotations

import argparse
import base64
import http.client
import socket
import ssl
import time
import urllib.parse
from contextlib import closing
from pathlib import Path


# IRC's 512-byte line (including CRLF), plus the optional IRCv3 tag section.
MAX_IRC_LINE_BYTES = 512 + 8191 + 2


def _filehost_token(params: str) -> str:
    # Ignore the recipient nick and the human-readable trailing parameter.
    for token in params.partition(" :")[0].split()[1:]:
        if token.startswith("soju.im/FILEHOST="):
            return token.split("=", 1)[1]
    return ""


def advertised_filehost(host: str, port: int, username: str, password: str, network: str) -> str:
    context = ssl.create_default_context()
    context.check_hostname = False
    context.verify_mode = ssl.CERT_NONE
    raw = socket.create_connection((host, port), timeout=10)
    sock = context.wrap_socket(raw, server_hostname=host)

    def send(line: str) -> None:
        sock.sendall((line + "\r\n").encode())

    pending = b""

    def wait_for(command: str, accept=lambda _: True) -> str:
        nonlocal pending
        deadline = time.monotonic() + 15
        while (remaining := deadline - time.monotonic()) > 0:
            raw, newline, rest = pending.partition(b"\n")
            if len(raw) >= MAX_IRC_LINE_BYTES:
                raise AssertionError("oversized IRC line during FILEHOST registration")
            if not newline:
                # Read via SSL, not select(): OpenSSL can already have decrypted bytes queued.
                sock.settimeout(remaining)
                try:
                    chunk = sock.recv(MAX_IRC_LINE_BYTES - len(pending))
                except TimeoutError:
                    break
                if not chunk:
                    raise AssertionError(f"Soju closed IRC while waiting for {command}")
                pending += chunk
                continue
            pending = rest
            line = raw.rstrip(b"\r").decode(errors="replace")
            for prefix in ("@", ":"):
                if line.startswith(prefix):
                    line = line.partition(" ")[2].lstrip(" ")
            actual, _, params = line.partition(" ")
            params = params.lstrip(" ")
            if actual == "PING":
                send("PONG " + params)
            if actual == command and accept(params):
                return params
        raise AssertionError(f"timed out waiting for {command} during FILEHOST registration")

    try:
        send("CAP LS 302")
        send("NICK motdfilehostprobe")
        send("USER motdfilehostprobe 0 * :motd FILEHOST probe")
        wait_for("CAP", lambda params: params.split()[1:2] == ["LS"])
        send("CAP REQ :sasl")
        wait_for("CAP", lambda params: params.split()[1:2] == ["ACK"])
        send("AUTHENTICATE PLAIN")
        wait_for("AUTHENTICATE", lambda params: params == "+")
        authcid = f"{username}/{network}"
        payload = base64.b64encode(f"\0{authcid}\0{password}".encode()).decode()
        send("AUTHENTICATE " + payload)
        wait_for("903")
        send("CAP END")
        return _filehost_token(wait_for("005", _filehost_token))
    finally:
        try:
            send("QUIT :FILEHOST probe complete")
        except OSError:
            pass
        sock.close()


def request(connection: http.client.HTTPSConnection, method: str, path: str, expected: int, **kwargs):
    connection.request(method, path, **kwargs)
    with connection.getresponse() as response:
        if response.status != expected:
            raise AssertionError(f"{method} returned HTTP {response.status}, expected {expected}")
        return response.headers, response.read(1)


def smoke(args: argparse.Namespace) -> None:
    fixture = args.file
    if not fixture.is_file() or fixture.stat().st_size != 0:
        raise AssertionError("fixture must be an existing zero-byte file")

    endpoint = advertised_filehost(args.irc_host, args.irc_port, args.username, args.password, args.network)
    parsed = urllib.parse.urlsplit(endpoint)
    if (
        parsed.scheme != "https"
        or parsed.hostname != (args.advertised_http_host or args.http_host)
        or parsed.port != args.http_port
        or parsed.username is not None
        or parsed.query
        or parsed.fragment
    ):
        raise AssertionError("advertised FILEHOST endpoint does not match the isolated stack")
    if parsed.path.rstrip("/") != "/uploads":
        raise AssertionError("advertised FILEHOST endpoint does not end in /uploads")

    context = ssl.create_default_context()
    context.check_hostname = False
    context.verify_mode = ssl.CERT_NONE
    # Connect directly to the host fixture even when soju advertises the emulator address.
    with closing(http.client.HTTPSConnection(args.http_host, args.http_port, timeout=15, context=context)) as connection:
        request(connection, "OPTIONS", parsed.path, 204)
        credentials = base64.b64encode(f"{args.username}/{args.network}:{args.password}".encode()).decode()
        headers, _ = request(
            connection,
            "POST",
            parsed.path,
            201,
            body=b"",
            headers={
                "Authorization": "Basic " + credentials,
                "Content-Type": "audio/ogg",
                "Content-Disposition": f'attachment; filename="{fixture.name}"',
            },
        )
        location = headers.get("Location")
        if not location:
            raise AssertionError("FILEHOST response omitted Location")
        uploaded = urllib.parse.urlsplit(urllib.parse.urljoin(endpoint, location))
        if (
            uploaded.scheme != parsed.scheme
            or uploaded.netloc != parsed.netloc
            or not uploaded.path.startswith("/uploads/")
        ):
            raise AssertionError("FILEHOST returned a Location outside the isolated uploads endpoint")
        path = uploaded.path + ("?" + uploaded.query if uploaded.query else "")
        head_headers, head_body = request(connection, "HEAD", path, 200)
        if head_body or head_headers.get("Content-Length") != "0":
            raise AssertionError("HEAD did not describe a zero-byte upload")
        get_headers, get_body = request(connection, "GET", path, 200)
        if get_body or get_headers.get_content_type() != "audio/ogg":
            raise AssertionError("GET did not return the empty audio/ogg upload")
    print("FILEHOST_EMPTY_AUDIO_OK")


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("--irc-host", default="127.0.0.1")
    parser.add_argument("--irc-port", type=int, default=6697)
    parser.add_argument("--http-host", default="127.0.0.1")
    parser.add_argument("--advertised-http-host", help="expected IRC-advertised host if different from --http-host")
    parser.add_argument("--http-port", type=int, default=6696)
    parser.add_argument("--username", default="motd")
    parser.add_argument("--password", default="motdtest")
    parser.add_argument("--network", default="libera")
    parser.add_argument("--file", required=True, type=Path)
    smoke(parser.parse_args())


if __name__ == "__main__":
    main()
