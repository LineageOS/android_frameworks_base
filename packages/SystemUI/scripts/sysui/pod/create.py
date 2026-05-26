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
import collections
import dataclasses
import datetime
import os
import pathlib
import subprocess
import sys
from xml.sax import saxutils

from bp import composer
from bp import parser
from bp import writer
from . import lint
from .constants import POD_DIRECTORIES
from .lint_collector import LintCollector

TEMPLATE_DIRECTORY = pathlib.Path("templates")
if "ANDROID_BUILD_TOP" in os.environ:
    TEMPLATE_DIRECTORY = (pathlib.Path(os.environ["ANDROID_BUILD_TOP"]) /
                      "frameworks/base/packages/SystemUI/scripts/sysui/templates")

DEFAULT_MODULES = ["api", "main"]


def initialize_cmd(subparsers):
    create_parser = subparsers.add_parser(
        "create",
        help="Create a new pod"
    )

    create_parser.set_defaults(func=create)

    create_parser.add_argument(
        "name",
        help="""Full package name for the pod. Example: com.android.systemui.foo.bar

Everything after the "com.android.systemui" will be turned into a directory structure: foo/bar.

Entering com.android.systemui creates the pod in AOSP. Entering com.google.android.systemui creates
the pod in SystemUIGoogle. Other packages are not supported.
"""
    )

    create_parser.add_argument(
        "-m", "--modules",
        choices=[
            "api",
            "api-manifest",
            "api-res",
            "dagger",
            "main",
            "manifest",
            "preview",
            "preview-manifest",
            "preview-res",
            "res",
            "test",
            "test-fixtures",
            "test-manifest",
            "test-res",
        ],
        action="extend",
        type=str,
        nargs="*",
        help="""What modules or directories to create for the pod. Defaults to 'api' and 'main'."""
    )

    create_parser.add_argument(
        "-o", "--owners",
        action="extend",
        type=str,
        nargs="*",
        help="""Emails to add to the OWNERS file. Defaults to `git config get user.email`."""
    )

    create_parser.add_argument(
        "-b", "--buganizer-component",
        type=int,
        help="""Buganizer Component Id. Required when creating (but not updating) a new pod."""
    )

def create(args):
    name = args.name
    if not any(name.startswith(p) for p in POD_DIRECTORIES.keys()):
        invalid = True
        if not name.startswith("com."):
            name = f"com.android.systemui.{name}"
            inp = input(
                f"Full package name not provided. Assuming ASOP - \"{name}\". Accept? [Y/n]")
            inp = inp or "y"
            if inp.lower() == "y":
                invalid = False
        if invalid:
            print(
                "Invalid package. Must start with one of:\n  "
                + "\n  ".join(POD_DIRECTORIES.keys()),
                file=sys.stderr
            )
            sys.exit(-1)

    modules = args.modules or DEFAULT_MODULES

    base_package = next((p for p in POD_DIRECTORIES.keys() if name.startswith(p)))
    sub_package = name[len(base_package):]

    base_directory = POD_DIRECTORIES[base_package]
    pod_info = PodInfo(
        base_directory=base_directory,
        sub_package=sub_package,
        name=name,
        owners=args.owners,
        buganizer_component=args.buganizer_component
    )
    _create(pod_info, modules)

