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

#define LOG_TAG "memorybudgetmanager"

#include <android-base/logging.h>
#include <android-base/stringprintf.h>
#include <android/memory_budget_manager.h>
#include <errno.h>
#include <fcntl.h>
#include <limits.h>
#include <processgroup/processgroup.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/types.h>
#include <unistd.h>

using android::base::StringPrintf;

static int getCgroupDirFd() {
    static int sCgroupDirFd = CgroupGetAttributePathFileDescriptor();
    LOG(DEBUG) << "getCgroupDirFd : " << sCgroupDirFd;
    return sCgroupDirFd;
}

static int64_t readBudgetValue(int fd) {
#define READ_BUFFER_SIZE 256
    char buffer[READ_BUFFER_SIZE];
    int ret = pread(fd, buffer, READ_BUFFER_SIZE - 1, 0);
    if (ret < 0) {
        return -errno;
    }
    buffer[ret] = '\0';

    char* endptr;
    errno = 0;
    long long value = strtoll(buffer, &endptr, 0);
    if (errno || endptr == buffer) {
        return -EINVAL;
    }

    return (int64_t)value;
}

int64_t AMemoryBudgetManager_getPackageCurrentUsageBytes(void) {
    int dirFd = getCgroupDirFd();
    if (dirFd < 0) {
        return -EBADF;
    }

    int fd = openat(dirFd, "memory.current", O_RDONLY | O_CLOEXEC);
    if (fd < 0) {
        LOG(ERROR) << __func__ << " openat fails with " << strerror(errno);
        return -errno;
    }

    int64_t ret = readBudgetValue(fd);
    close(fd);
    return ret;
}

int64_t AMemoryBudgetManager_getProcessCurrentUsageBytes(void) {
    int dirFd = getCgroupDirFd();
    if (dirFd < 0) {
        return -EBADF;
    }

    std::string memcurrent_pid_path = StringPrintf("pid_%d/memory.current", getpid());
    int fd = openat(dirFd, memcurrent_pid_path.c_str(), O_RDONLY | O_CLOEXEC);
    if (fd < 0) {
        LOG(ERROR) << __func__ << " openat fails with " << strerror(errno);
        return -errno;
    }

    int64_t ret = readBudgetValue(fd);
    close(fd);
    return ret;
}

int AMemoryBudgetManager_getPackageMemoryEventsFd(void) {
    int dirFd = getCgroupDirFd();
    if (dirFd < 0) {
        return -EBADF;
    }

    int fd = openat(dirFd, "memory.events", O_RDONLY | O_CLOEXEC);
    if (fd < 0) {
        LOG(ERROR) << __func__ << " openat fails with " << strerror(errno);
        return -errno;
    }
    return fd;
}

int AMemoryBudgetManager_getProcessMemoryEventsFd(void) {
    int dirFd = getCgroupDirFd();
    if (dirFd < 0) {
        return -EBADF;
    }

    std::string memevents_pid_path = StringPrintf("pid_%d/memory.events", getpid());
    int fd = openat(dirFd, memevents_pid_path.c_str(), O_RDONLY | O_CLOEXEC);
    if (fd < 0) {
        LOG(ERROR) << __func__ << " openat fails with " << strerror(errno);
        return -errno;
    }

    return fd;
}
