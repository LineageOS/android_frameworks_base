//
// Copyright (C) 2025 The Android Open-Source Project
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

use anyhow::{Context, Result, bail};
use libc::{RTLD_GLOBAL, RTLD_LOCAL, RTLD_NOW, dlopen};
use log::{debug, warn};
use native_activity_thread_bindgen::{
    ANDROID_NAMESPACE_TYPE_EXEMPT_LIST_ENABLED, ANDROID_NAMESPACE_TYPE_ISOLATED,
    ANDROID_NAMESPACE_TYPE_SHARED, NativeBridgeLoadLibraryExt,
};
use native_activity_thread_statslog::native_relro_reservation_reported::NativeRelroReservationReported;
use nix::{
    fcntl::{OFlag, open},
    sys::{mman, stat::Mode},
};
use std::{
    ffi::c_void,
    num::NonZeroUsize,
    os::fd::OwnedFd,
    ptr::NonNull,
    sync::{Mutex, Once, OnceLock},
};

mod namespace;
mod native_bridge;
mod public_libraries;
mod utils;
#[cfg(test)]
mod utils_tests;

pub use namespace::{LinkerNamespace, NamespaceType, last_dl_error};
pub use native_bridge::{
    initialize_native_bridge, load_native_bridge_library, native_bridge_initialized,
    pre_initialize_native_bridge, prefork_native_bridge,
};

use crate::library_loader::utils::*;

/// Information about the reserved memory region for the RELRO sharing.
#[derive(Debug)]
pub struct RelroInfo {
    /// The address of the reserved memory region.
    pub reserved_addr: *mut c_void,
    /// The size of the reserved memory region.
    pub reserved_size: usize,
    /// The file descriptor of the RELRO file.
    pub fd: OwnedFd,
}

impl RelroInfo {
    /// Creates a new `RelroInfo` assuming [reserved_addr, reserved_addr + reserved_size) is
    /// reserved for the shared library in the system server, and the RELRO region is written out to
    /// `relro_path`.
    pub fn new(
        reserved_addr: NonZeroUsize,
        reserved_size: NonZeroUsize,
        relro_path: &str,
    ) -> Result<Self> {
        let fd = open(relro_path, OFlag::O_RDONLY, Mode::empty())
            .with_context(|| format!("Failed to open relro file {}", relro_path))?;

        // SAFETY: mmap is safe to call with valid parameters.
        let mmap_result = unsafe {
            mman::mmap_anonymous(
                Some(reserved_addr),
                reserved_size,
                mman::ProtFlags::PROT_NONE,
                // TODO: Replace with MAP_FIXED_NOREPLACE once it is enabled for Android.
                // MAP_FIXED_NOREPLACE is 0x100000.
                // https://docs.rs/libc/0.2.185/src/libc/unix/linux_like/linux_l4re_shared.rs.html
                mman::MapFlags::MAP_PRIVATE | mman::MapFlags::from_bits_retain(0x100000),
            )
        };

        let success = mmap_result.is_ok();
        let errno_value = match &mmap_result {
            Ok(_) => 0,
            Err(e) => *e as i32,
        };

        let atom = NativeRelroReservationReported {
            success,
            errno_value,
            reserved_size: reserved_size.get() as i64,
        };
        if let Err(err) = atom.stats_write() {
            warn!("Failed to log NativeRelroReservationReported: {}", err);
        }

        let addr = mmap_result.with_context(|| {
            format!(
                "Failed to reserve address space at {:#x} with size {}",
                reserved_addr, reserved_size
            )
        })?;

        Ok(Self { reserved_addr: addr.as_ptr(), reserved_size: reserved_size.get(), fd })
    }
}

const SHARED_NAMESPACE_SUFFIX: &str = "-shared";
const ALWAYS_PERMITTED_DIRECTORIES: &str = "/data:/mnt/expand";

/// NamespaceFactory creates linker namespaces.
pub struct NamespaceFactory {
    // Used to assign a serial number to each namespace name to make it unique.
    serial: u32,
}

static NAMESPACE_FACTORY: OnceLock<Mutex<NamespaceFactory>> = OnceLock::new();

impl NamespaceFactory {
    fn new() -> Mutex<Self> {
        Mutex::new(Self { serial: 0 })
    }

    /// Ensure the denylist is loaded, which overrides unsupported NDK APIs with abort().
    /// It does so by RTLD_GLOBAL, DF_1_GLOBAL and ELF symbol interposition.
    fn load_denylist_once() {
        static LOAD_DENYLIST_ONCE: Once = Once::new();
        LOAD_DENYLIST_ONCE.call_once(|| {
            let ns_type = if native_bridge_initialized() {
                NamespaceType::Bridged
            } else {
                NamespaceType::Native
            };
            let library_handle = match ns_type {
                NamespaceType::Native => {
                    // SAFETY: `libandroid_native_denylist.so` is a system library, and
                    //         remains loaded for the lifetime of the process.
                    unsafe {
                        dlopen(c"libandroid_native_denylist.so".as_ptr(), RTLD_GLOBAL | RTLD_NOW)
                    }
                }
                NamespaceType::Bridged => {
                    // SAFETY: `libandroid_native_denylist.so` is a system library, and
                    //         remains loaded for the lifetime of the process.
                    //         We pass `ns = null_mut()` to load it into the default guest namespace.
                    unsafe {
                        NativeBridgeLoadLibraryExt(
                            c"libandroid_native_denylist.so".as_ptr(),
                            RTLD_GLOBAL | RTLD_NOW,
                            std::ptr::null_mut(),
                        )
                    }
                }
            };

            if library_handle.is_null() {
                panic!("Failed to preload the denylist library: {}", last_dl_error(ns_type));
            }
        });
    }

