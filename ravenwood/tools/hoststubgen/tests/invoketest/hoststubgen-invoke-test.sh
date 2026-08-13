#!/bin/bash
# Copyright (C) 2023 The Android Open Source Project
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

# This command is expected to be executed with: atest hoststubgen-invoke-test

set -e # Exit when any command files

# This script runs HostStubGen directly with various arguments and make sure
# the tool behaves in the expected way.


echo "# Listing files in the test environment"
ls -lR

echo "# Dumping the environment variables"
env

# Set up the constants and variables

# Bazel sets $TEST_TMPDIR.
export TEMP=$TEST_TMPDIR

if [[ "$TEMP" == "" ]] ; then
  TEMP=./tmp
  mkdir -p $TEMP
fi

cleanup_temp() {
  rm -fr $TEMP/*
}

cleanup_temp

INJAR=hoststubgen-test-tiny-framework.jar
OUTJAR=$TEMP/host.jar

ANNOTATION_FILTER=$TEMP/annotation-filter.txt
POLICY_FILE=$TEMP/policy-file.txt

HOSTSTUBGEN_OUT=$TEMP/output.txt

EXTRA_ARGS=""

# Because of `set -e`, we can't return non-zero from functions, so we store
# HostStubGen result in it.
HOSTSTUBGEN_RC=0

run() {
    echo "Running: $@"
    "$@"
}

# Note, because the build rule will only install hoststubgen.jar, but not the wrapper script,
# we need to execute it manually with the java command.
hoststubgen() {
  echo "Running hoststubgen with: $*"
  java -jar ./hoststubgen.jar "$@"
}

run_hoststubgen() {
  local test_name="$1"
  local annotation_filter="$2"
  local policy="$3"

  echo "# Test: $test_name"

  cleanup_temp

  local filter_arg=""
  local policy_arg=""

  if [[ "$annotation_filter" != "" ]] ; then
    echo "$annotation_filter" > $ANNOTATION_FILTER
    filter_arg="--annotation-allowed-classes-file $ANNOTATION_FILTER"
    echo "=== filter ==="
    cat $ANNOTATION_FILTER
  fi

  if [[ "$policy" != "" ]] ; then
    echo "$policy" > $POLICY_FILE
    policy_arg="--policy-override-file $POLICY_FILE"
    echo "=== policy ==="
    cat $POLICY_FILE
  fi

  local out_arg=""

  if [[ "$OUTJAR" != "" ]] ; then
    out_arg="--out-jar $OUTJAR"
  fi

  local outermostAnnotationCheckArg=""
  if (( "$TEST_OUTERMOST" )); then
      outermostAnnotationCheckArg="--ensure-outermost-class-annotation"
  else
      outermostAnnotationCheckArg="--no-ensure-outermost-class-annotation"
  fi

  hoststubgen \
      --debug \
      --in-jar $INJAR \
      $out_arg \
      --keep-annotation \
          android.hosttest.annotation.HostSideTestKeep \
      --keep-class-annotation \
          android.hosttest.annotation.HostSideTestWholeClassKeep \
      --throw-annotation \
          android.hosttest.annotation.HostSideTestThrow \
      --remove-annotation \
          android.hosttest.annotation.HostSideTestRemove \
      --substitute-annotation \
          android.hosttest.annotation.HostSideTestSubstitute \
      --redirect-annotation \
          android.hosttest.annotation.HostSideTestRedirect \
      --redirection-class-annotation \
          android.hosttest.annotation.HostSideTestRedirectionClass \
      --class-load-hook-annotation \
          android.hosttest.annotation.HostSideTestClassLoadHook \
      --keep-static-initializer-annotation \
          android.hosttest.annotation.HostSideTestStaticInitializerKeep \
      --partially-allowed-annotation \
          android.hosttest.annotation.HostSideTestPartiallyAllowlisted \
      $filter_arg \
      $policy_arg \
      $outermostAnnotationCheckArg \
      $EXTRA_ARGS \
      |& tee $HOSTSTUBGEN_OUT
  HOSTSTUBGEN_RC=${PIPESTATUS[0]}
  echo "HostStubGen exited with $HOSTSTUBGEN_RC"
  return 0
}

assert_file_generated() {
  local file="$1"
  if [[ "$file" == "" ]] ; then
    if [[ -f "$file" ]] ; then
      echo "HostStubGen shouldn't have generated $file"
      return 1
    fi
  else
    if ! [[ -f "$file" ]] ; then
      echo "HostStubGen didn't generate $file"
      return 1
    fi
  fi
}

run_hoststubgen_for_success() {
  local test_name="$1"
  run_hoststubgen "$@"

  if (( $HOSTSTUBGEN_RC != 0 )) ; then
    echo "HostStubGen expected to finish successfully, but failed with $HOSTSTUBGEN_RC: Test=$test_name"
    return 1
  fi

  assert_file_generated "$STUB"
  assert_file_generated "$IMPL"
}

run_hoststubgen_for_failure() {
  local test_name="$1"
  local expected_error_message="$2"
  shift 2

  run_hoststubgen "$test_name" "$@"

  if (( $HOSTSTUBGEN_RC == 0 )) ; then
    echo "HostStubGen expected to fail, but it didn't fail. Test=$test_name"
    return 1
  fi

  # The output should contain the expected message. (note we se fgrep here.)
  grep -Fq "$expected_error_message" $HOSTSTUBGEN_OUT
}

# Start the tests...

# These classes require special care, so let's delete them in most tests...
DELETE_PARTIAL_ANNOTATION_CLASSESS='
class com.android.hoststubgen.test.tinyframework.TinyFrameworkPartiallyAllowlisted$PartiallyAllowlisted remove
class com.android.hoststubgen.test.tinyframework.TinyFrameworkPartiallyAllowlisted$PartialWithWholeClass_bad remove
class com.android.hoststubgen.test.tinyframework.TinyFrameworkPartiallyAllowlisted$PartiallyAllowlistedWithoutAnnot_bad remove
'

# Pass "" as a filter to _not_ add `--annotation-allowed-classes-file`.
run_hoststubgen_for_success "No annotation filter" "" "$DELETE_PARTIAL_ANNOTATION_CLASSESS"

# Now, we use " ", so we do add `--annotation-allowed-classes-file`.
run_hoststubgen_for_failure "No classes are allowed to have annotations" \
    "not allowed to have Ravenwood annotations" \
    " " "$DELETE_PARTIAL_ANNOTATION_CLASSESS"

run_hoststubgen_for_success "All classes allowed (wildcard)" \
    "
* # Allow all classes
" "$DELETE_PARTIAL_ANNOTATION_CLASSESS"

run_hoststubgen_for_failure "All classes disallowed (wildcard)" \
    "not allowed to have Ravenwood annotations" \
    "
!* # Disallow all classes
" "$DELETE_PARTIAL_ANNOTATION_CLASSESS"

# Test multiple allowlist violations reported without sharding (--num-shards 1)
test_multiple_allowlist_violations() {
    echo "# Test: Multiple allowlist violation failures (unsharded)"

    EXTRA_ARGS="--num-shards 1" run_hoststubgen \
        "Multiple allowlist violation failures (unsharded)" \
        "
!* # Disallow all classes
" \
        "$DELETE_PARTIAL_ANNOTATION_CLASSESS"

    if (( $HOSTSTUBGEN_RC == 0 )) ; then
        echo "HostStubGen expected to fail, but it didn't fail."
        return 1
    fi

    grep -Fq "TinyFrameworkAnnotations is not allowed to have Ravenwood annotations" $HOSTSTUBGEN_OUT || {
        echo "Missing expected error for TinyFrameworkAnnotations"
        return 1
    }

    grep -Fq "TinyFrameworkClassWideAnnotations is not allowed to have Ravenwood annotations" $HOSTSTUBGEN_OUT || {
        echo "Missing expected error for TinyFrameworkClassWideAnnotations"
        return 1
    }

    grep -Fq "errors found. See log for details" $HOSTSTUBGEN_OUT || {
        echo "Missing expected summary error count message"
        return 1
    }
}
test_multiple_allowlist_violations

run_hoststubgen_for_failure "Some classes not allowed (1)" \
    "not allowed to have Ravenwood annotations" \
    "
android.hosttest.*
com.android.hoststubgen.*
com.supported.*
" "$DELETE_PARTIAL_ANNOTATION_CLASSESS"

run_hoststubgen_for_failure "Some classes not allowed (2)" \
    "not allowed to have Ravenwood annotations" \
    "
android.hosttest.*
com.android.hoststubgen.*
com.unsupported.*
" "$DELETE_PARTIAL_ANNOTATION_CLASSESS"

run_hoststubgen_for_success "All classes allowed (package wildcard)" \
    "
android.hosttest.*
com.android.hoststubgen.*
com.supported.*
com.unsupported.*
" "$DELETE_PARTIAL_ANNOTATION_CLASSESS"

run_hoststubgen_for_failure "One specific class disallowed" \
    "TinyFrameworkAnnotations is not allowed to have Ravenwood annotations" \
    "
!com.android.hoststubgen.test.tinyframework.TinyFrameworkAnnotations
* # All other classes allowed
" "$DELETE_PARTIAL_ANNOTATION_CLASSESS"

run_hoststubgen_for_success "One specific class disallowed, but it doesn't use annotations" \
    "
!com.android.hoststubgen.test.tinyframework.TinyFrameworkForTextPolicy
* # All other classes allowed
" "$DELETE_PARTIAL_ANNOTATION_CLASSESS"

OUTJAR="" run_hoststubgen_for_success "No output generation" "" "$DELETE_PARTIAL_ANNOTATION_CLASSESS"

# ---------------------------------------------------------------------------------------------
# Tests for method logging hooks validation.
# ---------------------------------------------------------------------------------------------
EXTRA_ARGS="--method-enter-hook MyClass.enter" \
    run_hoststubgen_for_failure "Only --method-enter-hook is set" \
    "Either both --method-enter-hook and --method-exit-hook must be set, or neither." \
    "" "$DELETE_PARTIAL_ANNOTATION_CLASSESS"

EXTRA_ARGS="--method-exit-hook MyClass.exit" \
    run_hoststubgen_for_failure "Only --method-exit-hook is set" \
    "Either both --method-enter-hook and --method-exit-hook must be set, or neither." \
    "" "$DELETE_PARTIAL_ANNOTATION_CLASSESS"

EXTRA_ARGS="--method-enter-hook MyClass.enter --method-exit-hook MyClass.exit" \
    run_hoststubgen_for_success "Both --method-enter-hook and --method-exit-hook are set" \
    "" "$DELETE_PARTIAL_ANNOTATION_CLASSESS"

# ---------------------------------------------------------------------------------------------
# Tests for "partially-allowlisted".
# ---------------------------------------------------------------------------------------------

# Allowlist used by hoststubgen-test-tiny-test.
ALLOWLIST='
com.android.hoststubgen.test.tinyframework.*
com.supported.*
com.unsupported.*
!*
'

run_hoststubgen_for_success 'The settings used by hoststubgen-test-tiny-test' \
    "$ALLOWLIST" \
    '
class com.android.hoststubgen.test.tinyframework.TinyFrameworkPartiallyAllowlisted$PartiallyAllowlisted allow-annotation
    method foo2 allow-annotation

class com.android.hoststubgen.test.tinyframework.TinyFrameworkPartiallyAllowlisted$PartialWithWholeClass_bad remove
class com.android.hoststubgen.test.tinyframework.TinyFrameworkPartiallyAllowlisted$PartiallyAllowlistedWithoutAnnot_bad remove
'

run_hoststubgen_for_failure 'PartiallyAllowlisted does not have allow-annotation' \
    "PartiallyAllowlisted has annotation android.hosttest.annotation.HostSideTestPartiallyAllowlisted, but" \
    "$ALLOWLIST" \
    '
#class com.android.hoststubgen.test.tinyframework.TinyFrameworkPartiallyAllowlisted$PartiallyAllowlisted allow-annotation
#    method foo2 allow-annotation

class com.android.hoststubgen.test.tinyframework.TinyFrameworkPartiallyAllowlisted$PartialWithWholeClass_bad remove
class com.android.hoststubgen.test.tinyframework.TinyFrameworkPartiallyAllowlisted$PartiallyAllowlistedWithoutAnnot_bad remove
'


run_hoststubgen_for_failure 'PartiallyAllowlisted.foo2 does not have allow-annotation' \
    "foo2(I)I is not allowed to have Ravenwood annotations. (Class is partially allowlisted.)" \
    "$ALLOWLIST" \
    '
class com.android.hoststubgen.test.tinyframework.TinyFrameworkPartiallyAllowlisted$PartiallyAllowlisted allow-annotation
#    method foo2 allow-annotation

class com.android.hoststubgen.test.tinyframework.TinyFrameworkPartiallyAllowlisted$PartialWithWholeClass_bad remove
class com.android.hoststubgen.test.tinyframework.TinyFrameworkPartiallyAllowlisted$PartiallyAllowlistedWithoutAnnot_bad remove
'

run_hoststubgen_for_failure 'Partially-allowlisted classes cannot have class-wide policies' \
    "PartialWithWholeClass_bad has class wide annotation android.hosttest.annotation.HostSideTestWholeClassKeep" \
    "$ALLOWLIST" \
    '
class com.android.hoststubgen.test.tinyframework.TinyFrameworkPartiallyAllowlisted$PartiallyAllowlisted allow-annotation
    method foo2 allow-annotation

# Now with allow-annotation
class com.android.hoststubgen.test.tinyframework.TinyFrameworkPartiallyAllowlisted$PartialWithWholeClass_bad allow-annotation

class com.android.hoststubgen.test.tinyframework.TinyFrameworkPartiallyAllowlisted$PartiallyAllowlistedWithoutAnnot_bad remove
'

run_hoststubgen_for_failure 'Partially-allowlisted classes cannot have class-wide policies' \
    "PartiallyAllowlistedWithoutAnnot_bad must have android.hosttest.annotation.HostSideTestPartiallyAllowlisted" \
    "$ALLOWLIST" \
    '
class com.android.hoststubgen.test.tinyframework.TinyFrameworkPartiallyAllowlisted$PartiallyAllowlisted allow-annotation
    method foo2 allow-annotation
class com.android.hoststubgen.test.tinyframework.TinyFrameworkPartiallyAllowlisted$PartialWithWholeClass_bad remove

# Now with allow-annotation
class com.android.hoststubgen.test.tinyframework.TinyFrameworkPartiallyAllowlisted$PartiallyAllowlistedWithoutAnnot_bad allow-annotation
'

run_hoststubgen_for_success 'The settings used by hoststubgen-test-tiny-test' \
    "$ALLOWLIST" \
    '
class com.android.hoststubgen.test.tinyframework.TinyFrameworkPartiallyAllowlisted$PartiallyAllowlisted allow-annotation
    method foo2 allow-annotation
class com.android.hoststubgen.test.tinyframework.TinyFrameworkPartiallyAllowlisted$PartialWithWholeClass_bad remove
class com.android.hoststubgen.test.tinyframework.TinyFrameworkPartiallyAllowlisted$PartiallyAllowlistedWithoutAnnot_bad remove

# NoAnnotations has no annotations at all. Setting "allow-annotation" to it is okay even though
# it does not have an @HostSideTestPartiallyAllowlisted, because it does nott have any other annotations anyway.
class com.android.hoststubgen.test.tinyframework.TinyFrameworkPartiallyAllowlisted$NoAnnotations allow-annotation
'

# Tests for missing outermost annotations.
run_for_outermost_annot_failure() {
    local entry_filter="$1"
    local test_name="$1"
    local expected_error="$2"

    TEST_OUTERMOST=1 HSG_ENTRY_FILTER="$entry_filter" EXTRA_ARGS="--default-throw" \
        run_hoststubgen_for_failure \
        "$test_name" \
        "$expected_error" \
        "* #always allow annotations" \
        '#no policy'
}

run_for_outermost_annot_failure "/BadAnnot01" \
    'BadAnnot01.foo()V has annotations(s) but the (outer-most) class has no annotations'

run_for_outermost_annot_failure "/BadAnnot02" \
    'BadAnnot02.foo has annotations(s) but the (outer-most) class has no annotations'

run_for_outermost_annot_failure "/BadAnnot03" \
    'BadAnnot03$StaticInner has annotations(s) but the outer-most class has no annotations'

run_for_outermost_annot_failure "/BadAnnot04" \
    'BadAnnot04$NonStaticInner has annotations(s) but the outer-most class has no annotations'


run_for_outermost_annot_failure "/BadAnnot11" \
    'BadAnnot11$StaticInner.foo()V has annotations(s) but the (outer-most) class has no annotations'

run_for_outermost_annot_failure "/BadAnnot12" \
    'BadAnnot12$StaticInner.foo has annotations(s) but the (outer-most) class has no annotations'

run_for_outermost_annot_failure "/BadAnnot13" \
    'BadAnnot13$StaticInner$StaticInner2 has annotations(s) but the outer-most class has no annotations'

run_for_outermost_annot_failure "/BadAnnot14" \
    'BadAnnot14$StaticInner$NonStaticInner2 has annotations(s) but the outer-most class has no annotations'


run_for_outermost_annot_failure "/BadAnnot21" \
    'BadAnnot21$NonStaticInner.foo()V has annotations(s) but the (outer-most) class has no annotations'

run_for_outermost_annot_failure "/BadAnnot22" \
    'BadAnnot22$NonStaticInner.foo has annotations(s) but the (outer-most) class has no annotations'

run_for_outermost_annot_failure "/BadAnnot23" \
    'BadAnnot23$NonStaticInner$StaticInner2 has annotations(s) but the outer-most class has no annotations'

run_for_outermost_annot_failure "/BadAnnot24" \
    'BadAnnot24$NonStaticInner$NonStaticInner2 has annotations(s) but the outer-most class has no annotations'

# Good nest annotation test
TEST_OUTERMOST=1 HSG_ENTRY_FILTER="/GoodAnnot" EXTRA_ARGS="--default-throw" run_hoststubgen_for_success 'Good annotations' \
    "* # allow all" \
    "# no policy"

#========================================================================
# Test with multiple input JAR files and a directory.

# We extract $INJAR and create multiple JARs from different sets of files of it,
# and create a directory contain another part.

function multi_input_test() {
    # First, extract all the files in $INJAR.
    echo "# Extracting $extracted_jar_dir..."
    local extracted_jar_dir="./invoketest-jar-ext/"
    run rm -fr "$extracted_jar_dir"
    run mkdir -p "$extracted_jar_dir"

    run ls -l "$INJAR"
    run unzip -o "$INJAR" -d "$extracted_jar_dir" # extract the JAR

    # These are the subsets we use in this test.
    local path1=com/android/hoststubgen/test/tinyframework/exp/
    local path2=com/android/hoststubgen/test/tinyframework/outer/
    local path3=com/android/hoststubgen/test/tinyframework/packagetest/

    # Create two jars from $path1 and $path2 in $INJAR
    echo "# Creating partial jar files..."
    local in_jar1=in-jar-1.jar
    local in_jar2=in-jar-2.jar

    cd "$extracted_jar_dir"
    run zip -r "../$in_jar1" "$path1" # create $in_jar1
    run zip -r "../$in_jar2" "$path2" # create $in_jar2
    cd ..

    #  Then copy $path3 to a standalone directory directory.
    local in_dir="./invoketest-in-dir/"
    run rm -fr "$in_dir"
    run mkdir -p "$in_dir/$path3"
    cp -r "$extracted_jar_dir/$path3"* "$in_dir/$path3"

    # Now, we run hoststubgen on these 2 jars and directory.
    echo "# Running hoststubgen"
    INJAR=$in_jar1 EXTRA_ARGS="--in-jar $in_jar2 --in-dir $in_dir" run_hoststubgen

    # Now, $OUTJAR should contain class files from these 3 inputs.
    echo "# Now, $OUTJAR contains the following files:"
    jar tf "$OUTJAR"

    local expected
    for expected in $path1 $path2 $path3; do
        echo "# Checking $expected..."
        if jar tf "$OUTJAR" | grep -q "$expected.*\.class" ; then
            # Okay, contains a class.
            continue
        fi
        echo "$OUTJAR doesn't contain expected path $expected."
        exit 9
    done
    # Check passed.
}

multi_input_test

#========================================================================

echo "All tests passed"
exit 0
