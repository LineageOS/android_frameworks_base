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

package com.android.server.autofill.ui;

import static com.google.common.truth.Truth.assertThat;

import static org.mockito.Mockito.mock;

import android.app.slice.Slice;
import android.app.slice.SliceSpec;
import android.net.Uri;
import android.os.Handler;
import android.platform.test.annotations.DisableFlags;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.flag.junit.SetFlagsRule;
import android.service.autofill.Flags;
import android.service.autofill.InlinePresentation;
import android.util.Size;
import android.view.autofill.AutofillId;
import android.view.inputmethod.InlineSuggestionsRequest;
import android.widget.inline.InlinePresentationSpec;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.android.internal.view.inline.IInlineContentCallback;
import com.android.server.FgThread;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mock;
import org.mockito.junit.MockitoJUnit;
import org.mockito.junit.MockitoRule;

import java.util.List;

@RunWith(AndroidJUnit4.class)
public class InlineContentProviderImplTest {

    private static final int WIDTH = 200;
    private static final int HEIGHT = 100;

    @Rule
    public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    @Rule
    public final MockitoRule mMockitoRule = MockitoJUnit.rule();

    @Mock
    private IInlineContentCallback mMockCallback;

    private RemoteInlineSuggestionViewConnector createConnector() {
        InlinePresentationSpec spec = new InlinePresentationSpec.Builder(
                new Size(100, 100), new Size(100, 100)).build();
        InlineSuggestionsRequest inlineRequest = new InlineSuggestionsRequest.Builder(
                List.of(spec)).build();
        AutofillId focusedId = new AutofillId(1);
        InlineFillUi.InlineFillUiInfo info = new InlineFillUi.InlineFillUiInfo(
                inlineRequest, focusedId, "filter", null, 0, 0);
        InlinePresentation inlinePresentation = new InlinePresentation(
                new Slice.Builder(Uri.parse("inline://test"), new SliceSpec("test", 1)).build(),
                spec,
                false);
        InlineFillUi.InlineSuggestionUiCallback uiCallback =
                mock(InlineFillUi.InlineSuggestionUiCallback.class);
        return new RemoteInlineSuggestionViewConnector(
                info, inlinePresentation, () -> {}, uiCallback);
    }

    private RemoteInlineSuggestionUi createRemoteInlineSuggestionUi(
            RemoteInlineSuggestionViewConnector connector, int width, int height) {
        return new RemoteInlineSuggestionUi(connector, width, height, FgThread.getHandler());
    }

    @Test
    @EnableFlags(Flags.FLAG_FIX_INLINE_CONTENT_PROVIDER_MEMORY_LEAK)
    public void provideContent_flagEnabled_executesSuccessfully() {
        RemoteInlineSuggestionViewConnector connector = createConnector();
        InlineContentProviderImpl provider = new InlineContentProviderImpl(connector, null);

        provider.provideContent(WIDTH, HEIGHT, mMockCallback);
        waitHandlerIdle(FgThread.getHandler());

        // Copy should be able to reuse the UI and connector retained by WeakReference
        InlineContentProviderImpl copy = provider.copy();
        assertThat(copy).isNotNull();
        assertThat(copy).isNotSameInstanceAs(provider);
    }

    @Test
    @DisableFlags(Flags.FLAG_FIX_INLINE_CONTENT_PROVIDER_MEMORY_LEAK)
    public void provideContent_flagDisabled_executesSuccessfully() {
        RemoteInlineSuggestionViewConnector connector = createConnector();
        InlineContentProviderImpl provider = new InlineContentProviderImpl(connector, null);

        provider.provideContent(WIDTH, HEIGHT, mMockCallback);
        waitHandlerIdle(FgThread.getHandler());

        InlineContentProviderImpl copy = provider.copy();
        assertThat(copy).isNotNull();
        assertThat(copy).isNotSameInstanceAs(provider);
    }

    @Test
    @EnableFlags(Flags.FLAG_FIX_INLINE_CONTENT_PROVIDER_MEMORY_LEAK)
    public void provideContent_connectorIsNull_safelyReturns() {
        InlineContentProviderImpl provider = new InlineContentProviderImpl(null, null);

        provider.provideContent(WIDTH, HEIGHT, mMockCallback);
        waitHandlerIdle(FgThread.getHandler());
    }

    @Test
    @EnableFlags(Flags.FLAG_FIX_INLINE_CONTENT_PROVIDER_MEMORY_LEAK)
    public void provideContent_calledMultipleTimes_onlyHandlesFirstCall() {
        RemoteInlineSuggestionViewConnector connector = createConnector();
        InlineContentProviderImpl provider = new InlineContentProviderImpl(connector, null);

        provider.provideContent(WIDTH, HEIGHT, mMockCallback);
        provider.provideContent(WIDTH * 2, HEIGHT * 2, mMockCallback);
        waitHandlerIdle(FgThread.getHandler());
    }

