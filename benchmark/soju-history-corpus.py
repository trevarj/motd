#!/usr/bin/env python3
"""Isolated native Ergo → Soju history fixture; run under nix develop .#e2e-stack.

`up` seeds anchors in a new fixture. Commit the anchors in the app, then stop
the app before `burst`. Run `verify` before reconnecting the app.
"""

import argparse
import base64
from contextlib import contextmanager
from dataclasses import dataclass
from datetime import datetime, timedelta, timezone
import json
import os
from pathlib import Path
import select
import shutil
import signal
import socket
import ssl
import subprocess
import sys
import time


HOST = "127.0.0.1"
USER = "historybench"
PASSWORD = "historybench-local"
UPSTREAM_PASSWORD = "historybench-upstream-local"
NETWORK = "history"
SENDER = "historyfeed"
CASES = {(12, 40), (14, 120)}
TIMEOUT = 15
TEXTS = (
    "Yep, I can reproduce that here too.",
    "I left the original log in the thread above.",
    "The second run passed after I cleared the cache. I’ll try it again with the old config so we can tell whether it was the update or just stale state.",
    "Thanks! Looking now.",
    "I pushed a small fix; can someone take another look?",
    "For anyone catching up later: the queue is healthy now, the workers are draining the backlog, and the dashboard still shows the old rate because its graph is averaged over five minutes. No action needed unless the lag starts climbing again.",
)


def require(condition, detail):
    if not condition:
        raise ValueError(detail)


def channel(number):
    return f"#history-{number:02d}"


def body(number, index):
    text = TEXTS[(number + index) % len(TEXTS)] if index else "Checking in before the next round of updates."
    return f"[motd-history c{number:02d} m{index:04d}] {text}"


def stamp(instant):
    return instant.isoformat(timespec="milliseconds").replace("+00:00", "Z")


def history_time(value):
    parsed = datetime.fromisoformat(value)
    require(stamp(parsed) == value, f"expected UTC millisecond server-time, got {value!r}")
    return parsed


@dataclass
class Line:
    tags: dict
    prefix: str
    command: str
    params: list

    @classmethod
    def parse(cls, raw):
        tags = {}
        prefix = ""
        if raw.startswith("@"):
            head, raw = raw[1:].split(" ", 1)
            tags = dict((item.split("=", 1) + [""])[:2] for item in head.split(";"))
        if raw.startswith(":"):
            prefix, raw = raw[1:].split(" ", 1)
        head, sep, trailing = raw.partition(" :")
        command, *params = head.split()
        return cls(tags, prefix, command, params + ([trailing] if sep else []))


def write_line(sock, text):
    sock.sendall((text + "\r\n").encode())


