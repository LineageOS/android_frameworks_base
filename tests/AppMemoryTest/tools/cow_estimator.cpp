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

/**
 * @file cow_estimator.cpp
 *
 * This helper tool estimates the memory savings from avoiding redundant Copy-on-Write (CoW) page
 * faults during app startup.
 *
 * It compares the physical page mapping (pagemap) and content of a child app process against the
 * Zygote parent process. It identifies pages that were copied (CoW'ed) but contain identical bytes
 * (redundant CoWs).
 */

#include <android-base/strings.h>
#include <android-base/unique_fd.h>
#include <fcntl.h>
#include <unistd.h>

#include <algorithm>
#include <fstream>
#include <iomanip>
#include <iostream>
#include <memory>
#include <sstream>
#include <stdexcept>
#include <string>
#include <vector>

struct MapRange {
    uint64_t start;
    uint64_t end;
    std::string name;
};

/**
 * Parses the /proc/<pid>/maps file to identify virtual memory areas (VMAs)
 * mapped in the address space of a process.
 */
std::vector<MapRange> parse_maps(int pid) {
    std::vector<MapRange> ranges;
    std::ifstream maps_file("/proc/" + std::to_string(pid) + "/maps");
    if (!maps_file.is_open()) {
        std::cerr << "Failed to open maps for PID " << pid << std::endl;
        return ranges;
    }

    std::string line;
    while (std::getline(maps_file, line)) {
        std::stringstream ss(line);
        std::string range_str, perms, offset, dev, inode;
        ss >> range_str >> perms >> offset >> dev >> inode;

        std::string name;
        std::getline(ss, name);
        // /proc/<pid>/maps format is typically:
        //   start-end perms offset dev inode pathname
        // e.g.:
        //   7f00123000-7f00124000 r-xp 00000000 08:01 123456 /system/lib64/libc.so
        name = android::base::Trim(name);
        if (name.empty()) {
            name = "[anonymous]";
        }

        size_t dash = range_str.find('-');
        if (dash != std::string::npos) {
            std::string start_str = range_str.substr(0, dash);
            std::string end_str = range_str.substr(dash + 1);
            char* endptr;
            uint64_t start = strtoull(start_str.c_str(), &endptr, 16);
            if (*endptr != '\0') continue;
            uint64_t end = strtoull(end_str.c_str(), &endptr, 16);
            if (*endptr != '\0') continue;
            ranges.push_back({start, end, name});
        }
    }
    return ranges;
}

/**
 * Retrieves information from /proc/<pid>/pagemap for a given virtual address.
 */
bool get_pagemap_info(int pagemap_fd, uint64_t addr, size_t page_size, uint64_t& pfn, bool& present,
                      bool& swapped) {
    uint64_t entry;
    uint64_t offset = (addr / page_size) * sizeof(entry);
    if (pread64(pagemap_fd, &entry, sizeof(entry), offset) != sizeof(entry)) {
        return false;
    }
    present = (entry & (1ULL << 63)) != 0;
    swapped = (entry & (1ULL << 62)) != 0;
    pfn = entry & ((1ULL << 55) - 1);
    return true;
}

struct CoWStats {
    uint64_t total_pages = 0;
    uint64_t shared_pages = 0; // present, same PFN (Page Frame Number: physical page address)
    uint64_t cow_pages = 0;    // present, diff PFN (copied but different physical page)
    uint64_t app_only = 0;
    uint64_t zygote_only = 0;
    uint64_t unpopulated = 0;
    uint64_t app_swapped = 0;
    uint64_t zygote_swapped = 0;
    uint64_t pagemap_errors = 0;
    uint64_t total_diff_bytes = 0;

    // Histogram
    uint64_t hist_0 = 0; // Redundant CoW
    uint64_t hist_1_8 = 0;
    uint64_t hist_9_64 = 0;
    uint64_t hist_65_512 = 0;
    uint64_t hist_large = 0;
    uint64_t hist_full_page = 0;
};

