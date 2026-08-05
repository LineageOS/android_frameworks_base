import io
import logging
import pathlib
import tempfile
import unittest.mock

from bp import parser
from ..create import PodInfo, _create, _has_module, _get_module, _module_name
from ..lint_collector import LintResult

class TestPodCreate(unittest.TestCase):
    TEST_PACKAGE = "com.android.systemui.foo"
    TEST_SUBPACKAGE = "foo"
    TEST_OWNERS = ["john@example.com"]
    TEST_BUGANIZER_COMPONENT = 1234

    def setUp(self):
        self.working_dir = pathlib.Path(tempfile.mkdtemp())
        self.pod_dir = self.working_dir / self.TEST_SUBPACKAGE
        self.src_dir = self.pod_dir / "src"
        self.android_bp = self.pod_dir / "Android.bp"
        self.logger = logging.getLogger(__name__)

    def test_CreateNoModules(self):
        self.assertFalse(self.pod_dir.exists())

        self._basic_create([])

        self.assertTrue(self.pod_dir.exists())
        self.assertTrue((self.pod_dir / "OWNERS").exists())
        self.assertTrue(self.android_bp.exists())

    def test_CreateApi(self):
        self._basic_create(["api"])

        self.assertTrue(self._has_module("api"))
        self._assertExactSrcDirectories("api")

        module = self._get_module("api")

        self.assertEqual(module.module_type, "java_library")
        self.assertEqual(module["name"].value, self._module_name("api"))
        self.assertNotIn("static_libs", module)

    def test_CreateImpl(self):
        self._basic_create(["impl"])

        self.assertTrue(self._has_module("impl"))
        self._assertExactSrcDirectories("impl")

        module = self._get_module("impl")

        self.assertEqual(module.module_type, "java_library")
        self.assertEqual(module["name"].value, self._module_name("impl"))

        self.assertTrue(len(self._get_static_libs(module)) == 0)

    def test_CreateApiAndImpl(self):
        self._basic_create(["api", "impl"])

        self.assertTrue(self._has_module("api"))
        self.assertTrue(self._has_module("impl"))
        self._assertExactSrcDirectories("api", "impl")

        impl_module = self._get_module("impl")

        self.assertIn("static_libs", impl_module)
        self.assertIn(self._module_name("api"), self._get_static_libs(impl_module))

    def test_CreateApiAfterImpl(self):
        self._basic_create(["impl"])

        self.assertFalse(self._has_module("api"))
        self.assertTrue(self._has_module("impl"))
        self._assertExactSrcDirectories("impl")

        self._basic_create(["api"])

        self.assertTrue(self._has_module("api"))
        self.assertTrue(self._has_module("impl"))
        self._assertExactSrcDirectories("api", "impl")

        impl_module = self._get_module("impl")

        self.assertIn("static_libs", impl_module)
        self.assertIn(self._module_name("api"), self._get_static_libs(impl_module))


    def test_CreateImplAfterApi(self):
        self._basic_create(["api"])

        self.assertTrue(self._has_module("api"))
        self.assertFalse(self._has_module("impl"))
        self._assertExactSrcDirectories("api")

        self._basic_create(["impl"])

        self.assertTrue(self._has_module("api"))
        self.assertTrue(self._has_module("impl"))
        self._assertExactSrcDirectories("api", "impl")

        impl_module = self._get_module("impl")

        self.assertIn("static_libs", impl_module)
        self.assertIn(self._module_name("api"), self._get_static_libs(impl_module))

    def test_CreateDagger(self):
        self._basic_create(["dagger"])

        self.assertTrue(self._has_module("dagger"))
        self._assertExactSrcDirectories("api", "dagger", "impl")

        module = self._get_module("dagger")

        self.assertEqual(module.module_type, "java_library")
        self.assertEqual(module["name"].value, self._module_name("dagger"))

        self.assertIn("static_libs", module)
        self.assertIn(self._module_name("api"), self._get_static_libs(module))
        self.assertIn(self._module_name("impl"), self._get_static_libs(module))

    def test_CreateMultiple(self):
        self._basic_create(["api", "dagger", "impl"])

        self.assertTrue(self._has_module("api"))
        self.assertTrue(self._has_module("dagger"))
        self.assertTrue(self._has_module("impl"))
        self._assertExactSrcDirectories("api", "dagger", "impl")

    def test_CreateTestFixtures(self):
        self._basic_create(["test-fixtures"])

        self.assertTrue(self._has_module("fixtureFiles"))
        self._assertExactSrcDirectories("testFixtures")

        module = self._get_module("fixtureFiles")

        self.assertEqual(module.module_type, "filegroup")
        self.assertEqual(module["name"].value, self._module_name("fixtureFiles"))

    def test_CreatePreview(self):
        self._basic_create(["preview"])

        self.assertTrue(self._has_module("preview"))
        self._assertExactSrcDirectories("preview", "impl")

        module = self._get_module("preview")

        self.assertEqual(module.module_type, "java_library")
        self.assertEqual(module["name"].value, self._module_name("preview"))

        self.assertIn("defaults", module)
        self.assertEqual(module["defaults"].value[0].value, "sysui_preview")

        self.assertIn("static_libs", module)
        self.assertIn(self._module_name("impl"), self._get_static_libs(module))

    def test_CreateTest(self):
        self._basic_create(["test"])

        self.assertTrue(self._has_module("testlib"))
        self._assertExactSrcDirectories("api", "impl", "test")

        module = self._get_module("testlib")

        self.assertEqual(module.module_type, "java_library")
        self.assertEqual(module["name"].value, self._module_name("testlib"))

        self.assertIn("defaults", module)
        self.assertEqual(module["defaults"].value[0].value, "sysui_testlib")

        self.assertIn("static_libs", module)
        self.assertIn(self._module_name("api"), self._get_static_libs(module))
        self.assertIn(self._module_name("impl"), self._get_static_libs(module))

    def test_CreateApiManifestWithoutApi(self):
        self._basic_create(["api-manifest"])

        self.assertTrue((self.pod_dir / "ApiAndroidManifest.xml").exists())
        # Creating a manifest implies an api will get created
        self.assertTrue(self._has_module("api"))

        module = self._get_module("api")
        self.assertEqual("android_library", module.module_type)
        self.assertIn("defaults", module)
        self.assertEqual(module["defaults"].value[0].value, "sysui_api")
        self.assertIn("manifest", module)
        self.assertEqual(module["manifest"].value.value, "ApiAndroidManifest.xml")

    def test_CreateApiManifestWithApi(self):
        self._basic_create(["api"])

        self.assertTrue(self._has_module("api"))
        self.assertFalse((self.pod_dir / "ApiAndroidManifest.xml").exists())

        self._basic_create(["api-manifest"])

        self.assertTrue((self.pod_dir / "ApiAndroidManifest.xml").exists())

        module = self._get_module("api")
        self.assertEqual("android_library", module.module_type)
        self.assertIn("defaults", module)
        self.assertEqual(module["defaults"].value[0].value, "sysui_api")
        self.assertIn("manifest", module)
        self.assertEqual(module["manifest"].value.value, "ApiAndroidManifest.xml")

    def test_CreateManifestWithoutImpl(self):
        self._basic_create(["manifest"])

        self.assertTrue((self.pod_dir / "AndroidManifest.xml").exists())
        # Creating a manifest implies an impl will get created
        self.assertTrue(self._has_module("impl"))

        module = self._get_module("impl")
        self.assertEqual("android_library", module.module_type)
        self.assertIn("defaults", module)
        self.assertEqual(module["defaults"].value[0].value, "sysui_impl")
        self.assertIn("manifest", module)
        self.assertEqual(module["manifest"].value.value, "AndroidManifest.xml")

    def test_CreateManifestWithImpl(self):
        self._basic_create(["impl"])

        self.assertTrue(self._has_module("impl"))
        self.assertFalse((self.pod_dir / "AndroidManifest.xml").exists())

        self._basic_create(["manifest"])

        self.assertTrue((self.pod_dir / "AndroidManifest.xml").exists())

        module = self._get_module("impl")
        self.assertEqual("android_library", module.module_type)
        self.assertIn("defaults", module)
        self.assertEqual(module["defaults"].value[0].value, "sysui_impl")
        self.assertIn("manifest", module)
        self.assertEqual(module["manifest"].value.value, "AndroidManifest.xml")

    def test_CreatePreviewManifestWithoutPreview(self):
        self._basic_create(["preview-manifest"])

        self.assertTrue((self.pod_dir / "PreviewAndroidManifest.xml").exists())
        self.assertTrue(self._has_module("preview"))

        module = self._get_module("preview")
        self.assertEqual("android_library", module.module_type)
        self.assertIn("defaults", module)
        self.assertEqual(module["defaults"].value[0].value, "sysui_preview")
        self.assertIn("manifest", module)
        self.assertEqual(module["manifest"].value.value, "PreviewAndroidManifest.xml")

    def test_CreatePreviewManifestWithPreview(self):
        self._basic_create(["preview"])

        self.assertTrue(self._has_module("preview"))
        self.assertFalse((self.pod_dir / "PreviewAndroidManifest.xml").exists())

        self._basic_create(["preview-manifest"])

        self.assertTrue((self.pod_dir / "PreviewAndroidManifest.xml").exists())

        module = self._get_module("preview")
        self.assertEqual("android_library", module.module_type)
        self.assertIn("defaults", module)
        self.assertEqual(module["defaults"].value[0].value, "sysui_preview")
        self.assertIn("manifest", module)
        self.assertEqual(module["manifest"].value.value, "PreviewAndroidManifest.xml")

    def test_CreateTestManifestWithoutTest(self):
        self._basic_create(["test-manifest"])

        self.assertTrue((self.pod_dir / "TestAndroidManifest.xml").exists())
        self.assertTrue(self._has_module("testlib"))

        module = self._get_module("testlib")
        self.assertEqual("android_library", module.module_type)
        self.assertIn("defaults", module)
        self.assertEqual(module["defaults"].value[0].value, "sysui_testlib")
        self.assertIn("manifest", module)
        self.assertEqual(module["manifest"].value.value, "TestAndroidManifest.xml")

    def test_CreateTestManifestWithTest(self):
        self._basic_create(["test"])

        self.assertTrue(self._has_module("testlib"))
        self.assertFalse((self.pod_dir / "TestAndroidManifest.xml").exists())

        self._basic_create(["test-manifest"])

        self.assertTrue((self.pod_dir / "TestAndroidManifest.xml").exists())

        module = self._get_module("testlib")
        self.assertEqual("android_library", module.module_type)
        self.assertIn("defaults", module)
        self.assertEqual(module["defaults"].value[0].value, "sysui_testlib")
        self.assertIn("manifest", module)
        self.assertEqual(module["manifest"].value.value, "TestAndroidManifest.xml")

    def test_CreateApiResWithoutApi(self):
        self._basic_create(["api-res"])

        self.assertTrue((self.src_dir / "apiRes").is_dir())
        self.assertTrue(self._has_module("api"))

        module = self._get_module("api")
        self.assertEqual("android_library", module.module_type)
        self.assertIn("defaults", module)
        self.assertEqual(module["defaults"].value[0].value, "sysui_api")
        self.assertNotIn("manifest", module)
        self.assertIn("package_name", module)
        self.assertEqual(module["package_name"].value.value, self.TEST_PACKAGE)
        self.assertIn("resource_dirs", module)
        self.assertEqual(module["resource_dirs"].value[1].value, "src/apiRes")

    def test_CreateApiResWithApi(self):
        self._basic_create(["api"])

        self.assertTrue(self._has_module("api"))
        self.assertFalse((self.src_dir / "apiRes").exists())

        self._basic_create(["api-res"])

        self.assertTrue((self.src_dir / "apiRes").is_dir())

        module = self._get_module("api")
        self.assertEqual("android_library", module.module_type)
        self.assertIn("defaults", module)
        self.assertEqual(module["defaults"].value[0].value, "sysui_api")
        self.assertNotIn("manifest", module)
        self.assertIn("package_name", module)
        self.assertEqual(module["package_name"].value.value, self.TEST_PACKAGE)
        self.assertIn("resource_dirs", module)
        self.assertEqual(module["resource_dirs"].value[1].value, "src/apiRes")

    def test_CreateApiResAndApiManifest(self):
        self._basic_create(["api-manifest", "api-res"])

        self.assertTrue((self.src_dir / "apiRes").is_dir())
        self.assertTrue((self.pod_dir / "ApiAndroidManifest.xml").exists())
        self.assertTrue(self._has_module("api"))

        module = self._get_module("api")
        self.assertEqual("android_library", module.module_type)
        self.assertIn("defaults", module)
        self.assertEqual(module["defaults"].value[0].value, "sysui_api")
        self.assertIn("manifest", module)
        self.assertEqual(module["manifest"].value.value, "ApiAndroidManifest.xml")
        self.assertNotIn("package_name", module)
        self.assertIn("resource_dirs", module)
        self.assertEqual(module["resource_dirs"].value[1].value, "src/apiRes")

    def test_CreateResWithoutImpl(self):
        self._basic_create(["res"])

        self.assertTrue((self.src_dir / "res").is_dir())
        self.assertTrue(self._has_module("impl"))

        module = self._get_module("impl")
        self.assertEqual("android_library", module.module_type)
        self.assertIn("defaults", module)
        self.assertEqual(module["defaults"].value[0].value, "sysui_impl")
        self.assertNotIn("manifest", module)
        self.assertIn("resource_dirs", module)
        self.assertEqual(module["resource_dirs"].value[1].value, "src/res")
        self.assertIn("package_name", module)
        self.assertEqual(module["package_name"].value.value, self.TEST_PACKAGE)

    def test_CreateResWithImpl(self):
        self._basic_create(["impl"])

        self.assertTrue(self._has_module("impl"))
        self.assertFalse((self.src_dir / "res").exists())

        self._basic_create(["res"])

        self.assertTrue((self.src_dir / "res").is_dir())

        module = self._get_module("impl")
        self.assertEqual("android_library", module.module_type)
        self.assertIn("defaults", module)
        self.assertEqual(module["defaults"].value[0].value, "sysui_impl")
        self.assertNotIn("manifest", module)
        self.assertIn("resource_dirs", module)
        self.assertEqual(module["resource_dirs"].value[1].value, "src/res")
        self.assertIn("package_name", module)
        self.assertEqual(module["package_name"].value.value, self.TEST_PACKAGE)

    def test_CreateResAndManifest(self):
        self._basic_create(["manifest", "res"])

        self.assertTrue((self.src_dir / "res").is_dir())
        self.assertTrue((self.pod_dir / "AndroidManifest.xml").exists())
        self.assertTrue(self._has_module("impl"))

        module = self._get_module("impl")
        self.assertEqual("android_library", module.module_type)
        self.assertIn("defaults", module)
        self.assertEqual(module["defaults"].value[0].value, "sysui_impl")
        self.assertIn("manifest", module)
        self.assertEqual(module["manifest"].value.value, "AndroidManifest.xml")
        self.assertIn("resource_dirs", module)
        self.assertEqual(module["resource_dirs"].value[1].value, "src/res")
        self.assertNotIn("package_name", module)

    def test_CreatePreviewResWithoutPreview(self):
        self._basic_create(["preview-res"])

        self.assertTrue((self.src_dir / "previewRes").is_dir())
        self.assertTrue(self._has_module("preview"))

        module = self._get_module("preview")
        self.assertEqual("android_library", module.module_type)
        self.assertIn("defaults", module)
        self.assertEqual(module["defaults"].value[0].value, "sysui_preview")
        self.assertNotIn("manifest", module)
        self.assertIn("resource_dirs", module)
        self.assertEqual(module["resource_dirs"].value[1].value, "src/previewRes")
        self.assertIn("package_name", module)
        self.assertEqual(module["package_name"].value.value, self.TEST_PACKAGE)

    def test_CreatePreviewResWithPreview(self):
        self._basic_create(["preview"])

        self.assertTrue(self._has_module("preview"))
        self.assertFalse((self.src_dir / "previewRes").exists())

        self._basic_create(["preview-res"])

        self.assertTrue((self.src_dir / "previewRes").is_dir())

        module = self._get_module("preview")
        self.assertEqual("android_library", module.module_type)
        self.assertIn("defaults", module)
        self.assertEqual(module["defaults"].value[0].value, "sysui_preview")
        self.assertNotIn("manifest", module)
        self.assertIn("resource_dirs", module)
        self.assertEqual(module["resource_dirs"].value[1].value, "src/previewRes")
        self.assertIn("package_name", module)
        self.assertEqual(module["package_name"].value.value, self.TEST_PACKAGE)

    def test_CreatePreviewResAndPreviewManifest(self):
        self._basic_create(["preview-manifest", "preview-res"])

        self.assertTrue((self.src_dir / "previewRes").is_dir())
        self.assertTrue((self.pod_dir / "PreviewAndroidManifest.xml").exists())
        self.assertTrue(self._has_module("preview"))

        module = self._get_module("preview")
        self.assertEqual("android_library", module.module_type)
        self.assertIn("defaults", module)
        self.assertEqual(module["defaults"].value[0].value, "sysui_preview")
        self.assertIn("manifest", module)
        self.assertEqual(module["manifest"].value.value, "PreviewAndroidManifest.xml")
        self.assertIn("resource_dirs", module)
        self.assertEqual(module["resource_dirs"].value[1].value, "src/previewRes")
        self.assertNotIn("package_name", module)

    def test_CreateTestResWithoutTest(self):
        self._basic_create(["test-res"])

        self.assertTrue((self.src_dir / "testRes").is_dir())
        self.assertTrue(self._has_module("testlib"))

        module = self._get_module("testlib")
        self.assertEqual("android_library", module.module_type)
        self.assertIn("defaults", module)
        self.assertEqual(module["defaults"].value[0].value, "sysui_testlib")
        self.assertNotIn("manifest", module)
        self.assertIn("resource_dirs", module)
        self.assertEqual(module["resource_dirs"].value[1].value, "src/testRes")
        self.assertIn("package_name", module)
        self.assertEqual(module["package_name"].value.value, self.TEST_PACKAGE)

    def test_CreateTestlibResWithTest(self):
        self._basic_create(["test"])

        self.assertTrue(self._has_module("testlib"))
        self.assertFalse((self.src_dir / "testRes").exists())

        self._basic_create(["test-res"])

        self.assertTrue((self.src_dir / "testRes").is_dir())

        module = self._get_module("testlib")
        self.assertEqual("android_library", module.module_type)
        self.assertIn("defaults", module)
        self.assertEqual(module["defaults"].value[0].value, "sysui_testlib")
        self.assertNotIn("manifest", module)
        self.assertIn("resource_dirs", module)
        self.assertEqual(module["resource_dirs"].value[1].value, "src/testRes")
        self.assertIn("package_name", module)
        self.assertEqual(module["package_name"].value.value, self.TEST_PACKAGE)

    def test_CreateTestlibResAndTestManifest(self):
        self._basic_create(["test-manifest", "test-res"])

        self.assertTrue((self.src_dir / "testRes").is_dir())
        self.assertTrue((self.pod_dir / "TestAndroidManifest.xml").exists())
        self.assertTrue(self._has_module("testlib"))

        module = self._get_module("testlib")
        self.assertEqual("android_library", module.module_type)
        self.assertIn("defaults", module)
        self.assertEqual(module["defaults"].value[0].value, "sysui_testlib")
        self.assertIn("manifest", module)
        self.assertEqual(module["manifest"].value.value, "TestAndroidManifest.xml")
        self.assertIn("resource_dirs", module)
        self.assertEqual(module["resource_dirs"].value[1].value, "src/testRes")
        self.assertNotIn("package_name", module)

    def _basic_create(self, modules):
        pod_info = PodInfo(
            base_directory=self.working_dir,
            sub_package=self.TEST_SUBPACKAGE,
            name=self.TEST_PACKAGE,
            owners=self.TEST_OWNERS if not (self.pod_dir / "OWNERS").exists() else None,
            buganizer_component=(
                self.TEST_BUGANIZER_COMPONENT if not (self.pod_dir / "OWNERS").exists() else None)
        )
        _create(pod_info, modules, self.logger)

    def _parsed_android_bp(self):
        return parser.parse(self.android_bp)

    def _has_module(self, type):
        return _has_module(self.TEST_PACKAGE, type, self._parsed_android_bp())

    def _get_module(self, type):
        return _get_module(self.TEST_PACKAGE, type, self._parsed_android_bp())

    def _module_name(self, type):
        return parser.String(f"{self.TEST_PACKAGE}_{type}")

    def _get_static_libs(self, module):
        return [v for v in module["static_libs"].value if isinstance(v, parser.Primitive)]

    def _assertExactSrcDirectories(self, *args):
        self.assertEqual(
            set(args),
            set(
                d.name
                for d in (self.pod_dir / "src").iterdir()
                if d.is_dir()
            ),
        )

    @unittest.mock.patch("sysui.pod.lint._lint_ast")
    def test_CreateArgsCallsLint(self, mock_lint_ast):
        self._basic_create(["api", "impl"])

        self.assertEqual(mock_lint_ast.call_count, 2)

        # First call: Raw AST before write
        first_call = mock_lint_ast.call_args_list[0]
        self.assertEqual(first_call[0][1], self.android_bp)

        # Second call: Post-write AST from file
        second_call = mock_lint_ast.call_args_list[1]
        self.assertEqual(second_call[0][1], self.android_bp)

    @unittest.mock.patch("sysui.pod.lint._lint_ast")
    @unittest.mock.patch("sys.stderr", new_callable=lambda: io.StringIO())
    def test_CreatePrintsWarningOnLintFailures(self, mock_stderr, mock_lint_ast):
        # We can construct a dummy LintResult and add it to the final collector
        def mock_lint_ast_side_effect(parsed, android_bp_path, collector):
            # To simulate post-write failures, let's add an error to the collector in the second call
            if mock_lint_ast.call_count == 2:
                module = parser.find_module_with_name(parsed, f"{self.TEST_PACKAGE}_api")
                class MockRule:
                    def has_fix(self):
                        return False

                error = LintResult(
                    pod_base_dir=self.working_dir,
                    android_bp_path=self.android_bp,
                    module=module,
                    rule=MockRule(),
                    msg="API module name mismatch"
                )
                collector.add_error(error)

        mock_lint_ast.side_effect = mock_lint_ast_side_effect

        self._basic_create(["api", "impl"])

        stderr_output = mock_stderr.getvalue()
        self.assertIn("The generated pod is contains unexpected lint failures.", stderr_output)
