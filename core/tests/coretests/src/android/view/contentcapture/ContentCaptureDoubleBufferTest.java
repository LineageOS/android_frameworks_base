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

package android.view.contentcapture;

import static android.view.contentcapture.ContentCaptureSingleBuffer.readAutofillId;

import static com.google.common.truth.Truth.assertThat;

import static org.junit.Assert.assertThrows;

import android.view.autofill.AutofillId;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Random;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Tests for {@link ContentCaptureDoubleBuffer}.
 */
@android.platform.test.annotations.DisabledOnRavenwood
@SmallTest
@RunWith(AndroidJUnit4.class)
public class ContentCaptureDoubleBufferTest {

    private static final int BUFFER_SIZE = 1024 * 1024; // 1MB
    private ByteBuffer mBuffer;
    private ContentCaptureDoubleBuffer mProducerDoubleBuffer;
    private ContentCaptureDoubleBuffer mConsumerDoubleBuffer;

    private static final int OFFSET_STATE = 4;

    @Before
    public void setUp() {
        mBuffer = ByteBuffer.allocateDirect(BUFFER_SIZE).order(ByteOrder.nativeOrder());
        // Initialize with 0
        for (int i = 0; i < BUFFER_SIZE; i++) {
            mBuffer.put(i, (byte) 0);
        }
        mBuffer.clear();

        mProducerDoubleBuffer = ContentCaptureDoubleBuffer.create(mBuffer);
        mConsumerDoubleBuffer = ContentCaptureDoubleBuffer.attach(mBuffer);
    }

    @Test
    public void testConstructor_initializesBufferState() {
        int state = mBuffer.getInt(OFFSET_STATE);
        // Initial state: Read=None(0), Write=None(0), Avail=A(0), Ver=0
        // Packed: 0

        assertThat(state).isEqualTo(0);

        // Check version
        assertThat(mConsumerDoubleBuffer.getVersion()).isEqualTo(0);
    }

    @Test
    public void testConstructor_throwsIfBufferTooSmall() {
        ByteBuffer smallBuffer = ByteBuffer.allocateDirect(15); // Too small (< 16 bytes)
        assertThrows(IllegalArgumentException.class, () ->
                ContentCaptureDoubleBuffer.create(smallBuffer));
    }

    @Test
    public void testSimpleWriteAndCommit() {
        AutofillId id = new AutofillId(1);
        mProducerDoubleBuffer.nodeAppearedOrChanged(id, null);

        // After nodeAppearedOrChanged, beginFrame() is called.
        // Read=None, Write=A, Avail=A.
        // Packed: Read(0) | Write(1<<2)=4 | Avail(0<<4)=0 -> 4.

        int stateAfterInsert = mBuffer.getInt(OFFSET_STATE);
        assertThat(stateAfterInsert & 0xFF).isEqualTo(4); // 0000 0100

        boolean committed = mProducerDoubleBuffer.commitFrame();
        assertThat(committed).isTrue();

        // After commit: Read=None, Write=None, Avail=A(written is A). Version=1.
        // Packed: Read(0) | Write(0) | Avail(0) | Ver(1<<8) -> 256.

        int stateAfterCommit = mBuffer.getInt(OFFSET_STATE);
        assertThat(stateAfterCommit >>> 8).isEqualTo(1);
        assertThat(stateAfterCommit & 0xFF).isEqualTo(0); // Avail A is 0
    }

