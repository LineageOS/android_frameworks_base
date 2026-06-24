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

use anyhow::{Context, Result, anyhow, bail};
use libc::{dlclose, dlsym};
use native_activity_thread_bindgen::{
    ANDROID_DLEXT_RESERVED_ADDRESS, ANDROID_DLEXT_RESERVED_ADDRESS_RECURSIVE,
    ANDROID_DLEXT_USE_NAMESPACE, ANDROID_DLEXT_USE_RELRO, NativeBridgeCreateNamespace,
    NativeBridgeGetError, NativeBridgeGetExportedNamespace, NativeBridgeGetTrampolineGeneric,
    NativeBridgeIsPathSupported, NativeBridgeLinkNamespaces, NativeBridgeLoadLibraryExt,
    NativeBridgeUnloadLibrary, android_create_namespace, android_dlextinfo, android_dlopen_ext,
    android_get_exported_namespace, android_link_namespaces, android_namespace_t,
    native_bridge_namespace_t,
};
use std::{
    ffi::{CStr, CString, c_int, c_void},
    os::fd::AsRawFd,
    ptr::NonNull,
    sync::{Arc, OnceLock},
};

use crate::library_loader::RelroInfo;
use crate::library_loader::public_libraries::*;
use crate::library_loader::utils::*;

const DEFAULT_NAMESPACE_NAME: &CStr = c"default";
const SYSTEM_NAMESPACE_NAME: &CStr = c"system";

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum NamespaceType {
    Native,
    Bridged,
}

pub fn last_dl_error(ns_type: NamespaceType) -> anyhow::Error {
    // SAFETY: trivially safe.
    let error = unsafe {
        match ns_type {
            NamespaceType::Native => libc::dlerror(),
            NamespaceType::Bridged => NativeBridgeGetError(),
        }
    };
    if !error.is_null() {
        // SAFETY: `error` is a pointer to a valid C string returned by `dlerror()`
        // or `NativeBridgeGetError()`.
        let error_cstr = unsafe { std::ffi::CStr::from_ptr(error) };
        anyhow!(error_cstr.to_string_lossy().into_owned())
    } else {
        anyhow!("unknown dynamic linker error")
    }
}

pub trait LinkerNamespaceBackend: Send + Sync {
    fn link(
        &self,
        target: Option<&dyn LinkerNamespaceBackend>,
        shared_libs_sonames: &CStr,
    ) -> Result<()>;
    /// Load a library to the process memory space.
    ///
    /// # Safety
    ///
    /// Users must ensure that the initialization and termination routines of the library are safe.
    unsafe fn load_library(
        &self,
        libpath: &CStr,
        flags: c_int,
        relro_info: Option<&RelroInfo>,
    ) -> Result<NonNull<c_void>>;
    fn unload_library(&self, library_handle: NonNull<c_void>);
    fn find_symbol(
        &self,
        library_handle: NonNull<c_void>,
        name: &CStr,
        signature: &CStr,
    ) -> Result<NonNull<c_void>>;
    fn as_native_ptr(&self) -> Option<*mut android_namespace_t>;
    fn as_bridged_ptr(&self) -> Option<*mut native_bridge_namespace_t>;
    fn namespace_type(&self) -> NamespaceType;
}

struct NativeNamespace(*mut android_namespace_t);

// SAFETY: dlopen(3) is thread-safe (https://man7.org/linux/man-pages/man3/dlopen.3.html)
unsafe impl Send for NativeNamespace {}
// SAFETY: dlopen(3) is thread-safe (https://man7.org/linux/man-pages/man3/dlopen.3.html)
unsafe impl Sync for NativeNamespace {}

