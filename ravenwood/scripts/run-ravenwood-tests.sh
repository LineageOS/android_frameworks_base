#!/bin/bash
# Copyright (C) 2024 The Android Open Source Project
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
# Ravenwood Test Runner Script
#
# This script runs all or selected Ravenwood tests and HostStubGen unit tests.
#
# Usage:
#   Run with -h or --help to see available options.
#
# IMPORTANT:
# * Whenever adding new flags, make sure to update the help and bash complete
#   script.
#
# * Whenever you modify this script or list-ravenwood-tests.sh, you MUST run
#   the golden test to ensure no regressions:
#   frameworks/base/ravenwood/scripts/tests/ravenwood-scripts-sh-golden-test.sh
# * Run `ravenwood-scripts-sh-golden-test.sh` with `-u` to update the golden
#   output file, as needed. ALWAYS MAKE SURE TO CHECK THE DIFF TO ENSURE
#   THE CHANGE IS CORRECT.

set -e
shopt -s nullglob # if a glob matches no file, expands to an empty string.

# Move to the script's directory
cd "${0%/*}"
my_command="${0##*/}"

# Show a command and then execute it.
run() {
    echo "Running: ${@}"
    "${@}"
}


# Find the enablement files. This may be an empty list if there's no match.
default_enablement_policy=(../texts/enablement-policy-*.txt)

# ROLLING_TF_SUBPROCESS_OUTPUT is often quite behind for large tests.
# let's disable it by default.
: ${ROLLING_TF_SUBPROCESS_OUTPUT:=0}
export ROLLING_TF_SUBPROCESS_OUTPUT

: ${RAVENWOOD_MAX_ALLOWED_WARNINGS:=10000}
export RAVENWOOD_MAX_ALLOWED_WARNINGS

: ${RAVENWOOD_MAX_TEST_ALLOWED_WARNINGS:=10}
export RAVENWOOD_MAX_TEST_ALLOWED_WARNINGS


show_help() {
    cat <<EOF

$my_command: Run all or specified ravenwood tests

  Usage:
     $my_command [OPTIONS]
        Run all ravenwood tests and relevant host side tests.

     $my_command [OPTIONS] TEST-MODULE-NAME..
        Run specified test module(s).
        Options can show up in any places in the arguments, even after
        test module names.

  Note:
     Tests with @FlakyTest are always ignored.

  Options:
     -s, --smoke
        Remove slow tests
     -x, --exclude-re PCRE
        Take a PCRE from the arg, and use it as an exclusion filter. Example: -x '^(Cts|hoststub)'
     -f, --include-re PCRE
        Take a PCRE from the arg, and use it as an inclusion filter.
     -d, --dry-run
        Dry run
     -l, --live-log
        Redirect log to terminal (live logcat)
     -T, --no-live-log
        Disable live logcat
     -a, --atest-opt OPT
        Set atest options (e.g. "-t")
     -b, --build
        Build only, no running (i.e. "atest -b")
     -t, --test
        Run only, no building (i.e. "atest -t")
     -w, --wait-for-debugger
        Enable the debugger (i.e. "atest -w")
     -L, --exclude-large
        Exclude large tests (@LargeTest and :large tests in the policy files)
     -r, --only-fbr
        Only run tests under frameworks/base/ravenwood/
     --only-tools-tests
        Only run non-ravenwood host tests under f/b/ravenwood
     -D, --only-device-tests
        Only run device tests under f/b/ravenwood/
     -R, --run-disabled
        Run disabled tests too
     -S, --run-disabled-as-skip
        Run disabled tests too, but report failed disabled tests as "skip".
     -X, --only-disabled
        Run only disabled tests
     -c, --clean-output
        Clean output -- don't show disabled tests in atest output
     -P, --dump-tests-only
        Dump test names only
     -W, --max-warnings LIMIT
        Crash the process if more than LIMIT warnings are detected (default: 10000)
     --max-test-warnings LIMIT
        Crash the process if more than LIMIT warnings are detected in a single test (default: 10)
     -F, --filter-re REGEX
        Set enable filter regex
     -I, --impatient
        Inpatient mode -- shorten "slow test" timeout (-II, -III, -IIII to shorten more)
     -m, --test-module MODULE (deprecated)
        Specify test module name. Same as just adding a test module name.
     -E, --no-experimental
        Do not enable experimental API
     --skip-expected-failure-stack
        Skip expected failure stack trace (set RAVENWOOD_SKIP_EXPECTED_FAILURE_STACK=1)
     --skip-bad-tests
        Skip known bad tests (set RAVENWOOD_SKIP_BAD_TESTS=1)
     --logcat-error
        Set logcat level to ERROR (set RAVENWOOD_ANDROID_LOG_TAGS='*:E')
     --logcat-warn
        Set logcat level to WARN (set RAVENWOOD_ANDROID_LOG_TAGS='*:W')
     --logcat-info
        Set logcat level to INFO (set RAVENWOOD_ANDROID_LOG_TAGS='*:I')
     --logcat-debug
        Set logcat level to DEBUG (set RAVENWOOD_ANDROID_LOG_TAGS='*:D')
     --logcat-verbose
        Set logcat level to VERBOSE (set RAVENWOOD_ANDROID_LOG_TAGS='*:V')
     --sharding NUMBER
        Enable sharded run
     -p, --ravenrunner
        Run tests using ravenrunner (disables tools tests, enables sharding)
     --presubmit
        run smoke and f/b/r tools tests. Same as no-arg run, but uses ravenrunner.
     -h, --help
        Show help
     --bash-completion
        Print bash completion script

  Bash Completion:
     To enable bash completion, source the script in your bash session:
        . <(\${ANDROID_BUILD_TOP:?}/frameworks/base/ravenwood/scripts/run-ravenwood-tests.sh --bash-completion)
     Or add it to your .bashrc.
EOF
    echo
}

