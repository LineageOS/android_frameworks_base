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
            parser.Module("rule_a", [
                ("prop_string", parser.String("foo")),
                ("prop_bool", parser.Bool(True)),
                ("prop_int", parser.Integer(1245)),
                ("prop_list", parser.List([parser.String("a"), parser.String("b")])),
                ("prop_map", parser.Map(OrderedDict([
                    ("c", parser.String("bar")),
                    ("d", parser.Bool(False)),
                    ("e", parser.Integer(3)),
                    ("f", parser.List([parser.String("baz")])),
                    ("g", parser.Map(OrderedDict([("h", parser.String("i"))])))
                ]))),
                ("prop_addition", parser.String(parser.Addition([
                    parser.String("abra"),
                    parser.String("ca"),
                    parser.String("dabra")
                ])))
            ]),
            parser.Module("rule_a"),
            parser.Module("rule_b", [
                ("another_prop", parser.Bool(False))
            ]),
        ]
        self.assertEqual(result, expected)

    def test_parseVariables(self):
        self.maxDiff = None
        result = parser.parse("test_data/Variables-Android-bp")

        v_a = parser.Variable("a", parser.String("foo"))
        va_a = parser.VariableAppend("a", parser.String("bar"))
        v_b = parser.Variable("b", parser.Variable("a"))

        expected = [
            v_a,
            va_a,
            v_b,
            parser.Module("rule", [
                ("p", parser.Variable("b")),
                ("u", parser.Variable("unresolved"))
            ])
        ]
        self.assertEqual(result, expected)

    def test_Addition(self):
        self.maxDiff = None
        result = parser.parse("test_data/Addition-Android-bp")

        v_s = parser.Variable(
            "s", parser.String(parser.Addition([parser.String("a"), parser.String("b")])))
        v_i = parser.Variable(
            "i", parser.Integer(parser.Addition([parser.Integer(1), parser.Integer(2)])))
        v_l = parser.Variable("l", parser.List(parser.Addition([
            parser.List([parser.String("a")]),
            parser.List([parser.String("b")])
        ])))
        v_m = parser.Variable("m", parser.Map(parser.Addition([
            parser.Map(OrderedDict([("a", parser.String("b"))])),
            parser.Map(OrderedDict([("c", parser.String("d"))]))
        ])))

        expected = [
            v_s,
            v_i,
            v_l,
            v_m,
            parser.Module("rule", [
                ("str", parser.String(parser.Addition([parser.Variable("s"), parser.String("c")]))),
                ("int", parser.Integer(parser.Addition([parser.Variable("i"), parser.Integer(3)]))),
                ("lst", parser.List(parser.Addition([parser.Variable("l"), parser.List([parser.String("c")])]))),
                ("map", parser.Map(
                    parser.Addition([parser.Variable("m"), parser.Map(OrderedDict([("e", parser.String("f"))]))]))
                 ),
            ])
        ]
        self.assertEqual(result, expected)

if __name__ == "__main__":
    unittest.main()
