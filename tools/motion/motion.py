"""Run with `nix develop .#motion-authoring -c python3 tools/motion/motion.py`."""

import argparse
import asyncio
import base64
import fcntl
import hashlib
import json
import os
from pathlib import Path
import shutil
import subprocess
import sys
import tempfile
from typing import Literal

from mcp import types
from mcp.server.lowlevel import Server
from mcp.server.stdio import stdio_server
from pydantic import BaseModel, ConfigDict, Field

from studies import STUDIES

SOURCE = Path(__file__).resolve().parent
ROOT = SOURCE.parents[1] / "build" / "motion-studies"


class StudyRequest(BaseModel):
    model_config = ConfigDict(extra="forbid", strict=True, allow_inf_nan=False)
    shot: Literal["discard", "lock", "reaction"]
    variant: Literal["proof", "poses"] = "proof"

    @property
    def directory(self):
        return ROOT / f"{self.shot}-{self.variant}"


class Render(StudyRequest):
    """Render a Blender study at 60 fps. Proof includes video; poses renders five stills. Lift, curl and seed direct the ink tear."""

    seed: int = Field(default=31, ge=0, le=65535)
    lift: float = Field(default=1, ge=.5, le=1.1)
    curl: float = Field(default=1, ge=0, le=1.1)


class Inspect(StudyRequest):
    """Read a rendered PNG. Frame -1 is pre-roll; final frames are discard 41, lock 12, reaction 23."""

    frame: int = Field(ge=-1, le=max(study.poses[-1] for study in STUDIES.values()))


def checked_file(path):
    if path.resolve() != path or not path.is_file() or path.stat().st_size > 32 << 20:
        raise ValueError(f"Expected a regular study file: {path.name}")
    return path


def sandbox(output, request, *, asset=False):
    if os.getuid() == 0:
        raise PermissionError("Run motion authoring as a non-root user")
    fonts = os.environ["MOTD_MOTION_FONT_DIR"]
    paths = [sys.executable, shutil.which("blender"), shutil.which("ffmpeg"), fonts]
    if not all(path and path.startswith("/nix/store/") for path in paths):
        raise RuntimeError("Run inside nix develop .#motion-authoring")
    closure = subprocess.check_output(["nix-store", "-qR", *paths], text=True, timeout=15)
    cmd = ["bwrap", "--unshare-user", "--unshare-all", "--disable-userns", "--cap-drop", "ALL",
           "--new-session", "--die-with-parent", "--clearenv", "--proc", "/proc", "--dev", "/dev",
           "--size", str(256 << 20), "--tmpfs", "/tmp", "--setenv", "HOME", "/tmp",
           "--setenv", "PATH", os.pathsep.join(str(Path(p).parent) for p in paths[:3]),
           "--setenv", "FONTS", fonts, "--setenv", "OMP_NUM_THREADS", "4"]
    for path in closure.splitlines():
        cmd.extend(["--ro-bind", path, path])
    for name in ("proof.py", "scene.py", "studies.py", "export.py"):
        cmd.extend(["--ro-bind", checked_file(SOURCE / name), f"/studio/{name}"])
    if request is None:
        for shot in STUDIES:
            clip = Render(shot=shot).directory / "study.mp4"
            cmd.extend(["--ro-bind", checked_file(clip), f"/clips/{shot}.mp4"])
    job = json.dumps(dict(request.model_dump(), asset=asset)) if request else "reel"
    cmd.extend(["--bind", output, "/out", "--chdir", "/out", "--", sys.executable,
                "-Bs", "/studio/proof.py", job])
    try:
        subprocess.run(cmd, check=True, timeout=300, stdin=subprocess.DEVNULL, stdout=sys.stderr)
    except (subprocess.CalledProcessError, subprocess.TimeoutExpired) as error:
        raise RuntimeError("Sandboxed motion job failed; see worker stderr") from error


