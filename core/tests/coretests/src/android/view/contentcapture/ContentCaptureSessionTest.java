/*
 * Copyright (C) 2019 The Android Open Source Project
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

import static com.google.common.truth.Truth.assertThat;

import static org.testng.Assert.assertThrows;

import android.compat.testing.PlatformCompatChangeRule;
import android.graphics.Insets;
import androidx.test.platform.app.InstrumentationRegistry;
import android.view.View;
import android.view.ViewStructure;
import android.view.autofill.AutofillId;

import com.google.common.collect.ImmutableMap;

import libcore.junit.util.compat.CoreCompatChangeRule.DisableCompatChanges;
import libcore.junit.util.compat.CoreCompatChangeRule.EnableCompatChanges;

import org.junit.Ignore;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TestRule;
import org.junit.runner.RunWith;
import org.mockito.Mock;
import org.mockito.junit.MockitoJUnitRunner;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Unit tests for {@link ContentCaptureSession}.
 *
 * <p>To run it:
 * {@code atest FrameworksCoreTests:android.view.contentcapture.ContentCaptureSessionTest}
 */
@android.platform.test.annotations.DisabledOnRavenwood
@RunWith(MockitoJUnitRunner.class)
public class ContentCaptureSessionTest {
    @Rule
    public TestRule compatChangeRule = new PlatformCompatChangeRule();

    private ContentCaptureSession mSession1 = new FakeContentCaptureSession(111);

    private ContentCaptureSession mSession2 = new FakeContentCaptureSession(2222);

    @DisableCompatChanges({ContentCaptureSession.NOTIFY_NODES_DISAPPEAR_NOW_SENDS_TREE_EVENTS})
    @Test
    public void testNewAutofillId_invalid() {
        assertThrows(NullPointerException.class, () -> mSession1.newAutofillId(null, 42L));
        assertThrows(IllegalArgumentException.class,
                () -> mSession1.newAutofillId(new AutofillId(42, 42), 42L));
    }

    @Test
    public void testNewAutofillId_valid() {
        final AutofillId parentId = new AutofillId(42);
        final AutofillId childId = mSession1.newAutofillId(parentId, 108L);
        assertThat(childId.getViewId()).isEqualTo(42);
        assertThat(childId.getVirtualChildLongId()).isEqualTo(108L);
        assertThat(childId.getVirtualChildIntId()).isEqualTo(View.NO_ID);
        assertThat(childId.getSessionId()).isEqualTo(mSession1.getId());
    }

    @Test
    public void testNewAutofillId_differentSessions() {
        assertThat(mSession1.getId()).isNotEqualTo(mSession2.getId()); //validity check
        final AutofillId parentId = new AutofillId(42);
        final AutofillId childId1 = mSession1.newAutofillId(parentId, 108L);
        final AutofillId childId2 = mSession2.newAutofillId(parentId, 108L);
        assertThat(childId1).isNotEqualTo(childId2);
        assertThat(childId2).isNotEqualTo(childId1);
    }

    @Test
    public void testNotifyXXX_null() {
        assertThrows(NullPointerException.class, () -> mSession1.notifyViewAppeared(null));
        assertThrows(NullPointerException.class, () -> mSession1.notifyViewDisappeared(null));
        assertThrows(NullPointerException.class,
                () -> mSession1.notifyViewsAppeared(null));
        assertThrows(NullPointerException.class,
                () -> mSession1.notifyViewTextChanged(null, "whatever"));
    }

    @Test
    public void testNewViewStructure() {
        View view = new View(InstrumentationRegistry.getInstrumentation().getTargetContext());
        assertThat(view.getAutofillId()).isNotNull(); // validity check
        final ViewStructure structure = mSession1.newViewStructure(view);
        assertThat(structure).isNotNull();
        assertThat(structure.getAutofillId()).isEqualTo(view.getAutofillId());
    }

