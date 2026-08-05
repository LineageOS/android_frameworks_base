/*
 * Copyright (C) 2018 The Android Open Source Project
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
package android.service.contentcapture;

import static android.view.contentcapture.ContentCaptureEvent.TYPE_SESSION_PAUSED;
import static android.view.contentcapture.ContentCaptureEvent.TYPE_SESSION_RESUMED;
import static android.view.contentcapture.ContentCaptureHelper.sDebug;
import static android.view.contentcapture.ContentCaptureHelper.sVerbose;
import static android.view.contentcapture.ContentCaptureHelper.toList;
import static android.view.contentcapture.ContentCaptureManager.NO_SESSION_ID;

import static com.android.internal.util.function.pooled.PooledLambda.obtainMessage;

import android.annotation.CallSuper;
import android.annotation.FlaggedApi;
import android.annotation.Hide;
import android.annotation.MainThread;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.annotation.SystemApi;
import android.app.Service;
import android.app.assist.AssistContent;
import android.content.ComponentName;
import android.content.ContentCaptureOptions;
import android.content.Intent;
import android.content.pm.ParceledListSlice;
import android.os.Binder;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.Message;
import android.os.ParcelFileDescriptor;
import android.os.Process;
import android.os.RemoteException;
import android.os.SharedMemory;
import android.system.ErrnoException;
import android.system.OsConstants;
import android.util.Log;
import android.util.Slog;
import android.util.SparseArray;
import android.util.SparseIntArray;
import android.view.contentcapture.ContentCaptureCondition;
import android.view.contentcapture.ContentCaptureContext;
import android.view.contentcapture.ContentCaptureDoubleBuffer;
import android.view.contentcapture.ContentCaptureEvent;
import android.view.contentcapture.ContentCaptureFrame;
import android.view.contentcapture.ContentCaptureFrameCharSequence;
import android.view.contentcapture.ContentCaptureManager;
import android.view.contentcapture.ContentCaptureSession;
import android.view.contentcapture.ContentCaptureSessionId;
import android.view.contentcapture.DataRemovalRequest;
import android.view.contentcapture.DataShareRequest;
import android.view.contentcapture.IContentCaptureDirectManager;
import android.view.contentcapture.SharedContentCaptureFrame;
import android.view.contentcapture.flags.Flags;

import com.android.internal.annotations.VisibleForTesting;
import com.android.internal.os.IResultReceiver;
import com.android.internal.util.FrameworkStatsLog;

import java.io.FileDescriptor;
import java.io.IOException;
import java.io.PrintWriter;
import java.lang.ref.WeakReference;
import java.nio.ByteBuffer;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.function.Consumer;

/**
 * A service used to capture the content of the screen to provide contextual data in other areas of
 * the system such as Autofill.
 */
@SystemApi
public abstract class ContentCaptureService extends Service {

    private static final String TAG = ContentCaptureService.class.getSimpleName();

    /**
     * The {@link Intent} that must be declared as handled by the service.
     *
     * <p>To be supported, the service must also require the
     * {@link android.Manifest.permission#BIND_CONTENT_CAPTURE_SERVICE} permission so
     * that other applications can not abuse it.
     */
    public static final String SERVICE_INTERFACE =
            "android.service.contentcapture.ContentCaptureService";

    /**
     * The {@link Intent} that must be declared as handled by the protection service.
     *
     * <p>To be supported, the service must also require the {@link
     * android.Manifest.permission#BIND_CONTENT_CAPTURE_SERVICE} permission so that other
     * applications can not abuse it.
     */
    @Hide
    public static final String PROTECTION_SERVICE_INTERFACE =
            "android.service.contentcapture.ContentProtectionService";

    /**
     * Name under which a ContentCaptureService component publishes information about itself.
     *
     * <p>This meta-data should reference an XML resource containing a
     * <code>&lt;{@link
     * android.R.styleable#ContentCaptureService content-capture-service}&gt;</code> tag.
     *
     * <p>Here's an example of how to use it on {@code AndroidManifest.xml}:
     *
     * <pre>
     * &lt;service android:name=".MyContentCaptureService"
     *     android:permission="android.permission.BIND_CONTENT_CAPTURE_SERVICE"&gt;
     *   &lt;intent-filter&gt;
     *     &lt;action android:name="android.service.contentcapture.ContentCaptureService" /&gt;
     *   &lt;/intent-filter&gt;
     *
     *   &lt;meta-data
     *       android:name="android.content_capture"
     *       android:resource="@xml/my_content_capture_service"/&gt;
     * &lt;/service&gt;
     * </pre>
     *
     * <p>And then on {@code res/xml/my_content_capture_service.xml}:
     *
     * <pre>
     *   &lt;content-capture-service xmlns:android="http://schemas.android.com/apk/res/android"
     *       android:settingsActivity="my.package.MySettingsActivity"&gt;
     *   &lt;/content-capture-service&gt;
     * </pre>
     */
    public static final String SERVICE_META_DATA = "android.content_capture";


    /**
     * Extras key to flag that the passed in {@link AssistContent} is sent only during Activity
     * start.
     */
    @Hide
    public static final String ASSIST_CONTENT_ACTIVITY_START_KEY = "activity_start_assist_content";

    /**
     * The threshold for the number of metrics to be flushed before flushing the pending metrics.
     *
     * <p>For example, if the threshold is 10,000, then the metrics will be flushed when there are
     * 10,000 or more pending view appeared or disappeared metrics.
     */
    private static final int METRICS_FLUSH_THRESHOLD = 10_000;

    /**
     * Holds metrics that are waiting to be flushed.
     *
     * <p>Key is the session id.
     */
    @Hide
    @VisibleForTesting
    public final SparseArray<PendingMetrics> mPendingMetrics = new SparseArray<>();

    private final LocalDataShareAdapterResourceManager mDataShareAdapterResourceManager =
            new LocalDataShareAdapterResourceManager();

