import os
import sys
import traceback
import unittest
from collections import OrderedDict

from . import locate
from . import parser

DEFAULT_PATH = "."

class TestParseAll(unittest.TestCase):
    def test_locateAll(self):
        bp_files = locate.find_bp_files(DEFAULT_PATH)
        self.assertGreater(len(bp_files), 0)

    def test_parseAll(self):
        bp_files = locate.find_bp_files(DEFAULT_PATH)
        try:
            parser.parse_multiple(bp_files)
        except RuntimeError as e:
            self.fail(
                "Failed to parse SystemUI's Android.bp files:\n" +
                "\n".join(traceback.format_exception(e))
            )

    def test_parseFail(self):
        with self.assertRaises(RuntimeError):
            parser.parse_multiple(["test_data/Bad-Android-bp"])

    def test_parseTypes(self):
        self.maxDiff = None
        result = parser.parse("test_data/Good-Android-bp")
        expected = [
            OrderedDict([
                ("module_type", "rule_a"),
                ("prop_string", "foo"),
                ("prop_bool", True),
                ("prop_int", 1245),
                ("prop_list", ["a", "b"]),
                ("prop_map", OrderedDict([
                    ("c", "bar"),
                    ("d", False),
                    ("e", 3),
                    ("f", ["baz"]),
                    ("g", OrderedDict([("h", "i")]))
                ])),
                ("prop_addition", "abracadabra")
            ]),
            OrderedDict([
                ("module_type", "rule_a"),
            ]),
            OrderedDict([
                ("module_type", "rule_b"),
                ("another_prop", False)
            ]),
        ]
        self.assertEqual(result, expected)

if __name__ == "__main__":
    unittest.main()
