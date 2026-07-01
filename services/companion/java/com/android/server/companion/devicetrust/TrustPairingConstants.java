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

package com.android.server.companion.devicetrust;

/**
 * Constants used for trust pairing handshake protocol.
 */
public final class TrustPairingConstants {
    /**
     * Payload byte indicating the trust pairing message is an initialization request.
     */
    public static final byte TRUST_PAIRING_MSG_INIT = 0x01;

    /**
     * Payload byte indicating the trust pairing message is an acknowledgment.
     */
    public static final byte TRUST_PAIRING_MSG_ACK = 0x02;

    /**
     * Payload byte indicating the trust pairing message is a cancellation signal.
     */
    public static final byte TRUST_PAIRING_MSG_CANCEL = 0x03;

    /**
     * Payload byte indicating the trust pairing message is an OOB pairing request.
     */
    public static final byte TRUST_PAIRING_MSG_OOB_REQ = 0x04;

    /**
     * Payload byte indicating the trust pairing message is an OOB pairing response.
     */
    public static final byte TRUST_PAIRING_MSG_OOB_RSP = 0x05;

    private TrustPairingConstants() {}
}
