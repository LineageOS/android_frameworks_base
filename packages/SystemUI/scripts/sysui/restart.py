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

import subprocess

def initialize_cmd(subparsers):
    restart_parser = subparsers.add_parser(
        "restart",
        help="Restart SysUI via adb",
    )

    restart_parser.set_defaults(func=_restart_cmd)

def _restart_cmd(args):
    return restart_sysui()

def restart_sysui():
    return subprocess.run("adb shell am crash com.android.systemui", shell=True)
