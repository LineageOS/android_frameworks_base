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

package com.android.internal.telephony.uicc;

/**
 * UICC-related constants shared across the platform.
 *
 * @hide
 */
public interface UiccConstants {
    // UICC Application Identifiers (AIDs)
    /** Default Application Identifier (AID) bytes representing implicit selection / Master File */
    byte[] AID_DEFAULT_BYTES = new byte[0];

    /** Default Application Identifier (AID) representing implicit selection / Master File */
    String AID_DEFAULT = "";

    /** Access Control Rule Application Master (ARA-M) AID bytes */
    byte[] AID_ARAM_BYTES =
            new byte[] {
                (byte) 0xA0, (byte) 0x00, (byte) 0x00, (byte) 0x01,
                (byte) 0x51, (byte) 0x41, (byte) 0x43, (byte) 0x4C,
                (byte) 0x00
            };

    /** Access Control Rule Application Master (ARA-M) AID */
    String AID_ARAM = "A00000015141434C00";

    /** Access Control Rule Application Daemon (ARA-D) AID bytes */
    byte[] AID_ARAD_BYTES =
            new byte[] {
                (byte) 0xA0, (byte) 0x00, (byte) 0x00, (byte) 0x01,
                (byte) 0x51, (byte) 0x44, (byte) 0x41, (byte) 0x43,
                (byte) 0x00
            };

    /** Access Control Rule Application Daemon (ARA-D) AID */
    String AID_ARAD = "A00000015144414300";

    /** Issuer Security Domain (ISD) AID bytes */
    byte[] AID_ISD_BYTES =
            new byte[] {
                (byte) 0xA0, (byte) 0x00, (byte) 0x00, (byte) 0x01,
                (byte) 0x51, (byte) 0x00, (byte) 0x00, (byte) 0x00
            };

    /** Issuer Security Domain (ISD) AID */
    String AID_ISD = "A000000151000000";

    /** Issuer Security Domain Root (ISD-R) AID bytes */
    byte[] AID_ISDR_BYTES =
            new byte[] {
                (byte) 0xA0, (byte) 0x00, (byte) 0x00, (byte) 0x05,
                (byte) 0x59, (byte) 0x10, (byte) 0x10, (byte) 0xFF,
                (byte) 0xFF, (byte) 0xFF, (byte) 0xFF, (byte) 0x89,
                (byte) 0x00, (byte) 0x00, (byte) 0x01, (byte) 0x00
            };

    /** Issuer Security Domain Root (ISD-R) AID */
    String AID_ISDR = "A0000005591010FFFFFFFF8900000100";

    /** PKCS#15 AID bytes */
    byte[] AID_PKCS15_BYTES =
            new byte[] {
                (byte) 0xA0, (byte) 0x00, (byte) 0x00, (byte) 0x00,
                (byte) 0x63, (byte) 0x50, (byte) 0x4B, (byte) 0x43,
                (byte) 0x53, (byte) 0x2D, (byte) 0x31, (byte) 0x35
            };

    /** PKCS#15 AID */
    String AID_PKCS15 = "A000000063504B43532D3135";
}