def export():
    folder = ROOT / "export"
    if folder.resolve() != folder:
        raise PermissionError("Symlink at motion output root")
    folder.mkdir(parents=True, exist_ok=True)
    metadata = {}
    for shot, *names in (("discard", "ink_shear.motion", "discard_bin.webp"), ("lock", "positive_lock.webp"), ("reaction", "ceramic_reaction.webp")):
        request = Render(shot=shot)
        with tempfile.TemporaryDirectory(dir=ROOT) as temp:
            sandbox(temp, request, asset=True)
            for name in names:
                source = checked_file(Path(temp) / name)
                with source.open("rb") as stream:
                    metadata[name] = dict(fps=60, duration_ms=STUDIES[shot].duration_ms,
                                          bytes=source.stat().st_size, sha256=hashlib.file_digest(stream, "sha256").hexdigest())
                source.replace(folder / name)
    return metadata


def publish(request):
    if request:
        study = STUDIES[request.shot]
        frames = list(study.frames(request.variant))
        files = [f"frame-{frame}.png" for frame in frames] + ["strip.png"]
        if request.variant == "proof":
            files.append("study.mp4")
        metadata = dict(request.model_dump(), frames=frames, fps=60, duration_ms=study.duration_ms)
        folder = request.directory
    else:
        folder, files, metadata = ROOT, ["reel.mp4"], {}
    with tempfile.TemporaryDirectory(dir=ROOT) as temp:
        sandbox(temp, request)
        folder.mkdir(exist_ok=True)
        if folder.is_symlink():
            raise PermissionError("Symlink at study destination")
        for name in files:
            source = checked_file(Path(temp) / name)
            if name in ("study.mp4", "strip.png", "reel.mp4"):
                with source.open("rb") as stream:
                    metadata[name] = dict(path=str((folder / name).relative_to(SOURCE.parents[1])),
                                          bytes=source.stat().st_size,
                                          sha256=hashlib.file_digest(stream, "sha256").hexdigest())
            source.replace(folder / name)
    return metadata


def run(request):
    if ROOT.resolve() != ROOT:
        raise PermissionError("Symlink at motion output root")
    ROOT.mkdir(parents=True, exist_ok=True)
    fd = os.open(ROOT, os.O_RDONLY | os.O_DIRECTORY | os.O_NOFOLLOW)
    try:
        fcntl.flock(fd, fcntl.LOCK_EX | fcntl.LOCK_NB)
        if isinstance(request, Inspect):
            if request.frame not in STUDIES[request.shot].frames(request.variant):
                raise ValueError("Frame outside this study's rendered range")
            name = f"frame-{request.frame}.png"
            data = request.model_dump()
        else:
            data = publish(request)
            name = "strip.png"
        image = checked_file(request.directory / name).read_bytes() if request else None
        return data, image
    finally:
        os.close(fd)


server = Server("motd-motion")
TOOLS = {"render_study": Render, "inspect_frame": Inspect}


@server.list_tools()
async def tools():
    return [types.Tool(name=name, description=model.__doc__, inputSchema=model.model_json_schema())
            for name, model in TOOLS.items()]


@server.call_tool()
async def invoke(name, arguments):
    request = TOOLS[name].model_validate(arguments)
    data, image = await asyncio.to_thread(run, request)
    return types.CallToolResult(structuredContent=data, content=[
        types.TextContent(type="text", text=json.dumps(data)),
        types.ImageContent(type="image", mimeType="image/png", data=base64.b64encode(image).decode()),
    ])


async def serve():
    async with stdio_server() as streams:
        await server.run(*streams, server.create_initialization_options())


if __name__ == "__main__":
    if len(sys.argv) == 1:
        asyncio.run(serve())
    else:
        parser = argparse.ArgumentParser(description="MOTD Blender motion studies (no arguments: stdio MCP)")
        commands = parser.add_subparsers(dest="command", required=True)
        render = commands.add_parser("render")
        render.add_argument("shot", choices=STUDIES)
        render.add_argument("--variant", choices=("poses", "proof"), default="proof")
        render.add_argument("--seed", type=int, default=31)
        render.add_argument("--lift", type=float, default=1)
        render.add_argument("--curl", type=float, default=1)
        commands.add_parser("reel", help="Join the three proof clips in order")
        commands.add_parser("export", help="Bake app resources under build/motion-studies/export")
        args = vars(parser.parse_args())
        command = args.pop("command")
        if command == "export":
            result = export()
        else:
            result, _ = run(Render(**args) if command == "render" else None)
        print(json.dumps(result, indent=2))
