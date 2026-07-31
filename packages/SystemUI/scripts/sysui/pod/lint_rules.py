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
from .constants import LINT_DISABLE_PREFIX
from .lint_collector import AndroidBpLintResult, ModuleLintResult

def get_all_comments(node):
    if node is None:
        return []
    comments = []
    if isinstance(node, bp.parser.Comment):
        comments.append(node)
    elif isinstance(node, bp.parser.Property):
        comments.extend(get_all_comments(node.name))
        comments.extend(get_all_comments(node.value))
        for c in node.post_comma:
            comments.extend(get_all_comments(c))
    elif isinstance(node, bp.parser.Primitive):
        for c in node.pre_comments:
            comments.extend(get_all_comments(c))
        for c in node.post_comments:
            comments.extend(get_all_comments(c))
        for c in node.post_comma:
            comments.extend(get_all_comments(c))
    elif isinstance(node, bp.parser.Module):
        for item in node:
            if isinstance(item, bp.parser.Property):
                break
            if isinstance(item, bp.parser.Comment):
                comments.append(item)
    elif isinstance(node, (list, bp.parser.List, bp.parser.Map)):
        for item in node:
            if isinstance(item, bp.parser.Comment):
                comments.append(item)
            else:
                comments.extend(get_all_comments(item))
    return comments

class LintRule(abc.ABC):
    def has_fix(self):
        return False

    def fix(self, module):
        raise NotImplementedError

    def is_disabled(self, node, parent=None):
        rule_name = self.__class__.__name__
        comments = get_all_comments(node)

        if parent is not None:
            try:
                idx = parent.index(node)
                for i in range(idx - 1, -1, -1):
                    prev = parent[i]
                    if isinstance(prev, bp.parser.Comment):
                        comments.extend(get_all_comments(prev))
                    elif isinstance(prev, bp.parser.BlankLine):
                        continue
                    else:
                        break
            except (ValueError, TypeError):
                pass

        for comment in comments:
            text = comment.text.strip()
            if text.startswith(LINT_DISABLE_PREFIX):
                disabled_rules_str = text[len(LINT_DISABLE_PREFIX):].strip()
                if not disabled_rules_str:
                    return True
                disabled_rules = [r.strip() for r in disabled_rules_str.split(",")]
                if rule_name in disabled_rules or "all" in disabled_rules:
                    return True
        return False

class AndroidBpRule(LintRule):
    def checkFile(self, parsed, lint_collector, pod_base_dir, android_bp_path):
        if self.is_disabled(parsed):
            return
        self._check_inner(
            parsed,
            lint_collector,
            AndroidBpLintResult.build_factory(pod_base_dir, android_bp_path, self))

    @abc.abstractmethod
    def _check_inner(self, parsed, lint_collector, result_factory):
        pass

class ModuleRule(LintRule):
    """Base class for a stateless lint rule that validates a module."""
    def checkModule(self, module, parsed, lint_collector, pod_base_dir, android_bp_path):
        if self.is_disabled(module, parent=parsed):
            return
        self._check_inner(
            module,
            parsed,
            lint_collector,
            ModuleLintResult.build_factory(pod_base_dir, android_bp_path, module, self))

    @abc.abstractmethod
    def _check_inner(self, module, parsed, lint_collector, result_factory):
        pass