impl LinkerNamespaceBackend for NativeNamespace {
    fn link(
        &self,
        target: Option<&dyn LinkerNamespaceBackend>,
        shared_libs_sonames: &CStr,
    ) -> Result<()> {
        if self.0.is_null() {
            bail!("The from namespace must not be null");
        }
        let target_ptr = target
            .map(|t| {
                t.as_native_ptr()
                    .ok_or_else(|| anyhow!("Cannot link native namespace to bridged namespace"))
            })
            .transpose()?
            .unwrap_or(std::ptr::null_mut());
        // SAFETY: `android_link_namespaces` accepts the null pointer for `namespace_to`. We
        // pass a valid android_namespace_t pointer and a valid C string for other
        // arguments. Passed pointers are valid for the duration of the call.
        if !unsafe { android_link_namespaces(self.0, target_ptr, shared_libs_sonames.as_ptr()) } {
            return Err(
                last_dl_error(NamespaceType::Native).context("android_link_namespaces failed")
            );
        }
        Ok(())
    }

    unsafe fn load_library(
        &self,
        libpath: &CStr,
        flags: c_int,
        relro_info: Option<&RelroInfo>,
    ) -> Result<NonNull<c_void>> {
        let mut dlextinfo_flags = ANDROID_DLEXT_USE_NAMESPACE as u64;
        let mut reserved_addr = std::ptr::null_mut();
        let mut reserved_size = 0;
        let mut relro_fd = 0;

        if let Some(relro) = relro_info {
            dlextinfo_flags |= (ANDROID_DLEXT_RESERVED_ADDRESS
                | ANDROID_DLEXT_USE_RELRO
                | ANDROID_DLEXT_RESERVED_ADDRESS_RECURSIVE) as u64;
            reserved_addr = relro.reserved_addr;
            reserved_size = relro.reserved_size;
            relro_fd = relro.fd.as_raw_fd();
        }

        let dlextinfo = android_dlextinfo {
            flags: dlextinfo_flags,
            reserved_addr,
            reserved_size,
            relro_fd,
            library_fd: 0,
            library_fd_offset: 0,
            library_namespace: self.0,
        };
        // SAFETY: `libpath` and `dlextinfo` are valid pointers. The caller ensured that the
        // library is safe to be loaded.
        let library_handle = unsafe {
            android_dlopen_ext(libpath.as_ptr(), flags, &dlextinfo as *const android_dlextinfo)
        };

        match NonNull::new(library_handle) {
            Some(library_handle) => Ok(library_handle),
            None => Err(last_dl_error(NamespaceType::Native)
                .context(format!("Failed to open the library {:?}", libpath))),
        }
    }

    fn unload_library(&self, library_handle: NonNull<c_void>) {
        // SAFETY: `library_handle` is a valid handle to the opened library.
        unsafe { dlclose(library_handle.as_ptr()) };
    }

    fn find_symbol(
        &self,
        library_handle: NonNull<c_void>,
        name: &CStr,
        _signature: &CStr,
    ) -> Result<NonNull<c_void>> {
        // SAFETY: `library_handle` is a valid library handle and `name` is a valid C string.
        let symbol_handle = unsafe { dlsym(library_handle.as_ptr(), name.as_ptr()) };
        match NonNull::new(symbol_handle) {
            Some(symbol_handle) => Ok(symbol_handle),
            None => Err(last_dl_error(NamespaceType::Native)
                .context(format!("Failed to find the symbol {:?}", name))),
        }
    }

    fn as_native_ptr(&self) -> Option<*mut android_namespace_t> {
        Some(self.0)
    }

    fn as_bridged_ptr(&self) -> Option<*mut native_bridge_namespace_t> {
        None
    }

    fn namespace_type(&self) -> NamespaceType {
        NamespaceType::Native
    }
}

struct BridgedNamespace(*mut native_bridge_namespace_t);

// SAFETY: dlopen(3) is thread-safe (https://man7.org/linux/man-pages/man3/dlopen.3.html)
unsafe impl Send for BridgedNamespace {}
// SAFETY: dlopen(3) is thread-safe (https://man7.org/linux/man-pages/man3/dlopen.3.html)
unsafe impl Sync for BridgedNamespace {}

