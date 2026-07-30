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

import static androidx.test.platform.app.InstrumentationRegistry.getInstrumentation;

import static com.google.common.truth.Truth.assertThat;

import static org.junit.Assume.assumeTrue;

import android.app.UiAutomation;
import android.media.MediaCodecInfo;
import android.media.MediaCodecList;
import android.media.MediaFormat;
import android.os.ParcelFileDescriptor;
import android.os.PowerManager;
import android.os.SystemClock;

import androidx.test.filters.LargeTest;
import androidx.test.runner.AndroidJUnit4;

import com.android.internal.FrameworksBaseTracePacketLite;
import com.android.internal.FrameworksBaseTracePacketLite.FrameworksBaseTracePacket;
import com.android.internal.FrameworksBaseTracePacketLite.VideoFrame;
import com.android.internal.FrameworksBaseTracePacketLite.VideoFrameError;
import com.android.server.media.projection.tracing.VideoFrameDataSource.Config;

import com.google.protobuf.ExtensionRegistryLite;

import org.junit.Test;
import org.junit.runner.RunWith;

import perfetto.protos.DataSourceConfigOuterClass.DataSourceConfig;
import perfetto.protos.DisplayVideoConfigOuterClass.DisplayVideoConfig;
import perfetto.protos.TraceConfigOuterClass.TraceConfig;
import perfetto.protos.TraceOuterClass.Trace;
import perfetto.protos.TracePacketOuterClass.TracePacket;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * Tests for {@link VideoFrameDataSource}: the DisplayVideoConfig parameter surface (unit) and a
 * full end-to-end capture (start a real Perfetto session, retrieve the trace, verify the emitted
 * {@code VideoFrame} packets -- codec_config codec_string + a key frame -- for both AVC and HEVC,
 * and the {@code VideoFrameError} emitted when the per-stream byte budget is exceeded).
 */
@RunWith(AndroidJUnit4.class)
@LargeTest
public class VideoFrameDataSourceTest {
    private static final String DS_NAME = "android.display.video";

    private static final class Frame {
        int mCodec;
        boolean mIsConfig;
        boolean mIsKeyFrame;
        String mCodecString = "";
    }

    @Test
    public void config_allSetToValidValues_keepsThem() {
        Config c = new Config(0.5f, Config.FORMAT_HEVC, 4, 64L * 1024 * 1024, 1_000_000);
        assertThat(c.scale).isEqualTo(0.5f);
        assertThat(c.format).isEqualTo(Config.FORMAT_HEVC);
        assertThat(c.keyFrameIntervalSecs).isEqualTo(4);
        assertThat(c.maxStreamSizeBytes).isEqualTo(64L * 1024 * 1024);
        assertThat(c.bitrateBps).isEqualTo(1_000_000);
    }

    @Test
    public void config_allUnset_appliesEveryDefault() {
        Config c = new Config(0f, Config.FORMAT_UNSPECIFIED, 0, 0, 0);
        assertThat(c.scale).isEqualTo(VideoFrameDataSource.DEFAULT_SCALE);
        assertThat(c.format).isEqualTo(Config.FORMAT_H264);
        assertThat(c.keyFrameIntervalSecs)
                .isEqualTo(VideoFrameDataSource.DEFAULT_KEY_FRAME_INTERVAL_SECS);
        assertThat(c.maxStreamSizeBytes)
                .isEqualTo(VideoFrameDataSource.DEFAULT_MAX_STREAM_SIZE_BYTES);
        assertThat(c.bitrateBps).isEqualTo(0);
    }

    @Test
    public void scale_zeroOrNegative_fallsBackToDefault() {
        assertThat(new Config(0f, Config.FORMAT_UNSPECIFIED, 0, 0, 0).scale)
                .isEqualTo(VideoFrameDataSource.DEFAULT_SCALE);
        assertThat(new Config(-1f, Config.FORMAT_UNSPECIFIED, 0, 0, 0).scale)
                .isEqualTo(VideoFrameDataSource.DEFAULT_SCALE);
    }

    @Test
    public void scale_positive_isKept() {
        assertThat(new Config(1.0f, Config.FORMAT_UNSPECIFIED, 0, 0, 0).scale).isEqualTo(1.0f);
        assertThat(new Config(0.1f, Config.FORMAT_UNSPECIFIED, 0, 0, 0).scale).isEqualTo(0.1f);
    }

    @Test
    public void format_unspecified_defaultsToH264() {
        assertThat(new Config(0f, Config.FORMAT_UNSPECIFIED, 0, 0, 0).format)
                .isEqualTo(Config.FORMAT_H264);
    }