void print_report(const CoWStats& stats, size_t page_size) {
    size_t page_size_kb = page_size / 1024;
    std::cout << "\n=== Detailed Page Stats (Overlapping VMAs) ===\n";
    std::cout << "Total pages in overlap: " << stats.total_pages << " ("
              << stats.total_pages * page_size_kb << " KB)\n";
    std::cout << "  Both present, same PFN (shared): " << stats.shared_pages << " ("
              << stats.shared_pages * page_size_kb << " KB)\n";
    std::cout << "  Both present, diff PFN (CoW'ed): " << stats.cow_pages << " ("
              << stats.cow_pages * page_size_kb << " KB)\n";
    std::cout << "  App only present (newly pop.):  " << stats.app_only << " ("
              << stats.app_only * page_size_kb << " KB)\n";
    std::cout << "  Zygote only present:            " << stats.zygote_only << " ("
              << stats.zygote_only * page_size_kb << " KB)\n";
    std::cout << "  Both not present (lazy/unpop):  " << stats.unpopulated << " ("
              << stats.unpopulated * page_size_kb << " KB)\n";
    std::cout << "  App swapped pages:              " << stats.app_swapped << " ("
              << stats.app_swapped * page_size_kb << " KB)\n";
    std::cout << "  Zygote swapped pages:            " << stats.zygote_swapped << " ("
              << stats.zygote_swapped * page_size_kb << " KB)\n";
    std::cout << "  Pagemap read errors:            " << stats.pagemap_errors << "\n";

    std::cout << "\n=== CoW Page Dirtiness Histogram ===\n";
    double red_percent = stats.cow_pages ? (stats.hist_0 * 100.0 / stats.cow_pages) : 0.0;
    std::cout << "  0 bytes changed (Redundant CoW): " << stats.hist_0 << " ("
              << stats.hist_0 * page_size_kb << " KB) - " << std::fixed << std::setprecision(5)
              << red_percent << "%\n";
    std::cout << "  1-8 bytes changed:               " << stats.hist_1_8 << " ("
              << stats.hist_1_8 * page_size_kb << " KB)\n";
    std::cout << "  9-64 bytes changed:              " << stats.hist_9_64 << " ("
              << stats.hist_9_64 * page_size_kb << " KB)\n";
    std::cout << "  65-512 bytes changed:            " << stats.hist_65_512 << " ("
              << stats.hist_65_512 * page_size_kb << " KB)\n";
    std::cout << "  513-" << (page_size - 1) << " bytes changed:          " << stats.hist_large
              << " (" << stats.hist_large * page_size_kb << " KB)\n";
    std::cout << "  " << page_size << " bytes changed (Full Rewrite):" << stats.hist_full_page
              << " (" << stats.hist_full_page * page_size_kb << " KB)\n";

    uint64_t non_redundant_cow = stats.cow_pages - stats.hist_0;
    if (non_redundant_cow > 0) {
        std::cout << "Average changed bytes per non-redundant page: "
                  << stats.total_diff_bytes / non_redundant_cow << " bytes / " << page_size << "\n";
    }

    uint64_t app_dirty_present = stats.cow_pages + stats.app_only;
    std::cout << "\n=== Roofline Memory Savings Estimates ===\n";
    std::cout << "App Active Dirty Memory (Present in overlapping VMAs): "
              << app_dirty_present * page_size_kb << " KB\n";

    double strict_savings_pct =
            app_dirty_present ? (stats.hist_0 * 100.0 / app_dirty_present) : 0.0;
    std::cout << "1. Savings from avoiding same-value CoW writes (strict redundant CoW): "
              << stats.hist_0 * page_size_kb << " KB (" << strict_savings_pct
              << "% of active dirty)\n";

    uint64_t savings_64 = (stats.hist_0 + stats.hist_1_8 + stats.hist_9_64) * page_size_kb;
    double savings_64_pct = app_dirty_present ? (savings_64 * 100.0 / app_dirty_present) : 0.0;
    std::cout << "2. Savings if we could avoid CoW for pages with <= 64 bytes changed: "
              << savings_64 << " KB (" << savings_64_pct << "% of active dirty)\n";

    uint64_t savings_512 =
            (stats.hist_0 + stats.hist_1_8 + stats.hist_9_64 + stats.hist_65_512) * page_size_kb;
    double savings_512_pct = app_dirty_present ? (savings_512 * 100.0 / app_dirty_present) : 0.0;
    std::cout << "3. Savings if we could avoid CoW for pages with <= 512 bytes changed: "
              << savings_512 << " KB (" << savings_512_pct << "% of active dirty)\n";
}

/**
 * Main entry point.
 *
 * Usage: cow_estimator <zygote_pid> <app_pid> [out_map_file]
 *
 * If out_map_file is provided, it writes a list of redundant virtual addresses
 * and their difference bytes in the format:
 *   <hex_address> <diff_bytes>
 * For example:
 *   0x7f00123000 0
 *   0x7f00124000 12
 */
