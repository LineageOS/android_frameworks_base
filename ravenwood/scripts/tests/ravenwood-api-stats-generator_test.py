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

"""Unit tests for ravenwood-api-stats-generator.py."""

import csv
import importlib
import io
import os
import pathlib
import sys
import tempfile
import unittest
from unittest import mock


# Add parent directory to sys.path to import ravenwood-api-stats-generator
parent_dir = str(pathlib.Path(__file__).parent.parent.resolve())
if parent_dir not in sys.path:
    sys.path.insert(0, parent_dir)

generator_module = importlib.import_module("ravenwood-api-stats-generator")
parse_input_spec = generator_module.parse_input_spec
generate_stats_csv = generator_module.generate_stats_csv
parse_args = generator_module.parse_args
main = generator_module.main


class TestRavenwoodApiStatsGenerator(unittest.TestCase):
    """Test suite for Ravenwood API stats CSV generator script."""

    def test_parse_input_spec_colon(self) -> None:
        short_name, path = parse_input_spec("f:path/to/framework.csv")
        self.assertEqual(short_name, "f")
        self.assertEqual(path, "path/to/framework.csv")

    def test_parse_input_spec_equals(self) -> None:
        short_name, path = parse_input_spec("sc=path/to/services.core.csv")
        self.assertEqual(short_name, "sc")
        self.assertEqual(path, "path/to/services.core.csv")

    def test_parse_input_spec_invalid(self) -> None:
        with self.assertRaises(ValueError):
            parse_input_spec("invalid_spec_without_delimiter")
        with self.assertRaises(ValueError):
            parse_input_spec(":missing_short_name.csv")
        with self.assertRaises(ValueError):
            parse_input_spec("f:")

    def test_generate_stats_csv_clear_reasons(self) -> None:
        csv1_content = (
            "PackageName,ClassName,MethodName,Policy,Reason,Supported\n"
            "android.os,Bundle,<init>,Keep,Class keep rule,1\n"
        )
        csv2_content = (
            "PackageName,ClassName,MethodName,Policy,Reason,Supported\n"
            "com.android.server,Am,<init>,Keep,Server keep rule,1\n"
        )

        with tempfile.TemporaryDirectory() as temp_dir:
            in1_path = os.path.join(temp_dir, "in1.csv")
            in2_path = os.path.join(temp_dir, "in2.csv")
            out_path = os.path.join(temp_dir, "out.csv")

            with open(in1_path, "w", encoding="utf-8") as f:
                f.write(csv1_content)
            with open(in2_path, "w", encoding="utf-8") as f:
                f.write(csv2_content)

            generate_stats_csv(
                inputs=[("f", in1_path), ("sc", in2_path)],
                output_path=out_path,
                clear_reasons=True,
                timestamp="2026-08-19T12:00:00+00:00",
            )

            with open(out_path, "r", newline="", encoding="utf-8") as f:
                rows = list(csv.reader(f))

            expected_rows = [
                ["JarShortName", "Generated Date", "PackageName", "ClassName", "MethodName", "Policy", "Reason", "Supported"],
                ["f", "2026-08-19T12:00:00+00:00", "android.os", "Bundle", "<init>", "Keep", "", "1"],
                ["sc", "2026-08-19T12:00:00+00:00", "com.android.server", "Am", "<init>", "Keep", "", "1"],
            ]
            self.assertEqual(rows, expected_rows)

    def test_generate_stats_csv_keep_reasons(self) -> None:
        csv_content = (
            "PackageName,ClassName,MethodName,Policy,Reason,Supported\n"
            "android.os,Bundle,<init>,Keep,Class keep rule,1\n"
        )

        with tempfile.TemporaryDirectory() as temp_dir:
            in_path = os.path.join(temp_dir, "in.csv")
            out_path = os.path.join(temp_dir, "out.csv")

            with open(in_path, "w", encoding="utf-8") as f:
                f.write(csv_content)

            generate_stats_csv(
                inputs=[("f", in_path)],
                output_path=out_path,
                clear_reasons=False,
                timestamp="2026-08-19T12:00:00+00:00",
            )

            with open(out_path, "r", newline="", encoding="utf-8") as f:
                rows = list(csv.reader(f))

            expected_rows = [
                ["JarShortName", "Generated Date", "PackageName", "ClassName", "MethodName", "Policy", "Reason", "Supported"],
                ["f", "2026-08-19T12:00:00+00:00", "android.os", "Bundle", "<init>", "Keep", "Class keep rule", "1"],
            ]
            self.assertEqual(rows, expected_rows)

    def test_generate_stats_csv_no_reason_column(self) -> None:
        csv_content = (
            "PackageName,ClassName,Supported\n"
            "android.os,Bundle,1\n"
        )

        with tempfile.TemporaryDirectory() as temp_dir:
            in_path = os.path.join(temp_dir, "in.csv")
            out_path = os.path.join(temp_dir, "out.csv")

            with open(in_path, "w", encoding="utf-8") as f:
                f.write(csv_content)

            generate_stats_csv(
                inputs=[("f", in_path)],
                output_path=out_path,
                clear_reasons=True,
                timestamp="2026-08-19T12:00:00+00:00",
            )

            with open(out_path, "r", newline="", encoding="utf-8") as f:
                rows = list(csv.reader(f))

            expected_rows = [
                ["JarShortName", "Generated Date", "PackageName", "ClassName", "Supported"],
                ["f", "2026-08-19T12:00:00+00:00", "android.os", "Bundle", "1"],
            ]
            self.assertEqual(rows, expected_rows)

    def test_source_date_epoch(self) -> None:
        csv_content = "PackageName,ClassName\nandroid,Manifest\n"

        with tempfile.TemporaryDirectory() as temp_dir:
            in_path = os.path.join(temp_dir, "in.csv")
            out_path = os.path.join(temp_dir, "out.csv")

            with open(in_path, "w", encoding="utf-8") as f:
                f.write(csv_content)

            with mock.patch.dict(os.environ, {"SOURCE_DATE_EPOCH": "1700000000"}):
                generate_stats_csv(
                    inputs=[("f", in_path)],
                    output_path=out_path,
                    clear_reasons=True,
                    timestamp=None,
                )

            with open(out_path, "r", newline="", encoding="utf-8") as f:
                rows = list(csv.reader(f))

            self.assertEqual(rows[1][0], "f")
            self.assertEqual(rows[1][1], "2023-11-14T22:13:20+00:00")

    def test_empty_input_file(self) -> None:
        csv_content = "PackageName,ClassName\nandroid,Manifest\n"

        with tempfile.TemporaryDirectory() as temp_dir:
            in_empty = os.path.join(temp_dir, "empty.csv")
            in_valid = os.path.join(temp_dir, "valid.csv")
            out_path = os.path.join(temp_dir, "out.csv")

            with open(in_empty, "w", encoding="utf-8") as f:
                f.write("")
            with open(in_valid, "w", encoding="utf-8") as f:
                f.write(csv_content)

            generate_stats_csv(
                inputs=[("empty", in_empty), ("valid", in_valid)],
                output_path=out_path,
                clear_reasons=True,
                timestamp="2026-08-19T12:00:00+00:00",
            )

            with open(out_path, "r", newline="", encoding="utf-8") as f:
                rows = list(csv.reader(f))

            expected_rows = [
                ["JarShortName", "Generated Date", "PackageName", "ClassName"],
                ["valid", "2026-08-19T12:00:00+00:00", "android", "Manifest"],
            ]
            self.assertEqual(rows, expected_rows)

    def test_all_inputs_empty(self) -> None:
        with tempfile.TemporaryDirectory() as temp_dir:
            in_empty1 = os.path.join(temp_dir, "empty1.csv")
            in_empty2 = os.path.join(temp_dir, "empty2.csv")
            out_path = os.path.join(temp_dir, "out.csv")

            with open(in_empty1, "w", encoding="utf-8") as f:
                f.write("")
            with open(in_empty2, "w", encoding="utf-8") as f:
                f.write("")

            generate_stats_csv(
                inputs=[("e1", in_empty1), ("e2", in_empty2)],
                output_path=out_path,
                clear_reasons=True,
                timestamp="2026-08-19T12:00:00+00:00",
            )

            with open(out_path, "r", newline="", encoding="utf-8") as f:
                rows = list(csv.reader(f))

            self.assertEqual(rows, [])

    def test_header_mismatch_warning(self) -> None:
        csv1_content = "ColA,ColB\n1,2\n"
        csv2_content = "ColA,ColC\n3,4\n"

        with tempfile.TemporaryDirectory() as temp_dir:
            in1_path = os.path.join(temp_dir, "in1.csv")
            in2_path = os.path.join(temp_dir, "in2.csv")
            out_path = os.path.join(temp_dir, "out.csv")

            with open(in1_path, "w", encoding="utf-8") as f:
                f.write(csv1_content)
            with open(in2_path, "w", encoding="utf-8") as f:
                f.write(csv2_content)

            stderr_capture = io.StringIO()
            with mock.patch("sys.stderr", stderr_capture):
                generate_stats_csv(
                    inputs=[("f1", in1_path), ("f2", in2_path)],
                    output_path=out_path,
                    clear_reasons=True,
                    timestamp="2026-08-19T12:00:00+00:00",
                )

            self.assertIn("Warning: Header in", stderr_capture.getvalue())

    def test_main_cli_execution(self) -> None:
        csv1_content = "PackageName,ClassName,Reason\nandroid,Manifest,KeepReason\n"
        csv2_content = "PackageName,ClassName,Reason\nandroid.app,Activity,ActivityReason\n"
        csv3_content = "PackageName,ClassName,Reason\nandroid.view,View,ViewReason\n"
        csv4_content = "PackageName,ClassName,Reason\nandroid.widget,Button,ButtonReason\n"

        with tempfile.TemporaryDirectory() as temp_dir:
            in1_path = os.path.join(temp_dir, "f.csv")
            in2_path = os.path.join(temp_dir, "sc.csv")
            in3_path = os.path.join(temp_dir, "fmod.csv")
            in4_path = os.path.join(temp_dir, "custom.csv")
            out_path = os.path.join(temp_dir, "out.csv")

            with open(in1_path, "w", encoding="utf-8") as f:
                f.write(csv1_content)
            with open(in2_path, "w", encoding="utf-8") as f:
                f.write(csv2_content)
            with open(in3_path, "w", encoding="utf-8") as f:
                f.write(csv3_content)
            with open(in4_path, "w", encoding="utf-8") as f:
                f.write(csv4_content)

            argv = [
                "--input-f", in1_path,
                "--input-sc", in2_path,
                "--input-fmod", in3_path,
                "--input", f"custom:{in4_path}",
                "-o", out_path,
                "--timestamp", "2026-08-19T00:00:00+00:00",
            ]
            main(argv)

            with open(out_path, "r", newline="", encoding="utf-8") as f:
                rows = list(csv.reader(f))

            self.assertEqual(len(rows), 5)  # 1 header + 4 data rows
            self.assertEqual(rows[0], ["JarShortName", "Generated Date", "PackageName", "ClassName", "Reason"])
            self.assertEqual(rows[1], ["f", "2026-08-19T00:00:00+00:00", "android", "Manifest", ""])
            self.assertEqual(rows[2], ["sc", "2026-08-19T00:00:00+00:00", "android.app", "Activity", ""])
            self.assertEqual(rows[3], ["fmod", "2026-08-19T00:00:00+00:00", "android.view", "View", ""])
            self.assertEqual(rows[4], ["custom", "2026-08-19T00:00:00+00:00", "android.widget", "Button", ""])

    def test_main_cli_keep_reasons(self) -> None:
        csv_content = "PackageName,ClassName,Reason\nandroid,Manifest,KeepReason\n"

        with tempfile.TemporaryDirectory() as temp_dir:
            in_path = os.path.join(temp_dir, "f.csv")
            out_path = os.path.join(temp_dir, "out.csv")

            with open(in_path, "w", encoding="utf-8") as f:
                f.write(csv_content)

            argv = [
                "--input", f"f:{in_path}",
                "-o", out_path,
                "--keep-reasons",
                "--timestamp", "2026-08-19T00:00:00+00:00",
            ]
            main(argv)

            with open(out_path, "r", newline="", encoding="utf-8") as f:
                rows = list(csv.reader(f))

            self.assertEqual(rows[1], ["f", "2026-08-19T00:00:00+00:00", "android", "Manifest", "KeepReason"])

    def test_main_cli_no_inputs_error(self) -> None:
        with self.assertRaises(SystemExit):
            main(["-o", "dummy.csv"])


if __name__ == "__main__":
    unittest.main()
