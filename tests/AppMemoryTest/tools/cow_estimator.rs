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

use std::{
    cmp::{max, min},
    fmt::Display,
    fs::File,
    io::{BufRead, BufReader, BufWriter, Write},
    os::unix::fs::FileExt,
    path::PathBuf,
};

use clap::Parser;
use itertools::Itertools;

#[derive(Debug, Clone)]
struct MapRange {
    start: u64,
    end: u64,
    name: String,
}

impl MapRange {
    fn intersect(&self, other: &MapRange) -> Option<MapRange> {
        let start = max(self.start, other.start);
        let end = min(self.end, other.end);

        if start < end { Some(MapRange { start, end, name: self.name.clone() }) } else { None }
    }

    fn step_by(&self, step: usize) -> std::iter::StepBy<std::ops::Range<u64>> {
        (self.start..self.end).step_by(step)
    }
}

/// Parses VMA lines from a BufRead source (such as /proc/<pid>/maps).
fn parse_maps_from_reader<R: BufRead>(reader: R) -> Vec<MapRange> {
    let field_splitter = regex::Regex::new(r"\s+").unwrap();

    reader
        .lines()
        .map_while(Result::ok)
        .filter_map(|line| {
            // /proc/<pid>/maps format is typically:
            //   address           perms offset  dev   inode      pathname
            // e.g.:
            //   7f00123000-7f00124000 r-xp 00000000 08:01 123456     /system/lib64/libc.so
            //   7f00124000-7f00125000 rw-p 00001000 00:00 0          [anonymous]
            let fields: Vec<&str> = field_splitter.splitn(line.trim(), 6).collect();

            // fields[0]: Virtual address range (start-end)
            if fields.len() >= 5
                && let Some((start_str, end_str)) = fields[0].split_once('-')
            {
                match (u64::from_str_radix(start_str, 16), u64::from_str_radix(end_str, 16)) {
                    (Ok(start), Ok(end)) => {
                        Some(MapRange {
                            start,
                            end,

                            // fields[5]: Optional VMA pathname or label (e.g. "/system/lib64/libc.so", "[stack]")
                            name: fields.get(5).unwrap_or(&"[anonymous]").to_string(),
                        })
                    }
                    _ => None,
                }
            } else {
                None
            }
        })
        .collect()
}

