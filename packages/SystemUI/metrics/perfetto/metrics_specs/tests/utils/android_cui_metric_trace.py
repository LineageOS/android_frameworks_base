#!/usr/bin/env python3
# Copyright (C) 2026 The Android Open Source Project
#
# Licensed under the Apache License, Version 2.0 (the "License");
# you may not use this file except in compliance with the License.
# You may obtain a copy of the License at
#
#      http://www.apache.org/licenses/LICENSE-2.0
#
# Unless required by applicable law or agreed to in writing, software
# distributed under the License is distributed on an "AS IS" BASIS,
# WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
# See the License for the specific language governing permissions and
# limitations under the License.

from metrics_specs.tests.utils import trace_proto_builder
from protos.perfetto.trace.trace_pb2 import Trace

SYSUI_PID = 5000
SYSUI_PACKAGE = "com.android.systemui"
SYSUI_UID = 10001
SYSUI_UI_TID = SYSUI_PID
SYSUI_RTID = 1555

LAYER_1 = "TX - first_layer#0"
FIRST_CUJ = "J<NOTIFICATION_ADD>"
SECOND_CUJ = "J<SHADE_EXPAND_COLLAPSE>"
CANCELED_CUJ = "J<NOTIFICATION_SHADE_ROW_EXPAND>"

def add_process(trace, package_name, uid, pid):
    trace.add_package_list(ts=0, name=package_name, uid=uid, version_code=1)
    trace.add_process(pid=pid, ppid=pid, cmdline=package_name, uid=uid)
    trace.add_thread(tid=pid, tgid=pid, cmdline="MainThread", name="MainThread")

def setup_trace():
    trace = trace_proto_builder.TraceProtoBuilder(Trace())
    trace.add_packet()
    add_process(trace, package_name=SYSUI_PACKAGE, uid=SYSUI_UID, pid=SYSUI_PID)
    trace.add_ftrace_packet(cpu=0)
    return trace

def add_cuj(trace, cuj_name, cuj_begin, cuj_end, begin_vsync, end_vsync, completed=True):
    trace.add_async_atrace_for_thread(
        ts=cuj_begin,
        ts_end=cuj_end,
        buf=cuj_name,
        tid=SYSUI_PID,
        pid=SYSUI_PID,
    )
    trace.add_atrace_instant(
        ts=cuj_begin + 1, buf=cuj_name + "#UIThread", pid=SYSUI_PID, tid=SYSUI_PID
    )
    trace.add_atrace_instant_for_track(
        ts=cuj_begin + 2,
        buf=f"FT#beginVsync#{begin_vsync}",
        pid=SYSUI_PID,
        tid=SYSUI_PID,
        track_name=cuj_name,
    )
    trace.add_atrace_instant_for_track(
        ts=cuj_begin + 10,
        buf="FT#layerId#0",
        pid=SYSUI_PID,
        tid=SYSUI_PID,
        track_name=cuj_name,
    )
    trace.add_atrace_instant_for_track(
        ts=cuj_end - 2,
        buf=f"FT#endVsync#{end_vsync}",
        pid=SYSUI_PID,
        tid=SYSUI_PID,
        track_name=cuj_name,
    )
    marker = "FT#end#0" if completed else "FT#cancel#0"
    trace.add_atrace_instant_for_track(
        ts=cuj_end - 1,
        buf=marker,
        pid=SYSUI_PID,
        tid=SYSUI_PID,
        track_name=cuj_name,
    )

def add_frames_ftrace(trace, vsync_start, vsync_end, start_ts, dur_ns):
    trace.add_frame(
        vsync=vsync_start,
        ts_do_frame=start_ts + 1_000_000,
        ts_end_do_frame=start_ts + 5_000_000,
        tid=SYSUI_PID,
        pid=SYSUI_PID,
    )
    trace.add_atrace_for_thread(
        ts=start_ts + 2_000_000,
        ts_end=start_ts + 3_000_000,
        buf=f"DrawFrames {vsync_start}",
        tid=SYSUI_RTID,
        pid=SYSUI_PID,
    )
    trace.add_frame(
        vsync=vsync_end,
        ts_do_frame=start_ts + dur_ns - 4_000_000,
        ts_end_do_frame=start_ts + dur_ns,
        tid=SYSUI_PID,
        pid=SYSUI_PID,
    )
    trace.add_atrace_for_thread(
        ts=start_ts + dur_ns - 3_000_000,
        ts_end=start_ts + dur_ns - 1_000_000,
        buf=f"DrawFrames {vsync_end}",
        tid=SYSUI_RTID,
        pid=SYSUI_PID,
    )

