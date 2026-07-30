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

import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.hardware.display.VirtualDisplayConfig;
import android.internal.perfetto.protos.TracePacketOuterClass.TracePacket;
import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaCodecList;
import android.media.MediaFormat;
import android.os.Handler;
import android.os.SystemClock;
import android.util.Log;
import android.util.proto.ProtoOutputStream;
import android.view.Display;
import android.view.DisplayInfo;
import android.view.Surface;

import com.android.internal.FrameworksBaseTracePacketOuterClass.FrameworksBaseTracePacket;
import com.android.internal.FrameworksBaseTracePacketOuterClass.VideoFrame;
import com.android.internal.FrameworksBaseTracePacketOuterClass.VideoFrameError;

import java.nio.ByteBuffer;
import java.util.Locale;

/**
 * Capture backend that encodes one physical display into an H.264/HEVC elementary
 * stream using the hardware video encoder and writes each access unit to a
 * top-level {@code TracePacket.video_frame}.
 *
 * <p>The virtual display renders directly into the encoder's input surface
 * ({@link MediaCodec#createInputSurface()}), so the composited GPU buffer is encoded
 * in place. No readback, CPU copy, or software codec is involved. Because the mirror
 * only produces a buffer when the display recomposites, and repeat-frame is disabled,
 * the encoder is idle when the screen is static.
 *
 * <p>Per-stream output is capped at {@link VideoFrameDataSource.Config#maxStreamSizeBytes}.
 * Hitting this limit or any other failure (codec crash, display removed, setup failure)
 * writes a {@code TracePacket.video_frame_error} and tears the session down.
 */
class VideoEncodeSession {
    private static final String TAG = "DisplayVideoEncode";

    // Video format and configuration constants
    // Minimum width or height dimension required by standard hardware encoders.
    private static final int MIN_VIDEO_DIMENSION = 2;
    // Minimum target encoding bitrate to guarantee basic video quality when dynamically calculated.
    private static final int DEFAULT_MIN_BITRATE_BPS = 64_000;
    // Absolute minimum bitrate allowed if the user explicitly requests one,
    // to prevent encoder crashes.
    private static final int ABSOLUTE_MIN_BITRATE_BPS = 10_000;
    // Bitrate calculation factor: target is ~2 bits per pixel per second.
    private static final int BITS_PER_PIXEL_FACTOR = 2;
    // Default budget frame rate required by encoders for rate-control budgeting.
    private static final int DEFAULT_FRAME_RATE_FPS = 30;
    // Nominal resolution width used to probe for hardware encoder capabilities.
    private static final int DEFAULT_PROBE_WIDTH = 640;
    // Nominal resolution height used to probe for hardware encoder capabilities.
    private static final int DEFAULT_PROBE_HEIGHT = 360;
    // Standard target bitrate used for capability checks.
    private static final int DEFAULT_PROBE_BITRATE_BPS = 1_000_000;
    // Screen density of the mirroring virtual display (density is ignored during encoding).
    private static final int DEFAULT_VIRTUAL_DISPLAY_DPI = 1;
    // Prefix for the system-registered virtual display name.
    private static final String VIRTUAL_DISPLAY_NAME_PREFIX = "VideoEncode-";
    // MediaFormat key representing Codec Specific Data 0 (SPS for H.264, VPS/SPS/PPS for HEVC).
    private static final String KEY_CSD_0 = "csd-0";
    // MediaFormat key representing Codec Specific Data 1 (PPS for H.264).
    private static final String KEY_CSD_1 = "csd-1";

    // VideoFrame.Codec
    static final int CODEC_H264 = VideoFrame.CODEC_H264;
    static final int CODEC_HEVC = VideoFrame.CODEC_HEVC;

    // BUILTIN_CLOCK_BOOTTIME
    static final int CLOCK_BOOTTIME = 6;

    private final int mDisplayId;
    private final String mDisplayName;
    private final VideoFrameDataSource mDataSource;
    private final VideoFrameDataSource.Config mConfig;
    private final Handler mHandler;
    private final String mMime;
    private final int mCodecId;

