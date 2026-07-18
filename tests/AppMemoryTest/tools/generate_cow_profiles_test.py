#!/usr/bin/env python3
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

import os
import tempfile
import unittest
try:
    from generate_cow_profiles import load_cow_map
except ImportError:
    from tools.generate_cow_profiles import load_cow_map


class TestGenerateCowProfiles(unittest.TestCase):

    def test_load_cow_map(self) -> None:
        content = (
            "0x7f001000 0\n"
            "0x7f002000 1\n"
            "0x7f003000 8\n"
            "0x7f004000 9\n"
            "0x7f005000 512\n"
            "invalid line\n"
        )
        with tempfile.NamedTemporaryFile("w+", delete=False) as f:
            f.write(content)
            f.flush()
            tmp_path = f.name

        try:
            redundant, mostly_redundant = load_cow_map(tmp_path)
            self.assertIn(0x7f001000, redundant)
            self.assertNotIn(0x7f001000, mostly_redundant)

            self.assertIn(0x7f002000, mostly_redundant)
            self.assertIn(0x7f003000, mostly_redundant)

            self.assertNotIn(0x7f004000, redundant)
            self.assertNotIn(0x7f004000, mostly_redundant)

            self.assertNotIn(0x7f005000, redundant)
            self.assertNotIn(0x7f005000, mostly_redundant)
        finally:
            os.remove(tmp_path)

    def test_load_cow_map_nonexistent_file(self) -> None:
        redundant, mostly_redundant = load_cow_map("/nonexistent/path/cow_map.txt")
        self.assertEqual(len(redundant), 0)
        self.assertEqual(len(mostly_redundant), 0)


if __name__ == "__main__":
    unittest.main()