def _create(pod_info, modules):
    create_base(pod_info)
    android_bp = parser.parse(pod_info.bp_path)

    for m in modules:
        if _has_module(pod_info.name, m, android_bp):
            continue
        match m:
            case "api":
                create_api(pod_info, android_bp)
            case "api-manifest":
                create_api_manifest(pod_info, android_bp)
            case "api-res":
                create_api_res(pod_info, android_bp)
            case "dagger":
                create_dagger(pod_info, android_bp)
            case "main":
                create_main(pod_info, android_bp)
            case "manifest":
                create_manifest(pod_info, android_bp)
            case "preview":
                create_preview(pod_info, android_bp)
            case "preview-manifest":
                create_preview_manifest(pod_info, android_bp)
            case "preview-res":
                create_preview_res(pod_info, android_bp)
            case "res":
                create_res(pod_info, android_bp)
            case "test":
                create_test(pod_info, android_bp)
            case "test-fixtures":
                create_test_fixtures(pod_info, android_bp)
            case "test-manifest":
                create_test_manifest(pod_info, android_bp)
            case "test-res":
                create_test_res(pod_info, android_bp)
            case _:
                print(f"Module type not yet implemented: {m}")
        android_bp.append(parser.BlankLine())

    # TODO: sort the android_bp

    # Run lint on the raw AST before it is written to disk, with fixes turned on.

    lint_collector = LintCollector()
    lint._lint_ast(android_bp, pod_info.bp_path, lint_collector)
    if lint_collector.fixes_available():
        _, fixed_bps = lint_collector.apply_fixes({pod_info.bp_path: android_bp})
        if pod_info.bp_path in fixed_bps:
            android_bp = fixed_bps[pod_info.bp_path]

    # Then write to disk.
    pod_info.bp_path.write_text(writer.write(android_bp))

    # Finally, run lint with fixes turned off on the written file.
    final_collector = LintCollector()
    lint._lint_bp(pod_info.bp_path, final_collector)

    # Print a warning if any lint issues are found.
    if final_collector.has_findings():
        failures_str = final_collector.formatted_results()
        warning_msg = (
            "The generated pod is contains unexpected lint failures. "
            "Please file a bug at http://b/issues/new?component=1203176, and include the below failures for reference:\n\n"
            f"{failures_str}"
        )
        print(warning_msg, file=sys.stderr)

def create_base(pod_info):
    p = pod_info.path
    p.mkdir(parents=True, exist_ok=True)

    if not pod_info.bp_path.is_file():
        pod_info.bp_path.write_text(
            _simple_template_fill("Android.bp.tpl", year=datetime.datetime.now().year)
        )

    has_errors = False
    owners = pod_info.owners
    if not (p / "OWNERS").is_file():
        if pod_info.buganizer_component is None:
            print("Must specify a buganizer-component when creating a new pod.",
                  file=sys.stderr)
            has_errors = True
        if not owners:
            result = subprocess.run(
                ["git", "config", "get", "user.email"], text=True, capture_output=True)
            if result.returncode != 0:
                print(
                    "Failed to obtain email for owners. Please specify one explicitly with -o",
                    file=sys.stderr)
                has_errors = True
            else:
                owners = [result.stdout.strip()]
        if owners and pod_info.buganizer_component is not None:
            (p / "OWNERS").write_text(_simple_template_fill(
                "OWNERS.tpl",
                bug_component_id=pod_info.buganizer_component,
                usernames="\n".join(owners)))
    else:
        if owners:
            print("Can not specify owners when the file already exists. Please update it manually.",
                  file=sys.stderr)
            has_errors = True
        if pod_info.buganizer_component is not None:
            print("Can not specify buganizer-component when the file already exists. "
                  "Please update it manually.",
                  file=sys.stderr)
            has_errors = True

    if has_errors:
        sys.exit(-1)
    return p

def create_api(pod_info, android_bp):
    name = pod_info.name
    directory = pod_info.path
    _create_src_dir(directory, "api")
    api_module = _get_module(pod_info.name, "api", android_bp)

    if api_module is not None:
        return api_module

    api_module = composer.composeModule(
        "java_library",
        _module_name(name, "api"),
        collections.OrderedDict([
            ("defaults", _keep_sorted(_module_defaults("api"))),
            ("libs", [])
        ])
    )

    android_bp.append(api_module)

    # The impl needs to be updated to include the new api.
    main_module = _get_module(name, "main", android_bp)
    if main_module is not None:
        static_libs = main_module.get("static_libs", parser.List([]))
        static_libs.value.append(parser.String(_module_name(name, "api")))
        static_libs = parser.List(static_libs.value)

        main_module = composer.addProperties(main_module, {"static_libs": static_libs}, update=True)
        composer.upsert_module(main_module, android_bp)

    return api_module

