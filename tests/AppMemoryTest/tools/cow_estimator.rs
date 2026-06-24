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

//! Helper tool to estimate memory savings from avoiding redundant Copy-on-Write (CoW) page faults during app startup.
//!
//! It compares the physical page mapping (pagemap) and content of a child app process against the
//! Zygote parent process. It identifies pages that were copied (CoW'ed) but contain identical bytes
//! (redundant CoWs).

use clap::Parser;
use std::cmp::{max, min};
use std::fs::File;
use std::io::{BufRead, BufReader, BufWriter, Write};
use std::os::unix::fs::FileExt;
use std::process::exit;

#[allow(dead_code)]
#[derive(Debug, Clone)]
struct MapRange {
    start: u64,
    end: u64,
    name: String,
}

/**
 * Parses the /proc/<pid>/maps file to identify virtual memory areas (VMAs)
 * mapped in the address space of a process.
 */
fn parse_maps(pid: i64) -> Vec<MapRange> {
    let mut ranges = Vec::new();
    let maps_path = format!("/proc/{}/maps", pid);
    let file = match File::open(&maps_path) {
        Ok(f) => f,
        Err(_) => {
            eprintln!("Failed to open maps for PID {}", pid);
            return ranges;
        }
    };

    let reader = BufReader::new(file);
    for line in reader.lines() {
        let line = match line {
            Ok(l) => l,
            Err(_) => continue,
        };

        // /proc/<pid>/maps format is typically:
        //   address           perms offset  dev   inode      pathname
        // e.g.:
        //   7f00123000-7f00124000 r-xp 00000000 08:01 123456     /system/lib64/libc.so
        //   7f00124000-7f00125000 rw-p 00001000 00:00 0          [anonymous]
        let fields: Vec<&str> = line.split_whitespace().collect();
        if fields.len() < 5 {
            continue;
        }

        // fields[0]: Virtual address range (start-end)
        let range_str = fields[0];
        // fields[5..]: Optional VMA pathname or label (e.g. "/system/lib64/libc.so", "[stack]")
        let mut name =
            if fields.len() > 5 { fields[5..].join(" ").trim().to_string() } else { String::new() };

        if name.is_empty() {
            name = "[anonymous]".to_string();
        }

        if let Some((start_str, end_str)) = range_str.split_once('-') {
            let start = match u64::from_str_radix(start_str, 16) {
                Ok(v) => v,
                Err(_) => continue,
            };
            let end = match u64::from_str_radix(end_str, 16) {
                Ok(v) => v,
                Err(_) => continue,
            };
            ranges.push(MapRange { start, end, name });
        }
    }
    ranges
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
struct PagemapEntry {
    pfn: u64,
    present: bool,
    swapped: bool,
}

/**
 * Retrieves information from /proc/<pid>/pagemap for a given virtual address.
 */
fn get_pagemap_info(pagemap_file: &File, addr: u64, page_size: usize) -> Option<PagemapEntry> {
    // /proc/<pid>/pagemap contains a 64-bit (8-byte) entry for each virtual page.
    // The offset into the file is (virtual_page_number * 8 bytes).
    let entry_size = std::mem::size_of::<u64>() as u64;
    let offset = (addr / page_size as u64) * entry_size;
    let mut buf = [0u8; 8];
    if pagemap_file.read_exact_at(&mut buf, offset).is_err() {
        return None;
    }
    let entry = u64::from_ne_bytes(buf);
    Some(PagemapEntry {
        // Bit 63: Page is present in RAM
        present: (entry & (1u64 << 63)) != 0,
        // Bit 62: Page is swapped out
        swapped: (entry & (1u64 << 62)) != 0,
        // Bits 0-54: Page Frame Number (PFN), representing the physical page frame address
        pfn: entry & ((1u64 << 55) - 1),
    })
}

#[derive(Default, Debug)]
struct CoWStats {
    total_pages: u64,
    shared_pages: u64, // present, same PFN (Page Frame Number: physical page address)
    cow_pages: u64,    // present, diff PFN (copied but different physical page)
    app_only: u64,
    zygote_only: u64,
    unpopulated: u64,
    app_swapped: u64,
    zygote_swapped: u64,
    pagemap_errors: u64,
    mem_read_errors: u64,
    total_diff_bytes: u64,

    // Histogram
    hist_0: u64, // Redundant CoW
    hist_1_8: u64,
    hist_9_64: u64,
    hist_65_512: u64,
    hist_large: u64,
    hist_full_page: u64,
}

fn print_report(stats: &CoWStats, page_size: usize) {
    let page_size_kb = (page_size / 1024) as u64;
    println!("\n=== Detailed Page Stats (Overlapping VMAs) ===");
    println!(
        "Total pages in overlap: {} ({} KB)",
        stats.total_pages,
        stats.total_pages * page_size_kb
    );
    println!(
        "  Both present, same PFN (shared): {} ({} KB)",
        stats.shared_pages,
        stats.shared_pages * page_size_kb
    );
    println!(
        "  Both present, diff PFN (CoW'ed): {} ({} KB)",
        stats.cow_pages,
        stats.cow_pages * page_size_kb
    );
    println!(
        "  App only present (newly pop.):  {} ({} KB)",
        stats.app_only,
        stats.app_only * page_size_kb
    );
    println!(
        "  Zygote only present:            {} ({} KB)",
        stats.zygote_only,
        stats.zygote_only * page_size_kb
    );
    println!(
        "  Both not present (lazy/unpop):  {} ({} KB)",
        stats.unpopulated,
        stats.unpopulated * page_size_kb
    );
    println!(
        "  App swapped pages:              {} ({} KB)",
        stats.app_swapped,
        stats.app_swapped * page_size_kb
    );
    println!(
        "  Zygote swapped pages:            {} ({} KB)",
        stats.zygote_swapped,
        stats.zygote_swapped * page_size_kb
    );
    println!("  Pagemap read errors:            {}", stats.pagemap_errors);
    if stats.mem_read_errors > 0 {
        println!("  Memory read errors (/proc/mem): {}", stats.mem_read_errors);
    }

    println!("\n=== CoW Page Dirtiness Histogram ===");
    let red_percent = if stats.cow_pages != 0 {
        stats.hist_0 as f64 * 100.0 / stats.cow_pages as f64
    } else {
        0.0
    };
    println!(
        "  0 bytes changed (Redundant CoW): {} ({} KB) - {:.5}%",
        stats.hist_0,
        stats.hist_0 * page_size_kb,
        red_percent
    );
    println!(
        "  1-8 bytes changed:               {} ({} KB)",
        stats.hist_1_8,
        stats.hist_1_8 * page_size_kb
    );
    println!(
        "  9-64 bytes changed:              {} ({} KB)",
        stats.hist_9_64,
        stats.hist_9_64 * page_size_kb
    );
    println!(
        "  65-512 bytes changed:            {} ({} KB)",
        stats.hist_65_512,
        stats.hist_65_512 * page_size_kb
    );
    println!(
        "  513-{} bytes changed:          {} ({} KB)",
        page_size - 1,
        stats.hist_large,
        stats.hist_large * page_size_kb
    );
    println!(
        "  {} bytes changed (Full Rewrite): {} ({} KB)",
        page_size,
        stats.hist_full_page,
        stats.hist_full_page * page_size_kb
    );

    let non_redundant_cow = stats.cow_pages - stats.hist_0;
    if non_redundant_cow > 0 {
        println!(
            "Average changed bytes per non-redundant page: {} bytes / {}",
            stats.total_diff_bytes / non_redundant_cow,
            page_size
        );
    }

    let app_dirty_present = stats.cow_pages + stats.app_only;
    println!("\n=== Roofline Memory Savings Estimates ===");
    println!(
        "App Active Dirty Memory (Present in overlapping VMAs): {} KB",
        app_dirty_present * page_size_kb
    );

    let strict_savings_pct = if app_dirty_present != 0 {
        stats.hist_0 as f64 * 100.0 / app_dirty_present as f64
    } else {
        0.0
    };
    println!(
        "1. Savings from avoiding same-value CoW writes (strict redundant CoW): {} KB ({:.5}% of active dirty)",
        stats.hist_0 * page_size_kb,
        strict_savings_pct
    );

    let savings_64 = (stats.hist_0 + stats.hist_1_8 + stats.hist_9_64) * page_size_kb;
    let savings_64_pct = if app_dirty_present != 0 {
        savings_64 as f64 * 100.0 / app_dirty_present as f64
    } else {
        0.0
    };
    println!(
        "2. Savings if we could avoid CoW for pages with <= 64 bytes changed: {} KB ({:.5}% of active dirty)",
        savings_64, savings_64_pct
    );

    let savings_512 =
        (stats.hist_0 + stats.hist_1_8 + stats.hist_9_64 + stats.hist_65_512) * page_size_kb;
    let savings_512_pct = if app_dirty_present != 0 {
        savings_512 as f64 * 100.0 / app_dirty_present as f64
    } else {
        0.0
    };
    println!(
        "3. Savings if we could avoid CoW for pages with <= 512 bytes changed: {} KB ({:.5}% of active dirty)",
        savings_512, savings_512_pct
    );
}

/// Command line arguments for cow_estimator.
#[derive(Parser, Debug)]
#[command(
    about = "Estimate memory savings from avoiding redundant Copy-on-Write (CoW) page faults."
)]
struct Args {
    /// Zygote process ID
    zygote_pid: i64,

