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

#ifndef LOOPER_WRAPPER_H
#define LOOPER_WRAPPER_H

#include <stdbool.h>

#ifdef __cplusplus
extern "C" {
#endif

// Opaque type representing the wrapper
typedef struct RustLooper RustLooper;

RustLooper* RustLooper_getForThread();
RustLooper* RustLooper_fromRaw(void* ptr);
RustLooper* RustLooper_clone(RustLooper* looper);
void RustLooper_free(RustLooper* looper);
bool RustLooper_isCurrentThread(RustLooper* looper);

int RustLooper_addFd(RustLooper* looper, int fd, int ident, int events,
                     int (*callback)(int, int, void*), void* data);
int RustLooper_removeFd(RustLooper* looper, int fd);

#ifdef __cplusplus
}
#endif

#endif // LOOPER_WRAPPER_H
