// Copyright 2026 The Android Open Source Project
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

//! JNI implementation for Android HID device helper.

use android_hardware_common::aidl::android::hardware::common::NativeHandle::NativeHandle;
use android_hardware_common_fmq::aidl::android::hardware::common::fmq::GrantorDescriptor::GrantorDescriptor;
use android_hardware_hid::aidl::android::hardware::hid::HidReportPacket::HidReportPacket;
use binder::ParcelFileDescriptor;
use fmq::{MQDescriptor, MessageQueue, SynchronizedReadWrite};
use jni::errors::ThrowRuntimeExAndDefault;
use jni::objects::{JByteArray, JClass, JIntArray, JLongArray, JObject, JObjectArray, ReleaseMode};
use jni::signature::{Primitive, ReturnType};
use jni::sys::{jboolean, jint, jlong};
use jni::{Env, EnvUnowned, JavaVM, NativeMethod};
use std::os::fd::{FromRawFd, OwnedFd};
use std::sync::{Arc, Mutex};
use std::time::Duration;
use zerocopy::TryFromBytes;

struct HidFmqReader {
    queue: MessageQueue<HidReportPacket>,
}

impl HidFmqReader {
    fn new(desc: MQDescriptor<HidReportPacket, SynchronizedReadWrite>) -> Result<Self, ()> {
        let queue = MessageQueue::<HidReportPacket>::from_desc(&desc, false);
        Ok(HidFmqReader { queue })
    }

    fn read_blocking(&mut self, packet: &mut HidReportPacket, timeout: Duration) -> Result<(), ()> {
        if self.queue.read_blocking(std::slice::from_mut(packet), Some(timeout)) {
            Ok(())
        } else {
            Err(())
        }
    }
}

struct JniReader {
    reader: Mutex<HidFmqReader>,
}

/// Creates a new FMQ reader instance from the given descriptor fields.
///
/// # Safety
///
/// The caller must ensure that the JNI environment and arrays are valid.
pub unsafe extern "system" fn native_create_fmq_reader<'caller>(
    mut env: EnvUnowned<'caller>,
    _class: JClass<'caller>,
    grantor_fd_indexes: JIntArray<'caller>,
    grantor_offsets: JIntArray<'caller>,
    grantor_extents: JLongArray<'caller>,
    fds: JObjectArray<'caller>,
    ints: JIntArray<'caller>,
    quantum: jint,
    flags: jint,
) -> jlong {
    env.with_env(|env| {
        // SAFETY: JNI environment is valid, and we pass valid references.
        unsafe {
            create_reader_inner(
                env,
                grantor_fd_indexes,
                grantor_offsets,
                grantor_extents,
                fds,
                ints,
                quantum,
                flags,
            )
        }
    })
    .resolve::<ThrowRuntimeExAndDefault>()
}