impl LinkerNamespaceBackend for BridgedNamespace {
    fn link(
        &self,
        target: Option<&dyn LinkerNamespaceBackend>,
        shared_libs_sonames: &CStr,
    ) -> Result<()> {
        if self.0.is_null() {
            bail!("The from namespace must not be null");
        }
        let target_ptr = target
            .map(|t| {
                t.as_bridged_ptr()
                    .ok_or_else(|| anyhow!("Cannot link bridged namespace to native namespace"))
            })
            .transpose()?
            .unwrap_or(std::ptr::null_mut());
        // SAFETY: `NativeBridgeLinkNamespaces` accepts the null pointer for `namespace_to`.
        // We pass a valid native_bridge_namespace_t pointer and a valid C string for other
        // arguments. Passed pointers are valid for the duration of the call.
        if !unsafe { NativeBridgeLinkNamespaces(self.0, target_ptr, shared_libs_sonames.as_ptr()) }
        {
            return Err(
                last_dl_error(NamespaceType::Bridged).context("NativeBridgeLinkNamespaces failed")
            );
        }
        Ok(())
    }

    unsafe fn load_library(
        &self,
        libpath: &CStr,
        flags: c_int,
        // libnativebridge does not currently support sharing RELRO sections.
        _relro_info: Option<&RelroInfo>,
    ) -> Result<NonNull<c_void>> {
        // SAFETY: `libpath` and `self.0` are valid pointers. The caller ensured that the
        // library is safe to be loaded.
        let library_handle = unsafe { NativeBridgeLoadLibraryExt(libpath.as_ptr(), flags, self.0) };

        match NonNull::new(library_handle) {
            Some(library_handle) => Ok(library_handle),
            None => Err(last_dl_error(NamespaceType::Bridged)
                .context(format!("Failed to open the library {:?}", libpath))),
        }
    }

    fn unload_library(&self, library_handle: NonNull<c_void>) {
        // SAFETY: `library_handle` is a valid handle to the opened library.
        unsafe { NativeBridgeUnloadLibrary(library_handle.as_ptr()) };
    }

    fn find_symbol(
        &self,
        library_handle: NonNull<c_void>,
        name: &CStr,
        signature: &CStr,
    ) -> Result<NonNull<c_void>> {
        // SAFETY: `library_handle` is a valid library handle and `name` is a valid C string.
        let symbol_handle = unsafe {
            NativeBridgeGetTrampolineGeneric(
                library_handle.as_ptr(),
                name.as_ptr(),
                signature.as_ptr(),
            )
        };
        match NonNull::new(symbol_handle) {
            Some(symbol_handle) => Ok(symbol_handle),
            None => Err(last_dl_error(NamespaceType::Bridged)
                .context(format!("Failed to find the symbol {:?}", name))),
        }
    }

    fn as_native_ptr(&self) -> Option<*mut android_namespace_t> {
        None
    }

    fn as_bridged_ptr(&self) -> Option<*mut native_bridge_namespace_t> {
        Some(self.0)
    }

    fn namespace_type(&self) -> NamespaceType {
        NamespaceType::Bridged
    }
}