def create_api_manifest(pod_info, android_bp):
    name = pod_info.name
    directory = pod_info.path
    if not (manifest_path := directory / "ApiAndroidManifest.xml").is_file():
        _write_manifest(name, manifest_path)

    api_module = _get_module(name, "api", android_bp)
    if api_module is None:
        api_module = create_api(pod_info, android_bp)


    if not "manifest" in api_module:
        api_module.module_type = "android_library"
        api_module = composer.addProperties(
                api_module, {
                    "defaults": parser.List([parser.String("sysui_api_android")]),
                    "manifest": "ApiAndroidManifest.xml"
                }, update=True)
        composer.upsert_module(api_module, android_bp)

    return api_module


def create_api_res(pod_info, android_bp):
    print("api-res not yet implemented. Skipped.", file=sys.stderr)

def create_dagger(pod_info, android_bp):
    name = pod_info.name
    directory = pod_info.path
    _create_src_dir(directory, "dagger")
    dagger_module = _get_module(name, "dagger", android_bp)
    if dagger_module is not None:
        return dagger_module

    create_api(pod_info, android_bp)
    create_main(pod_info, android_bp)
    dagger_module = composer.composeModule(
        "java_library",
        _module_name(name, "dagger"),
        collections.OrderedDict([
            ("defaults", [_module_defaults("dagger")]),
            ("static_libs", _keep_sorted(
                _module_name(name, "api"),
                _module_name(name, "main"))
             )
        ])
    )

    android_bp.append(dagger_module)

    return dagger_module

def create_main(pod_info, android_bp):
    name = pod_info.name
    directory = pod_info.path
    _create_src_dir(directory, "main")
    main_module = _get_module(name, "main", android_bp)
    if main_module is not None:
        return main_module

    has_api = _has_module(name, "api", android_bp)
    static_libs = []
    if has_api:
        static_libs += [_module_name(name, "api")]

    main_module = composer.composeModule(
        "java_library",
        _module_name(name, "main"),
        collections.OrderedDict([
            ("defaults", [_module_defaults("main")]),
            ("static_libs", _keep_sorted(*static_libs))
        ])
    )

    android_bp.append(main_module)

    return main_module

def create_manifest(pod_info, android_bp):
    name = pod_info.name
    directory = pod_info.path
    if not (manifest_path := directory / "AndroidManifest.xml").is_file():
        _write_manifest(name, manifest_path)

    main_module = _get_module(name, "main", android_bp)
    if main_module is None:
        main_module = create_main(pod_info, android_bp)

    if not "manifest" in main_module:
        main_module.module_type = "android_library"
        main_module = composer.addProperties(
                main_module, {
                    "defaults": parser.List([parser.String("sysui_main_android")]),
                    "manifest": "AndroidManifest.xml"
                }, update=True)
        composer.upsert_module(main_module, android_bp)

    return main_module

def create_preview(pod_info, android_bp):
    name = pod_info.name
    directory = pod_info.path
    _create_src_dir(directory, "preview")
    preview_module = _get_module(name, "preview", android_bp)
    if preview_module is not None:
        return preview_module

    create_main(pod_info, android_bp)
    preview_module = composer.composeModule(
        "java_library",
        _module_name(name, "preview"),
        collections.OrderedDict([
            ("defaults", [_module_defaults("preview")]),
            ("static_libs", _keep_sorted(
                _module_name(name, "main"),
            ))
        ])
    )

    android_bp.append(preview_module)

    return preview_module

def create_preview_manifest(pod_info, android_bp):
    name = pod_info.name
    directory = pod_info.path
    if not (manifest_path := directory / "PreviewAndroidManifest.xml").is_file():
        _write_manifest(name, manifest_path)

    preview_module = _get_module(name, "preview", android_bp)
    if preview_module is None:
        preview_module = create_preview(pod_info, android_bp)

    if not "manifest" in preview_module:
        preview_module.module_type = "android_library"
        preview_module = composer.addProperties(
                preview_module, {
                    "defaults": parser.List([parser.String("sysui_preview_android")]),
                    "manifest": "PreviewAndroidManifest.xml"
                }, update=True)
        composer.upsert_module(preview_module, android_bp)

    return preview_module