def add_expected_surface_frame_events(trace, ts, dur, token, pid):
    trace.add_expected_surface_frame_start_event(
        ts=ts,
        cookie=100000 + token,
        token=token,
        display_frame_token=100 + token,
        pid=pid,
        layer_name="",
    )
    trace.add_frame_end_event(ts=ts + dur, cookie=100000 + token)

def add_actual_surface_frame_events(trace, ts, dur, token, layer, pid):
    cookie = token + 1
    trace.add_actual_surface_frame_start_event(
        ts=ts,
        cookie=100002 + cookie,
        token=token,
        display_frame_token=token + 100,
        pid=pid,
        present_type=1,
        on_time_finish=1,
        gpu_composition=0,
        jank_type=1,
        prediction_type=3,
        layer_name=layer,
    )
    trace.add_frame_end_event(ts=ts + dur, cookie=100002 + cookie)

def add_frames_timeline(trace, vsync_start, vsync_end, start_ts, dur_ns):
    add_expected_surface_frame_events(
        trace, ts=start_ts, dur=6_000_000, token=vsync_start, pid=SYSUI_PID
    )
    add_actual_surface_frame_events(
        trace,
        ts=start_ts,
        dur=7_000_000,
        token=vsync_start,
        layer=LAYER_1,
        pid=SYSUI_PID,
    )
    ts_2 = start_ts + dur_ns - 5_000_000
    add_expected_surface_frame_events(
        trace, ts=ts_2, dur=5_000_000, token=vsync_end, pid=SYSUI_PID
    )
    add_actual_surface_frame_events(
        trace,
        ts=ts_2,
        dur=6_000_000,
        token=vsync_end,
        layer=LAYER_1,
        pid=SYSUI_PID,
    )

def get_proto():
    trace = setup_trace()

    # --- FTRACE PACKET SECTION ---
    add_cuj(
        trace, FIRST_CUJ, cuj_begin=27_000_000, cuj_end=45_000_000,
        begin_vsync=20, end_vsync=22, completed=True
    )
    add_frames_ftrace(
        trace, vsync_start=20, vsync_end=22,
        start_ts=28_000_000, dur_ns=13_000_000
    )

    add_cuj(
        trace, FIRST_CUJ, cuj_begin=50_000_000, cuj_end=75_000_000,
        begin_vsync=30, end_vsync=32, completed=True
    )
    add_frames_ftrace(
        trace, vsync_start=30, vsync_end=32,
        start_ts=52_000_000, dur_ns=21_000_000
    )

    add_cuj(
        trace, SECOND_CUJ, cuj_begin=100_000_000, cuj_end=130_000_000,
        begin_vsync=40, end_vsync=42, completed=True
    )
    add_frames_ftrace(
        trace, vsync_start=40, vsync_end=42,
        start_ts=105_000_000, dur_ns=20_000_000
    )

    add_cuj(
        trace, CANCELED_CUJ, cuj_begin=200_000_000, cuj_end=230_000_000,
        begin_vsync=50, end_vsync=52, completed=False
    )
    add_frames_ftrace(
        trace, vsync_start=50, vsync_end=52,
        start_ts=205_000_000, dur_ns=20_000_000
    )

    # --- FRAME TIMELINE EXTENSION PACKETS SECTION ---
    add_frames_timeline(
        trace, vsync_start=20, vsync_end=22,
        start_ts=28_000_000, dur_ns=13_000_000
    )
    add_frames_timeline(
        trace, vsync_start=30, vsync_end=32,
        start_ts=52_000_000, dur_ns=21_000_000
    )
    add_frames_timeline(
        trace, vsync_start=40, vsync_end=42,
        start_ts=105_000_000, dur_ns=20_000_000
    )
    add_frames_timeline(
        trace, vsync_start=50, vsync_end=52,
        start_ts=205_000_000, dur_ns=20_000_000
    )

    return trace.trace.SerializeToString()
