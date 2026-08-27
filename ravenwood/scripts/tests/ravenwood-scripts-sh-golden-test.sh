#!/bin/bash
# Copyright (C) 2025 The Android Open Source Project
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

# set -e

# Move to the script's directory
cd "${0%/*}"

update_result=0

while getopts "u" opt; do
case "$opt" in
    u)
        # Update golden file.
        update_result=1
        ;;
    '?')
        exit 1
        ;;
esac
done
shift $(($OPTIND - 1))

# Find the script directory:
# - `../` when running directly.
# - './scripts/` when running with atest.
script_dir=../
if [[ -e ./scripts/run-ravenwood-tests.sh ]] ; then
    script_dir=./scripts/
fi

target_script="$script_dir/run-ravenwood-tests.sh"

echo "# Installed files:"
echo
ls -lRa .
echo

echo "# Target script:"
echo "$target_script"
echo

# Command to run "run-ravenwood-tests.sh" (always dry-run)
run-ravenwood-tests-wrapper() {
    "$target_script" -d "$@"
}

# Command to run "run-ravenwood-tests.sh" (not dry-run)
run-ravenwood-tests-wrapper-no-dry() {
    "$target_script" "$@"
}

# We "inject" into list-ravenwood-tests.sh and use them as the test module names.
export ALL_TESTS="RavenwoodCoreTest Test1 Test2 Test3 SystemUiRavenTests"
export HOST_TESTS="hoststubgentest tiny-framework-dump-test tiny-framework-dump-default-keep-test tiny-framework-dump-default-throw-test hoststubgen-invoke-test ravenwood-stats-checker ravenhelpertest ravenwood-scripts-sh-golden-test ravenrunner-test"

# Provide dummy ANDROID_HOST_OUT for scripts that require it.
export ANDROID_HOST_OUT=/tmp/ravenwood-temp/

# We use this function instead of list-ravenwood-tests.sh during this test.
list_tests() {
    echo "List test options: $*" 1>&2
    if [[ "$1" == "-T" ]] ; then
        echo "$HOST_TESTS" | tr ' ' '\n'
    else
        echo "$ALL_TESTS" | tr ' ' '\n'
    fi
}
export -f list_tests
export LIST_TEST_COMMAND=list_tests

# To simulate bugreport generation, set this command as $ATEST.
# (we can't directly set "touch" to ATEST because we need to ignore
# all arguments.)
touch_bugreport() {
    touch $RAVENWOOD_BUGREPORT_DIR/bugreport.txt
}
export -f touch_bugreport

# Mock date command to make output stable.
date() {
    echo "20260622-111414"
}
export -f date

# Mock m command to avoid actual builds.
m() {
    echo "Mocked m: $*"
    if [[ "$M_FAIL" == "1" ]] ; then
        return 1
    fi
}
export -f m

# Print the whole command line, and execute it.
run() {
    echo "Running: $*"
    echo
    "$@"
}

# Print $1 as a test name, then execute the rest of the arguments as a command.
run_test() {
    echo
    echo "========================================================================="
    echo "  Test: $1"
    echo "========================================================================="

    shift
    run "$@"
    local rc=$?
    echo "Command finished: Status=$rc"
}