disable_tf_rolling_log() {
    run export ROLLING_TF_SUBPROCESS_OUTPUT=0
}

# Show bash completion script. Also create a function "rrt" to run this script.
print_bash_completion_script() {
    cat <<'EOF'
_run_ravenwood_tests() {
    local cur prev opts
    COMPREPLY=()
    cur="${COMP_WORDS[COMP_CWORD]}"
    prev="${COMP_WORDS[COMP_CWORD-1]}"
    opts="-s --smoke --presubmit -x --exclude-re -f --include-re -d --dry-run -l --live-log -T --no-live-log -a --atest-opt -t --test -b --build -w --wait-for-debugger -L --exclude-large -r --only-fbr -D --only-device-tests -R --run-disabled -S --run-disabled-as-skip -X --only-disabled -c --clean-output -P --dump-tests-only -W --max-warnings --max-test-warnings -F --filter-re -I --impatient -m --test-module -E --no-experimental --skip-expected-failure-stack --skip-bad-tests --logcat-error --logcat-warn --logcat-info --logcat-debug --logcat-verbose --sharding -p --ravenrunner --only-tools-tests -h --help --bash-completion"

    if [[ ${cur} == -* ]] ; then
        COMPREPLY=( $(compgen -W "${opts}" -- ${cur}) )
        return 0
    else
        local tests=""
        if [[ -n "${ANDROID_BUILD_TOP}" ]]; then
            local list_script="${ANDROID_BUILD_TOP}/frameworks/base/ravenwood/scripts/list-ravenwood-tests.sh"
            if [[ -x "${list_script}" ]]; then
                tests=$(_LRT_VERBOSE=1 "${list_script}")
            fi
        fi
        # Make the completion case-insensitive
        local matching_tests=$(echo "${tests}" | grep -i "^${cur}" || true)
        COMPREPLY=( $(compgen -W "${matching_tests}") )
        return 0
    fi
}

# Create a function "rrt" as an alias
function rrt() {
   "${ANDROID_BUILD_TOP:?}"/frameworks/base/ravenwood/scripts/run-ravenwood-tests.sh "${@}"
}
export -f rrt

complete -F _run_ravenwood_tests run-ravenwood-tests.sh rrt
EOF
}

