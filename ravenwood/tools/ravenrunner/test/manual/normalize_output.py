#!/usr/bin/env python3
# Copyright (C) 2026 The Android Open Source Project
#
# Licensed under the Apache License, Version 2.0 (the "License");
# you may not use this file except in compliance with the License.
# You may obtain a copy of the License at
#
#      http://www.apache.org/licenses/LICENSE-2.0
#
# Unless required by applicable law or agreed to in writing, software
# distributed under the License is distributed on an "AS IS" BASIS,
# WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
# See the License for the specific language governing permissions and
# limitations under the License.

import sys
import re
import os

# Helper to normalize paths and elapsed times, and sort unstable sections
# while preserving and sanitizing stacktrace blocks.

ANDROID_BUILD_TOP = os.environ.get("ANDROID_BUILD_TOP", "")

def clean_line(line):
    # 1. Normalize dynamic log directory paths
    line = re.sub(r'(?:/tmp|\S+/ravenwood-temp)/ravenrunner/logs/\d{4}-\d{2}-\d{2}-\d{2}-\d{2}-\d{2}-[a-f0-9]{8}', '[LOG_DIR]', line)
    # 2. Normalize elapsed times [0s], [1s] etc. to [ELAPSED]
    line = re.sub(r'\[\d+s\]', '[ELAPSED]', line)
    # 3. Normalize stat file marker timestamps
    line = re.sub(r'x\d{8}-\d{6}x', '[STAT_MARKER]', line)
    # 4. Normalize generated stats byte count
    line = re.sub(r'(\(\d+ lines, )\d+( bytes\))', r'\1[BYTES]\2', line)
    # 5. Normalize mock script path in Running: collect-stat-files
    line = re.sub(r'Running: .*/mock_stats_collector_[a-zA-Z0-9_]+', 'Running: [ANDROID_BUILD_TOP]/frameworks/base/ravenwood/scripts/collect-stat-files', line)
    # 6. Normalize absolute workspace paths
    if ANDROID_BUILD_TOP:
        line = line.replace(ANDROID_BUILD_TOP, '[ANDROID_BUILD_TOP]')
    return line

def sanitize_failure_block(block):
    sanitized = [block[0]] # Keep the FAILED line
    if len(block) > 1:
        sanitized.append(block[1]) # Keep STACKTRACE:

    # The rest are exception message and frames
    for line in block[2:]:
        # Filter out unstable JVM and JUnit frames
        if re.search(r'^\s*at (java\.base|org\.junit|jdk\.internal|android\.platform\.test\.ravenwood\.RavenwoodAwareTestRunner)', line):
            continue
        # Normalize line numbers in remaining frames to avoid churn
        line = re.sub(r'(\.java):\d+', r'\1:0', line)
        sanitized.append(line)
    return sanitized

def main():
    in_unstable = False
    unstable_blocks = []
    current_block = []

    # Allow optional ANSI color codes in block starts
    color_re = r'(?:\x1b\[[0-9;]*m)?'
    block_start_re = re.compile(
        r'^('
        r'Module start: .*|'
        r'Finding tests in .*|'
        r'\d+ tests found in .*|'
        r'[^#]+PASSED.*: \d+.*|'
        r'[^:]+:[^#]+#[^ ]+ ' + color_re + r'(STARTED|PASSED|SKIPPED|FAILED).*|'
        r'[^:]+:[^#]+ ' + color_re + r'CRASH!!.*'
        r')$'
    )

    # Read from file if provided, else stdin
    input_stream = sys.stdin
    if len(sys.argv) > 1:
        input_stream = open(sys.argv[1], 'r')

    try:
        for line in input_stream:
            line = line.rstrip('\r\n')

            if line == "#RAVENRUNNER-UNSTABLE-START":
                in_unstable = True
                print(line)
                unstable_blocks = []
                current_block = []
                continue

            if line == "#RAVENRUNNER-UNSTABLE-END":
                in_unstable = False
                if current_block:
                    unstable_blocks.append(current_block)

                # Sort blocks by their first line
                unstable_blocks.sort(key=lambda b: b[0] if b else "")

                for block in unstable_blocks:
                    if block and "FAILED" in block[0]:
                        block = sanitize_failure_block(block)
                    for bline in block:
                        print(clean_line(bline))

                print(line)
                continue

            if in_unstable:
                if block_start_re.match(line):
                    if current_block:
                        unstable_blocks.append(current_block)
                    current_block = [line]
                else:
                    # It's a continuation line (stacktrace or log path)
                    if current_block:
                        current_block.append(line)
                    else:
                        current_block = [line]
            else:
                # Also sanitize failure blocks outside unstable region if any (e.g. summary at the end)
                # Actually, the summary at the end doesn't have stacktraces, so no need.
                print(clean_line(line))
    finally:
        if input_stream is not sys.stdin:
            input_stream.close()

if __name__ == '__main__':
    main()
