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
import os
import sys

import plugin
import pod
import restart
import shell_cmd_statusbar

DEFAULT_PATH = "frameworks/base/packages/SystemUI"
if __name__ == "__main__":
    parser = argparse.ArgumentParser(
        description="""Commands for working with SystemUI

This includes commands for working with Pods, Plugins, as well as the ability to restart SystemUI.
""",
    )

    parser.add_argument(
        "-p", "--path",
        action="append",
        help=f"""Directory in which to work. Can be specified multiple times.
        
Defaults to `{DEFAULT_PATH}`.
"""
    )

    subparsers = parser.add_subparsers(help="Commands")

    pod.initialize_cmd(subparsers)
    plugin.initialize_cmd(subparsers)
    restart.initialize_cmd(subparsers)
    shell_cmd_statusbar.initialize_cmd(subparsers)

    args = parser.parse_args()

    if not 'func' in vars(args):
        parser.print_help()
        sys.exit()

    if args.path is None:
        args.path = [DEFAULT_PATH]

    # make paths absolute relative to the build top
    build_top = os.environ["ANDROID_BUILD_TOP"] + os.path.sep
    args.path = [p if os.path.isabs(p) else build_top + p for p in args.path]

    os.chdir(build_top)

    args.func(args)
