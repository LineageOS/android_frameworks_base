# Ravenwood Tools

This directory contains tools used for Ravenwood. See `../README.md` for the overview of the tools.

## Working On HostStubGen And Ravenizer

### Structure Overview
`hoststubgen` and `ravenizer` are both used for bytecode manipulation for Ravenwood, written in Kotlin. They are separate commands reside in the `hoststubgen/` and `ravenizer/` directories respectively, but both are built on top of the same common code in `common/`.

## Tests Overview And Standard Workflow

We have several test modules for these tools, all in `hoststubgen/tests` directory. They are all host tests. (No Android devices are required to run them.) There are two basic tests and two "complicated" tests.
- `hoststubgentest`
  - Basic unit tests. Mainly for utility methods. Run with `atest hoststubgentest`.
  - When a new utility method is added, add tests here.
- `hoststubgen-invoke-test`: Based on a shell script that runs `hoststubgen` with various arguments, which we mostly use to ensure the failure cases -- e.g. ensure `hoststubgen` errors out with an intended error message. Run with `atest hoststubgen-invoke-test`.
- `hoststubgen-test-tiny-test` and `tiny-framework-dump-test`: These two tests are based on the same code base under `hoststubgen/tests/test-tiny-framework/`. They can be executed with `atest` too. See the next section for more details.

### `hoststubgen-test-tiny-test`

On Ravenwood, `hoststubgen` is executed on the real Android code, but when we test `hoststubgen`, we don't want to use the real Android code because we want to make our test hermetic. So instead of using the real "Android framework" code, we have a "tiny-framework" in `hoststubgen/tests/test-tiny-framework/tiny-framework`, and we process it with `hoststubgen` with various annotations (note, we don't use the standard Ravenwood annotations here either for  the same reason. We use the ones in`hoststubgen/tests/src-test-annotations/`) and a policy file (`hoststubgen/tests/test-tiny-framework/annotation-allowed-classes-tiny-framework.txt`). Then, we have a "test" module in `hoststubgen/tests/test-tiny-framework/tiny-test/` that uses "tiny-framework".

When we add a new feature in `hoststubgen`, typically you add "framework classes" in "tiny-framework" using the feature and use that in "tiny-test", run `atest hoststubgen-test-tiny-test` and ensure it passes.

### `tiny-framework-dump-test`

This is another test using the same "tiny-framework" codebase. This dumps the Java bytecode of "tiny-framework", before and after applying `hoststubgen`, and compare them to the golden files in `hoststubgen/tests/test-tiny-framework/golden-output/`. Note we also do the same thing on some `ravenizer` subcommands too, so `golden-output/` contains files for those too.

Typically, when you make changes to "tiny-framework" and `hoststubgen-test-tiny-test` fully passes, you run `hoststubgen/tests/test-tiny-framework/diff-and-update-golden.sh -u` to update the golden files. Then you run `git diff` (NOTE: make sure to run it in `hoststubgen/tests/test-tiny-framework/` directory, not in `$ANDROID_BUILD_TOP`, which is not a git top directory) and ensure the changes are all intended.

Also note, `tiny-framework-dump-test` checks the `hoststubgen-test-tiny-framework-stats.txt` file too, which is a summary of the HSG processing -- e.g. what methods are exposed, etc -- which often changes when you update HSG and/or "tiny-framework".

### Lastly, Run Ravenwood "Smoke" Tests To Ensure No Tests Are Broken

When you make changes to `hoststubgen` and `ravenizer` and all the above tests pass, run `$ANDROID_BUILD_TOP/frameworks/base/ravenwood/scripts/run-ravenwood-tests.sh -s` to run most actual Ravenwood tests in "smoke" mode (which skips slow tests, etc), and make sure there's no regression.
