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

import os
import pathlib
import subprocess
import sys

import bp
from .constants import POD_DIRECTORIES
from .lint_collector import LintCollector
from .lint_rules import (
    AlphabetizeListRule, ApiNameRule, BpOrderRule, ModuleTypeRule, ApiManifestNameRule,
    ApiNoMainDependenciesRule, MainNameRule,
    MainManifestNameRule, MainApiDependencyRule, MainOtherMainDependencyRule,
    DaggerNameRule, AllowedPropertiesRule, PropertyOrderRule, TestNameRule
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
        help="Whether to automatically apply any available fixes to lint errors."
    )

    lint_parser.add_argument(
        "--no-fix",
        action="store_true",
        help="Do not prompt to fix any errors found."
    )

    lint_parser.add_argument(
        "bps",
        nargs="*",
        help="Arbitrary Android.bp files to validate."
    )

def lint(args, logger):
    bps = []
    build_top = pathlib.Path(os.environ["ANDROID_BUILD_TOP"]).resolve()

    # If an explicit list of bps is passed in...
    if args.bps:
        for f in args.bps:
            if not f.endswith(".bp"):
                logger.debug(f"Argument '{f}' does not end in '.bp'")
                continue

            abs_path = pathlib.Path(f).resolve()

            if not any((abs_path.is_relative_to(pod_dir.resolve()) for pod_dir in POD_DIRECTORIES.values())):
                # Only analyze bps in our pod directories.
                continue

            try:
                rel_path = abs_path.relative_to(build_top)
                bps.append(rel_path)
            except ValueError:
                logger.error(f"Error: File '{f}' is not under ANDROID_BUILD_TOP ({build_top})")
                sys.exit(-1)
    # else try to detect changed bp files
    elif not args.all:
        cwd = pathlib.Path.cwd().resolve()
        try:
            # Test if we're in a git repo, and if we are, lint any changed bp files
            subprocess.run(
                ["git", "rev-parse", "--is-inside-work-tree"],
                cwd=cwd,
                capture_output=True,
                check=True
            )
            bps = _get_changed_bp_files(build_top, cwd)
        except subprocess.CalledProcessError:
            # If we're not in a git repo then look for changes in all the pod directories we know of
            for pod_dir in POD_DIRECTORIES.values():
                pod_abs = (build_top / pod_dir).resolve()
                bps.extend(_get_changed_bp_files(build_top, pod_abs))

    os.chdir(build_top)

    if not bps and args.all:
        dirs = POD_DIRECTORIES.values()
        bps = bp.locate.find_bp_files(*dirs)

    if not bps:
        logger.info("No Android.bp to lint")
        sys.exit(0)

    lint_collector = LintCollector(logger)
    parsed_bps = {}
    for android_bp in bps:
        parsed_bps[android_bp] = _lint_bp(pathlib.Path(android_bp), lint_collector)
    logger.info(f"{len(bps)} files checked:")
    for android_bp in bps:
        logger.info(f"    {android_bp}")
    lint_collector.print_all()

    if lint_collector.fixes_available():
        if args.no_fix:
            if args.all:
                bp_arg = "-a"
            else:
                bp_arg = ' '.join([str(bp) for bp in bps])
            logger.warn(
                f"Errors found. Fix these by running: \n"
                f"{sys.argv[0]} pod lint -f {bp_arg}")
        else:
            apply_fixes = args.fix
            if not apply_fixes:
                yn = input("Fixes available. Would you like to apply them? (Y/n) ") or 'y'
                apply_fixes = yn.lower() == 'y'
            if apply_fixes:
                (num_fixes, fixed_bps) = lint_collector.apply_fixes(parsed_bps)
                for android_bp, parsed_bp in fixed_bps.items():
                    pathlib.Path(android_bp).write_text(bp.writer.write(parsed_bp))
                logger.info(f"{num_fixes} fixes applied across {len(fixed_bps)} files.")

    if not lint_collector.has_findings():
        logger.info("Everything checks out!")
    else:
        # Exit with error even if fixes were applied since we might not have fixed
        # everything.
        sys.exit(1)

def _get_changed_bp_files(build_top, search_path):
    """Finds modified, added, or untracked .bp files in the Git repository under search_path."""
    bps = []
    if not search_path.exists():
        return bps
    try:
        git_root_res = subprocess.run(
            ["git", "rev-parse", "--show-toplevel"],
            cwd=search_path,
            capture_output=True, text=True, check=True
        )
        git_root = pathlib.Path(git_root_res.stdout.strip())

        git_status_res = subprocess.run(
            ["git", "status", "--porcelain", "-uall", str(search_path)],
            cwd=search_path,
            capture_output=True, text=True, check=True
        )

        for line in git_status_res.stdout.splitlines():
            if len(line) < 4:
                continue
            status = line[:2]
            file_part = line[3:]
            if "->" in file_part:
                file_part = file_part.split("->")[-1].strip()
            file_part = file_part.strip('"')

            abs_path = (git_root / file_part).resolve()
            if abs_path.suffix == ".bp" and abs_path.is_file():
                try:
                    rel_path = abs_path.relative_to(build_top)
                    bps.append(rel_path)
                except ValueError:
                    continue
    except subprocess.CalledProcessError:
        return []

    return bps

