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
            parser.EndComment("// This file is designed to nominally be an Android.bp file,"),
            parser.EndComment("// but we don't want it treated as one by the larger Android infrastructure."),
            parser.EndComment("// We just want to ensure we can parse it."),
            parser.BlankLine(),
            parser.Module("rule_a", [
                parser.Property("prop_string", parser.String("foo")),
                parser.Property("prop_bool", parser.Bool(True)),
                parser.Property("prop_int", parser.Integer(1245)),
                parser.Property("prop_list", parser.List([parser.String("a"), parser.String("b")])),
                parser.Property("prop_map", parser.Map([
                    parser.Property("c", parser.String("bar")),
                    parser.Property("d", parser.Bool(False)),
                    parser.Property("e", parser.Integer(3)),
                    parser.Property("f", parser.List([parser.String("baz")])),
                    parser.Property("g", parser.Map([parser.Property("h", parser.String("i"))]))
                ])),
                parser.Property("prop_addition", parser.String(parser.Addition([
                    parser.String("abra"),
                    parser.String("ca"),
                    parser.String("dabra")
                ])))
            ]),
            parser.BlankLine(),
            parser.Module("rule_a", []),
            parser.BlankLine(),
            parser.Module("rule_b", [
                parser.Property("another_prop", parser.Bool(False))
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
                parser.Property("p", parser.Variable("b")),
                parser.Property("u", parser.Variable("unresolved"))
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
        v_l = parser.Variable("l", parser.List(parser.Addition([parser.List([parser.String("a")]), parser.List([parser.String("b")])])))
        v_m = parser.Variable("m", parser.Map(parser.Addition([parser.Map([parser.Property("a", parser.String("b"))]), parser.Map([parser.Property("c", parser.String("d"))])])))

        expected = [
            v_s,
            v_i,
            v_l,
            v_m,
            parser.BlankLine(),
            parser.Module("rule", [
                parser.Property("str", parser.String(parser.Addition([parser.Variable("s"), parser.String("c")]))),
                parser.Property("int", parser.Integer(parser.Addition([parser.Variable("i"), parser.Integer(3)]))),
                parser.Property("lst", parser.List(parser.Addition([parser.Variable("l"), parser.List([parser.String("c")])]))),
                parser.Property("map", parser.Map(parser.Addition([parser.Variable("m"), parser.Map([parser.Property("e", parser.String("f"))])]))),
            ])
        ]
        self.assertEqual(result, expected)

    def test_Comments(self):
        self.maxDiff = None
        result = parser.parse("test_data/Comments-Android-bp")

        expected = [
            parser.BlockComment("/*\n   Block Comment\n*/"),
            parser.BlankLine(),
            parser.EndComment("// Top End Comment"),
            parser.Variable("v", parser.String(parser.Addition([
                parser.String("a"),
                parser.String("b")
            ]))),
            parser.BlankLine(),
            parser.Module("rule", [
                parser.EndComment("// Inside Module"),
                parser.Property("p", parser.String("v")),
                parser.BlankLine(),
                parser.Property("u", parser.Bool(False)),
                parser.BlankLine(),
                parser.Property("l", parser.List([
                    parser.String("a"),
                    parser.EndComment("// Second comment inside list"),
                    parser.String("b"),
                ])),
                parser.BlankLine(),
                parser.Property("m", parser.Map([
                    parser.Property("x", parser.String("y")),
                    parser.BlockComment("/* Comment on its own line */")
                ])),
            ]),
            parser.BlankLine(),
            parser.EndComment("// Final comment")
        ]
        self.assertEqual(result, expected)

    def test_Tokenize(self):
        s = "a = b\n\nc = d\n"
        tokens = list(parser.tokenize(s))
        expected = [
            (parser.TokenKind.ID, "a"),
            (parser.TokenKind.ASSIGN, "="),
            (parser.TokenKind.ID, "b"),
            (parser.TokenKind.NL, "\n"),
            (parser.TokenKind.NL, "\n"),
            (parser.TokenKind.ID, "c"),
            (parser.TokenKind.ASSIGN, "="),
            (parser.TokenKind.ID, "d"),
            (parser.TokenKind.NL, "\n"),
        ]
        self.assertEqual(tokens, expected)

if __name__ == "__main__":
    unittest.main()