/// # Safety
///
/// The caller must ensure that:
/// - `env` is a valid, non-null reference to a `JNIEnv` that remains valid for the duration
///   of the call.
/// - `grantor_fd_indexes`, `grantor_offsets`, `grantor_extents`, `fds`, and `ints` are valid
///   references to JNI arrays associated with the given `env`.
/// - The `fds` array contains valid `android.os.ParcelFileDescriptor` objects from which valid
///   native file descriptors can be safely retrieved and duplicated using `getFd()`.
/// - The returned `jlong` (when `Ok`) is a raw pointer to a heap-allocated `JniReader` managed
///   by an `Arc`. The caller assumes ownership of this reference and is responsible for
///   eventually passing it to `nativeClose()` to properly drop the reference and free the
///   memory.
#[allow(clippy::too_many_arguments)]
unsafe fn create_reader_inner(
    env: &mut Env<'_>,
    grantor_fd_indexes: JIntArray<'_>,
    grantor_offsets: JIntArray<'_>,
    grantor_extents: JLongArray<'_>,
    fds: JObjectArray<'_>,
    ints: JIntArray<'_>,
    quantum: jint,
    flags: jint,
) -> jni::errors::Result<jlong> {
    // SAFETY: grantor_fd_indexes is a valid JNI array, and we release it correctly.
    let fd_indexes = unsafe { grantor_fd_indexes.get_elements(env, ReleaseMode::NoCopyBack)? };
    // SAFETY: grantor_offsets is a valid JNI array, and we release it correctly.
    let offsets = unsafe { grantor_offsets.get_elements(env, ReleaseMode::NoCopyBack)? };
    // SAFETY: grantor_extents is a valid JNI array, and we release it correctly.
    let extents = unsafe { grantor_extents.get_elements(env, ReleaseMode::NoCopyBack)? };
    // SAFETY: ints is a valid JNI array, and we release it correctly.
    let handle_ints = unsafe { ints.get_elements(env, ReleaseMode::NoCopyBack)? };

    if fd_indexes.len() != offsets.len() || fd_indexes.len() != extents.len() {
        env.throw_new(
            jni::jni_str!("java/lang/IllegalArgumentException"),
            jni::jni_str!("Mismatched grantor array extents"),
        )?;
        return Err(jni::errors::Error::JavaException);
    }

    if quantum as usize != std::mem::size_of::<HidReportPacket>() {
        env.throw_new(
            jni::jni_str!("java/lang/IllegalArgumentException"),
            jni::jni_str!("Invalid FMQ quantum size"),
        )?;
        return Err(jni::errors::Error::JavaException);
    }

    let fds_len = env.get_array_length(&fds)? as usize;
    let mut grantors = Vec::new();
    for i in 0..fd_indexes.len() {
        if fd_indexes[i] < 0 || (fd_indexes[i] as usize) >= fds_len {
            env.throw_new(
                jni::jni_str!("java/lang/IllegalArgumentException"),
                jni::jni_str!("Grantor fdIndex out of bounds"),
            )?;
            return Err(jni::errors::Error::JavaException);
        }
        grantors.push(GrantorDescriptor {
            fdIndex: fd_indexes[i],
            offset: offsets[i],
            extent: extents[i],
        });
    }

    let mut owned_fds = Vec::new();
    for i in 0..fds_len {
        let pfd = env.get_object_array_element(&fds, i)?;
        if pfd.is_null() {
            env.throw_new(
                jni::jni_str!("java/lang/IllegalArgumentException"),
                jni::jni_str!("Null file descriptor in fds array"),
            )?;
            return Err(jni::errors::Error::JavaException);
        }
        let fd: jint =
            env.call_method(&pfd, jni::jni_str!("getFd"), jni::jni_sig!(() -> int), &[])?.i()?;
        // SAFETY: libc::dup safely processes the return of getFd() (valid FD or -1),
        // returning -1 on error.
        let dup_fd = unsafe { libc::dup(fd) };
        if dup_fd < 0 {
            env.throw_new(jni::jni_str!("java/io/IOException"), jni::jni_str!("dup failed"))?;
            return Err(jni::errors::Error::JavaException);
        }
        // SAFETY: OwnedFd::from_raw_fd is safe because we just dup'd the fd and own it.
        let owned_fd = unsafe { OwnedFd::from_raw_fd(dup_fd) };
        owned_fds.push(ParcelFileDescriptor::new(owned_fd));
    }

    let handle = NativeHandle { fds: owned_fds, ints: handle_ints.iter().copied().collect() };

    let mut desc = MQDescriptor::default();
    desc.grantors = grantors;
    desc.handle = handle;
    desc.quantum = quantum;
    desc.flags = flags;

    let reader = match HidFmqReader::new(desc) {
        Ok(r) => r,
        Err(_) => {
            env.throw_new(
                jni::jni_str!("java/io/IOException"),
                jni::jni_str!("Failed to initialize FMQ reader"),
            )?;
            return Err(jni::errors::Error::JavaException);
        }
    };

    let jni_reader = JniReader { reader: Mutex::new(reader) };
    let ptr = Arc::into_raw(Arc::new(jni_reader)) as jlong;
    Ok(ptr)
}

/// # Safety
///
/// The caller must ensure that:
/// - `env` is a valid JNI environment.
/// - `reader` must be a valid, non-null `Arc<JniReader>` previously returned by
///   `nativeCreateFmqReader`. It must not have been passed to `nativeClose` prior to this
///   method being called, and it must not be passed to `nativeClose` until this call returns.
pub unsafe extern "system" fn native_get_weak(
    _env: EnvUnowned<'_>,
    _class: JClass<'_>,
    reader: jlong,
) -> jlong {
    if reader == 0 {
        return 0;
    }
    let reader = reader as *const JniReader;
    // SAFETY: Caller promised this came from `nativeCreateFmqReader`, so it must have been created
    // by `Arc::<JniReader>::into_raw`. This means it's valid to pass it to `from_raw`.
    // Increment the strong count first so that we're cloning rather than taking ownership.
    let reader = unsafe {
        Arc::increment_strong_count(reader);
        Arc::from_raw(reader)
    };
    let weak = Arc::downgrade(&reader);
    std::sync::Weak::into_raw(weak) as jlong
}