def _lint_ast(parsed, android_bp, lint_collector):
    rel_path = None
    pod_base_dir = None
    for pod_base_dir in POD_DIRECTORIES.values():
        try:
            rel_path = android_bp.relative_to(pod_base_dir)
            break
        except ValueError:
            continue

    if rel_path is None:
        return

    if _disable_lint_for_file(parsed):
        return

    _check_api(pod_base_dir, rel_path, parsed, lint_collector)
    _check_copyright(pod_base_dir, rel_path, parsed, lint_collector)
    _check_dagger(pod_base_dir, rel_path, parsed, lint_collector)
    _check_main(pod_base_dir, rel_path, parsed, lint_collector)
    _check_test(pod_base_dir, rel_path, parsed, lint_collector)
    _check_package_declaration(pod_base_dir, rel_path, parsed, lint_collector)

    _check_full_bp(pod_base_dir, rel_path, parsed, lint_collector)

def _lint_bp(android_bp, lint_collector):
    parsed = bp.parser.parse(android_bp)
    _lint_ast(parsed, android_bp, lint_collector)
    return parsed

def _check_api(pod_base_dir, android_bp_path, parsed, lint_collector):
    package_prefix = _package_prefix(pod_base_dir)

    expected_package_suffix = str(android_bp_path.parent).replace(os.path.sep, '.')
    expected_api_name = f"{package_prefix}{expected_package_suffix}_api"

    rules = [
        AllowedPropertiesRule(),
        AlphabetizeListRule(["libs", "static_libs"]),
        ApiManifestNameRule(),
        ApiNameRule(expected_api_name),
        ApiNoMainDependenciesRule(),
        ModuleTypeRule(),
        PropertyOrderRule(),
    ]

    for module in _module_iterator(parsed, "_api"):
        for rule in rules:
            rule.checkModule(module, parsed, lint_collector, pod_base_dir, android_bp_path)

def _check_copyright(pod_base_dir, android_bp, parsed, lint_collector):
    pass

def _check_dagger(pod_base_dir, android_bp_path, parsed, lint_collector):
    package_prefix = _package_prefix(pod_base_dir)
    expected_package_suffix = str(android_bp_path.parent).replace(os.path.sep, '.')
    expected_dagger_name = f"{package_prefix}{expected_package_suffix}_dagger"

    rules = [
        AllowedPropertiesRule(),
        AlphabetizeListRule(["libs", "static_libs"]),
        DaggerNameRule(expected_dagger_name),
        ModuleTypeRule(),
        PropertyOrderRule(),
    ]

    for module in _module_iterator(parsed, "_dagger"):
        for rule in rules:
            rule.checkModule(module, parsed, lint_collector, pod_base_dir, android_bp_path)

def _check_main(pod_base_dir, android_bp_path, parsed, lint_collector):
    package_prefix = _package_prefix(pod_base_dir)
    expected_package_suffix = str(android_bp_path.parent).replace(os.path.sep, '.')
    expected_main_name = f"{package_prefix}{expected_package_suffix}_main"
    expected_api_name = f"{package_prefix}{expected_package_suffix}_api"

    rules = [
        AllowedPropertiesRule(),
        AlphabetizeListRule(["libs", "static_libs"]),
        MainApiDependencyRule(expected_api_name),
        MainManifestNameRule(),
        MainNameRule(expected_main_name),
        MainOtherMainDependencyRule(),
        ModuleTypeRule(),
        PropertyOrderRule(),
    ]

    for module in _module_iterator(parsed, "_main"):
        for rule in rules:
            rule.checkModule(module, parsed, lint_collector, pod_base_dir, android_bp_path)

def _check_test(pod_base_dir, android_bp_path, parsed, lint_collector):
    package_prefix = _package_prefix(pod_base_dir)
    expected_package_suffix = str(android_bp_path.parent).replace(os.path.sep, '.')
    expected_test_name = f"{package_prefix}{expected_package_suffix}_testlib"

    rules = [
        AllowedPropertiesRule(),
        AlphabetizeListRule(["libs", "static_libs"]),
        TestNameRule(expected_test_name),
        ModuleTypeRule(),
        PropertyOrderRule(),
    ]

    for module in _module_iterator(parsed, "_testlib"):
        for rule in rules:
            rule.checkModule(module, parsed, lint_collector, pod_base_dir, android_bp_path)

def _check_full_bp(pod_base_dir, android_bp_path, parsed, lint_collector):
    rules = [
        BpOrderRule(),
    ]

    for rule in rules:
        rule.checkFile(parsed, lint_collector, pod_base_dir, android_bp_path)

def _check_package_declaration(pod_base_dir, android_bp_path, parsed, lint_collector):
    pass

def _package_prefix(pod_base_dir):
    # Returns the leading package prefix (e.g. com.android.systemui.) based on the directory
    # that a pod is located in, or None if it is not in a pod directory.
    return next((k for k, v in POD_DIRECTORIES.items()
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

def _disable_lint_for_file(parsed):
    for entry in parsed:
        disable_lint_instruction = _disable_lint_instruction(entry)
        if disable_lint_instruction is None:
            continue
        if disable_lint_instruction == "whole-file":
            return True
    return False

def _disable_lint_instruction(entry):
    lint_disable_text = "pod-lint-disable:"
    if not isinstance(entry, bp.parser.EndComment):
        return None
    text = entry.text.strip()
    if not text.startswith(lint_disable_text):
        return None
    return text[len(lint_disable_text):].strip()
