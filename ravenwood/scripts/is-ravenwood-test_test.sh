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

# Test script for is-ravenwood-test.sh
#
# Note, the target scripts depends on the actual
# `out/soong/module_bp_java_deps.json`, which doesn't exist on the test server,
# so this test can't be executed in presubmit.


# Move to the script's directory
cd "$(dirname "$0")"

IS_RAVENWOOD_TEST="./is-ravenwood-test.sh"

# Function to run the test and check the exit code
run_test() {
    local module=$1
    local expected_rc=$2
    $IS_RAVENWOOD_TEST "$module" > /dev/null 2>&1
    local actual_rc=$?
    if [ $actual_rc -eq $expected_rc ]; then
        echo "[PASS] $module (expected $expected_rc, got $actual_rc)"
    else
        echo "[FAIL] $module (expected $expected_rc, got $actual_rc)"
        return 1
    fi
}

failures=0

# Modules that should return 0 (success)
run_test "RavenwoodBivalentTest" 0 || failures=$((failures + 1))
run_test "RavenwoodCoreTest" 0 || failures=$((failures + 1))
run_test "RavenwoodMinimumTest-with-module-current" 0 || failures=$((failures + 1))
run_test "SystemUiRavenTests" 0 || failures=$((failures + 1))

# Modules that should return non-zero (failure)
run_test "RavenwoodUiTest_device" 1 || failures=$((failures + 1))
run_test "RavenwoodMockitoTest_device" 1 || failures=$((failures + 1))
run_test "hoststubgentest" 1 || failures=$((failures + 1))
run_test "NoSuchRavenTest" 2 || failures=$((failures + 1))

if [ $failures -eq 0 ]; then
    echo "All tests passed!"
    exit 0
else
    echo "$failures test(s) failed."
    exit 1
fi