int main(int argc, char* argv[]) {
    if (argc < 3) {
        std::cerr << "Usage: " << argv[0] << " <zygote_pid> <app_pid> [out_map_file]\n";
        return 1;
    }

    char* endptr;
    long zygote_pid = strtol(argv[1], &endptr, 10);
    if (*endptr != '\0' || zygote_pid <= 0) {
        std::cerr << "Invalid Zygote PID: " << argv[1] << "\n";
        return 1;
    }
    long app_pid = strtol(argv[2], &endptr, 10);
    if (*endptr != '\0' || app_pid <= 0) {
        std::cerr << "Invalid App PID: " << argv[2] << "\n";
        return 1;
    }
    std::string out_map_path = (argc >= 4) ? argv[3] : "";

    std::cout << "Zygote PID: " << zygote_pid << ", App PID: " << app_pid << "\n";
    if (!out_map_path.empty()) {
        std::cout << "Output map file: " << out_map_path << "\n";
    }

    const size_t page_size = sysconf(_SC_PAGESIZE);
    std::cout << "Detected system page size: " << page_size << " bytes\n";

    auto zygote_maps = parse_maps(zygote_pid);
    auto app_maps = parse_maps(app_pid);

    android::base::unique_fd zygote_pagemap(
            open(("/proc/" + std::to_string(zygote_pid) + "/pagemap").c_str(),
                 O_RDONLY | O_CLOEXEC));
    android::base::unique_fd app_pagemap(
            open(("/proc/" + std::to_string(app_pid) + "/pagemap").c_str(), O_RDONLY | O_CLOEXEC));
    android::base::unique_fd zygote_mem(
            open(("/proc/" + std::to_string(zygote_pid) + "/mem").c_str(), O_RDONLY | O_CLOEXEC));
    android::base::unique_fd app_mem(
            open(("/proc/" + std::to_string(app_pid) + "/mem").c_str(), O_RDONLY | O_CLOEXEC));

    if (!zygote_pagemap.ok() || !app_pagemap.ok() || !zygote_mem.ok() || !app_mem.ok()) {
        std::cerr << "Failed to open proc files. Are you root?\n";
        return 1;
    }

    std::ofstream out_map;
    if (!out_map_path.empty()) {
        out_map.open(out_map_path);
        if (!out_map.is_open()) {
            std::cerr << "Failed to open output map file: " << out_map_path << "\n";
        }
    }

    CoWStats stats;
    std::vector<char> zygote_page(page_size);
    std::vector<char> app_page(page_size);

    // Compare overlapping virtual memory ranges between the app and Zygote.
    // For each overlapping region, we iterate page-by-page to compare their physical mapping
    // and content.
    for (const auto& app_range : app_maps) {
        for (const auto& zygote_range : zygote_maps) {
            uint64_t start = std::max(app_range.start, zygote_range.start);
            uint64_t end = std::min(app_range.end, zygote_range.end);

            if (start >= end) {
                continue;
            }

            for (uint64_t addr = start; addr < end; addr += page_size) {
                stats.total_pages++;
                uint64_t z_pfn = 0, a_pfn = 0;
                bool z_present = false, a_present = false;
                bool z_swapped = false, a_swapped = false;

                if (!get_pagemap_info(zygote_pagemap.get(), addr, page_size, z_pfn, z_present,
                                      z_swapped) ||
                    !get_pagemap_info(app_pagemap.get(), addr, page_size, a_pfn, a_present,
                                      a_swapped)) {
                    stats.pagemap_errors++;
                    continue;
                }

                if (z_swapped) stats.zygote_swapped++;
                if (a_swapped) stats.app_swapped++;

                if (z_present && a_present) {
                    if (z_pfn == a_pfn) {
                        stats.shared_pages++;
                    } else {
                        stats.cow_pages++;

                        if (pread64(zygote_mem.get(), zygote_page.data(), page_size, addr) ==
                                    static_cast<ssize_t>(page_size) &&
                            pread64(app_mem.get(), app_page.data(), page_size, addr) ==
                                    static_cast<ssize_t>(page_size)) {
                            uint64_t diff_bytes = 0;
                            for (size_t i = 0; i < page_size; ++i) {
                                if (zygote_page[i] != app_page[i]) {
                                    diff_bytes++;
                                }
                            }

                            stats.total_diff_bytes += diff_bytes;

                            if (out_map.is_open()) {
                                out_map << "0x" << std::hex << addr << " " << std::dec << diff_bytes
                                        << "\n";
                            }

                            if (diff_bytes == 0) {
                                stats.hist_0++;
                            } else if (diff_bytes <= 8) {
                                stats.hist_1_8++;
                            } else if (diff_bytes <= 64) {
                                stats.hist_9_64++;
                            } else if (diff_bytes <= 512) {
                                stats.hist_65_512++;
                            } else if (diff_bytes < page_size) {
                                stats.hist_large++;
                            } else {
                                stats.hist_full_page++;
                            }
                        }
                    }
                } else if (a_present && !z_present) {
                    stats.app_only++;
                } else if (z_present && !a_present) {
                    stats.zygote_only++;
                } else {
                    stats.unpopulated++;
                }
            }
        }
    }

    print_report(stats, page_size);

    return 0;
}