# Parse options
TEMP=$(getopt -o sx:f:dltbLa:rDRhXcTtwPF:Im:ESW:p \
  --long smoke,presubmit,exclude-re:,include-re:,dry-run,live-log,no-live-log,atest-opt:,test,build,wait-for-debugger,exclude-large,only-fbr,only-device-tests,run-disabled,run-disabled-as-skip,only-disabled,clean-output,dump-tests-only,max-warnings:,max-test-warnings:,filter-re:,impatient,test-module:,no-experimental,skip-expected-failure-stack,skip-bad-tests,logcat-error,logcat-warn,logcat-info,logcat-debug,logcat-verbose,sharding:,ravenrunner,only-tools-tests,help,bash-completion \
  -n "$my_command" -- "$@")

if [ $? != 0 ] ; then echo "Terminating..." >&2 ; exit 1 ; fi

eval set -- "$TEMP"

smoke=0
presubmit=0
include_re=""
exclude_re=""
smoke_exclude_re=""
dry_run=""
exclude_large_tests=0
impatient=0

# Options supported both by atest and ravenrunner. Basically -b and -t.
core_opts=()

# Atest specific options
atest_opts=()
list_options=""
with_tools_tests=1
no_experimental_api=0
sharding=-1
target_args=()
use_ravenrunner=0
only_tools_tests=0
build_required=1
test_required=1

while true; do
    case "$1" in
        -s|--smoke)
            smoke=1
            exclude_large_tests=1
            shift
            ;;
        --presubmit)
            presubmit=1
            shift
            ;;
        -x|--exclude-re)
            exclude_re="$2"
            shift 2
            ;;
        -f|--include-re)
            include_re="$2"
            shift 2
            ;;
        -d|--dry-run)
            dry_run="echo"
            shift
            ;;
        -l|--live-log)
            run export RAVENWOOD_LOG_OUT=-
            disable_tf_rolling_log
            shift
            ;;
        -T|--no-live-log)
            run unset RAVENWOOD_LOG_OUT
            shift
            ;;
        -a|--atest-opt)
            atest_opts+=($2)
            shift 2
            ;;
        -b|--build)
            core_opts+=(-b)
            test_required=0
            shift
            ;;
        -t|--test)
            core_opts+=(-t)
            build_required=0
            shift
            ;;
        -w|--wait-for-debugger)
            atest_opts+=(-w)
            echo "Warning: Ravenrunner doesn't support --wait-for-debugger! Switching to atest."
            use_ravenrunner=0
            shift
            ;;
        -L|--exclude-large)
            exclude_large_tests=1
            shift
            ;;
        -r|--only-fbr)
            list_options="$list_options -r"
            shift
            ;;
        -D|--only-device-tests)
            list_options="$list_options -D"
            with_tools_tests=0
            echo "Warning: Ravenrunner doesn't support device tests! Switching to atest."
            use_ravenrunner=0
            shift
            ;;
        -R|--run-disabled)
            run export RAVENWOOD_RUN_DISABLED_TESTS=1
            run export RAVENWOOD_HIDE_DISABLED_TESTS=0
            shift
            ;;
        -S|--run-disabled-as-skip)
            run export RAVENWOOD_RUN_DISABLED_TESTS=1
            run export RAVENWOOD_REPORT_DISABLED_TESTS_AS_SKIP=1
            run export RAVENWOOD_HIDE_DISABLED_TESTS=0
            shift
            ;;
        -X|--only-disabled)
            run export RAVENWOOD_RUN_DISABLED_TESTS=2
            shift
            ;;
        -c|--clean-output)
            run export RAVENWOOD_HIDE_DISABLED_TESTS=1
            shift
            ;;
        -P|--dump-tests-only)
            run export RAVENWOOD_DUMP_TESTS_ONLY=1
            shift
            ;;
        -F|--filter-re)
            run export RAVENWOOD_FILTER_REGEX="$2"
            shift 2
            ;;
        -I|--impatient)
            impatient=$(( impatient + 1 ))
            case "$impatient" in
                1)
                    run export RAVENWOOD_SLOW_TIMEOUT_SECONDS=40
                    run export RAVENWOOD_DIE_TIMEOUT_SECONDS=30
                    ;;
                2)
                    run export RAVENWOOD_SLOW_TIMEOUT_SECONDS=30
                    run export RAVENWOOD_DIE_TIMEOUT_SECONDS=20
                    ;;
                3)
                    run export RAVENWOOD_SLOW_TIMEOUT_SECONDS=20
                    run export RAVENWOOD_DIE_TIMEOUT_SECONDS=10
                    ;;
                *)
                    run export RAVENWOOD_SLOW_TIMEOUT_SECONDS=10
                    run export RAVENWOOD_DIE_TIMEOUT_SECONDS=5
                    ;;
            esac
            shift
            ;;
        -m|--test-module)
            target_args+=($2)
            shift 2
            ;;
        -E|--no-experimental)
            no_experimental_api=1
            shift
            ;;
        -W|--max-warnings)
            run export RAVENWOOD_MAX_ALLOWED_WARNINGS="$2"
            shift 2
            ;;
        --max-test-warnings)
            run export RAVENWOOD_MAX_TEST_ALLOWED_WARNINGS="$2"
            shift 2
            ;;
        --skip-expected-failure-stack)
            run export RAVENWOOD_SKIP_EXPECTED_FAILURE_STACK=1
            shift
            ;;
        --skip-bad-tests)
            run export RAVENWOOD_SKIP_BAD_TESTS=1
            shift
            ;;
        --logcat-error)
            run export RAVENWOOD_ANDROID_LOG_TAGS='*:E'
            shift
            ;;
        --logcat-warn)
            run export RAVENWOOD_ANDROID_LOG_TAGS='*:W'
            shift
            ;;
        --logcat-info)
            run export RAVENWOOD_ANDROID_LOG_TAGS='*:I'
            shift
            ;;
        --logcat-debug)
            run export RAVENWOOD_ANDROID_LOG_TAGS='*:D'
            shift
            ;;
        --logcat-verbose)
            run export RAVENWOOD_ANDROID_LOG_TAGS='*:V'
            shift
            ;;
        --sharding)
            sharding="$2"
            shift 2
            ;;
        -p|--ravenrunner)
            use_ravenrunner=1
            shift
            ;;
        --only-tools-tests)
            only_tools_tests=1
            shift
            ;;
        -h|--help)
            show_help
            exit 0
            ;;
        --bash-completion)
            print_bash_completion_script
            exit 0
            ;;
        --)
            shift
            break
            ;;
        *)
            echo "Internal error!" >&2
            exit 1
            ;;
    esac
