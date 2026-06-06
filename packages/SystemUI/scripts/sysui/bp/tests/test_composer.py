import collections
import unittest
from ..composer import addProperties, composeModule
from ..parser import Module, Property, String, Integer, Bool, List, Map
from .. import writer

class TestComposer(unittest.TestCase):
    def test_ModuleSimple(self):
        module = composeModule("android_app", "MyTestApp")

        self.assertEqual(
            writer.write([module]),
            """android_app {
    name: "MyTestApp",
}"""
        )

    def test_ModuleWithProperties(self):
        module = composeModule(
            "android_app",
             "MyTestApp",
            collections.OrderedDict([
                ("a", 1),
                ("b", 2),
            ])
        )

        self.assertEqual(
            writer.write([module]),
            """android_app {
    name: "MyTestApp",
    a: 1,
    b: 2,
}"""
        )

    def test_ModuleWithNestedProperties(self):
        module = composeModule(
            "android_app",
            "MyTestApp",
            collections.OrderedDict([
                ("a", collections.OrderedDict([
                    ("z", 1),
                    ("y", collections.OrderedDict([
                        ("y", 2)
                    ]))
                ])),
                ("b", 2),
            ])
        )

        self.assertEqual(
            writer.write([module]),
            """android_app {
    name: "MyTestApp",
    a: {
        z: 1,
        y: {
            y: 2,
        },
    },
    b: 2,
}"""
        )

    def test_ModuleValueTypes(self):
        module = composeModule(
            "android_app",
            "MyTestApp",
            collections.OrderedDict([
                ("a", 1),
                ("b", "2"),
                ("c", False),
                ("d", [1,2,3]),
                ("e", collections.OrderedDict([
                    ("f", True)
                ])),
            ])
        )

        self.assertEqual(
            writer.write([module]),
            """android_app {
    name: "MyTestApp",
    a: 1,
    b: "2",
    c: false,
    d: [
        1,
        2,
        3,
    ],
    e: {
        f: true,
    },
}"""
        )

    def test_ModuleInvalidType(self):
        with self.assertRaises(TypeError):
            composeModule(
                "android_app",
                "MyTestApp",
                collections.OrderedDict([
                    ("a", 0.1),
                ])
            )

    def test_ModuleWithNoneProperty(self):
        module = composeModule(
            "android_app",
            "MyTestApp",
            collections.OrderedDict([
                ("a", "b"),
                ("c", None),
                ("d", "e"),
            ]))
        expected = Module("android_app", [
            Property("name", String("MyTestApp")),
            Property("a", String("b")),
            Property("d", String("e")),
        ])
        self.assertEqual(module, expected)

    def test_AddProperties(self):
        module = composeModule(
            "android_app",
            "MyTestApp",
            collections.OrderedDict([
                ("a", "b"),
            ]))
        module = addProperties(
            module,
            collections.OrderedDict([
                ("c", "d"),
                ("e", "f"),
            ]))

        expected = Module("android_app", [
            Property("name", String("MyTestApp")),
            Property("a", String("b")),
            Property("c", String("d")),
            Property("e", String("f")),
        ])

        self.assertEqual(module, expected)

if __name__ == "__main__":
    unittest.main()
