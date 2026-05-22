import pathlib
import tempfile
import unittest

from bp import parser
from ..create import PodInfo, _create, _has_module, _get_module, _module_name

class TestPodCreate(unittest.TestCase):
    TEST_PACKAGE = "com.android.systemui.foo"
    TEST_SUBPACKAGE = "foo"
    TEST_OWNERS = ["john@example.com"]
    TEST_BUGANIZER_COMPONENT = 1234

    def setUp(self):
        self.working_dir = pathlib.Path(tempfile.mkdtemp())
        self.pod_dir = self.working_dir / self.TEST_SUBPACKAGE
        self.android_bp = self.pod_dir / "Android.bp"

    def test_CreateNoModules(self):
        self.assertFalse(self.pod_dir.exists())

        self._basic_create([])

        self.assertTrue(self.pod_dir.exists())
        self.assertTrue((self.pod_dir / "OWNERS").exists())
        self.assertTrue(self.android_bp.exists())

    def test_CreateApi(self):
        self._basic_create(["api"])

        self.assertTrue(self._has_module("api"))

        module = self._get_module("api")

        self.assertEqual(module.module_type, "java_library")
        self.assertEqual(module["name"].value, self._module_name("api"))
        self.assertNotIn("static_libs", module)

    def test_CreateMain(self):
        self._basic_create(["main"])

        self.assertTrue(self._has_module("main"))

        module = self._get_module("main")

        self.assertEqual(module.module_type, "java_library")
        self.assertEqual(module["name"].value, self._module_name("main"))

        self.assertTrue(len(self._get_static_libs(module)) == 0)

    def test_CreateApiAndMain(self):
        self._basic_create(["api", "main"])

        self.assertTrue(self._has_module("api"))
        self.assertTrue(self._has_module("main"))

        main_module = self._get_module("main")

        self.assertIn("static_libs", main_module)
        self.assertIn(self._module_name("api"), self._get_static_libs(main_module))

    def test_CreateApiAfterMain(self):
        self._basic_create(["main"])

        self.assertFalse(self._has_module("api"))
        self.assertTrue(self._has_module("main"))

        self._basic_create(["api"])

        self.assertTrue(self._has_module("api"))
        self.assertTrue(self._has_module("main"))

        main_module = self._get_module("main")

        self.assertIn("static_libs", main_module)
        self.assertIn(self._module_name("api"), self._get_static_libs(main_module))


    def test_CreateMainAfterApi(self):
        self._basic_create(["api"])

        self.assertTrue(self._has_module("api"))
        self.assertFalse(self._has_module("main"))

        self._basic_create(["main"])

        self.assertTrue(self._has_module("api"))
        self.assertTrue(self._has_module("main"))

        main_module = self._get_module("main")

        self.assertIn("static_libs", main_module)
        self.assertIn(self._module_name("api"), self._get_static_libs(main_module))

    def test_CreateDagger(self):
        self._basic_create(["dagger"])

        self.assertTrue(self._has_module("dagger"))

        module = self._get_module("dagger")

        self.assertEqual(module.module_type, "java_library")
        self.assertEqual(module["name"].value, self._module_name("dagger"))

        self.assertIn("static_libs", module)
        self.assertIn(self._module_name("api"), self._get_static_libs(module))
        self.assertIn(self._module_name("main"), self._get_static_libs(module))

    def test_CreateMultiple(self):
        self._basic_create(["api", "dagger", "main"])

        self.assertTrue(self._has_module("api"))
        self.assertTrue(self._has_module("dagger"))
        self.assertTrue(self._has_module("main"))

    def test_CreateTestFixtures(self):
        self._basic_create(["test-fixtures"])

        self.assertTrue(self._has_module("fixtureFiles"))

        module = self._get_module("fixtureFiles")

        self.assertEqual(module.module_type, "filegroup")
        self.assertEqual(module["name"].value, self._module_name("fixtureFiles"))

    def test_CreatePreview(self):
        self._basic_create(["preview"])

        self.assertTrue(self._has_module("preview"))

        module = self._get_module("preview")

        self.assertEqual(module.module_type, "java_library")
        self.assertEqual(module["name"].value, self._module_name("preview"))

        self.assertIn("defaults", module)
        self.assertEqual(module["defaults"].value[0].value, "sysui_preview")

        self.assertIn("static_libs", module)
        self.assertIn(self._module_name("main"), self._get_static_libs(module))

    def test_CreateTest(self):
        self._basic_create(["test"])

        self.assertTrue(self._has_module("testlib"))

        module = self._get_module("testlib")

        self.assertEqual(module.module_type, "java_library")
        self.assertEqual(module["name"].value, self._module_name("testlib"))

        self.assertIn("defaults", module)
        self.assertEqual(module["defaults"].value[0].value, "sysui_testlib")

        self.assertIn("static_libs", module)
        self.assertIn(self._module_name("api"), self._get_static_libs(module))
        self.assertIn(self._module_name("main"), self._get_static_libs(module))

    def test_CreateApiManifestWithoutApi(self):
        self._basic_create(["api-manifest"])

        self.assertTrue((self.pod_dir / "ApiAndroidManifest.xml").exists())
        # Creating a manifest implies an api will get created
        self.assertTrue(self._has_module("api"))

        module = self._get_module("api")
        self.assertEqual("android_library", module.module_type)
        self.assertIn("defaults", module)
        self.assertEqual(module["defaults"].value[0].value, "sysui_api_android")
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
        self.assertEqual(module["defaults"].value[0].value, "sysui_api_android")
        self.assertIn("manifest", module)
        self.assertEqual(module["manifest"].value.value, "ApiAndroidManifest.xml")

    def test_CreateManifestWithoutMain(self):
        self._basic_create(["manifest"])

        self.assertTrue((self.pod_dir / "AndroidManifest.xml").exists())
        # Creating a manifest mainies an main will get created
        self.assertTrue(self._has_module("main"))

        module = self._get_module("main")
        self.assertEqual("android_library", module.module_type)
        self.assertIn("defaults", module)
        self.assertEqual(module["defaults"].value[0].value, "sysui_main_android")
        self.assertIn("manifest", module)
        self.assertEqual(module["manifest"].value.value, "AndroidManifest.xml")

    def test_CreateManifestWithMain(self):
        self._basic_create(["main"])

        self.assertTrue(self._has_module("main"))
        self.assertFalse((self.pod_dir / "AndroidManifest.xml").exists())

        self._basic_create(["manifest"])

        self.assertTrue((self.pod_dir / "AndroidManifest.xml").exists())

        module = self._get_module("main")
        self.assertEqual("android_library", module.module_type)
        self.assertIn("defaults", module)
        self.assertEqual(module["defaults"].value[0].value, "sysui_main_android")
        self.assertIn("manifest", module)
        self.assertEqual(module["manifest"].value.value, "AndroidManifest.xml")

    def test_CreatePreviewManifestWithoutPreview(self):
        self._basic_create(["preview-manifest"])

        self.assertTrue((self.pod_dir / "PreviewAndroidManifest.xml").exists())
        self.assertTrue(self._has_module("preview"))

        module = self._get_module("preview")
        self.assertEqual("android_library", module.module_type)
        self.assertIn("defaults", module)
        self.assertEqual(module["defaults"].value[0].value, "sysui_preview_android")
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
        self.assertEqual(module["defaults"].value[0].value, "sysui_preview_android")
        self.assertIn("manifest", module)
        self.assertEqual(module["manifest"].value.value, "PreviewAndroidManifest.xml")

    def test_CreateTestManifestWithoutTest(self):
        self._basic_create(["test-manifest"])

        self.assertTrue((self.pod_dir / "TestAndroidManifest.xml").exists())
        self.assertTrue(self._has_module("testlib"))

        module = self._get_module("testlib")
        self.assertEqual("android_library", module.module_type)
        self.assertIn("defaults", module)
        self.assertEqual(module["defaults"].value[0].value, "sysui_testlib_android")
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
        self.assertEqual(module["defaults"].value[0].value, "sysui_testlib_android")
        self.assertIn("manifest", module)
        self.assertEqual(module["manifest"].value.value, "TestAndroidManifest.xml")

    def _basic_create(self, modules):
        pod_info = PodInfo(
            base_directory=self.working_dir,
            sub_package=self.TEST_SUBPACKAGE,
            name=self.TEST_PACKAGE,
            owners=self.TEST_OWNERS if not (self.pod_dir / "OWNERS").exists() else None,
            buganizer_component=(
                self.TEST_BUGANIZER_COMPONENT if not (self.pod_dir / "OWNERS").exists() else None)
        )
        _create(pod_info, modules)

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
