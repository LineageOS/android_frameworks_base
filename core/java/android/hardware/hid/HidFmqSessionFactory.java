/*
 * Copyright 2026 The Android Open Source Project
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

package android.hardware.hid;

import android.annotation.Hide;
import android.hardware.common.fmq.MQDescriptor;

/**
 * Factory interface for creating {@link HidFmqSession} instances.
 * Allows mocking the native FMQ session in unit tests.
 */
@Hide
public interface HidFmqSessionFactory {
    /**
     * Creates a new {@link HidFmqSession} instance.
     *
     * @param desc The binder MQDescriptor object containing the shared memory FDs.
     * @throws IllegalStateException If the native session fails to initialize.
     */
    HidFmqSession create(MQDescriptor<HidReportPacket, Byte> desc) throws IllegalStateException;
}
