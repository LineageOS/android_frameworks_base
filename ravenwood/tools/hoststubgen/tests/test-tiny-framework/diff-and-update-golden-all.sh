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

# Run diff-and-update-golden.sh for all 3 modes.

CDIR="${0%/*}"
if [[ "$CDIR" != "" ]]; then
  cd "$CDIR"
fi

status=0
for mode in "default:golden-output:tiny-framework-dump-test" \
            "keep:golden-output-keep:tiny-framework-dump-default-keep-test" \
            "throw:golden-output-throw:tiny-framework-dump-default-throw-test"; do
  IFS=":" read -r name gdir tname <<< "$mode"
  echo "### Running for $name ###"
  GOLDEN_DIR=$gdir TEST_NAME=$tname ./diff-and-update-golden.sh "$@"
  ret=$?
  if (( $ret > $status )); then
    status=$ret
  fi
done
exit $status