class IRC:
    def __init__(self, sock):
        self.sock = sock
        self.pending = b""

    def send(self, line):
        write_line(self.sock, line)

    def read(self, deadline):
        while b"\n" not in self.pending:
            remaining = deadline - time.monotonic()
            if remaining <= 0:
                raise TimeoutError("IRC response deadline")
            self.sock.settimeout(remaining)
            chunk = self.sock.recv(16384)
            if not chunk:
                raise OSError("IRC peer closed the connection")
            self.pending += chunk
        data, _, self.pending = self.pending.partition(b"\n")
        line = Line.parse(data.rstrip(b"\r").decode())
        if line.command == "PING":
            self.send(f"PONG :{line.params[-1]}")
        return line

    def expect(self, predicate, description):
        deadline = time.monotonic() + TIMEOUT
        try:
            while True:
                line = self.read(deadline)
                if predicate(line):
                    return line
                require(line.command != "ERROR" and line.command not in {"433", "904", "905", "906", "907"},
                        f"{description}: {line.command} {line.params}")
        except TimeoutError as error:
            raise TimeoutError(f"IRC deadline waiting for {description}") from error

    def command(self, command):
        return self.expect(lambda line: line.command == command, command)

    def register(self, nick, caps=(), auth=None):
        if caps:
            self.send("CAP LS 302")
            offered = set()
            more = True
            while more:
                line = self.expect(lambda line: line.command == "CAP" and line.params[1] == "LS", "CAP LS")
                offered.update(cap.split("=", 1)[0] for cap in line.params[-1].split())
                more = len(line.params) == 4 and line.params[2] == "*"
            require(set(caps) <= offered, f"missing capabilities: {set(caps) - offered}")
            self.send(f"CAP REQ :{' '.join(caps)}")
            self.send(f"NICK {nick}")
            self.send(f"USER {nick} 0 * :MOTD history fixture")
            reply = self.expect(lambda line: line.command == "CAP" and line.params[1] in {"ACK", "NAK"}, "CAP ACK")
            require(reply.params[1] == "ACK" and set(caps) <= set(reply.params[-1].split()), str(reply))
            if auth:
                self.send("AUTHENTICATE PLAIN")
                require(self.command("AUTHENTICATE").params == ["+"], "SASL PLAIN challenge")
                self.send("AUTHENTICATE " + base64.b64encode(f"\0{auth[0]}\0{auth[1]}".encode()).decode())
                self.command("903")
            self.send("CAP END")
        else:
            self.send(f"NICK {nick}")
            self.send(f"USER {nick} 0 * :MOTD history fixture")
        self.command("001")

    def batch(self, request, kind, target=None):
        self.send(f"CHATHISTORY {request}")
        batch_id = None
        deadline = time.monotonic() + TIMEOUT
        while True:
            line = self.read(deadline)
            require(not (line.command == "FAIL" and line.params[0] == "CHATHISTORY"),
                    f"{request}: {' '.join(line.params)}")
            if line.command == "BATCH":
                head, *rest = line.params
                if batch_id is None and head.startswith("+") and rest and rest[0] == kind:
                    require(target is None or rest[1:] == [target], f"{request}: wrong batch target {rest}")
                    batch_id = head[1:]
                elif batch_id is not None and head == f"-{batch_id}":
                    return
            elif batch_id is not None and line.tags.get("batch") == batch_id:
                yield line


