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

from . import create
from . import lint

def initialize_cmd(subparsers):
    pod_parser = subparsers.add_parser(
        "pod",
        help="SysUI Pod specific commands to create and alter pods",
    )


    pod_parser.set_defaults(func=lambda args: pod(pod_parser, args))

    pod_subparser = pod_parser.add_subparsers()

    create.initialize_cmd(pod_subparser)
    lint.initialize_cmd(pod_subparser)

def pod(parser, args, logger):
    parser.print_help()
