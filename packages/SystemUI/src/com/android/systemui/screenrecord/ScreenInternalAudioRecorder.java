/*
 * Copyright (C) 2020 The Android Open Source Project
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

package com.android.systemui.screenrecord;

import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioPlaybackCaptureConfiguration;
import android.media.AudioRecord;
import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaFormat;
import android.media.MediaMuxer;
import android.media.MediaRecorder;
import android.media.projection.MediaProjection;
import android.util.MathUtils;
import android.util.Slog;

import java.io.IOException;
import java.nio.ByteBuffer;

/**
 * Recording internal audio
 */
public class ScreenInternalAudioRecorder {
    private static final long MICROSECONDS_IN_SECOND = 1000000L;
    private static String TAG = "ScreenAudioRecorder";
    private static final int TIMEOUT = 500;
    private static final float MIC_VOLUME_SCALE = 1.4f;
    private AudioRecord mAudioRecord;
    private AudioRecord mAudioRecordMic;
    private Config mConfig = new Config();
    private Thread mThread;
    private MediaProjection mMediaProjection;
    private long mTotalBytes;

    private boolean mInternal;
    private boolean mMic;
    private boolean mStarted;

    private MediaMuxer mMuxer;
    private MediaCodec mCodec;
    private int mTrackId = -1;

    private boolean mUseMicTrack;
    private MediaMuxer mMuxerMic;
    private MediaCodec mCodecMic;
    private int mTrackIdMic = -1;

    private final ScreenRecordAudioHelper mAudioHelper;

    public ScreenInternalAudioRecorder(
            String outFile,
            MediaProjection mp,
            boolean includeInternalInput,
            boolean includeMicInput,
            ScreenRecordAudioHelper audioHelper
    ) throws IOException {
        this(outFile, null, mp, includeInternalInput, includeMicInput, audioHelper);
    }