class Fixture:
    def __init__(self, state):
        self.state = state.resolve()
        self.meta = self.state / "corpus.json"

    def load(self):
        context = json.loads(self.meta.read_text())
        self.channels = context["channels"]
        self.messages = context["messages"]
        self.spacing = context["spacing_ms"] / 1000
        self.ergo = context["ergo_port"]
        self.soju = context["soju_port"]
        self.https_port = context.get("https_port")
        self.filehost_port = context.get("filehost_port")

    @property
    def channel_numbers(self):
        return range(1, self.channels + 1)

    @property
    def control(self):
        return str(self.state / "feed.sock")

    def report(self):
        print(f"Soju: ircs://{HOST}:{self.soju} / {USER}/{NETWORK}; local password: {PASSWORD}")
        print(f"Ergo: irc://{HOST}:{self.ergo}; TLS cert: {self.state / 'cert.pem'}")
        print(f"State: {self.state}")

    def run(self, *args, **kwargs):
        return subprocess.run(args, cwd=self.state, check=True, **kwargs)

    def ctl(self, *args, **kwargs):
        return self.run("sojuctl", "-config", "soju.conf", *args, **kwargs)

    def start(self, name, *args):
        with (self.state / f"{name}.log").open("x") as log:
            process = subprocess.Popen(args, cwd=self.state, start_new_session=True,
                                       stdin=subprocess.DEVNULL, stdout=log, stderr=subprocess.STDOUT)
        (self.state / f"{name}.pid").write_text(str(process.pid))

    def stop(self):
        for name in ("feed", "soju", "ergo"):
            file = self.state / f"{name}.pid"
            if not file.exists():
                continue
            pid = int(file.read_text())
            try:
                fd = os.pidfd_open(pid)
            except ProcessLookupError:
                continue
            try:
                try:
                    cwd = Path(f"/proc/{pid}/cwd").readlink()
                except FileNotFoundError:
                    continue
                if cwd == self.state:
                    try:
                        signal.pidfd_send_signal(fd, signal.SIGTERM)
                    except ProcessLookupError:
                        continue
                    require(select.select([fd], [], [], TIMEOUT)[0], f"{name} did not terminate (pid {pid})")
            finally:
                os.close(fd)

    @contextmanager
    def probe(self):
        context = ssl.create_default_context(cafile=str(self.state / "cert.pem"))
        with socket.create_connection((HOST, self.soju), timeout=TIMEOUT) as raw:
            with context.wrap_socket(raw, server_hostname=HOST) as tls:
                irc = IRC(tls)
                irc.register(USER, ("sasl", "batch", "draft/chathistory", "server-time", "message-tags"),
                             (f"{USER}/{NETWORK}", PASSWORD))
                yield irc

    def feed(self, request):
        with socket.socket(socket.AF_UNIX) as control:
            control.settimeout(TIMEOUT)
            control.connect(self.control)
            write_line(control, request)
            control.settimeout(TIMEOUT + self.channels * self.messages * (self.spacing + 0.02))
            with control.makefile("r") as reply:
                response = reply.readline().strip()
            require(response == "ok", f"feed {request} failed: {response}; see {self.state / 'feed.log'}")

    def serve(self):
        with socket.create_connection((HOST, self.ergo), timeout=TIMEOUT) as upstream, socket.socket(socket.AF_UNIX) as listener:
            upstream.setsockopt(socket.IPPROTO_TCP, socket.TCP_NODELAY, 1)
            irc = IRC(upstream)
            irc.register(SENDER, ("echo-message", "message-tags", "server-time"))
            for number in self.channel_numbers:
                name = channel(number)
                irc.send(f"JOIN {name}")
                irc.expect(lambda line: line.command == "366" and line.params[1] == name, f"feed JOIN {name}")
            irc.send(f"WHOIS {USER}")
            account = irc.expect(lambda line: line.command in {"330", "318"}, "upstream account identity")
            require(account.command == "330" and account.params[1:3] == [USER, USER],
                    f"Soju upstream is not logged in as {USER}: {account}")
            listener.bind(self.control)
            listener.listen(1)
            previous = previous_echo = None
            while True:
                if b"\n" in irc.pending:
                    irc.read(time.monotonic() + TIMEOUT)
                    continue
                readable, _, _ = select.select([listener, upstream], [], [])
                if upstream in readable:
                    irc.read(time.monotonic() + TIMEOUT)
                if listener not in readable:
                    continue
                conn, _ = listener.accept()
                with conn:
                    conn.settimeout(TIMEOUT)
                    with conn.makefile("r") as command:
                        request = command.readline().strip()
                    if not request:
                        continue  # socket readiness check
                    channels = self.channel_numbers
                    if request == "anchors":
                        indices = range(1)
                    elif request == "burst":
                        require(previous_echo is not None, "no anchor was sent")
                        time.sleep(max(0, previous_echo + 1.1 - time.monotonic()))
                        indices = range(1, self.messages + 1)
                    elif request in {"live 9001", "live 9002"}:
                        indices = (int(request.split()[1]),)
                        channels = (1,)
                    else:
                        raise ValueError(f"invalid feed command {request!r}")
                    for index in indices:
                        for number in channels:
                            name, text = channel(number), body(number, index)
                            if previous_echo is not None:
                                time.sleep(max(0, previous_echo + self.spacing - time.monotonic()))
                            irc.send(f"PRIVMSG {name} :{text}")
                            echo = irc.expect(lambda line: line.command == "PRIVMSG" and line.params == [name, text],
                                              f"Ergo echo {name} index={index}")
                            previous_echo = time.monotonic()
                            instant = history_time(echo.tags["time"])
                            require(previous is None or instant - previous >= timedelta(milliseconds=2),
                                    f"Ergo timestamps too close: {previous} then {instant}")
                            previous = instant
                    irc.send("PING :corpus-barrier")
                    irc.command("PONG")
                    write_line(conn, "ok")

    def configs(self):
        (self.state / "ergo.yaml").write_text(f"""network:
    name: MOTD-History
server:
    name: ergo.local
    listeners:
        '127.0.0.1:{self.ergo}':
    sts: {{ enabled: false }}
    lookup-hostnames: false
    ip-cloaking: {{ enabled: false }}
    ip-limits: {{ count: false, throttle: false }}
    max-sendq: 96k
    compatibility: {{ force-trailing: true, send-unprefixed-sasl: true }}
accounts:
    authentication-enabled: true
    registration:
        enabled: true
        bcrypt-cost: 4
        email-verification: {{ enabled: false }}
    nick-reservation: {{ enabled: false }}
channels:
    default-modes: +nt
    max-channels-per-client: 100
fakelag: {{ enabled: false }}
history: {{ enabled: false }}
datastore: {{ path: ergo.db, autoupgrade: true }}
languages: {{ enabled: false }}
limits:
    nicklen: 32
    identlen: 20
    channellen: 64
    awaylen: 390
    kicklen: 390
    topiclen: 390
    monitor-entries: 100
    whowas-entries: 100
    chan-list-modes: 60
    registration-messages: 1024
logging:
    - {{ method: stderr, type: '* -userinput -useroutput', level: info }}
""")
        (self.state / "soju.conf").write_text(f"""hostname localhost
db sqlite3 soju.db
message-store db
listen ircs://127.0.0.1:{self.soju}
listen unix+admin://{self.state}/admin.sock
tls cert.pem key.pem
""")
        if self.https_port:
            (self.state / "uploads").mkdir()
            with (self.state / "soju.conf").open("a") as config:
                config.write(f"file-upload fs {self.state}/uploads\n"
                             f"listen https://{HOST}:{self.https_port}\n"
                             f"http-ingress https://{HOST}:{self.filehost_port}\n")
        self.run("openssl", "req", "-x509", "-newkey", "rsa:2048", "-nodes", "-keyout", "key.pem",
                 "-out", "cert.pem", "-days", "3650", "-subj", "/CN=localhost", "-addext",
                 "subjectAltName=DNS:localhost,IP:127.0.0.1", stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)

    def up(self, args):
        require((args.channels, args.messages) in CASES, "Choose 12×40 or 14×120")
        require(self.state.parent.is_dir() and len(str(self.state / "admin.sock").encode()) < 108
                and not any(char.isspace() for char in str(self.state)), "use a short new state path without spaces")
        require((args.https_port is None) == (args.filehost_port is None), "provide both FILEHOST ports or neither")
        ports = [args.ergo_port, args.soju_port]
        if args.https_port:
            ports.extend((args.https_port, args.filehost_port))
        require(len(set(ports)) == len(ports), "the fixture listeners require separate ports")
        for port in ports:
            with socket.socket() as test:
                test.bind((HOST, port))
        self.state.mkdir(mode=0o700)
        self.meta.write_text(json.dumps({key: vars(args)[key] for key in
                                        ("channels", "messages", "spacing_ms", "ergo_port", "soju_port",
                                         "https_port", "filehost_port")}))
        self.load()
        try:
            self.configs()
            self.run("ergo", "initdb", "--conf", "ergo.yaml")
            self.start("ergo", "ergo", "run", "--conf", "ergo.yaml")
            wait_for(lambda: listener_ready((HOST, self.ergo)), "Ergo listener")
            with socket.create_connection((HOST, self.ergo), timeout=TIMEOUT) as sock:
                irc = IRC(sock)
                irc.register(USER)
                irc.send(f"NICKSERV REGISTER {UPSTREAM_PASSWORD} *")
                irc.expect(lambda line: line.command == "NOTICE" and line.prefix.startswith("NickServ!")
                           and line.params == [USER, f"You're now logged in as {USER}"], "upstream account registration")
                irc.send("QUIT :account ready")
            self.start("soju", "soju", "-config", "soju.conf")
            wait_for(lambda: listener_ready(str(self.state / "admin.sock")), "Soju admin socket")
            self.ctl("user", "create", "-username", USER, "-password", PASSWORD, "-realname", "MOTD history benchmark")
            net = ["user", "run", USER, "network", "create", "-addr", f"irc+insecure://{HOST}:{self.ergo}",
                   "-name", NETWORK, "-nick", USER, "-username", USER,
                   "-connect-command", f"PRIVMSG NickServ :IDENTIFY {USER} {UPSTREAM_PASSWORD}"]
            for number in self.channel_numbers:
                net.extend(("-connect-command", f"JOIN {channel(number)}"))
            self.ctl(*net)
            wait_for(lambda: "[connected]" in self.ctl("user", "run", USER, "network", "status",
                                                      capture_output=True, text=True).stdout, "Soju upstream")
            self.start("feed", sys.executable, str(Path(__file__).resolve()), "_serve", str(self.state))
            wait_for(lambda: listener_ready(self.control), "upstream feed socket")
            with self.probe() as irc:
                for number in self.channel_numbers:
                    verify_members(irc, channel(number))
            self.feed("anchors")
            self.report()
            self.verify(last=0, page_size=50)
        except (OSError, ValueError, subprocess.SubprocessError):
            self.stop()
            print(f"Fixture startup failed; see logs at {self.state}", file=sys.stderr)
            raise
        print("Anchor corpus ready. Commit anchors in the app and stop it before running burst.")

    def burst(self):
        require((self.state / "anchors.json").is_file(), "anchors must be verified before sending the burst")
        with (self.state / "burst.started").open("x"):
            pass
        self.feed("burst")
        (self.state / "burst.done").touch(exist_ok=False)
        print(f"Sent {self.channels * self.messages} new rows; run verify before reconnecting the app.")

    def verify(self, last, page_size):
        all_times = set()
        all_ids = set()
        newest = {}
        proof = {}
        anchors = []
        first_burst = []
        original = json.loads((self.state / "anchors.json").read_text())["channels"] if last else None
        requests = 0
        with self.probe() as irc:
            # Sender echo alone isn't a Soju barrier. Read the expected final row
            # from the real Soju DB before asserting exact counts for every room.
            final_channel = channel(self.channels)
            wait_for(lambda: any(line.params == [final_channel, body(self.channels, last)]
                                 for line in list(irc.batch(f"LATEST {final_channel} * 1", "chathistory", final_channel))),
                     "last row retained by Soju")
            for number in self.channel_numbers:
                name = channel(number)
                verify_members(irc, name)
                retained = proof[name] = []
                site = f"LATEST {name} * {page_size}"
                index = last
                newer = None
                while True:
                    requests += 1
                    rows = [line for line in irc.batch(site, "chathistory", name) if line.command == "PRIVMSG"]
                    if not rows:
                        break
                    for line in reversed(rows):
                        require(index >= 0 and line.params == [name, body(number, index)]
                                and line.prefix.split("!", 1)[0] == SENDER,
                                f"{name}: wrong row at ordinal {index}: {line}")
                        instant = history_time(line.tags["time"])
                        msgid = line.tags["msgid"]
                        require(msgid and msgid not in all_ids, f"{name}: empty or duplicate msgid {msgid}")
                        require(instant not in all_times and (newer is None or newer - instant >= timedelta(milliseconds=2)),
                                f"{name}: duplicate or unordered timestamp {instant}")
                        all_ids.add(msgid)
                        all_times.add(instant)
                        retained.append({"ordinal": index, "timestamp": line.tags["time"], "msgid": msgid})
                        if index == last:
                            newest[name] = instant
                        if index == 0:
                            anchors.append(instant)
                        elif index == 1:
                            first_burst.append(instant)
                        index -= 1
                        newer = instant
                    # Soju's SQLite message store uses timestamp references.
                    site = f"BEFORE {name} timestamp={stamp(newer)} {page_size}"
                require(index == -1, f"{name}: missing ordinals 0..{index}")
                retained.reverse()
                if original is not None:
                    require(retained[0] == original[name][0], f"{name}: original anchor msgid or timestamp changed")
            minimum = max(anchors) if last else datetime(1970, 1, 1, tzinfo=timezone.utc)
            if last:
                require(min(first_burst) - minimum > timedelta(seconds=1),
                        "burst began within one second of the last anchor")
            upper = stamp(datetime.now(timezone.utc) + timedelta(seconds=1))
            targets = {}
            for line in irc.batch(f"TARGETS timestamp={upper} timestamp={stamp(minimum)} 100", "draft/chathistory-targets"):
                command, name, instant = line.params
                require(line.command == "CHATHISTORY" and command == "TARGETS" and name not in targets,
                        f"unexpected or duplicate TARGETS row {line}")
                targets[name] = history_time(instant)
            require({name: instant for name, instant in targets.items() if name.startswith("#")} == newest,
                    f"TARGETS mismatch: actual={targets}, expected channels={newest}")
        artifact = self.state / ("burst.json" if last else "anchors.json")
        temporary = artifact.with_suffix(".tmp")
        temporary.write_text(json.dumps({"channels": proof}, indent=2) + "\n")
        temporary.replace(artifact)
        print(f"Verified {self.channels} joined, active channels × {last + 1} primary rows "
              f"({self.channels} anchors + {self.channels * last} burst); {len(all_ids)} unique msgids, {requests} pages")
        print(f"UTC range: {stamp(min(all_times))}..{stamp(max(all_times))}; latest anchor: {stamp(max(anchors))}")
        if last:
            print(f"TARGETS lower bound: {stamp(minimum)} (latest anchor)")
        print(f"Wire proof: {artifact}")


