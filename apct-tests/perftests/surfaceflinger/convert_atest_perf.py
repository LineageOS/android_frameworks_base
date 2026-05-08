#!/usr/bin/env python3
import os
import sys
import subprocess
import getpass
import shutil
from pathlib import Path
from typing import List, Optional, Set

# Check for protobuf dependency
try:
    import google.protobuf
except ImportError:
    print(
        "Error: Protobuf Python library not found.\n"
        "Run these commands to set up a local virtual environment:\n"
        "  python3 -m venv .venv\n"
        "  source .venv/bin/activate\n"
        "  pip install protobuf==4.21",
        file=sys.stderr,
    )
    sys.exit(1)

def get_latest_atest_dir() -> Optional[Path]:
    username = getpass.getuser()
    base_dir = Path(f"/tmp/atest_result_{username}")
    latest_link = base_dir / "LATEST"
    if latest_link.exists():
        return latest_link.resolve()

    print(
        f"Error: LATEST symlink not found in {base_dir}.\n"
        "You might not have run atest recently.\n"
        "Alternatively, you can pass a specific directory path to convert:\n"
        f"  python3 {sys.argv[0]} /path/to/result_dir",
        file=sys.stderr,
    )
    return None

def get_simpleperf_scripts_dir() -> Optional[Path]:
    top = os.environ.get('ANDROID_BUILD_TOP')
    if top:
        top_path = Path(top)
        scripts_dir = top_path / 'system/extras/simpleperf/scripts'
        if (scripts_dir / 'pprof_proto_generator.py').exists():
            return scripts_dir
    return None

def main() -> None:
    if len(sys.argv) > 1:
        target_dir = Path(sys.argv[1])
    else:
        target_dir = get_latest_atest_dir()
        if not target_dir:
            sys.exit(1)

    print(f"Target directory: {target_dir}")

    scripts_dir = get_simpleperf_scripts_dir()
    if not scripts_dir:
        print(
            "Error: ANDROID_BUILD_TOP is not set or invalid simpleperf path.\n"
            "Please run: source build/envsetup.sh && lunch <target>",
            file=sys.stderr,
        )
        sys.exit(1)
    print(f"Simpleperf scripts directory: {scripts_dir}")

    builder_path = scripts_dir / 'binary_cache_builder.py'
    generator_path = scripts_dir / 'pprof_proto_generator.py'

    product_out = os.environ.get('ANDROID_PRODUCT_OUT')
    symbols_dir: Optional[Path] = None
    if product_out:
        symbols_dir = Path(product_out) / 'symbols'
        if not symbols_dir.exists():
            symbols_dir = None
            print(f"Warning: ANDROID_PRODUCT_OUT is set but symbols dir {Path(product_out) / 'symbols'} does not exist.", file=sys.stderr)

    if not symbols_dir:
        print(
            "Warning: ANDROID_PRODUCT_OUT not set or symbols not found. Debug "
            "symbols might be missing in the output profile.\n"
            "Suggest sourcing build/envsetup.sh and lunching your target first.",
            file=sys.stderr,
        )
    else:
        print(f"Using symbols directory: {symbols_dir}")

    # Find all .data files recursively
    data_files: List[Path] = list(target_dir.rglob('*.data'))

    if not data_files:
        print("No .data files found.", file=sys.stderr)
        return

    print(f"Found {len(data_files)} .data file(s) to convert.")

    original_cwd = Path.cwd()

    processed_dirs: Set[Path] = set()
    built_dirs: Set[Path] = set()
    try:
        for df_path in data_files:
            df_dir = df_path.parent
            processed_dirs.add(df_dir)
            df_name = df_path.name
            output_name = df_path.stem + '.profile'
            output_path = df_dir / output_name

            print(f"\nProcessing: {df_name} in {df_dir}")

            # Change CWD to the directory of the data file so binary_cache is created there
            os.chdir(df_dir)

            # 1. Build binary cache if symbols available (only once per directory)
            if symbols_dir and df_dir not in built_dirs:
                print(f"Building binary cache for debug symbols in: {df_dir / 'binary_cache'}...")
                build_cache_cmd = [sys.executable, str(builder_path), '-i', df_name, '-lib', str(symbols_dir), '--disable_adb_root']
                try:
                    subprocess.run(build_cache_cmd, check=True, stdout=subprocess.DEVNULL, stderr=subprocess.PIPE)
                    built_dirs.add(df_dir)
                except subprocess.CalledProcessError as e:
                    print(f"Warning: binary_cache_builder failed: {e.stderr.decode().strip()}", file=sys.stderr)

            # 2. Generate pprof profile
            print("Generating pprof profile...")
            gen_profile_cmd = [sys.executable, str(generator_path), '-i', df_name, '-o', output_name]
            try:
                subprocess.run(gen_profile_cmd, check=True, stdout=subprocess.DEVNULL, stderr=subprocess.PIPE)
                print(f"Generated: {output_path}")
            except subprocess.CalledProcessError as e:
                print(f"Error: pprof_proto_generator failed: {e.stderr.decode().strip()}", file=sys.stderr)
    finally:
        # Clean up binary_cache if it was created
        for d in processed_dirs:
            cache_dir = d / 'binary_cache'
            if cache_dir.exists():
                shutil.rmtree(cache_dir)
        os.chdir(original_cwd)

    print("\nFinished processing.")

if __name__ == '__main__':
    main()
