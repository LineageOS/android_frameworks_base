#!/bin/bash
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

. "$(dirname "$0")/../common.sh"

test_start "m ravenwood should populate the runtime directory."

do_clean_testcases
run rm -f $ANDROID_BUILD_TOP/out/host/linux-x86/bin/ravenizer

run m ravenwood

run ls -l $RUNTIME

ensure_runtime_files

# Ravenizer should exist too
# (Update the path if soong ever changes the directory.)
run test -x $ANDROID_BUILD_TOP/out/host/linux-x86/bin/ravenizer