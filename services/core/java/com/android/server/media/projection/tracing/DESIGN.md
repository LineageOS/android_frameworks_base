# Video frame capture for Perfetto

The `android.display.video` data source captures what each physical display showed during a trace and surfaces it on the Perfetto timeline. Capture is event-driven, triggering only when the display recomposites, which avoids idle capture overhead. Each captured frame is stamped with the boot-time clock to align with other timeline events.

## How it works

The pipeline creates an `AUTO_MIRROR` virtual display that renders into the encoder's input surface via `MediaCodec.createInputSurface()`. The composited GPU buffer is encoded in place on the dedicated hardware codec block, avoiding readbacks, CPU copy, or software codecs. On the Cuttlefish emulator, the codec runs in software on the CPU. The drain loop runs on a worker thread and writes the outputs directly to the trace.

```
VirtualDisplay (AUTO_MIRROR) -> MediaCodec input surface -> Encoder (hardware) -> Drain thread -> TracePacket
```

## Clocks and timestamps

Each trace packet is stamped with `SystemClock.elapsedRealtimeNanos()` and `timestamp_clock_id = BUILTIN_CLOCK_BOOTTIME (6)`. This matches the default trace clock and ensures exact boot-time placement on the timeline. Within each `VideoFrame` payload, the codec presentation timestamp (`pts_us`) is preserved to order and seek within the elementary video stream.

## Wire format

Captured frames and errors are written directly to top-level fields inside `TracePacket` (`video_frame` and `video_frame_error`).

```proto
// --- VideoFrame (protos/perfetto/trace/android/video_frame.proto) ---
message VideoFrame {
  optional uint32 display_id     = 1;
  optional uint64 frame_number   = 2;
  optional Codec  codec          = 3;
  optional bytes  codec_config   = 4; // Annex-B SPS/PPS (or VPS/SPS/PPS)
  optional bytes  au_data        = 5; // H.264/HEVC access unit
  optional bool   is_key_frame   = 6;
  optional uint64 pts_us         = 7; // presentation timestamp
  optional string display_name   = 8; // Emitted once in config packet
  optional string codec_string   = 9; // RFC 6381 codec string, e.g. "avc1.42c00b"
}

// --- VideoFrameError (protos/perfetto/trace/android/video_frame.proto) ---
message VideoFrameError {
  optional uint32 display_id     = 1;
  optional Reason reason         = 2;
}

enum Codec {
  CODEC_UNSPECIFIED = 0;
  CODEC_H264        = 1;
  CODEC_HEVC        = 2;
}

enum Reason {
  REASON_UNKNOWN       = 0;
  SIZE_CAP_HIT         = 1;
  CODEC_ERROR          = 2;
  DISPLAY_GONE         = 3;
  NO_ENCODER           = 4;
  DISPLAY_NOT_FOUND    = 5;
  ENCODER_SETUP_FAILED = 6;
  VIRTUAL_DISPLAY_FAILED = 7;
}
```

The encoder is configured with a default key-frame interval of 2 seconds (`key_frame_interval_secs`) and variable bitrate (VBR). On-device code parses the sequence parameter set (SPS) NAL units to populate the RFC 6381 `codec_string` (such as `avc1.42c00b` or `hev1.1.6.L93.B0`).

## Limits and errors

A cumulative byte budget tracks the stream payload (codec config and access units). If this exceeds `max_stream_size_bytes` (defaulting to 256MB), the session is stopped and a `VideoFrameError` packet is written with `SIZE_CAP_HIT`. Standalone error packets are also emitted on early startup failures, such as missing hardware encoders (`NO_ENCODER`) or virtual display allocation failures (`VIRTUAL_DISPLAY_FAILED`).

## Status

*   **Device:** `DisplayVideoEncodeSession` manages the virtual display and MediaCodec callback loop. `VideoFrameTracing` coordinates physical display events and handles session lifecycle thread-safely.
*   **trace_processor:** Parses the top-level video frame and error packets, inserting columns into the `__intrinsic_video_frames` table.
*   **UI:** The Perfetto UI plugin reads the `codec_string` and decodes the frames on the timeline.