done

if (( $presubmit )) ; then
    exec ./run-smoke-and-tools-tests.sh ${dry_run:+-d} "$@"
fi

# Test start time. In the golden file test, we inject it via $RRT_START_TIME.
start_time=${RRT_START_TIME:-$(date '+%Y%m%d-%H%M%S')}

# The $target array contains all the tests we're actually going to execute.
# If the rest of the arguments are available, just run these tests.
targets=("$@" "${target_args[@]}")

# Collect all executable tests, which we'll set to $targets later if it's empty.
all_tests=()

# Host tests under f/b/r.
host_tests=( $( "${LIST_TEST_COMMAND:=./list-ravenwood-tests.sh}" -T ) )

# Ravenrunner can't run non-ravenwood tests, so force atest.
if (( $only_tools_tests )) ; then
    use_ravenrunner=0
    with_tools_tests=1
fi

# Figure out default sharding count.
if (( $sharding == 0 )) ; then
    # Explicit `--sharding 0` case.
    echo "Sharding disabled: Force enabling atest"
    use_ravenrunner=0
elif (( $sharding < 0 )); then
    # --sharding not specified. Set the default.
    if (( $use_ravenrunner )) ; then
        sharding=20
    else
        sharding=0 # don't use sharding with atest.
    fi
fi

if (( $use_ravenrunner )) ; then
    # Ravenrunner can't run non-ravenwood tests.
    with_tools_tests=0
fi

