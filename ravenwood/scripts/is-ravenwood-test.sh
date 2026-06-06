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

# Script to check if a soong module is an 'android_ravenwood_test'.
#
# Usage:
#   is-ravenwood-test.sh <module_name>
#
# Example:
#   is-ravenwood-test.sh RavenwoodCoreTest && echo "It is a Ravenwood test"
#
# Always run ./is-ravenwood-test_test.sh before submitting any changes to this script.

SCRIPT_DIR=$(dirname "$0")
MODULE_NAME="$1"

if [ -z "$MODULE_NAME" ]; then
    echo "Usage: is-ravenwood-test.sh <module_name>" >&2
    exit 2
fi

# Locate the dependency JSON.
if [ -z "$ANDROID_BUILD_TOP" ]; then
    echo "Error: ANDROID_BUILD_TOP is not set. Please run 'source build/envsetup.sh && lunch'." >&2
    exit 2
fi

JSON_FILE="$ANDROID_BUILD_TOP/out/soong/module_bp_java_deps.json"

if [ ! -f "$JSON_FILE" ]; then
    echo "Error: $JSON_FILE not found." >&2
    exit 2
fi

# Call the optimized python script
TYPE=$("$SCRIPT_DIR/show_module_type.py" "$JSON_FILE" "$MODULE_NAME" 2>/dev/null)

if [ "$TYPE" == "android_ravenwood_test" ]; then
    exit 0
elif [ "$TYPE" == "" ]; then
    echo "Error: Module '$MODULE_NAME' not found. If it's a new test, run \`refreshmod\` to update the cache." >&2
    exit 2
else
    exit 1
fi
