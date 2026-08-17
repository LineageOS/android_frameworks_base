# Copyright (C) 2026 The Android Open Source Project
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

"""Unit tests for sort-annotation-allowlist.py."""

import importlib
import pathlib
import sys
import tempfile
import unittest
from typing import List

# Add parent directory to sys.path to import sort-annotation-allowlist
parent_dir = str(pathlib.Path(__file__).parent.parent.resolve())
if parent_dir not in sys.path:
  sys.path.insert(0, parent_dir)

sort_module = importlib.import_module("sort-annotation-allowlist")
sort_keep_sorted_sections = sort_module.sort_keep_sorted_sections
process_file = sort_module.process_file
main = sort_module.main


START_MARKER = "# " + "go/keep-sorted start\n"
END_MARKER = "# " + "go/keep-sorted end\n"


class TestSortAnnotationAllowlist(unittest.TestCase):

  def test_single_section_sorting_and_deduplication(self) -> None:
    input_lines: List[str] = [
        "# Header\n",
        START_MARKER,
        "zebra\n",
        "apple\n",
        "\n",
        "banana\n",
        "apple\n",
        "  banana  \n",
        END_MARKER,
        "# Footer\n",
    ]
    expected: List[str] = [
        "# Header\n",
        START_MARKER,
        "apple\n",
        "banana\n",
        "zebra\n",
        END_MARKER,
        "# Footer\n",
    ]
    self.assertEqual(sort_keep_sorted_sections(input_lines), expected)

  def test_multiple_sections(self) -> None:
    input_lines: List[str] = [
        "# Header\n",
        "# Section 1\n",
        START_MARKER,
        "pkg.c\n",
        "pkg.a\n",
        END_MARKER,
        "\n",
        "# Section 2\n",
        START_MARKER,
        "com.z\n",
        "com.b\n",
        END_MARKER,
    ]
    expected: List[str] = [
        "# Header\n",
        "# Section 1\n",
        START_MARKER,
        "pkg.a\n",
        "pkg.c\n",
        END_MARKER,
        "\n",
        "# Section 2\n",
        START_MARKER,
        "com.b\n",
        "com.z\n",
        END_MARKER,
    ]
    self.assertEqual(sort_keep_sorted_sections(input_lines), expected)

  def test_inline_comments_preserved(self) -> None:
    input_lines: List[str] = [
        START_MARKER,
        "com.foo.Beta # comment 2\n",
        "com.foo.Alpha # comment 1\n",
        END_MARKER,
    ]
    expected: List[str] = [
        START_MARKER,
        "com.foo.Alpha # comment 1\n",
        "com.foo.Beta # comment 2\n",
        END_MARKER,
    ]
    self.assertEqual(sort_keep_sorted_sections(input_lines), expected)

  def test_no_keep_sorted_block(self) -> None:
    input_lines: List[str] = [
        "# Just a normal file\n",
        "some line\n",
    ]
    self.assertEqual(sort_keep_sorted_sections(input_lines), input_lines)

  def test_error_unclosed_block(self) -> None:
    input_lines: List[str] = [
        START_MARKER,
        "item1\n",
    ]
    with self.assertRaises(ValueError):
      sort_keep_sorted_sections(input_lines)

  def test_error_nested_block(self) -> None:
    input_lines: List[str] = [
        START_MARKER,
        "item1\n",
        START_MARKER,
        "item2\n",
        END_MARKER,
    ]
    with self.assertRaises(ValueError):
      sort_keep_sorted_sections(input_lines)

  def test_error_unexpected_end(self) -> None:
    input_lines: List[str] = [
        "item1\n",
        END_MARKER,
    ]
    with self.assertRaises(ValueError):
      sort_keep_sorted_sections(input_lines)

  def test_process_file(self) -> None:
    with tempfile.TemporaryDirectory() as tmpdir:
      test_file = pathlib.Path(tmpdir) / "test.txt"
      test_file.write_text(
          f"# Header\n{START_MARKER}b\na\n{END_MARKER}",
          encoding="utf-8",
      )
      process_file(test_file)
      content = test_file.read_text(encoding="utf-8")
      expected = f"# Header\n{START_MARKER}a\nb\n{END_MARKER}"
      self.assertEqual(content, expected)

  def test_main_multiple_files(self) -> None:
    with tempfile.TemporaryDirectory() as tmpdir:
      file1 = pathlib.Path(tmpdir) / "f1.txt"
      file2 = pathlib.Path(tmpdir) / "f2.txt"
      file1.write_text(
          f"{START_MARKER}y\nx\n{END_MARKER}",
          encoding="utf-8",
      )
      file2.write_text(
          f"{START_MARKER}2\n1\n{END_MARKER}",
          encoding="utf-8",
      )
      rc = main([str(file1), str(file2)])
      self.assertEqual(rc, 0)
      self.assertEqual(
          file1.read_text(encoding="utf-8"),
          f"{START_MARKER}x\ny\n{END_MARKER}",
      )
      self.assertEqual(
          file2.read_text(encoding="utf-8"),
          f"{START_MARKER}1\n2\n{END_MARKER}",
      )


if __name__ == "__main__":
  unittest.main()
