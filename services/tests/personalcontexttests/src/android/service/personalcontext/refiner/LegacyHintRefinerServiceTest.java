/*
 * Copyright 2025 The Android Open Source Project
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

package android.service.personalcontext.refiner;
import static com.google.common.truth.Truth.assertThat;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import android.app.personalcontext.IOpCallback;
import android.app.personalcontext.hint.PublishedContextHintWrapper;
import android.app.personalcontext.testutil.FakeExecutor;
import android.os.ParcelUuid;
import android.platform.test.annotations.DisableFlags;
import android.platform.test.flag.junit.SetFlagsRule;
import android.service.personalcontext.Flags;
import android.service.personalcontext.hint.BundleHint;
import android.service.personalcontext.hint.ContextHint;
import android.service.personalcontext.hint.ContextHintTestUtils;
import android.service.personalcontext.hint.HintConversionUtils;
import android.service.personalcontext.hint.HintFilter;
import android.service.personalcontext.hint.PublishedContextHint;

import androidx.annotation.NonNull;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
@SmallTest
@RunWith(AndroidJUnit4.class)
@DisableFlags(Flags.FLAG_SURFACE_BASED_WORKFLOWS)
public class LegacyHintRefinerServiceTest {
    @Rule public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();
    private final FakeExecutor mFakeExecutor = new FakeExecutor();

    @Test
    public void testComponentId() throws Exception {
        final UUID componentId = UUID.randomUUID();

        final HintRefinerService service = new HintRefinerService() {
            @NonNull
            @Override
            public HintFilter onInitializeFilter() {
                return new HintFilter.Builder().build();
            }

            @Override
            public List<ContextHint> onRefine(@NonNull List<ContextHint> inputHints) {
                assertThat(getComponentId()).isEqualTo(componentId);
                return new ArrayList();
            }
        };

        service.setExecutor(mFakeExecutor);
        final IRefinerLegacy refiner = (IRefinerLegacy) service.onBind(null);

        final IRefineCallbackLegacy refineCallback = mock(IRefineCallbackLegacy.class);
        final IOpCallback callback = mock(IOpCallback.class);
        refiner.refine(new ParcelUuid(componentId), new ArrayList<>(), refineCallback,
                callback);
        mFakeExecutor.runAll();
        verify(callback).signalCompletion();
    }

    private void verifyCallbackFromInput(List<ContextHint> inHints, List<ContextHint> outputHints)
            throws Exception {
        final ArrayList<PublishedContextHint> signedHints = new ArrayList<>();

        for (ContextHint inHint : inHints) {
            signedHints.add(new PublishedContextHint.Builder(
                    inHint.attachPublisherInfo("android", Set.of(), Set.of()),
                    ContextHintTestUtils.generateSignedHintKey()
            ).build());
        }

        final HintRefinerService service = new HintRefinerService() {
            @NonNull
            @Override
            public HintFilter onInitializeFilter() {
                return new HintFilter.Builder().build();
            }

            @Override
            public List<ContextHint> onRefine(@NonNull List<ContextHint> inputHints) {
                assertThat(inputHints).containsExactlyElementsIn(inHints);
                return outputHints;
            }
        };

        service.setExecutor(mFakeExecutor);
        final IRefinerLegacy refiner = (IRefinerLegacy) service.onBind(null);

        final IRefineCallbackLegacy refineCallback = mock(IRefineCallbackLegacy.class);
        final IOpCallback callback = mock(IOpCallback.class);
        refiner.refine(new ParcelUuid(UUID.randomUUID()),
                toAppPublishedWrappers(signedHints),
                refineCallback, callback);
        mFakeExecutor.runAll();
        verify(callback).signalCompletion();
        ArgumentCaptor<List<android.app.personalcontext.hint.ContextHintWrapper>> outputCaptor =
                ArgumentCaptor.forClass(List.class);
        verify(refineCallback).onHintsRefined(outputCaptor.capture());

        List<ContextHint> unwrapped = new ArrayList<>();
        if (outputCaptor.getValue() != null) {
            for (android.app.personalcontext.hint.ContextHintWrapper w : outputCaptor.getValue()) {
                unwrapped.add(HintConversionUtils.toService(w.getContextHint()));
            }
        }
        assertThat(unwrapped).containsExactlyElementsIn(
                outputHints != null ? outputHints : new ArrayList());
    }

    @Test
    public void testOnRefineList() throws Exception {
        verifyCallbackFromInput(
                List.of(new BundleHint.Builder().build()),
                List.of(new BundleHint.Builder().build(), new BundleHint.Builder().build()));
    }

    @Test
    public void testOnRefineEmptyLists() throws Exception {
        verifyCallbackFromInput(new ArrayList<>(), new ArrayList<>());
    }

    @Test
    public void testOnRefineNull() throws Exception {
        verifyCallbackFromInput(new ArrayList<>(), null);
    }

    private List<PublishedContextHintWrapper> toAppPublishedWrappers(
            List<PublishedContextHint> hints) {
        List<PublishedContextHintWrapper> list = new ArrayList<>();
        for (PublishedContextHint h : hints) {
            list.add(new PublishedContextHintWrapper(HintConversionUtils.toApp(h)));
        }
        return list;
    }
}
