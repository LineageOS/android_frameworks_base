/*
 * Copyright (C) 2021 The Android Open Source Project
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

package android.service.selectiontoolbar;

import android.annotation.Hide;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.app.Service;
import android.content.ClipboardManager;
import android.content.Intent;
import android.content.res.Configuration;
import android.graphics.Rect;
import android.os.Binder;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.RemoteException;
import android.util.Log;
import android.view.selectiontoolbar.ISelectionToolbarClient;
import android.view.selectiontoolbar.ISelectionToolbarService;
import android.view.selectiontoolbar.ISelectionToolbarSession;
import android.view.selectiontoolbar.SelectionToolbarRequest;
import android.view.selectiontoolbar.SelectionToolbarSessionResponse;
import android.view.selectiontoolbar.ShowInfo;
import android.view.selectiontoolbar.ToolbarMenuItem;
import android.view.selectiontoolbar.WidgetInfo;
import android.window.InputTransferToken;

import java.util.List;
import java.util.Objects;
import java.util.concurrent.Executor;
import java.util.function.Consumer;

/**
 * Service for rendering selection toolbar.
 */
@Hide
public abstract class SelectionToolbarRenderService2 extends Service {

    private static final String TAG = "SelectionToolbarRenderService2";

    /**
     * The {@link Intent} that must be declared as handled by the service.
     *
     * <p>To be supported, the service must also require the
     * {@link android.Manifest.permission#BIND_SELECTION_TOOLBAR_RENDER_SERVICE} permission so
     * that other applications can not abuse it.
     */
    public static final String SERVICE_INTERFACE =
            "android.service.selectiontoolbar.SelectionToolbarRenderService2";

    private final HandlerThread mThread =
            new HandlerThread(SelectionToolbarRenderService2.class.getSimpleName());
    private final Executor mThreadExecutor;

    public SelectionToolbarRenderService2() {
        mThread.start();
        mThreadExecutor = mThread.getThreadExecutor();
    }

    protected Handler getThreadHandler() {
        return mThread.getThreadHandler();
    }
    /**
     * Binder to receive calls from host.
     */
    private final ISelectionToolbarService mInterface =
            new ISelectionToolbarService.Stub() {

                @Override
                public void openSession(@NonNull SelectionToolbarRequest request,
                        @NonNull ISelectionToolbarClient selectionToolbarClient) {
                    Objects.requireNonNull(request, "request must not be null.");
                    Objects.requireNonNull(selectionToolbarClient,
                            "selectionToolbarClient must not be null.");
                    int uid = Binder.getCallingUid();
                    mThreadExecutor.execute(() -> {
                        DeathRecipient deathRecipient = () -> mThreadExecutor.execute(
                                () -> onUidDied(uid));
                        try {
                            selectionToolbarClient.asBinder().linkToDeath(deathRecipient, 0);
                        } catch (RemoteException e) {
                            Log.e(TAG, "ISelectionToolbarCallback has already died");
                            return;
                        }
                        RemoteCallbackWrapper remoteCallbackWrapper = new RemoteCallbackWrapper(
                                selectionToolbarClient, uid, request, deathRecipient);
                        ShowInfo showInfo = createShowInfo(request.isLayoutRequired(),
                                request.getMenuItems(), request.getContentRect(),
                                request.getSuggestedWidth(), request.getViewPortOnScreen(),
                                request.getHostInputToken(), request.isLightTheme(),
                                request.getConfiguration());
                        onShow(uid, showInfo, remoteCallbackWrapper);
                    });
                }
            };

    @Override
    @Nullable
    public final IBinder onBind(@NonNull Intent intent) {
        if (android.permission.flags.Flags.systemSelectionToolbarSessionEnabled()) {
            return mInterface.asBinder();
        }
        return null;
    }

    protected void onPasteAction(int uid) {
        getSystemService(ClipboardManager.class).notifyUserAuthorizedClipAccess(uid);
    }

    /**
     * Called when showing the selection toolbar.
     */
    public abstract void onShow(int uid, @NonNull ShowInfo showInfo,
            @NonNull SelectionToolbarRenderCallback callback);

    /**
     * Called when updating the selection toolbar.
     */
    public abstract void onUpdate(int uid, @NonNull ShowInfo showInfo);

    /**
     * Called when hiding the selection toolbar.
     */
    public abstract void onHide(int uid);

    /**
     * Called when dismissing the selection toolbar.
     */
    public abstract void onClose(int uid);

    /**
     * Called when the client process dies.
     */
    public abstract void onUidDied(int uid);

    /**
     * Callback to notify the client toolbar events.
     */
    public class RemoteCallbackWrapper implements SelectionToolbarRenderCallback {
        // This subclasses SelectionToolbarRenderService.RemoteCallbackWrapper to avoid redundant
        // code in service implementation