class ModuleTypeRule(ModuleRule):
    """Ensures that modules are either java_library or android_library based on the properties that
    they declare."""
    def should_be_android(self, module):
        additional_manifest_prop = module.get("additional_manifests")
        manifest_prop = module.get("manifest")
        package_name_prop = module.get("package_name")
        resource_dirs_prop = module.get("resource_dirs")
        resource_zips_prop = module.get("resource_zips")
        return (additional_manifest_prop or
                manifest_prop or
                package_name_prop or
                resource_dirs_prop or
                resource_zips_prop)

    def _check_inner(self, module, parsed, lint_collector, result_factory):
        if self.should_be_android(module):
            if module.module_type != "android_library":
                lint_collector.add_error(result_factory(
                    f"Module with manifest and/or resources should be 'android_library', but "
                    "is '{module.module_type}'"))
        ## We Can't properly test for "should be java" currently, as any android_libraries in our
        ## static_libs make the "should be android" property transitive, which we don't test for.
        # elif module.module_type != "java_library":
        #     lint_collector.add_error(result_factory(
        #         f"Module without resources or manifest should be 'java_library', but is "
        #         f"'{module.module_type}'"))

    def has_fix(self):
        return True

    def fix(self, module):
        new_module = copy.deepcopy(module)
        if self.should_be_android(new_module):
            new_module.module_type = "android_library"
        ## We Can't properly test for "should be java" currently, as any android_libraries in our
        ## static_libs make the "should be android" property transitive, which we don't test for.
        # else:
        #     new_module.module_type = "java_library"
        #     new_module = bp.parser.Module(
        #         "java_library",
        #         (prop for prop in new_module if not isinstance(prop, bp.parser.Property) or prop.name.value != "package_name"))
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
                if (not isinstance(lst[0], bp.parser.EndComment) or
                    not isinstance(lst[-1], bp.parser.EndComment) or
                    lst[0].text != "go/keep-sorted start" or
                    lst[-1].text != "go/keep-sorted end"):
                    lint_collector.add_error(result_factory(
                        f"List property '{prop_name}' is not guarded by go/keep-sorted"
                    ))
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

class ApiNoImplDependenciesRule(ModuleRule):
    """Ensures that API modules do not have dependencies on impl pods (modules ending
    in '_impl')."""
    def _check_inner(self, module, parsed, lint_collector, result_factory):
        for dep_prop in ["static_libs", "libs"]:
            deps_prop = module.get(dep_prop)
            if not deps_prop:
                continue
            for dep in deps_prop.value:
                if isinstance(dep, bp.parser.String) and dep.value.endswith("_impl"):
                    lint_collector.add_error(result_factory(
                        f"API module should not depend on impl pod '{dep.value}' in "
                        f"'{dep_prop}'"))

class ImplNameRule(ModuleNameRule):
    def __init__(self, expected_impl_name):
        super().__init__(expected_impl_name, "Impl")

class ImplManifestNameRule(ModuleRule):
    """Ensures that if an impl module has a 'manifest' property, it points to
    'AndroidManifest.xml'."""
    def _check_inner(self, module, parsed, lint_collector, result_factory):
        manifest_prop = module.get("manifest")
        if manifest_prop and manifest_prop.value.value != "AndroidManifest.xml":
            lint_collector.add_error(result_factory(
                f"Impl manifest should be 'AndroidManifest.xml', but is "
                f"'{manifest_prop.value.value}'"))

