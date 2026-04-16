import collections
import unittest

from ..composer import composeModule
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

if __name__ == "__main__":
    unittest.main()