    private Handler mHandler;
    @Nullable private IContentCaptureServiceCallback mContentCaptureServiceCallback;
    @Nullable private IContentProtectionAllowlistCallback mContentProtectionAllowlistCallback;

    private long mCallerMismatchTimeout = 1000;
    private long mLastCallerMismatchLog;

    /** Binder that receives calls from the system server in the content capture flow. */
    private final IContentCaptureService mContentCaptureServerInterface =
            new IContentCaptureService.Stub() {

        @Override
        public void onConnected(IBinder callback, boolean verbose, boolean debug) {
            sVerbose = verbose;
            sDebug = debug;
            mHandler.sendMessage(obtainMessage(ContentCaptureService::handleOnConnected,
                    ContentCaptureService.this, callback));
        }

        @Override
        public void onDisconnected() {
            mHandler.sendMessage(obtainMessage(ContentCaptureService::handleOnDisconnected,
                    ContentCaptureService.this));
        }

        @Override
        public void onSessionStarted(ContentCaptureContext context, int sessionId, int uid,
                IResultReceiver clientReceiver, int initialState) {
            mHandler.sendMessage(obtainMessage(ContentCaptureService::handleOnCreateSession,
                    ContentCaptureService.this, context, sessionId, uid, clientReceiver,
                    initialState));
        }

        @Override
        public void onActivitySnapshot(int sessionId, SnapshotData snapshotData) {
            mHandler.sendMessage(
                    obtainMessage(ContentCaptureService::handleOnActivitySnapshot,
                            ContentCaptureService.this, sessionId, snapshotData));
        }

        @Override
        public void onSessionFinished(int sessionId) {
            mHandler.sendMessage(obtainMessage(ContentCaptureService::handleFinishSession,
                    ContentCaptureService.this, sessionId));
        }

        @Override
        public void onDataRemovalRequest(DataRemovalRequest request) {
            mHandler.sendMessage(obtainMessage(ContentCaptureService::handleOnDataRemovalRequest,
                    ContentCaptureService.this, request));
        }

        @Override
        public void onDataShared(DataShareRequest request, IDataShareCallback callback) {
            mHandler.sendMessage(obtainMessage(ContentCaptureService::handleOnDataShared,
                    ContentCaptureService.this, request, callback));
        }

        @Override
        public void onActivityEvent(ActivityEvent event) {
            mHandler.sendMessage(obtainMessage(ContentCaptureService::handleOnActivityEvent,
                    ContentCaptureService.this, event));
        }
    };

    /** Binder that receives calls from the system server in the content protection flow. */
    private final IContentProtectionService mContentProtectionServerInterface =
            new IContentProtectionService.Stub() {

                @Override
                public void onLoginDetected(
                        @SuppressWarnings("rawtypes") ParceledListSlice events) {
                    mHandler.sendMessage(
                            obtainMessage(
                                    ContentCaptureService::handleOnLoginDetected,
                                    ContentCaptureService.this,
                                    Binder.getCallingUid(),
                                    events));
                }

                @Override
                public void onUpdateAllowlistRequest(IBinder callback) {
                    mHandler.sendMessage(
                            obtainMessage(
                                    ContentCaptureService::handleOnUpdateAllowlistRequest,
                                    ContentCaptureService.this,
                                    Binder.getCallingUid(),
                                    callback));
                }
            };

    /**
     * Map between root session IDs and their corresponding {@link ContentCaptureDoubleBuffer}.
     *
     * <p>This map is necessary because Content Capture Shared Memory buffers are allocated and
     * managed per root session (e.g., per Activity window). Child sessions (like web views that
     * share the same {@link ContentCaptureManager}) do not get their own independent memory
     * buffers. Instead, they write their node updates into the shared memory of their root session.
     *
     * <p>Therefore:
     * <ul>
     *   <li><b>Keys:</b> Root session IDs (represented as {@link Integer}).</li>
     *   <li><b>Values:</b> The {@link ContentCaptureDoubleBuffer} that represents the shared memory
     *       buffer for that root session.</li>
     * </ul>
     */
    private final SparseArray<ContentCaptureDoubleBuffer> mSharedMemoryDoubleBuffers =
            new SparseArray<>();

    /** Binder that receives calls from the app in the content capture flow. */
    private final IContentCaptureDirectManager mContentCaptureClientInterface =
            new IContentCaptureDirectManager.Stub() {

                @Override
                public void sendEvents(@SuppressWarnings("rawtypes") ParceledListSlice events,
                        int reason, ContentCaptureOptions options) {
                    mHandler.sendMessage(obtainMessage(ContentCaptureService::handleSendEvents,
                            ContentCaptureService.this, Binder.getCallingUid(), events, reason,
                            options));
                }

                @Override
                public void onContentCaptureFrameCommit(int sessionId) {
                    Message message = obtainMessage(
                            ContentCaptureService::onContentCaptureFrameCommit,
                            ContentCaptureService.this, sessionId, Binder.getCallingUid());
                    mHandler.sendMessage(message);
                }

                @Override
                public void sendSharedMemory(ParcelFileDescriptor fd, int size, int sessionId) {
                    try {
                        ParcelFileDescriptor dupFd = fd.dup();
                        mHandler.sendMessage(obtainMessage(
                                ContentCaptureService::handleSendSharedMemory,
                                ContentCaptureService.this, dupFd, size, sessionId,
                                Binder.getCallingUid()));
                    } catch (IOException e) {
                        Log.e(TAG, "Failed to duplicate ParcelFileDescriptor", e);
                    }
                }
    };

    /**
     * UIDs associated with each session.
     *
     * <p>This map is populated when an session is started, which is called by the system server
     * and can be trusted. Then subsequent calls made by the app are verified against this map.
     */
    private final SparseIntArray mSessionUids = new SparseIntArray();

    @CallSuper
    @Override
    public void onCreate() {
        super.onCreate();
        mHandler = new Handler(Looper.getMainLooper(), null, true);
    }