/// # Safety
///
/// The caller must ensure that:
/// - `env` is a valid JNI environment.
/// - `reader_ptr` is a valid, non-null pointer to a `Weak<JniReader>` previously returned by
///   `nativeGetWeak`.
/// - `packet_obj` is a valid Java `HidReportPacket` instance.
pub unsafe extern "system" fn native_read_packet<'caller>(
    mut env: EnvUnowned<'caller>,
    _class: JClass<'caller>,
    reader_ptr: jlong,
    packet_obj: JObject<'caller>,
) -> jboolean {
    env.with_env(|env| -> jni::errors::Result<jboolean> {
        if reader_ptr == 0 {
            return Ok(jni::sys::JNI_FALSE);
        }
        let weak_ptr = reader_ptr as *const JniReader;
        // SAFETY: Caller promised that `reader_ptr` came from `nativeGetWeak`, which means it
        // came from `Weak::<JniReader>::into_raw`, so it's safe to use it with `from_raw`.
        // This takes ownership of the Weak pointer and drops it at the end of the function.
        let weak = unsafe { std::sync::Weak::from_raw(weak_ptr) };

        // SAFETY: env and reader are valid references, and packet_obj is a valid Java object.
        unsafe { read_packet_inner(env, weak, &packet_obj) }
            .map(|b| if b { jni::sys::JNI_TRUE } else { jni::sys::JNI_FALSE })
    })
    .resolve::<ThrowRuntimeExAndDefault>()
}

/// # Safety
///
/// The caller must ensure that:
/// - `env` is a valid, non-null reference to a `JNIEnv`.
/// - `weak` is a valid `Weak<JniReader>` instance.
/// - `packet_obj` is a valid `&JObject` wrapping a `HidReportPacket`
///   instance associated with `env`.
unsafe fn read_packet_inner<'local>(
    env: &mut Env<'local>,
    weak: std::sync::Weak<JniReader>,
    packet_obj: &JObject<'local>,
) -> jni::errors::Result<bool> {
    let mut packet = HidReportPacket::default();

    let thread_class = env.find_class(jni::jni_str!("java/lang/Thread"))?;
    let current_thread = env
        .call_static_method(
            &thread_class,
            jni::jni_str!("currentThread"),
            jni::jni_sig!(() -> java.lang.Thread),
            &[],
        )?
        .l()?;

    // Resolve method ID once outside the loop to avoid string lookup overhead and local
    // reference accumulation.
    let is_interrupted_method = env.get_method_id(
        &thread_class,
        jni::jni_str!("isInterrupted"),
        jni::jni_sig!(() -> bool),
    )?;

    loop {
        // Keep the session alive while we're trying to read, even if `nativeClose` is
        // called concurrently.
        let Some(reader_arc) = weak.upgrade() else {
            // If the session was already closed previously, don't try to read.
            return Ok(false);
        };

        // SAFETY: current_thread is a valid instance of Thread, and is_interrupted_method matches.
        let interrupted = unsafe {
            env.call_method_unchecked(
                &current_thread,
                is_interrupted_method,
                ReturnType::Primitive(Primitive::Boolean),
                &[],
            )?
            .z()?
        };

        if interrupted {
            return Ok(false);
        }

        // Java Thread.interrupt() cannot unblock native Linux EventFlag futex waits.
        // We use a bounded 100ms timeout so the reader thread periodically unblocks
        // to verify current_thread.isInterrupted() and terminate cleanly on close().
        let mut reader_guard = reader_arc.reader.lock().unwrap();
        if reader_guard.read_blocking(&mut packet, Duration::from_millis(100)).is_ok() {
            break;
        }
    }

    let payload_size = packet.payloadSize;
    let current_chunk = packet.currentChunk;
    let total_chunks = packet.totalChunks;

    if payload_size < 0 || (payload_size as usize) > packet.payload.len() {
        env.throw_new(
            jni::jni_str!("java/lang/IllegalArgumentException"),
            jni::jni_str!("Invalid payloadSize"),
        )?;
        return Err(jni::errors::Error::JavaException);
    }
    if !(1..=256).contains(&total_chunks) {
        env.throw_new(
            jni::jni_str!("java/lang/IllegalArgumentException"),
            jni::jni_str!("Invalid totalChunks"),
        )?;
        return Err(jni::errors::Error::JavaException);
    }
    if current_chunk < 0 || current_chunk >= total_chunks {
        env.throw_new(
            jni::jni_str!("java/lang/IllegalArgumentException"),
            jni::jni_str!("Invalid currentChunk"),
        )?;
        return Err(jni::errors::Error::JavaException);
    }

    env.set_field(
        packet_obj,
        jni::jni_str!("payloadSize"),
        jni::jni_sig!(int),
        jni::objects::JValue::Int(payload_size),
    )?;
    env.set_field(
        packet_obj,
        jni::jni_str!("currentChunk"),
        jni::jni_sig!(int),
        jni::objects::JValue::Int(current_chunk),
    )?;
    env.set_field(
        packet_obj,
        jni::jni_str!("totalChunks"),
        jni::jni_sig!(int),
        jni::objects::JValue::Int(total_chunks),
    )?;

    let payload_obj =
        env.get_field(packet_obj, jni::jni_str!("payload"), jni::jni_sig!([byte]))?.l()?;
    if payload_obj.is_null() {
        env.throw_new(
            jni::jni_str!("java/lang/NullPointerException"),
            jni::jni_str!("payload array is null"),
        )?;
        return Err(jni::errors::Error::JavaException);
    }
    let payload_array = JByteArray::cast_local(env, payload_obj)?;
    let payload_len = env.get_array_length(&payload_array)?;
    if (payload_len as i32) < payload_size {
        env.throw_new(
            jni::jni_str!("java/lang/IllegalArgumentException"),
            jni::jni_str!("payload array must be large enough to hold payloadSize"),
        )?;
        return Err(jni::errors::Error::JavaException);
    }
    let source = &packet.payload[..payload_size as usize];
    let signed_payload = <[i8]>::try_ref_from_bytes(source).unwrap();
    env.set_byte_array_region(&payload_array, 0, signed_payload)?;

    Ok(true)
}