    /// Create a linker namespace. Basically this is equivalent to `LibraryNamespaces::Create` in
    /// art/libnativeloader.
    pub fn create_linker_namespace(
        target_sdk_version: i32,
        is_shared: bool,
        dex_paths: &str,
        library_paths: &str,
        permitted_libs_dir: &str,
        uses_library_list: &str,
    ) -> Result<LinkerNamespace> {
        Self::load_denylist_once();

        let api_domain = ApiDomain::try_from_path_list(dex_paths)?;
        let mut final_library_path = vec![library_paths.to_string()];
        let mut permitted_path = vec![ALWAYS_PERMITTED_DIRECTORIES.to_string()];
        if !permitted_libs_dir.is_empty() {
            permitted_path.push(permitted_libs_dir.to_string());
        }
        let mut namespace_name_prefix = ApiDomain::Default.namespace_name_prefix();
        let mut unbundled_app_domain = ApiDomain::Default;
        let mut api_domain_msg = ApiDomain::Default.message().to_string();

        if !is_shared {
            unbundled_app_domain = api_domain;
            api_domain_msg = format!("unbundled {}", api_domain.message());
            if let Some(library_path) = api_domain.library_path() {
                final_library_path.push(library_path.to_string());
                permitted_path.push(library_path.to_string());
            }
            namespace_name_prefix = api_domain.namespace_name_prefix();
        }

        let mut namespace_name = namespace_name_prefix.to_string();
        if is_shared {
            namespace_name.push_str(SHARED_NAMESPACE_SUFFIX);
        }

        let mut factory = NAMESPACE_FACTORY.get_or_init(Self::new).lock().unwrap();
        namespace_name = format!("{}-{}", namespace_name, factory.serial);

        debug!(
            "Configuring namespace '{}' for {}. target_sdk={}, api_domain: {:?}, is_shared: {}, uses_libraries='{}', library_path='{:?}', permitted_path='{:?}'",
            namespace_name,
            api_domain_msg,
            target_sdk_version,
            api_domain,
            is_shared,
            uses_library_list,
            final_library_path,
            permitted_path
        );
        let uses_libraries: Vec<&str> = uses_library_list.split(':').collect();

        let mut ns_flags = ANDROID_NAMESPACE_TYPE_ISOLATED as u64;
        if is_shared {
            ns_flags |= ANDROID_NAMESPACE_TYPE_SHARED as u64;
        }
        if target_sdk_version < 24 {
            ns_flags |= ANDROID_NAMESPACE_TYPE_EXEMPT_LIST_ENABLED as u64;
        }

        let app_ns = LinkerNamespace::create(
            namespace_name,
            &final_library_path.join(":"),
            &permitted_path.join(":"),
            None,
            ns_flags,
        )?;

        app_ns
            .link_public_libraries(api_domain, is_shared, target_sdk_version, &uses_libraries)
            .context("Failed to link public libraries")?;

        app_ns.link_apex_public_libraries().context("Failed to link apex public libraries")?;

        app_ns
            .link_apex_vendor_public_libraries(target_sdk_version, &uses_libraries)
            .context("Failed to link apex vendor public libraries")?;

        app_ns
            .link_vndksp_libraries(unbundled_app_domain)
            .context("Failed to link vndksp libraries")?;

        app_ns
            .link_vendor_public_libraries(target_sdk_version, &uses_libraries)
            .context("Failed to link vendor public libraries")?;

        app_ns
            .link_product_public_libraries(target_sdk_version, &uses_libraries)
            .context("Failed to link product public libraries")?;

        if let Some(new_serial) = factory.serial.checked_add(1) {
            factory.serial = new_serial;
        } else {
            bail!("too many namespaces were created");
        }

        Ok(app_ns)
    }
}

/// LoadedLibrary represents a library loaded to the memory space of the process.
pub struct LoadedLibrary {
    library_handle: NonNull<c_void>,
    namespace: LinkerNamespace,
}

// SAFETY: dlopen(3) is thread-safe (https://man7.org/linux/man-pages/man3/dlopen.3.html)
unsafe impl Send for LoadedLibrary {}
// SAFETY: dlopen(3) is thread-safe (https://man7.org/linux/man-pages/man3/dlopen.3.html)
unsafe impl Sync for LoadedLibrary {}

impl LoadedLibrary {
    /// Load a library to the process memory space.
    ///
    /// # Safety
    ///
    /// Users must ensure that the initialization and termination routines of the library are safe.
    pub unsafe fn new(
        library_name: &str,
        namespace: &LinkerNamespace,
        relro_info: Option<&RelroInfo>,
    ) -> Result<Self> {
        // SAFETY: The caller ensured that the library is safe to be loaded.
        let library_handle =
            unsafe { namespace.load_library(library_name, RTLD_LOCAL, relro_info)? };

        Ok(Self { library_handle, namespace: namespace.clone() })
    }

    pub fn find_symbol(&self, symbol_name: &str, signature: &str) -> Result<NonNull<c_void>> {
        self.namespace
            .find_symbol(self.library_handle, symbol_name, signature)
            .context(format!("Failed to find the symbol {}", symbol_name))
    }
}

impl Drop for LoadedLibrary {
    fn drop(&mut self) {
        self.namespace.unload_library(self.library_handle);
    }
}
