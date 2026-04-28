import pathlib
import unittest

from ..lint_rules import (
    ApiNameRule, ModuleTypeRule, ApiManifestNameRule,
    ApiNoMainDependenciesRule, MainNameRule,
    MainManifestNameRule, MainApiDependencyRule, MainOtherMainDependencyRule,
    DaggerNameRule
)
from bp.parser import Module, Property, String, List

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

    def assertNoErrors(self):
        if len(self.collector.errors) > 0:
            errors_str = "\n".join(f"- {err.msg}" for err in self.collector.errors)
            self.fail(f"Expected no errors, but found {len(self.collector.errors)} errors:\n{errors_str}")

    def test_ModuleTypeRule_androidLibraryWithManifest_passes(self):
        rule = ModuleTypeRule()
        module = Module("android_library", [
            Property("name", String("foo_api")),
            Property("manifest", String("ApiAndroidManifest.xml"))
        ])
        rule.check(module, [module], self.collector, self.android_bp, self.pod_base_dir)
        self.assertNoErrors()

    def test_ModuleTypeRule_javaLibraryWithoutManifest_passes(self):
        rule = ModuleTypeRule()
        module = Module("java_library", [Property("name", String("foo_api"))])
        rule.check(module, [module] , self.collector, self.android_bp, self.pod_base_dir)
        self.assertNoErrors()

    def test_ModuleTypeRule_javaLibraryWithManifest_fails(self):
        rule = ModuleTypeRule()
        module = Module("java_library", [
            Property("name", String("foo_api")),
            Property("manifest", String("ApiAndroidManifest.xml"))
        ])
        rule.check(module, [module] , self.collector, self.android_bp, self.pod_base_dir)
        self.assertEqual(len(self.collector.errors), 1)

    def test_ApiNameRule_passes(self):
        rule = ApiNameRule("expected_api_name")
        module = Module("java_library", [Property("name", String("expected_api_name"))])
        rule.check(module, [module] , self.collector, self.android_bp, self.pod_base_dir)
        self.assertNoErrors()

    def test_ApiNameRule_fails(self):
        rule = ApiNameRule("expected_api_name")
        module = Module("java_library", [Property("name", String("wrong_api_name"))])
        rule.check(module, [module] , self.collector, self.android_bp, self.pod_base_dir)
        self.assertEqual(len(self.collector.errors), 1)
        self.assertIn("does not match expected name", self.collector.errors[0].msg)

    def test_ApiManifestNameRule_passes(self):
        rule = ApiManifestNameRule()
        module = Module("android_library", [
            Property("name", String("foo_api")),
            Property("manifest", String("ApiAndroidManifest.xml"))
        ])
        rule.check(module, [module] , self.collector, self.android_bp, self.pod_base_dir)
        self.assertNoErrors()

    def test_ApiManifestNameRule_fails(self):
        rule = ApiManifestNameRule()
        module = Module("android_library", [
            Property("name", String("foo_api")),
            Property("manifest", String("WrongManifest.xml"))
        ])
        rule.check(module, [module] , self.collector, self.android_bp, self.pod_base_dir)
        self.assertEqual(len(self.collector.errors), 1)

    def test_ApiNoMainDependenciesRule_passes(self):
        rule = ApiNoMainDependenciesRule()
        module = Module("java_library", [
            Property("name", String("foo_api")),
            Property("static_libs", List([String("other_api")]))
        ])
        rule.check(module, [module] , self.collector, self.android_bp, self.pod_base_dir)
        self.assertNoErrors()

    def test_ApiNoMainDependenciesRule_fails(self):
        rule = ApiNoMainDependenciesRule()
        module = Module("java_library", [
            Property("name", String("foo_api")),
            Property("static_libs", List([String("foo_main")]))
        ])
        rule.check(module, [module] , self.collector, self.android_bp, self.pod_base_dir)
        self.assertEqual(len(self.collector.errors), 1)

    def test_MainNameRule_passes(self):
        rule = MainNameRule("expected_main_name")
        module = Module("java_library", [Property("name", String("expected_main_name"))])
        rule.check(module, [module] , self.collector, self.android_bp, self.pod_base_dir)
        self.assertNoErrors()

    def test_MainNameRule_fails(self):
        rule = MainNameRule("expected_main_name")
        module = Module("java_library", [Property("name", String("wrong_main_name"))])
        rule.check(module, [module] , self.collector, self.android_bp, self.pod_base_dir)
        self.assertEqual(len(self.collector.errors), 1)

    def test_MainManifestNameRule_passes(self):
        rule = MainManifestNameRule()
        module = Module("android_library", [
            Property("name", String("foo_main")),
            Property("manifest", String("AndroidManifest.xml"))
        ])
        rule.check(module, [module] , self.collector, self.android_bp, self.pod_base_dir)
        self.assertNoErrors()

    def test_MainManifestNameRule_fails(self):
        rule = MainManifestNameRule()
        module = Module("android_library", [
            Property("name", String("foo_main")),
            Property("manifest", String("WrongManifest.xml"))
        ])
        rule.check(module, [module] , self.collector, self.android_bp, self.pod_base_dir)
        self.assertEqual(len(self.collector.errors), 1)

    def test_MainApiDependencyRule_passesNoApi(self):
        rule = MainApiDependencyRule("foo_api")
        module = Module("java_library", [
            Property("name", String("foo_main")),
            Property("static_libs", List([String("foo_api")]))
        ])
        rule.check(module, [module] , self.collector, self.android_bp, self.pod_base_dir)
        self.assertNoErrors()

    def test_MainApiDependencyRule_passesWithApi(self):
        rule = MainApiDependencyRule("foo_api")

        api_module = Module("java_library", [
            Property("name", String("foo_api")),
        ])
        main_module = Module("java_library", [
            Property("name", String("foo_main")),
            Property("static_libs", List([String("fooapi"), String("other_api")]))
        ])
        rule.check(
            main_module,
            [api_module, main_module],
            self.collector,
            self.android_bp,
            self.pod_base_dir
        )
        self.assertEqual(len(self.collector.errors), 1)

    def test_MainApiDependencyRule_fails(self):
        rule = MainApiDependencyRule("foo_api")

        api_module = Module("java_library", [
            Property("name", String("foo_api")),
        ])
        main_module = Module("java_library", [
            Property("name", String("foo_main")),
            Property("static_libs", List([String("other_api")]))
        ])
        rule.check(
            main_module,
            [api_module, main_module],
            self.collector,
            self.android_bp,
            self.pod_base_dir
        )
        self.assertEqual(len(self.collector.errors), 1)

    def test_MainOtherMainDependencyRule_passes(self):
        rule = MainOtherMainDependencyRule()
        module = Module("java_library", [
            Property("name", String("foo_main")),
            Property("static_libs", List([String("foo_main"), String("foo_api")]))
        ])
        rule.check(module, [module] , self.collector, self.android_bp, self.pod_base_dir)
        self.assertNoErrors()

    def test_MainOtherMainDependencyRule_fails(self):
        rule = MainOtherMainDependencyRule()
        module = Module("java_library", [
            Property("name", String("foo_main")),
            Property("static_libs", List([String("bar_main")]))
        ])
        rule.check(module, [module] , self.collector, self.android_bp, self.pod_base_dir)
        self.assertEqual(len(self.collector.errors), 1)

    def test_DaggerNameRule_passes(self):
        rule = DaggerNameRule("foo_dagger")
        module = Module("java_library", [Property("name", String("foo_dagger"))])
        rule.check(module, [module] , self.collector, self.android_bp, self.pod_base_dir)
        self.assertNoErrors()

    def test_DaggerNameRule_fails(self):
        rule = DaggerNameRule("foo_dagger")
        module = Module("java_library", [Property("name", String("wrong_dagger"))])
        rule.check(module, [module] , self.collector, self.android_bp, self.pod_base_dir)
        self.assertEqual(len(self.collector.errors), 1)

if __name__ == "__main__":
    unittest.main()
