#!/usr/bin/env python3
"""Compare native translation engines on one explicit arm64 Android device.

Build the GGUF runner with evaluate-ai.py build-android baseline. Build the
compact runner in tools/translation-bench with LEANMT_SOURCE set to a recursive
checkout of https://github.com/FricoRico/Versta.Leanmt at
3d068999b6b0451244e0fcd4f22d6c45966ef5ed and the Android API-26 arm64-v8a
NDK toolchain (ANDROID_STL=c++_static); build target motd_leanmt_eval.

  evaluate-translation.py fetch --packs DIR
  evaluate-translation.py run --serial SERIAL --packs DIR --leanmt EXECUTABLE \
      baseline hy leanmt > measurements.jsonl
  evaluate-translation.py summarize measurements.jsonl

Cold = model load + first inference in a new process, NOT cold OS page cache.
Warm = subsequent inference in the same process, without a translation cache.
RSS is process high-water mark including touched model pages. p95 is nearest
rank; with few repetitions it is the observed maximum, not a population bound.
'complete' means GGUF end-of-generation, not translation quality. Leanmt
reports 'returned' because its API does not expose a decode-cap indicator.
Use engine leanmt-split for a sentence-segmented control on this synthetic corpus.
"""

import argparse
from collections import defaultdict
from importlib.util import module_from_spec, spec_from_file_location
import json
from math import ceil
from pathlib import Path
import re
import shlex
import signal
from statistics import median
import subprocess
import sys
import tempfile

HERE = Path(__file__).resolve().parent
FIXTURES = HERE / 'translation-bench'
CORPUS = json.loads((FIXTURES / 'corpus.json').read_text())
PACKS = json.loads((FIXTURES / 'firefox-packs.json').read_text())
CDN = 'https://firefox-settings-attachments.cdn.mozilla.net/main-workspace/translations-models/'
TARGET = {'es': 'Spanish', 'en': 'English'}
spec = spec_from_file_location('evaluate_ai', HERE / 'evaluate-ai.py')
ai = module_from_spec(spec)
spec.loader.exec_module(ai)


def compact_files(packs, pair, fetch=False):
    assets = {}
    for filename, size, digest, attachment in PACKS[pair]['assets']:
        folder = packs / pair
        path = folder / filename
        if fetch and not path.exists():
            folder.mkdir(mode=0o700, parents=True, exist_ok=True)
            with tempfile.TemporaryDirectory(dir=folder) as temp:
                partial = Path(temp) / filename
                subprocess.run(['curl', '-q', '--fail', '--location', '--max-redirs', '5',
                                '--proto', '=https', '--proto-redir', '=https', '--max-filesize', str(size),
                                '--output', partial, CDN + attachment], check=True)
                ai.verify(partial, size, digest)
                partial.rename(path)
        else:
            ai.verify(path, size, digest)
        assets[path] = digest
    return assets


def parse_samples(lines, warm_count):
    timing = re.compile(r'(load|first_inference|warm_inference)_ms=(\d+\.\d+) process_peak_rss_kib=(\d+)')
    stages = []
    texts = []
    for line in lines.splitlines():
        match = timing.fullmatch(line)
        if match:
            stage, ms, rss = match.groups()
            stages.append((stage, float(ms), int(rss)))
        elif line.startswith('translation '):
            _, status, hex_text = line.split(' ', 2)
            texts.append((status, bytes.fromhex(hex_text).decode('utf-8')))
    if ([stage for stage, _, _ in stages] != ['load', 'first_inference', *(['warm_inference'] * warm_count)]
            or len(texts) != warm_count + 1):
        raise ValueError(f'Incomplete benchmark output: {lines}')
    _, load_ms, load_rss = stages[0]
    for (stage, ms, rss), (status, text) in zip(stages[1:], texts, strict=True):
        cold = stage == 'first_inference'
        yield dict(phase='cold' if cold else 'warm', elapsed_ms=round(ms + load_ms, 2) if cold else ms,
                   inference_ms=ms, peak_rss_kib=rss, load_ms=load_ms if cold else None,
                   load_peak_rss_kib=load_rss if cold else None, status=status, translation=text)


def terminate(signum, _frame):
    # Let the run's finally remove staged files when a supervisor sends SIGTERM.
    raise SystemExit(128 + signum)