# Run the target commands.
run_all_commands() {
    run export RRT_START_TIME=20250102-030405
    run unset RAVENWOOD_TEST_ENABLEMENT_POLICY
    run unset RAVENWOOD_RUN_DISABLED_TESTS
    run unset RAVENWOOD_FORCE_FILTER_REGEX
    run unset RAVENWOOD_HIDE_DISABLED_TESTS
    run unset RAVENWOOD_SKIP_LARGE_TESTS
    run unset RAVENWOOD_DUMP_TESTS_ONLY
    run unset RAVENWOOD_SLOW_TIMEOUT_SECONDS
    run unset RAVENWOOD_DIE_TIMEOUT_SECONDS
    run unset RAVENWOOD_SKIP_BAD_TESTS

    run_test "Run with no arguments" run-ravenwood-tests-wrapper

    run_test "Help" run-ravenwood-tests-wrapper -h

    # "--help" must be the first option, so don't add `-d` for dry-run.
    run_test "Help (long option)" run-ravenwood-tests-wrapper-no-dry --help

    run_test "Smoke tests" run-ravenwood-tests-wrapper -s
    run_test "Smoke tests (long option)" run-ravenwood-tests-wrapper --smoke

    run_test "Exclude large tests" run-ravenwood-tests-wrapper -L
    run_test "Exclude large tests (long option)" run-ravenwood-tests-wrapper --exclude-large

    # This would just change the "list test" option.
    run_test "With -r" run-ravenwood-tests-wrapper -r
    run_test "With -r (long option)" run-ravenwood-tests-wrapper --only-fbr

    run_test "-r with smoke tests" run-ravenwood-tests-wrapper -r -s
    run_test "-r with smoke tests (long option)" run-ravenwood-tests-wrapper --only-fbr --smoke

    run_test "Run specific tests" run-ravenwood-tests-wrapper -s TestX TestY
    run_test "Run specific tests (long option)" run-ravenwood-tests-wrapper --smoke TestX TestY

    run_test "Run specific tests with -s" run-ravenwood-tests-wrapper -s TestX TestY
    run_test "Run specific tests with -s (long option)" run-ravenwood-tests-wrapper --smoke TestX TestY

    run_test "Run specific tests with -m with more flags" run-ravenwood-tests-wrapper -m TestX -m "TestY TestZ" -t
    run_test "Run specific tests with -m with more flags (long option)" run-ravenwood-tests-wrapper --test-module TestX --test-module "TestY TestZ" --test

    run_test "Inclusion" run-ravenwood-tests-wrapper -f '(Test[2345])'
    run_test "Inclusion (long option)" run-ravenwood-tests-wrapper --include-re '(Test[2345])'

    run_test "Exclusion" run-ravenwood-tests-wrapper -x '(Test[2345])'
    run_test "Exclusion (long option)" run-ravenwood-tests-wrapper --exclude-re '(Test[2345])'

    ALL_TESTS="DeviceTest1 DeviceTest2" run_test "Run device tests (-D) " run-ravenwood-tests-wrapper -D
    ALL_TESTS="DeviceTest1 DeviceTest2" run_test "Run device tests (-D) (long option)" run-ravenwood-tests-wrapper --only-device-tests

    run_test "Run with disabled tests" run-ravenwood-tests-wrapper -R
    run_test "Run with disabled tests (long option)" run-ravenwood-tests-wrapper --run-disabled

    run_test "Run with disabled tests with ...SKIP=1" run-ravenwood-tests-wrapper -S
    run_test "Run with disabled tests with ...SKIP=1 (long option)" run-ravenwood-tests-wrapper --run-disabled-as-skip

    RAVENWOOD_RUN_DISABLED_TESTS=xxx RAVENWOOD_FORCE_FILTER_REGEX=yyy run_test "Make sure env vars are printed" run-ravenwood-tests-wrapper

    run_test "Run only disabled tests" run-ravenwood-tests-wrapper -X
    run_test "Run only disabled tests (long option)" run-ravenwood-tests-wrapper --only-disabled

    run_test "Clean output" run-ravenwood-tests-wrapper -c
    run_test "Clean output (long option)" run-ravenwood-tests-wrapper --clean-output

    run_test "Live logcat" run-ravenwood-tests-wrapper -t
    run_test "Live logcat (long option)" run-ravenwood-tests-wrapper --test

    run_test "Build only" run-ravenwood-tests-wrapper -b
    run_test "Build only (long option)" run-ravenwood-tests-wrapper --build

    run_test "Ravenrunner" run-ravenwood-tests-wrapper -p
    run_test "Ravenrunner (long option)" run-ravenwood-tests-wrapper --ravenrunner
    run_test "Presubmit" run-ravenwood-tests-wrapper --presubmit
    run_test "Ravenrunner no build" run-ravenwood-tests-wrapper -p -t
    run_test "Ravenrunner build only" run-ravenwood-tests-wrapper -p -b
    M_FAIL=1 run_test "Ravenrunner build only with build failure" run-ravenwood-tests-wrapper -p -b
    run_test "Ravenrunner with debugger fallback" run-ravenwood-tests-wrapper -p -w
    run_test "Ravenrunner with device fallback" run-ravenwood-tests-wrapper -p -D

    run_test "Only tools tests" run-ravenwood-tests-wrapper --only-tools-tests
    run_test "Only tools tests with ravenrunner" run-ravenwood-tests-wrapper --only-tools-tests -p
    run_test "Only tools tests with specific targets" run-ravenwood-tests-wrapper --only-tools-tests hoststubgentest RavenwoodCoreTest

    RAVENWOOD_LOG_OUT=- run_test "No live logcat" run-ravenwood-tests-wrapper -T
    RAVENWOOD_LOG_OUT=- run_test "No live logcat (long option)" run-ravenwood-tests-wrapper --no-live-log

    run_test "Wait for debugger" run-ravenwood-tests-wrapper -w
    run_test "Wait for debugger (long option)" run-ravenwood-tests-wrapper --wait-for-debugger

    run_test "Dump only" run-ravenwood-tests-wrapper -P
    run_test "Dump only (long option)" run-ravenwood-tests-wrapper --dump-tests-only

    run_test "Filter" run-ravenwood-tests-wrapper -F FilterRegex
    run_test "Filter (long option)" run-ravenwood-tests-wrapper --filter-re FilterRegex

    run_test "Impatient" run-ravenwood-tests-wrapper -I FilterRegex
    run_test "Impatient (long option)" run-ravenwood-tests-wrapper --impatient FilterRegex

    run_test "Even more impatient" run-ravenwood-tests-wrapper -II FilterRegex
    run_test "Even more impatient (long option)" run-ravenwood-tests-wrapper --impatient --impatient FilterRegex

    run_test "3 times impatient" run-ravenwood-tests-wrapper -III FilterRegex
    run_test "3 times impatient (long option)" run-ravenwood-tests-wrapper --impatient --impatient --impatient FilterRegex

    run_test "4 times impatient" run-ravenwood-tests-wrapper -IIII FilterRegex
    run_test "4 times impatient (long option)" run-ravenwood-tests-wrapper --impatient --impatient --impatient --impatient FilterRegex

    # Replace "atest" with a touch command to pretend a bugreport was
    # generated. Note it's not a dry-run, so that touch is actually
    # executed.
    # Also note we use a different bugreport dir for this test,
    # so that the subsequent tests won't show them.
    RRT_START_TIME=20300102-030405 ATEST="touch_bugreport" run_test "Generate bugreport" run-ravenwood-tests-wrapper-no-dry

    run_test "No experimental API" run-ravenwood-tests-wrapper -E
    run_test "No experimental API (long option)" run-ravenwood-tests-wrapper --no-experimental

    run_test "Skip expected failure stack" run-ravenwood-tests-wrapper --skip-expected-failure-stack

    run_test "Skip bad tests" run-ravenwood-tests-wrapper --skip-bad-tests

    run_test "Max warnings" run-ravenwood-tests-wrapper -W 50
    run_test "Max warnings (long option)" run-ravenwood-tests-wrapper --max-warnings 50
    run_test "Max test warnings (long option)" run-ravenwood-tests-wrapper --max-test-warnings 5

    run_test "Logcat error" run-ravenwood-tests-wrapper --logcat-error
    run_test "Logcat warn" run-ravenwood-tests-wrapper --logcat-warn
    run_test "Logcat info" run-ravenwood-tests-wrapper --logcat-info
    run_test "Logcat debug" run-ravenwood-tests-wrapper --logcat-debug
    run_test "Logcat verbose" run-ravenwood-tests-wrapper --logcat-verbose

    # Run the `false` command to get exit code 1. (`false` would conveniently ignore the arguments like --class-level-report)
    # We actually need to run it, so disable dry-run.
    ATEST="false" run_test "Atest returned 1" run-ravenwood-tests-wrapper-no-dry -m TestX
    ATEST="false" run_test "Atest returned 1 (long option)" run-ravenwood-tests-wrapper-no-dry --test-module TestX

    run_test "Flags after test modules" run-ravenwood-tests-wrapper TestX TestY TestZ -t --wait-for-debugger
    run_test "Sharding" run-ravenwood-tests-wrapper --sharding 4
    run_test "Ravenrunner with explicit sharding 0" run-ravenwood-tests-wrapper -p --sharding 0
    run_test "Explicit sharding 0" run-ravenwood-tests-wrapper --sharding 0
    run_test "Ravenrunner with explicit sharding 10" run-ravenwood-tests-wrapper -p --sharding 10

    run_test "Bash completion" bash -c ". <($target_script --bash-completion) && declare -f _run_ravenwood_tests > /dev/null && echo 'Function _run_ravenwood_tests is defined'"

    echo "== All commands finished =="
}