    private MediaCodec mEncoder;
    private Surface mInputSurface;
    private VirtualDisplay mVirtualDisplay;
    private volatile boolean mRunning;
    private byte[] mLastConfig;
    private long mFrameNumber;
    // Cumulative payload bytes successfully written for this stream
    // (codec_config + au_data). Drives the SIZE_CAP_HIT cap check.
    private long mEmittedBytes;
    // True once the stream has been torn down (size cap, codec error,
    // display gone, ...). Suppresses subsequent emits / duplicate errors.
    private boolean mTornDown;

    VideoEncodeSession(int displayId, String displayName,
            VideoFrameDataSource.Config config, VideoFrameDataSource dataSource, Handler handler) {
        mDisplayId = displayId;
        mDisplayName = displayName;
        mConfig = config;
        mDataSource = dataSource;
        mHandler = handler;
        mMime = mimeForFormat(config.format);
        mCodecId = config.format == VideoFrameDataSource.Config.FORMAT_HEVC
                ? CODEC_HEVC : CODEC_H264;
    }

    private static String mimeForFormat(int format) {
        return format == VideoFrameDataSource.Config.FORMAT_HEVC
                ? MediaFormat.MIMETYPE_VIDEO_HEVC
                : MediaFormat.MIMETYPE_VIDEO_AVC;
    }

