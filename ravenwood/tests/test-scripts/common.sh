set -e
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

# Ensure it's set
: ${ANDROID_BUILD_TOP:?}

# export DRY_RUN=1 # enable dry run

export TESTCASES=${ANDROID_BUILD_TOP:?}/out/host/linux-x86/testcases/
export RUNTIME=$TESTCASES/ravenwood-runtime/

# Echo out the command and run it.
run() {
    {
        echo -n "Running: "
        if (( $DRY_RUN )) ; then
            echo -n "(DRY-RUN) "
        fi
        printf "%Q " "$@" # shell-quote
        echo # new line
    } 1>&2
    if (( $DRY_RUN )) ; then
        return 0
    fi

    "$@"
    rc=$?
    if (( $rc != 0 )) ; then
        echo "command finished with $rc" 1>&2
    fi
    return $rc
}

# Used this function to call the same script without the "m" prefix, with SOONG_ONLY=false
# (Maybe we should automate it in run-all.sh, but for now, we manually create the "m" scripts.)
# For example, if you cann it from `t/m001.sh`, then it'll execute `t/001.sh`.
run_same_test_with_make() {
    # "." is needed because we print the script filename in the output.
    # So the inner script will still have the outer script name in "$0".

    # Test script name, e.g. "m01-xxx.xx".
    local test_name=$(basename "$0")

    # Remove the "m" prefix.
    test_name=${test_name/#m/}

    USE_MAKE=1 . $(dirname "$0")/$test_name
}

# Clean the host testcases dir.
do_clean_testcases() {
    run rm -fr "$TESTCASES/"*
}

green() {
    echo -en "\033[0;32;1m$*\033[0m"
}

red() {
    echo -en "\033[0;31;1m$*\033[0m"
}

yellow() {
    echo -en "\033[0;33;1m$*\033[0m"
}

# Print test start header.
test_start() {
    green "[TEST] "
    echo -n "$(basename "$0"): "
    if (( $USE_MAKE )) ; then
        echo -n "(make build) "
    fi
    echo "$@"
}

skip() {
    yellow "[SKIP] "
    echo -n "$(basename "$0"): "
    echo "$@"
    exit 0
}

runtime_files=(
    extended-mockito-wrapper.jar
    ext.jar
    framework-minus-apex.ravenwood.jar
    framework-modules.ravenwood.jar
    hoststubgen-runtime-helper.jar
    icu4j-icudata-jarjar.jar
    icu4j-icutzdata-jarjar.jar
    json-prebuilt.jar
    kxml2-android.jar
    mockito-ravenwood-prebuilt.jar
    ravenwood-framework.jar
    ravenwood-junit-impl.jar
    services.core.ravenwood-jarjar.jar

    aconfig/metadata/aconfig/boot/all_aconfig_declarations.flag.info
    aconfig/metadata/aconfig/boot/all_aconfig_declarations.val
    aconfig/metadata/aconfig/etc/all_aconfig_declarations.pb
    aconfig/metadata/aconfig/etc/all_aconfig_declarations.textproto
    aconfig/metadata/aconfig/maps/all_aconfig_declarations.flag.map
    aconfig/metadata/aconfig/maps/all_aconfig_declarations.package.map

    # We only check certain selected files below...
    fonts/fonts.xml
    fonts/DroidSansMono.ttf

    hyph-data/hyph-en-us.hyb

    keymaps/Generic.kl

    lib64/libandroid_runtime.so
    lib64/libbase.so

    ravenwood-data/build.prop
    ravenwood-data/framework-res.apk
    ravenwood-data/ravenwood-build.prop
    ravenwood-data/ravenwood-classpath.txt
    ravenwood-data/ravenwood-empty-res.apk
)

# Make sure the above files exist in ravenwood-runtime.
ensure_runtime_files() {
    local f
    for f in "${runtime_files[@]}"; do
        run test -f $RUNTIME/$f
    done
}


# Reset certain soong settings to the default state.
run unset SOONG_ONLY
# We don't unset ALLOW_MISSING_DEPENDENCIES because some workspaces (e.g. without-vendor)
# require it to be set to true to build.
# run unset ALLOW_MISSING_DEPENDENCIES

# Set USE_MAKE=1 to run a script in make mode.
if (( $USE_MAKE )) ; then
    run export SOONG_ONLY=false
fi