# Test start...

golden_output=./golden-output/output-golden.txt

#=================================================================
# Run the commands, and store the output in this file
#=================================================================

command_out=/tmp/$$.tmp

# We ally this filter to the output to remove unstable parts.
output_filter() {
    # RAVENWOOD_TEST_ENABLEMENT_POLICY has full paths filenames,
    # which is unstable. Let's just remove the value...
    sed -e "/^RAVENWOOD_TEST_ENABLEMENT_POLICY/{s/=.*/=.../}" \
        -e "s/[[:space:]]*$//" \
        -e "s|${ANDROID_HOST_OUT}|[ANDROID_HOST_OUT]|g" \
        -e "s|[^ <(]*/run-ravenwood-tests.sh|run-ravenwood-tests.sh|g"
}

cat <<'EOF'

** Running the commands...

EOF

run_all_commands |& output_filter | tee "$command_out"

#=================================================================
# Diff
#=================================================================

cat <<'EOF'

** Diffing the output...

EOF

run diff -u "$golden_output" "$command_out"
rc=$?

#=================================================================
# Show / update the result
#=================================================================

echo
if (( $rc == 0 )) ; then
    # Green
    echo -e "\e[38;5;10m*** ALL TESTS PASSED ***\e[0m"
    exit 0
else
    if (( $update_result )) ; then
        # Yellow
        cp "$command_out" "$golden_output"
        echo -e "\e[38;5;11m*** DIFF DETECTED; UPDATED THE GOLDEN FILE ***\e[0m"
        exit 1
    else
        # Red
        echo -e "\e[38;5;9m*** SOME TESTS FAILED ***\e[0m"
        exit 2
    fi
fi

# Shouldn't reach here.
exit 99