def run(args):
    adb = ['adb', '-s', args.serial]
    pairs = dict.fromkeys(case.rsplit('-', 1)[0] for case in args.cases)
    executables = {}
    assets = {}
    inference_args = {}
    compact = {'leanmt', 'leanmt-split'}.intersection(args.engines)
    if compact:
        for pair in pairs:
            pack = compact_files(args.packs, pair)
            assets.update(pack)
            for variant in compact:
                inference_args[variant, pair] = [path.name for path in pack]
    for variant in args.engines:
        if variant in compact:
            executables[variant] = args.leanmt
        else:
            model = ai.MODELS[variant]
            path = args.cache / model.filename
            ai.verify(path, model.size, model.sha256)
            assets[path] = model.sha256
            executables[variant] = ai.build_dir('text', 'android') / 'bin/motd_text_eval'
            for pair in pairs:
                inference_args[variant, pair] = [path.name, '--translation-bench', TARGET[pair[-2:]]]
    for executable in set(executables.values()):
        if not executable.is_file():
            raise SystemExit(f'Benchmark executable not found: {executable}')

    def shell(command):
        return subprocess.check_output([*adb, 'shell', '-T', command], text=True, timeout=300)

    if 'arm64-v8a' not in shell('getprop ro.product.cpu.abilist').strip().split(','):
        raise SystemExit('Expected an arm64-v8a phone')
    directory = shell('mktemp -d /data/local/tmp/motd-translation.XXXXXXXX').strip()
    if not re.fullmatch(r'/data/local/tmp/motd-translation\.[A-Za-z0-9]+', directory):
        raise SystemExit('Unexpected device temporary directory')
    try:
        with tempfile.TemporaryDirectory() as temp:
            fixtures = []
            for case in args.cases:
                path = Path(temp) / f'{case}.txt'
                path.write_text(CORPUS[case], encoding='utf-8')
                fixtures.append(path)
            subprocess.run([*adb, 'push', '-Z', *dict.fromkeys(executables.values()), *assets, *fixtures,
                            directory + '/'], check=True, stdout=sys.stderr)
        def execute(tokens):
            return shell(f'cd {directory} && {shlex.join(tokens)}')

        for asset, digest in assets.items():
            if execute(['sha256sum', asset.name]).split()[0] != digest:
                raise SystemExit(f'Device SHA-256 mismatch: {asset.name}')
        execute(['chmod', '700', *dict.fromkeys(path.name for path in executables.values())])
        for trial in range(1, args.cold + 1):
            for case in args.cases:
                pair = case.rsplit('-', 1)[0]
                # Reverse order on alternate rounds to distribute drift between engines.
                engines = args.engines if trial % 2 else args.engines[::-1]
                for variant in engines:
                    control = ['--sentence-control'] if variant == 'leanmt-split' else []
                    result = execute(['./' + executables[variant].name, *inference_args[variant, pair],
                                      f'{case}.txt', str(args.warm), *control])
                    for sample in parse_samples(result, args.warm):
                        print(json.dumps(dict(engine=variant, case=case, trial=trial,
                                              words=len(CORPUS[case].split()), **sample), ensure_ascii=False), flush=True)
    finally:
        shell(f'rm -rf {directory}')


def literals(text):
    # Atomic URLs, nicknames, USD amounts and standalone decimal numbers.
    # This measures exact preservation, not whether the surrounding assertion is correct.
    pattern = r'https://[^\s]+|@\w+|\b[0-9]+ USD\b|\b[0-9]+\b'
    return {match.rstrip('.,') for match in re.findall(pattern, text)}


def summarize(files):
    groups = defaultdict(list)
    for file in files:
        with file.open(encoding='utf-8') as stream:
            for line in stream:
                row = json.loads(line)
                groups[row['engine'], row['case'], row['phase']].append(row)
    print('engine\tcase\tphase\tn\tp50_ms\tp95_ms\tmax_rss_mib\tstatus_counts\tliteral_misses')
    for (engine, case, phase), rows in sorted(groups.items()):
        values = sorted(row['elapsed_ms'] for row in rows)
        statuses = dict.fromkeys((row['status'] for row in rows), 0)
        for row in rows:
            statuses[row['status']] += 1
        status_counts = ','.join(f'{key}={value}' for key, value in sorted(statuses.items()))
        expected = literals(CORPUS[case])
        misses = sum(bool(expected - literals(row['translation'])) for row in rows)
        print(f'{engine}\t{case}\t{phase}\t{len(rows)}\t{median(values):.2f}\t'
              f'{values[ceil(.95 * len(values)) - 1]:.2f}\t'
              f'{max(row["peak_rss_kib"] for row in rows) / 1024:.1f}\t{status_counts}\t{misses}')


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    sub = parser.add_subparsers(dest='action', required=True)
    fetch = sub.add_parser('fetch')
    fetch.add_argument('--packs', type=Path, required=True)
    bench = sub.add_parser('run')
    bench.add_argument('engines', nargs='+', choices=['baseline', 'hy', '0.8b', 'leanmt', 'leanmt-split'])
    bench.add_argument('--serial', required=True)
    bench.add_argument('--packs', type=Path)
    bench.add_argument('--leanmt', type=Path)
    bench.add_argument('--cache', type=Path, default=ai.CACHE)
    bench.add_argument('--cases', nargs='+', choices=CORPUS, default=list(CORPUS))
    bench.add_argument('--cold', type=int, default=3)
    bench.add_argument('--warm', type=int, default=2)
    stats = sub.add_parser('summarize')
    stats.add_argument('files', nargs='+', type=Path)
    args = parser.parse_args()
    if args.action == 'fetch':
        for pair in PACKS:
            compact_files(args.packs, pair, fetch=True)
    elif args.action == 'run':
        if not 1 <= args.cold <= 100 or not 1 <= args.warm <= 100:
            bench.error('repetitions must be between 1 and 100')
        if len(set(args.engines)) != len(args.engines) or len(set(args.cases)) != len(args.cases):
            bench.error('list each engine and case at most once')
        if {'leanmt', 'leanmt-split'}.intersection(args.engines) and (args.leanmt is None or args.packs is None):
            bench.error('compact benchmarks require --leanmt EXECUTABLE and --packs DIR')
        signal.signal(signal.SIGTERM, terminate)
        run(args)
    else:
        summarize(args.files)


if __name__ == '__main__':
    main()