/// Parses the /proc/<pid>/maps file to identify virtual memory areas (VMAs)
/// mapped in the address space of a process.  Because the kernel prints the
/// memory regions in sorted order this function's output is also sorted.
fn parse_maps(pid: i64) -> Vec<MapRange> {
    let file = File::open(std::format!("/proc/{}/maps", pid))
        .unwrap_or_else(|e| panic!("Failed to open maps for PID {pid}: {e}"));
    parse_maps_from_reader(BufReader::new(file))
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
struct PagemapEntry {
    pfn: u64,
    present: bool,
    swapped: bool,
}

/// Retrieves information from /proc/<pid>/pagemap for a given virtual address.
fn get_pagemap_info(pagemap_file: &File, addr: u64, page_size: usize) -> Option<PagemapEntry> {
    // /proc/<pid>/pagemap contains a 64-bit (8-byte) entry for each virtual page.
    // The offset into the file is (virtual_page_number * 8 bytes).
    let entry_size = std::mem::size_of::<u64>() as u64;
    let offset = (addr / page_size as u64) * entry_size;

    let mut buf = [0u8; 8];
    pagemap_file.read_exact_at(&mut buf, offset).ok().map(|_| {
        let entry = u64::from_ne_bytes(buf);
        PagemapEntry {
            // Bit 63: Page is present in RAM
            present: (entry & (1u64 << 63)) != 0,
            // Bit 62: Page is swapped out
            swapped: (entry & (1u64 << 62)) != 0,
            // Bits 0-54: Page Frame Number (PFN), representing the physical page frame address
            pfn: entry & ((1u64 << 55) - 1),
        }
    })
}

#[derive(Default, Debug)]
struct CoWStats {
    // Parameters
    page_size: usize,
    zygote_pid: i64,
    app_pid: i64,

    // Stats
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

impl CoWStats {
    fn new(zygote_pid: i64, app_pid: i64) -> Self {
        // SAFETY: Calling sysconf with _SC_PAGESIZE is safe and thread-safe on Android/Linux systems.
        let page_size = unsafe { libc::sysconf(libc::_SC_PAGESIZE) as usize };
        println!("Detected system page size: {} bytes", page_size);

        Self { page_size, zygote_pid, app_pid, ..Default::default() }
    }

    fn compute_diff_bytes(zygote_page: &[u8], app_page: &[u8]) -> usize {
        zygote_page.iter().zip(app_page).filter(|(z, a)| z != a).count()
    }

    fn record_cow_entry(&mut self, addr: u64, diff_bytes: usize, writer: Option<&mut impl Write>) {
        self.total_diff_bytes += diff_bytes as u64;

        if let Some(writer) = writer {
            writer.write_all(format!("0x{:x} {}\n", addr, diff_bytes).as_bytes()).unwrap();
        }

        match diff_bytes {
            0 => self.hist_0 += 1,
            1..=8 => self.hist_1_8 += 1,
            9..=64 => self.hist_9_64 += 1,
            65..=512 => self.hist_65_512 += 1,
            _ if diff_bytes < self.page_size => self.hist_large += 1,
            _ => self.hist_full_page += 1,
        }
    }

    fn update(&mut self, addresses: impl Iterator<Item = u64>, mut writer: Option<impl Write>) {
        let zygote_pagemap = File::open(format!("/proc/{}/pagemap", self.zygote_pid))
            .expect("Failed to open Zygote pagemap. Are you root?");
        let app_pagemap = File::open(format!("/proc/{}/pagemap", self.app_pid))
            .expect("Failed to open App pagemap. Are you root?");
        let zygote_mem = File::open(format!("/proc/{}/mem", self.zygote_pid))
            .expect("Failed to open Zygote mem. Are you root?");
        let app_mem = File::open(format!("/proc/{}/mem", self.app_pid))
            .expect("Failed to open App mem. Are you root?");

        let mut zygote_page: Vec<u8> = vec![0u8; self.page_size];
        let mut app_page: Vec<u8> = vec![0u8; self.page_size];

        for addr in addresses {
            self.total_pages += 1;

            let (z_entry, a_entry) = match (
                get_pagemap_info(&zygote_pagemap, addr, self.page_size),
                get_pagemap_info(&app_pagemap, addr, self.page_size),
            ) {
                (Some(z), Some(a)) => (z, a),
                _ => {
                    self.pagemap_errors += 1;
                    continue;
                }
            };

            if z_entry.swapped {
                self.zygote_swapped += 1;
            }
            if a_entry.swapped {
                self.app_swapped += 1;
            }

            if z_entry.present && a_entry.present {
                if z_entry.pfn == a_entry.pfn {
                    self.shared_pages += 1;
                } else {
                    self.cow_pages += 1;

                    if zygote_mem.read_exact_at(&mut zygote_page, addr).is_ok()
                        && app_mem.read_exact_at(&mut app_page, addr).is_ok()
                    {
                        let diff_bytes = Self::compute_diff_bytes(&zygote_page, &app_page);
                        self.record_cow_entry(addr, diff_bytes, writer.as_mut());
                    } else {
                        self.mem_read_errors += 1;
                    }
                }
            } else if a_entry.present && !z_entry.present {
                self.app_only += 1;
            } else if z_entry.present && !a_entry.present {
                self.zygote_only += 1;
            } else {
                self.unpopulated += 1;
            }
        }
    }
}

impl Display for CoWStats {
    fn fmt(&self, f: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
        let page_size_kb = (self.page_size / 1024) as u64;
        writeln!(f, "\n=== Detailed Page Stats (Overlapping VMAs) ===")?;
        writeln!(
            f,
            "Total pages in overlap: {} ({} KB)",
            self.total_pages,
            self.total_pages * page_size_kb
        )?;
        writeln!(
            f,
            "  Both present, same PFN (shared): {} ({} KB)",
            self.shared_pages,
            self.shared_pages * page_size_kb
        )?;
        writeln!(
            f,
            "  Both present, diff PFN (CoW'ed): {} ({} KB)",
            self.cow_pages,
            self.cow_pages * page_size_kb
        )?;
        writeln!(
            f,
            "  App only present (newly pop.):  {} ({} KB)",
            self.app_only,
            self.app_only * page_size_kb
        )?;
        writeln!(
            f,
            "  Zygote only present:            {} ({} KB)",
            self.zygote_only,
            self.zygote_only * page_size_kb
        )?;
        writeln!(
            f,
            "  Both not present (lazy/unpop):  {} ({} KB)",
            self.unpopulated,
            self.unpopulated * page_size_kb
        )?;
        writeln!(
            f,
            "  App swapped pages:              {} ({} KB)",
            self.app_swapped,
            self.app_swapped * page_size_kb
        )?;
        writeln!(
            f,
            "  Zygote swapped pages:            {} ({} KB)",
            self.zygote_swapped,
            self.zygote_swapped * page_size_kb
        )?;
        writeln!(f, "  Pagemap read errors:            {}", self.pagemap_errors)?;
        if self.mem_read_errors > 0 {
            writeln!(f, "  Memory read errors (/proc/mem): {}", self.mem_read_errors)?;
        }

        writeln!(f, "\n=== CoW Page Dirtiness Histogram ===")?;
        let red_percent = if self.cow_pages != 0 {
            self.hist_0 as f64 * 100.0 / self.cow_pages as f64
        } else {
            0.0
        };
        writeln!(
            f,
            "  0 bytes changed (Redundant CoW): {} ({} KB) - {:.5}%",
            self.hist_0,
            self.hist_0 * page_size_kb,
            red_percent
        )?;
        writeln!(
            f,
            "  1-8 bytes changed:               {} ({} KB)",
            self.hist_1_8,
            self.hist_1_8 * page_size_kb
        )?;
        writeln!(
            f,
            "  9-64 bytes changed:              {} ({} KB)",
            self.hist_9_64,
            self.hist_9_64 * page_size_kb
        )?;
        writeln!(
            f,
            "  65-512 bytes changed:            {} ({} KB)",
            self.hist_65_512,
            self.hist_65_512 * page_size_kb
        )?;
        writeln!(
            f,
            "  513-{} bytes changed:          {} ({} KB)",
            self.page_size - 1,
            self.hist_large,
            self.hist_large * page_size_kb
        )?;
        writeln!(
            f,
            "  {} bytes changed (Full Rewrite): {} ({} KB)",
            self.page_size,
            self.hist_full_page,
            self.hist_full_page * page_size_kb
        )?;

        let non_redundant_cow = self.cow_pages - self.hist_0;
        if non_redundant_cow > 0 {
            writeln!(
                f,
                "Average changed bytes per non-redundant page: {} bytes / {}",
                self.total_diff_bytes / non_redundant_cow,
                self.page_size
            )?;
        }

        let app_dirty_present = self.cow_pages + self.app_only;
        writeln!(f, "\n=== Roofline Memory Savings Estimates ===")?;
        writeln!(
            f,
            "App Active Dirty Memory (Present in overlapping VMAs): {} KB",
            app_dirty_present * page_size_kb
        )?;

        let strict_savings_pct = if app_dirty_present != 0 {
            self.hist_0 as f64 * 100.0 / app_dirty_present as f64
        } else {
            0.0
        };
        writeln!(
            f,
            "1. Savings from avoiding same-value CoW writes (strict redundant CoW): {} KB ({:.5}% of active dirty)",
            self.hist_0 * page_size_kb,
            strict_savings_pct
        )?;

        let savings_64 = (self.hist_0 + self.hist_1_8 + self.hist_9_64) * page_size_kb;
        let savings_64_pct = if app_dirty_present != 0 {
            savings_64 as f64 * 100.0 / app_dirty_present as f64
        } else {
            0.0
        };
        writeln!(
            f,
            "2. Savings if we could avoid CoW for pages with <= 64 bytes changed: {} KB ({:.5}% of active dirty)",
            savings_64, savings_64_pct
        )?;

        let savings_512 =
            (self.hist_0 + self.hist_1_8 + self.hist_9_64 + self.hist_65_512) * page_size_kb;
        let savings_512_pct = if app_dirty_present != 0 {
            savings_512 as f64 * 100.0 / app_dirty_present as f64
        } else {
            0.0
        };
        writeln!(
            f,
            "3. Savings if we could avoid CoW for pages with <= 512 bytes changed: {} KB ({:.5}% of active dirty)",
            savings_512, savings_512_pct
        )?;

        Ok(())
    }
}

/// Command line arguments for cow_estimator.
#[derive(Parser, Debug)]
#[command(
    about = "Estimate memory savings from avoiding redundant Copy-on-Write (CoW) page faults."
)]
struct Config {
    /// Zygote process ID
    zygote_pid: i64,

