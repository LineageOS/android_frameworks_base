# Animation API Bivalent Tests for Ravenwood

This directory contains bivalent tests for `android.animation.*` and `android.view.animation.*`
that run both on the real device and on Ravenwood. Since Ravenwood doesn't support any of `Activity`
and `View` related APIs (yet), these tests are written without using them.

This directory is a temporary stop gap until we can run the actual CTS (`CtsViewTestCases` and
`CtsAnimationTestCases`) on Ravenwood when it supports `Activity`, `View`, etc, at which point
we can delete this directory.