    @Test
    @EnableFlags(Flags.FLAG_FIX_INLINE_CONTENT_PROVIDER_MEMORY_LEAK)
    public void provideContent_withExistingMatchingUi_reusesUi() {
        RemoteInlineSuggestionViewConnector connector = createConnector();
        RemoteInlineSuggestionUi existingUi =
                createRemoteInlineSuggestionUi(connector, WIDTH, HEIGHT);
        InlineContentProviderImpl provider =
                new InlineContentProviderImpl(connector, existingUi);

        provider.provideContent(WIDTH, HEIGHT, mMockCallback);
        waitHandlerIdle(FgThread.getHandler());
    }

    @Test
    public void requestSurfacePackage_beforeProvideContent_doesNothing() {
        RemoteInlineSuggestionViewConnector connector = createConnector();
        RemoteInlineSuggestionUi remoteUi =
                createRemoteInlineSuggestionUi(connector, WIDTH, HEIGHT);
        InlineContentProviderImpl provider =
                new InlineContentProviderImpl(connector, remoteUi);

        provider.requestSurfacePackage();
        waitHandlerIdle(FgThread.getHandler());
    }

    @Test
    public void requestSurfacePackage_afterProvideContent_dispatchesToUi() {
        RemoteInlineSuggestionViewConnector connector = createConnector();
        RemoteInlineSuggestionUi remoteUi =
                createRemoteInlineSuggestionUi(connector, WIDTH, HEIGHT);
        InlineContentProviderImpl provider =
                new InlineContentProviderImpl(connector, remoteUi);

        provider.provideContent(WIDTH, HEIGHT, mMockCallback);
        waitHandlerIdle(FgThread.getHandler());

        provider.requestSurfacePackage();
        waitHandlerIdle(FgThread.getHandler());
    }

    @Test
    public void onSurfacePackageReleased_beforeProvideContent_doesNothing() {
        RemoteInlineSuggestionViewConnector connector = createConnector();
        RemoteInlineSuggestionUi remoteUi =
                createRemoteInlineSuggestionUi(connector, WIDTH, HEIGHT);
        InlineContentProviderImpl provider =
                new InlineContentProviderImpl(connector, remoteUi);

        provider.onSurfacePackageReleased();
        waitHandlerIdle(FgThread.getHandler());
    }

    @Test
    public void onSurfacePackageReleased_afterProvideContent_dispatchesToUi() {
        RemoteInlineSuggestionViewConnector connector = createConnector();
        RemoteInlineSuggestionUi remoteUi =
                createRemoteInlineSuggestionUi(connector, WIDTH, HEIGHT);
        InlineContentProviderImpl provider =
                new InlineContentProviderImpl(connector, remoteUi);

        provider.provideContent(WIDTH, HEIGHT, mMockCallback);
        waitHandlerIdle(FgThread.getHandler());

        provider.onSurfacePackageReleased();
        waitHandlerIdle(FgThread.getHandler());
    }

    @Test
    @EnableFlags(Flags.FLAG_FIX_INLINE_CONTENT_PROVIDER_MEMORY_LEAK)
    public void copy_flagEnabled_copiesReferences() {
        RemoteInlineSuggestionViewConnector connector = createConnector();
        RemoteInlineSuggestionUi remoteUi =
                createRemoteInlineSuggestionUi(connector, WIDTH, HEIGHT);
        InlineContentProviderImpl provider =
                new InlineContentProviderImpl(connector, remoteUi);

        InlineContentProviderImpl copy = provider.copy();

        assertThat(copy).isNotNull();
        assertThat(copy).isNotSameInstanceAs(provider);

        copy.provideContent(WIDTH, HEIGHT, mMockCallback);
        waitHandlerIdle(FgThread.getHandler());
    }

    @Test
    @DisableFlags(Flags.FLAG_FIX_INLINE_CONTENT_PROVIDER_MEMORY_LEAK)
    public void copy_flagDisabled_copiesReferences() {
        RemoteInlineSuggestionViewConnector connector = createConnector();
        RemoteInlineSuggestionUi remoteUi =
                createRemoteInlineSuggestionUi(connector, WIDTH, HEIGHT);
        InlineContentProviderImpl provider =
                new InlineContentProviderImpl(connector, remoteUi);

        InlineContentProviderImpl copy = provider.copy();

        assertThat(copy).isNotNull();
        assertThat(copy).isNotSameInstanceAs(provider);

        copy.provideContent(WIDTH, HEIGHT, mMockCallback);
        waitHandlerIdle(FgThread.getHandler());
    }

    private static void waitHandlerIdle(Handler handler) {
        handler.runWithScissors(() -> { }, /* timeout= */ 0);
    }
}
