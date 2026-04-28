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

from collections import OrderedDict
import os
import pathlib
import sys

import bp
from . import create
from .lint_rules import (
    ApiNameRule, ModuleTypeRule, ApiManifestNameRule,
    ApiNoMainDependenciesRule, MainNameRule,
    MainManifestNameRule, MainApiDependencyRule, MainOtherMainDependencyRule,
    DaggerNameRule
)

def initialize_cmd(subparsers):
    lint_parser = subparsers.add_parser(
        "lint",
        help="Validate pods  (TODO: unimplemented)"
    )

    lint_parser.set_defaults(func=lint)

    lint_parser.add_argument(
        "-a", "--all",
        action="store_true",
        help="Whether to parse all pods. Defaults to only pods with pending git changes."
    )

    lint_parser.add_argument(
        "-f", "--fix",
        action="store_true",
        help="Whether to attempt to rewrite Android.bp files with lint errors."
    )


def lint(args):
    os.chdir(os.environ["ANDROID_BUILD_TOP"])
    bps = []
    if not args.all:
        print("Linting only pending changes is not yet supported", file=sys.stderr)
        sys.exit(-1)
    else:
        dirs = create.POD_DIRECTORIES.values()
        bps = bp.locate.find_bp_files(*dirs)
    if not bps:
        print("No Android.bp to lint")
        sys.exit(0)

    lint_collector = LintCollector()
    for android_bp in bps:
        _lint_bp(pathlib.Path(android_bp), lint_collector)
    lint_collector.print_all()

class LintCollector:
    """Collects and groups lint errors by pod base directory, file, and module."""
    def __init__(self):
        self.errors = OrderedDict()

    def add_error(self, result):
        pod_base_dir = str(result.pod_base_dir)
        android_bp = str(result.android_bp.relative_to(result.pod_base_dir))
        module = result.module
        msg = result.msg
        module_name = (module.get("name").value if isinstance(module, bp.parser.Module)
                       and module.get("name") else "unknown")

        if pod_base_dir not in self.errors:
            self.errors[pod_base_dir] = OrderedDict()
        if android_bp not in self.errors[pod_base_dir]:
            self.errors[pod_base_dir][android_bp] = OrderedDict()
        if module_name not in self.errors[pod_base_dir][android_bp]:
            self.errors[pod_base_dir][android_bp][module_name] = []

        self.errors[pod_base_dir][android_bp][module_name].append(msg)

    def print_all(self):
        for pod_base_dir in sorted(self.errors.keys()):
            bps = self.errors[pod_base_dir]
            print(f"{BOLD}{BLUE}{pod_base_dir}:{RESET}")
            for android_bp in sorted(bps.keys()):
                modules = bps[android_bp]
                print(f"    {android_bp}:")
                for module_name in sorted(modules.keys()):
                    msgs = modules[module_name]
                    print(f"        {module_name}:")
                    for msg in msgs:
                        print(f"            {BOLD}{RED}ERROR:{RESET} {msg}")

def _lint_bp(android_bp, lint_collector):
    parsed = bp.parser.parse(android_bp)

    rel_path = None
    pod_base_dir = None
    for pod_base_dir in create.POD_DIRECTORIES.values():
        try:
            rel_path = android_bp.relative_to(pod_base_dir)
            break
        except ValueError:
            continue

    if rel_path is None:
        return

    _check_api(pod_base_dir, rel_path, parsed, lint_collector)
    _check_copyright(pod_base_dir, rel_path, parsed, lint_collector)
    _check_dagger(pod_base_dir, rel_path, parsed, lint_collector)
    _check_main(pod_base_dir, rel_path, parsed, lint_collector)
    _check_package_declaration(pod_base_dir, rel_path, parsed, lint_collector)

def _check_api(pod_base_dir, android_bp_path, parsed, lint_collector):
    package_prefix = _package_prefix(pod_base_dir)

    expected_package_suffix = str(android_bp_path.parent).replace(os.path.sep, '.')
    expected_api_name = f"{package_prefix}{expected_package_suffix}_api"

    full_path = pod_base_dir / android_bp_path

    rules = [
        ApiNameRule(expected_api_name),
        ModuleTypeRule(),
        ApiManifestNameRule(),
        ApiNoMainDependenciesRule(),
    ]

    for module in _module_iterator(parsed, "_api"):
        for rule in rules:
            rule.check(module, lint_collector, full_path, pod_base_dir)

def _check_copyright(pod_base_dir, android_bp, parsed, lint_collector):
    pass

def _check_dagger(pod_base_dir, android_bp_path, parsed, lint_collector):
    package_prefix = _package_prefix(pod_base_dir)
    expected_package_suffix = str(android_bp_path.parent).replace(os.path.sep, '.')
    expected_dagger_name = f"{package_prefix}{expected_package_suffix}_dagger"

    full_path = pod_base_dir / android_bp_path

    rules = [
        DaggerNameRule(expected_dagger_name),
        ModuleTypeRule(),
    ]

    for module in _module_iterator(parsed, "_dagger"):
        for rule in rules:
            rule.check(module, lint_collector, full_path, pod_base_dir)

def _check_main(pod_base_dir, android_bp_path, parsed, lint_collector):
    package_prefix = _package_prefix(pod_base_dir)
    expected_package_suffix = str(android_bp_path.parent).replace(os.path.sep, '.')
    expected_main_name = f"{package_prefix}{expected_package_suffix}_main"
    expected_api_name = f"{package_prefix}{expected_package_suffix}_api"

    full_path = pod_base_dir / android_bp_path

    rules = [
        MainNameRule(expected_main_name),
        ModuleTypeRule(),
        MainManifestNameRule(),
        MainApiDependencyRule(expected_api_name),
        MainOtherMainDependencyRule(),
    ]

    for module in _module_iterator(parsed, "_main"):
        for rule in rules:
            rule.check(module, parsed, lint_collector, full_path, pod_base_dir)

def _check_package_declaration(pod_base_dir, android_bp_path, parsed, lint_collector):
    pass

def _package_prefix(pod_base_dir):
    # Returns the leading package prefix (e.g. com.android.systemui.) based on the directory
    # that a pod is located in, or None if it is not in a pod directory.
    return next((k for k, v in create.POD_DIRECTORIES.items()
                 if pathlib.Path(v) == pod_base_dir), None)

def _module_iterator(parsed, name_suffix):
    for module in parsed:
        if not isinstance(module, bp.parser.Module):
            continue

        name_prop = module.get("name")
        if not name_prop:
            continue

        name = name_prop.value.value
        if not name.endswith(name_suffix):
            continue

        if module.module_type == "java_defaults":
            continue

        yield module

# Standard ANSI codes
RED   = "\033[1;31m"
BLUE  = "\033[1;34m"
CYAN  = "\033[1;36m"
GREEN = "\033[0;32m"
RESET = "\033[0;0m"
BOLD  = "\033[;1m"
