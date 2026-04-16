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

from bp import composer
from bp import parser
from bp import writer

TEMPLATE_DIRECTORY = pathlib.Path("templates")
if "ANDROID_BUILD_TOP" in os.environ:
    TEMPLATE_DIRECTORY = (pathlib.Path(os.environ["ANDROID_BUILD_TOP"]) /
                      "frameworks/base/packages/SystemUI/scripts/sysui/templates")

POD_DIRECTORIES = {
    "com.android.systemui.": "frameworks/base/packages/SystemUI/pods",
    "com.google.android.systemui.": "vendor/unbundled_google/packages/SystemUIGoogle/pods",
}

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
            "fixtures",
            "main",
            "manifest",
            "preview",
            "preview-manifest",
            "preview-res",
            "res",
            "test",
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
    android_bp = parser.parse(pod_info.bp_path)

    for m in modules:
        if _has_module(pod_info.name, m, android_bp):
            continue
        match m:
            case "api":
                create_api(pod_info.name, android_bp)
            case "main":
                create_main(pod_info.name, android_bp)
            case "dagger":
                create_dagger(pod_info.name, android_bp)
            case _:
                print(f"Module type not yet implemented: {m}")
            # TODO support more module types
        android_bp.append(parser.BlankLine())

    # TODO: sort the android_bp

    pod_info.bp_path.write_text(writer.write(android_bp))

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
        (p / "OWNERS").write_text(_simple_template_fill(
            "OWNERS.tpl",
            bug_component_id=pod_info.buganizer_component,
            usernames="\n".join(owners)))
    else:
        if owners:
            print("Can not specify owners when the file already exists. Please update it manually.",
                  file=sys.stderr)
            has_errors = True
        if not pod_info.buganizer_component is None:
            print("Can not specify buganizer-component when the file already exists. "
                  "Please update it manually.",
                  file=sys.stderr)
            has_errors = True

    if has_errors:
        sys.exit(-1)
    return p

def create_api(name, android_bp):
    api_module = composer.composeModule(
        "java_library",
        _module_name(name, "api"),
        collections.OrderedDict([
            ("defaults", _keep_sorted(_module_defaults("api"))),
            ("libs", [])
        ])
    )

    android_bp.append(api_module)

def create_main(name, android_bp):
    main_module = composer.composeModule(
        "java_library",
        _module_name(name, "main"),
        collections.OrderedDict([
            ("defaults", [_module_defaults("main")]),
            ("static_libs", _keep_sorted(_module_name(name, "api")))
        ])
    )

    android_bp.append(main_module)

def create_dagger(name, android_bp):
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

@dataclasses
class PodInfo:
    base_directory: str
    sub_package: str
    name: str
    owners: list
    buganizer_component: int

    @property
    def path(self):
        return pathlib.Path(self.base_directory + "/" + self.sub_package.replace('.', '/'))

    @property
    def bp_path(self):
        return dir / "Android.bp"

def _has_module(name, type, android_bp):
    for m in android_bp:
        if not isinstance(m, parser.Module):
            continue

        if not "name" in m:
            continue  # Assume modules without names are not for us to mess with, like `package`

        if m["name"].value.value == _module_name(name, type):
            return True

    return False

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
