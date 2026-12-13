#!/usr/bin/env python3
"""Opt-in CPU comparison. Only `fetch` uses the network; only `android` uses adb.

From the repository root, prefix each command with nix develop -c python3 tools/evaluate-ai.py:
  fetch all                         # ~4.63 GB; or list individual model IDs
  verify all                        # length and SHA-256, no downloads
  build-android all                 # separate Release executables, not APKs
  android --serial SERIAL --quick all
  build-host hy base                # one build per engine, not per model
  host --quick hy base

The default cache is $XDG_CACHE_HOME/motd-ai-smoke (or ~/.cache/motd-ai-smoke).
Use --cache DIR to reuse manually provisioned files with their exact published names.
Fresh process per model, not cold filesystem cache: verification reads the files first.
Review the actual outputs; completion, literal checks and one speech clip do not score meaning.
"""

import argparse
import hashlib
import os
from pathlib import Path
import re
import subprocess
import tempfile
from typing import NamedTuple

ROOT = Path(__file__).resolve().parents[1]
LOCK = dict(line.split('=', 1) for line in (ROOT / 'third_party/ai/source.lock').read_text().splitlines())
CACHE = Path(os.environ.get('XDG_CACHE_HOME') or Path.home() / '.cache') / 'motd-ai-smoke'
JFK = ROOT / 'third_party/whisper.cpp/source/bindings/go/samples/jfk.wav'
JFK_SHA = '59dfb9a4acb36fe2a2affc14bacbee2920ff435cb13cc314a08c13f66ba7860e'


class Model(NamedTuple):
    engine: str
    repo: str
    revision: str
    filename: str
    size: int
    sha256: str
    license: str


# Published LFS object IDs: https://huggingface.co/api/models/{repo}/revision/{revision}?blobs=true
WHISPER = '5359861c739e955e79d9a303bcbc70fb988958b1'
MODELS = {
    'baseline': Model('text', LOCK['TEXT_MODEL_REPOSITORY'], LOCK['TEXT_MODEL_REVISION'],
                      LOCK['TEXT_MODEL_FILE'], int(LOCK['TEXT_MODEL_BYTES']),
                      LOCK['TEXT_MODEL_SHA256'], LOCK['TEXT_MODEL_LICENSE']),
    'q4_0': Model('text', 'unsloth/Qwen3.5-2B-GGUF', 'f6d5376be1edb4d416d56da11e5397a961aca8ae',
                  'Qwen3.5-2B-Q4_0.gguf', 1214873856,
                  'cd70221bebaee0503e0f6717e174250cd7825aa88438b3aabec9ad55731d9bb1', 'Apache-2.0'),
    '0.8b': Model('text', 'unsloth/Qwen3.5-0.8B-GGUF', '6ab461498e2023f6e3c1baea90a8f0fe38ab64d0',
                  'Qwen3.5-0.8B-Q4_K_M.gguf', 532517120,
                  'bd258782e35f7f458f8aced1adc053e6e92e89bc735ba3be89d38a06121dc517', 'Apache-2.0'),
    'hy': Model('text', 'tencent/Hy-MT3-1.8B-GGUF', '02969629feae5b30a9c084179517a5de188f8862',
                'Hy-MT3-1.8B-Q4_K_M.gguf', 1348432160,
                'bae6e591103654ff43ef0de7d1492f6e6df1f955505f6bb2cc52e86fc399a942', 'Apache-2.0'),
    'base': Model('whisper', 'ggerganov/whisper.cpp', WHISPER, 'ggml-base-q5_1.bin', 59707625,
                  '422f1ae452ade6f30a004d7e5c6a43195e4433bc370bf23fac9cc591f01a8898', 'MIT'),
    'small': Model('whisper', 'ggerganov/whisper.cpp', WHISPER, 'ggml-small-q5_1.bin', 190085487,
                   'ae85e4a935d7a567bd102fe55afc16bb595bdb618e11b2fc7591bc08120411bb', 'MIT'),
}


def verify(path, size, sha):
    if path.is_symlink() or not path.is_file() or path.stat().st_size != size:
        raise SystemExit(f'Expected a regular {size}-byte file: {path}')
    with path.open('rb') as stream:
        if hashlib.file_digest(stream, 'sha256').hexdigest() != sha:
            raise SystemExit(f'SHA-256 mismatch: {path}')


def provision(model, cache, fetch):
    path = cache / model.filename
    print(f'{model.repo}@{model.revision}/{model.filename} {model.license} {model.size} bytes', flush=True)
    if fetch and not path.exists():
        cache.mkdir(mode=0o700, parents=True, exist_ok=True)
        with tempfile.TemporaryDirectory(dir=cache) as directory:
            partial = Path(directory) / model.filename
            subprocess.run(['curl', '-q', '--fail', '--location', '--max-redirs', '5',
                            '--proto', '=https', '--proto-redir', '=https', '--max-filesize', str(model.size),
                            '--output', partial, f'https://huggingface.co/{model.repo}/resolve/{model.revision}/{model.filename}'],
                           check=True)
            verify(partial, model.size, model.sha256)
            partial.rename(path)
    else:
        verify(path, model.size, model.sha256)
    print(f'Verified {model.sha256}  {path}', flush=True)
    return path


