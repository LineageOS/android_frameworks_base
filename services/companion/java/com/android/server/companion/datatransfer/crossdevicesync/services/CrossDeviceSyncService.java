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
package com.android.server.companion.datatransfer.crossdevicesync.services;

import android.annotation.NonNull;
import android.os.Binder;

import java.io.FileDescriptor;
import java.io.PrintWriter;

/**
 * Local service interface for cross-device sync. This interface provides methods to interact
 * with the cross device sync functionalities within the system server.
 */
public interface CrossDeviceSyncService {

    /**
     * Called when this service is created. After this method, the service will be up and sync will
     * start.
     */
    void onCreate();

    /**
     * Called when this service is destroyed. After this method, the resources will be freed and
     * sync will stop.
     */
    void onDestroy();

    /** Handle a shell command. */
    int handleShellCommand(
            Binder binder,
            @NonNull FileDescriptor in,
            @NonNull FileDescriptor out,
            @NonNull FileDescriptor err,
            @NonNull String[] args);

    /** Dump the state of this service object. */
    void dump(FileDescriptor fd, PrintWriter writer, String[] args);
}
