# Worklog: Fixing RavenwoodUiTest_exp

Date: 2026-05-08

## Issue

Running `atest RavenwoodUiTest_exp` failed with the following exception:
```
java.lang.RuntimeException: Could not launch activity
...
Caused by: java.lang.UnsatisfiedLinkError: 'boolean android.graphics.HardwareRenderer.nIsOoprEnabled()'
        at android.graphics.HardwareRenderer.nIsOoprEnabled(Native Method)
        at android.graphics.HardwareRenderer.isOoprEnabled(HardwareRenderer.java:167)
```

The test `RavenwoodUiTest_exp` relies on `HardwareRenderer` for drawing, but the native method `nIsOoprEnabled` is not implemented in Ravenwood's minimal stub.

## Resolution

To resolve this issue, the `nIsOoprEnabled` native method needs to be ignored in the experimental Ravenwood environment, as out-of-process rendering isn't supported or needed for these UI tests to proceed.

I updated `frameworks/base/ravenwood/texts/ravenwood-framework-policies.txt` to add `method nIsOoprEnabled i` under `class android.graphics.HardwareRenderer exp`. This policy instructs `hoststubgen` to ignore the native method (returning false by default for boolean returns).

After applying this policy change, running `atest RavenwoodUiTest_exp` passes successfully with all 4 tests passing.