def build_dir(engine, platform):
    return ROOT / f'ai-{engine}/build/eval-{platform}'


def build(engine, platform):
    sdk = Path(os.environ['ANDROID_HOME'])
    cmake = sdk / 'cmake' / LOCK['CMAKE_VERSION'] / 'bin/cmake'
    output = build_dir(engine, platform)
    args = [cmake, '-S', ROOT / f'ai-{engine}/src/main/cpp', '-B', output, '-G', 'Ninja',
            '-DMOTD_MODEL_EVAL=ON', '-DCMAKE_BUILD_TYPE=Release', '-DCMAKE_CXX_FLAGS_RELEASE=-O3 -DNDEBUG -g0',
            '-DCMAKE_C_FLAGS_RELEASE=-O3 -DNDEBUG -g0', '-DCMAKE_MAKE_PROGRAM=' + os.environ['CMAKE_MAKE_PROGRAM']]
    if platform == 'android':
        toolchain = sdk / 'ndk' / LOCK['ANDROID_NDK_VERSION'] / 'build/cmake/android.toolchain.cmake'
        args += [f'-DCMAKE_TOOLCHAIN_FILE={toolchain}', '-DANDROID_ABI=arm64-v8a',
                 '-DANDROID_PLATFORM=android-26', '-DANDROID_STL=c++_static']
    subprocess.run(args, check=True)
    subprocess.run([cmake, '--build', output, '--target', f'motd_{engine}_eval'], check=True)


def android(serial, executable, model, path, quick):
    adb = ['adb', '-s', serial]

    def shell(command):
        return subprocess.check_output([*adb, 'shell', '-T', command], text=True).strip()

    if 'arm64-v8a' not in shell('getprop ro.product.cpu.abilist').split(','):
        raise SystemExit('Expected an arm64-v8a device')
    directory = shell('mktemp -d /data/local/tmp/motd-eval.XXXXXXXX')
    if not re.fullmatch(r'/data/local/tmp/motd-eval\.[A-Za-z0-9]+', directory):
        raise SystemExit('Unexpected device temporary directory')
    try:
        inputs = {path: model.sha256}
        if model.engine == 'whisper':
            inputs[JFK] = JFK_SHA
        subprocess.run([*adb, 'push', '-Z', executable, *inputs, directory + '/'], check=True)
        command = f'cd {directory} && '
        for source, digest in inputs.items():
            if shell(command + f'sha256sum {source.name}').split()[0] != digest:
                raise SystemExit(f'Device SHA-256 mismatch: {source.name}')
        command += f'chmod 700 {executable.name} && ./{executable.name} {model.filename}'
        if model.engine == 'whisper':
            command += f' {JFK.name}'
        if quick:
            command += ' --quick'
        subprocess.run([*adb, 'shell', '-T', command], check=True)
    finally:
        subprocess.run([*adb, 'shell', '-T', f'rm -rf {directory}'], check=True)


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument('action', choices=['fetch', 'verify', 'build-host', 'build-android', 'host', 'android'])
    parser.add_argument('models', choices=['all', *MODELS], nargs='+')
    parser.add_argument('--cache', type=Path, default=CACHE)
    parser.add_argument('--serial', help='explicit adb target for android')
    parser.add_argument('--quick', action='store_true', help='run just the focused comparison cases')
    args = parser.parse_args()
    if args.action == 'android' and not args.serial:
        parser.error('android requires --serial SERIAL')
    if 'all' in args.models and len(args.models) > 1:
        parser.error('use all or list the individual models')
    models = list(MODELS.values()) if args.models == ['all'] else [MODELS[key] for key in args.models]
    if args.action.startswith('build-'):
        for engine in dict.fromkeys(model.engine for model in models):
            build(engine, args.action.removeprefix('build-'))
        return
    for model in models:
        path = provision(model, args.cache, args.action == 'fetch')
        if args.action in ('fetch', 'verify'):
            continue
        executable = build_dir(model.engine, args.action) / 'bin' / f'motd_{model.engine}_eval'
        if model.engine == 'whisper':
            verify(JFK, 352078, JFK_SHA)
        if args.action == 'android':
            android(args.serial, executable, model, path, args.quick)
        else:
            command = [executable, path]
            if model.engine == 'whisper':
                command.append(JFK)
            if args.quick:
                command.append('--quick')
            subprocess.run(command, check=True)


if __name__ == '__main__':
    main()
