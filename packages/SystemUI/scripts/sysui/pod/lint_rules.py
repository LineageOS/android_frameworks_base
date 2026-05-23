# Copyright (C) 2026 The Android Open Source Project
#
# Licensed under the Apache License, Version 2.0 (the "License");
# you may not use this file except in compliance with the License.
# You may obtain a copy of the License at
#
#      http://www.apache.org/licenses/LICENSE-2.0
#
# Unless required by applicable law or agreed to in writing, software
# distributed under the License is distributed on an "AS IS" BASIS,
# WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
# See the License for the specific language governing permissions and
# limitations under the License.

import abc
import copy

import bp
from .lint_collector import LintResult

class ModuleRule(abc.ABC):
    """Base class for a stateless lint rule that validates a module."""
    def check(self, module, parsed, lint_collector, pod_base_dir, android_bp_path):
        self._check_inner(
            module,
            parsed,
            lint_collector,
            LintResult.build_factory(pod_base_dir, android_bp_path, module, self))

    @abc.abstractmethod
    def _check_inner(self, module, parsed, lint_collector, result_factory):
        pass

    def has_fix(self):
        return False

    def fix(self, module):
        raise NotImplementedError

class ModuleTypeRule(ModuleRule):
    """Ensures that modules are either java_library or android_library based on the properties that
    they declare."""
    def should_be_android(self, module):
        additional_manifest_prop = module.get("additional_manifests")
        manifest_prop = module.get("manifest")
        resource_dirs_prop = module.get("resource_dirs")
        resource_zips_prop = module.get("resource_zips")
        return additional_manifest_prop or manifest_prop or resource_dirs_prop or resource_zips_prop

    def _check_inner(self, module, parsed, lint_collector, result_factory):
        if self.should_be_android(module):
            if module.module_type != "android_library":
                lint_collector.add_error(result_factory(
                    f"Module with manifest and/or resources should be 'android_library', but "
                    "is '{module.module_type}'"))
        elif module.module_type != "java_library":
            lint_collector.add_error(result_factory(
                f"Module without resources or manifest should be 'java_library', but is "
                f"'{module.module_type}'"))

    def has_fix(self):
        return True

    def fix(self, module):
        new_module = copy.deepcopy(module)
        if self.should_be_android(new_module):
            new_module.module_type = "android_library"
        else:
            new_module.module_type = "java_library"
            new_module = bp.parser.Module(
                "java_library",
                (prop for prop in new_module if not isinstance(prop, bp.parser.Property) or prop.name.value != "package_name"))
        return new_module

class AlphabetizeListRule(ModuleRule):
    """Forces the values in a list of Strings to be alphabetical.

    Usage on non-string lists and non-lists is undefined."""
    def __init__(self, props_to_sort):
        self.props_to_sort = props_to_sort

    def _check_inner(self, module, parsed, lint_collector, result_factory):
        for prop_name in self.props_to_sort:
            prop = module.get(prop_name)
            if prop and isinstance(prop.value, bp.parser.List):
                lst = prop.value
                values = []
                for item in lst:
                    if isinstance(item, bp.parser.String):
                        values.append(item.value)
                    elif isinstance(item, str):
                        values.append(item)

                if values != sorted(values):
                    lint_collector.add_error(result_factory(
                        f"List property '{prop_name}' is not alphabetized"
                    ))

    def has_fix(self):
        return True

    def fix(self, module):
        new_items = []
        for item in module:
            if (isinstance(item, bp.parser.Property) and
                isinstance(item.value, bp.parser.List) and
                item.name.value in self.props_to_sort):
                sorted_list = self._sort_list(item.value)
                new_items.append(bp.parser.Property(item.name, sorted_list, item.post_comma))
            else:
                new_items.append(item)
        return bp.parser.Module(module.module_type, new_items)

    def _sort_list(self, lst):
        strings = []
        for item in lst:
            if isinstance(item, bp.parser.String):
                strings.append(item)
            elif isinstance(item, str):
                strings.append(bp.parser.String(item))

        sorted_strings = sorted(strings, key=lambda s: s.value)

        new_items = [
            bp.parser.EndComment("// go/keep-sorted start"),
            *sorted_strings,
            bp.parser.EndComment("// go/keep-sorted end")
        ]
        return bp.parser.List(new_items)

class ModuleNameRule(ModuleRule):
    """Ensures that a given module's name property is what is expected."""
    def __init__(self, expected_name, pretty_name):
        self.expected_name = expected_name
        self.pretty_name = pretty_name

    def _check_inner(self, module, parsed, lint_collector, result_factory):
        name = module.get("name").value.value
        if name != self.expected_name:
            lint_collector.add_error(result_factory(
                f"{self.pretty_name} module name '{name}' does not match expected name "
                f"'{self.expected_name}'"))

