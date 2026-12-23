#!/usr/bin/env python3
"""Run a disposable, loopback-only Studio regression server from an existing Paper test cache."""
import argparse
import json
from zipfile import ZipFile
import os
from pathlib import Path
import shutil
import socket
import subprocess as sp
import tempfile
import time

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[1]


def port(kind):
    with socket.socket(socket.AF_INET, kind) as sock:
        sock.bind(('127.0.0.1', 0))
        return sock.getsockname()[1]


def prepare(sb, args, udp):
    source = args.cache
    if 'eula=true' not in (source / 'eula.txt').read_text().splitlines():
        raise ValueError('Use a Paper test cache with an accepted EULA')
    plugins = sb / 'plugins'
    data = plugins / 'LongNoseMonkey'
    data.mkdir(parents=True)
    (sb / 'cache').mkdir()
    for name in ['paper.jar', 'cache/mojang_26.3.jar', 'eula.txt']:
        shutil.copyfile(source / name, sb / name)
    shutil.copytree(source / 'libraries', sb / 'libraries')
    shutil.copyfile(args.jar, plugins / 'LongNoseMonkey.jar')
    (sb / 'server.properties').write_text(f'''server-ip=127.0.0.1
server-port={port(socket.SOCK_STREAM)}
online-mode=false
white-list=false
enforce-secure-profile=false
pause-when-empty-seconds=-1
level-type=minecraft:flat
generator-settings={{"layers":[{{"block":"minecraft:stone","height":1}}],"biome":"minecraft:plains"}}
gamemode=creative
view-distance=4
simulation-distance=4
''')
    (sb / 'spigot.yml').write_text('world-settings:\n  default:\n    entity-activation-range:\n      animals: 0\n')
    (data / 'config.yml').write_text('resource-pack: {enabled: false}\nnatural-spawning: {enabled: false}\n')
    sp.run(['node_modules/.bin/tsx', '-e', '''
        import { bundle } from './src/export';
        import { unzipSync } from 'fflate';
        import { writeFileSync } from 'node:fs';
        import data from '../shared/test/hop-only.json';
        import frostbun from '../shared/test/frostbun.json';
        import { sample } from './src/model';
        const climber = { ...sample(1), id: 'climber', breed: 'sweet_berries', temperament: 'Passive',
          engine: { behavior: { treeSeeking: 'danger', carryOffspring: true, wander: false } } };
        const hopper = { ...data.creatures[0], tame: 'cookie' };
        const creatures = [hopper, ...frostbun.creatures, climber];
        for (const [key, bytes] of Object.entries(unzipSync(bundle('Paper', creatures))))
          writeFileSync(process.argv[1] + '/' + key, bytes);
    ''', data], cwd=ROOT / 'studio', check=True)
    if args.geyser:
        shutil.copyfile(source / 'plugins/Geyser-Spigot.jar', plugins / 'Geyser-Spigot.jar')
        (plugins / 'Geyser-Spigot').mkdir()
        (plugins / 'Geyser-Spigot/config.yml').write_text(f'''config-version: 12
bedrock:
  address: 127.0.0.1
  port: {udp}
  transport: both
  webrtc-port: {port(socket.SOCK_DGRAM)}
  clone-remote-port: false
java:
  auth-type: offline
gameplay:
  enable-custom-content: true
advanced:
  bedrock:
    validate-bedrock-login: false
''')
    classes = sb / 'probe'
    classes.mkdir()
    (classes / 'plugin.yml').write_text("name: StudioProbe\nmain: probe.StudioProbe\nversion: '1'\napi-version: '1.21'\ndepend: [LongNoseMonkey]\n")
    libs = [p for p in (sb / 'libraries').rglob('*.jar') if 'paper-api' not in p.name or '26.3.build.277' in p.name]
    sp.run(['javac', '-proc:none', '-cp', os.pathsep.join(map(str, libs)), '-d', classes, HERE / 'StudioProbe.java'], check=True)
    sp.run(['jar', 'cf', plugins / 'probe.jar', '-C', classes, '.'], check=True)


def run(sb, args):
    udp = port(socket.SOCK_DGRAM)
    prepare(sb, args, udp)
    log = sb / 'server.log'
    clients = None
    with log.open('w') as output:
        process = sp.Popen(['java', '-Xmx1200M', '-Dstudio.sandbox=true',
                            f'-Dstudio.viewers={2 if args.geyser else 0}', '-jar', 'paper.jar', '--nogui'],
                           cwd=sb, stdin=sp.PIPE, stdout=output, stderr=sp.STDOUT, text=True)
        try:
            for _ in range(480):
                text = log.read_text(errors='replace')
                if args.geyser and clients is None and '[Geyser-Spigot] Done (' in text and 'PROBE_READY' in text:
                    with ZipFile(sb / 'plugins/LongNoseMonkey/studio-geyser.zip') as pack:
                        pack_id = json.loads(pack.read('manifest.json'))['header']['uuid']
                    clients = sp.Popen(['node', HERE / 'studio-viewers.cjs', str(udp), pack_id], cwd=sb)
                if 'PROBE_PASS' in text or 'PROBE_FAIL' in text or process.poll() is not None:
                    break
                if clients and clients.poll() not in (None, 0):
                    print('Bedrock client exit:', clients.returncode)
                    break
                time.sleep(.25)
            for line in text.splitlines():
                if any(word in line for word in ['METRICS', 'INTERACTION_', 'PROBE_', 'Running Java', 'Geyser bridge', 'ERROR', '[Geyser-Spigot]', 'Registered Bedrock', 'StudioOne', 'StudioTwo', 'Paper version', 'Caused by:']):
                    print(line[:320])
            if 'PROBE_PASS' not in text or 'Could not pass event' in text:
                raise RuntimeError('Paper regression failed or timed out')
            if args.geyser and (clients is None or clients.wait(timeout=25)):
                raise RuntimeError('Bedrock viewer checks failed')
        finally:
            if clients and clients.poll() is None:
                clients.kill()
                clients.wait()
            if process.poll() is None:
                try:
                    process.communicate('stop\n', timeout=30)
                except sp.TimeoutExpired:
                    process.kill()
                    process.wait()


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('cache', type=Path)
    parser.add_argument('jar', type=Path)
    parser.add_argument('--geyser', action='store_true')
    with tempfile.TemporaryDirectory(prefix='studio-paper-') as folder:
        run(Path(folder), parser.parse_args())
