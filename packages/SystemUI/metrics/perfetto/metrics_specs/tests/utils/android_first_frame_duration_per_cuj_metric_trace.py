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
from perfetto.protos.perfetto.trace.perfetto_trace_pb2 import Trace

SYSUI_PID = 5000
SYSUI_PACKAGE = "com.android.systemui"
SYSUI_UID = 10001
SYSUI_UI_TID = SYSUI_PID
SYSUI_RTID = 1555

LAYER_1 = "TX - first_layer#0"
FIRST_CUJ = "J<NOTIFICATION_ADD>"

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

def add_cuj(trace, cuj_name, cuj_begin, cuj_end):
    # Add the CUJ track (i.e. J<*>) with its own slice.
    trace.add_async_atrace_for_thread(ts=cuj_begin,
        ts_end=cuj_end, buf=cuj_name, tid=SYSUI_PID, pid=SYSUI_PID)

    # Add the instant events that come with the CUJ.
    trace.add_atrace_instant(
        ts=cuj_begin + 1, buf=cuj_name + "#UIThread", pid=SYSUI_PID, tid=SYSUI_PID)
    trace.add_atrace_instant_for_track(
        ts=cuj_begin + 2,
        buf="FT#beginVsync#20",
        pid=SYSUI_PID,
        tid=SYSUI_PID,
        track_name=cuj_name)
    trace.add_atrace_instant_for_track(
        ts=cuj_begin + 10,
        buf="FT#layerId#0",
        pid=SYSUI_PID,
        tid=SYSUI_PID,
        track_name=cuj_name)
    trace.add_atrace_instant_for_track(
        ts=cuj_end - 1,
        buf="FT#endVsync#65",
        pid=SYSUI_PID,
        tid=SYSUI_PID,
        track_name=cuj_name)
    trace.add_atrace_instant_for_track(
        ts=cuj_end,
        buf="FT#end#0",
        pid=SYSUI_PID,
        tid=SYSUI_PID,
        track_name=cuj_name)

def add_frametimeline(trace, cuj_name):
    add_expected_surface_frame_events(
        trace,
        ts=28_000_000,
        dur=6_000_000,
        token=20,
        pid=SYSUI_PID,
    )
    add_actual_surface_frame_events(
        trace,
        ts=28_000_000,
        dur=7_500_000,
        token=20,
        layer=LAYER_1,
        pid=SYSUI_PID,
    )

    add_expected_surface_frame_events(
            trace,
            ts=36_000_000,
            dur=5_000_000,
            token=22,
            pid=SYSUI_PID,
    )
    add_actual_surface_frame_events(
        trace,
        ts=36_000_000,
        dur=6_000_000,
        token=22,
        layer=LAYER_1,
        pid=SYSUI_PID,
    )

def add_choreographer_and_draw_frames(trace):
    # Choreographer#doFrame() goes on the MainThread
    # and DrawFrame events go on render thread.
    trace.add_frame(
        vsync=20,
        ts_do_frame=29_000_000,
        ts_end_do_frame=33_000_000,
        tid=SYSUI_PID,
        pid=SYSUI_PID,
    )
    trace.add_atrace_for_thread(
        ts=29_500_000,
        ts_end=30_500_000,
        buf="DrawFrames 20",
        tid=SYSUI_RTID,
        pid=SYSUI_PID,
    )

    trace.add_frame(
        vsync=22,
        ts_do_frame=37_000_000,
        ts_end_do_frame=41_000_000,
        tid=SYSUI_PID,
        pid=SYSUI_PID,
    )
    trace.add_atrace_for_thread(
        ts=38_000_000,
        ts_end=40_000_000,
        buf="DrawFrames 22",
        tid=SYSUI_RTID,
        pid=SYSUI_PID,
    )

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

# Generates a synthetic trace - https://ui.perfetto.dev/#!/?s=488216ba389f3f5849078c53ef68b521e84933ce
def get_proto():
    trace = setup_trace()
    add_cuj(trace, FIRST_CUJ, 27_000_000, 45_000_000)
    add_choreographer_and_draw_frames(trace)
    add_frametimeline(trace, FIRST_CUJ)
    return trace.trace.SerializeToString()