        private final ISelectionToolbarClient mClient;
        private final int mUid;
        private final SelectionToolbarRequest mRequest;
        private final IBinder.DeathRecipient mDeathRecipient;

        private RemoteCallbackWrapper(@NonNull ISelectionToolbarClient mSelectionToolbarClient,
                int uid, @NonNull SelectionToolbarRequest request,
                @NonNull IBinder.DeathRecipient deathRecipient) {
            mClient = mSelectionToolbarClient;
            mUid = uid;
            mRequest = request;
            mDeathRecipient = deathRecipient;
        }

        // TODO(b/215497659): handle if the binder dies.

        private void unlinkToDeath() {
            mClient.asBinder().unlinkToDeath(mDeathRecipient, 0);
        }

        @Override
        public void onShown(WidgetInfo widgetInfo) {
            mThreadExecutor.execute(() -> {
                SelectionToolbarSessionStubImpl session = new SelectionToolbarSessionStubImpl(
                        SelectionToolbarRenderService2.this, mUid, mRequest, mClient,
                        SelectionToolbarRenderService2.this::onClose, mThreadExecutor);
                SelectionToolbarSessionResponse response =
                        new SelectionToolbarSessionResponse(session);
                try {
                    mClient.onSessionOpened(response);

                    // Adapter logic to update
                    mClient.onUpdated(widgetInfo.surfacePackage, widgetInfo.contentRect,
                            widgetInfo.touchableRegion);
                } catch (RemoteException e) {
                    e.rethrowFromSystemServer();
                }
            });
        }

        @Override
        public void onInvisible() {
            try {
                mClient.onVisibilityChanged(false);
            } catch (RemoteException e) {
                // no-op
            }
        }

        @Override
        public void onUpdated(WidgetInfo widgetInfo) {
            try {
                mClient.onUpdated(widgetInfo.surfacePackage, widgetInfo.contentRect,
                        widgetInfo.touchableRegion);
            } catch (RemoteException e) {
                // no-op
            }
        }

        @Override
        public void onMenuItemClicked(int itemIndex) {
            try {
                mClient.onMenuItemClicked(itemIndex);
            } catch (RemoteException e) {
                // no-op
            }
        }
    }

    private static class SelectionToolbarSessionStubImpl extends ISelectionToolbarSession.Stub {
        private final SelectionToolbarRenderService2 mService;
        private final int mUid;
        private final SelectionToolbarRequest mRequest;
        private final ISelectionToolbarClient mClient;
        private final Consumer<Integer> mOnClosed;
        private Executor mThreadExecutor;

        SelectionToolbarSessionStubImpl(@NonNull SelectionToolbarRenderService2 service,
                int uid, @NonNull SelectionToolbarRequest request,
                @NonNull ISelectionToolbarClient client, @NonNull Consumer<Integer> onClosed,
                @NonNull Executor threadExecutor) {
            // TODO (b/450978958) Session shouldn't be holding an instance of the service. When the
            //  subclass of SelectionToolbarRenderService2 manages the session then this should be
            //  removed.
            mService = service;
            mUid = uid;
            mRequest = request;
            mClient = client;
            mOnClosed = onClosed;
            mThreadExecutor = threadExecutor;
        }

        @Override
        public void update(boolean layoutRequired, @NonNull List<ToolbarMenuItem> menuItems,
                @NonNull Rect contentRect, int suggestedWidth) {
            mThreadExecutor.execute(
                    () -> mService.onUpdate(mUid, createShowInfo(layoutRequired,
                            menuItems, contentRect, suggestedWidth, mRequest.getViewPortOnScreen(),
                            mRequest.getHostInputToken(), mRequest.isLightTheme(),
                            mRequest.getConfiguration())));
        }

        @Override
        public void hide() {
            mThreadExecutor.execute(() -> mService.onHide(mUid));
        }

        @Override
        public void close() {
            mThreadExecutor.execute(() -> mOnClosed.accept(mUid));
        }
    }

    @NonNull
    private static ShowInfo createShowInfo(boolean layoutRequired,
            @NonNull List<ToolbarMenuItem> menuItems, @NonNull Rect contentRect, int suggestedWidth,
            @NonNull Rect viewPortOnScreen, @NonNull InputTransferToken hostInputToken,
            boolean isLightTheme, @NonNull Configuration configuration) {
        ShowInfo showInfo = new ShowInfo();
        showInfo.layoutRequired = layoutRequired;
        showInfo.menuItems = menuItems;
        showInfo.contentRect = contentRect;
        showInfo.suggestedWidth = suggestedWidth;
        showInfo.viewPortOnScreen = viewPortOnScreen;
        showInfo.hostInputToken = hostInputToken.getToken();
        showInfo.isLightTheme = isLightTheme;
        showInfo.configuration = configuration;
        return showInfo;
    }
}
