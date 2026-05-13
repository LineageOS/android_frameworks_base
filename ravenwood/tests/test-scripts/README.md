# Test Scripts

This directory contains test scripts that can't be executed on the build server. We need to run them manually.

Most tests are for testing the build system.

Some tests are executed with `SOONG_ONLY=false`. To avoid unnecessary ninja file regeneration,
all those tests have a `m` prefix, so they'll be sorted after normal tests. Use
`run_same_test_with_make` in a make test to run the "same test" with make. (e.g. delegate from
`m01.sh` to `01.sh`.)

## Notes
- We assume the path doesn't contain any special characters, so we often omits "" for readability.

## Running Tests
- Individual test scripts can be executed directly.
- Use `$ANDROID_BUILD_TOP/frameworks/base/ravenwood/tests/test-scripts/
/run-all.sh` to run all tests.