    @Test
    public void format_explicitH264AndHevc_areKept() {
        assertThat(new Config(0f, Config.FORMAT_H264, 0, 0, 0).format)
                .isEqualTo(Config.FORMAT_H264);
        assertThat(new Config(0f, Config.FORMAT_HEVC, 0, 0, 0).format)
                .isEqualTo(Config.FORMAT_HEVC);
    }

    @Test
    public void keyFrameInterval_zeroOrNegative_fallsBackToDefault() {
        assertThat(new Config(0f, Config.FORMAT_UNSPECIFIED, 0, 0, 0).keyFrameIntervalSecs)
                .isEqualTo(VideoFrameDataSource.DEFAULT_KEY_FRAME_INTERVAL_SECS);
        assertThat(new Config(0f, Config.FORMAT_UNSPECIFIED, -5, 0, 0).keyFrameIntervalSecs)
                .isEqualTo(VideoFrameDataSource.DEFAULT_KEY_FRAME_INTERVAL_SECS);
    }

    @Test
    public void keyFrameInterval_positive_isKept() {
        assertThat(new Config(0f, Config.FORMAT_UNSPECIFIED, 10, 0, 0).keyFrameIntervalSecs)
                .isEqualTo(10);
    }

    @Test
    public void maxStreamSize_zeroOrNegative_fallsBackToDefault() {
        assertThat(new Config(0f, Config.FORMAT_UNSPECIFIED, 0, 0, 0).maxStreamSizeBytes)
                .isEqualTo(VideoFrameDataSource.DEFAULT_MAX_STREAM_SIZE_BYTES);
        assertThat(new Config(0f, Config.FORMAT_UNSPECIFIED, 0, -1, 0).maxStreamSizeBytes)
                .isEqualTo(VideoFrameDataSource.DEFAULT_MAX_STREAM_SIZE_BYTES);
    }

    @Test
    public void maxStreamSize_positive_isKept() {
        assertThat(new Config(0f, Config.FORMAT_UNSPECIFIED, 0, 123_456L, 0).maxStreamSizeBytes)
                .isEqualTo(123_456L);
    }

    @Test
    public void bitrate_zeroOrNegative_isKept() {
        assertThat(new Config(0f, Config.FORMAT_UNSPECIFIED, 0, 0, 0).bitrateBps)
                .isEqualTo(0);
        assertThat(new Config(0f, Config.FORMAT_UNSPECIFIED, 0, 0, -100).bitrateBps)
                .isEqualTo(-100);
    }

    @Test
    public void bitrate_positive_isKept() {
        assertThat(new Config(0f, Config.FORMAT_UNSPECIFIED, 0, 0, 123_456).bitrateBps)
                .isEqualTo(123_456);
    }

    @Test
    public void e2e_avc_capturesConfigAndKeyFrame() throws Exception {
        assertStreamValid(captureStream(Config.FORMAT_H264), VideoFrame.Codec.CODEC_H264_VALUE);
    }

    @Test
    public void e2e_hevc_capturesConfigAndKeyFrame() throws Exception {
        assumeTrue("device has no HEVC encoder", hasEncoder(MediaFormat.MIMETYPE_VIDEO_HEVC));
        assertStreamValid(captureStream(Config.FORMAT_HEVC), VideoFrame.Codec.CODEC_HEVC_VALUE);
    }

    @Test
    public void e2e_sizeCapHit_emitsSizeCapError() throws Exception {
        // A 1 KB per-stream cap is far below the first key frame (several KB), so the encode
        // session trips its byte budget on the first access unit and tears the stream down with a
        // VideoFrameError(SIZE_CAP_HIT). Assert the error is present rather than that frames are
        // absent: the codec_config frame can be emitted before the au that trips the cap.
        byte[] config = buildTraceConfig(Config.FORMAT_H264, /* maxStreamSizeBytes= */ 1024);
        assertThat(errorReasons(captureTrace(config)))
                .contains(VideoFrameError.Reason.SIZE_CAP_HIT);
    }

    private static void assertStreamValid(List<Frame> frames, int expectedCodec) {
        assertThat(frames).isNotEmpty();
        Frame config = frames.stream().filter(f -> f.mIsConfig).findFirst().orElse(null);
        assertThat(config).isNotNull();
        assertThat(config.mCodec).isEqualTo(expectedCodec);
        assertThat(config.mCodecString).isNotEmpty();
        assertThat(frames.stream().anyMatch(f -> f.mIsKeyFrame)).isTrue();
        assertThat(frames.stream().allMatch(f -> f.mIsConfig
                                            || f.mCodec == expectedCodec)).isTrue();
    }

    private static List<Frame> captureStream(int format) throws Exception {
        byte[] config = buildTraceConfig(format, /* maxStreamSizeBytes= */ 0);
        return parseVideoFrames(captureTrace(config));
    }