    @Override
    public final IBinder onBind(Intent intent) {
        if (SERVICE_INTERFACE.equals(intent.getAction())) {
            return mContentCaptureServerInterface.asBinder();
        }
        if (PROTECTION_SERVICE_INTERFACE.equals(intent.getAction())) {
            return mContentProtectionServerInterface.asBinder();
        }
        Log.w(
                TAG,
                "Tried to bind to wrong intent (should be "
                        + SERVICE_INTERFACE
                        + " or "
                        + PROTECTION_SERVICE_INTERFACE
                        + "): "
                        + intent);
        return null;
    }

    /**
     * Explicitly limits content capture to the given packages and activities.
     *
     * <p>To reset the allowlist, call it passing {@code null} to both arguments.
     *
     * <p>Useful when the service wants to restrict content capture to a category of apps, like
     * chat apps. For example, if the service wants to support view captures on all activities of
     * app {@code ChatApp1} and just activities {@code act1} and {@code act2} of {@code ChatApp2},
     * it would call: {@code setContentCaptureWhitelist(Sets.newArraySet("ChatApp1"),
     * Sets.newArraySet(new ComponentName("ChatApp2", "act1"),
     * new ComponentName("ChatApp2", "act2")));}
     */
    public final void setContentCaptureWhitelist(@Nullable Set<String> packages,
            @Nullable Set<ComponentName> activities) {

        IContentCaptureServiceCallback contentCaptureCallback = mContentCaptureServiceCallback;
        IContentProtectionAllowlistCallback contentProtectionAllowlistCallback =
                mContentProtectionAllowlistCallback;

        if (contentCaptureCallback == null && contentProtectionAllowlistCallback == null) {
            Log.w(TAG, "setContentCaptureWhitelist(): missing both server callbacks");
            return;
        }

        if (contentCaptureCallback != null) {
            if (contentProtectionAllowlistCallback != null) {
                throw new IllegalStateException("Have both server callbacks");
            }
            try {
                contentCaptureCallback.setContentCaptureWhitelist(
                        toList(packages), toList(activities));
            } catch (RemoteException e) {
                e.rethrowFromSystemServer();
            }
            return;
        }

        try {
            contentProtectionAllowlistCallback.setAllowlist(toList(packages));
        } catch (RemoteException e) {
            e.rethrowFromSystemServer();
        }
    }

    /**
     * Explicitly sets the conditions for which content capture should be available by an app.
     *
     * <p>Typically used to restrict content capture to a few websites on browser apps. Example:
     *
     * <code>
     *   ArraySet<ContentCaptureCondition> conditions = new ArraySet<>(1);
     *   conditions.add(new ContentCaptureCondition(new LocusId("^https://.*\\.example\\.com$"),
     *       ContentCaptureCondition.FLAG_IS_REGEX));
     *   service.setContentCaptureConditions("com.example.browser_app", conditions);
     *
     * </code>
     *
     * <p>NOTE: </p> this method doesn't automatically disable content capture for the given
     * conditions; it's up to the {@code packageName} implementation to call
     * {@link ContentCaptureManager#getContentCaptureConditions()} and disable it accordingly.
     *
     * @param packageName name of the packages where the restrictions are set.
     * @param conditions list of conditions, or {@code null} to reset the conditions for the
     * package.
     */
    public final void setContentCaptureConditions(@NonNull String packageName,
            @Nullable Set<ContentCaptureCondition> conditions) {
        final IContentCaptureServiceCallback callback = mContentCaptureServiceCallback;
        if (callback == null) {
            Log.w(TAG, "setContentCaptureConditions(): no server callback");
            return;
        }

        try {
            callback.setContentCaptureConditions(packageName, toList(conditions));
        } catch (RemoteException e) {
            e.rethrowFromSystemServer();
        }
    }

    /**
     * Explicitly sets the Content Capture version status for the given packages and activities.
     *
     * <p>This method allows the service to granularly control which Content Capture Version
     * is active for targeted applications or specific components. This is particularly useful
     * during transitions between API iterations.
     *
     * <p>The configuration provided in this method is stateless and non-accumulating. Each call
     * completely replaces the previous configuration.</p>
     *
     * <p>A version change is broadcast to allowlisted applications immediately and is made
     * available to any allowlisted application that starts after the change. However, already
     * created {@link ContentCaptureSession} objects are not updated to the new version
     * configuration. Therefore, a connected Activity will continue to report to the Content Capture
     * version that was active during its creation. Only after a restart will the activities pick
     * up the new version configuration.</p>
     *
     * <p>To evaluate which Content Capture version is utilized for a particular activity, the
     * system performs the following resolution sequence:
     * <ol>
     *   <li>First, the system examines the {@code activities} map. If the exact component matches,
     *       the corresponding version configuration is applied.</li>
     *   <li>If the activity is not specified, the system inspects the {@code packages} map.
     *       If the activity's package is found within this map, the provided version
     *       configuration is applied.</li>
     *   <li>Finally, the system defaults to enabling {@link ContentCaptureSession#VERSION_1}.</li>
     * </ol>
     *
     * <p><b>Note:</b> Content Capture versions are mutually exclusive for a given activity.
     * Only one version can be active at a time.</p>
     *
     * <p><b>Note:</b> The version configuration does not override the allowlist. A package or
     * component that is not allowlisted will not be considered for version control. Make sure that
     * all given packages and components are also allowlisted.</p>
     *
     * @param packages A map of package names to their corresponding Version, or {@code null} to
     *                 reset version control for all packages.
     * @param activities A map of ComponentNames to their corresponding Version, or {@code null} to
     *                   reset version control for all activities.
     *
     * @throws IllegalStateException if called before the service is connected, as signaled by
     *         {@link #onConnected()}.
     */
    @FlaggedApi(Flags.FLAG_CCAPI_NEXT_ENABLED)
    public final void setContentCaptureVersions(@Nullable Map<String, Integer> packages,
            @Nullable Map<ComponentName, Integer> activities) {
        final IContentCaptureServiceCallback callback = mContentCaptureServiceCallback;
        if (callback == null) {
            throw new IllegalStateException("Service not connected; "
                    + "this method can only be called after onConnected()");
        }

        try {
            callback.setContentCaptureVersions(packages, activities);
        } catch (RemoteException e) {
            e.rethrowFromSystemServer();
        }
    }