fn create_linker_namespace_backend(
    name: &CStr,
    ld_library_path: Option<&CStr>,
    default_library_path: &CStr,
    flags: u64,
    permitted_when_isolated_path: &CStr,
    parent: Option<&dyn LinkerNamespaceBackend>,
) -> Result<Arc<dyn LinkerNamespaceBackend>> {
    let ns_type = if let Some(parent) = parent {
        parent.namespace_type()
    } else if !default_library_path.is_empty() {
        // SAFETY: Passing a valid C string.
        if unsafe { NativeBridgeIsPathSupported(default_library_path.as_ptr()) } {
            NamespaceType::Bridged
        } else {
            NamespaceType::Native
        }
    } else {
        NamespaceType::Native
    };

    let ld_path = ld_library_path.map_or(std::ptr::null(), |path| path.as_ptr());

    match ns_type {
        NamespaceType::Bridged => {
            let parent_raw = if let Some(p) = parent {
                p.as_bridged_ptr()
                    .ok_or_else(|| anyhow!("Cannot create bridged namespace with native parent"))?
            } else {
                get_system_backend(NamespaceType::Bridged)
                    .as_bridged_ptr()
                    .unwrap_or(std::ptr::null_mut())
            };
            // SAFETY: Passed pointers are valid for the duration of the call.
            let namespace = unsafe {
                NativeBridgeCreateNamespace(
                    name.as_ptr(),
                    ld_path,
                    default_library_path.as_ptr(),
                    flags,
                    permitted_when_isolated_path.as_ptr(),
                    parent_raw,
                )
            };
            if namespace.is_null() {
                return Err(last_dl_error(NamespaceType::Bridged)
                    .context("NativeBridgeCreateNamespace failed"));
            }
            Ok(Arc::new(BridgedNamespace(namespace)))
        }
        NamespaceType::Native => {
            let parent_raw = if let Some(p) = parent {
                p.as_native_ptr()
                    .ok_or_else(|| anyhow!("Cannot create native namespace with bridged parent"))?
            } else {
                get_system_backend(NamespaceType::Native)
                    .as_native_ptr()
                    .unwrap_or(std::ptr::null_mut())
            };
            // SAFETY: Passed pointers are valid for the duration of the call.
            let namespace = unsafe {
                android_create_namespace(
                    name.as_ptr(),
                    ld_path,
                    default_library_path.as_ptr(),
                    flags,
                    permitted_when_isolated_path.as_ptr(),
                    parent_raw,
                )
            };
            if namespace.is_null() {
                return Err(
                    last_dl_error(NamespaceType::Native).context("android_create_namespace failed")
                );
            }
            Ok(Arc::new(NativeNamespace(namespace)))
        }
    }
}

fn get_exported_backend(
    name: &CStr,
    ns_type: NamespaceType,
) -> Result<Arc<dyn LinkerNamespaceBackend>> {
    match ns_type {
        NamespaceType::Bridged => {
            // SAFETY: Passing a valid C string.
            let namespace = unsafe { NativeBridgeGetExportedNamespace(name.as_ptr()) };
            if namespace.is_null() {
                return Err(last_dl_error(NamespaceType::Bridged)
                    .context("NativeBridgeGetExportedNamespace failed"));
            }
            Ok(Arc::new(BridgedNamespace(namespace)))
        }
        NamespaceType::Native => {
            // SAFETY: Passing a valid C string.
            let namespace = unsafe { android_get_exported_namespace(name.as_ptr()) };
            if namespace.is_null() {
                return Err(last_dl_error(NamespaceType::Native)
                    .context("android_get_exported_namespace failed"));
            }
            Ok(Arc::new(NativeNamespace(namespace)))
        }
    }
}

fn get_system_backend(ns_type: NamespaceType) -> Arc<dyn LinkerNamespaceBackend> {
    get_exported_backend(SYSTEM_NAMESPACE_NAME, ns_type)
        .or_else(|_| get_exported_backend(DEFAULT_NAMESPACE_NAME, ns_type))
        .unwrap_or_else(|_| match ns_type {
            NamespaceType::Bridged => Arc::new(BridgedNamespace(std::ptr::null_mut())),
            NamespaceType::Native => Arc::new(NativeNamespace(std::ptr::null_mut())),
        })
}

/// Safe wrapper of an internal namespace backend.
#[derive(Clone)]
pub struct LinkerNamespace {
    backend: Arc<dyn LinkerNamespaceBackend>,
}