    /// Target application process ID
    app_pid: i64,

    /// Optional path to output map file
    out_map_path: Option<PathBuf>,
}

impl Config {
    fn map_writer(&self) -> Option<BufWriter<File>> {
        if let Some(path) = &self.out_map_path {
            match File::create(path) {
                Ok(file) => Some(BufWriter::new(file)),
                Err(e) => {
                    println!("Failed to create output map file {}: {e}", path.as_path().display());
                    None
                }
            }
        } else {
            None
        }
    }
}

impl Display for Config {
    fn fmt(&self, f: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
        write!(
            f,
            "Zygote PID: {}, App PID: {}, Out Map Path: {:?}",
            self.zygote_pid, self.app_pid, self.out_map_path
        )
    }
}

/// Main entry point.
///
/// Usage: cow_estimator <zygote_pid> <app_pid> [out_map_file]
fn main() {
    let config = Config::parse();
    println!("{config}");

    let zygote_maps = parse_maps(config.zygote_pid);
    let app_maps = parse_maps(config.app_pid);

    let mut stats = CoWStats::new(config.zygote_pid, config.app_pid);
    let page_size = stats.page_size;
    let overlapping_pages = app_maps
        .iter()
        .cartesian_product(zygote_maps.iter())
        .filter_map(|(app_range, zygote_range)| app_range.intersect(zygote_range))
        .flat_map(|range| range.step_by(page_size));
    stats.update(overlapping_pages, config.map_writer());

    println!("{stats}");
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn test_compute_diff_bytes() {
        let zygote_page = vec![0u8; 4096];
        let mut app_page = vec![0u8; 4096];
        app_page[10] = 0xAA;
        app_page[20] = 0xBB;
        assert_eq!(CoWStats::compute_diff_bytes(&zygote_page, &app_page), 2);
    }

    #[test]
    fn test_record_cow_entry_output_and_histogram() {
        let mut stats = CoWStats { page_size: 4096, ..Default::default() };
        let mut buffer = Vec::new();

        stats.record_cow_entry(0x7f00123000, 4, Some(&mut buffer));
        stats.record_cow_entry(0x7f00124000, 0, Some(&mut buffer));

        let output = String::from_utf8(buffer).unwrap();
        assert_eq!(output, "0x7f00123000 4\n0x7f00124000 0\n");

        assert_eq!(stats.hist_1_8, 1);
        assert_eq!(stats.hist_0, 1);
        assert_eq!(stats.total_diff_bytes, 4);
    }

    #[test]
    fn test_parse_maps_from_reader() {
        let maps_data = "7f00123000-7f00124000 r-xp 00000000 08:01 123456 /system/lib64/libc.so\n\
             7f00124000-7f00125000 rw-p 00001000 00:00 0      [anonymous]\n";

        let ranges = parse_maps_from_reader(BufReader::new(maps_data.as_bytes()));
        assert_eq!(ranges.len(), 2);
        assert_eq!(ranges[0].start, 0x7f00123000);
        assert_eq!(ranges[0].end, 0x7f00124000);
        assert_eq!(ranges[0].name, "/system/lib64/libc.so");
        assert_eq!(ranges[1].start, 0x7f00124000);
        assert_eq!(ranges[1].end, 0x7f00125000);
        assert_eq!(ranges[1].name, "[anonymous]");
    }

    #[test]
    fn test_map_range_intersect_differing_names() {
        let range1 = MapRange {
            start: 0x7f00123000,
            end: 0x7f00125000,
            name: "/system/lib64/libc.so".to_string(),
        };
        let range2 =
            MapRange { start: 0x7f00124000, end: 0x7f00126000, name: "[anonymous]".to_string() };

        let intersection = range1.intersect(&range2).unwrap();
        assert_eq!(intersection.start, 0x7f00124000);
        assert_eq!(intersection.end, 0x7f00125000);
    }
}
