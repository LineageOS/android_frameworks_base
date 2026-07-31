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
package com.android.ravenwoodtest.unittests;

import android.platform.test.ravenwood.RavenwoodStatsFileOpener;

import com.google.common.truth.Expect;

import org.junit.Rule;
import org.junit.Test;

public class RavenwoodStatsFileOpenerTest {
    private static class RavenwoodStatsFileOpenerTestable extends RavenwoodStatsFileOpener {
        RavenwoodStatsFileOpenerTestable(
                String filenameTemplate, String headerLine, String filenameMarker) {
            super(filenameTemplate, headerLine, filenameMarker);
        }

        @Override
        public long getPid() {
            return 111_222;
        }

        @Override
        public long getTimestamp() {
            return 111_222_333_444L;
        }
    }

    @Rule
    public final Expect mExpect = Expect.create();

    @Test
    public void testNotSharded() {
        var target = new RavenwoodStatsFileOpenerTestable("a-%s-b", "HEADER", null);

        mExpect.that(target.getHeaderFileName()).isNull();
        mExpect.that(target.getStatsFilename().toString()).isEqualTo("a-RavenwoodCoreTest-b");
    }

    @Test
    public void testNotShardedNoHeader() {
        var target = new RavenwoodStatsFileOpenerTestable("a-%s-b", null, null);

        mExpect.that(target.getHeaderFileName()).isNull();
        mExpect.that(target.getStatsFilename().toString()).isEqualTo("a-RavenwoodCoreTest-b");
    }

    @Test
    public void testSharded() {
        var target = new RavenwoodStatsFileOpenerTestable("a-%s-b", "HEADER", "MARKER");

        mExpect.that(target.getHeaderFileName().toString()).isEqualTo(
                "a-RavenwoodCoreTest-MARKER-0000000000-0000000000000-header-b");
        mExpect.that(target.getStatsFilename().toString()).isEqualTo(
                "a-RavenwoodCoreTest-MARKER-0000111222-0111222333444-b");
    }

    @Test
    public void testShardedNoHeader() {
        var target = new RavenwoodStatsFileOpenerTestable("a-%s-b", null, "MARKER");

        mExpect.that(target.getHeaderFileName()).isNull();
        mExpect.that(target.getStatsFilename().toString()).isEqualTo(
                "a-RavenwoodCoreTest-MARKER-0000111222-0111222333444-b");
    }
}
