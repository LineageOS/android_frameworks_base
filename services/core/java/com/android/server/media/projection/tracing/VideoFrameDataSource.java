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

import static android.tracing.perfetto.DataSourceParams.PERFETTO_DS_BUFFER_EXHAUSTED_POLICY_STALL_AND_DROP;

import android.annotation.NonNull;
import android.internal.perfetto.protos.DataSourceConfigOuterClass.DataSourceConfig;
import android.internal.perfetto.protos.DisplayVideoConfigOuterClass.DisplayVideoConfig;
import android.tracing.perfetto.CreateTlsStateArgs;
import android.tracing.perfetto.DataSource;
import android.tracing.perfetto.DataSourceInstance;
import android.tracing.perfetto.DataSourceParams;
import android.tracing.perfetto.InitArguments;
import android.tracing.perfetto.Producer;
import android.tracing.perfetto.StartCallbackArguments;
import android.tracing.perfetto.StopCallbackArguments;
import android.util.Log;
import android.util.proto.ProtoInputStream;

import java.io.IOException;
import java.lang.ref.WeakReference;

/**
 * Perfetto data source for video-frame capture of device displays.
 *
 * <p>Reads {@code DisplayVideoConfig} from the trace config to determine capture
 * parameters (fps cap, scale, format). Registration is the only cost when tracing is off.
 */
public final class VideoFrameDataSource
        extends DataSource<VideoFrameDataSource.Instance, Void, Void> {
    private static final String TAG = "VideoFrameDataSource";
    public static final String DATA_SOURCE_NAME = "android.display.video";

    static final float DEFAULT_SCALE = 0.5f;
    static final int DEFAULT_KEY_FRAME_INTERVAL_SECS = 2;
    static final long DEFAULT_MAX_STREAM_SIZE_BYTES = 256L * 1024 * 1024; // 256 MB per stream

    /** Parsed capture configuration. */
    public static class Config {
        public final float scale;
        public static final int FORMAT_UNSPECIFIED = DisplayVideoConfig.FORMAT_UNSPECIFIED;
        public static final int FORMAT_H264 = DisplayVideoConfig.FORMAT_H264;
        public static final int FORMAT_HEVC = DisplayVideoConfig.FORMAT_HEVC;

        /** Hardware-video codec ({@code FORMAT_H264} / {@code FORMAT_HEVC}). */
        public final int format;
        public final int keyFrameIntervalSecs;
        public final long maxStreamSizeBytes;
        public final int bitrateBps;

        Config(float scale, int format, int keyFrameIntervalSecs, long maxStreamSizeBytes,
                int bitrateBps) {
            this.scale = scale > 0f ? scale : DEFAULT_SCALE;
            // Default to H.264: a single mirror -> encoder surface with inter-frame
            // compression and no per-frame GPU->CPU readback, so cost tracks on-screen
            // change and is ~0 while idle.
            this.format = (format == FORMAT_UNSPECIFIED)
                    ? FORMAT_H264 : format;
            this.keyFrameIntervalSecs = keyFrameIntervalSecs > 0
                    ? keyFrameIntervalSecs : DEFAULT_KEY_FRAME_INTERVAL_SECS;
            this.maxStreamSizeBytes = maxStreamSizeBytes > 0
                    ? maxStreamSizeBytes : DEFAULT_MAX_STREAM_SIZE_BYTES;
            this.bitrateBps = bitrateBps;
        }
    }

    /** Per-instance state for the data source. */
    public static class Instance extends DataSourceInstance {
        final Config mConfig;
        private final WeakReference<VideoFrameTracing> mTracing;

        Instance(DataSource<?, ?, ?> dataSource, int instanceIndex, Config config,
                WeakReference<VideoFrameTracing> tracing) {
            super(dataSource, instanceIndex);
            mConfig = config;
            mTracing = tracing;
        }

        @Override
        protected void onStart(StartCallbackArguments args) {
            super.onStart(args);
            VideoFrameTracing tracing = mTracing.get();
            if (tracing != null) {
                tracing.onStart(mConfig);
            }
        }

        @Override
        protected void onStop(StopCallbackArguments args) {
            super.onStop(args);
            VideoFrameTracing tracing = mTracing.get();
            if (tracing != null) {
                tracing.onStop();
            }
        }
    }

    @NonNull
    private final WeakReference<VideoFrameTracing> mTracing;

    VideoFrameDataSource(VideoFrameTracing tracing) {
        super(DATA_SOURCE_NAME);
        mTracing = new WeakReference<>(tracing);
        Producer.init(InitArguments.DEFAULTS);
        DataSourceParams params = new DataSourceParams.Builder()
                .setBufferExhaustedPolicy(PERFETTO_DS_BUFFER_EXHAUSTED_POLICY_STALL_AND_DROP)
                .build();
        register(params);
        Log.i(TAG, "Registered data source: " + DATA_SOURCE_NAME);
    }

    @Override
    public Instance createInstance(ProtoInputStream configStream, int instanceIndex) {
        Config config = parseConfig(configStream);
        return new Instance(this, instanceIndex, config, mTracing);
    }

    @Override
    public Void createTlsState(CreateTlsStateArgs<Instance> args) {
        return null;
    }

    private Config parseConfig(ProtoInputStream stream) {
        float scale = DEFAULT_SCALE;
        int format = 0;
        int keyFrameIntervalSecs = DEFAULT_KEY_FRAME_INTERVAL_SECS;
        long maxStreamSizeBytes = DEFAULT_MAX_STREAM_SIZE_BYTES;
        int bitrateBps = 0;
        try {
            while (stream.nextField() != ProtoInputStream.NO_MORE_FIELDS) {
                if (stream.getFieldNumber() != (int) DataSourceConfig.DISPLAY_VIDEO_CONFIG) {
                    continue;
                }
                final long token = stream.start(DataSourceConfig.DISPLAY_VIDEO_CONFIG);
                while (stream.nextField() != ProtoInputStream.NO_MORE_FIELDS) {
                    switch (stream.getFieldNumber()) {
                        case (int) DisplayVideoConfig.SCALE -> scale =
                                stream.readFloat(DisplayVideoConfig.SCALE);
                        case (int) DisplayVideoConfig.FORMAT -> format =
                                stream.readInt(DisplayVideoConfig.FORMAT);
                        case (int) DisplayVideoConfig.KEY_FRAME_INTERVAL_SECS ->
                                keyFrameIntervalSecs =
                                        stream.readInt(DisplayVideoConfig.KEY_FRAME_INTERVAL_SECS);
                        case (int) DisplayVideoConfig.MAX_STREAM_SIZE_BYTES ->
                                maxStreamSizeBytes =
                                        stream.readLong(DisplayVideoConfig.MAX_STREAM_SIZE_BYTES);
                        case (int) DisplayVideoConfig.BITRATE_BPS ->
                                bitrateBps =
                                        stream.readInt(DisplayVideoConfig.BITRATE_BPS);
                        default -> { }
                    }
                }
                stream.end(token);
            }
        } catch (IOException e) {
            Log.w(TAG, "Failed to parse config, using defaults", e);
        }
        Log.d(TAG, "Config: scale=" + scale + " format=" + format
                + " keyFrameIntervalSecs=" + keyFrameIntervalSecs
                + " maxStreamSizeBytes=" + maxStreamSizeBytes
                + " bitrateBps=" + bitrateBps);
        return new Config(scale, format, keyFrameIntervalSecs, maxStreamSizeBytes, bitrateBps);
    }
}
