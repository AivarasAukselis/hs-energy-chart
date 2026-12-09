#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
# Copyright 2026 Aivaras Aukselis
# Based on tools/test.py from Kiosk Satellite Plugins (https://github.com/jxlarrea/kiosk-satellite-plugins),
# Apache-2.0. Changed: runs this plugin's tests and manifest checks instead of Hello World's, and checks that
# minAppVersion covers the card's features.
"""Test the plugin against the SDK without a device."""
import json
import os
import sys
from pathlib import Path
import subprocess
import tempfile

sys.path.insert(0, str(Path(__file__).resolve().parent))
from android_sdk import android_platform
from community_plugins import validate_manifest

root = Path(__file__).resolve().parents[1]
java_home = os.environ.get('JAVA_HOME')
def tool(name):
    return str(Path(java_home) / 'bin' / name) if java_home else name

# The manifest passes the same checks Community Plugins runs, and its card template is valid JSON.
manifest = json.loads((root / 'kiosk-satellite-plugin.json').read_text())
validate_manifest(manifest)
# Card features Kiosk Satellite 2026.12.10 added must not reach an older kiosk: minAppVersion has to say so.
NEWER_FEATURES = ['"let"', '=>', '"popup"', '"confirmation"', 'slice(', 'player.']
def release(v):
    return tuple(int(x) for x in v.split('.'))
for card in manifest['dashboard']['cards']:
    template = (root / 'assets' / card['template']).read_text()
    json.loads(template)
    newer = [f for f in NEWER_FEATURES if f in template]
    if card.get('size', {}).get('rows') == 'auto':
        newer.append('rows: auto')
    if any(s.get('type') == 'list' for s in card.get('settings', [])):
        newer.append('list setting')
    if newer and release(manifest['minAppVersion']) < (2026, 12, 10):
        raise SystemExit(f'{card["key"]}: {newer} need minAppVersion 2026.12.10 or later')

# The SDK's overlay classes use Android views. The tests never draw, so the platform's stub classes are enough.
sdk_root = Path(os.environ.get('ANDROID_HOME', os.environ.get('ANDROID_SDK_ROOT', str(Path.home() / 'android-sdk'))))
try:
    platform = str(android_platform(sdk_root))
except ValueError as error:
    raise SystemExit(str(error)) from error
sources = [*sorted((root / 'sdk/src').rglob('*.java')), *sorted((root / 'src').rglob('*.java')), *sorted((root / 'tests').rglob('*.java'))]
with tempfile.TemporaryDirectory(prefix='energy-chart-test-') as directory:
    subprocess.run([tool('javac'), '--release', '8', '-cp', platform, '-d', directory, *map(str, sources)], check=True)
    subprocess.run([tool('java'), '-ea', '-cp', os.pathsep.join([directory, platform]), 'energychart.EnergyChartTest'], check=True, cwd=root)

subprocess.run([sys.executable, str(root / 'tools/test_android_sdk.py')], check=True)
subprocess.run([sys.executable, str(root / 'tools/test_plugin_manifest.py')], check=True)
subprocess.run([sys.executable, str(root / 'tools/test_plugin_assets.py')], check=True)
