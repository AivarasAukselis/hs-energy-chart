#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
# Copyright 2026 Aivaras Aukselis
"""Render the chart with made-up data into PNGs, without a kiosk or the Android SDK.

The chart code is compiled against a small android.graphics shim that draws with Java2D. Only the chart itself is
real: the header and legend around it approximate what the card's template draws on the device.
"""
import os
import subprocess
import sys
import tempfile
from pathlib import Path

root = Path(__file__).resolve().parents[1]
out = Path(sys.argv[1]) if len(sys.argv) > 1 else root / 'preview-out'
java_home = os.environ.get('JAVA_HOME')
def tool(name):
    return str(Path(java_home) / 'bin' / name) if java_home else name

chart = [root / 'src/energychart' / f for f in (
    'ChartModel.java', 'ChartOptions.java', 'ChartPainter.java', 'Colors.java', 'EnergySnapshot.java',
    'HaMessages.java', 'Json.java', 'Series.java', 'SourceKey.java')]
sources = [*sorted((root / 'tools/preview/shim').rglob('*.java')), *chart, root / 'tools/preview/src/energychart/Preview.java']
with tempfile.TemporaryDirectory(prefix='energy-chart-preview-') as classes:
    subprocess.run([tool('javac'), '-d', classes, *map(str, sources)], check=True)
    subprocess.run([tool('java'), '-Djava.awt.headless=true', '-cp', classes, 'energychart.Preview', str(out)], check=True)