if (( $with_tools_tests )) ; then
    all_tests+=("${host_tests[@]}")
fi

if (( ! $only_tools_tests )) ; then
    # (Allow replacing 'list-ravenwood-tests.sh' with  $LIST_TEST_COMMAND for testing)
    all_raven_tests=( $( "${LIST_TEST_COMMAND:=./list-ravenwood-tests.sh}" $list_options ) )
    all_tests+=( "${all_raven_tests[@]}" )
fi

# ROLLING_TF_SUBPROCESS_OUTPUT is often quite behind for large tests.
# let's disable it by default.
: ${ROLLING_TF_SUBPROCESS_OUTPUT:=0}
run export ROLLING_TF_SUBPROCESS_OUTPUT

# The tests that'd break if executed with RAVENWOOD_HIDE_DISABLED_TESTS=1
run export RAVENWOOD_HIDE_DISABLED_TESTS_RavenwoodCoreTest=0
run export RAVENWOOD_HIDE_DISABLED_TESTS_RavenwoodBivalentTest=0

# Set bugreport dir
run export RAVENWOOD_BUGREPORT_DIR="${ANDROID_HOST_OUT:?}/ravenwood-temp/ravenwood-bugreports/$start_time"
mkdir -p "$RAVENWOOD_BUGREPORT_DIR"

# Cat all the files in the argument with all the "#" comments removed.
remove_comments() {
    sed -e '/^#/d; s/[ \t][ \t]*//g; /^$/d' "$@"
}

get_smoke_re() {
    # Extract tests from smoke-excluded-tests.txt
    # - Skip lines starting with #
    # - Remove all spaces and tabs
    # - Skip empty lines
    local tests=($(remove_comments ../texts/smoke-excluded-tests.txt))

    # Then convert it to a regex.
    # - Wrap in "^( ... )$"
    # - Conact the tests with "|"
    echo -n "^("
    (
        local IFS='|'
        echo -n "${tests[*]}"
    )
    echo -n ")$"
}

if (( $smoke )) ; then
    smoke_exclude_re=$(get_smoke_re)
    echo "smoke_exclude_re=${smoke_exclude_re%Q}" # %Q == shell quote
fi

filter() {
    local re="$1"
    local grep_arg="$2"
    if [[ "$re" == "" ]] ; then
        cat # No filtering
    else
        grep $grep_arg -iP "$re"
    fi
}

filter_in() {
    filter "$1"
}

filter_out() {
    filter "$1" -v
}

# If targets are not specified in the command line, run all tests w/ the filters.
if (( "${#targets[@]}" == 0 )) ; then
    # Filter the tests.
    targets=( $(
        for t in "${all_tests[@]}"; do
            echo $t | filter_in "$include_re" | filter_out "$smoke_exclude_re" | filter_out "$exclude_re"
        done
    ) )
fi

# Get all targets that are also in $all_raven_tests.
raven_targets=()
for t in "${targets[@]}"; do
    for rt in "${all_raven_tests[@]}"; do
        if [[ "$t" == "$rt" ]]; then
            raven_targets+=("$t")
            break
        fi
    done
done

# Show the target tests

echo "Target tests:"
for t in "${targets[@]}"; do
    echo "  $t"
done

# Calculate the removed tests.

diff="$(diff  <(echo "${all_tests[@]}" | tr ' ' '\n') <(echo "${targets[@]}" | tr ' ' '\n') | grep -v '[0-9]' || true)"

if [[ "$diff" != "" ]]; then
    echo "Excluded tests:"
    echo "$diff"
fi

# Build the "enablement" policy by merging all the policy files.
# But if RAVENWOOD_TEST_ENABLEMENT_POLICY is already set, just use it.
if [[ "$RAVENWOOD_TEST_ENABLEMENT_POLICY" == "" ]] && (( "${#default_enablement_policy[@]}" > 0 )) ; then
    export RAVENWOOD_TEST_ENABLEMENT_POLICY="$(readlink -m ${default_enablement_policy[*]} | tr '\n' ' ')"
fi