class ImplApiDependencyRule(ModuleRule):
    """Ensures that the impl module depends on its corresponding API module in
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
                f"Impl module should depend on its API module '{self.expected_api_name}' in "
                f"'static_libs'"))

class ImplOtherImplDependencyRule(ModuleRule):
    """Ensures that the impl module does not depend on other impl pods
    (modules ending in '_impl')."""
    def _check_inner(self, module, parsed, lint_collector, result_factory):
        name = module.get("name").value.value
        for dep_prop in ["static_libs", "libs"]:
            deps_prop = module.get(dep_prop)
            if not deps_prop:
                continue
            for dep in deps_prop.value:
                if isinstance(dep, bp.parser.String) and dep.value.endswith("_impl") and dep.value != name:
                    # Allow dependency if it's a dagger or test-fixtures target (heuristically)
                    if not (dep.value.endswith("_dagger") or dep.value.endswith("_test-fixtures")):
                        lint_collector.add_error(result_factory(
                            f"Impl module should not depend on other impl pod '{dep.value}' in "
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
                "aidl",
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
                    if not self.is_disabled(item, parent=module):
                        lint_collector.add_error(result_factory(
                            f"Property '{prop_name}' is not allowed"
                        ))

class PropertyOrderRule(ModuleRule):
    """Ensures that the properties on a module occur in a specific order."""
    ORDER = [
        "name",
        "defaults",
        "package_name",
        "manifest",
        "libs",
        "static_libs",
        "resource_dirs",
        # Anything that doesn't match will come here at the end.
    ]

    def _check_inner(self, module, parsed, lint_collector, result_factory):
        fixed = self.fix(module)
        if fixed != module:
            name_prop = module.get("name")
            if not name_prop:
                name = module.module_type
            else:
                name = name_prop.value.value

            properties = [item for item in module if isinstance(item, bp.parser.Property)]
            prop_names = [prop.name.value for prop in properties]

            fixed_properties = [item for item in fixed if isinstance(item, bp.parser.Property)]
            fixed_prop_names = [prop.name.value for prop in fixed_properties]

            lint_collector.add_error(result_factory(
                f"Properties of {name} are not in the correct order. "
                f"Expected order: {', '.join(fixed_prop_names)}. "
                f"Actual: {', '.join(prop_names)}"
            ))

    def has_fix(self):
        return True

    def fix(self, module):
        chunks = []
        current_chunk = []
        for item in module:
            if isinstance(item, bp.parser.Property):
                current_chunk.append(item)
                chunks.append(current_chunk)
                current_chunk = []
            else:
                current_chunk.append(item)

        # trailing represents footnote comments or other non-module content.
        trailing = current_chunk

        def get_sort_key(chunk):
            prop = chunk[-1]
            prop_name = prop.name.value
            if prop_name in self.ORDER:
                return (0, self.ORDER.index(prop_name), "")
            else:
                return (1, 0, prop_name)

        chunks.sort(key=get_sort_key)

        reordered = []
        for chunk in chunks:
            reordered.extend(chunk)
        reordered.extend(trailing)

        return bp.parser.Module(module.module_type, reordered)

class BpOrderRule(AndroidBpRule):
    ORDER = [
        "api",
        "apiRes",
        "impl",
        "main",  # TODO: remove once all mains are converted to impls
        "res",
        "dagger",
        "preview",
        "previewRes",
        "test",
        "testRes",
    ]

    def _get_sort_index(self, module):
        if module.module_type == "package":
            return -1

        name_prop = module.get("name")
        if name_prop:
            name = name_prop.value.value
            for idx, s in enumerate(BpOrderRule.ORDER):
                if name.endswith(f"_{s}"):
                    return idx

        return len(BpOrderRule.ORDER)

    def _check_inner(self, parsed, lint_collector, result_factory):
        first_module_checked = False
        last_index = -1

        for module in parsed:
            if not isinstance(module, bp.parser.Module):
                continue

            if not first_module_checked:
                first_module_checked = True
                if module.module_type != "package":
                    lint_collector.add_error(result_factory(f"First declaration must be `package`"))
                else:
                    continue

            name_prop = module.get("name")
            if not name_prop:
                continue

            idx = self._get_sort_index(module)
            if idx < last_index:
                name = name_prop.value.value
                lint_collector.add_error(result_factory(
                    f"Pod module {name} does not appear in order. "
                    f"The order should be {', '.join(BpOrderRule.ORDER)}"))
                break

            last_index = idx

    def has_fix(self):
        return True

    def fix(self, parsed):
        # A chunk represents a module and any content preceding it, like comments.
        # The last item in a chunk will always be a module
        # TODO: Comments trailing a module with no whitespace might belong with the module
        # above them rather than following them?
        chunks = []
        current_chunk = []
        for item in parsed:
            if isinstance(item, bp.parser.Module):
                current_chunk.append(item)
                chunks.append(current_chunk)
                current_chunk = []
            else:
                current_chunk.append(item)

        # trailing represents footnote comments or other non-module content.
        trailing = current_chunk

        chunks.sort(key=lambda chunk: self._get_sort_index(chunk[-1]))

        reordered = []
        for chunk in chunks:
            reordered.extend(chunk)
        reordered.extend(trailing)

        return reordered


class TestNameRule(ModuleNameRule):
    def __init__(self, expected_impl_name):
        super().__init__(expected_impl_name, "Test")
