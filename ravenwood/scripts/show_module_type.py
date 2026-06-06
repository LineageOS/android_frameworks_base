#!/usr/bin/env python3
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
import sys
import mmap
import os
import json
import re

# See show_module_type.md for details.
# When making changes to this script, make sure
# ./is-ravenwood-test_test.sh passes.

# Pre-compile regex for efficiency
key_suffix_re = re.compile(rb'\s*:\s*\{')
module_type_re = re.compile(rb'"module_type"\s*:\s*"([^"]+)"')

def main():
    if len(sys.argv) < 3:
        print("Usage: show_module_type.py <json_file> <module_name>", file=sys.stderr)
        sys.exit(1)

    json_file = sys.argv[1]
    target_name = sys.argv[2]

    # Use json.dumps to properly escape the module name for a JSON key
    target_key_json = json.dumps(target_name).encode('utf-8')
    mt_key = b'"module_type"'

    try:
        with open(json_file, 'rb') as f:
            file_size = os.path.getsize(json_file)
            if file_size == 0:
                print(f"Error: File '{json_file}' is empty.", file=sys.stderr)
                sys.exit(1)

            with mmap.mmap(f.fileno(), 0, access=mmap.ACCESS_READ) as mm:
                # Find the target key string
                pos = mm.find(target_key_json)
                while pos != -1:
                    # Check context to ensure it's likely a key.
                    # It should be preceded by {, ,, or whitespace.
                    is_key = False
                    if pos == 0:
                        is_key = True
                    else:
                        prev_char = mm[pos-1:pos]
                        if prev_char in (b'{', b',', b'\t', b'\n', b' '):
                            is_key = True

                    if is_key:
                        # Look ahead for : and {
                        # We read a small chunk to check the structure
                        search_limit = min(pos + 1024, file_size)
                        lookahead = mm[pos + len(target_key_json) : search_limit]

                        # Find first non-whitespace after the key
                        match = key_suffix_re.match(lookahead)
                        if match:
                            # It's a match! Now find "module_type" within this object.
                            # We search for "module_type" followed by a colon and the value.
                            object_pos = pos + len(target_key_json) + match.end()

                            # Read a larger chunk to find module_type
                            # Soong objects aren't usually huge, 32KB should be plenty.
                            chunk_size = 32768
                            chunk = mm[object_pos : min(object_pos + chunk_size, file_size)]

                            mt_match = module_type_re.search(chunk)
                            if mt_match:
                                print(mt_match.group(1).decode('utf-8'))
                                return
                            else:
                                # If not in first 32KB, could be a very large entry.
                                # But Soong deps are usually compact.
                                pass

                    # Look for the next occurrence if this one wasn't it
                    pos = mm.find(target_key_json, pos + 1)

    except FileNotFoundError:
        print(f"Error: File '{json_file}' not found.", file=sys.stderr)
        sys.exit(1)
    except Exception as e:
        print(f"Error: {e}", file=sys.stderr)
        sys.exit(1)

    print(f"Module '{target_name}' not found.", file=sys.stderr)
    sys.exit(1)

if __name__ == "__main__":
    main()
