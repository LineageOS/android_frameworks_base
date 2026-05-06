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
            parser.EndComment("This file is designed to nominally be an Android.bp file,", col=1),
            parser.EndComment("but we don't want it treated as one by the larger Android infrastructure.", col=1),
            parser.EndComment("We just want to ensure we can parse it.", col=1),
            parser.BlankLine(),
            parser.Module("rule_a", [
                parser.Property(parser.Identifier("prop_string"), parser.String("foo")),
                parser.Property(parser.Identifier("prop_bool"), parser.Bool(True)),
                parser.Property(parser.Identifier("prop_int"), parser.Integer(1245)),
                parser.Property(parser.Identifier("prop_list"), parser.List([parser.String("a"), parser.String("b")])),
                parser.Property(parser.Identifier("prop_map"), parser.Map([
                    parser.Property(parser.Identifier("c"), parser.String("bar")),
                    parser.Property(parser.Identifier("d"), parser.Bool(False)),
                    parser.Property(parser.Identifier("e"), parser.Integer(3)),
                    parser.Property(parser.Identifier("f"), parser.List([parser.String("baz")])),
                    parser.Property(parser.Identifier("g"), parser.Map([parser.Property(parser.Identifier("h"), parser.String("i"))]))
                ])),
                parser.Property(parser.Identifier("prop_addition"), parser.String(parser.Addition([
                    parser.String("abra"),
                    parser.String("ca"),
                    parser.String("dabra")
                ])))
            ]),
            parser.BlankLine(),
            parser.Module("rule_a", []),
            parser.BlankLine(),
            parser.Module("rule_b", [
                parser.Property(parser.Identifier("another_prop"), parser.Bool(False))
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
                parser.Property(parser.Identifier("p"), parser.Variable("b")),
                parser.Property(parser.Identifier("u"), parser.Variable("unresolved"))
            ])
        ]
        self.assertEqual(result, expected)

    def test_Addition(self):
        self.maxDiff = None
        result = parser.parse("test_data/Addition-Android-bp")

        v_s = parser.Variable("s", parser.String(parser.Addition([parser.String("a"), parser.String("b")])))
        v_i = parser.Variable("i", parser.Integer(parser.Addition([parser.Integer(1), parser.Integer(2)])))
        v_l = parser.Variable("l", parser.List(parser.Addition([
            parser.List([parser.String("a")]),
            parser.List([parser.String("b")])
        ])))
        v_m = parser.Variable("m", parser.Map(parser.Addition([
            parser.Map([parser.Property(parser.Identifier("a"), parser.String("b"))]),
            parser.Map([parser.Property(parser.Identifier("c"), parser.String("d"))])
        ])))

        expected = [
            v_s,
            v_i,
            v_l,
            v_m,
            parser.BlankLine(),
            parser.Module("rule", [
                parser.Property(parser.Identifier("str"), parser.String(parser.Addition([parser.Variable("s"), parser.String("c")]))),
                parser.Property(parser.Identifier("int"), parser.Integer(parser.Addition([parser.Variable("i"), parser.Integer(3)]))),
                parser.Property(parser.Identifier("lst"), parser.List(parser.Addition([parser.Variable("l"), parser.List([parser.String("c")])]))),
                parser.Property(parser.Identifier("map"), parser.Map(parser.Addition([parser.Variable("m"), parser.Map([parser.Property(parser.Identifier("e"), parser.String("f"))])]))),
            ])
        ]
        self.assertEqual(result, expected)

    def test_Comments(self):
        self.maxDiff = None
        result = parser.parse("test_data/Comments-Android-bp")

        expected = [
            parser.BlockComment("\n   Block Comment\n", col=1),
            parser.BlankLine(),
            parser.EndComment("Top End Comment", col=1),
            parser.Variable("v", parser.String(parser.Addition([
                parser.String("a", pre_comments=[parser.BlockComment(' before a ', col=5)], post_comments=[parser.BlockComment(' after a ', col=24)]),
                parser.String("b", pre_comments=[parser.BlockComment(' before b ', col=40)], post_comments=[parser.EndComment('after b', col=59)])
            ]))),
            parser.BlankLine(),
            parser.Module("rule", [
                parser.EndComment("Inside Module", col=5),
                parser.Property(parser.Identifier("p"), parser.String("v", post_comments=[parser.BlockComment(" Inline in Property ", col=12)])),
                parser.BlankLine(),
                parser.Property(parser.Identifier("u",
                                                  pre_comments=[parser.BlockComment(" Comment before key ", col=1)],
                                                  post_comments=[parser.BlockComment(" Comment after key ", col=31)]),
                                parser.Bool(False)),
                parser.BlankLine(),
                parser.Property(parser.Identifier("l"), parser.List([
                    parser.String("a", post_comments=[parser.EndComment("Comment inside list", col=13)]),
                    parser.EndComment("Second comment inside list", col=13),
                    parser.String("b", post_comments=[parser.EndComment("Comment at end of list", col=13)]),
                ])),
                parser.BlankLine(),
                parser.Property(parser.Identifier("m"), parser.Map([
                    parser.Property(parser.Identifier("x"), parser.String("y", pre_comments=[parser.BlockComment(" Comment before value ", col=11)], post_comments=[parser.BlockComment(" Comment after value ", col=42), parser.BlockComment(" Comment after comma ", col=69)])),
                    parser.BlockComment(" Comment on its own line ", col=8)
                ])),
            ]),
            parser.BlankLine(),
            parser.EndComment("Final comment", col=1)
        ]
        self.assertEqual(result, expected)

    def test_Tokenize(self):
        s = "a = b\n\nc = d\n"
        tokens = list(parser.tokenize(s))
        expected = [
            (parser.TokenKind.ID, "a", False, False, 1),
            (parser.TokenKind.ASSIGN, "=", False, False, 3),
            (parser.TokenKind.ID, "b", False, False, 5),
            (parser.TokenKind.NL, None, True, False, 6),
            (parser.TokenKind.NL, None, False, False, 1),
            (parser.TokenKind.ID, "c", False, False, 1),
            (parser.TokenKind.ASSIGN, "=", False, False, 3),
            (parser.TokenKind.ID, "d", False, False, 5),
            (parser.TokenKind.NL, None, True, False, 6),
        ]
        self.assertEqual(tokens, expected)

    def test_Immutability(self):
        m = parser.Map([parser.Property(parser.Identifier("a"), parser.String("b"))])
        with self.assertRaises(TypeError):
            m["a"] = parser.String("c")
        with self.assertRaises(TypeError):
            del m["a"]
        with self.assertRaises(TypeError):
            m.pop("a")
        with self.assertRaises(TypeError):
            m.clear()

        mod = parser.Module("rule", [parser.Property(parser.Identifier("a"), parser.String("b"))])
        with self.assertRaises(TypeError):
            mod["a"] = parser.String("c")
        with self.assertRaises(TypeError):
            mod.pop("a")

if __name__ == "__main__":
    unittest.main()