    @Test
    public void testNewVirtualViewStructure() {
        final AutofillId parentId = new AutofillId(42);
        final ViewStructure structure = mSession1.newVirtualViewStructure(parentId, 108L);
        assertThat(structure).isNotNull();
        final AutofillId childId = mSession1.newAutofillId(parentId, 108L);
        assertThat(structure.getAutofillId()).isEqualTo(childId);
    }

    @Test
    public void testNotifyViewsDisappeared_invalid() {
        // Null parent
        assertThrows(NullPointerException.class,
                () -> mSession1.notifyViewsDisappeared(null, new long[] {42}));
        // Null child
        assertThrows(IllegalArgumentException.class,
                () -> mSession1.notifyViewsDisappeared(new AutofillId(42), null));
        // Empty child
        assertThrows(IllegalArgumentException.class,
                () -> mSession1.notifyViewsDisappeared(new AutofillId(42), new long[] {}));
        // Virtual parent
        assertThrows(IllegalArgumentException.class,
                () -> mSession1.notifyViewsDisappeared(new AutofillId(42, 108), new long[] {666}));
    }

    @DisableCompatChanges({ContentCaptureSession.NOTIFY_NODES_DISAPPEAR_NOW_SENDS_TREE_EVENTS})
    @Test
    public void testNotifyViewsDisappeared_noSendTreeEventBeforeU() {
        FakeContentCaptureSession session = new FakeContentCaptureSession(121);
        session.notifyViewsDisappeared(new AutofillId(42), new long[] {42});

        assertThat(session.mInternalNotifyViewTreeEventStartedCount).isEqualTo(0);
        assertThat(session.mInternalNotifyViewTreeEventFinishedCount).isEqualTo(0);
    }

    @EnableCompatChanges({ContentCaptureSession.NOTIFY_NODES_DISAPPEAR_NOW_SENDS_TREE_EVENTS})
    @Test
    public void testNotifyViewsDisappeared_sendTreeEventSinceU() {
        FakeContentCaptureSession session = new FakeContentCaptureSession(122);
        session.notifyViewsDisappeared(new AutofillId(42), new long[] {42});

        assertThat(session.mInternalNotifyViewTreeEventStartedCount).isEqualTo(1);
        assertThat(session.mInternalNotifyViewTreeEventFinishedCount).isEqualTo(1);
    }

