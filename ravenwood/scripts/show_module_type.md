# show_module_type.py

## Overview

`show_module_type.py` is a high-performance utility designed to extract the `module_type` field for a specific module from large Soong dependency JSON files (e.g., `out/soong/module_bp_java_deps.json`).

The script is robust against any JSON formatting (formatted, unformatted, or minified) and is specifically optimized for files exceeding 1 million lines, where standard JSON parsing or even simple line-by-line string iteration would be too slow or memory-intensive.

## Caveats

This script only works on specific soong module types -- typically what's related to
Java -- because only those module types write to `module_bp_java_deps.json`.

Also, this command is pretty much vibe-coded for performance (so it's faster than `jq`)
but it might have bugs.

For those reasons, we do not recommend using it outside of this directory.

## Usage

```bash
./show_module_type.py <path_to_json_file> <module_name>
```

### Example

```bash
./show_module_type.py out/soong/module_bp_java_deps.json "zygote_statslog.rs"
# Output: genrule
```

## Performance Optimizations & Robustness

To achieve maximum lookup speed and reliability on massive datasets, this script employs the following strategies:

1.  **Memory Mapping (`mmap`)**: Instead of reading the file into memory or iterating over lines as strings, the script uses `mmap` to map the file into the process's address space. This allows the OS to handle paging efficiently and enables direct byte-level searching.
2.  **Byte-Level Search**: Using `mm.find()`, the script scans the file at the byte level for the target key. This bypasses the overhead of Python's string object creation and decoding for every line in the file.
3.  **Format Agnostic Matching**: The script uses regex look-ahead after locating the key to handle variations in whitespace around `:` and `{`. This makes it robust against both pretty-printed and minified JSON.
4.  **Localized Extraction**: Once the target module key and its object start are located, the script only scans a small localized chunk (approx. 32KB) to extract the `module_type` value.
5.  **JSON-Compliant Key Matching**: The target module name is escaped using `json.dumps` before searching, ensuring robust matching for keys containing special characters or quotes.


## Performance Benchmark

On a typical `module_bp_java_deps.json` with >1,000,000 lines, the script can locate and extract the very last entry in approximately **0.05 seconds**.

## Testing

When making changes to this script, make sure `./is-ravenwood-test_test.sh` passes.
