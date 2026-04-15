import os
import pathlib
import sys
import traceback
import unittest
from collections import OrderedDict

from ..parser import (
    parse, parse_multiple, EndComment, BlockComment, BlankLine,
    Module, Property, String, Bool, Integer, List, Map,
    Addition, Variable, VariableAppend
)
from ..writer import (
    write
)

DEFAULT_PATH = "."

class TestWrite(unittest.TestCase):
    def setUp(self):
        self.maxDiff = None

    def test_GoodAndroidBp(self):
        parsed_data = parse("test_data/Good-Android-bp")
        result = write(parsed_data)
        golden = pathlib.Path("test_data/Good-Rewritten-Android-bp").read_text()

        self.assertEqual(result, golden)

    @unittest.skip("TODO: Writer does not handle inline comments yet.")
    def test_CommentsAndroidBp(self):
        parsed_data = parse("test_data/Comments-Android-bp")
        result = write(parsed_data)
        golden = pathlib.Path("test_data/Comments-Rewritten-Android-bp").read_text()

        self.assertEqual(result, golden)

if __name__ == "__main__":
    unittest.main()
