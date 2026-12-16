"""Local-only capture for optional network measurements in run-history-startup.py."""

import asyncio
import hashlib
import http.client
import http.server
import re
import ssl
import threading
import time
from concurrent.futures import Future
from contextlib import ExitStack, closing, contextmanager
from urllib.parse import urlsplit

HOST = "127.0.0.1"
PAYLOAD = b"motd upload\n" * 341 + b"test"
PAYLOAD_DIGEST = hashlib.sha256(PAYLOAD).hexdigest()
LINE = re.compile(rb"(?:@[^ ]+ )?(?::[^ ]+ )?(PING|PONG|MARKREAD|READ|CHATHISTORY)(?: +([^ \r\n]+))?(?: +([^\r\n]+))?")


def require(condition, detail):
    if not condition:
        raise ValueError(detail)


def contexts(state):
    cert = str(state / "cert.pem")
    server = ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
    server.load_cert_chain(cert, str(state / "key.pem"))
    return server, ssl.create_default_context(cafile=cert)


class Captures:
    def __init__(self):
        self.irc = []
        self.http = []
        self.options_delay = 0

    def record_irc(self, socket, direction, command, target=None, marker=None):
        self.irc.append(dict(t=time.monotonic(), socket=socket, direction=direction, command=command, target=target, marker=marker))

    def scan(self, socket, direction, rows):
        for row in rows:
            match = LINE.fullmatch(row.rstrip(b"\r"))
            if not match:
                continue
            command, target, param = (value.decode("ascii", errors="replace") if value else "" for value in match.groups())
            if command in ("MARKREAD", "READ"):
                valid = re.fullmatch(r"(?:#history-\d\d|benchmarker\d+)", target)
                if valid:
                    self.record_irc(socket, direction, command, target, bool(param and param.lstrip(":") != "*"))
            elif command in ("PING", "PONG"):
                ping_data = (param or target).lstrip(":")
                kind = "lag" if ping_data.startswith("motd-lag-") else "watchdog" if ping_data.startswith("motd-") else "other"
                self.record_irc(socket, direction, command, kind)
            elif command == "CHATHISTORY" and direction == "out":
                self.record_irc(socket, direction, command, target)

    def markers(self, start, channels, synthetic):
        rows = [r for r in self.irc if r["t"] >= start and r["command"] in ("MARKREAD", "READ")]
        expected = {f"#history-{i:02}" for i in range(1, channels + 1)} | {f"benchmarker{i}" for i in range(synthetic)}
        writes = [r for r in rows if r["direction"] == "out"]
        reads = [r for r in rows if r["direction"] == "in"]
        require({r["target"] for r in writes} == expected and {r["target"] for r in reads} == expected,
                "Marker trace did not cover all expected requests and replies")
        require(len(writes) == len(expected), "Marker trace sent duplicate requests")
        require(all(r["marker"] == (not r["target"].startswith("benchmarker") or int(r["target"][11:]) % 2 == 0) for r in writes),
                "Wrong marker GET/SET mix")
        replies = set()
        for row in reads:
            replies.add(row["target"])
            if replies == expected:
                return dict(requests=len(writes), targets=len(replies), wireMs=(row["t"] - writes[0]["t"]) * 1000,
                            firstReplyMs=(reads[0]["t"] - writes[0]["t"]) * 1000)
        raise AssertionError("No complete marker response window")

    def lag(self, start, resume, end):
        rows = [r for r in self.irc if start <= r["t"] < end]
        active = {r["socket"] for r in self.irc if r["command"] == "connect" and r["t"] < start}
        active.difference_update(r["socket"] for r in self.irc if r["command"] == "disconnect" and r["t"] < start)
        require(len(active) == 2, "Expected two persistent sockets before backgrounding")
        require(not any(r["command"] in ("connect", "disconnect") for r in rows), "An IRC socket reconnected during the background/resume sample")
        probes = [r for r in rows if r["direction"] == "out" and r["command"] == "PING"]
        result = {phase: {kind: sum(lo <= r["t"] < hi and r["target"] == kind for r in probes) for kind in ("lag", "watchdog", "other")}
                  for phase, lo, hi in (("background", start, resume), ("resumed", resume, end))}
        result["sockets"] = len(active)
        result["backgroundSeconds"] = resume - start
        result["resumedSeconds"] = end - resume
        result["socketIds"] = sorted(active)
        require(result["resumed"]["lag"] >= len(active), "No lag samples after resuming")
        return result