    /** Whether an encoder for the requested format exists on this device. */
    static boolean isSupported(VideoFrameDataSource.Config config) {
        // A nominal format is enough to ask the platform for an encoder.
        MediaFormat probe = MediaFormat.createVideoFormat(mimeForFormat(config.format),
                DEFAULT_PROBE_WIDTH, DEFAULT_PROBE_HEIGHT);
        probe.setInteger(
                MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface);
        probe.setInteger(MediaFormat.KEY_BIT_RATE, DEFAULT_PROBE_BITRATE_BPS);
        probe.setInteger(MediaFormat.KEY_FRAME_RATE, DEFAULT_FRAME_RATE_FPS);
        probe.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, config.keyFrameIntervalSecs);
        return new MediaCodecList(MediaCodecList.REGULAR_CODECS).findEncoderForFormat(probe)
                != null;
    }

    public void start(DisplayManager displayManager) {
        Display display = displayManager.getDisplay(mDisplayId);
        if (display == null) {
            Log.w(TAG, "Display " + mDisplayId + " not found");
            failStream(VideoFrameError.DISPLAY_NOT_FOUND);
            return;
        }
        DisplayInfo info = new DisplayInfo();
        display.getDisplayInfo(info);
        int width = Math.max(MIN_VIDEO_DIMENSION, (int) (info.logicalWidth * mConfig.scale)) & ~1;
        int height = Math.max(MIN_VIDEO_DIMENSION, (int) (info.logicalHeight * mConfig.scale)) & ~1;
        // VBR with a downscaled input keeps the stream small; ~2 bits/pixel/s budget.
        int bitRate =
                mConfig.bitrateBps > 0
                        ? Math.max(ABSOLUTE_MIN_BITRATE_BPS, mConfig.bitrateBps)
                        : Math.max(DEFAULT_MIN_BITRATE_BPS, width * height * BITS_PER_PIXEL_FACTOR);

        try {
            MediaFormat format = MediaFormat.createVideoFormat(mMime, width, height);
            format.setInteger(MediaFormat.KEY_COLOR_FORMAT,
                    MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface);
            format.setInteger(MediaFormat.KEY_BIT_RATE, bitRate);
            format.setInteger(MediaFormat.KEY_BITRATE_MODE,
                    MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_VBR);
            // KEY_FRAME_RATE is required by some encoders for bitrate budgeting;
            // it is not an input-rate cap. Actual cadence is event-driven by
            // SurfaceFlinger recomposite.
            format.setInteger(MediaFormat.KEY_FRAME_RATE, DEFAULT_FRAME_RATE_FPS);
            // Sparse keyframes: the UI seeks to the prior keyframe and decodes forward.
            format.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, mConfig.keyFrameIntervalSecs);
            // No synthetic repeats: a mirror emits only on change, so the encoder stays idle
            // when the screen is idle (zero overhead).

            mEncoder = MediaCodec.createEncoderByType(mMime);
            mEncoder.setCallback(mCallback, mHandler);
            mEncoder.configure(format, null /* surface */, null /* crypto */,
                    MediaCodec.CONFIGURE_FLAG_ENCODE);
            mInputSurface = mEncoder.createInputSurface();
            mEncoder.start();
        } catch (Exception e) {
            Log.e(TAG, "Failed to start encoder for display " + mDisplayId, e);
            releaseEncoder();
            failStream(VideoFrameError.ENCODER_SETUP_FAILED);
            return;
        }

        VirtualDisplayConfig vdc =
                new VirtualDisplayConfig
                        .Builder(VIRTUAL_DISPLAY_NAME_PREFIX + mDisplayId, width, height,
                                DEFAULT_VIRTUAL_DISPLAY_DPI)
                        .setMirroringDisplayConfig(
                                new VirtualDisplayConfig.MirroringDisplayConfig.Builder()
                                        .setDisplayIdToMirror(mDisplayId)
                                        .build())
                        .setSurface(mInputSurface)
                        .setFlags(DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR)
                        .build();
        mVirtualDisplay = displayManager.createVirtualDisplay(vdc);
        if (mVirtualDisplay == null) {
            Log.e(TAG, "Failed to create virtual display for " + mDisplayId);
            releaseEncoder();
            failStream(VideoFrameError.VIRTUAL_DISPLAY_FAILED);
            return;
        }

        mRunning = true;
        mFrameNumber = 0;
        Log.d(TAG, "Started " + mMime + " encode for display " + mDisplayId + " ("
                + mDisplayName + ") at " + width + "x" + height + " @" + bitRate + "bps");
    }

    private final MediaCodec.Callback mCallback = new MediaCodec.Callback() {
        @Override
        public void onInputBufferAvailable(MediaCodec codec, int index) {
            // Surface input: the encoder pulls frames from the input Surface itself.
        }

        @Override
        public void onOutputBufferAvailable(
                MediaCodec codec, int index, MediaCodec.BufferInfo info) {
            if (!mRunning) {
                try {
                    codec.releaseOutputBuffer(index, false);
                } catch (Exception ignored) {
                }
                return;
            }
            try {
                ByteBuffer buf = codec.getOutputBuffer(index);
                if (buf != null && info.size > 0) {
                    buf.position(info.offset);
                    buf.limit(info.offset + info.size);
                    byte[] data = new byte[info.size];
                    buf.get(data);
                    if ((info.flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0) {
                        mLastConfig = data;
                    } else {
                        boolean key = (info.flags & MediaCodec.BUFFER_FLAG_KEY_FRAME) != 0;
                        if (key && mLastConfig != null) {
                            emitCodecConfig(mLastConfig);
                        }
                        emitAccessUnit(data, key, info.presentationTimeUs);
                    }
                }
            } catch (Exception e) {
                // Per-AU drain catch-and-continue. If the codec is truly
                // broken, onError fires right after and surfaces CODEC_ERROR.
                Log.w(TAG, "Drain error", e);
            } finally {
                try {
                    codec.releaseOutputBuffer(index, false);
                } catch (Exception ignored) {
                }
            }
        }

        @Override
        public void onError(MediaCodec codec, MediaCodec.CodecException e) {
            Log.e(TAG, "Encoder error for display " + mDisplayId, e);
            tearDown(VideoFrameError.CODEC_ERROR);
        }

        @Override
        public void onOutputFormatChanged(MediaCodec codec, MediaFormat format) {
            // Some hardware encoders deliver the essential sequence/picture parameters
            // (SPS/PPS Codec Specific Data - CSD) inside this format callback instead
            // of as standard CODEC_CONFIG output buffers.
            // For H.264: "csd-0" carries SPS, "csd-1" carries PPS.
            // For HEVC: "csd-0" typically concatenates VPS, SPS, and PPS.
            ByteBuffer csd0 = format.containsKey(KEY_CSD_0)
                    ? format.getByteBuffer(KEY_CSD_0) : null;
            ByteBuffer csd1 = format.containsKey(KEY_CSD_1)
                    ? format.getByteBuffer(KEY_CSD_1) : null;
            if (csd0 == null) {
                return;
            }
            // Concatenate SPS ("csd-0") and PPS ("csd-1") NAL units into a single
            // Annex-B config block so the web decoder can parse and initialize.
            int len = csd0.remaining() + (csd1 != null ? csd1.remaining() : 0);
            byte[] cfg = new byte[len];
            int off = csd0.remaining();
            csd0.get(cfg, 0, off);
            if (csd1 != null) {
                csd1.get(cfg, off, csd1.remaining());
            }
            mLastConfig = cfg;
        }
    };

    public void release() {
        mRunning = false;
        if (mVirtualDisplay != null) {
            mVirtualDisplay.release();
            mVirtualDisplay = null;
        }
        releaseEncoder();
        Log.d(TAG, "Released encode for display " + mDisplayId
                + " (emittedBytes=" + mEmittedBytes + ")");
    }

    /**
     * Called by the display listener when the source physical display goes
     * away mid-session. Emits {@code DISPLAY_GONE} (unless the stream has
     * already torn down for another reason) and releases.
     */
    void releaseOnDisplayGone() {
        if (!mTornDown) {
            failStream(VideoFrameError.DISPLAY_GONE);
        }
        release();
    }

    private void releaseEncoder() {
        if (mEncoder != null) {
            try {
                mEncoder.stop();
                mEncoder.release();
            } catch (Exception ignored) {
            }
            mEncoder = null;
        }
        if (mInputSurface != null) {
            mInputSurface.release();
            mInputSurface = null;
        }
    }

    private void emitCodecConfig(byte[] config) {
        if (mTornDown) {
            return;
        }
        if (!chargeBudget(config.length)) {
            return;
        }
        final long nowNanos = SystemClock.elapsedRealtimeNanos();
        final String codecString = codecStringFromAnnexB(config, mCodecId);
        mDataSource.trace(ctx -> {
            ProtoOutputStream os = ctx.newTracePacket();
            os.write(TracePacket.TIMESTAMP, nowNanos);
            os.write(TracePacket.TIMESTAMP_CLOCK_ID, CLOCK_BOOTTIME);
            // Top-level TracePacket.video_frame (field 1000); display_id is used for track
            // grouping.
            final long vfToken = os.start(FrameworksBaseTracePacket.VIDEO_FRAME);
            os.write(VideoFrame.DISPLAY_ID, mDisplayId);
            os.write(VideoFrame.DISPLAY_NAME, mDisplayName);
            if (codecString != null) {
                os.write(VideoFrame.CODEC_STRING, codecString);
            }
            os.write(VideoFrame.CODEC, mCodecId);
            os.write(VideoFrame.CODEC_CONFIG, config);
            os.end(vfToken);
        });
    }

    private void emitAccessUnit(byte[] au, boolean keyFrame, long ptsUs) {
        if (mTornDown) {
            return;
        }
        if (!chargeBudget(au.length)) {
            return;
        }
        final long nowNanos = SystemClock.elapsedRealtimeNanos();
        final long frameNumber = mFrameNumber++;
        mDataSource.trace(ctx -> {
            ProtoOutputStream os = ctx.newTracePacket();
            os.write(TracePacket.TIMESTAMP, nowNanos);
            os.write(TracePacket.TIMESTAMP_CLOCK_ID, CLOCK_BOOTTIME);
            final long vfToken = os.start(FrameworksBaseTracePacket.VIDEO_FRAME);
            os.write(VideoFrame.DISPLAY_ID, mDisplayId);
            os.write(VideoFrame.FRAME_NUMBER, frameNumber);
            os.write(VideoFrame.CODEC, mCodecId);
            os.write(VideoFrame.AU_DATA, au);
            os.write(VideoFrame.IS_KEY_FRAME, keyFrame);
            os.write(VideoFrame.PTS_US, ptsUs);
            os.end(vfToken);
        });
    }

    /**
     * Charges {@code incoming} bytes against the per-stream cap. Returns
     * false (and tears the stream down with {@code SIZE_CAP_HIT}) if the
     * next emit would overshoot.
     */
    private boolean chargeBudget(int incoming) {
        if (mEmittedBytes + incoming <= mConfig.maxStreamSizeBytes) {
            mEmittedBytes += incoming;
            return true;
        }
        Log.w(TAG, "Display " + mDisplayId + " hit " + mConfig.maxStreamSizeBytes
                + "-byte cap; tearing down stream.");
        tearDown(VideoFrameError.SIZE_CAP_HIT);
        return false;
    }

    /** Emit a VideoFrameError + stop encoding. Idempotent. */
    private void tearDown(int reason) {
        if (mTornDown) {
            return;
        }
        failStream(reason);
        mRunning = false;
        mHandler.post(this::release);
    }

    /**
     * Emits one VideoFrameError packet for this stream. Used by both
     * mid-session tear-downs and pre-start failures (where there is no
     * encoder to release). Idempotent.
     */
    private void failStream(int reason) {
        if (mTornDown) {
            return;
        }
        mTornDown = true;
        final long nowNanos = SystemClock.elapsedRealtimeNanos();
        mDataSource.trace(ctx -> {
            ProtoOutputStream os = ctx.newTracePacket();
            os.write(TracePacket.TIMESTAMP, nowNanos);
            os.write(TracePacket.TIMESTAMP_CLOCK_ID, CLOCK_BOOTTIME);
            final long t = os.start(FrameworksBaseTracePacket.VIDEO_FRAME_ERROR);
            os.write(VideoFrameError.DISPLAY_ID, mDisplayId);
            os.write(VideoFrameError.REASON, reason);
            os.end(t);
        });
    }

    static String codecStringFromAnnexB(byte[] config, int codecId) {
        return codecId == CODEC_HEVC ? hevcCodecString(config) : avcCodecString(config);
    }

    private static String avcCodecString(byte[] buf) {
        for (int i = 0; i + 4 < buf.length; i++) {
            int p = nalStartCode(buf, i);
            if (p < 0 || p + 3 >= buf.length) continue;
            if ((buf[p] & 0x1f) != 7) continue; // not SPS
            return String.format(Locale.ROOT, "avc1.%02x%02x%02x",
                    buf[p + 1] & 0xff, buf[p + 2] & 0xff, buf[p + 3] & 0xff);
        }
        return null;
    }

    private static String hevcCodecString(byte[] buf) {
        for (int i = 0; i + 4 < buf.length; i++) {
            int p = nalStartCode(buf, i);
            if (p < 0) continue;
            if (((buf[p] >> 1) & 0x3f) != 33) continue; // not SPS
            int q = p + 3;
            if (q + 12 > buf.length) return null;
            int profileSpace = (buf[q] >> 6) & 0x3;
            int tierFlag = (buf[q] >> 5) & 0x1;
            int profileIdc = buf[q] & 0x1f;
            long compat = (((long) (buf[q + 1] & 0xff) << 24)
                    | ((long) (buf[q + 2] & 0xff) << 16)
                    | ((long) (buf[q + 3] & 0xff) << 8)
                    | (long) (buf[q + 4] & 0xff));
            long rev = 0;
            for (int k = 0; k < 32; k++) {
                rev = (rev << 1) | (compat & 1);
                compat >>>= 1;
            }
            int levelIdc = buf[q + 11] & 0xff;
            StringBuilder sb = new StringBuilder("hev1.");
            if (profileSpace > 0) {
                sb.append("ABC".charAt(profileSpace - 1));
            }
            sb.append(profileIdc);
            sb.append('.').append(Long.toHexString(rev));
            sb.append('.').append(tierFlag == 0 ? 'L' : 'H').append(levelIdc);
            int last = -1;
            String[] cons = new String[6];
            for (int k = 0; k < 6; k++) {
                int b = buf[q + 5 + k] & 0xff;
                cons[k] = String.format(Locale.ROOT, "%02X", b);
                if (b != 0) last = k;
            }
            for (int k = 0; k <= last; k++) {
                sb.append('.').append(cons[k]);
            }
            return sb.toString();
        }
        return null;
    }

    private static int nalStartCode(byte[] buf, int i) {
        if (buf[i] == 0 && buf[i + 1] == 0
                && buf[i + 2] == 0 && i + 3 < buf.length && buf[i + 3] == 1) {
            return i + 4;
        }
        if (buf[i] == 0 && buf[i + 1] == 0 && buf[i + 2] == 1) {
            return i + 3;
        }
        return -1;
    }
}
