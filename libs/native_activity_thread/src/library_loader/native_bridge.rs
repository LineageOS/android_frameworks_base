//
// Copyright (C) 2026 The Android Open-Source Project
//
// Licensed under the Apache License, Version 2.0 (the "License");
// you may not use this file except in compliance with the License.
// You may obtain a copy of the License at
//
//      http://www.apache.org/licenses/LICENSE-2.0
//
// Unless required by applicable law or agreed to in writing, software
// distributed under the License is distributed on an "AS IS" BASIS,
// WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
// See the License for the specific language governing permissions and
// limitations under the License.

use log::{debug, error, info, warn};
use native_activity_thread_bindgen::{
    InitializeNativeBridge, LoadNativeBridge, NativeBridgeInitialized, NeedsNativeBridge,
    PreInitializeNativeBridge, PreZygoteForkNativeBridge,
};
use rustutils::android::system_properties;
use std::ffi::CString;

/// # Safety
///
/// Users must call this function in a single-threaded process.
pub unsafe fn prefork_native_bridge() {
    // SAFETY: Users ensured that the process is single-threaded.
    unsafe { PreZygoteForkNativeBridge() };
}

pub fn load_native_bridge_library() {
    match system_properties::read("ro.dalvik.vm.native.bridge") {
        Ok(Some(library_name)) => {
            debug!("Native bridge configured: ro.dalvik.vm.native.bridge={}", library_name);
            if library_name.is_empty() {
                warn!("ro.dalvik.vm.native.bridge is not expected to be empty");
                return;
            } else if library_name == "0" {
                // "0" means that native bridge is disabled.
                info!("ro.dalvik.vm.native.bridge is 0. Skip loading libnativebridge.");
                return;
            }

            let library = CString::new(library_name).expect("Invalid library name");
            // SAFETY: Passing a valid C string for `nativeBridge_library_filename`. It's safe to pass
            // the null pointer for `runtime_calbacks`.
            if !unsafe { LoadNativeBridge(library.as_ptr(), std::ptr::null()) } {
                error!("Failed to load libnativebridge");
            }
        }
        Ok(None) => {
            info!("Native bridge is not configured (ro.dalvik.vm.native.bridge is empty)");
        }
        Err(e) => {
            error!("Failed to read ro.dalvik.vm.native.bridge: {:?}", e);
        }
    }
}

pub fn pre_initialize_native_bridge(instruction_set: Option<&str>, app_data_dir: Option<&str>) {
    debug!(
        "pre-initializing native bridge isa: {:?}, app_data_dir: {:?}",
        instruction_set, app_data_dir
    );
    // SAFETY: This function safely returns a boolean state from the native library.
    if unsafe { NativeBridgeInitialized() } {
        // This process is forked from an app zygote. Skip re-initializing the library.
        return;
    }
    if let Some(instruction_set) = instruction_set {
        let isa = CString::new(instruction_set).expect("Invalid instruction set");
        // SAFETY: Passing a valid C string for `instruction_set`.
        if !unsafe { NeedsNativeBridge(isa.as_ptr()) } {
            debug!("Don't need to initialize native bridge");
            return;
        }

        if let Some(app_data_dir) = app_data_dir {
            let dir = CString::new(app_data_dir).expect("Invalid application data directory");
            // SAFETY: Passing valid C strings.
            if !unsafe { PreInitializeNativeBridge(dir.as_ptr(), isa.as_ptr()) } {
                error!("Failed to pre-initialize native bridge");
            }
        }
    }
}

pub fn initialize_native_bridge(instruction_set: Option<&str>) {
    debug!("Initializing native bridge isa: {:?}", instruction_set);
    // SAFETY: This function safely returns a boolean state from the native library.
    if unsafe { NativeBridgeInitialized() } {
        info!("Native bridge already initialized, skipping initialization");
        return;
    }
    if let Some(instruction_set) = instruction_set {
        let isa = CString::new(instruction_set).expect("Invalid instruction set");
        // SAFETY: Passing a valid C string for `instruction_set`.
        if !unsafe { NeedsNativeBridge(isa.as_ptr()) } {
            debug!("Don't need to initialize native bridge");
            return;
        }

        // SAFETY: Passing a valid C string for `instruction_set`. It's safe to pass the null
        // pointer for `env`.
        if unsafe { InitializeNativeBridge(std::ptr::null_mut(), isa.as_ptr()) } {
            debug!("Succeeded to initialize native bridge");
        } else {
            error!("Failed to initialize native bridge");
        }
    }
}