    /**
     * Called when the Android system connects to service.
     *
     * <p>You should generally do initialization here rather than in {@link #onCreate}.
     */
    public void onConnected() {
        Slog.i(TAG, "bound to " + getClass().getName());
    }

    /**
     * Creates a new content capture session.
     *
     * @param context content capture context
     * @param sessionId the session's Id
     */
    public void onCreateContentCaptureSession(@NonNull ContentCaptureContext context,
            @NonNull ContentCaptureSessionId sessionId) {
        if (sVerbose) {
            Log.v(TAG, "onCreateContentCaptureSession(id=" + sessionId + ", ctx=" + context + ")");
        }
    }

    /**
     * Notifies the service of {@link ContentCaptureEvent events} associated with a content capture
     * session.
     *
     * @param sessionId the session's Id
     * @param event the event
     */
    public void onContentCaptureEvent(@NonNull ContentCaptureSessionId sessionId,
            @NonNull ContentCaptureEvent event) {
        if (sVerbose) Log.v(TAG, "onContentCaptureEventsRequest(id=" + sessionId + ")");
    }

    /**
     * Notifies the service that the app requested to remove content capture data.
     *
     * @param request the content capture data requested to be removed
     */
    public void onDataRemovalRequest(@NonNull DataRemovalRequest request) {
        if (sVerbose) Log.v(TAG, "onDataRemovalRequest()");
    }

    /**
     * Notifies the service that data has been shared via a readable file.
     *
     * @param request request object containing information about data being shared
     * @param callback callback to be fired with response on whether the request is "needed" and can
     *                 be handled by the Content Capture service.
     */
    @SystemApi
    public void onDataShareRequest(@NonNull DataShareRequest request,
            @NonNull DataShareCallback callback) {
        if (sVerbose) Log.v(TAG, "onDataShareRequest()");
    }

    /**
     * Notifies the service of {@link SnapshotData snapshot data} associated with an activity.
     *
     * @param sessionId the session's Id. This may also be
     *                  {@link ContentCaptureSession#NO_SESSION_ID} if no content capture session
     *                  exists for the activity being snapshotted
     * @param snapshotData the data
     */
    public void onActivitySnapshot(@NonNull ContentCaptureSessionId sessionId,
            @NonNull SnapshotData snapshotData) {
        if (sVerbose) Log.v(TAG, "onActivitySnapshot(id=" + sessionId + ")");
    }

    /**
     * Notifies the service of an activity-level event that is not associated with a session.
     *
     * <p>This method can be used to track some high-level events for all activities, even those
     * that are not allowlisted for Content Capture.
     *
     * @param event high-level activity event
     */
    public void onActivityEvent(@NonNull ActivityEvent event) {
        if (sVerbose) Log.v(TAG, "onActivityEvent(): " + event);
    }

    /**
     * Destroys the content capture session.
     *
     * @param sessionId the id of the session to destroy
     * */
    public void onDestroyContentCaptureSession(@NonNull ContentCaptureSessionId sessionId) {
        if (sVerbose) Log.v(TAG, "onDestroyContentCaptureSession(id=" + sessionId + ")");
    }

    /**
     * Disables the Content Capture service for the given user.
     */
    public final void disableSelf() {
        if (sDebug) Log.d(TAG, "disableSelf()");

        final IContentCaptureServiceCallback callback = mContentCaptureServiceCallback;
        if (callback == null) {
            Log.w(TAG, "disableSelf(): no server callback");
            return;
        }
        try {
            callback.disableSelf();
        } catch (RemoteException e) {
            e.rethrowFromSystemServer();
        }
    }

    private void onContentCaptureFrameCommit(int sessionId, int uid) {
        if (!handleIsRightCallerFor(sessionId, uid)) {
            return;
        }
        ContentCaptureDoubleBuffer doubleBuffer = mSharedMemoryDoubleBuffers.get(sessionId);
        if (doubleBuffer == null) {
            Log.w(TAG, "onContentCaptureFrameCommit: ContentCaptureDoubleBuffer was "
                    + "not initialized.");
            return;
        }

        // --- Reading Phase (Locks internally) ---
        try (SharedContentCaptureFrame frame = doubleBuffer.beginRead()) {
            if (frame == null) {
                // If read failed (returned null), it means the producer was writing or no new frame
                // so we should try again on the next loop iteration.
                Log.d(TAG, "Missed a frame! Producer was actively writing when we tried to read.");
                return;
            }

            onContentCaptureFrameAvailable(new ContentCaptureSessionId(sessionId), frame);
        } catch (RuntimeException e) {
            Log.e(TAG, "Malformed ContentCaptureFrame from session " + sessionId
                    + " (uid " + uid + "), ignoring frame.", e);
        }
    }

