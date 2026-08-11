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

# Integration, end-to-end golden test suite for ravenrunner.
# This script runs ravenrunner against custom manual test modules under various
# scenarios, normalizes the unstable concurrent outputs, and compares them
# against a golden reference file.
#
# Usage:
#   ./ravenrunner-tests.sh      # Run tests and compare with golden
#   ./ravenrunner-tests.sh -u    # Run tests and update the golden file

set -e

if [[ -z "$ANDROID_BUILD_TOP" ]]; then
    echo "Error: ANDROID_BUILD_TOP is not set. Please run lunch first."
    exit 1
fi

RUNNER="${ANDROID_BUILD_TOP}/out/host/linux-x86/bin/ravenrunner"
if [[ ! -f "$RUNNER" ]]; then
    echo "Error: ravenrunner binary not found at ${RUNNER}"
    echo "Please build it first: m ravenrunner"
    exit 1
fi

HOST_OUT_TESTCASES="${ANDROID_HOST_OUT_TESTCASES:-${ANDROID_BUILD_TOP}/out/host/linux-x86/testcases}"
SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
GOLDEN_FILE="${SCRIPT_DIR}/golden-output/golden-output.txt"
UPDATE_GOLDEN=0
if [[ "$1" == "-u" ]]; then
    UPDATE_GOLDEN=1
fi
TEMP_RAW_OUT=$(mktemp)
TEMP_NORM_OUT=$(mktemp)
COLLECT_STAT_FILES_MOCK=$(mktemp "${TMPDIR:-/tmp}/mock_stats_collector_XXXXXX")
cat << 'EOF' > "${COLLECT_STAT_FILES_MOCK}"
#!/bin/bash
echo "Mocked collect-stat-files: $*"
EOF
chmod +x "${COLLECT_STAT_FILES_MOCK}"
export RAVENRUNNER_COLLECT_STAT_FILES_CMD="${COLLECT_STAT_FILES_MOCK}"

# Clean up temp files on exit
trap 'rm -f "${TEMP_RAW_OUT}" "${TEMP_NORM_OUT}" "${COLLECT_STAT_FILES_MOCK}"' EXIT

# Enable testing mode in ravenrunner
export RAVENRUNNER_TESTING=1

# Helper to force delete built runtime and specific test targets to guarantee real builds
clean_artifacts() {
    rm -rf "${HOST_OUT_TESTCASES}"/{ravenwood-runtime,RavenRunnerRavenTest*}
}

# Helper to run Soong builds quietly without corrupting test output.
# Captures output to a temp file and dumps it on compilation failure.
quiet_build() {
    if ! "${ANDROID_BUILD_TOP}/build/soong/bin/m" "$@"; then
        echo "Error: quiet_build failed for targets: $*"
        exit 1
    fi
    local compiled_jar="${ANDROID_BUILD_TOP}/out/soong/.intermediates/frameworks/base/ravenwood/tools/ravenrunner/ravenrunner/linux_glibc_common/combined/ravenrunner.jar"
    if [[ -f "${compiled_jar}" ]]; then
        mkdir -p "${HOST_OUT_TESTCASES}/../framework"
        cp "${compiled_jar}" "${HOST_OUT_TESTCASES}/../framework/ravenrunner.jar"
    fi
}

# Helper to normalize paths and elapsed times, and sort unstable sections
# Normalization is now handled by normalize_output.py

run_scenario() {
    local name="$1"
    shift
    echo "=== SCENARIO: ${name} ===" >> "${TEMP_RAW_OUT}"
    echo "RUNNER_PATH: ${RUNNER}" >> "${TEMP_RAW_OUT}"
    set +e
    "${RUNNER}" "$@" >> "${TEMP_RAW_OUT}" 2>&1
    local exit_code=$?
    set -e
    echo "Exit status: ${exit_code}" >> "${TEMP_RAW_OUT}"
    echo "" >> "${TEMP_RAW_OUT}"
}

echo "Running integration test scenarios..."

# --- SCENARIOS 1-4: Require pre-built targets because they use -t (skip build) ---
echo "Preparing pre-built artifacts for Scenarios 1-4..."
clean_artifacts
quiet_build ravenrunner ravenwood-runtime RavenRunnerRavenTest1 RavenRunnerRavenTest2 RavenRunnerRavenTest3 RavenRunnerRavenTest4

# Scenario 1: Run all tests sequentially (sharding 1)
run_scenario "Sequential Run (Sharding 1)" \
    RavenRunnerRavenTest1 \
    RavenRunnerRavenTest2 \
    RavenRunnerRavenTest3 \
    --sharding 1 -t --no-progress --colors --no-process-reuse

# Scenario 2: Run all tests in parallel (sharding 4)
run_scenario "Parallel Run (Sharding 4)" \
    RavenRunnerRavenTest1 \
    RavenRunnerRavenTest2 \
    RavenRunnerRavenTest3 \
    --sharding 4 -t --no-progress --colors --no-process-reuse

