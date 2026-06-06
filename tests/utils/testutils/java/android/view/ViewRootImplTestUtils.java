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

package android.view;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import android.annotation.NonNull;
import android.content.Context;
import android.os.RemoteException;

/** Test utilities for {@link ViewRootImpl}. */
public final class ViewRootImplTestUtils {

    /**
     * Creates a test variant of ViewRootImpl with a given view set. This uses a mocked
     * {@link IWindowSession} so it won't communicate with WindowManager (and thus won't create any
     * windows).
     *
     * @param context the context to create the ViewRootImpl for.
     * @param view    the view to set.
     */
    @NonNull
    public static ViewRootImpl createTestViewRootImplWithView(@NonNull Context context,
            @NonNull View view) {
        final var session = mock(IWindowSession.class);
        try {
            when(session.addToDisplayAsUser(any(IWindow.class),
                    any(WindowManager.LayoutParams.class),
                    anyInt(), anyInt(), anyInt(), anyInt(),
                    any(AddWindowResult.class))).thenAnswer(invocation -> {
                        final AddWindowResult result =
                                invocation.getArgument(6, AddWindowResult.class);
                        result.relayoutResult = new WindowRelayoutResult();
                        return WindowManagerGlobal.ADD_OKAY;
                    });
        } catch (RemoteException e) {
            throw new RuntimeException("addToDisplayAsUser failed", e);
        }
        final var viewRoot = new ViewRootImpl(context, context.getDisplayNoVerify(), session,
                new WindowLayout());
        final var lp = new WindowManager.LayoutParams();
        // The mocked session doesn't set up the InputChannel, and accessing it will throw an
        // exception, so this must be explicitly skipped.
        lp.inputFeatures |= WindowManager.LayoutParams.INPUT_FEATURE_NO_INPUT_CHANNEL;
        viewRoot.setView(view, lp, null);
        return viewRoot;
    }
}
