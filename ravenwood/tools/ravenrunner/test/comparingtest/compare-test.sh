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
#
# Automated equivalence test suite comparing atest-wrapper and ravenrunner.
# This script executes a comprehensive set of test targets across multiple
# ravenrunner concurrency and process-reuse configurations, verifying that the
# sorted test result summaries match identically with atest-wrapper output.

# We disable 'set -e' because we want to execute all tests even if individual
# commands or comparisons encounter errors or non-zero exit codes.
set +e

if [[ -z "${ANDROID_BUILD_TOP}" ]]; then
    echo "Error: ANDROID_BUILD_TOP is not set. Please run lunch first."
    exit 1
fi

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
WRAPPER="${SCRIPT_DIR}/atest-wrapper"

if [[ ! -x "${WRAPPER}" ]]; then
    echo "Error: atest-wrapper not found or not executable at ${WRAPPER}"
    exit 1
fi

TEMP_DIR=$(mktemp -d -t ravenrunner-compare-test.XXXXXX)

# Target commands
targets=(

RavenRunnerRavenTest1
RavenRunnerRavenTest2
RavenRunnerRavenTest3
#RavenRunnerRavenTest4 # Test 4 will crash, so we can't run it on atest.
"RavenRunnerRavenTest1 RavenRunnerRavenTest2 RavenRunnerRavenTest3"

CtsAccountManagerTestCasesRavenwood
RavenwoodMinimumTest
RavenwoodMockitoTest
CtsDatabaseTestCasesRavenwood

"CtsDatabaseTestCasesRavenwood:android.database.cts.CharArrayBufferTest"
"CtsDatabaseTestCasesRavenwood:android.database.cts.CharArrayBufferTest CtsAccountManagerTestCasesRavenwood"

"CtsDatabaseTestCasesRavenwood CtsAccountManagerTestCasesRavenwood RavenwoodMinimumTest RavenwoodMockitoTest RavenRunnerRavenTest1 RavenRunnerRavenTest2 RavenRunnerRavenTest3"
)

# Ravenrunner variation arguments to test against atest-wrapper
variations=(
    "" # default argument
    "--sharding 8"
    "--sharding 1 --process-reuse"
    "--sharding 8 --no-process-reuse"
)

# Build unique module list from targets
unique_modules=($(for t in "${targets[@]}"; do for w in ${t}; do echo "${w%%:*}"; done; done | sort -u))

echo "Building binaries and target test modules..."
echo "Executing: m ravenrunner ravenwood ${unique_modules[*]}"
if ! "${ANDROID_BUILD_TOP}/build/soong/bin/m" ravenrunner ravenwood "${unique_modules[@]}"; then
    echo "Error: Failed to build test targets."
    exit 1
fi

RUNNER="${ANDROID_BUILD_TOP}/out/host/linux-x86/bin/ravenrunner"
if [[ ! -f "${RUNNER}" ]]; then
    echo "Error: ravenrunner binary not found after build at ${RUNNER}"
    exit 1
fi

total_tests=0
passed_tests=0
total_target=0

echo "Starting comparison tests between atest-wrapper and ravenrunner..."
echo ""

export RAVENWOOD_COLLECT_STATS_QUIET=1

for target in "${targets[@]}"; do
    echo "================================================================="
    echo $'\e[1;38;5;14m'"Target: ${target}"$'\e[0m'
    echo "================================================================="

    ((total_target++))

    atest_out="${TEMP_DIR}/atest-result-$total_target.txt"
    echo "Executing: atest-wrapper ${target} > $atest_out"
    "${WRAPPER}" ${target} | tee "${atest_out}"

    total_variations=0
    for var_args in "${variations[@]}"; do
        ((total_tests++))
        ((total_variations++))
        rr_out="${TEMP_DIR}/rr-result-$total_target-$total_variations.txt"

        echo "Executing: ravenrunner -t --summary-only ${var_args} ${target} > $rr_out"
        "${RUNNER}" -t --summary-only ${var_args} ${target} > "${rr_out}"

        echo "Comparing outputs..."
        # If atest output is empty, there's something wrong, so we make it fail
        # (even if ravenrunner output is also empty somehow)
        # GNU diff doesn't support word diff, so we use `git diff --no-index`.
        if git diff --no-index --word-diff "${atest_out}" "${rr_out}" && [[ -s "${atest_out}" ]]; then
            echo "Result: "$'\e[38;5;10mPASS\e[0m'" (${var_args:-Default args})"
            passed_tests=$((passed_tests + 1))
        else
            echo "Result: "$'\e[38;5;9mFAIL\e[0m'" (mismatch for variation: ${var_args})"
        fi
        echo "-----------------------------------------------------------------"
    done
    echo ""
done

echo "================================================================="
echo "Summary: ${passed_tests} / ${total_tests} tests passed."
echo "================================================================="

if [[ ${passed_tests} -eq ${total_tests} && ${total_tests} -gt 0 ]]; then
    exit 0
else
    exit 1
fi