    /**
     * Processes the incoming shared memory file descriptor sent by the client.
     *
     * <p>When an Activity initializes its
     * {@link android.view.contentcapture.MainContentCaptureSession}, it allocates a shared memory
     * region and sends its file descriptor to this {@code ContentCaptureService} via
     * {@link IContentCaptureDirectManager#sendSharedMemory}. This method is the endpoint that
     * receives that memory.
     *
     * <p>It maps the received buffer into the service process space as a
     * {@link ContentCaptureDoubleBuffer} and associates it with the root session ID in
     * {@link #mSharedMemoryDoubleBuffers}. If a previous buffer existed for this session, it is
     * safely unmapped to prevent memory leaks.
     *
     * @param fd the file descriptor to duplicate and map.
     * @param size the size of the shared memory region in bytes.
     * @param sessionId the root session ID.
     * @param uid the calling UID of the client application.
     */
    private void handleSendSharedMemory(ParcelFileDescriptor fd, int size, int sessionId, int uid) {
        try {
            if (!handleIsRightCallerFor(sessionId, uid)) {
                return;
            }

            try (SharedMemory sm = SharedMemory.fromFileDescriptor(fd)) {
                if (size < ContentCaptureDoubleBuffer.MIN_SHARED_MEMORY_SIZE
                        || size > sm.getSize()) {
                    Log.w(TAG, "Invalid shared memory size: " + size
                            + " (actual size: " + sm.getSize()
                            + ", min required: "
                            + ContentCaptureDoubleBuffer.MIN_SHARED_MEMORY_SIZE + ")");
                    return;
                }
                ByteBuffer mappedBuffer =
                        sm.map(OsConstants.PROT_READ | OsConstants.PROT_WRITE, 0, size);
                ContentCaptureDoubleBuffer newConsumer =
                        ContentCaptureDoubleBuffer.attach(mappedBuffer);

                ContentCaptureDoubleBuffer oldBuffer = mSharedMemoryDoubleBuffers.get(sessionId);

                if (oldBuffer != null) {
                    // Unmap old buffer!
                    oldBuffer.unmap();
                }

                mSharedMemoryDoubleBuffers.put(sessionId, newConsumer);
                Log.d(TAG, "SharedMemory is mapped and connected successfully on main thread");
            } catch (ErrnoException | IllegalArgumentException | IndexOutOfBoundsException
                     | SecurityException e) {
                Log.w(TAG, "Error mapping sharedMemory", e);
            }
        } finally {
            try {
                if (fd != null) {
                    fd.close();
                }
            } catch (IOException e) {
                Log.w(TAG, "Error closing ParcelFileDescriptor", e);
            }
        }
    }

    /**
     * Notifies the service when a new frame of content capture data is committed and ready to be
     * read.
     *
     * <p>This callback is invoked on the service main thread. The provided {@code frame}
     * is a {@link SharedContentCaptureFrame} representing a read-locked view of the
     * committed frame. The service can traverse this frame using a
     * {@link ContentCaptureFrame.Cursor}.
     *
     * <p><b>Lifecycle and Buffer Safety:</b>
     * <ul>
     *   <li>The data inside this frame is guaranteed to be safe to read during the callback
     *       execution because the underlying system uses double buffering to isolate write
     *       operations to the inactive section.</li>
     *   <li>Once this callback returns, the frame is closed and the read lock is released. Any
     *       attempts to read from the frame or create new cursors from it after this callback
     *       returns will throw an {@link IllegalStateException}.</li>
     *   <li>If the service needs to persist or process the frame data asynchronously after this
     *       callback returns, it must copy the data (e.g. by caching strings via
     *       {@link ContentCaptureFrameCharSequence#toString()} or copying the frame via
     *       {@link SharedContentCaptureFrame#copy()}).</li>
     * </ul>
     *
     * @param sessionId The unique identifier of the Content Capture session.
     * @param frame     The read-locked {@link SharedContentCaptureFrame} containing the committed
     *                  frame data.
     *
     * @see ContentCaptureFrame
     * @see SharedContentCaptureFrame
     */
    @SystemApi
    @FlaggedApi(Flags.FLAG_CCAPI_NEXT_ENABLED)
    public void onContentCaptureFrameAvailable(@NonNull ContentCaptureSessionId sessionId,
            @NonNull SharedContentCaptureFrame frame) {
        if (sVerbose) Log.v(TAG, "onContentCaptureFrameAvailable(id=" + sessionId + ")");
    }

    /**
     * Called when the Android system disconnects from the service.
     *
     * <p> At this point this service may no longer be an active {@link ContentCaptureService}.
     * It should not make calls on {@link ContentCaptureManager} that requires the caller to be
     * the current service.
     */
    public void onDisconnected() {
        Slog.i(TAG, "unbinding from " + getClass().getName());
    }

    @Override
    @CallSuper
    protected void dump(FileDescriptor fd, PrintWriter pw, String[] args) {
        pw.print("Debug: "); pw.print(sDebug); pw.print(" Verbose: "); pw.println(sVerbose);
        final int size = mSessionUids.size();
        pw.print("Number sessions: "); pw.println(size);
        if (size > 0) {
            final String prefix = "  ";
            for (int i = 0; i < size; i++) {
                pw.print(prefix); pw.print(mSessionUids.keyAt(i));
                pw.print(": uid="); pw.println(mSessionUids.valueAt(i));
            }
        }
    }

    private void handleOnConnected(@NonNull IBinder callback) {
        mContentCaptureServiceCallback = IContentCaptureServiceCallback.Stub.asInterface(callback);
        onConnected();
    }

    private void handleOnDisconnected() {
        onDisconnected();
        if (mPendingMetrics.size() != 0) {
            Log.i(TAG, "Flushing " + mPendingMetrics.size() + " pending metrics on disconnect");
            flushAllPendingMetrics();
        }
        mContentCaptureServiceCallback = null;
        mContentProtectionAllowlistCallback = null;
    }

    //TODO(b/111276913): consider caching the InteractionSessionId for the lifetime of the session,
    // so we don't need to create a temporary InteractionSessionId for each event.

    private void handleOnCreateSession(@NonNull ContentCaptureContext context,
            int sessionId, int uid, IResultReceiver clientReceiver, int initialState) {
        mSessionUids.put(sessionId, uid);
        onCreateContentCaptureSession(context, new ContentCaptureSessionId(sessionId));

        final int clientFlags = context.getFlags();
        int stateFlags = 0;
        if ((clientFlags & ContentCaptureContext.FLAG_DISABLED_BY_FLAG_SECURE) != 0) {
            stateFlags |= ContentCaptureSession.STATE_FLAG_SECURE;
        }
        if ((clientFlags & ContentCaptureContext.FLAG_DISABLED_BY_APP) != 0) {
            stateFlags |= ContentCaptureSession.STATE_BY_APP;
        }
        if (stateFlags == 0) {
            stateFlags = initialState;
        } else {
            stateFlags |= ContentCaptureSession.STATE_DISABLED;
        }
        setClientState(clientReceiver, stateFlags, mContentCaptureClientInterface.asBinder());
    }