    @Test
    public void testConsumerRead_seesCommittedData() {
        AutofillId id = new AutofillId(1);
        mProducerDoubleBuffer.nodeAppearedOrChanged(id, null);
        mProducerDoubleBuffer.commitFrame(); // Ver 1, Avail A

        AtomicBoolean readSuccess = new AtomicBoolean(false);
        AtomicInteger readVersion = new AtomicInteger(-1);

        SharedContentCaptureFrame reader = mConsumerDoubleBuffer.beginRead();
        boolean result = reader != null;
        if (result) {
            readSuccess.set(true);
            readVersion.set(mConsumerDoubleBuffer.getVersion());

            // While reading: Read=A, Write=None, Avail=A.
            // Packed: Read(1) | Write(0) | Avail(0) -> 1.
            int state = mBuffer.getInt(OFFSET_STATE);
            assertThat(state & 0xFF).isEqualTo(1);
            reader.close();
        }

        assertThat(result).isTrue();
        assertThat(readSuccess.get()).isTrue();
        assertThat(readVersion.get()).isEqualTo(1);

        // After read: Read=None.
        int state = mBuffer.getInt(OFFSET_STATE);
        assertThat(state & 0xFF).isEqualTo(0);
    }

    @Test
    public void testSwap_whenReadingActiveSection_MultiThreaded() throws Exception {
        // 1. Commit Frame 1 (Avail A)
        mProducerDoubleBuffer.nodeAppearedOrChanged(new AutofillId(1), null);
        mProducerDoubleBuffer.commitFrame();

        CountDownLatch consumerReadingLatch = new CountDownLatch(1);
        CountDownLatch producerDoneLatch = new CountDownLatch(1);
        AtomicInteger producerStateInsideLock = new AtomicInteger(-1);
        AtomicInteger producerStateAfterCommit = new AtomicInteger(-1);

        // 2. Consumer starts reading A in separate thread
        Thread consumerThread = new Thread(() -> {
            SharedContentCaptureFrame reader = mConsumerDoubleBuffer.beginRead();
            if (reader != null) {
                try {
                    consumerReadingLatch.countDown();
                    // Lock held until producer finishes
                    producerDoneLatch.await(5, TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                    throw new RuntimeException(e);
                }
                reader.close();
            }
        });

        consumerThread.start();
        assertThat(consumerReadingLatch.await(5, TimeUnit.SECONDS)).isTrue();

        // 3. Producer starts new Frame in main thread
        // Should Swap to B while Consumer holds lock on A
        mProducerDoubleBuffer.nodeAppearedOrChanged(new AutofillId(2), null);
        producerStateInsideLock.set(mBuffer.getInt(OFFSET_STATE));

        mProducerDoubleBuffer.commitFrame();
        producerStateAfterCommit.set(mBuffer.getInt(OFFSET_STATE));

        // Signal consumer to finish reading
        producerDoneLatch.countDown();
        consumerThread.join();

        // Verify inside lock state: Read=A(1), Write=B(2), Avail=A(0) -> 9
        assertThat(producerStateInsideLock.get() & 0xFF).isEqualTo(9);

        // Verify after commit: Read=A(1), Write=None(0), Avail=B(1), Ver=2 -> 17
        assertThat(producerStateAfterCommit.get() & 0xFF).isEqualTo(17);
        assertThat(producerStateAfterCommit.get() >>> 8).isEqualTo(2);

        // After read: Read=None.
        int state = mBuffer.getInt(OFFSET_STATE);
        assertThat(state & 0xFF).isEqualTo(16);
    }

    @Test
    public void testProducerCatchUp_consumerTooSlow_MultiThreaded() throws Exception {
        // 1. Commit Frame 1 (Avail A)
        mProducerDoubleBuffer.nodeAppearedOrChanged(new AutofillId(1), null);
        mProducerDoubleBuffer.commitFrame();

        CountDownLatch producerWritingLatch = new CountDownLatch(1);
        CountDownLatch consumerDoneLatch = new CountDownLatch(1);

        // 2. Producer starts Frame 2 (Write A) in separate thread
        Thread producerThread = new Thread(() -> {
            mProducerDoubleBuffer.nodeAppearedOrChanged(new AutofillId(2), null);
            producerWritingLatch.countDown();
            try {
                // Wait for consumer to try reading
                consumerDoneLatch.await(5, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                throw new RuntimeException(e);
            }
        });

        producerThread.start();
        assertThat(producerWritingLatch.await(5, TimeUnit.SECONDS)).isTrue();

        // 3. Consumer tries to read in main thread
        SharedContentCaptureFrame reader = mConsumerDoubleBuffer.beginRead();
        boolean read = reader != null;
        if (read) reader.close();
        assertThat(read).isFalse();

        // State: Read=A(1), Write=A(1), Avail=A(0) -> 5.
        assertThat(mBuffer.getInt(OFFSET_STATE) & 0xFF).isEqualTo(5);

        // Signal producer to continue
        consumerDoneLatch.countDown();
        producerThread.join();

        // 4. Producer commits Frame 2.
        mProducerDoubleBuffer.commitFrame();

        // 5. Producer starts Frame 3. Swap to B.
        mProducerDoubleBuffer.nodeAppearedOrChanged(new AutofillId(3), null);
        assertThat(mBuffer.getInt(OFFSET_STATE) & 0xFF).isEqualTo(9);
    }

    @Test
    public void testWriteAndReadIntegration() {
        AutofillId id = new AutofillId(1);
        String testText = "Hello Integration";

        // 1. Producer writes
        ContentCaptureNodeProperties props = new ContentCaptureNodeProperties();
        props.setText(testText);
        mProducerDoubleBuffer.nodeAppearedOrChanged(id, props);

        // 2. Commit
        boolean committed = mProducerDoubleBuffer.commitFrame();
        assertThat(committed).isTrue();

        // 3. Consumer reads
        AtomicBoolean readSuccess = new AtomicBoolean(false);
        SharedContentCaptureFrame reader = mConsumerDoubleBuffer.beginRead();
        boolean result = reader != null;
        if (result) {
            ContentCaptureSingleBuffer buffer = reader.getSingleBuffer();
            readSuccess.set(true);

            // Verify changes list
            int changesHead = buffer.getBuffer().getInt(
                    ContentCaptureSingleBufferMemoryManager.ALLOCATOR_HEADER_SIZE
                    + ContentCaptureSingleBuffer.CHANGES_NODE_OFFSET_LIST_HEAD);
            assertThat(changesHead).isNotEqualTo(0);
            int count = buffer.getBuffer().getInt(changesHead + 4); // CHUNK_HDR_COUNT
            assertThat(count).isEqualTo(1);

            int nodeOffset = buffer.getBuffer().getInt(changesHead + 8); // First entry
            int flags = buffer.getBuffer()
                    .getInt(nodeOffset + ContentCaptureSingleBuffer.OFF_FLAGS);

            // Flags should have INSERTED and TEXT
            int expectedFlags = ContentCaptureSingleBuffer.CHANGE_INSERTED
                    | ContentCaptureSingleBuffer.CHANGE_TEXT;
            assertThat(flags & expectedFlags).isEqualTo(expectedFlags);
            reader.close();
        }

        assertThat(result).isTrue();
        assertThat(readSuccess.get()).isTrue();
    }

    @Test
    public void testMultipleFramesVersion() {
        AutofillId id = new AutofillId(1);

        for (int i = 0; i < 5; i++) {
            ContentCaptureNodeProperties props = new ContentCaptureNodeProperties();
            props.setText("Frame_" + i);
            mProducerDoubleBuffer.nodeAppearedOrChanged(id, props);
            mProducerDoubleBuffer.commitFrame();

            final int frameIndex = i;
            SharedContentCaptureFrame reader = mConsumerDoubleBuffer.beginRead();
            boolean read = reader != null;
            if (read) {
                assertThat(mConsumerDoubleBuffer.getVersion()).isEqualTo(frameIndex + 1);
                reader.close();
            }
            assertThat(read).isTrue();
        }
    }

    @Test
    public void testRemoveNodeIntegration() {
        AutofillId id = new AutofillId(1);

        // 1. Insert and commit
        mProducerDoubleBuffer.nodeAppearedOrChanged(id, null);
        mProducerDoubleBuffer.commitFrame();

        // 2. Remove and commit
        mProducerDoubleBuffer.removeNode(id);
        mProducerDoubleBuffer.commitFrame();

        // 3. Consumer reads
        AtomicBoolean readSuccess = new AtomicBoolean(false);
        SharedContentCaptureFrame reader = mConsumerDoubleBuffer.beginRead();
        boolean result = reader != null;
        if (result) {
            ContentCaptureSingleBuffer buffer = reader.getSingleBuffer();
            readSuccess.set(true);
            int changesHead = buffer.getBuffer().getInt(
                    ContentCaptureSingleBufferMemoryManager.ALLOCATOR_HEADER_SIZE
                    + ContentCaptureSingleBuffer.CHANGES_NODE_OFFSET_LIST_HEAD);
            assertThat(changesHead).isNotEqualTo(0);
            int count = buffer.getBuffer().getInt(changesHead + 4); // CHUNK_HDR_COUNT
            assertThat(count).isEqualTo(1);
            int nodeOffset = buffer.getBuffer().getInt(changesHead + 8); // First entry
            int flags = buffer.getBuffer()
                    .getInt(nodeOffset + ContentCaptureSingleBuffer.OFF_FLAGS);
            assertThat(flags & ContentCaptureSingleBuffer.CHANGE_REMOVED).isNotEqualTo(0);
            reader.close();
        }

        assertThat(result).isTrue();
        assertThat(readSuccess.get()).isTrue();
    }

    @Test
    public void testBufferOverflow() {
        // Use a small buffer to force overflow
        ByteBuffer smallBuffer = ByteBuffer.allocateDirect(2048).order(ByteOrder.nativeOrder());
        for (int i = 0; i < 2048; i++) smallBuffer.put(i, (byte) 0);
        smallBuffer.clear();

        ContentCaptureDoubleBuffer db = ContentCaptureDoubleBuffer.create(smallBuffer);

        // We expect it to throw ContentCaptureOutOfMemory when it fills up
        assertThrows(ContentCaptureSingleBuffer.ContentCaptureOutOfMemory.class, () -> {
            for (int i = 1; i < 100; i++) {
                db.nodeAppearedOrChanged(new AutofillId(i), null);
            }
        });
    }

    @Test
    public void testVersionOverflow() {
        // Set version to max (24 bits = 0xFFFFFF)
        int state = mBuffer.getInt(OFFSET_STATE);
        int newState = (state & 0xFF) | (0xFFFFFF << 8);
        mBuffer.putInt(OFFSET_STATE, newState);

        // Do a write and commit
        mProducerDoubleBuffer.nodeAppearedOrChanged(new AutofillId(1), null);
        mProducerDoubleBuffer.commitFrame();

        // Version should wrap to 0
        assertThat(mProducerDoubleBuffer.getVersion()).isEqualTo(0);
    }

    @Test
    public void testZeroSizedFrames() {
        // commitFrame without any changes should return false
        boolean committed = mProducerDoubleBuffer.commitFrame();
        assertThat(committed).isFalse();
    }

    @Test
    public void testThreadInterruption() throws Exception {
        CountDownLatch latch = new CountDownLatch(1);
        Thread t = new Thread(() -> {
            try {
                SharedContentCaptureFrame reader = mConsumerDoubleBuffer.beginRead();
                if (reader != null) {
                    latch.countDown();
                    try {
                        new CountDownLatch(1).await();
                    } catch (InterruptedException e) {
                        // Expected
                        Thread.currentThread().interrupt();
                    }
                    reader.close();
                }
            } catch (Exception e) {
                // Ignore
            }
        });
        t.start();
        latch.await();
        t.interrupt();
        t.join(1000);
        assertThat(t.isAlive()).isFalse();
    }

    @Test
    public void testCopyTo_preservesStateAndData() {
        AutofillId id1 = new AutofillId(1);
        AutofillId id2 = new AutofillId(2);
        mProducerDoubleBuffer.nodeAppearedOrChanged(id1, null);
        ContentCaptureNodeProperties props1 = new ContentCaptureNodeProperties();
        props1.setText("Node 1");
        mProducerDoubleBuffer.nodeAppearedOrChanged(id1, props1);
        mProducerDoubleBuffer.commitFrame(); // Frame 1 (Version 1)

        // Create a larger buffer to copy to
        int newBufferSize = BUFFER_SIZE * 2;
        ByteBuffer newBuffer = ByteBuffer.allocateDirect(newBufferSize)
                .order(ByteOrder.nativeOrder());
        for (int i = 0; i < newBufferSize; i++) {
            newBuffer.put(i, (byte) 0);
        }
        newBuffer.clear();

        // Perform copyTo
        ContentCaptureDoubleBuffer newDoubleBuffer = mProducerDoubleBuffer.copyTo(newBuffer);

        // Verify that the new double buffer has the same version
        assertThat(newDoubleBuffer.getVersion()).isEqualTo(1);

        // Verify committed data (Version 1) can be read from new buffer
        ContentCaptureDoubleBuffer consumerNew = ContentCaptureDoubleBuffer.attach(newBuffer);
        AtomicBoolean readSuccess = new AtomicBoolean(false);
        SharedContentCaptureFrame reader = consumerNew.beginRead();
        boolean read = reader != null;
        if (read) {
            ContentCaptureSingleBuffer buffer = reader.getSingleBuffer();
            readSuccess.set(true);
            int changesHead = buffer.getBuffer().getInt(
                    ContentCaptureSingleBufferMemoryManager.ALLOCATOR_HEADER_SIZE
                    + ContentCaptureSingleBuffer.CHANGES_NODE_OFFSET_LIST_HEAD);
            assertThat(changesHead).isNotEqualTo(0);
            int count = buffer.getBuffer().getInt(changesHead + 4);
            assertThat(count).isEqualTo(1);
            int offset = buffer.getBuffer().getInt(changesHead + 8);
            AutofillId readId = readAutofillId(buffer.getBuffer(),
                    offset);
            assertThat(readId).isEqualTo(id1);
            // Read text using package-private constant
            int textPtr = buffer.getBuffer().getInt(
                    offset + ContentCaptureSingleBuffer.OFF_TEXT_PTR);
            assertThat(textPtr).isNotEqualTo(0);
            reader.close();
        }
        assertThat(read).isTrue();
        assertThat(readSuccess.get()).isTrue();

        // Start and commit Frame 2 on the new DoubleBuffer
        ContentCaptureNodeProperties props2 = new ContentCaptureNodeProperties();
        props2.setText("Node 2");
        newDoubleBuffer.nodeAppearedOrChanged(id2, props2);
        boolean committed = newDoubleBuffer.commitFrame();
        assertThat(committed).isTrue();
        assertThat(newDoubleBuffer.getVersion()).isEqualTo(2);

        // Verify Frame 2 committed successfully on new buffer
        readSuccess.set(false);
        SharedContentCaptureFrame reader2 = consumerNew.beginRead();
        read = reader2 != null;
        if (read) {
            ContentCaptureSingleBuffer buffer = reader2.getSingleBuffer();
            readSuccess.set(true);
            int changesHead = buffer.getBuffer().getInt(
                    ContentCaptureSingleBufferMemoryManager.ALLOCATOR_HEADER_SIZE
                    + ContentCaptureSingleBuffer.CHANGES_NODE_OFFSET_LIST_HEAD);
            assertThat(changesHead).isNotEqualTo(0);
            int count = buffer.getBuffer().getInt(changesHead + 4);
            assertThat(count).isEqualTo(1);
            int offset = buffer.getBuffer().getInt(changesHead + 8);
            AutofillId readId = readAutofillId(buffer.getBuffer(),
                    offset);
            assertThat(readId).isEqualTo(id2);
            reader2.close();
        }
        assertThat(read).isTrue();
        assertThat(readSuccess.get()).isTrue();
    }

    @Test
    public void testOomLimitReachedBit() {
        // Use a small buffer to force overflow
        ByteBuffer smallBuffer = ByteBuffer.allocateDirect(2048).order(ByteOrder.nativeOrder());
        for (int i = 0; i < 2048; i++) {
            smallBuffer.put(i, (byte) 0);
        }
        smallBuffer.clear();

        ContentCaptureDoubleBuffer db = ContentCaptureDoubleBuffer.create(smallBuffer);

        // Verify OOM bit is initially 0
        int initialState = smallBuffer.getInt(OFFSET_STATE);
        assertThat((initialState & 0xFF) & (1 << 5)).isEqualTo(0);

        // Force overflow
        assertThrows(ContentCaptureSingleBuffer.ContentCaptureOutOfMemory.class, () -> {
            for (int i = 1; i < 100; i++) {
                db.nodeAppearedOrChanged(new AutofillId(i), null);
            }
        });

        db.setOomLimitReached();

        // Verify OOM bit is now set in the state header
        int stateAfterOom = smallBuffer.getInt(OFFSET_STATE);
        assertThat((stateAfterOom & 0xFF) & (1 << 5)).isNotEqualTo(0);
    }

    @Test
    public void testDoubleBufferStressRandomChurn() throws InterruptedException {
        ByteBuffer stressBuffer = ByteBuffer.allocateDirect(100 * 1024)
                .order(ByteOrder.nativeOrder());
        ContentCaptureDoubleBuffer producer = ContentCaptureDoubleBuffer.create(stressBuffer);
        ContentCaptureDoubleBuffer consumer = ContentCaptureDoubleBuffer.attach(stressBuffer);

        java.util.concurrent.atomic.AtomicBoolean running =
                new java.util.concurrent.atomic.AtomicBoolean(true);
        java.util.concurrent.atomic.AtomicInteger lastReadVersion =
                new java.util.concurrent.atomic.AtomicInteger(0);
        java.util.concurrent.atomic.AtomicInteger readCount =
                new java.util.concurrent.atomic.AtomicInteger(0);

        // Spawn background Consumer thread
        Thread consumerThread = new Thread(() -> {
            while (running.get()) {
                SharedContentCaptureFrame reader = consumer.beginRead();
                if (reader != null) {
                    ContentCaptureSingleBuffer buffer = reader.getSingleBuffer();
                    int version = consumer.getVersion();
                    assertThat(version).isAtLeast(lastReadVersion.get());
                    lastReadVersion.set(version);
                    readCount.incrementAndGet();
                    // Verify buffer data integrity internally
                    ContentCaptureSingleBufferMemoryManager.verifyIntegrity(buffer.getBuffer());
                    reader.close();
                }
                Thread.yield();
            }
        });
        consumerThread.start();

        // Main thread acts as high-frequency Producer
        Random rand = new Random(42);
        long endTime = System.currentTimeMillis() + 1500; // Run for 1.5 seconds

        int nodeId = 1;
        while (System.currentTimeMillis() < endTime) {
            try {
                int action = rand.nextInt(3);
                if (action == 0) {
                    producer.nodeAppearedOrChanged(new AutofillId(nodeId++), null);
                } else if (action == 1 && nodeId > 1) {
                    ContentCaptureNodeProperties props = new ContentCaptureNodeProperties();
                    props.setText("Stress " + nodeId);
                    producer.nodeAppearedOrChanged(new AutofillId(
                            rand.nextInt(nodeId - 1) + 1), props);
                } else if (action == 2 && nodeId > 2) {
                    producer.removeNode(new AutofillId(rand.nextInt(nodeId - 1) + 1));
                }
                producer.commitFrame();
            } catch (ContentCaptureSingleBuffer.ContentCaptureOutOfMemory oom) {
                break;
            }
            Thread.yield();
        }

        running.set(false);
        consumerThread.join(2000);

        // Verify successful commits and reads under heavy contention
        assertThat(producer.getVersion()).isGreaterThan(0);
        assertThat(readCount.get()).isGreaterThan(0);
    }

    @Test
    public void testSwap_preservesExistingData() throws Exception {
        AutofillId node1 = new AutofillId(1);
        AutofillId node2 = new AutofillId(2);

        // 1. Commit Frame 1 (contains node1)
        mProducerDoubleBuffer.nodeAppearedOrChanged(node1, null);
        mProducerDoubleBuffer.commitFrame(); // State: Avail A

        CountDownLatch consumerReading = new CountDownLatch(1);
        CountDownLatch producerDone = new CountDownLatch(1);

        // 2. Start Consumer reading Section A (holds read lock)
        Thread consumerThread = new Thread(() -> {
            SharedContentCaptureFrame reader = mConsumerDoubleBuffer.beginRead();
            if (reader != null) {
                consumerReading.countDown();
                try {
                    producerDone.await(5, TimeUnit.SECONDS);
                } catch (InterruptedException ignored) {
                    // Ignored
                }
                reader.close();
            }
        });
        consumerThread.start();
        consumerReading.await(5, TimeUnit.SECONDS);

        // 3. Producer inserts node2 and commits (forces swap to B and copies node1)
        mProducerDoubleBuffer.nodeAppearedOrChanged(node2, null);
        mProducerDoubleBuffer.commitFrame(); // State: Avail B, Read A

        producerDone.countDown();
        consumerThread.join();

        // 4. Consumer reads Section B (new active frame)
        AtomicBoolean readSuccess = new AtomicBoolean(false);
        SharedContentCaptureFrame reader = mConsumerDoubleBuffer.beginRead();
        if (reader != null) {
            ContentCaptureSingleBuffer buffer = reader.getSingleBuffer();
            readSuccess.set(true);
            // Verify BOTH node1 and node2 exist in Section B
            assertThat(containsNodeWithId(buffer, node1)).isTrue();
            assertThat(containsNodeWithId(buffer, node2)).isTrue();
            reader.close();
        }
        assertThat(readSuccess.get()).isTrue();
    }

    @Test
    public void testCopyTo_boundaryConditions() {
        // Attempting to copy to an equal sized buffer should succeed now
        ByteBuffer equalBuffer = ByteBuffer.allocateDirect(BUFFER_SIZE)
                .order(ByteOrder.nativeOrder());
        ContentCaptureDoubleBuffer equalCopy = mProducerDoubleBuffer.copyTo(equalBuffer);
        assertThat(equalCopy).isNotNull();

        // Attempting to copy to a smaller buffer should throw
        ByteBuffer smallerBuffer = ByteBuffer.allocateDirect(BUFFER_SIZE - 1)
                .order(ByteOrder.nativeOrder());
        assertThrows(IllegalArgumentException.class, () ->
                mProducerDoubleBuffer.copyTo(smallerBuffer));
    }

    private boolean containsNodeWithId(ContentCaptureSingleBuffer section, AutofillId targetId) {
        ByteBuffer buffer = section.getBuffer();
        int arenaStart = ContentCaptureSingleBufferMemoryManager.getArenaStart(buffer);
        int arenaTop = buffer.getInt(ContentCaptureSingleBufferMemoryManager.HEADER_ARENA_TOP);
        int offset = arenaStart;
        while (offset != 0 && offset < arenaTop) {
            int payload = ContentCaptureSingleBufferMemoryManager
                    .getNextAllocatedPayload(buffer, offset);
            if (payload == 0) break;
            AutofillId id = readAutofillId(buffer, payload);
            if (targetId.equals(id)) {
                return true;
            }
            int size = ContentCaptureSingleBufferMemoryManager.getBlockSize(buffer, payload);
            offset = payload - ContentCaptureSingleBufferMemoryManager
                    .BLOCK_HEADER_SIZE_BYTES + size;
        }
        return false;
    }

    @Test
    public void testUnmap() {
        mProducerDoubleBuffer.unmap();
        // Subsequent writes should fail because memory managers are nullified
        assertThrows(IllegalStateException.class, () ->
                mProducerDoubleBuffer.nodeAppearedOrChanged(new AutofillId(1), null));
    }

    @Test
    public void testCopyTo_preservesActiveFrame() {
        AutofillId id1 = new AutofillId(1);
        AutofillId id2 = new AutofillId(2);

        // 1. Write to active frame (uncommitted)
        mProducerDoubleBuffer.nodeAppearedOrChanged(id1, null);
        ContentCaptureNodeProperties props1 = new ContentCaptureNodeProperties();
        props1.setText("Active Node 1");
        mProducerDoubleBuffer.nodeAppearedOrChanged(id1, props1);

        // 2. Perform copyTo while frame is active
        int newBufferSize = BUFFER_SIZE * 2;
        ByteBuffer newBuffer = ByteBuffer.allocateDirect(newBufferSize)
                .order(ByteOrder.nativeOrder());
        for (int i = 0; i < newBufferSize; i++) {
            newBuffer.put(i, (byte) 0);
        }
        newBuffer.clear();

        ContentCaptureDoubleBuffer newDoubleBuffer = mProducerDoubleBuffer.copyTo(newBuffer);

        // 3. Continue writing to the active frame on the new double buffer
        newDoubleBuffer.nodeAppearedOrChanged(id2, null);

        // 4. Commit on the new double buffer
        boolean committed = newDoubleBuffer.commitFrame();
        assertThat(committed).isTrue();

        // 5. Verify both nodes are committed with their properties
        ContentCaptureDoubleBuffer consumerNew = ContentCaptureDoubleBuffer.attach(newBuffer);
        AtomicBoolean readSuccess = new AtomicBoolean(false);
        SharedContentCaptureFrame reader = consumerNew.beginRead();
        boolean read = reader != null;
        if (read) {
            ContentCaptureSingleBuffer buffer = reader.getSingleBuffer();
            readSuccess.set(true);

            // Verify changes list has 2 nodes
            int changesHead = buffer.getBuffer().getInt(
                    ContentCaptureSingleBufferMemoryManager.ALLOCATOR_HEADER_SIZE
                    + ContentCaptureSingleBuffer.CHANGES_NODE_OFFSET_LIST_HEAD);
            assertThat(changesHead).isNotEqualTo(0);
            int count = buffer.getBuffer().getInt(changesHead + 4);
            assertThat(count).isEqualTo(2);

            int offset1 = buffer.getBuffer().getInt(changesHead + 8);
            int offset2 = buffer.getBuffer().getInt(changesHead + 12);

            AutofillId readId1 = readAutofillId(buffer.getBuffer(), offset1);
            AutofillId readId2 = readAutofillId(buffer.getBuffer(), offset2);

            assertThat(java.util.Arrays.asList(readId1, readId2)).containsExactly(id1, id2);

            // Verify id1 has text updated
            int textPtr1 = buffer.getBuffer()
                    .getInt(offset1 + ContentCaptureSingleBuffer.OFF_TEXT_PTR);
            int textPtr2 = buffer.getBuffer()
                    .getInt(offset2 + ContentCaptureSingleBuffer.OFF_TEXT_PTR);
            if (readId1.equals(id1)) {
                assertThat(textPtr1).isNotEqualTo(0);
            } else {
                assertThat(textPtr2).isNotEqualTo(0);
            }
            reader.close();
        }
        assertThat(read).isTrue();
        assertThat(readSuccess.get()).isTrue();
    }

    @Test
    public void testAttach_bufferTooSmall_throwsIllegalArgumentException() {
        ByteBuffer smallBuffer = ByteBuffer.allocateDirect(16).order(ByteOrder.nativeOrder());
        assertThrows(IllegalArgumentException.class, () ->
                ContentCaptureDoubleBuffer.attach(smallBuffer));
    }
}
