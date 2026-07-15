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

package com.android.server.media.projection.tracing;

import android.content.Context;
import android.hardware.display.DisplayManager;
import android.internal.perfetto.protos.TracePacketOuterClass.TracePacket;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.SystemClock;
import android.os.SystemProperties;
import android.util.Log;
import android.util.SparseArray;
import android.util.proto.ProtoOutputStream;
import android.view.Display;

import com.android.internal.FrameworksBaseTracePacketOuterClass.FrameworksBaseTracePacket;
import com.android.internal.FrameworksBaseTracePacketOuterClass.VideoFrameError;

/**
 * Captures video frames from physical displays and writes them as Perfetto trace packets.
 *
 * <p>When a Perfetto trace session enables the {@code android.display.video} data source,
 * this class creates downscaled {@code AUTO_MIRROR} virtual-display mirrors for each physical
 * display and captures frames event-driven (on screen change). Frames are encoded by
 * MediaCodec (H.264 or HEVC) and written as top-level {@code TracePacket.video_frame}
 * packets, one per recomposite.
 *
 * <p>Zero cost when tracing is not active — only the Perfetto data source registration exists.
 */
public class VideoFrameTracing {
    private static final String TAG = "VideoFrameTracing";

    private final DisplayManager mDisplayManager;
    private final VideoFrameDataSource mDataSource;

    private HandlerThread mWorkerThread;
    private Handler mHandler;
    private final SparseArray<VideoEncodeSession> mSessions = new SparseArray<>();
    private VideoFrameDataSource.Config mConfig;
    // Read on the binder DisplayListener thread, written on the perfetto
    // data-source callback thread (onStop) -- volatile for visibility.
    private volatile boolean mCapturing;

    private final DisplayManager.DisplayListener mDisplayListener =
            new DisplayManager.DisplayListener() {
                @Override
                public void onDisplayAdded(int displayId) {
                    // Registered with mHandler, so this already runs on the worker thread;
                    // start synchronously.
                    if (mCapturing) {
                        startSessionForDisplay(displayId);
                    }
                }

                @Override
                public void onDisplayRemoved(int displayId) {
                    if (mCapturing) {
                        stopSessionForDisplay(displayId);
                    }
                }

                @Override
                public void onDisplayChanged(int displayId) {
                    // Resolution/rotation changes are handled by the virtual display mirror.
                }
            };

    public VideoFrameTracing(Context context) {
        mDisplayManager = context.getSystemService(DisplayManager.class);
        mDataSource = new VideoFrameDataSource(this);
    }

    /** Called from {@link VideoFrameDataSource.Instance#onStart}. */
    void onStart(VideoFrameDataSource.Config config) {
        Log.d(TAG, "onStart: scale=" + config.scale);

        // Video frame tracing captures actual on-screen content (encoded display video), which is
        // far more sensitive than typical trace data. We allow userdebug devices to capture this
        // but user builds need to explicitly allow a debug system property to use it.
        final boolean isAllowed = Build.isDebuggable()
                || SystemProperties.getBoolean("debug.tracing_video_allowed", false);
        if (!isAllowed) {
            Log.w(TAG, "Video tracing consent not granted. Aborting start.");
            return;
        }

        mConfig = config;
        mWorkerThread = new HandlerThread("VideoFrameTracing");
        mWorkerThread.start();
        mHandler = new Handler(mWorkerThread.getLooper());
        mHandler.post(() -> {
            mCapturing = true;
            mDisplayManager.registerDisplayListener(mDisplayListener, mHandler);
            for (Display display : mDisplayManager.getDisplays()) {
                startSessionForDisplay(display.getDisplayId());
            }
        });
    }

    /** Called from {@link VideoFrameDataSource.Instance#onStop}. */
    void onStop() {
        Log.d(TAG, "onStop");
        // Flip capturing off synchronously so the DisplayListener stops
        // posting new work before we tear the handler down.
        mCapturing = false;
        if (mHandler != null) {
            mHandler.post(() -> {
                mDisplayManager.unregisterDisplayListener(mDisplayListener);
                for (int i = 0; i < mSessions.size(); i++) {
                    mSessions.valueAt(i).release();
                }
                mSessions.clear();
            });
        }
        if (mWorkerThread != null) {
            mWorkerThread.quitSafely();
            mWorkerThread = null;
            mHandler = null;
        }
    }

    private void startSessionForDisplay(int displayId) {
        Display display = mDisplayManager.getDisplay(displayId);
        if (display == null) {
            return;
        }
        // Only capture physical displays (internal + external).
        int type = display.getType();
        if (type != Display.TYPE_INTERNAL && type != Display.TYPE_EXTERNAL) {
            return;
        }
        if (mSessions.get(displayId) != null) {
            return; // already capturing
        }

        // Hardware video: the display mirror feeds an AVC/HEVC encoder. Every Android
        // device ships an AVC encoder (CDD), so this is available in practice.
        if (!VideoEncodeSession.isSupported(mConfig)) {
            Log.w(TAG, "No hardware video encoder available; not capturing display " + displayId);
            emitVideoFrameError(displayId, VideoFrameError.NO_ENCODER);
            return;
        }
        VideoEncodeSession session = new VideoEncodeSession(
                displayId, display.getName(), mConfig, mDataSource, mHandler);
        session.start(mDisplayManager);
        mSessions.put(displayId, session);
    }

    private void stopSessionForDisplay(int displayId) {
        VideoEncodeSession session = mSessions.get(displayId);
        if (session != null) {
            // Called from onDisplayRemoved -> the source display went away
            // mid-session, which surfaces as DISPLAY_GONE in the trace.
            session.releaseOnDisplayGone();
            mSessions.remove(displayId);
        }
    }

    /**
     * Standalone VideoFrameError emit for failures that happen before a
     * session is created (e.g. NO_ENCODER from the isSupported() check).
     */
    private void emitVideoFrameError(int displayId, int reason) {
        final long nowNanos = SystemClock.elapsedRealtimeNanos();
        mDataSource.trace(ctx -> {
            ProtoOutputStream os = ctx.newTracePacket();
            os.write(TracePacket.TIMESTAMP, nowNanos);
            os.write(TracePacket.TIMESTAMP_CLOCK_ID, VideoEncodeSession.CLOCK_BOOTTIME);
            final long t = os.start(FrameworksBaseTracePacket.VIDEO_FRAME_ERROR);
            os.write(VideoFrameError.DISPLAY_ID, displayId);
            os.write(VideoFrameError.REASON, reason);
            os.end(t);
        });
    }
}
