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
 
package com.google.android.apps.ai.icons.clockwalk.aidl.generator;

import android.app.PendingIntent;

/**
 * Interface definition for a callback used during the Clockwalk authentication
 * process.
 *
 * This callback allows the service to notify the client that user interaction
 * is required to proceed with authentication.
 */
oneway interface IClockwalkAuthenticationCallback {

  /**
   * Called to request the client to launch an authentication UI.
   *
   * @param intent A PendingIntent that the client should trigger to start
   *               the authentication activity.
   */
  void launchAuthenticationFlow(in PendingIntent intent);
}