impl LinkerNamespace {
    pub fn create(
        name: String,
        search_paths: &str,
        permitted_libs_dir: &str,
        parent: Option<&LinkerNamespace>,
        flags: u64,
    ) -> Result<Self> {
        let cname = CString::new(name).context("Invalid name")?;
        let search_path = CString::new(search_paths).context("invalid search paths")?;
        let permitted_libs =
            CString::new(permitted_libs_dir).context("invalid permitted libs dir")?;

        let backend = create_linker_namespace_backend(
            &cname,
            /* ld_library_path= */ None,
            &search_path,
            flags,
            &permitted_libs,
            parent.map(|parent| &*parent.backend),
        )
        .context("Failed to create a linker namespace")?;

        Ok(LinkerNamespace { backend })
    }

    pub fn link(&self, target: Option<&LinkerNamespace>, shared_libs: &str) -> Result<()> {
        let shared_libs_cstr = CString::new(shared_libs).context("Invalid shared_libs")?;
        self.backend.link(target.map(|target| &*target.backend), &shared_libs_cstr)
    }

    pub fn get_exported_namespace(name: &str, ns_type: NamespaceType) -> Result<LinkerNamespace> {
        let cname = CString::new(name).context("Invalid name")?;

        get_exported_backend(&cname, ns_type).map(|backend| LinkerNamespace { backend })
    }

