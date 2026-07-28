#!/bin/bash

set -e

cd "$(dirname "$0")"

function run() {
    echo "Running:" "$@" 1>&2
    "$@"
}

atest ravenrunner-test
./test/manual/ravenrunner-tests.sh
./test/comparingtest/compare-test.sh