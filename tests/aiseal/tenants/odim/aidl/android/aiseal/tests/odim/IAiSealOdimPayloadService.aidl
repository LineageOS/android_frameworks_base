/*
 * Copyright 2025 The Android Open Source Project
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
package android.aiseal.tests.odim;

/**
 * The service exposed by the ODIM test payload to the host.
 * {@hide}
 */
interface IAiSealOdimPayloadService {
    const String SERVICE_NAME = "odim_payload_service";
    const long PORT = 5142;

    String joinStringsWithSpace(String a, String b);
    void testMemory(String key, long size, long pattern);
    oneway void exit(int status);
}