    @Test
    public void testGetFlushReasonAsString() {
        int invalidFlushReason = ContentCaptureSession.FLUSH_REASON_VIEW_TREE_APPEARED + 1;
        Map<Integer, String> expectedMap =
                new ImmutableMap.Builder<Integer, String>()
                        .put(ContentCaptureSession.FLUSH_REASON_FULL, "FULL")
                        .put(ContentCaptureSession.FLUSH_REASON_VIEW_ROOT_ENTERED, "VIEW_ROOT")
                        .put(ContentCaptureSession.FLUSH_REASON_SESSION_STARTED, "STARTED")
                        .put(ContentCaptureSession.FLUSH_REASON_SESSION_FINISHED, "FINISHED")
                        .put(ContentCaptureSession.FLUSH_REASON_IDLE_TIMEOUT, "IDLE")
                        .put(ContentCaptureSession.FLUSH_REASON_TEXT_CHANGE_TIMEOUT, "TEXT_CHANGE")
                        .put(ContentCaptureSession.FLUSH_REASON_SESSION_CONNECTED, "CONNECTED")
                        .put(ContentCaptureSession.FLUSH_REASON_FORCE_FLUSH, "FORCE_FLUSH")
                        .put(
                                ContentCaptureSession.FLUSH_REASON_VIEW_TREE_APPEARING,
                                "VIEW_TREE_APPEARING")
                        .put(
                                ContentCaptureSession.FLUSH_REASON_VIEW_TREE_APPEARED,
                                "VIEW_TREE_APPEARED")
                        .put(invalidFlushReason, "UNKNOWN-" + invalidFlushReason)
                        .build();

        expectedMap.forEach(
                (reason, expected) ->
                        assertThat(ContentCaptureSession.getFlushReasonAsString(reason))
                                .isEqualTo(expected));
    }
    @Test
    public void testNotifyViewAppeared_version1Disabled() {
        FakeContentCaptureSession session = new FakeContentCaptureSession(123);
        session.mVersion = ContentCaptureSession.VERSION_2;
        AutofillId id = new AutofillId(1);
        ViewStructure node = session.newVirtualViewStructure(id, 1L);

        session.notifyViewAppeared(node);

        assertThat(session.mInternalNotifyViewAppearedCount).isEqualTo(0);
    }
    @Test
    public void testNotifyViewAppeared_version1Enabled() {
        FakeContentCaptureSession session = new FakeContentCaptureSession(123);
        session.mVersion = ContentCaptureSession.VERSION_1;
        AutofillId id = new AutofillId(1);
        ViewStructure node = session.newVirtualViewStructure(id, 1L);

        session.notifyViewAppeared(node);

        assertThat(session.mInternalNotifyViewAppearedCount).isEqualTo(1);
    }
    @Test
    public void testNotifyViewDisappeared_version1Disabled() {
        FakeContentCaptureSession session = new FakeContentCaptureSession(123);
        session.mVersion = ContentCaptureSession.VERSION_2;
        AutofillId id = new AutofillId(1);

        session.notifyViewDisappeared(id);

        assertThat(session.mInternalNotifyViewDisappearedCount).isEqualTo(0);
    }
    @Test
    public void testNotifyViewDisappeared_version1Enabled() {
        FakeContentCaptureSession session = new FakeContentCaptureSession(123);
        session.mVersion = ContentCaptureSession.VERSION_1;
        AutofillId id = new AutofillId(1);

        session.notifyViewDisappeared(id);

        assertThat(session.mInternalNotifyViewDisappearedCount).isEqualTo(1);
    }
    @Test
    public void testNotifyViewsAppeared_version1Disabled() {
        FakeContentCaptureSession session = new FakeContentCaptureSession(123);
        session.mVersion = ContentCaptureSession.VERSION_2;
        List<ViewStructure> nodes = new ArrayList<>();
        nodes.add(session.newVirtualViewStructure(new AutofillId(1), 1L));

        session.notifyViewsAppeared(nodes);

        assertThat(session.mInternalNotifyViewAppearedCount).isEqualTo(0);
    }
    @Test
    public void testNotifyViewsAppeared_version1Enabled() {
        FakeContentCaptureSession session = new FakeContentCaptureSession(123);
        session.mVersion = ContentCaptureSession.VERSION_1;
        List<ViewStructure> nodes = new ArrayList<>();
        nodes.add(session.newVirtualViewStructure(new AutofillId(1), 1L));

        session.notifyViewsAppeared(nodes);

        assertThat(session.mInternalNotifyViewAppearedCount).isEqualTo(1);
    }
    @Test
    public void testNotifyViewsDisappeared_version1Disabled() {
        FakeContentCaptureSession session = new FakeContentCaptureSession(123);
        session.mVersion = ContentCaptureSession.VERSION_2;
        AutofillId hostId = new AutofillId(1);
        long[] virtualIds = new long[] { 1L };

        session.notifyViewsDisappeared(hostId, virtualIds);

        assertThat(session.mInternalNotifyViewDisappearedCount).isEqualTo(0);
    }
    @Test
    public void testNotifyViewsDisappeared_version1Enabled() {
        FakeContentCaptureSession session = new FakeContentCaptureSession(123);
        session.mVersion = ContentCaptureSession.VERSION_1;
        AutofillId hostId = new AutofillId(1);
        long[] virtualIds = new long[] { 1L };

        session.notifyViewsDisappeared(hostId, virtualIds);

        assertThat(session.mInternalNotifyViewDisappearedCount).isEqualTo(1);
    }
    @Test
    public void testNotifyViewTextChanged_version1Disabled() {
        FakeContentCaptureSession session = new FakeContentCaptureSession(123);
        session.mVersion = ContentCaptureSession.VERSION_2;
        AutofillId id = new AutofillId(1);

        session.notifyViewTextChanged(id, "text");

        assertThat(session.mInternalNotifyViewTextChangedCount).isEqualTo(0);
    }
    @Test
    public void testNotifyViewTextChanged_version1Enabled() {
        FakeContentCaptureSession session = new FakeContentCaptureSession(123);
        session.mVersion = ContentCaptureSession.VERSION_1;
        AutofillId id = new AutofillId(1);

        session.notifyViewTextChanged(id, "text");

        assertThat(session.mInternalNotifyViewTextChangedCount).isEqualTo(1);
    }
    @Test
    public void testNotifyViewInsetsChanged_version1Disabled() {
        FakeContentCaptureSession session = new FakeContentCaptureSession(123);
        session.mVersion = ContentCaptureSession.VERSION_2;

        session.notifyViewInsetsChanged(Insets.NONE);

        assertThat(session.mInternalNotifyViewInsetsChangedCount).isEqualTo(0);
    }
    @Test
    public void testNotifyViewInsetsChanged_version1Enabled() {
        FakeContentCaptureSession session = new FakeContentCaptureSession(123);
        session.mVersion = ContentCaptureSession.VERSION_1;

        session.notifyViewInsetsChanged(Insets.NONE);

        assertThat(session.mInternalNotifyViewInsetsChangedCount).isEqualTo(1);
    }
    @Test
    public void testFlush_version1Disabled() {
        FakeContentCaptureSession session = new FakeContentCaptureSession(123);
        session.mVersion = ContentCaptureSession.VERSION_2;

        session.flush();

        assertThat(session.mInternalNotifySessionFlushEventCount).isEqualTo(0);
    }
    @Test
    public void testFlush_version1Enabled() {
        FakeContentCaptureSession session = new FakeContentCaptureSession(123);
        session.mVersion = ContentCaptureSession.VERSION_1;

        session.flush();

        assertThat(session.mInternalNotifySessionFlushEventCount).isEqualTo(1);
    }
    @Test
    public void testNotifyContentInteractionEvent_version1Disabled() {
        FakeContentCaptureSession session = new FakeContentCaptureSession(123);
        session.mVersion = ContentCaptureSession.VERSION_2;
        AutofillId id = new AutofillId(1);

        session.notifyContentInteractionEvent(id);

        assertThat(session.mInternalNotifyContentInteractionEventCount).isEqualTo(0);
    }
    @Test
    public void testNotifyContentInteractionEvent_version1Enabled() {
        FakeContentCaptureSession session = new FakeContentCaptureSession(123);
        session.mVersion = ContentCaptureSession.VERSION_1;
        AutofillId id = new AutofillId(1);

        session.notifyContentInteractionEvent(id);

        assertThat(session.mInternalNotifyContentInteractionEventCount).isEqualTo(1);
    }

    @Test
    public void testIsContentCaptureVersion1Enabled_ChildDelegatesToMain() {
        FakeContentCaptureSession mainSession = new FakeContentCaptureSession(1);
        mainSession.mVersion = ContentCaptureSession.VERSION_1;

        ContentCaptureContext context =
                new ContentCaptureContext.Builder(new android.content.LocusId("a")).build();
        ContentCaptureSession childSession = mainSession.createContentCaptureSession(context);
        assertThat(childSession.getContentCaptureVersion())
                .isEqualTo(ContentCaptureSession.VERSION_1);

        mainSession.mVersion = ContentCaptureSession.VERSION_2;
        assertThat(childSession.getContentCaptureVersion())
                .isEqualTo(ContentCaptureSession.VERSION_2);
    }

}
