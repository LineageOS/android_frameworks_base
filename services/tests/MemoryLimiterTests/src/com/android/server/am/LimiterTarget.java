/*
 * Copyright (C) 2026 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.android.server.am;

import static com.android.server.am.TestUtils.STD_DELAY_MS;
import static com.android.server.am.TestUtils.waitUntil;

import static com.google.common.truth.Truth.assertThat;

import static org.junit.Assert.fail;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

/**
 * This class defines the target of a MemoryLimiter.Limiter.  Basically, it wraps access to the
 * files in a cgroup.  For convenience, this may be extended by the helper application or helper
 * service.  This class is stateless and there is no issue with multiple instances pointing to the
 * same uid/pid combination.
 */
class LimiterTarget {

    // The uid of the cgroup.
    final int mUid;

    // The pid of the cgroup.  If this is zero, the cgroup is at the uid level.
    final int mPid;

    // The root path to the cgroup.
    final String mRoot;

    // The process-level constructor.
    LimiterTarget(int uid, int pid) {
        mUid = uid;
        mPid = pid;
        String root = String.format("/sys/fs/cgroup/apps/uid_%d", mUid);
        if (pid != 0) {
            root = root + String.format("/pid_%d", mPid);
        }
        mRoot = root;
    }

    // The uid-level constructor sets the pid to zero.
    LimiterTarget(int uid) {
        this(uid, 0);
    }

    int getPid() {
        return mPid;
    }

    int getUid() {
        return mUid;
    }

    // Return the path to the memcg file.  A null file returns the directory.
    private String file(String file) {
        if (file == null) {
            return mRoot;
        }
        return mRoot + "/" + file;
    }

    // Return the contents of a cgroup file, as a string.
    String cgroupData(String which) throws Exception {
        // The system resets the protections of the memory.events file every time it
        // changes.  Rerun the prepare operation to ensure the data can be read.
        TestUtils.resetCgroup(mUid);
        String path = file(which);
        Path filePath = Paths.get(path);

        // Always specify the Charset, e.g., UTF_8.  This may throw: allow the test to fail.
        return Files.readString(filePath, StandardCharsets.UTF_8).trim();
    }

    // Return the numeric value from a cgroup file.  As a special case, this converts the string
    // "max" to LIMIT_IS_DISABLED (aka, -1).
    private long cgroupValue(String which) {
        try {
            String value = cgroupData(which);

            // The value can be the string "max"; if so, return -1.  Otherwise, the string
            // must be a valid integer.
            if (value.equals("max")) {
                return MemoryLimiter.LIMIT_IS_DISABLED;
            } else {
                return Long.parseLong(value);
            }
        } catch (Exception e) {
            fail(e.toString());
        }
        // Satisfy Java that the function actually returns a value.
        return -1;
    }

    // Return memory.current.
    long currentMemory() {
        return cgroupValue("memory.current");
    }

    // Wait for memory to exceed some value.  This is generally useful to run after a resize()
    // operation: use it to wait for the resize operation to complete.  The delay is quite long but
    // process memory growth takes a long time, especially as the process nears the memory.high
    // limit.
    boolean waitForMemory(long want) {
        return waitUntil(() -> currentMemory() >= want, STD_DELAY_MS * 3);
    }

    // Wait for memory to fall below some value.  This uses the standard wait timeout because
    // shedding memory is (expected to be) very fast.
    boolean waitForMemoryBelow(long limit) {
        return waitUntil(() -> currentMemory() <= limit);
    }

    // Return memory.high.
    long currentMemHigh() {
        return cgroupValue("memory.high");
    }

    // Wait for memory.high to meet some limit.  Return true if it meets the limit.
    boolean waitMemHigh(long want) {
        return waitUntil(() -> currentMemHigh() == want);
    }

    // Expect that memory.high will meet the limit.  This fails if the limit is not met.  The
    // failure generates a useful failure message.
    void expectMemHigh(long want) {
        if (!waitMemHigh(want)) {
            assertThat(currentMemHigh()).isEqualTo(want);
        }
    }

    // Return the current memory.swap.max limit of the helper app, as reported by memcg.
    long currentSwapMax() {
        return cgroupValue("memory.swap.max");
    }

    // Wait for memory.swap.max to meet some limit.  Return true if it meets the limit.
    boolean waitSwapMax(long want) {
        return waitUntil(() -> currentSwapMax() == want);
    }

    // Expect that memory.swap.max meets the requested limit.
    void expectSwapMax(long want) {
        if (!waitSwapMax(want)) {
            assertThat(currentSwapMax()).isEqualTo(want);
        }
    }

    // Expect that the two cgroup limits are set as specified.
    void expectLimits(long mem, long swap) {
        expectMemHigh(mem);
        expectSwapMax(swap);
    }
}
