/*
 * Copyright (C) 2023 The Android Open Source Project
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

package com.android.server.power.stats;

import static com.google.common.truth.Truth.assertThat;

import static java.nio.file.StandardOpenOption.WRITE;

import android.os.Handler;
import android.os.Looper;
import android.os.Message;

import androidx.test.runner.AndroidJUnit4;

import com.android.modules.utils.TypedXmlPullParser;
import com.android.modules.utils.TypedXmlSerializer;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.xmlpull.v1.XmlPullParser;
import org.xmlpull.v1.XmlPullParserException;

import java.io.File;
import java.io.IOException;
import java.lang.reflect.Field;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.file.Files;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.ReentrantLock;

@RunWith(AndroidJUnit4.class)
@SuppressWarnings("GuardedBy")
public class PowerStatsStoreTest {
    private static final long MAX_BATTERY_STATS_SNAPSHOT_STORAGE_BYTES = 2 * 1024;

    private PowerStatsStore mPowerStatsStore;
    private File mStoreDirectory;

    @Before
    public void setup() throws IOException {
        mStoreDirectory = Files.createTempDirectory("PowerStatsStoreTest").toFile();
        clearDirectory(mStoreDirectory);

        mPowerStatsStore = new PowerStatsStore(mStoreDirectory,
                MAX_BATTERY_STATS_SNAPSHOT_STORAGE_BYTES, new TestHandler());
    }

    @Test
    public void garbageCollectOldSpans() throws Exception {
        int spanSize = 500;
        final int numberOfSnaps =
                (int) (MAX_BATTERY_STATS_SNAPSHOT_STORAGE_BYTES / spanSize);
        for (int i = 0; i < numberOfSnaps + 2; i++) {
            PowerStatsSpan span = new PowerStatsSpan(i);
            span.addSection(new TestSection(i, spanSize));
            mPowerStatsStore.storePowerStatsSpan(span);
        }

        assertThat(getDirectorySize(mStoreDirectory))
                .isAtMost(MAX_BATTERY_STATS_SNAPSHOT_STORAGE_BYTES);

        List<PowerStatsSpan.Metadata> toc = mPowerStatsStore.getTableOfContents();
        assertThat(toc.size()).isLessThan(numberOfSnaps);
        int minPreservedSpanId = numberOfSnaps - toc.size();
        for (PowerStatsSpan.Metadata metadata : toc) {
            assertThat(metadata.getId()).isAtLeast(minPreservedSpanId);
        }
    }

    @Test
    public void reset() throws Exception {
        for (int i = 0; i < 3; i++) {
            PowerStatsSpan span = new PowerStatsSpan(i);
            span.addSection(new TestSection(i, 42));
            mPowerStatsStore.storePowerStatsSpan(span);
        }

        assertThat(getDirectorySize(mStoreDirectory)).isNotEqualTo(0);

        mPowerStatsStore.reset();

        assertThat(getDirectorySize(mStoreDirectory)).isEqualTo(0);
    }

    @Test
    public void getStorageSize() throws Exception {
        assertThat(mPowerStatsStore.getStorageSize()).isEqualTo(0L);

        for (int i = 0; i < 3; i++) {
            PowerStatsSpan span = new PowerStatsSpan(i);
            span.addSection(new TestSection(i, 42));
            mPowerStatsStore.storePowerStatsSpan(span);
        }

        assertThat(mPowerStatsStore.getStorageSize()).isGreaterThan(0L);
        assertThat(mPowerStatsStore.getStorageSize())
                .isEqualTo(getDirectorySize(new File(mStoreDirectory, "power-stats")));
    }

    private void clearDirectory(File dir) {
        if (dir.exists()) {
            for (File child : dir.listFiles()) {
                if (child.isDirectory()) {
                    clearDirectory(child);
                }
                child.delete();
            }
        }
    }

    private long getDirectorySize(File dir) {
        long size = 0;
        if (dir.exists()) {
            for (File child : dir.listFiles()) {
                if (child.isDirectory()) {
                    size += getDirectorySize(child);
                } else {
                    size += child.length();
                }
            }
        }
        return size;
    }

    @Test
    public void storePowerStatsSpan_writeFailure_handlesExceptionGracefully() {
        PowerStatsSpan span = new PowerStatsSpan(12345L);
        span.addSection(new ThrowingSection());
        mPowerStatsStore.storePowerStatsSpan(span);
        assertThat(mPowerStatsStore.loadPowerStatsSpan(12345L)).isNull();
    }

    @Test
    public void unlockStoreDirectory_whenJvmLockNotAcquired_doesNotThrowNpe()
            throws IOException {
        File invalidStoreRoot = Files.createTempFile("PowerStatsStoreInvalidRoot", ".tmp").toFile();
        try {
            PowerStatsStore store = new PowerStatsStore(invalidStoreRoot,
                    MAX_BATTERY_STATS_SNAPSHOT_STORAGE_BYTES, new TestHandler());
            assertThat(store.loadPowerStatsSpan(12345L)).isNull();
        } finally {
            invalidStoreRoot.delete();
        }
    }

    private static class ThrowingSection extends PowerStatsSpan.Section {
        ThrowingSection() {
            super("throwing-section");
        }

        @Override
        public void write(TypedXmlSerializer serializer) throws IOException {
            throw new IOException("Simulated write error");
        }
    }

    private static class TestSection extends PowerStatsSpan.Section {
        public static final String TYPE = "much-text";

        private final int mSize;
        private final int mValue;

        TestSection(int value, int size) {
            super(TYPE);
            mSize = size;
            mValue = value;
        }

        @Override
        public void write(TypedXmlSerializer serializer) throws IOException {
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < mSize; i++) {
                sb.append("X");
            }
            serializer.startTag(null, "much-text");
            serializer.attributeInt(null, "value", mValue);
            serializer.text(sb.toString());
            serializer.endTag(null, "much-text");
        }

        public static TestSection readXml(TypedXmlPullParser parser) throws XmlPullParserException {
            TestSection section = null;
            int eventType = parser.getEventType();
            while (eventType != XmlPullParser.END_DOCUMENT
                   && !(eventType == XmlPullParser.END_TAG
                        && parser.getName().equals("much-text"))) {
                if (eventType == XmlPullParser.START_TAG && parser.getName().equals("much-text")) {
                    section = new TestSection(parser.getAttributeInt(null, "value"), 0);
                }
            }
            return section;
        }
    }

    @Test
    public void lockStoreDirectory_isReentrant() throws InterruptedException {
        mPowerStatsStore.lockStoreDirectory();
        mPowerStatsStore.lockStoreDirectory(); // Nested call, should not deadlock

        // Start a background thread to check if the directory remains locked
        CountDownLatch threadFinishedLatch = new CountDownLatch(1);
        CountDownLatch lockAttemptStartedLatch = new CountDownLatch(1);
        Thread bgThread = new Thread(() -> {
            lockAttemptStartedLatch.countDown();
            // This should block because the test thread holds the lock
            mPowerStatsStore.lockStoreDirectory();
            mPowerStatsStore.unlockStoreDirectory();
            threadFinishedLatch.countDown();
        });
        bgThread.start();

        // Wait until the background thread starts and runs lockStoreDirectory
        lockAttemptStartedLatch.await(500, TimeUnit.MILLISECONDS);

        // Release the first nested lock. The lock should STILL be held by the test thread.
        mPowerStatsStore.unlockStoreDirectory();

        // Verify background thread is still blocked (cannot finish)
        assertThat(threadFinishedLatch.await(100, TimeUnit.MILLISECONDS)).isFalse();

        // Release the outer lock. Background thread should now unblock.
        mPowerStatsStore.unlockStoreDirectory();

        // Verify background thread finished successfully
        assertThat(threadFinishedLatch.await(1000, TimeUnit.MILLISECONDS)).isTrue();
    }

    @Test
    public void lockStoreDirectory_concurrency() throws InterruptedException {
        CountDownLatch firstLockAcquired = new CountDownLatch(1);
        CountDownLatch lockReleased = new CountDownLatch(1);
        CountDownLatch threadFinished = new CountDownLatch(1);

        Thread threadA = new Thread(() -> {
            mPowerStatsStore.lockStoreDirectory();
            firstLockAcquired.countDown();
            try {
                lockReleased.await(1000, TimeUnit.MILLISECONDS);
            } catch (InterruptedException e) {
                // Ignore
            } finally {
                mPowerStatsStore.unlockStoreDirectory();
            }
        });

        Thread threadB = new Thread(() -> {
            try {
                firstLockAcquired.await(1000, TimeUnit.MILLISECONDS);
            } catch (InterruptedException e) {
                // Ignore
            }
            // This must block until threadA calls unlock
            mPowerStatsStore.lockStoreDirectory();
            mPowerStatsStore.unlockStoreDirectory();
            threadFinished.countDown();
        });

        threadA.start();
        threadB.start();

        // Verify threadA successfully locked the store
        assertThat(firstLockAcquired.await(1000, TimeUnit.MILLISECONDS)).isTrue();
        // Verify threadB is still blocked (has not finished)
        assertThat(threadFinished.await(100, TimeUnit.MILLISECONDS)).isFalse();

        // Release threadA's lock
        lockReleased.countDown();

        // Verify threadB unblocks and finishes successfully
        assertThat(threadFinished.await(1000, TimeUnit.MILLISECONDS)).isTrue();
    }

    @Test
    public void lockStoreDirectory_onLockFailure_closesChannel() throws Exception {
        File lockFile = new File(mStoreDirectory, "power-stats/.lock");
        lockFile.getParentFile().mkdirs();
        lockFile.createNewFile();

        try {
            // Lock the file in the test to force lockStoreDirectory to fail to lock
            try (FileChannel testChannel = FileChannel.open(lockFile.toPath(), WRITE)) {
                try (FileLock testLock = testChannel.lock()) {

                    // This should fail to acquire lock (OverlappingFileLockException)
                    // but it should NOT crash.
                    mPowerStatsStore.lockStoreDirectory();

                    // Verify mJvmLock is null because we failed to acquire it
                    Field jvmLockField = PowerStatsStore.class.getDeclaredField("mJvmLock");
                    jvmLockField.setAccessible(true);
                    FileLock jvmLock = (FileLock) jvmLockField.get(mPowerStatsStore);
                    assertThat(jvmLock).isNull();
                }
            }
        } finally {
            // Clean up the lock state from the failed attempt
            mPowerStatsStore.unlockStoreDirectory();
        }

        // Now that testLock is released, lockStoreDirectory should succeed
        mPowerStatsStore.lockStoreDirectory();

        // Verify mJvmLock is now acquired
        Field jvmLockField = PowerStatsStore.class.getDeclaredField("mJvmLock");
        jvmLockField.setAccessible(true);
        FileLock jvmLock = (FileLock) jvmLockField.get(mPowerStatsStore);
        assertThat(jvmLock).isNotNull();
        assertThat(jvmLock.isValid()).isTrue();

        mPowerStatsStore.unlockStoreDirectory();
        lockFile.delete();
    }

    @Test
    public void unlockStoreDirectory_whenLockNotHeldByCurrentThread_doesNotCrash()
            throws Exception {
        CountDownLatch lockAcquired = new CountDownLatch(1);
        CountDownLatch threadFinished = new CountDownLatch(1);
        CountDownLatch testCompleted = new CountDownLatch(1);

        Thread threadA = new Thread(() -> {
            mPowerStatsStore.lockStoreDirectory();
            lockAcquired.countDown();
            try {
                threadFinished.await(1000, TimeUnit.MILLISECONDS);
                testCompleted.await(1000, TimeUnit.MILLISECONDS);
            } catch (InterruptedException e) {
                // Ignore
            } finally {
                mPowerStatsStore.unlockStoreDirectory();
            }
        });

        Thread threadB = new Thread(() -> {
            try {
                lockAcquired.await(1000, TimeUnit.MILLISECONDS);
            } catch (InterruptedException e) {
                // Ignore
            }
            // Calling unlock from Thread B when Thread A holds the lock
            // This should not raise IllegalMonitorStateException
            mPowerStatsStore.unlockStoreDirectory();
            threadFinished.countDown();
        });

        threadA.start();
        threadB.start();

        assertThat(lockAcquired.await(1000, TimeUnit.MILLISECONDS)).isTrue();
        // Verify Thread B completed without crashing
        assertThat(threadFinished.await(1000, TimeUnit.MILLISECONDS)).isTrue();

        // Verify that the JVM lock remains active (not released by Thread B)
        Field jvmLockField = PowerStatsStore.class.getDeclaredField("mJvmLock");
        jvmLockField.setAccessible(true);
        FileLock jvmLock = (FileLock) jvmLockField.get(mPowerStatsStore);
        assertThat(jvmLock).isNotNull();
        assertThat(jvmLock.isValid()).isTrue();

        // Verify that the Java lock remains locked
        Field fileLockField = PowerStatsStore.class.getDeclaredField("mFileLock");
        fileLockField.setAccessible(true);
        ReentrantLock fileLock = (ReentrantLock) fileLockField.get(mPowerStatsStore);
        assertThat(fileLock.isLocked()).isTrue();

        testCompleted.countDown();
    }

    @Test
    public void operations_whenStoreDirIsFile_doNotCrash() throws IOException {
        File storeDirFile = new File(mStoreDirectory, "power-stats");
        // Ensure parent exists
        storeDirFile.getParentFile().mkdirs();
        // Create "power-stats" as a file
        storeDirFile.createNewFile();

        try {
            // These should not crash (NPE)
            assertThat(mPowerStatsStore.getTableOfContents()).isEmpty();
            assertThat(mPowerStatsStore.getStorageSize()).isEqualTo(0L);
            mPowerStatsStore.reset(); // Should not crash
        } finally {
            storeDirFile.delete();
        }
    }

    private static class TestHandler extends Handler {
        TestHandler() {
            super(Looper.getMainLooper());
        }

        @Override
        public boolean sendMessageAtTime(Message msg, long uptimeMillis) {
            msg.getCallback().run();
            return true;
        }
    }
}
