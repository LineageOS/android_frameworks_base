/*
 * Copyright (C) 2025 The Android Open Source Project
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

package android.view.selectiontoolbar;

import android.annotation.Hide;
import android.annotation.NonNull;
import android.graphics.Rect;
import android.os.IBinder;
import android.os.ParcelableException;
import android.os.RemoteException;

import java.util.List;

/**
 * The client-side implementation of {@link SelectionToolbarSession}.
 */
@Hide
final class SelectionToolbarSessionWrapper implements SelectionToolbarSession,
        IBinder.DeathRecipient {
    private final SelectionToolbarProviderFactory.SelectionToolbarProviderImpl mProvider;
    private final SelectionToolbarClient mClient;
    private final SelectionToolbarClientWrapper mClientWrapper;
    private final ISelectionToolbarSession mSession;

    SelectionToolbarSessionWrapper(
            @NonNull SelectionToolbarProviderFactory.SelectionToolbarProviderImpl provider,
            @NonNull SelectionToolbarSessionResponse response,
            @NonNull SelectionToolbarClient client,
            @NonNull SelectionToolbarClientWrapper clientWrapper) {
        mProvider = provider;
        mSession = response.getSession();
        mClient = client;
        mClientWrapper = clientWrapper;
        linkDeathRecipient();
    }

    private void linkDeathRecipient() {
        try {
            mSession.asBinder().linkToDeath(this, 0 /* flags*/);
        } catch (RemoteException e) {
            binderDied();
        }
    }

    @Override
    public void update(boolean isLayoutRequired,
            List<ToolbarMenuItem> menuItems, Rect contentRect, int suggestedWidth) {
        try {
            mSession.update(isLayoutRequired,
                    menuItems, contentRect, suggestedWidth);
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    @Override
    public void hide() {
        try {
            mSession.hide();
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    @Override
    public void close() {
        try {
            mSession.close();
            mSession.asBinder().unlinkToDeath(this, 0 /* flags*/);
        } catch (Exception e) {
            // Ignore as client has already asked to close this session.
        } finally {
            mProvider.onSessionClosed(mClient);
        }
    }

    @Override
    public void binderDied() {
        mClientWrapper.onSessionError(new ParcelableException(
                new RuntimeException("Binder object hosting this session has died. "
                        + "Clean up resources.")));
    }
}
