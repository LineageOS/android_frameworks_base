#!/bin/bash
#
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

set -e

PACKAGE_NAME="com.android.dataleakprevention.tests"
SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ASSETS_DIR="${SCRIPT_DIR}/assets"

echo "Syncing screenshot goldens into ${ASSETS_DIR}..."

# Remove previous golden files in assets directory so unused screenshots don't accumulate
rm -rf "${ASSETS_DIR}"
mkdir -p "${ASSETS_DIR}"

count=0
for u in 0 10; do
  files=$(adb shell "ls /data/user/${u}/${PACKAGE_NAME}/files/dataleakprevention_screenshots/*_actual_*.png 2>/dev/null" | tr -d '\r')
  for f in $files; do
    [ -z "$f" ] && continue
    # Extract filename after '_actual_'
    base=$(basename "$f" | sed 's/.*_actual_//')
    device=$(echo "$base" | cut -d_ -f1)
    rel_path=$(echo "$base" | sed "s/^${device}_//")

    mkdir -p "${ASSETS_DIR}/${device}"
    echo "  Pulling $(basename "$f") -> ${device}/${rel_path}"
    adb pull "$f" "${ASSETS_DIR}/${device}/${rel_path}" >/dev/null
    count=$((count + 1))
  done
done

echo "Successfully updated $count golden screenshot(s)."
