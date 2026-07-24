#!/usr/bin/env python3
#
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
#

"""
This script post-processes simpleperf profiling data (`perf.data`) and correlates it
with write-protect Copy-on-Write (CoW) page maps (`cow_map.txt`) from `cow_estimator`.

It generates two pprof profiles:
1.  Full CoW Profile (`cow_full.profile`): Contains all sampled write-protect faults.
2.  Redundant CoW Profile (`cow_redundant.profile`): Contains only page faults that resulted
    in a redundant write (0 bytes modified relative to the original Zygote page).

Why Python is used here:
-   **No Java Parser for simpleperf:** Simpleperf only provides a native C++ parser
    (`libsimpleperf_report.so`) and a Python wrapper (`simpleperf_report_lib.py`). There is no
    Java wrapper available in the AOSP tree.
-   **Reuses Complex Symbol Mapping & Protobuf Serialization:** Simpleperf's pprof generator
    (`pprof_proto_generator.py`) contains ~700 lines of complex logic to resolve symbols, mappings,
    and format the final output into pprof's gzip-compressed protobuf structure. Re-implementing
    this in Java would require writing JNI bindings and duplicating this complex serialization logic.
-   **Hermetic Packaging:** By using Soong's `python_binary_host`, this script and its dependencies
    (like simpleperf and protobuf libs) are packaged into a single self-contained executable par file,
    ensuring it runs reliably in the Tradefed sandbox without host package configuration.
"""

import sys
import os
import logging
from typing import Any, Callable, Dict, Optional, Set, Tuple
import pprof_proto_generator
import simpleperf_utils

def load_cow_map(cow_map_path: str) -> Tuple[Set[int], Set[int]]:
    """Reads redundant and mostly redundant page addresses from cow_map file."""
    redundant_addrs: Set[int] = set()
    mostly_redundant_addrs: Set[int] = set()
    if os.path.exists(cow_map_path):
        with open(cow_map_path, 'r') as f:
            for line in f:
                parts = line.strip().split()
                if len(parts) == 2:
                    try:
                        addr = int(parts[0], 16)
                        diff = int(parts[1])
                        if diff == 0:
                            redundant_addrs.add(addr)
                        elif 1 <= diff <= 8:
                            mostly_redundant_addrs.add(addr)
                    except ValueError:
                        continue
        logging.info("Loaded %d redundant and %d mostly redundant page addresses from %s",
                     len(redundant_addrs), len(mostly_redundant_addrs), cow_map_path)
    else:
        logging.warning("cow_map file not found at %s. Redundant profiles will be empty.", cow_map_path)
    return redundant_addrs, mostly_redundant_addrs

