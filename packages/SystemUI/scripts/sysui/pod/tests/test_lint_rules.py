import collections
import pathlib
import unittest

from ..lint_rules import (
    AlphabetizeListRule, ApiNameRule, BpOrderRule, ModuleTypeRule,
    ApiManifestNameRule, ApiNoImplDependenciesRule, ImplNameRule,
    ImplManifestNameRule, ImplApiDependencyRule, ImplOtherImplDependencyRule,
    DaggerNameRule, AllowedPropertiesRule, PropertyOrderRule
)
import bp
from bp.parser import BlankLine, EndComment, Module, Property, String, List, Parser, tokenize

class FakeLintCollector:
    def __init__(self):
        self.errors = []

    def add_error(self, result):
        self.errors.append(result)

class TestLintRules(unittest.TestCase):
    def setUp(self):
        self.collector = FakeLintCollector()
        self.pod_base_dir = pathlib.Path("frameworks/base/packages/SystemUI/pods")
        self.android_bp = self.pod_base_dir / "foo/Android.bp"
        Result = collections.namedtuple('Result', ['msg'])
        self.result_factory = lambda msg: Result(msg)

    def assertNoErrors(self):
        if len(self.collector.errors) > 0:
            errors_str = "\n".join(f"- {err.msg}" for err in self.collector.errors)
            self.fail(f"Expected no errors, but found {len(self.collector.errors)} errors:\n{errors_str}")

    def assertHasError(self, msg):
        if not any((msg in m.msg for m in self.collector.errors)):
            errors_str = "\n".join(f"- {err.msg}" for err in self.collector.errors)
            self.fail(f"Expected an error with \"{msg}\" in it\nErrors:\n{errors_str}")

    def test_AlphabetizeListRule_fails(self):
        rule = AlphabetizeListRule(["foo", "bar", "baz"])
        module = Module("foobar", [
            Property("name", String("foobar")),
            Property("foo", List(["z", "x", "y"])),
            Property("bar", List(["a", "A"])),
            Property("baz", List(["a", "b", "c"]))
        ])
        rule._check_inner(module, [module], self.collector, self.result_factory)
        self.assertEqual(len(self.collector.errors), 5)
        self.assertHasError("'foo' is not guarded")
        self.assertHasError("'bar' is not guarded")
        self.assertHasError("'baz' is not guarded")
        self.assertHasError("'foo' is not alphabetized")
        self.assertHasError("'bar' is not alphabetized")

    def test_AlphabetizeListRule_fix(self):
        rule = AlphabetizeListRule(["foo", "bar"])
        module = Module("foobar", [
            Property("name", String("foobar")),
            Property("foo", List(["z", "x", "y"])),
            Property("bar", List(["a", "A", "B", "b"]))
        ])
        new_module = rule.fix(module)
        foo = new_module["foo"].value
        bar = new_module["bar"].value
        self.assertEqual(foo, List([
            EndComment("// go/keep-sorted start"),
            String("x"),
            String("y"),
            String("z"),
            EndComment("// go/keep-sorted end"),
        ]))
        self.assertEqual(bar, List([
            EndComment("// go/keep-sorted start"),
            String("A"),
            String("B"),
            String("a"),
            String("b"),
            EndComment("// go/keep-sorted end"),
        ]))

    def test_ModuleTypeRule_androidLibraryWithManifest_passes(self):
        rule = ModuleTypeRule()
        module = Module("android_library", [
            Property("name", String("foo_api")),
            Property("manifest", String("ApiAndroidManifest.xml"))
        ])
        rule._check_inner(module, [module], self.collector, self.result_factory)
        self.assertNoErrors()

    def test_ModuleTypeRule_javaLibraryWithoutManifest_passes(self):
        rule = ModuleTypeRule()
        module = Module("java_library", [Property("name", String("foo_api"))])
        rule._check_inner(module, [module], self.collector, self.result_factory)
        self.assertNoErrors()

    def test_ModuleTypeRule_javaLibraryWithManifest_fails(self):
        rule = ModuleTypeRule()
        module = Module("java_library", [
            Property("name", String("foo_api")),
            Property("manifest", String("ApiAndroidManifest.xml"))
        ])
        rule._check_inner(module, [module], self.collector, self.result_factory)
        self.assertEqual(len(self.collector.errors), 1)

    def test_ModuleTypeRule_fix_androidLibraryManifest(self):
        rule = ModuleTypeRule()
        module = Module("java_library", [
            Property("name", String("foo_api")),
            Property("manifest", String("ApiAndroidManifest.xml"))
        ])
        new_module = rule.fix(module)
        self.assertEqual(new_module.module_type, "android_library")
        self.assertEqual(module.module_type, "java_library")


    def test_ModuleTypeRule_fix_androidLibraryPackageName(self):
        rule = ModuleTypeRule()
        module = Module("java_library", [
            Property("name", String("foo_api")),
            Property("package_name", String("com.android.systemui.foo"))
        ])
        new_module = rule.fix(module)
        self.assertEqual(new_module.module_type, "android_library")
        self.assertEqual(new_module.module_type, "android_library")
        self.assertEqual(module.module_type, "java_library")

    @unittest.skip("Do not convert android to java at this time.")
    def test_ModuleTypeRule_fix_javaLibrary(self):
        rule = ModuleTypeRule()
        module = Module("android_library", [
            Property("name", String("foo_api"))
        ])
        new_module = rule.fix(module)
        self.assertEqual(new_module.module_type, "java_library")
        self.assertEqual(module.module_type, "android_library")

    def test_ApiNameRule_passes(self):
        rule = ApiNameRule("expected_api_name")
        module = Module("java_library", [Property("name", String("expected_api_name"))])
        rule._check_inner(module, [module], self.collector, self.result_factory)
        self.assertNoErrors()

    def test_ApiNameRule_fails(self):
        rule = ApiNameRule("expected_api_name")
        module = Module("java_library", [Property("name", String("wrong_api_name"))])
        rule._check_inner(module, [module], self.collector, self.result_factory)
        self.assertEqual(len(self.collector.errors), 1)
        self.assertIn("does not match expected name", self.collector.errors[0].msg)

    def test_ApiManifestNameRule_passes(self):
        rule = ApiManifestNameRule()
        module = Module("android_library", [
            Property("name", String("foo_api")),
            Property("manifest", String("ApiAndroidManifest.xml"))
        ])
        rule._check_inner(module, [module], self.collector, self.result_factory)
        self.assertNoErrors()

    def test_ApiManifestNameRule_fails(self):
        rule = ApiManifestNameRule()
        module = Module("android_library", [
            Property("name", String("foo_api")),
            Property("manifest", String("WrongManifest.xml"))
        ])
        rule._check_inner(module, [module], self.collector, self.result_factory)
        self.assertEqual(len(self.collector.errors), 1)

    def test_ApiNoImplDependenciesRule_passes(self):
        rule = ApiNoImplDependenciesRule()
        module = Module("java_library", [
            Property("name", String("foo_api")),
            Property("static_libs", List([String("other_api")]))
        ])
        rule._check_inner(module, [module], self.collector, self.result_factory)
        self.assertNoErrors()

    def test_ApiNoImplDependenciesRule_fails(self):
        rule = ApiNoImplDependenciesRule()
        module = Module("java_library", [
            Property("name", String("foo_api")),
            Property("static_libs", List([String("foo_impl")]))
        ])
        rule._check_inner(module, [module], self.collector, self.result_factory)
        self.assertEqual(len(self.collector.errors), 1)

    def test_ImplNameRule_passes(self):
        rule = ImplNameRule("expected_impl_name")
        module = Module("java_library", [Property("name", String("expected_impl_name"))])
        rule._check_inner(module, [module], self.collector, self.result_factory)
        self.assertNoErrors()

    def test_ImplNameRule_fails(self):
        rule = ImplNameRule("expected_impl_name")
        module = Module("java_library", [Property("name", String("wrong_impl_name"))])
        rule._check_inner(module, [module], self.collector, self.result_factory)
        self.assertEqual(len(self.collector.errors), 1)

    def test_ImplManifestNameRule_passes(self):
        rule = ImplManifestNameRule()
        module = Module("android_library", [
            Property("name", String("foo_impl")),
            Property("manifest", String("AndroidManifest.xml"))
        ])
        rule._check_inner(module, [module], self.collector, self.result_factory)
        self.assertNoErrors()

    def test_ImplManifestNameRule_fails(self):
        rule = ImplManifestNameRule()
        module = Module("android_library", [
            Property("name", String("foo_impl")),
            Property("manifest", String("WrongManifest.xml"))
        ])
        rule._check_inner(module, [module], self.collector, self.result_factory)
        self.assertEqual(len(self.collector.errors), 1)

    def test_ImplApiDependencyRule_passesNoApi(self):
        rule = ImplApiDependencyRule("foo_api")
        module = Module("java_library", [
            Property("name", String("foo_impl")),
            Property("static_libs", List([String("foo_api")]))
        ])
        rule._check_inner(module, [module], self.collector, self.result_factory)
        self.assertNoErrors()

    def test_ImplApiDependencyRule_passesWithApi(self):
        rule = ImplApiDependencyRule("foo_api")

        api_module = Module("java_library", [
            Property("name", String("foo_api")),
        ])
        impl_module = Module("java_library", [
            Property("name", String("foo_impl")),
            Property("static_libs", List([String("fooapi"), String("other_api")]))
        ])
        rule._check_inner(
            impl_module,
            [api_module, impl_module],
            self.collector,
            self.result_factory
        )
        self.assertEqual(len(self.collector.errors), 1)

    def test_ImplApiDependencyRule_fails(self):
        rule = ImplApiDependencyRule("foo_api")

        api_module = Module("java_library", [
            Property("name", String("foo_api")),
        ])
        impl_module = Module("java_library", [
            Property("name", String("foo_impl")),
            Property("static_libs", List([String("other_api")]))
        ])
        rule._check_inner(
            impl_module,
            [api_module, impl_module],
            self.collector,
            self.result_factory
        )
        self.assertEqual(len(self.collector.errors), 1)

    def test_ImplOtherImplDependencyRule_passes(self):
        rule = ImplOtherImplDependencyRule()
        module = Module("java_library", [
            Property("name", String("foo_impl")),
            Property("static_libs", List([String("foo_impl"), String("foo_api")]))
        ])
        rule._check_inner(module, [module], self.collector, self.result_factory)
        self.assertNoErrors()

    def test_ImplOtherImplDependencyRule_fails(self):
        rule = ImplOtherImplDependencyRule()
        module = Module("java_library", [
            Property("name", String("foo_impl")),
            Property("static_libs", List([String("bar_impl")]))
        ])
        rule._check_inner(module, [module], self.collector, self.result_factory)
        self.assertEqual(len(self.collector.errors), 1)

    def test_DaggerNameRule_passes(self):
        rule = DaggerNameRule("foo_dagger")
        module = Module("java_library", [Property("name", String("foo_dagger"))])
        rule._check_inner(module, [module], self.collector, self.result_factory)
        self.assertNoErrors()

    def test_DaggerNameRule_fails(self):
        rule = DaggerNameRule("foo_dagger")
        module = Module("java_library", [Property("name", String("wrong_dagger"))])
        rule._check_inner(module, [module], self.collector, self.result_factory)
        self.assertEqual(len(self.collector.errors), 1)

    def test_AllowedPropertiesRule_passes(self):
        rule = AllowedPropertiesRule(allowed_properties=["name", "srcs", "libs"])
        module = Module("java_library", [
            Property("name", String("foo")),
            Property("srcs", List([])),
        ])
        rule._check_inner(module, [module], self.collector, self.result_factory)
        self.assertNoErrors()

    def test_AllowedPropertiesRule_fails(self):
        rule = AllowedPropertiesRule(allowed_properties=["name", "srcs"])
        module = Module("java_library", [
            Property("name", String("foo")),
            Property("srcs", List([])),
            Property("not_allowed", String("oops")),
        ])
        rule._check_inner(module, [module], self.collector, self.result_factory)
        self.assertEqual(len(self.collector.errors), 1)
        self.assertIn("not_allowed", self.collector.errors[0].msg)

    def test_AllowedPropertiesRule_default_list_passes(self):
        rule = AllowedPropertiesRule()
        module = Module("java_library", [
            Property("aidl", List([])),
            Property("defaults", List([])),
            Property("libs", List([])),
            Property("manifest", String("AndroidManifest.xml")),
            Property("name", String("foo")),
            Property("package_name", String("com.android")),
            Property("resource_dirs", List([])),
            Property("static_libs", List([])),
        ])
        rule._check_inner(module, [module], self.collector, self.result_factory)
        self.assertNoErrors()

    def test_AllowedPropertiesRule_default_list_fails_non_default(self):
        rule = AllowedPropertiesRule()
        module = Module("java_library", [
            Property("name", String("foo")),
            Property("srcs", List([])),
        ])
        rule._check_inner(module, [module], self.collector, self.result_factory)
        self.assertEqual(len(self.collector.errors), 1)
        self.assertIn("srcs", self.collector.errors[0].msg)

    def test_AllowedPropertiesRule_additional_properties_with_default(self):
        rule = AllowedPropertiesRule(additional_properties=["srcs", "plugins"])
        module = Module("java_library", [
            Property("name", String("foo")),
            Property("srcs", List([])),
            Property("plugins", List([])),
        ])
        rule._check_inner(module, [module], self.collector, self.result_factory)
        self.assertNoErrors()

    def test_AllowedPropertiesRule_additional_properties_with_custom(self):
        rule = AllowedPropertiesRule(allowed_properties=["name"], additional_properties=["srcs"])
        module = Module("java_library", [
            Property("name", String("foo")),
            Property("srcs", List([])),
        ])
        rule._check_inner(module, [module], self.collector, self.result_factory)
        self.assertNoErrors()

    def test_AllowedPropertiesRule_has_no_fix(self):
        rule = AllowedPropertiesRule(allowed_properties=["name"])
        self.assertFalse(rule.has_fix())
        with self.assertRaises(NotImplementedError):
            rule.fix(None)

    def test_AllowedPropertiesRule_disabled_via_comment(self):
        rule = AllowedPropertiesRule(allowed_properties=["name"])
        module = Module("java_library", [
            Property("name", String("foo")),
            Property("visibility", List([String("//visibility:public")]), post_comma_comments=[EndComment("pod-lint-disable: AllowedPropertiesRule")]),
        ])
        rule._check_inner(module, [module], self.collector, self.result_factory)
        self.assertNoErrors()

    def test_AllowedPropertiesRule_disabled_other_rule_fails(self):
        rule = AllowedPropertiesRule(allowed_properties=["name"])
        module = Module("java_library", [
            Property("name", String("foo")),
            Property("visibility", List([String("//visibility:public")]), post_comma_comments=[EndComment("pod-lint-disable: OtherRule")]),
        ])
        rule._check_inner(module, [module], self.collector, self.result_factory)
        self.assertEqual(len(self.collector.errors), 1)

    def test_AllowedPropertiesRule_disabled_parsed_bp(self):
        bp_content = """
        java_library {
            name: "foo",
            visibility: ["//visibility:public"], // pod-lint-disable: AllowedPropertiesRule
        }
        """
        parsed = bp.parser.Parser(bp.parser.tokenize(bp_content)).parse()
        rule = AllowedPropertiesRule()
        module = parsed[0]
        rule.checkModule(module, parsed, self.collector, self.pod_base_dir, self.android_bp)
        self.assertNoErrors()

    def test_AllowedPropertiesRule_disabled_on_name_does_not_disable_other_properties(self):
        bp_content = """
        java_library {
            name: "foo", // pod-lint-disable: AllowedPropertiesRule
            visibility: ["//visibility:public"],
        }
        """
        parsed = bp.parser.Parser(bp.parser.tokenize(bp_content)).parse()
        rule = AllowedPropertiesRule()
        module = parsed[0]
        rule.checkModule(module, parsed, self.collector, self.pod_base_dir, self.android_bp)
        self.assertEqual(len(self.collector.errors), 1)
        self.assertIn("visibility", self.collector.errors[0].msg)

    def test_AllowedPropertiesRule_disabled_at_module_level(self):
        bp_content = """
        // pod-lint-disable: AllowedPropertiesRule
        java_library {
            name: "foo",
            visibility: ["//visibility:public"],
        }
        """
        parsed = bp.parser.Parser(bp.parser.tokenize(bp_content)).parse()
        rule = AllowedPropertiesRule()
        module = parsed[1]
        rule.checkModule(module, parsed, self.collector, self.pod_base_dir, self.android_bp)
        self.assertNoErrors()

    def test_AllowedPropertiesRule_preceding_comment_before_srcs(self):
        bp_content = """
        java_library {
            name: "com.android.systemui.screencapture.record.control.aidl_external_api",
            aidl: {
                local_include_dirs: ["src/api"],
            },
            // pod-lint-disable: AllowedPropertiesRule
            srcs: [
                "src/api/**/*.java",
                "src/api/**/*.aidl",
            ],
            visibility: ["//visibility:public"],
        }
        """
        parsed = bp.parser.Parser(bp.parser.tokenize(bp_content)).parse()
        rule = AllowedPropertiesRule()
        module = parsed[0]
        rule.checkModule(module, parsed, self.collector, self.pod_base_dir, self.android_bp)
        self.assertEqual(len(self.collector.errors), 1)
        self.assertIn("visibility", self.collector.errors[0].msg)

    def test_BpOrderRule_passesAll(self):
        rule = BpOrderRule()
        bp = [
            Module("package", []),
            Module("java_library", [Property("name", String("foo_api"))]),
            Module("java_library", [Property("name", String("foo_apiRes"))]),
            Module("java_library", [Property("name", String("foo_impl"))]),
            Module("java_library", [Property("name", String("foo_res"))]),
            Module("java_library", [Property("name", String("foo_dagger"))]),
            Module("java_library", [Property("name", String("foo_preview"))]),
            Module("java_library", [Property("name", String("foo_previewRes"))]),
            Module("java_library", [Property("name", String("foo_test"))]),
            Module("java_library", [Property("name", String("foo_testRes"))]),
        ]
        rule._check_inner(bp, self.collector, self.result_factory)
        self.assertNoErrors()

    def test_BpOrderRule_passesOne(self):
        rule = BpOrderRule()
        bp = [
            Module("package", []),
            Module("java_library", [Property("name", String("foo_impl"))]),
        ]
        rule._check_inner(bp, self.collector, self.result_factory)
        self.assertNoErrors()

    def test_BpOrderRule_failsPackageNotFirst(self):
        rule = BpOrderRule()
        bp = [
            Module("java_library", [Property("name", String("foo_api"))]),
            Module("package", []),
        ]
        rule._check_inner(bp, self.collector, self.result_factory)
        self.assertEqual(len(self.collector.errors), 1)

    def test_BpOrderRule_failsApiImplSwap(self):
        rule = BpOrderRule()
        bp = [
            Module("package", []),
            Module("java_library", [Property("name", String("foo_impl"))]),
            Module("java_library", [Property("name", String("foo_api"))]),
        ]
        rule._check_inner(bp, self.collector, self.result_factory)
        self.assertEqual(len(self.collector.errors), 1)

    def test_BpOrderRule_passesUnknown(self):
        rule = BpOrderRule()
        bp = [
            Module("package", []),
            Module("java_library", [Property("name", String("foo_impl"))]),
            Module("java_library", [Property("name", String("foo_bar"))]),
        ]
        rule._check_inner(bp, self.collector, self.result_factory)
        self.assertNoErrors()

    def test_BpOrderRule_failsUnknownNotLast(self):
        rule = BpOrderRule()
        bp = [
            Module("package", []),
            Module("java_library", [Property("name", String("foo_bar"))]),
            Module("java_library", [Property("name", String("foo_api"))]),
        ]
        rule._check_inner(bp, self.collector, self.result_factory)
        self.assertEqual(len(self.collector.errors), 1)

    def test_BpOrderRule_passesDuplicateSuffixes(self):
        rule = BpOrderRule()
        bp = [
            Module("package", []),
            Module("java_library", [Property("name", String("foo_external_api"))]),
            Module("java_library", [Property("name", String("foo_api"))]),
        ]
        rule._check_inner(bp, self.collector, self.result_factory)
        self.assertNoErrors()


    def test_BpOrderRule_fix(self):
        rule = BpOrderRule()
        blank_line = BlankLine()
        comment2 = EndComment("impl comment")
        impl_module = Module("java_library", [Property("name", String("foo_impl"))])
        comment3 = EndComment("api comment")
        api_module = Module("java_library", [Property("name", String("foo_api"))])
        unknown_module = Module("java_library", [Property("name", String("foo_unknown"))])
        package_comment = EndComment("package comment")
        package_module = Module("package", [])

        bp = [
            blank_line,
            comment2,
            impl_module,
            blank_line,
            comment3,
            api_module,
            blank_line,
            unknown_module,
            package_comment,
            package_module,
        ]

        self.assertTrue(rule.has_fix())
        fixed = rule.fix(bp)
        expected = [
            package_comment,
            package_module,
            blank_line,
            comment3,
            api_module,
            blank_line,
            comment2,
            impl_module,
            blank_line,
            unknown_module
        ]
        self.assertEqual(fixed, expected)

    def test_PropertyOrderRule_passes_correct_order(self):
        rule = PropertyOrderRule()
        module = Module("java_library", [
            Property("name", String("foo_impl")),
            Property("defaults", List([])),
            Property("package_name", String("com.android")),
            Property("manifest", String("AndroidManifest.xml")),
            Property("libs", List([])),
            Property("static_libs", List([])),
            Property("resource_dirs", List([])),
            Property("aaa_custom", String("value")),
            Property("bbb_custom", String("value")),
        ])
        rule._check_inner(module, [module], self.collector, self.result_factory)
        self.assertNoErrors()

    def test_PropertyOrderRule_fails_incorrect_order(self):
        rule = PropertyOrderRule()
        module = Module("java_library", [
            Property("name", String("foo_impl")),
            Property("static_libs", List([])),
            Property("defaults", List([])),
        ])
        rule._check_inner(module, [module], self.collector, self.result_factory)
        self.assertEqual(len(self.collector.errors), 1)

    def test_PropertyOrderRule_fails_alphabetical_incorrect(self):
        rule = PropertyOrderRule()
        module = Module("java_library", [
            Property("name", String("foo_impl")),
            Property("bbb_custom", String("value")),
            Property("aaa_custom", String("value")),
        ])
        rule._check_inner(module, [module], self.collector, self.result_factory)
        self.assertEqual(len(self.collector.errors), 1)

    def test_PropertyOrderRule_fix(self):
        rule = PropertyOrderRule()

        comment_defaults = EndComment("defaults comment")
        prop_defaults = Property("defaults", List([]))
        comment_name = EndComment("name comment")
        prop_name = Property("name", String("foo_impl"))
        prop_static_libs = Property("static_libs", List([]))
        prop_custom_b = Property("bbb_custom", String("value"))
        prop_custom_a = Property("aaa_custom", String("value"))
        blank_line = BlankLine()

        module = Module("java_library", [
            blank_line,
            comment_defaults,
            prop_defaults,
            comment_name,
            prop_name,
            prop_static_libs,
            prop_custom_b,
            prop_custom_a,
            blank_line,
        ])

        self.assertTrue(rule.has_fix())
        fixed = rule.fix(module)

        expected = Module("java_library", [
            comment_name,
            prop_name,
            blank_line,
            comment_defaults,
            prop_defaults,
            prop_static_libs,
            prop_custom_a,
            prop_custom_b,
            blank_line,
        ])
        self.assertEqual(fixed, expected)

if __name__ == "__impl__":
    unittest.impl()