@contextmanager
def irc_relay(tls, client_tls, backend, capture):
    port, stop = Future(), Future()

    async def serve():
        next_socket = 0

        async def handler(client_read, client_write):
            nonlocal next_socket
            next_socket += 1
            socket = next_socket
            server_write = None

            async def forward(reader, writer, direction):
                tail = b""
                while data := await reader.read(16384):
                    rows = (tail + data).split(b"\n")
                    tail = rows.pop()
                    require(len(tail) < 65536, "Unexpected fixture IRC line size")
                    capture.scan(socket, direction, rows)
                    writer.write(data)
                    await writer.drain()

            capture.record_irc(socket, "local", "connect")
            try:
                server_read, server_write = await asyncio.open_connection(HOST, backend, ssl=client_tls)
                tasks = [asyncio.create_task(forward(client_read, server_write, "out")),
                         asyncio.create_task(forward(server_read, client_write, "in"))]
                done, pending = await asyncio.wait(tasks, return_when=asyncio.FIRST_COMPLETED)
                for task in pending:
                    task.cancel()
                await asyncio.gather(*pending, return_exceptions=True)
                for task in done:
                    task.result()
            except OSError:
                pass
            finally:
                capture.record_irc(socket, "local", "disconnect")
                client_write.close()
                if server_write is not None:
                    server_write.close()

        try:
            async with await asyncio.start_server(handler, HOST, 0, ssl=tls) as listener:
                port.set_result(listener.sockets[0].getsockname()[1])
                await asyncio.wrap_future(stop)
        except BaseException as error:
            if not port.done():
                port.set_exception(error)
            raise

    thread = threading.Thread(target=lambda: asyncio.run(serve()), daemon=True)
    thread.start()
    try:
        yield port.result(timeout=5)
    finally:
        stop.set_result(None)
        thread.join(timeout=5)
        require(not thread.is_alive(), "IRC capture relay did not stop")


@contextmanager
def filehost_relay(tls, client_tls, backend, port, capture):
    class Handler(http.server.BaseHTTPRequestHandler):
        def log_message(self, *_):
            pass

        def forward(self):
            if not re.fullmatch(r"/uploads(?:/[a-zA-Z0-9._~/%-]+)?", self.path):
                self.send_error(404)
                return
            length = int(self.headers.get("Content-Length", 0))
            require(0 <= length <= 8192, "Unexpected fixture upload size")
            body = self.rfile.read(length) if length else None
            forwarded = {name: self.headers[name] for name in ("Authorization", "Content-Type", "Content-Disposition") if name in self.headers}
            if self.command == "OPTIONS" and capture.options_delay:
                time.sleep(capture.options_delay)
            with closing(http.client.HTTPSConnection(HOST, backend, timeout=10, context=client_tls)) as conn:
                conn.request(self.command, self.path, body, forwarded)
                response = conn.getresponse()
                content = response.read(8193)
                require(len(content) <= 8192, "Unexpected fixture FILEHOST response size")
                if self.command in ("OPTIONS", "POST"):
                    capture.http.append(dict(method=self.command, status=response.status,
                                             sha256=hashlib.sha256(body).hexdigest() if body is not None else None))
                self.send_response(response.status)
                for name in ("Content-Type", "Location", "Accept-Post"):
                    for value in response.headers.get_all(name, []):
                        self.send_header(name, value)
                self.send_header("Content-Length", str(len(content)))
                self.end_headers()
                if content:
                    self.wfile.write(content)

        do_OPTIONS = do_POST = do_GET = forward

    with http.server.ThreadingHTTPServer((HOST, port), Handler) as server:
        server.socket = tls.wrap_socket(server.socket, server_side=True)
        thread = threading.Thread(target=server.serve_forever, daemon=True)
        thread.start()
        try:
            yield
        finally:
            server.shutdown()
            thread.join(timeout=5)


@contextmanager
def open_relays(state, irc_backend, https_backend, https_port):
    tls, client_tls = contexts(state)
    capture = Captures()
    with ExitStack() as stack:
        irc_port = stack.enter_context(irc_relay(tls, client_tls, irc_backend, capture))
        stack.enter_context(filehost_relay(tls, client_tls, https_backend, https_port, capture))
        yield irc_port, capture


def check_uploads(state, http_port, proof, requests):
    samples = proof["samples"]
    posts = [r for r in requests if r["method"] == "POST"]
    options = [r for r in requests if r["method"] == "OPTIONS"]
    require(len(posts) == len(samples) == 6 and len(options) in (0, len(posts)), "Unexpected number of FILEHOST requests")
    require(all(r["status"] == 201 and r["sha256"] == PAYLOAD_DIGEST for r in posts), "Incorrect FILEHOST POST status or payload")
    client_tls = ssl.create_default_context(cafile=str(state / "cert.pem"))
    for sample in samples:
        url = urlsplit(sample["url"])
        require((url.scheme, url.hostname, url.port) == ("https", HOST, http_port), "FILEHOST receipt pointed outside the fixture")
        with closing(http.client.HTTPSConnection(HOST, http_port, timeout=10, context=client_tls)) as conn:
            conn.request("GET", url.path)
            response = conn.getresponse()
            require(response.status == 200 and response.read(8193) == PAYLOAD, "FILEHOST retrieval did not match uploaded payload")
    return dict(posts=len(posts), options=len(options), bodyBytes=len(PAYLOAD),
                samplesMs=[r["elapsedNs"] / 1e6 for r in samples if not r["warmup"]])