    @MainThread
    private void handleSendEvents(int uid,
            @NonNull ParceledListSlice<ContentCaptureEvent> parceledEvents, int reason,
            @Nullable ContentCaptureOptions options) {
        final List<ContentCaptureEvent> events = parceledEvents.getList();
        if (events.isEmpty()) {
            Log.w(TAG, "handleSendEvents() received empty list of events");
            return;
        }

        int lastSessionId = NO_SESSION_ID;
        ContentCaptureSessionId sessionId = null;

        for (int i = 0; i < events.size(); i++) {
            final ContentCaptureEvent event = events.get(i);
            if (!handleIsRightCallerFor(event, uid)) continue;

            final int sessionIdInt = event.getSessionId();
            if (sessionIdInt != lastSessionId) {
                sessionId = new ContentCaptureSessionId(sessionIdInt);
                lastSessionId = sessionIdInt;
            }

            final int eventType = event.getType();
            PendingMetrics pendingMetrics = mPendingMetrics.get(sessionIdInt);
            if (pendingMetrics == null) {
                pendingMetrics = new PendingMetrics();
                mPendingMetrics.put(sessionIdInt, pendingMetrics);
            }
            final ContentCaptureContext clientContext = event.getContentCaptureContext();
            pendingMetrics.update(
                    clientContext != null ? clientContext.getActivityComponent() : null,
                    options,
                    reason);

            boolean shouldFlushMetrics = false;
            switch (eventType) {
                case ContentCaptureEvent.TYPE_SESSION_STARTED:
                    clientContext.setParentSessionId(event.getParentSessionId());
                    mSessionUids.put(sessionIdInt, uid);
                    onCreateContentCaptureSession(clientContext, sessionId);
                    pendingMetrics.metrics.sessionStarted++;
                    break;
                case ContentCaptureEvent.TYPE_SESSION_FINISHED:
                    mSessionUids.delete(sessionIdInt);
                    onDestroyContentCaptureSession(sessionId);
                    pendingMetrics.metrics.sessionFinished++;
                    // Flush immediately when session is finished, regardless of threshold.
                    shouldFlushMetrics = true;
                    break;
                case ContentCaptureEvent.TYPE_SESSION_PAUSED:
                    onContentCaptureEvent(sessionId, event);
                    // Flush immediately when session is paused, regardless of threshold.
                    shouldFlushMetrics = true;
                    break;
                case ContentCaptureEvent.TYPE_VIEW_APPEARED:
                    onContentCaptureEvent(sessionId, event);
                    pendingMetrics.metrics.viewAppearedCount++;
                    shouldFlushMetrics = isOverThreshold(pendingMetrics.metrics);
                    break;
                case ContentCaptureEvent.TYPE_VIEW_DISAPPEARED:
                    onContentCaptureEvent(sessionId, event);
                    pendingMetrics.metrics.viewDisappearedCount++;
                    shouldFlushMetrics = isOverThreshold(pendingMetrics.metrics);
                    break;
                case ContentCaptureEvent.TYPE_VIEW_TEXT_CHANGED:
                    onContentCaptureEvent(sessionId, event);
                    pendingMetrics.metrics.viewTextChangedCount++;
                    shouldFlushMetrics = isOverThreshold(pendingMetrics.metrics);
                    break;
                default:
                    onContentCaptureEvent(sessionId, event);
            }

            if (shouldFlushMetrics) {
                flushMetricsForSession(sessionIdInt);
            }
        }
    }

    private static boolean isOverThreshold(@NonNull FlushMetrics metrics) {
        return metrics.viewAppearedCount >= METRICS_FLUSH_THRESHOLD
                || metrics.viewDisappearedCount >= METRICS_FLUSH_THRESHOLD
                || metrics.viewTextChangedCount >= METRICS_FLUSH_THRESHOLD;
    }

    private void handleOnLoginDetected(
            int uid, @NonNull ParceledListSlice<ContentCaptureEvent> parceledEvents) {
        if (uid != Process.SYSTEM_UID) {
            Log.e(TAG, "handleOnLoginDetected() not allowed for uid: " + uid);
            return;
        }
        List<ContentCaptureEvent> events = parceledEvents.getList();
        int sessionIdInt = events.isEmpty() ? NO_SESSION_ID : events.get(0).getSessionId();
        ContentCaptureSessionId sessionId = new ContentCaptureSessionId(sessionIdInt);

        ContentCaptureEvent startEvent =
                new ContentCaptureEvent(sessionIdInt, TYPE_SESSION_RESUMED);
        startEvent.setSelectionIndex(0, events.size());
        onContentCaptureEvent(sessionId, startEvent);

        events.forEach(event -> onContentCaptureEvent(sessionId, event));

        ContentCaptureEvent endEvent = new ContentCaptureEvent(sessionIdInt, TYPE_SESSION_PAUSED);
        onContentCaptureEvent(sessionId, endEvent);
    }

    private void handleOnUpdateAllowlistRequest(int uid, @NonNull IBinder callback) {
        if (uid != Process.SYSTEM_UID) {
            Log.e(TAG, "handleOnUpdateAllowlistRequest() not allowed for uid: " + uid);
            return;
        }
        mContentProtectionAllowlistCallback =
                IContentProtectionAllowlistCallback.Stub.asInterface(callback);
        onConnected();
    }

    private void handleOnActivitySnapshot(int sessionId, @NonNull SnapshotData snapshotData) {
        onActivitySnapshot(new ContentCaptureSessionId(sessionId), snapshotData);
    }