    /// Target application process ID
    app_pid: i64,

    /// Optional path to output map file
    out_map_file: Option<String>,
}

/**
 * Main entry point.
 *
 * Usage: cow_estimator <zygote_pid> <app_pid> [out_map_file]
 */
fn main() {
    let args = Args::parse();
    let zygote_pid = args.zygote_pid;
    let app_pid = args.app_pid;
    let out_map_path = args.out_map_file.as_deref().unwrap_or("");

    println!("Zygote PID: {}, App PID: {}", zygote_pid, app_pid);
    if !out_map_path.is_empty() {
        println!("Output map file: {}", out_map_path);
    }

    // SAFETY: Calling sysconf with _SC_PAGESIZE is safe and thread-safe on Android/Linux systems.
    let page_size = unsafe { libc::sysconf(libc::_SC_PAGESIZE) as usize };
    println!("Detected system page size: {} bytes", page_size);

    let zygote_maps = parse_maps(zygote_pid);
    let app_maps = parse_maps(app_pid);

    let zygote_pagemap = match File::open(format!("/proc/{}/pagemap", zygote_pid)) {
        Ok(f) => f,
        Err(_) => {
            eprintln!("Failed to open Zygote pagemap. Are you root?");
            exit(1);
        }
    };
    let app_pagemap = match File::open(format!("/proc/{}/pagemap", app_pid)) {
        Ok(f) => f,
        Err(_) => {
            eprintln!("Failed to open App pagemap. Are you root?");
            exit(1);
        }
    };
    let zygote_mem = match File::open(format!("/proc/{}/mem", zygote_pid)) {
        Ok(f) => f,
        Err(_) => {
            eprintln!("Failed to open Zygote mem. Are you root?");
            exit(1);
        }
    };
    let app_mem = match File::open(format!("/proc/{}/mem", app_pid)) {
        Ok(f) => f,
        Err(_) => {
            eprintln!("Failed to open App mem. Are you root?");
            exit(1);
        }
    };

    let mut out_map = if !out_map_path.is_empty() {
        match File::create(out_map_path) {
            Ok(f) => Some(BufWriter::new(f)),
            Err(_) => {
                eprintln!("Failed to open output map file: {}", out_map_path);
                None
            }
        }
    } else {
        None
    };

    let mut stats = CoWStats::default();
    let mut zygote_page = vec![0u8; page_size];
    let mut app_page = vec![0u8; page_size];

    for app_range in &app_maps {
        for zygote_range in &zygote_maps {
            let start = max(app_range.start, zygote_range.start);
            let end = min(app_range.end, zygote_range.end);

            if start >= end {
                continue;
            }

            for addr in (start..end).step_by(page_size) {
                stats.total_pages += 1;

                let (z_entry, a_entry) = match (
                    get_pagemap_info(&zygote_pagemap, addr, page_size),
                    get_pagemap_info(&app_pagemap, addr, page_size),
                ) {
                    (Some(z), Some(a)) => (z, a),
                    _ => {
                        stats.pagemap_errors += 1;
                        continue;
                    }
                };

                if z_entry.swapped {
                    stats.zygote_swapped += 1;
                }
                if a_entry.swapped {
                    stats.app_swapped += 1;
                }

                if z_entry.present && a_entry.present {
                    if z_entry.pfn == a_entry.pfn {
                        stats.shared_pages += 1;
                    } else {
                        stats.cow_pages += 1;

                        if zygote_mem.read_exact_at(&mut zygote_page, addr).is_ok()
                            && app_mem.read_exact_at(&mut app_page, addr).is_ok()
                        {
                            let diff_bytes =
                                zygote_page.iter().zip(&app_page).filter(|(z, a)| z != a).count()
                                    as u64;

                            stats.total_diff_bytes += diff_bytes;

                            if let Some(ref mut f) = out_map {
                                let _ = writeln!(f, "0x{:x} {}", addr, diff_bytes);
                            }

                            if diff_bytes == 0 {
                                stats.hist_0 += 1;
                            } else if diff_bytes <= 8 {
                                stats.hist_1_8 += 1;
                            } else if diff_bytes <= 64 {
                                stats.hist_9_64 += 1;
                            } else if diff_bytes <= 512 {
                                stats.hist_65_512 += 1;
                            } else if diff_bytes < page_size as u64 {
                                stats.hist_large += 1;
                            } else {
                                stats.hist_full_page += 1;
                            }
                        } else {
                            stats.mem_read_errors += 1;
                        }
                    }
                } else if a_entry.present && !z_entry.present {
                    stats.app_only += 1;
                } else if z_entry.present && !a_entry.present {
                    stats.zygote_only += 1;
                } else {
                    stats.unpopulated += 1;
                }
            }
        }
    }

    if let Some(ref mut f) = out_map {
        let _ = f.flush();
    }

    print_report(&stats, page_size);
}