class ApiNameRule(ModuleNameRule):
    def __init__(self, expected_api_name):
        super().__init__(expected_api_name, "API")

class ApiManifestNameRule(ModuleRule):
    """Ensures that if an API module has a 'manifest' property, it points to
    'ApiAndroidManifest.xml'."""
    def _check_inner(self, module, parsed, lint_collector, result_factory):
        manifest_prop = module.get("manifest")
        if manifest_prop and manifest_prop.value.value != "ApiAndroidManifest.xml":
            lint_collector.add_error(result_factory(
                f"API manifest should be 'ApiAndroidManifest.xml', but is "
                f"'{manifest_prop.value.value}'"))

class ApiNoMainDependenciesRule(ModuleRule):
    """Ensures that API modules do not have dependencies on main pods (modules ending
    in '_main')."""
    def _check_inner(self, module, parsed, lint_collector, result_factory):
        for dep_prop in ["static_libs", "libs"]:
            deps_prop = module.get(dep_prop)
            if not deps_prop:
                continue
            for dep in deps_prop.value:
                if isinstance(dep, bp.parser.String) and dep.value.endswith("_main"):
                    lint_collector.add_error(result_factory(
                        f"API module should not depend on main pod '{dep.value}' in "
                        f"'{dep_prop}'"))

class MainNameRule(ModuleNameRule):
    def __init__(self, expected_main_name):
        super().__init__(expected_main_name, "Main")

class MainManifestNameRule(ModuleRule):
    """Ensures that if an main module has a 'manifest' property, it points to
    'AndroidManifest.xml'."""
    def _check_inner(self, module, parsed, lint_collector, result_factory):
        manifest_prop = module.get("manifest")
        if manifest_prop and manifest_prop.value.value != "AndroidManifest.xml":
            lint_collector.add_error(result_factory(
                f"Main manifest should be 'AndroidManifest.xml', but is "
                f"'{manifest_prop.value.value}'"))

class MainApiDependencyRule(ModuleRule):
    """Ensures that the main module depends on its corresponding API module in
    'static_libs'."""
    def __init__(self, expected_api_name):
        self.expected_api_name = expected_api_name

    def _check_inner(self, module, parsed, lint_collector, result_factory):
        try:
            bp.parser.find_module_with_name(parsed, self.expected_api_name)
        except LookupError:
            # If there is no API module, we don't need to depend on it.
            return

        static_libs_prop = module.get("static_libs")
        api_dep_found = False
        if static_libs_prop:
            for dep in static_libs_prop.value:
                if isinstance(dep, bp.parser.String) and dep.value == self.expected_api_name:
                    api_dep_found = True
                    break
        if not api_dep_found:
            lint_collector.add_error(result_factory(
                f"Main module should depend on its API module '{self.expected_api_name}' in "
                f"'static_libs'"))

class MainOtherMainDependencyRule(ModuleRule):
    """Ensures that the main module does not depend on other main pods
    (modules ending in '_main')."""
    def _check_inner(self, module, parsed, lint_collector, result_factory):
        name = module.get("name").value.value
        for dep_prop in ["static_libs", "libs"]:
            deps_prop = module.get(dep_prop)
            if not deps_prop:
                continue
            for dep in deps_prop.value:
                if isinstance(dep, bp.parser.String) and dep.value.endswith("_main") and dep.value != name:
                    # Allow dependency if it's a dagger or test-fixtures target (heuristically)
                    if not (dep.value.endswith("_dagger") or dep.value.endswith("_test-fixtures")):
                        lint_collector.add_error(result_factory(
                            f"Main module should not depend on other main pod '{dep.value}' in "
                            f"'{dep_prop}'"))

class DaggerNameRule(ModuleNameRule):
    def __init__(self, expected_dagger_name):
        super().__init__(expected_dagger_name, "Dagger")


class AllowedPropertiesRule(ModuleRule):
    """Ensures that only properties with the given names are present in the module."""
    def __init__(self, allowed_properties=None, additional_properties=None):
        self.allowed_properties = allowed_properties
        self.additional_properties = additional_properties

    def _check_inner(self, module, parsed, lint_collector, result_factory):
        allowed = self.allowed_properties
        if allowed is None:
            allowed = [
                "defaults",
                "libs",
                "manifest",
                "name",
                "package_name",
                "resource_dirs",
                "static_libs",
            ]
        else:
            allowed = list(allowed)

        if self.additional_properties is not None:
            allowed.extend(self.additional_properties)

        allowed_set = set(allowed)
        for item in module:
            if isinstance(item, bp.parser.Property):
                prop_name = item.name.value
                if prop_name not in allowed_set:
                    lint_collector.add_error(result_factory(
                        f"Property '{prop_name}' is not allowed"
                    ))

