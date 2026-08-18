#!/usr/bin/env python3
#
# Copyright (C) 2025 The Android Open Source Project
#
# Licensed under the Apache License, Version 2.0 (the "License");
# you may not use this file except in compliance with the License.
# You may obtain a copy of the License at
#
#   http://www.apache.org/licenses/LICENSE-2.0
#
# Unless required by applicable law or agreed to in writing, software
# distributed under the License is distributed on an "AS IS" BASIS,
# WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
# See the License for the specific language governing permissions and
# limitations under the License.

"""Tool to sort sections delimited by `go/keep-` `sorted` directives.

Usage:
$ python sort-annotation-allowlist.py [file ...]

If no file arguments are specified, it defaults to
`frameworks/base/ravenwood/texts/ravenwood-annotation-allowed-classes.txt`.
"""

import os
import pathlib
import sys
from typing import List, Sequence


KEEP_SORTED_START = "go/keep-sorted start"
KEEP_SORTED_END = "go/keep-sorted end"


def sort_keep_sorted_sections(lines: Sequence[str]) -> List[str]:
    """Sort sections delimited by keep_sorted directives.

    Content outside of keep_sorted blocks is preserved as-is.
    Within each block, empty lines are stripped, duplicate entries are removed,
    and the remaining entries are sorted alphabetically.

    Args:
        lines: The lines of the input file.

    Returns:
        The processed lines with sorted sections.

    Raises:
        ValueError: If a block directive is unclosed or nested,
            or if an end directive occurs without a matching start.
    """
    result: List[str] = []
    in_block = False
    block_lines: List[str] = []

    for line_num, line in enumerate(lines, start=1):
        if KEEP_SORTED_START in line:
            if in_block:
                raise ValueError(
                    f"Line {line_num}: Nested or unclosed '{KEEP_SORTED_START}'"
                )
            in_block = True
            block_lines = []
            result.append(line)
        elif KEEP_SORTED_END in line:
            if not in_block:
                raise ValueError(
                    f"Line {line_num}: Found '{KEEP_SORTED_END}' without"
                    f" matching '{KEEP_SORTED_START}'"
                )
            # Deduplicate and sort non-empty stripped entries
            unique_entries = sorted({
                stripped for entry in block_lines if (stripped := entry.strip())
            })
            for entry in unique_entries:
                result.append(f"{entry}\n")
            result.append(line)
            in_block = False
        elif in_block:
            block_lines.append(line)
        else:
            result.append(line)

    if in_block:
        raise ValueError(
            f"Unclosed '{KEEP_SORTED_START}' block reached end of file"
        )

    return result


def get_default_allowlist_file() -> pathlib.Path:
    """Return the default path to ravenwood-annotation-allowed-classes.txt."""
    script_dir = pathlib.Path(__file__).resolve().parent
    return (
        script_dir.parent / "texts" / "ravenwood-annotation-allowed-classes.txt"
    )


def process_file(file_path: pathlib.Path) -> None:
    """Read, sort keep-sorted sections, and overwrite the target file."""
    if not file_path.exists():
        raise FileNotFoundError(f"Target file not found: {file_path}")

    with open(file_path, "r", encoding="utf-8") as f:
        lines = f.readlines()

    updated_lines = sort_keep_sorted_sections(lines)

    output_tmp = file_path.with_name(f"{file_path.name}.tmp")
    with open(output_tmp, "w", encoding="utf-8") as f:
        f.writelines(updated_lines)

    os.replace(output_tmp, file_path)


def main(args: Sequence[str]) -> int:
    """Main entry point."""
    if args:
        target_files = [pathlib.Path(arg) for arg in args]
    else:
        target_files = [get_default_allowlist_file()]

    for target_file in target_files:
        try:
            process_file(target_file)
        except Exception as e:
            print(f"Error processing {target_file}: {e}", file=sys.stderr)
            return 1

    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
