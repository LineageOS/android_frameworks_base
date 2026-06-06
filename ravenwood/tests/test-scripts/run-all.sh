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

set -e

cd $(dirname "$0")
. ./common.sh

num_tests=0
num_failure=0
failed_tests=()

last_test=""

fail() {
    num_failure=$(( $num_failure + 1 ))
    failed_tests+=("$last_test")
    red "FAILED: "
    echo "$last_test"
}

# Discover all tests and run them
for test in t/*.sh; do
    last_test=$test
    num_tests=$(( $num_tests + 1 ))

    echo "Running: $test"

    bash $test || fail
done

# Print summary
echo "All tests finished."
if (( $num_failure == 0 )) ; then
    green "ALL TESTS PASSED\n"
    exit 0
fi

for failed in "${failed_tests[@]}"; do
    red "Failed test: "
    echo "$failed"
done
red "$num_failure / $num_tests TEST(S) FAILED\n"
exit 1