    private void handleFinishSession(int sessionId) {
        mSessionUids.delete(sessionId);
        // We only react to top level session end events to unmap the corresponding SharedMemory
        // because child sessions do not get their own SharedMemory. Their end events are handled
        // by `handleSendEvents`.
        ContentCaptureDoubleBuffer doubleBuffer = mSharedMemoryDoubleBuffers.get(sessionId);
        if (doubleBuffer != null) {
            doubleBuffer.unmap();
            mSharedMemoryDoubleBuffers.delete(sessionId);
        }
        flushMetricsForSession(sessionId);
        onDestroyContentCaptureSession(new ContentCaptureSessionId(sessionId));
    }

    private void handleOnDataRemovalRequest(@NonNull DataRemovalRequest request) {
        onDataRemovalRequest(request);
    }

    private void handleOnDataShared(@NonNull DataShareRequest request,
            IDataShareCallback callback) {
        onDataShareRequest(request, new DataShareCallback() {

            @Override
            public void onAccept(@NonNull Executor executor,
                    @NonNull DataShareReadAdapter adapter) {
                Objects.requireNonNull(adapter);
                Objects.requireNonNull(executor);

                DataShareReadAdapterDelegate delegate =
                        new DataShareReadAdapterDelegate(executor, adapter,
                                mDataShareAdapterResourceManager);

                try {
                    callback.accept(delegate);
                } catch (RemoteException e) {
                    Slog.e(TAG, "Failed to accept data sharing", e);
                }
            }

            @Override
            public void onReject() {
                try {
                    callback.reject();
                } catch (RemoteException e) {
                    Slog.e(TAG, "Failed to reject data sharing", e);
                }
            }
        });
    }

    private void handleOnActivityEvent(@NonNull ActivityEvent event) {
        onActivityEvent(event);
    }

    /**
     * Checks if the given {@code uid} owns the session associated with the event.
     */
    private boolean handleIsRightCallerFor(@NonNull ContentCaptureEvent event, int uid) {
        final int sessionId;
        switch (event.getType()) {
            case ContentCaptureEvent.TYPE_SESSION_STARTED:
            case ContentCaptureEvent.TYPE_SESSION_FINISHED:
                sessionId = event.getParentSessionId();
                break;
            default:
                sessionId = event.getSessionId();
        }
        if (mSessionUids.indexOfKey(sessionId) < 0) {
            if (sVerbose) {
                Log.v(TAG, "handleIsRightCallerFor(" + event + "): no session for " + sessionId
                        + ": " + mSessionUids);
            }
            // Just ignore, as the session could have been finished already
            return false;
        }
        final int rightUid = mSessionUids.get(sessionId);
        if (rightUid != uid) {
            Log.e(TAG, "invalid call from UID " + uid + ": session " + sessionId + " belongs to "
                    + rightUid);
            long now = System.currentTimeMillis();
            if (now - mLastCallerMismatchLog > mCallerMismatchTimeout) {
                FrameworkStatsLog.write(FrameworkStatsLog.CONTENT_CAPTURE_CALLER_MISMATCH_REPORTED,
                        getPackageManager().getNameForUid(rightUid),
                        getPackageManager().getNameForUid(uid));
                mLastCallerMismatchLog = now;
            }
            return false;
        }
        return true;

    }

    /**
     * Checks if the given {@code uid} owns the session associated with the sessionId.
     *
     * @param sessionId the session ID to check.
     * @param uid       the calling UID.
     * @return true if the UID owns the session, false otherwise.
     */
    private boolean handleIsRightCallerFor(int sessionId, int uid) {
        if (mSessionUids.indexOfKey(sessionId) < 0) {
            if (sVerbose) {
                Log.v(TAG, "handleIsRightCallerFor(session=" + sessionId + "): no session for "
                        + sessionId + ": " + mSessionUids);
            }
            // Just ignore, as the session could have been finished already
            return false;
        }
        final int rightUid = mSessionUids.get(sessionId);
        if (rightUid != uid) {
            Log.e(TAG, "invalid call from UID " + uid + ": session " + sessionId
                    + " belongs to " + rightUid);
            long now = System.currentTimeMillis();
            if (now - mLastCallerMismatchLog > mCallerMismatchTimeout) {
                FrameworkStatsLog.write(
                        FrameworkStatsLog.CONTENT_CAPTURE_CALLER_MISMATCH_REPORTED,
                        getPackageManager().getNameForUid(rightUid),
                        getPackageManager().getNameForUid(uid));
                mLastCallerMismatchLog = now;
            }
            return false;
        }
        return true;
    }

    /**
     * Sends the state of the {@link ContentCaptureManager} in the client app.
     *
     * @param clientReceiver receiver in the client app.
     * @param sessionState state of the session
     * @param binder handle to the {@code IContentCaptureDirectManager} object that resides in the
     * service.
     */
    @Hide
    public static void setClientState(@NonNull IResultReceiver clientReceiver,
            int sessionState, @Nullable IBinder binder) {
        try {
            final Bundle extras;
            if (binder != null) {
                extras = new Bundle();
                extras.putBinder(ContentCaptureSession.EXTRA_BINDER, binder);
            } else {
                extras = null;
            }
            clientReceiver.send(sessionState, extras);
        } catch (RemoteException e) {
            Slog.w(TAG, "Error async reporting result to client: " + e);
        }
    }

    @MainThread
    private void flushAllPendingMetrics() {
        if (mPendingMetrics.size() == 0) {
            if (sDebug) {
                Log.d(TAG, "flushAllPendingMetrics() - nothing to flush");
            }
            return;
        }

        if (sDebug) {
            Log.d(TAG, "Flushing metrics for " + mPendingMetrics.size() + " sessions");
        }

        for (int i = 0; i < mPendingMetrics.size(); i++) {
            final int sessionId = mPendingMetrics.keyAt(i);
            final PendingMetrics pendingMetrics = mPendingMetrics.valueAt(i);
            writeFlushMetrics(sessionId, pendingMetrics.activityComponent, pendingMetrics.metrics,
                    pendingMetrics.options, pendingMetrics.flushReason);
        }

        mPendingMetrics.clear();
    }