# Scenario 3: Run specific passing test class with --show-log-path
run_scenario "Class Filtering (Passing) with Log Path" \
    RavenRunnerRavenTest2:com.android.ravenwoodtest.ravenrunner.manual.Test2A \
    -t --no-progress --colors --show-log-path --no-process-reuse

# Scenario 3B: Run package filter
run_scenario "Package Filtering" \
    RavenRunnerRavenTest2:com.android.ravenwoodtest.ravenrunner.manual \
    -t --no-progress --colors --no-process-reuse

# Scenario 3C: Hide Disabled Tests via RAVENWOOD_HIDE_DISABLED_TESTS & RAVENWOOD_FILTER_REGEX
(
    RAVENWOOD_HIDE_DISABLED_TESTS=1 RAVENWOOD_FILTER_REGEX=".*Test2A" \
    run_scenario "Hide Disabled Tests with Filter Regex" \
        RavenRunnerRavenTest2 \
        -t --no-progress --colors --no-process-reuse
)

# Scenario 4: Run specific test method
run_scenario "Method Filtering" \
    RavenRunnerRavenTest3:com.android.ravenwoodtest.ravenrunner.manual.Test3#testPass \
    -t --no-progress --colors --no-process-reuse

# Scenario 5: Process Crash Detection (Should Fail)
run_scenario "Process Crash Detection (Should Fail)" \
    RavenRunnerRavenTest4 \
    -t --no-progress --colors --no-process-reuse

# Scenario 5B: Process Reuse Sequential Run (Sharding 1)
run_scenario "Process Reuse Sequential Run (Sharding 1)" \
    RavenRunnerRavenTest1 \
    RavenRunnerRavenTest2 \
    RavenRunnerRavenTest3 \
    --sharding 1 --process-reuse -t --no-progress --colors

# Scenario 5C: Process Reuse Parallel Run (Sharding 4)
run_scenario "Process Reuse Parallel Run (Sharding 4)" \
    RavenRunnerRavenTest1 \
    RavenRunnerRavenTest2 \
    RavenRunnerRavenTest3 \
    --sharding 4 --process-reuse -t --no-progress --colors

# Scenario 5D: Process Reuse Crash Detection (Should Fail)
run_scenario "Process Reuse Crash Detection (Should Fail)" \
    RavenRunnerRavenTest4 \
    --process-reuse -t --no-progress --colors


# --- SCENARIO 5: Build Only (will invoke Soong via ravenrunner) ---
echo "Cleaning artifacts for Scenario 5..."
clean_artifacts
run_scenario "Build Only" \
    RavenRunnerRavenTest1 \
    -b --colors


# --- SCENARIO 6: Missing target with -t (Should Fail) ---
echo "Cleaning artifacts for Scenario 6..."
clean_artifacts
run_scenario "Missing Target with -t (Should Fail)" \
    RavenRunnerRavenTest2 \
    -t --no-progress --colors --no-process-reuse


# --- SCENARIO 7: Missing runtime with --no-build-ravenwood-runtime (Should Fail) ---
echo "Cleaning artifacts for Scenario 7..."
clean_artifacts
echo "Pre-building test module only..."
quiet_build RavenRunnerRavenTest1
run_scenario "Missing Runtime with --no-build-ravenwood-runtime (Should Fail)" \
    RavenRunnerRavenTest1 \
    --no-build-ravenwood-runtime --no-progress --colors --no-process-reuse

# --- SCENARIO 8: Duplicate Modules (Should Fail) ---
run_scenario "Duplicate Modules (Should Fail)" \
    RavenRunnerRavenTest1 RavenRunnerRavenTest1 \
    -t --no-progress --colors --no-process-reuse

# --- SCENARIOS 9-12: AI Agent Detection for Progress Bar ---
# Rebuild artifacts needed for these scenarios
echo "Preparing artifacts for Scenarios 9-12..."
quiet_build ravenwood-runtime RavenRunnerRavenTest1

# Scenario 9: Progress Bar Enabled (No AI Agent)
# We set LINES and COLUMNS to force enable it even in non-tty.
# We explicitly unset AI agent env vars to simulate non-agent run.
# Note: this will introduce ANSI escape codes in the output.
#
# The output of this command is not stable (it depends on when the table is updated)
# so comment it out for now.
#(
#    unset GEMINI_CLI ANTIGRAVITY_AGENT AI_AGENT
#    LINES=40 COLUMNS=80 run_scenario "Progress Bar Enabled" \
#        RavenRunnerRavenTest1 \
#        -t --progress --colors --no-process-reuse
#)

# Scenario 10: Progress Bar Disabled by AI Agent (GEMINI_CLI)
LINES=40 COLUMNS=80 GEMINI_CLI=1 run_scenario "Progress Bar Disabled by AI Agent (GEMINI_CLI)" \
    RavenRunnerRavenTest1 \
    -t --progress --colors --no-process-reuse