def create_preview_res(pod_info, android_bp):
    print("preview-res not yet implemented. Skipped.", file=sys.stderr)

def create_res(pod_info, android_bp):
    print("res not yet implemented. Skipped.", file=sys.stderr)

def create_test(pod_info, android_bp):
    name = pod_info.name
    directory = pod_info.path
    _create_src_dir(directory, "test")
    test_module = _get_module(name, "testlib", android_bp)
    if test_module is not None:
        return test_module

    create_api(pod_info, android_bp)
    create_main(pod_info, android_bp)
    test_module = composer.composeModule(
        "java_library",
        _module_name(name, "testlib"),
        collections.OrderedDict([
            ("defaults", [_module_defaults("testlib")]),
            ("static_libs", _keep_sorted(
                _module_name(name, "api"),
                _module_name(name, "main"),
            ))
        ])
    )

    android_bp.append(test_module)

    return test_module

def create_test_fixtures(pod_info, android_bp):
    name = pod_info.name
    directory = pod_info.path
    _create_src_dir(directory, "testFixtures")
    fixtures_module = _get_module(name, "fixtureFiles", android_bp)
    if fixtures_module is not None:
        return fixtures_module

    fixtures_module = composer.composeModule(
        "filegroup",
        _module_name(name, "fixtureFiles"),
        collections.OrderedDict([
            ("defaults", [_module_defaults("fixtureFiles")]),
        ])
    )

    android_bp.append(fixtures_module)

    return fixtures_module

def create_test_manifest(pod_info, android_bp):
    name = pod_info.name
    directory = pod_info.path
    if not (manifest_path := directory / "TestAndroidManifest.xml").is_file():
        _write_manifest(name, manifest_path)

    test_module = _get_module(name, "testlib", android_bp)
    if test_module is None:
        test_module = create_test(pod_info, android_bp)

    if not "manifest" in test_module:
        test_module.module_type = "android_library"
        test_module = composer.addProperties(
                test_module, {
                    "defaults": parser.List([parser.String("sysui_testlib_android")]),
                    "manifest": "TestAndroidManifest.xml"
                }, update=True)
        composer.upsert_module(test_module, android_bp)

    return test_module

def create_test_res(pod_info, android_bp):
    print("test-res not yet implemented. Skipped.", file=sys.stderr)

@dataclasses.dataclass
class PodInfo:
    base_directory: str
    sub_package: str
    name: str
    owners: list
    buganizer_component: int

    @property
    def path(self):
        return pathlib.Path(self.base_directory / self.sub_package.replace('.', '/'))

    @property
    def bp_path(self):
        return self.path / "Android.bp"

def _has_module(name, type, android_bp):
    return _get_module(name, type, android_bp) is not None

def _get_module(name, type, android_bp):
    for m in android_bp:
        if not isinstance(m, parser.Module):
            continue

        if "name" not in m:
            continue  # Assume modules without names are not for us to mess with, like `package`

        if m["name"].value.value == _module_name(name, type):
            return m

    return None

def _module_name(name, type):
    return f"{name}_{type}"

def _module_defaults(type):
    return f"sysui_{type}"

def _keep_sorted(*args):
    return ([parser.EndComment("// go/keep-sorted start")]
            + list(args)
            + [parser.EndComment("// go/keep-sorted end")])

def _simple_template_fill(template, /, **kwargs):
    with open(TEMPLATE_DIRECTORY / template) as tpl:
        content = tpl.read()

        return content.format(
            **kwargs
        )

def _write_manifest(package_name, manifest_path):
    manifest_path.write_text(
        _simple_template_fill(
            "AndroidManifest.xml.tpl",
            year=datetime.datetime.now().year,
            package_name=saxutils.quoteattr(package_name)
        )
    )

def _create_src_dir(directory, name):
    (directory / "src" / name).mkdir(parents=True, exist_ok=True)