    @MainThread
    private void flushMetricsForSession(int sessionId) {
        int index = mPendingMetrics.indexOfKey(sessionId);
        if (index < 0) {
            return;
        }
        final PendingMetrics pendingMetrics = mPendingMetrics.get(sessionId);
        mPendingMetrics.removeAt(index);
        if (pendingMetrics == null) {
            return;
        }
        if (sDebug) {
            Log.d(TAG, "Flushing metrics for session " + sessionId);
        }
        writeFlushMetrics(sessionId, pendingMetrics.activityComponent, pendingMetrics.metrics,
                pendingMetrics.options, pendingMetrics.flushReason);
    }

    /**
     * Logs the metrics for content capture events flushing.
     */
    private void writeFlushMetrics(int sessionId, @Nullable ComponentName app,
            @NonNull FlushMetrics flushMetrics, @Nullable ContentCaptureOptions options,
            int flushReason) {
        if (mContentCaptureServiceCallback == null) {
            Log.w(TAG, "writeSessionFlush(): no server callback");
            return;
        }

        try {
            mContentCaptureServiceCallback.writeSessionFlush(
                    sessionId, app, flushMetrics, options, flushReason);
        } catch (RemoteException e) {
            Log.e(TAG, "failed to write flush metrics: " + e);
        }
    }

    /**
     * Container for metrics that are batched before being flushed.
     */
    @Hide
    @VisibleForTesting
    public static class PendingMetrics {
        private final FlushMetrics metrics = new FlushMetrics();
        @Nullable private ComponentName activityComponent;
        @Nullable private ContentCaptureOptions options;
        private int flushReason;

        private void update(
                @Nullable ComponentName activityComponent,
                @Nullable ContentCaptureOptions options,
                int flushReason) {
            if (this.activityComponent == null && activityComponent != null) {
                this.activityComponent = activityComponent;
            }
            this.options = options;
            this.flushReason = flushReason;
        }

        @VisibleForTesting
        public FlushMetrics getMetrics() {
            return metrics;
        }
    }

    private static class DataShareReadAdapterDelegate extends IDataShareReadAdapter.Stub {

        private final WeakReference<LocalDataShareAdapterResourceManager> mResourceManagerReference;
        private final Object mLock = new Object();

        DataShareReadAdapterDelegate(Executor executor, DataShareReadAdapter adapter,
                LocalDataShareAdapterResourceManager resourceManager) {
            Objects.requireNonNull(executor);
            Objects.requireNonNull(adapter);
            Objects.requireNonNull(resourceManager);

            resourceManager.initializeForDelegate(this, adapter, executor);
            mResourceManagerReference = new WeakReference<>(resourceManager);
        }

        @Override
        public void start(ParcelFileDescriptor fd)
                throws RemoteException {
            synchronized (mLock) {
                executeAdapterMethodLocked(adapter -> adapter.onStart(fd), "onStart");
            }
        }

        @Override
        public void error(int errorCode) throws RemoteException {
            synchronized (mLock) {
                executeAdapterMethodLocked(
                        adapter -> adapter.onError(errorCode), "onError");
                clearHardReferences();
            }
        }

        @Override
        public void finish() throws RemoteException {
            synchronized (mLock) {
                clearHardReferences();
            }
        }

        private void executeAdapterMethodLocked(Consumer<DataShareReadAdapter> adapterFn,
                String methodName) {
            LocalDataShareAdapterResourceManager resourceManager = mResourceManagerReference.get();
            if (resourceManager == null) {
                Slog.w(TAG, "Can't execute " + methodName + "(), resource manager has been GC'ed");
                return;
            }

            DataShareReadAdapter adapter = resourceManager.getAdapter(this);
            Executor executor = resourceManager.getExecutor(this);

            if (adapter == null || executor == null) {
                Slog.w(TAG, "Can't execute " + methodName + "(), references are null");
                return;
            }

            final long identity = Binder.clearCallingIdentity();
            try {
                executor.execute(() -> adapterFn.accept(adapter));
            } finally {
                Binder.restoreCallingIdentity(identity);
            }
        }

        private void clearHardReferences() {
            LocalDataShareAdapterResourceManager resourceManager = mResourceManagerReference.get();
            if (resourceManager == null) {
                Slog.w(TAG, "Can't clear references, resource manager has been GC'ed");
                return;
            }

            resourceManager.clearHardReferences(this);
        }
    }

    /**
     * Wrapper class making sure dependencies on the current application stay in the application
     * context.
     */
    private static class LocalDataShareAdapterResourceManager {

        // Keeping hard references to the remote objects in the current process (static context)
        // to prevent them to be gc'ed during the lifetime of the application. This is an
        // artifact of only operating with weak references remotely: there has to be at least 1
        // hard reference in order for this to not be killed.
        private Map<DataShareReadAdapterDelegate, DataShareReadAdapter>
                mDataShareReadAdapterHardReferences = new HashMap<>();
        private Map<DataShareReadAdapterDelegate, Executor> mExecutorHardReferences =
                new HashMap<>();


        void initializeForDelegate(DataShareReadAdapterDelegate delegate,
                DataShareReadAdapter adapter, Executor executor) {
            mDataShareReadAdapterHardReferences.put(delegate, adapter);
            mExecutorHardReferences.put(delegate, executor);
        }

        Executor getExecutor(DataShareReadAdapterDelegate delegate) {
            return mExecutorHardReferences.get(delegate);
        }

        DataShareReadAdapter getAdapter(DataShareReadAdapterDelegate delegate) {
            return mDataShareReadAdapterHardReferences.get(delegate);
        }

        void clearHardReferences(DataShareReadAdapterDelegate delegate) {
            mDataShareReadAdapterHardReferences.remove(delegate);
            mExecutorHardReferences.remove(delegate);
        }
    }
}
