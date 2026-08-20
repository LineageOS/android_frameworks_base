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
#

"""Generates a combined Ravenwood API stats CSV from individual module stats CSVs.

This script aggregates hoststubgen API stats CSV files from framework-minus-apex,
services.core, and framework-modules. It prepends the jar short name and generation
timestamp columns to each row and optionally clears the reason column to reduce file size.
"""

import argparse
import csv
import datetime
import os
import sys
from typing import List, Optional, Sequence, Tuple


def parse_input_spec(spec: str) -> Tuple[str, str]:
    """Parses a key:path or key=path input specification."""
    if ":" in spec:
        short_name, path = spec.split(":", 1)
    elif "=" in spec:
        short_name, path = spec.split("=", 1)
    else:
        raise ValueError(
            f"Input specifier '{spec}' must be in the format <short_name>:<path> or <short_name>=<path>"
        )
    short_name = short_name.strip()
    path = path.strip()
    if not short_name or not path:
        raise ValueError(
            f"Input specifier '{spec}' must provide non-empty short name and path"
        )
    return short_name, path


def generate_stats_csv(
    inputs: Sequence[Tuple[str, str]],
    output_path: str,
    clear_reasons: bool,
    timestamp: Optional[str] = None,
) -> None:
    """Combines API stats CSV files into a single CSV.

    Args:
        inputs: List of (short_name, file_path) pairs to process.
        output_path: Destination CSV file path.
        clear_reasons: If True, empty the reason column to minimize CSV size.
        timestamp: Generation timestamp to prepend. If None, current ISO timestamp is used.
    """
    if timestamp is None:
        source_date_epoch = os.environ.get("SOURCE_DATE_EPOCH")
        if source_date_epoch is not None and source_date_epoch.isdigit():
            dt = datetime.datetime.fromtimestamp(int(source_date_epoch), datetime.timezone.utc)
            timestamp = dt.isoformat()
        else:
            timestamp = datetime.datetime.now().astimezone().isoformat(timespec="seconds")

    first_header: Optional[List[str]] = None

    with open(output_path, "w", newline="", encoding="utf-8") as out_file:
        writer = csv.writer(out_file, lineterminator="\n")

        for short_name, input_path in inputs:
            with open(input_path, "r", newline="", encoding="utf-8") as in_file:
                reader = csv.reader(in_file)
                try:
                    header = next(reader)
                except StopIteration:
                    continue

                if first_header is None:
                    first_header = header
                    out_header = ["JarShortName", "Generated Date"] + header
                    writer.writerow(out_header)
                elif header != first_header:
                    print(
                        f"Warning: Header in '{input_path}' differs from first header: {header} vs {first_header}",
                        file=sys.stderr,
                    )

                reason_idx: Optional[int] = None
                for idx, col in enumerate(header):
                    if col.strip().lower() == "reason":
                        reason_idx = idx
                        break

                for row in reader:
                    if clear_reasons and reason_idx is not None and len(row) > reason_idx:
                        row[reason_idx] = ""
                    out_row = [short_name, timestamp] + row
                    writer.writerow(out_row)


def parse_args(args: Sequence[str]) -> argparse.Namespace:
    """Parses command line arguments."""
    parser = argparse.ArgumentParser(description="Aggregate Ravenwood API stats CSVs.")
    parser.add_argument(
        "--input",
        dest="inputs",
        action="append",
        default=[],
        help="Input CSV in '<short_name>:<file_path>' format. Can be specified multiple times.",
    )
    parser.add_argument(
        "--input-f",
        dest="input_f",
        metavar="PATH",
        help="Input CSV for framework-minus-apex (short name 'f')",
    )
    parser.add_argument(
        "--input-sc",
        dest="input_sc",
        metavar="PATH",
        help="Input CSV for services.core (short name 'sc')",
    )
    parser.add_argument(
        "--input-fmod",
        dest="input_fmod",
        metavar="PATH",
        help="Input CSV for framework-modules (short name 'fmod')",
    )
    parser.add_argument(
        "-o",
        "--output",
        required=True,
        help="Output CSV file path",
    )

    group = parser.add_mutually_exclusive_group()
    group.add_argument(
        "--clear-reasons",
        dest="clear_reasons",
        action="store_true",
        default=True,
        help="Clear the reason column content to reduce file size (default: True)",
    )
    group.add_argument(
        "--keep-reasons",
        dest="clear_reasons",
        action="store_false",
        help="Keep the reason column content instead of clearing it",
    )

    parser.add_argument(
        "--timestamp",
        default=None,
        help="Override generation timestamp in output CSV",
    )
    return parser.parse_args(args)


def main(argv: Sequence[str]) -> None:
    """Entry point for the stats generator script."""
    opts = parse_args(argv)

    input_list: List[Tuple[str, str]] = []

    if opts.input_f:
        input_list.append(("f", opts.input_f))
    if opts.input_sc:
        input_list.append(("sc", opts.input_sc))
    if opts.input_fmod:
        input_list.append(("fmod", opts.input_fmod))

    for item in opts.inputs:
        input_list.append(parse_input_spec(item))

    if not input_list:
        sys.exit("Error: No input files specified.")

    generate_stats_csv(
        inputs=input_list,
        output_path=opts.output,
        clear_reasons=opts.clear_reasons,
        timestamp=opts.timestamp,
    )


if __name__ == "__main__":
    main(sys.argv[1:])