echo "RAVENWOOD_TEST_ENABLEMENT_POLICY=$RAVENWOOD_TEST_ENABLEMENT_POLICY"

# Set experimental API flag
if (( $no_experimental_api )) ; then
    echo "Not enabling experimental APIs".
else
    for test in $(remove_comments ../texts/experimental-api-allowed-tests.txt); do
        echo "Test \"$test\" can use experimental APIs".
        export RAVENWOOD_ENABLE_EXP_API_${test}=1
    done
fi

# Always exclude flaky tests
run export RAVENWOOD_EXCLUDE_FLAKY_TESTS=1

if (( $exclude_large_tests )) ; then
    run export RAVENWOOD_EXCLUDE_LARGE_TESTS=1
fi


extra_args=()

export RAVENWOOD_STAT_FILE_MARKER=""
if (( sharding > 0 )); then
    # If we're doing a sharded run, disable live logcat
    unset RAVENWOOD_LOG_OUT
    extra_args+=("--sharding" $sharding)

    # Stats marker to collect stat files.
    if (( ! use_ravenrunner )); then
        RAVENWOOD_STAT_FILE_MARKER="x$(date '+%Y%m%d-%H%M%S')x"
    fi
fi

echo "RAVENWOOD_RUN_DISABLED_TESTS=$RAVENWOOD_RUN_DISABLED_TESTS"
echo "RAVENWOOD_FILTER_REGEX=$RAVENWOOD_FILTER_REGEX"
echo "RAVENWOOD_HIDE_DISABLED_TESTS=$RAVENWOOD_HIDE_DISABLED_TESTS"
echo "RAVENWOOD_EXCLUDE_LARGE_TESTS=$RAVENWOOD_EXCLUDE_LARGE_TESTS"
echo "RAVENWOOD_EXCLUDE_FLAKY_TESTS=$RAVENWOOD_EXCLUDE_FLAKY_TESTS"
echo "RAVENWOOD_DUMP_TESTS_ONLY=$RAVENWOOD_DUMP_TESTS_ONLY"
echo "RAVENWOOD_BUGREPORT_DIR=$RAVENWOOD_BUGREPORT_DIR"
echo "RAVENWOOD_SKIP_EXPECTED_FAILURE_STACK=$RAVENWOOD_SKIP_EXPECTED_FAILURE_STACK"
echo "RAVENWOOD_SKIP_BAD_TESTS=$RAVENWOOD_SKIP_BAD_TESTS"
echo "RAVENWOOD_MAX_ALLOWED_WARNINGS=$RAVENWOOD_MAX_ALLOWED_WARNINGS"
echo "RAVENWOOD_MAX_TEST_ALLOWED_WARNINGS=$RAVENWOOD_MAX_TEST_ALLOWED_WARNINGS"
echo "RAVENWOOD_ANDROID_LOG_TAGS=$RAVENWOOD_ANDROID_LOG_TAGS"
echo "RAVENWOOD_STAT_FILE_MARKER=$RAVENWOOD_STAT_FILE_MARKER"

# =========================================================

atest_opts+=(--class-level-report)

if (( use_ravenrunner )) ; then
    echo "** Running with Ravenrunner **"
    export ATEST="ravenrunner"
    atest_opts=() # Don't pass atest options.
fi

set +e # Do not exit even if the atest command fails
run $dry_run ${ATEST:-atest} "${core_opts[@]}" "${atest_opts[@]}" "${targets[@]}" "${extra_args[@]}"
rc=$?

if [[ "$(ls -A $RAVENWOOD_BUGREPORT_DIR >&1 )" != "" ]] ; then
    # If $RAVENWOOD_BUGREPORT_DIR contains any files, these are bugreports.
    # Show all of them in full paths.
    echo "Generated bugreports:"
    find $RAVENWOOD_BUGREPORT_DIR -type f | sort
fi

# Lastly, collect the stat files.
if [[ -n "$RAVENWOOD_STAT_FILE_MARKER" ]]; then
    run $dry_run ./collect-stat-files "$RAVENWOOD_STAT_FILE_MARKER" "${targets[@]}"
fi

exit $rc
