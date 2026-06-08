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

use anyhow::{Context, Result};
use native_activity_thread_bindgen::{
    android_create_namespace, android_get_exported_namespace, android_link_namespaces,
    android_namespace_t,
};
use std::{ffi::CString, ptr::NonNull, sync::OnceLock};

use crate::library_loader::public_libraries::*;
use crate::library_loader::utils::*;

const DEFAULT_NAMESPACE_NAME: &str = "default";
const SYSTEM_NAMESPACE_NAME: &str = "system";

pub(crate) fn last_dl_error() -> anyhow::Error {
    // SAFETY: trivially safe.
    let error = unsafe { libc::dlerror() };
    if !error.is_null() {
        // SAFETY: `error` is a pointer to a valid C string returned by `dlerror()`.
        let error_cstr = unsafe { std::ffi::CStr::from_ptr(error) };
        anyhow::anyhow!(error_cstr.to_string_lossy().into_owned())
    } else {
        anyhow::anyhow!("unknown dynamic linker error")
    }
}

/// Safe wrapper of a raw pointer to android_namespace_t.
#[derive(Clone)]
pub struct LinkerNamespace {
    namespace: NonNull<android_namespace_t>,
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
        let parent_raw = parent.map_or(std::ptr::null_mut(), |p| p.as_ptr());

        // SAFETY: `cname`, `search_path`, `permitted_libs_dir` are valid pointers and this
        // function accepts the null pointer for `ld_library_path` and `parent`. Passed pointers'
        // lifetime is long enough (strings are copied to the created namespace).
        let namespace = unsafe {
            android_create_namespace(
                cname.as_ptr(),
                /* ld_library_path= */ std::ptr::null_mut(),
                search_path.as_ptr(),
                flags,
                permitted_libs.as_ptr(),
                parent_raw,
            )
        };

        match NonNull::new(namespace) {
            Some(namespace) => Ok(LinkerNamespace { namespace }),
            None => Err(last_dl_error().context("android_create_namespace failed")),
        }
    }

    pub fn as_ptr(&self) -> *mut android_namespace_t {
        self.namespace.as_ptr()
    }

    pub fn link(&self, target: Option<&LinkerNamespace>, shared_libs: &str) -> Result<()> {
        let target_ptr = target.map_or(std::ptr::null_mut(), |ns| ns.as_ptr());
        let shared_libs_cstr = CString::new(shared_libs).context("Invalid shared_libs")?;
        // SAFETY: `android_link_namespaces` accepts the null pointer for `namespace_to`. We pass
        // a valid android_namespace_t pointer and a valid C string for other arguments.
        // Passed pointers' lifetime is long enough.
        if !unsafe { android_link_namespaces(self.as_ptr(), target_ptr, shared_libs_cstr.as_ptr()) }
        {
            return Err(last_dl_error().context("android_link_namespaces failed"));
        }
        Ok(())
    }

    pub fn get_exported_namespace(name: &str) -> Result<LinkerNamespace> {
        let cname = CString::new(name).context("Invalid name")?;

        // SAFETY: Passing a valid C string. Passed pointer's lifetime is long enough.
        let namespace = unsafe { android_get_exported_namespace(cname.as_ptr()) };
        match NonNull::new(namespace) {
            Some(namespace) => Ok(LinkerNamespace { namespace }),
            None => Err(last_dl_error().context("android_get_exported_namespace failed")),
        }
    }

    pub fn get_system_namespace() -> &'static Self {
        static NAMESPACE: OnceLock<LinkerNamespace> = OnceLock::new();
        NAMESPACE.get_or_init(|| {
            Self::get_exported_namespace(SYSTEM_NAMESPACE_NAME).unwrap_or_else(|_| {
                Self::get_exported_namespace(DEFAULT_NAMESPACE_NAME)
                    .expect("default namespace must exist")
            })
        })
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
            Some(LinkerNamespace::get_system_namespace()),
            &system_exposed_libraries.join(":"),
        )
    }

    pub fn link_apex_public_libraries(&self) -> Result<()> {
        for (apex_ns_name, public_libs) in APEX_PUBLIC_LIBRARIES.iter() {
            if let Ok(ns) = LinkerNamespace::get_exported_namespace(apex_ns_name) {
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
            if let Ok(ns) = LinkerNamespace::get_exported_namespace(apex_ns_name) {
                self.link(Some(&ns), &filtered_public_libs)?;
            }
        }
        Ok(())
    }

    pub fn link_vndksp_libraries(&self, unbundled_app_domain: ApiDomain) -> Result<()> {
        match unbundled_app_domain {
            ApiDomain::Vendor if !VNDKSP_LIBRARIES_VENDOR.is_empty() => {
                // Give access to VNDK-SP libraries from the 'vndk' namespace for unbundled vendor apps.
                if let Ok(vndk_ns) = LinkerNamespace::get_exported_namespace("vndk") {
                    self.link(Some(&vndk_ns), &VNDKSP_LIBRARIES_VENDOR)?;
                }
            }
            ApiDomain::Product if !VNDKSP_LIBRARIES_PRODUCT.is_empty() => {
                // Give access to VNDK-SP libraries from the 'vndk_product' namespace for unbundled product apps.
                if let Ok(vndk_ns) = LinkerNamespace::get_exported_namespace("vndk_product") {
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
            let target_ns = LinkerNamespace::get_exported_namespace("sphal");
            let target_ns_ref =
                target_ns.as_ref().unwrap_or(LinkerNamespace::get_system_namespace());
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
                LinkerNamespace::get_exported_namespace("product").ok()
            } else {
                None
            };
            let target_ns_ref =
                target_ns.as_ref().unwrap_or(LinkerNamespace::get_system_namespace());
            self.link(Some(target_ns_ref), &product_libs)?;
        }
        Ok(())
    }
}

// SAFETY: dlopen(3) is thread-safe (https://man7.org/linux/man-pages/man3/dlopen.3.html)
unsafe impl Send for LinkerNamespace {}
// SAFETY: dlopen(3) is thread-safe (https://man7.org/linux/man-pages/man3/dlopen.3.html)
unsafe impl Sync for LinkerNamespace {}
