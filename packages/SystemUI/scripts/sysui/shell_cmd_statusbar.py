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

import argparse
import subprocess
import sys

def initialize_cmd(subparsers):
    cmd_parser = subparsers.add_parser(
        "cmd",
        help="Wrapper around adb shell cmd statusbar",
    )

    cmd_parser.add_argument(
        "cmd_args",
        nargs=argparse.REMAINDER,
        help="Arguments passed to adb shell cmd statusbar"
    )

    cmd_parser.set_defaults(func=_cmd_cmd)

def _cmd_cmd(args, logger):
    full_cmd = ["adb", "shell", "cmd", "statusbar"] + args.cmd_args
    logger.info(f"Running: {' '.join(full_cmd)}")
    try:
        return subprocess.run(full_cmd)
    except FileNotFoundError:
        logger.error("Error: 'adb' command not found. Please make sure adb is in your PATH.", file=sys.stderr)
        sys.exit(127)
