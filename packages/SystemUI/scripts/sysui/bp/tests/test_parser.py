import traceback
import unittest

from .. import locate
from ..parser import (
    parse, parse_multiple, find_module_with_name_in_files, tokenize, Parser, EndComment,
    BlockComment, BlankLine, Identifier, Module, Property, String, Bool, Integer, List, Map,
    Addition, TokenKind, Variable, VariableAppend
)

DEFAULT_PATH = "."

class TestParseAll(unittest.TestCase):
    def test_LocateAll(self):
        bp_files = locate.find_bp_files(DEFAULT_PATH)
        self.assertGreater(len(bp_files), 0)

    def test_ParseAll(self):
        bp_files = locate.find_bp_files(DEFAULT_PATH)
        try:
            parse_multiple(bp_files)
        except RuntimeError as e:
            self.fail(
                "Failed to parse SystemUI's Android.bp files:\n" +
                "\n".join(traceback.format_exception(e))
            )

    def test_ParseFail(self):
        with self.assertRaises(RuntimeError):
            parse_multiple(["test_data/Bad-Android-bp"])

    def test_Types(self):
        self.maxDiff = None
        result = parse("test_data/Good-Android-bp")
        expected = [
            EndComment("This file is designed to nominally be an Android.bp file,", col=1),
            EndComment("but we don't want it treated as one by the larger Android infrastructure.", col=1),
            EndComment("We just want to ensure we can parse it.", col=1),
            BlankLine(),
            Variable("v", String("bar")),
            Module("rule_a", [
                Property(Identifier("prop_string"), String("foo")),
                Property(Identifier("prop_bool"), Bool(True)),
                Property(Identifier("prop_int"), Integer(1245)),
                Property(Identifier("prop_list"), List([String("a"), String("b")])),
                Property(Identifier("prop_map"), Map([
                    Property(Identifier("c"), String("bar")),
                    Property(Identifier("d"), Bool(False)),
                    Property(Identifier("e"), Integer(3)),
                    Property(Identifier("f"), List([String("baz")])),
                    Property(Identifier("g"), Map([Property(Identifier("h"), String("i"))])),
                    Property(Identifier("j"), Variable("v")),
                    Property(Identifier("k"), List([String("multi-item"), String("list")])),
                ])),
                Property(Identifier("prop_addition"), String(Addition([
                    String("abra"),
                    String("ca"),
                    String("dabra")
                ])))
            ]),
            BlankLine(),
            Module("rule_a", []),
            BlankLine(),
            Module("rule_b", [
                Property(Identifier("name"), Variable("v")),
                Property(Identifier("another_prop"), Bool(False))
            ]),
            BlankLine(),
        ]
        self.assertEqual(result, expected)

    def test_Variables(self):
        self.maxDiff = None
        result = parse("test_data/Variables-Android-bp")

        v_a = Variable("a", String("foo"))
        va_a = VariableAppend("a", String("bar"))
        v_b = Variable("b", Variable("a"))

        expected = [
            v_a,
            va_a,
            v_b,
            Module("rule", [
                Property(Identifier("p"), Variable("b")),
                Property(Identifier("u"), Variable("unresolved"))
            ]),
            BlankLine(),
        ]
        self.assertEqual(result, expected)

    def test_Addition(self):
        self.maxDiff = None
        result = parse("test_data/Addition-Android-bp")

        v_s = Variable("s", String(Addition([String("a"), String("b")])))
        v_i = Variable("i", Integer(Addition([Integer(1), Integer(2)])))
        v_l = Variable("l", List(Addition([
            List([String("a")]),
            List([String("b")])
        ])))
        v_m = Variable("m", Map(Addition([
            Map([Property(Identifier("a"), String("b"))]),
            Map([Property(Identifier("c"), String("d"))])
        ])))

        expected = [
            v_s,
            v_i,
            v_l,
            v_m,
            BlankLine(),
            Module("rule", [
                Property(Identifier("str"), String(Addition([Variable("s"), String("c")]))),
                Property(Identifier("int"), Integer(Addition([Variable("i"), Integer(3)]))),
                Property(Identifier("lst"), List(Addition([Variable("l"), List([String("c")])]))),
                Property(Identifier("map"), Map(
                    Addition([
                        Variable("m"),
                        Map([Property(Identifier("e"), String("f"))])
                    ])
                )),
            ]),
            BlankLine(),
        ]
        self.assertEqual(result, expected)

    def test_Comments(self):
        self.maxDiff = None
        result = parse("test_data/Comments-Android-bp")

        expected = [
            BlockComment("\n   Block Comment\n", col=1),
            BlankLine(),
            EndComment("Top End Comment", col=1),
            Variable("v", String(Addition([
                String("a",
                       pre_comments=[BlockComment(' before a ', col=5)],
                       post_comments=[BlockComment(' after a ', col=24)]
                       ),
                String("b",
                       pre_comments=[BlockComment(' before b ', col=40)],
                       post_comments=[EndComment('after b', col=59)]
                       )
            ]))),
            BlankLine(),
            Module("rule", [
                EndComment("Inside Module", col=5),
                Property(Identifier("p"), String("v", post_comments=[BlockComment(" Inline in Property ", col=12)])),
                BlankLine(),
                Property(Identifier("u",
                                                  pre_comments=[BlockComment(" Comment before key ", col=1)],
                                                  post_comments=[BlockComment(" Comment after key ", col=31)]),
                                Bool(False)),
                BlankLine(),
                Property(Identifier("l"), List([
                    String("a", post_comma_comments=[EndComment("Comment inside list", col=13)]),
                    EndComment("Second comment inside list", col=13),
                    String("b", post_comma_comments=[EndComment("Comment at end of list", col=13)]),
                ])),
                BlankLine(),
                Property(Identifier("m"), Map([
                    Property(Identifier("x"), String("y",
                        pre_comments=[BlockComment(" Comment before value ", col=11)],
                        post_comments=[BlockComment(" Comment after value ", col=42)]),
                        post_comma_comments=[BlockComment(" Comment after comma ", col=69)]),
                    BlockComment(" Comment on its own line ", col=8)
                ])),
            ]),
            BlankLine(),
            EndComment("Final comment", col=1),
            BlankLine(),
        ]
        self.assertEqual(result, expected)

    def test_Tokenize(self):
        s = "a = b\n\nc = d\n"
        tokens = list(tokenize(s))
        expected = [
            (TokenKind.ID, "a", False, False, 1),
            (TokenKind.ASSIGN, "=", False, False, 3),
            (TokenKind.ID, "b", False, False, 5),
            (TokenKind.NL, None, True, False, 6),
            (TokenKind.NL, None, False, False, 1),
            (TokenKind.ID, "c", False, False, 1),
            (TokenKind.ASSIGN, "=", False, False, 3),
            (TokenKind.ID, "d", False, False, 5),
            (TokenKind.NL, None, True, False, 6),
        ]
        self.assertEqual(tokens, expected)

    def test_Immutability(self):
        m = Map([Property(Identifier("a"), String("b"))])
        with self.assertRaises(TypeError):
            m["a"] = String("c")
        with self.assertRaises(TypeError):
            del m["a"]
        with self.assertRaises(TypeError):
            m.pop("a")
        with self.assertRaises(TypeError):
            m.clear()

        mod = Module("rule", [Property(Identifier("a"), String("b"))])
        with self.assertRaises(TypeError):
            mod["a"] = String("c")
        with self.assertRaises(TypeError):
            mod.pop("a")

    def test_ParserResultsProperty(self):
        with open("test_data/Good-Android-bp", 'r') as f:
            content = f.read()
        tokens = tokenize(content)
        parser = Parser(tokens)

        with self.assertRaises(RuntimeError):
            _ = parser.results

        parse_output = parser.parse()
        results_output = parser.results
        self.assertEqual(parse_output, results_output)

        parse_output2 = parser.parse()
        self.assertEqual(parse_output, parse_output2)

    def test_FindModuleWithname(self):
        result = find_module_with_name_in_files(["test_data/Good-Android-bp"], "v")
        self.assertIsNotNone(result)

        _, module = result

        self.assertEqual(module["name"].value, Variable("v"))

        with self.assertRaises(LookupError):
            find_module_with_name_in_files(["test_data/Good-Android-bp"], "none")

    def test_EndCommentWhitespace(self):
        s = "//       comment with extra whitespace"
        tokens = tokenize(s)
        parser = Parser(tokens)
        result = parser.parse()
        expected = [EndComment("      comment with extra whitespace", col=1)]
        self.assertEqual(result, expected)

if __name__ == "__main__":
    unittest.main()
