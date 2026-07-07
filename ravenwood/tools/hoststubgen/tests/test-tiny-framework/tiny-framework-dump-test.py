#!/usr/bin/python3
# Copyright (C) 2023 The Android Open Source Project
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

# Wrapper to run the tiny-framework dump test against 'golden-output'.

import sys
import tiny_framework_dump_test

if __name__ == "__main__":
    args = sys.argv
    if len(args) > 1 and args[1] == "run-diff":
        if tiny_framework_dump_test.run_diff(args[2], args[3]):
            sys.exit(0)
        else:
            sys.exit(1)
    else:
        tiny_framework_dump_test.main('golden-output')