def verify_members(irc, name):
    irc.send(f"NAMES {name}")
    names = set()

    def finished(line):
        if line.command == "353" and line.params[2] == name:
            names.update(nick.lstrip("~&@%+") for nick in line.params[3].split())
        return line.command == "366" and line.params[1] == name

    irc.expect(finished, f"NAMES {name}")
    require({USER, SENDER} <= names, f"{name}: upstream account and feed not joined ({names})")


def listener_ready(address):
    family = socket.AF_UNIX if isinstance(address, str) else socket.AF_INET
    with socket.socket(family) as sock:
        sock.settimeout(0.2)
        try:
            sock.connect(address)
        except (ConnectionRefusedError, FileNotFoundError):
            return False
        return True


def wait_for(predicate, description):
    deadline = time.monotonic() + TIMEOUT
    while not predicate():
        if time.monotonic() >= deadline:
            raise TimeoutError(f"waiting for {description}")
        time.sleep(0.05)


def bounded(minimum, maximum):
    def parse(value):
        number = int(value)
        if not minimum <= number <= maximum:
            raise argparse.ArgumentTypeError(f"expected {minimum}..{maximum}")
        return number
    return parse


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    sub = parser.add_subparsers(dest="action", required=True)
    up = sub.add_parser("up", help="create a new state directory and seed one anchor per channel")
    up.add_argument("--channels", type=int, default=14)
    up.add_argument("--messages", type=int, default=120, help="new rows per channel; excludes anchor")
    up.add_argument("--spacing-ms", type=bounded(2, 1000), default=3)
    up.add_argument("--ergo-port", type=bounded(1024, 65535), default=19667)
    up.add_argument("--soju-port", type=bounded(1024, 65535), default=19697)
    up.add_argument("--https-port", type=bounded(1024, 65535))
    up.add_argument("--filehost-port", type=bounded(1024, 65535))
    live = sub.add_parser("live", help="send a connected control to the first channel")
    verify = sub.add_parser("verify", help="check all rows of the current phase via real Soju CHATHISTORY")
    verify.add_argument("--page-size", type=bounded(1, 100), default=50)
    for child in (up, sub.add_parser("burst", help="send the fixed burst once the app is stopped"),
                  verify, sub.add_parser("down", help="stop and remove the owned fixture"), sub.add_parser("_serve"), live):
        child.add_argument("state", type=Path)
    live.add_argument("ordinal", type=int, choices=(9001, 9002))
    args = parser.parse_args()
    fixture = Fixture(args.state)
    if args.action == "up":
        fixture.up(args)
        return
    fixture.load()
    if args.action == "verify":
        started = (fixture.state / "burst.started").exists()
        done = (fixture.state / "burst.done").exists()
        require(not started or done, "burst did not finish; provision a new fixture")
        fixture.verify(fixture.messages if done else 0, args.page_size)
    elif args.action == "burst":
        fixture.burst()
    elif args.action == "live":
        fixture.feed(f"live {args.ordinal}")
    elif args.action == "down":
        fixture.stop()
        shutil.rmtree(fixture.state)
    else:
        fixture.serve()


if __name__ == "__main__":
    try:
        main()
    except (OSError, ValueError, subprocess.SubprocessError) as error:
        raise SystemExit(f"history fixture: {error}") from error