def main() -> None:
    parser = simpleperf_utils.BaseArgumentParser(description="Generate full and redundant CoW pprof profiles.")
    parser.add_argument('--perf_data', required=True, help='Path to input perf.data')
    parser.add_argument('--cow_map', required=True, help='Path to cow_map.txt from cow_estimator')
    parser.add_argument('--out_full', required=True, help='Path to output full pprof profile')
    parser.add_argument('--out_redundant', required=True, help='Path to output redundant pprof profile')
    parser.add_argument('--out_mostly_redundant', required=True, help='Path to output mostly redundant pprof profile')
    parser.add_argument('--page_size', type=int, default=4096, help='Page size of the target device')

    # Add standard report options (proguard mapping, show art frames, etc.)
    parser.add_report_lib_options(default_show_art_frames=True)

    args = parser.parse_args()

    # Read redundant addresses from cow_map
    redundant_addrs, mostly_redundant_addrs = load_cow_map(args.cow_map)

    # Factory to create page boundary filters
    def create_page_filter(target_addrs: Set[int]) -> Callable[[Any], bool]:
        page_mask = ~(args.page_size - 1)
        def page_filter(lib: Any) -> bool:
            data = lib.GetTracingDataOfCurrentSample()
            if not data or 'addr' not in data:
                return False
            fault_addr = data['addr']
            if isinstance(fault_addr, list):
                if not fault_addr:
                    return False
                fault_addr = fault_addr[0]
            page_addr = int(fault_addr) & page_mask
            return page_addr in target_addrs
        return page_filter

    # Subclass PprofProfileGenerator to inject our custom sample filter
    class FilteringGenerator(pprof_proto_generator.PprofProfileGenerator):
        def __init__(self, config: Dict[str, Any], sample_filter: Optional[Callable[[Any], bool]] = None) -> None:
            super().__init__(config)
            self.sample_filter = sample_filter


        def load_record_file(self, record_file: str) -> None:
            self.lib = pprof_proto_generator.GetReportLib(record_file)

            if self.config['binary_cache_dir']:
                self.lib.SetSymfs(self.config['binary_cache_dir'])
                kallsyms = os.path.join(self.config['binary_cache_dir'], 'kallsyms')
                if os.path.isfile(kallsyms):
                    self.lib.SetKallsymsFile(kallsyms)

            if self.config.get('show_art_frames'):
                self.lib.ShowArtFrames()
            self.lib.SetReportOptions(self.config['report_lib_options'])

            comments = [
                "Simpleperf Record Command:\n" + self.lib.GetRecordCmd(),
                "Converted to pprof with:\n" + " ".join(sys.argv),
                "Architecture:\n" + self.lib.GetArch(),
            ]
            meta_info = self.lib.MetaInfo()
            for key, value in meta_info.items():
                if key == 'timestamp':
                    self.profile.time_nanos = int(value) * 1000 * 1000 * 1000
                comments.append(f"{pprof_proto_generator.format_meta_key(key)}:\n{value}")
            for comment in comments:
                self.profile.comment.append(self.get_string_id(comment))

            import re
            numbers_re = re.compile(r"\d+")

            last_counts = {}
            sample_count = 0
            filtered_count = 0

            while True:
                report_sample = self.lib.GetNextSample()
                if report_sample is None:
                    self.lib.Close()
                    self.lib = None
                    break

                sample_count += 1
                # Must register event sample types in pprof header before applying filter,
                # otherwise profiles with 0 matching samples will fail pprof validation due to missing sample types.
                event = self.lib.GetEventOfCurrentSample()
                sample_type_id = self.get_sample_type_id(event.name)

                # Apply filter if set
                if self.sample_filter and not self.sample_filter(self.lib):
                    continue

                filtered_count += 1
                symbol = self.lib.GetSymbolOfCurrentSample()
                callchain = self.lib.GetCallChainOfCurrentSample()

                sample = pprof_proto_generator.Sample()
                sample.add_value(sample_type_id, 1)
                sample.add_value(sample_type_id + 1, report_sample.period)
                self.add_event_counters(sample, last_counts)
                sample.labels.append(pprof_proto_generator.Label(
                    self.get_string_id("thread"),
                    self.get_string_id(report_sample.thread_comm)))
                sample.labels.append(pprof_proto_generator.Label(
                    self.get_string_id("threadpool"),
                    self.get_string_id(
                        numbers_re.sub("%d", report_sample.thread_comm))))
                sample.labels.append(pprof_proto_generator.Label(
                    self.get_string_id("pid"),
                    self.get_string_id(str(report_sample.pid))))
                sample.labels.append(pprof_proto_generator.Label(
                    self.get_string_id("tid"),
                    self.get_string_id(str(report_sample.tid))))
                sample.labels.append(pprof_proto_generator.Label(
                    self.get_string_id("cpu"),
                    self.get_string_id(str(report_sample.cpu))))
                if self._filter_symbol(symbol):
                    location_id = self.get_location_id(report_sample.ip, symbol)
                    sample.add_location_id(location_id)
                for i in range(max(0, callchain.nr - self.max_chain_length), callchain.nr):
                    entry = callchain.entries[i]
                    if self._filter_symbol(entry.symbol):
                        location_id = self.get_location_id(entry.ip, entry.symbol)
                        sample.add_location_id(location_id)
                self.add_tagroot(sample)
                if sample.location_ids:
                    self.add_sample(sample)

            logging.info("Processed %d samples. Kept %d after filtering.", sample_count, filtered_count)

    # Config for generator (matching simpleperf script defaults)
    config = {
        'ndk_path': None,
        'binary_cache_dir': None,
        'dso_filters': None,
        'max_chain_length': 1000000,
        'show_event_counters': False,
        'report_lib_options': args.report_lib_options,
    }

    def generate_profile(output_path: str, filter_fn: Optional[Callable[[Any], bool]] = None, desc: str = "profile") -> None:
        logging.info("Generating %s...", desc)
        generator = FilteringGenerator(config, sample_filter=filter_fn)
        generator.load_record_file(args.perf_data)
        profile = generator.gen(os.cpu_count() or 1)
        pprof_proto_generator.store_pprof_profile(output_path, profile)
        logging.info("Saved %s to %s", desc, output_path)

    generate_profile(args.out_full, desc="full CoW profile")
    generate_profile(args.out_redundant, filter_fn=create_page_filter(redundant_addrs), desc="redundant CoW profile")
    generate_profile(args.out_mostly_redundant, filter_fn=create_page_filter(mostly_redundant_addrs), desc="mostly redundant CoW profile")

if __name__ == '__main__':
    main()