    public ScreenInternalAudioRecorder(String outFile,
            String outFileMic,
            MediaProjection mp,
            boolean includeInternalInput,
            boolean includeMicInput,
            ScreenRecordAudioHelper audioHelper
    ) throws IOException {
        mInternal = includeInternalInput;
        mMic = includeMicInput;
        mMuxer = new MediaMuxer(outFile, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
        mMediaProjection = mp;
        mAudioHelper = audioHelper;
        Slog.d(TAG, "creating audio file " + outFile + ", mic file " + outFileMic);
        setupSimple(outFileMic);
    }
    /**
     * Audio recoding configuration
     */
    public static class Config {
        public int channelOutMask = AudioFormat.CHANNEL_OUT_MONO;
        public int channelInMask = AudioFormat.CHANNEL_IN_MONO;
        public int encoding = AudioFormat.ENCODING_PCM_16BIT;
        public int sampleRate = 44100;
        public int bitRate = 196000;
        public int bufferSizeBytes = 1 << 17;
        public boolean privileged = true;
        public boolean legacy_app_looback = false;

        @Override
        public String toString() {
            return  "channelMask=" + channelOutMask
                    + "\n   encoding=" + encoding
                    + "\n sampleRate=" + sampleRate
                    + "\n bufferSize=" + bufferSizeBytes
                    + "\n privileged=" + privileged
                    + "\n legacy app looback=" + legacy_app_looback;
        }

    }

    private void setupSimple(String outFileMic) throws IOException {
        mUseMicTrack = mMic && outFileMic != null;

        int size = AudioRecord.getMinBufferSize(
                mConfig.sampleRate, mConfig.channelInMask,
                mConfig.encoding) * 2;

        Slog.d(TAG, "audio buffer size: " + size + ", mUseMicTrack: " + mUseMicTrack);

        if (mInternal) {
            AudioFormat format = new AudioFormat.Builder()
                    .setEncoding(mConfig.encoding)
                    .setSampleRate(mConfig.sampleRate)
                    .setChannelMask(mConfig.channelOutMask)
                    .build();

            AudioPlaybackCaptureConfiguration playbackConfig =
                    new AudioPlaybackCaptureConfiguration.Builder(mMediaProjection)
                    .addMatchingUsage(AudioAttributes.USAGE_MEDIA)
                    .addMatchingUsage(AudioAttributes.USAGE_UNKNOWN)
                    .addMatchingUsage(AudioAttributes.USAGE_GAME)
                    .build();

            mAudioRecord = new AudioRecord.Builder()
                    .setAudioFormat(format)
                    .setAudioPlaybackCaptureConfig(playbackConfig)
                    .build();
        }

        if (mMic) {
            mAudioRecordMic = new AudioRecord(MediaRecorder.AudioSource.VOICE_COMMUNICATION,
                    mConfig.sampleRate, AudioFormat.CHANNEL_IN_MONO, mConfig.encoding, size);
        }

        mCodec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC);
        MediaFormat medFormat = MediaFormat.createAudioFormat(
                MediaFormat.MIMETYPE_AUDIO_AAC, mConfig.sampleRate, 1);
        medFormat.setInteger(MediaFormat.KEY_AAC_PROFILE,
                MediaCodecInfo.CodecProfileLevel.AACObjectLC);
        medFormat.setInteger(MediaFormat.KEY_BIT_RATE, mConfig.bitRate);
        medFormat.setInteger(MediaFormat.KEY_PCM_ENCODING, mConfig.encoding);
        medFormat.setInteger(MediaFormat.KEY_IS_DEFAULT, 1);
        mCodec.configure(medFormat,
                null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);

        if (mUseMicTrack) {
            mMuxerMic = new MediaMuxer(outFileMic, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
            mCodecMic = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC);
            MediaFormat medFormatMic = MediaFormat.createAudioFormat(
                    MediaFormat.MIMETYPE_AUDIO_AAC, mConfig.sampleRate, 1);
            medFormatMic.setInteger(MediaFormat.KEY_AAC_PROFILE,
                    MediaCodecInfo.CodecProfileLevel.AACObjectLC);
            medFormatMic.setInteger(MediaFormat.KEY_BIT_RATE, mConfig.bitRate);
            medFormatMic.setInteger(MediaFormat.KEY_PCM_ENCODING, mConfig.encoding);
            medFormatMic.setInteger(MediaFormat.KEY_IS_DEFAULT, 0);
            mCodecMic.configure(medFormatMic,
                    null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
        }

        mThread = new Thread(() -> {
            short[] bufferInternal = null;
            short[] bufferMic = null;
            byte[] buffer = new byte[size];
            byte[] bufferMicBytes = null;

            if (mInternal) {
                bufferInternal = new short[size / 2];
            }
            if (mMic) {
                bufferMic = new short[size / 2];
                if (mUseMicTrack) {
                    bufferMicBytes = new byte[size];
                }
            }

            int readBytes = 0;
            int readShortsInternal = 0;
            int offsetShortsInternal = 0;
            int readShortsMic = 0;
            int offsetShortsMic = 0;
            while (mStarted) {
                if (mInternal && mMic) {
                    readShortsInternal = mAudioRecord.read(bufferInternal, offsetShortsInternal,
                            bufferInternal.length - offsetShortsInternal);
                    readShortsMic = mAudioRecordMic.read(
                            bufferMic, offsetShortsMic, bufferMic.length - offsetShortsMic);

                    // if both error, end the recording
                    if (readShortsInternal < 0 && readShortsMic < 0) {
                        break;
                    }

                    // if one has an errors, fill its buffer with zeros and assume it is mute
                    // with the same size as the other buffer
                    if (readShortsInternal < 0) {
                        readShortsInternal = readShortsMic;
                        offsetShortsInternal = offsetShortsMic;
                        java.util.Arrays.fill(bufferInternal, (short) 0);
                    }

                    if (readShortsMic < 0) {
                        readShortsMic = readShortsInternal;
                        offsetShortsMic = offsetShortsInternal;
                        java.util.Arrays.fill(bufferMic, (short) 0);
                    }

                    // Add offset (previous unmixed values) to the buffer
                    readShortsInternal += offsetShortsInternal;
                    readShortsMic += offsetShortsMic;

                    int minShorts = Math.min(readShortsInternal, readShortsMic);
                    readBytes = minShorts * 2;

                    if (mUseMicTrack) {
                        convertBuffer(bufferMic, bufferMicBytes, minShorts);
                    }

                    // modify the volume
                    // scale only mixed shorts
                    scaleValues(bufferMic, minShorts, MIC_VOLUME_SCALE);

                    // Mix the two buffers
                    addAndConvertBuffers(bufferInternal, bufferMic, buffer, minShorts);

                    // shift unmixed shorts to the beginning of the buffer
                    shiftToStart(bufferInternal, minShorts, offsetShortsInternal);
                    shiftToStart(bufferMic, minShorts, offsetShortsMic);

                    // reset the offset for the next loop
                    offsetShortsInternal = readShortsInternal - minShorts;
                    offsetShortsMic = readShortsMic - minShorts;
                } else if (mInternal) {
                    readBytes = mAudioRecord.read(buffer, 0, buffer.length);
                } else if (mMic) {
                    int readShorts = mAudioRecordMic.read(bufferMic, 0, bufferMic.length);
                    if (readShorts < 0) {
                        break;
                    }
                    readBytes = readShorts * 2;
                    if (mUseMicTrack) {
                        convertBuffer(bufferMic, bufferMicBytes, readShorts);
                    }
                    scaleValues(bufferMic, readShorts, MIC_VOLUME_SCALE);
                    convertBuffer(bufferMic, buffer, readShorts);
                }

                //exit the loop when at end of stream
                if (readBytes < 0) {
                    Slog.e(TAG, "read error " + readBytes
                            + ", shorts internal: " + readShortsInternal
                            + ", shorts mic: " + readShortsMic);
                    break;
                }
                long baseBytes = mTotalBytes;
                encode(mCodec, mMuxer, true, buffer, readBytes, baseBytes);
                if (mUseMicTrack) {
                    encode(mCodecMic, mMuxerMic, false, bufferMicBytes, readBytes, baseBytes);
                }
                mTotalBytes += readBytes;
            }
            long baseBytes = mTotalBytes;
            endStream(mCodec, baseBytes);
            if (mUseMicTrack) {
                endStream(mCodecMic, baseBytes);
            }
            writeOutput(mCodec, mMuxer, true);
            if (mUseMicTrack) {
                writeOutput(mCodecMic, mMuxerMic, false);
            }
        });
    }

    /**
     * moves all bits from start to end to the beginning of the array
     */
    private void shiftToStart(short[] target, int start, int end) {
        for (int i = 0; i  < end - start; i++) {
            target[i] = target[start + i];
        }
    }

    private void scaleValues(short[] buff, int len, float scale) {
        for (int i = 0; i < len; i++) {
            int newValue = (int) (buff[i] * scale);
            buff[i] = (short) MathUtils.constrain(newValue, Short.MIN_VALUE, Short.MAX_VALUE);
        }
    }

    private void convertBuffer(short[] src, byte[] dst, int sizeShorts) {
        for (int i = 0; i < sizeShorts; i++) {
            int val = src[i];
            int byteIndex = i * 2;
            dst[byteIndex] = (byte) (val & 0xff);
            dst[byteIndex + 1] = (byte) ((val >> 8) & 0xff);
        }
    }

    private void addAndConvertBuffers(short[] src1, short[] src2, byte[] dst, int sizeShorts) {
        for (int i = 0; i < sizeShorts; i++) {
            int sum;
            sum = (short) MathUtils.constrain(
                    (int) src1[i] + (int) src2[i], Short.MIN_VALUE, Short.MAX_VALUE);
            int byteIndex = i * 2;
            dst[byteIndex] = (byte) (sum & 0xff);
            dst[byteIndex + 1] = (byte) ((sum >> 8) & 0xff);
        }
    }

    private void encode(MediaCodec codec, MediaMuxer muxer, boolean isPrimary, byte[] buffer,
            int readBytes, long baseBytes) {
        int offset = 0;
        long totalBytes = baseBytes;
        while (readBytes > 0) {
            int totalBytesRead = 0;
            int bufferIndex = -1;
            while (bufferIndex < 0 && mStarted) {
                bufferIndex = codec.dequeueInputBuffer(TIMEOUT);
                if (bufferIndex < 0) {
                    writeOutput(codec, muxer, isPrimary);
                }
            }
            if (bufferIndex < 0) return;

            ByteBuffer buff = codec.getInputBuffer(bufferIndex);
            buff.clear();
            int bufferSize = buff.capacity();
            int bytesToRead = Math.min(readBytes, bufferSize);
            totalBytesRead += bytesToRead;
            readBytes -= bytesToRead;
            buff.put(buffer, offset, bytesToRead);
            offset += bytesToRead;

            long presentationTime = MICROSECONDS_IN_SECOND * (totalBytes / 2) / mConfig.sampleRate;
            codec.queueInputBuffer(bufferIndex, 0, bytesToRead, presentationTime, 0);
            totalBytes += totalBytesRead;

            writeOutput(codec, muxer, isPrimary);
        }
    }

    private void endStream(MediaCodec codec, long baseBytes) {
        int bufferIndex = codec.dequeueInputBuffer(TIMEOUT);
        if (bufferIndex >= 0) {
            long presentationTime = MICROSECONDS_IN_SECOND * (baseBytes / 2) / mConfig.sampleRate;
            codec.queueInputBuffer(bufferIndex, 0, 0, presentationTime,
                    MediaCodec.BUFFER_FLAG_END_OF_STREAM);
        }
    }

    private void writeOutput(MediaCodec codec, MediaMuxer muxer, boolean isPrimary) {
        while (true) {
            MediaCodec.BufferInfo bufferInfo = new MediaCodec.BufferInfo();
            int bufferIndex = codec.dequeueOutputBuffer(bufferInfo, TIMEOUT);
            if (bufferIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                MediaFormat newFormat = codec.getOutputFormat();
                newFormat.setInteger(MediaFormat.KEY_IS_DEFAULT, isPrimary ? 1 : 0);
                if (isPrimary) {
                    mTrackId = muxer.addTrack(newFormat);
                } else {
                    mTrackIdMic = muxer.addTrack(newFormat);
                }
                muxer.start();
                continue;
            }
            if (bufferIndex == MediaCodec.INFO_TRY_AGAIN_LATER) {
                break;
            }

            int trackId = isPrimary ? mTrackId : mTrackIdMic;
            if (trackId < 0) continue;
            ByteBuffer buff = codec.getOutputBuffer(bufferIndex);

            if (!((bufferInfo.flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0
                    && bufferInfo.size != 0)) {
                muxer.writeSampleData(trackId, buff, bufferInfo);
            }
            codec.releaseOutputBuffer(bufferIndex, false);
        }
    }

    /**
    * start recording
     * @throws IllegalStateException if recording fails to initialize
    */
    public synchronized void start() throws IllegalStateException {
        if (mStarted) {
            if (mThread == null) {
                throw new IllegalStateException("Recording stopped and can't restart (single use)");
            }
            throw new IllegalStateException("Recording already started");
        }
        mStarted = true;

        if (mInternal) {
            mAudioRecord.startRecording();
            Slog.d(TAG, "channel count " + mAudioRecord.getChannelCount());
        }
        if (mMic) {
            // Setup BT SCO before starting internal audio capture to avoid routing
            // transition glitches.
            mAudioHelper.setupBtScoIfNeeded();
            mAudioRecordMic.startRecording();
        }

        mCodec.start();
        if (mUseMicTrack) {
            mCodecMic.start();
        }
        if (mInternal && mAudioRecord.getRecordingState() != AudioRecord.RECORDSTATE_RECORDING) {
            throw new IllegalStateException("Audio recording failed to start");
        }
        if (mMic && mAudioRecordMic.getRecordingState() != AudioRecord.RECORDSTATE_RECORDING) {
            throw new IllegalStateException("Mic audio recording failed to start");
        }
        mThread.start();
    }

    /**
     * end recording
     */
    public synchronized void end() {
        mStarted = false;
        mAudioHelper.clearBtScoIfNeeded();
        if (mInternal) {
            mAudioRecord.stop();
        }
        if (mMic) {
            mAudioRecordMic.stop();
        }
        if (mInternal) {
            mAudioRecord.release();
        }
        if (mMic) {
            mAudioRecordMic.release();
        }
        try {
            mThread.join();
        } catch (InterruptedException e) {
            e.printStackTrace();
        }
        mCodec.stop();
        mCodec.release();
        mMuxer.stop();
        mMuxer.release();
        if (mUseMicTrack) {
            mCodecMic.stop();
            mCodecMic.release();
            mMuxerMic.stop();
            mMuxerMic.release();
        }
        mThread = null;
    }
}