/// Closes the FMQ reader and frees native resources.
///
/// # Safety
///
/// The caller must ensure that:
/// - `env` is a valid JNI environment.
/// - `reader_ptr` is a valid, non-null pointer to a `JniReader` previously returned by
///   `nativeCreateFmqReader`.
pub unsafe extern "system" fn native_close(
    _env: EnvUnowned<'_>,
    _class: JClass<'_>,
    reader_ptr: jlong,
) {
    if reader_ptr != 0 {
        let raw = reader_ptr as *const JniReader;
        // SAFETY: raw is a valid non-null pointer to Arc<JniReader> created by Arc::into_raw.
        let _reader = unsafe { Arc::from_raw(raw) };

        // The `_reader` Arc is automatically dropped at the end of this scope,
        // releasing this reference so the memory will be freed once all concurrent
        // nativeReadPacket clones have exited.
    }
}

/// Handles JNI_OnLoad to register native methods explicitly.
///
/// # Safety
///
/// The `vm` pointer must be a valid, non-null pointer to a `JavaVM` provided by the JVM.
#[no_mangle]
pub unsafe extern "system" fn JNI_OnLoad(
    vm: *mut jni::sys::JavaVM,
    _reserved: *mut std::ffi::c_void,
) -> jint {
    // SAFETY: vm is provided by the JVM and is guaranteed to be valid during JNI_OnLoad.
    let vm = unsafe { JavaVM::from_raw(vm) };

    let res: Result<jint, jni::errors::Error> = vm.attach_current_thread(|env| {
        let class = match env.find_class(jni::jni_str!("android/hardware/hid/HidFmqSession")) {
            Ok(c) => c,
            Err(e) => return Err(e),
        };

        let methods = [
            // SAFETY: The signature matches native_create_fmq_reader.
            unsafe {
                NativeMethod::from_raw_parts(
                    jni::jni_str!("nativeCreateFmqReader"),
                    jni::jni_str!("([I[I[J[Landroid/os/ParcelFileDescriptor;[III)J"),
                    native_create_fmq_reader as *mut std::ffi::c_void,
                )
            },
            // SAFETY: The signature matches native_get_weak.
            unsafe {
                NativeMethod::from_raw_parts(
                    jni::jni_str!("nativeGetWeak"),
                    jni::jni_str!("(J)J"),
                    native_get_weak as *mut std::ffi::c_void,
                )
            },
            // SAFETY: The signature matches native_read_packet.
            unsafe {
                NativeMethod::from_raw_parts(
                    jni::jni_str!("nativeReadPacket"),
                    jni::jni_str!("(JLandroid/hardware/hid/HidReportPacket;)Z"),
                    native_read_packet as *mut std::ffi::c_void,
                )
            },
            // SAFETY: The signature matches native_close.
            unsafe {
                NativeMethod::from_raw_parts(
                    jni::jni_str!("nativeClose"),
                    jni::jni_str!("(J)V"),
                    native_close as *mut std::ffi::c_void,
                )
            },
        ];

        // SAFETY: The methods array contains valid NativeMethod definitions with matching signatures.
        match unsafe { env.register_native_methods(&class, &methods) } {
            Ok(_) => Ok(jni::sys::JNI_VERSION_1_6),
            Err(e) => Err(e),
        }
    });

    res.unwrap_or(-1)
}