    pub fn get_system_namespace(ns_type: NamespaceType) -> &'static Self {
        match ns_type {
            NamespaceType::Bridged => {
                static BRIDGED_NAMESPACE: OnceLock<LinkerNamespace> = OnceLock::new();
                BRIDGED_NAMESPACE.get_or_init(|| {
                    let backend = get_system_backend(NamespaceType::Bridged);
                    LinkerNamespace { backend }
                })
            }
            NamespaceType::Native => {
                static NATIVE_NAMESPACE: OnceLock<LinkerNamespace> = OnceLock::new();
                NATIVE_NAMESPACE.get_or_init(|| {
                    let backend = get_system_backend(NamespaceType::Native);
                    LinkerNamespace { backend }
                })
            }
        }
    }

    pub fn link_public_libraries(
        &self,
        api_domain: ApiDomain,
        is_shared: bool,
        target_sdk_version: i32,
        uses_libraries: &[&str],
    ) -> Result<()> {
        let mut system_exposed_libraries = vec![DEFAULT_PUBLIC_LIBRARIES.clone()];
        let mut unbundled_app_domain = ApiDomain::Default;

        if !is_shared {
            unbundled_app_domain = api_domain;
            if let Some(llndk_path) = api_domain.llndk_library_path() {
                system_exposed_libraries.push(llndk_path.to_string());
            }
        }

        if unbundled_app_domain != ApiDomain::Vendor {
            let libs = filter_public_libraries(
                target_sdk_version,
                uses_libraries,
                &EXTENDED_PUBLIC_LIBRARIES,
            );
            if !libs.is_empty() {
                system_exposed_libraries.push(libs);
            }
        }

        self.link(
            Some(LinkerNamespace::get_system_namespace(self.namespace_type())),
            &system_exposed_libraries.join(":"),
        )
    }

    pub fn link_apex_public_libraries(&self) -> Result<()> {
        for (apex_ns_name, public_libs) in APEX_PUBLIC_LIBRARIES.iter() {
            if let Ok(ns) =
                LinkerNamespace::get_exported_namespace(apex_ns_name, self.namespace_type())
            {
                self.link(Some(&ns), public_libs)?;
            }
        }
        Ok(())
    }

    pub fn link_apex_vendor_public_libraries(
        &self,
        target_sdk_version: i32,
        uses_libraries: &[&str],
    ) -> Result<()> {
        // Unlike system public libraries, vendor public libraries should be filtered
        // against <uses-native-library>.
        for (apex_ns_name, public_libs) in VENDOR_APEX_PUBLIC_LIBRARIES.iter() {
            let filtered_public_libs =
                filter_public_libraries(target_sdk_version, uses_libraries, public_libs);
            if filtered_public_libs.is_empty() {
                continue;
            }
            if let Ok(ns) =
                LinkerNamespace::get_exported_namespace(apex_ns_name, self.namespace_type())
            {
                self.link(Some(&ns), &filtered_public_libs)?;
            }
        }
        Ok(())
    }

    pub fn link_vndksp_libraries(&self, unbundled_app_domain: ApiDomain) -> Result<()> {
        match unbundled_app_domain {
            ApiDomain::Vendor if !VNDKSP_LIBRARIES_VENDOR.is_empty() => {
                // Give access to VNDK-SP libraries from the 'vndk' namespace for unbundled vendor apps.
                if let Ok(vndk_ns) =
                    LinkerNamespace::get_exported_namespace("vndk", self.namespace_type())
                {
                    self.link(Some(&vndk_ns), &VNDKSP_LIBRARIES_VENDOR)?;
                }
            }
            ApiDomain::Product if !VNDKSP_LIBRARIES_PRODUCT.is_empty() => {
                // Give access to VNDK-SP libraries from the 'vndk_product' namespace for unbundled product apps.
                if let Ok(vndk_ns) =
                    LinkerNamespace::get_exported_namespace("vndk_product", self.namespace_type())
                {
                    self.link(Some(&vndk_ns), &VNDKSP_LIBRARIES_PRODUCT)?;
                }
            }
            _ => {}
        }
        Ok(())
    }

    pub fn link_vendor_public_libraries(
        &self,
        target_sdk_version: i32,
        uses_libraries: &[&str],
    ) -> Result<()> {
        let vendor_libs =
            filter_public_libraries(target_sdk_version, uses_libraries, &VENDOR_PUBLIC_LIBRARIES);
        if !vendor_libs.is_empty() {
            let target_ns = LinkerNamespace::get_exported_namespace("sphal", self.namespace_type());
            let target_ns_ref = target_ns
                .as_ref()
                .unwrap_or(LinkerNamespace::get_system_namespace(self.namespace_type()));
            self.link(Some(target_ns_ref), &vendor_libs)?;
        }
        Ok(())
    }

    pub fn link_product_public_libraries(
        &self,
        target_sdk_version: i32,
        uses_libraries: &[&str],
    ) -> Result<()> {
        let product_libs =
            filter_public_libraries(target_sdk_version, uses_libraries, &PRODUCT_PUBLIC_LIBRARIES);
        if !product_libs.is_empty() {
            let target_ns = if is_product_treblelized() {
                LinkerNamespace::get_exported_namespace("product", self.namespace_type()).ok()
            } else {
                None
            };
            let target_ns_ref = target_ns
                .as_ref()
                .unwrap_or(LinkerNamespace::get_system_namespace(self.namespace_type()));
            self.link(Some(target_ns_ref), &product_libs)?;
        }
        Ok(())
    }

    pub fn namespace_type(&self) -> NamespaceType {
        self.backend.namespace_type()
    }

    /// Load a library to the process memory space.
    ///
    /// # Safety
    ///
    /// Users must ensure that the initialization and termination routines of the library are safe.
    pub unsafe fn load_library(
        &self,
        library_name: &str,
        flags: i32,
        relro_info: Option<&RelroInfo>,
    ) -> Result<NonNull<c_void>> {
        let library = CString::new(library_name).context("Invalid library name")?;
        // SAFETY: The caller ensured that the library is safe to be loaded.
        unsafe { self.backend.load_library(&library, flags, relro_info) }
    }

    pub fn unload_library(&self, library_handle: NonNull<c_void>) {
        self.backend.unload_library(library_handle);
    }

    pub fn find_symbol(
        &self,
        library_handle: NonNull<c_void>,
        symbol_name: &str,
        signature: &str,
    ) -> Result<NonNull<c_void>> {
        let symbol = CString::new(symbol_name).context("Invalid symbol name")?;
        let sig = CString::new(signature).context("Invalid signature")?;
        self.backend.find_symbol(library_handle, &symbol, &sig)
    }
}