# Scenario 11: Progress Bar Disabled by AI Agent (ANTIGRAVITY_AGENT)
LINES=40 COLUMNS=80 ANTIGRAVITY_AGENT=1 run_scenario "Progress Bar Disabled by AI Agent (ANTIGRAVITY_AGENT)" \
    RavenRunnerRavenTest1 \
    -t --progress --colors --no-process-reuse

# Scenario 12: Progress Bar Disabled by AI Agent (AI_AGENT)
LINES=40 COLUMNS=80 AI_AGENT=1 run_scenario "Progress Bar Disabled by AI Agent (AI_AGENT)" \
    RavenRunnerRavenTest1 \
    -t --progress --colors --no-process-reuse

# Scenario 13: Summary Only Mode
echo "Preparing artifacts for Scenario 13..."
quiet_build RavenRunnerRavenTest1 RavenRunnerRavenTest2
run_scenario "Summary Only Mode" \
    RavenRunnerRavenTest1 \
    RavenRunnerRavenTest2 \
    -t --summary-only --no-progress

# Scenario 14: Self-Update and Restart Mode
echo "Preparing artifacts for Scenario 14..."
quiet_build ravenwood-runtime RavenRunnerRavenTest1
M_MOCK=$(mktemp)
RUNNER_JAR="${HOST_OUT_TESTCASES}/../framework/ravenrunner.jar"
if [[ ! -f "$RUNNER_JAR" ]]; then
    RUNNER_JAR="${HOST_OUT_TESTCASES}/../bin/ravenrunner"
fi
cat << EOF > "${M_MOCK}"
#!/bin/bash
if [[ -f "${RUNNER_JAR}" ]]; then
    touch "${RUNNER_JAR}"
fi
exec "${ANDROID_BUILD_TOP}/build/soong/bin/m" "\$@"
EOF
chmod +x "${M_MOCK}"

(
    export RAVENRUNNER_M_CMD="${M_MOCK}"
    run_scenario "Self-Update and Restart Mode" \
        RavenRunnerRavenTest1 \
        --no-progress --no-color
)
rm -f "${M_MOCK}"

# Scenario 15: Self-Update with Build Only Mode (-b)
echo "Preparing artifacts for Scenario 15..."
quiet_build ravenwood-runtime RavenRunnerRavenTest1
M_MOCK=$(mktemp)
RUNNER_JAR="${HOST_OUT_TESTCASES}/../framework/ravenrunner.jar"
if [[ ! -f "$RUNNER_JAR" ]]; then
    RUNNER_JAR="${HOST_OUT_TESTCASES}/../bin/ravenrunner"
fi
cat << EOF > "${M_MOCK}"
#!/bin/bash
if [[ -f "${RUNNER_JAR}" ]]; then
    touch "${RUNNER_JAR}"
fi
exec "${ANDROID_BUILD_TOP}/build/soong/bin/m" "\$@"
EOF
chmod +x "${M_MOCK}"

(
    export RAVENRUNNER_M_CMD="${M_MOCK}"
    run_scenario "Self-Update with Build Only Mode (-b)" \
        RavenRunnerRavenTest1 \
        -b --no-progress --no-color
)
rm -f "${M_MOCK}"

# Normalize the aggregated raw output
python3 "${SCRIPT_DIR}/normalize_output.py" "${TEMP_RAW_OUT}" > "${TEMP_NORM_OUT}"

# Handle Golden File comparison / update
if (( UPDATE_GOLDEN )); then
    mkdir -p "$(dirname "${GOLDEN_FILE}")"
    cp "${TEMP_NORM_OUT}" /tmp/saved_norm.txt
    cp "${TEMP_NORM_OUT}" "${GOLDEN_FILE}"
    echo "Golden file successfully updated at ${GOLDEN_FILE}"
    exit 0
fi

if [[ ! -f "${GOLDEN_FILE}" ]]; then
    echo "Error: Golden file not found at ${GOLDEN_FILE}"
    echo "To generate it, run: $0 -u"
    exit 2
fi
# Rebuild the Ravenwood runtime framework at the end of the script.
# This restores the runtime libraries (which may have been deleted/cleaned during
# the integration tests) so that the developer can subsequently run standard
# tools like 'atest -t RavenwoodTest' immediately without manual rebuilding.
echo "Restoring ravenwood-runtime for subsequent standard atest runs..."
"${ANDROID_BUILD_TOP}/build/soong/bin/m" ravenwood-runtime || true

echo "Comparing output against golden file..."
if diff -u "${GOLDEN_FILE}" "${TEMP_NORM_OUT}"; then
    echo "All integration tests PASSED!"
    exit 0
else
    echo "Error: Output mismatch against golden file!"
    echo "If this change is intentional, update the golden file with:"
    echo "  $0 -u"
    exit 1
fi