    /**
     * Starts a bounded Perfetto session with the given binary TraceConfig and returns the raw trace
     * bytes.
     *
     * <p>Runs the {@code perfetto} binary directly (no shell): the argument list has no quotes or
     * pipes, so {@link UiAutomation#executeShellCommandRw} tokenizes it cleanly. The binary
     * TraceConfig is written to perfetto's stdin ({@code -c -}) and the trace read from its stdout
     * ({@code -o -}) -- no on-device file (perfetto creates it root-owned 0600, unreadable by the
     * shell uid) and no base64.
     */
    private static byte[] captureTrace(byte[] config) throws Exception {
        UiAutomation ui = getInstrumentation().getUiAutomation();

        // Wake the display so the mirrored VirtualDisplay has live content to encode.
        PowerManager pm = getInstrumentation().getContext().getSystemService(PowerManager.class);
        pm.wakeUp(SystemClock.uptimeMillis(), PowerManager.WAKE_REASON_APPLICATION,
                "VideoFrameDataSourceTest");

        ParcelFileDescriptor[] fds = ui.executeShellCommandRw("perfetto -c - -o -");
        // index 0 = stdout, index 1 = stdin
        try (OutputStream stdin = new ParcelFileDescriptor.AutoCloseOutputStream(fds[1])) {
            stdin.write(config); // tiny; fits the pipe buffer, so close == EOF before we read
        }
        try (InputStream stdout = new ParcelFileDescriptor.AutoCloseInputStream(fds[0])) {
            return drain(stdout);
        }
    }

    private static byte[] buildTraceConfig(int format, long maxStreamSizeBytes) {
        DisplayVideoConfig.Builder videoConfig = DisplayVideoConfig.newBuilder()
                .setFormat(format == Config.FORMAT_H264
                        ? DisplayVideoConfig.Format.FORMAT_H264
                        : DisplayVideoConfig.Format.FORMAT_HEVC);
        if (maxStreamSizeBytes > 0) {
            videoConfig.setMaxStreamSizeBytes(maxStreamSizeBytes);
        }
        return TraceConfig.newBuilder()
                .addBuffers(TraceConfig.BufferConfig.newBuilder().setSizeKb(32768))
                .addDataSources(TraceConfig.DataSource.newBuilder()
                        .setConfig(DataSourceConfig.newBuilder()
                                .setName(DS_NAME)
                                .setDisplayVideoConfig(videoConfig)))
                .setDurationMs(3000)
                .build()
                .toByteArray();
    }

    private static Trace parseTrace(byte[] traceBytes) throws Exception {
        ExtensionRegistryLite registry = ExtensionRegistryLite.newInstance();
        FrameworksBaseTracePacketLite.registerAllExtensions(registry);
        return Trace.parseFrom(traceBytes, registry);
    }

    private static List<Frame> parseVideoFrames(byte[] traceBytes) throws Exception {
        List<Frame> frames = new ArrayList<>();
        for (TracePacket packet : parseTrace(traceBytes).getPacketList()) {
            if (packet.hasExtension(FrameworksBaseTracePacket.videoFrame)) {
                VideoFrame vf = packet.getExtension(FrameworksBaseTracePacket.videoFrame);
                Frame f = new Frame();
                f.mCodec = vf.getCodec().getNumber();
                f.mIsConfig = vf.hasCodecConfig();
                f.mIsKeyFrame = vf.getIsKeyFrame();
                f.mCodecString = vf.getCodecString();
                frames.add(f);
            }
        }
        return frames;
    }

    private static List<VideoFrameError.Reason> errorReasons(byte[] traceBytes) throws Exception {
        List<VideoFrameError.Reason> reasons = new ArrayList<>();
        for (TracePacket packet : parseTrace(traceBytes).getPacketList()) {
            if (packet.hasExtension(FrameworksBaseTracePacket.videoFrameError)) {
                reasons.add(
                        packet.getExtension(FrameworksBaseTracePacket.videoFrameError).getReason());
            }
        }
        return reasons;
    }

    private static boolean hasEncoder(String mime) {
        MediaFormat probe = MediaFormat.createVideoFormat(mime, 640, 360);
        probe.setInteger(MediaFormat.KEY_COLOR_FORMAT,
                MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface);
        probe.setInteger(MediaFormat.KEY_BIT_RATE, 1_000_000);
        probe.setInteger(MediaFormat.KEY_FRAME_RATE, 30);
        probe.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 2);
        return new MediaCodecList(MediaCodecList.REGULAR_CODECS).findEncoderForFormat(probe)
                != null;
    }

    private static byte[] drain(InputStream is) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = is.read(buf)) >= 0) {
            out.write(buf, 0, n);
        }
        is.close();
        return out.toByteArray();
    }
}
