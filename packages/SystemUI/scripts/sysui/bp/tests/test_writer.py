import pathlib
import unittest

from ..parser import (
    parse, Addition, BlockComment, BlankLine, Bool,
    EndComment, Integer, List, Map, Module, Property, String,
    Variable, VariableAppend
)
from ..writer import (
    write
)

class TestWrite(unittest.TestCase):
    def setUp(self):
        self.maxDiff = None

    def test_GoodAndroidBp(self):
        parsed_data = parse("test_data/Good-Android-bp")
        result = write(parsed_data)
        golden = pathlib.Path("test_data/Good-Rewritten-Android-bp").read_text()

        self.assertEqual(result, golden)

    def test_CommentsAndroidBp(self):
        parsed_data = parse("test_data/Comments-Android-bp")
        result = write(parsed_data)
        golden = pathlib.Path("test_data/Comments-Rewritten-Android-bp").read_text()

        self.assertEqual(result, golden)

if __name__ == "__main__":
    unittest.main()
