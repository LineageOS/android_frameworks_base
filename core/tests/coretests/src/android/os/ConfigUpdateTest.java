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

package android.os;

import static org.junit.Assert.assertEquals;

import androidx.test.filters.SmallTest;
import androidx.test.runner.AndroidJUnit4;

import org.junit.Test;
import org.junit.runner.RunWith;

@SmallTest
@RunWith(AndroidJUnit4.class)
public class ConfigUpdateTest {

    @Test
    public void testActionConstants() {
        assertEquals("android.intent.action.UPDATE_PINS",
                ConfigUpdate.ACTION_UPDATE_PINS);
        assertEquals("android.intent.action.UPDATE_INTENT_FIREWALL",
                ConfigUpdate.ACTION_UPDATE_INTENT_FIREWALL);
        assertEquals("android.intent.action.UPDATE_SMS_SHORT_CODES",
                ConfigUpdate.ACTION_UPDATE_SMS_SHORT_CODES);
        assertEquals("android.intent.action.UPDATE_CARRIER_PROVISIONING_URLS",
                ConfigUpdate.ACTION_UPDATE_CARRIER_PROVISIONING_URLS);
        assertEquals("android.intent.action.UPDATE_CT_LOGS",
                ConfigUpdate.ACTION_UPDATE_CT_LOGS);
        assertEquals("android.intent.action.UPDATE_LANG_ID",
                ConfigUpdate.ACTION_UPDATE_LANG_ID);
        assertEquals("android.intent.action.UPDATE_SMART_SELECTION",
                ConfigUpdate.ACTION_UPDATE_SMART_SELECTION);
        assertEquals("android.intent.action.UPDATE_CONVERSATION_ACTIONS",
                ConfigUpdate.ACTION_UPDATE_CONVERSATION_ACTIONS);
        assertEquals("android.intent.action.UPDATE_NETWORK_WATCHLIST",
                ConfigUpdate.ACTION_UPDATE_NETWORK_WATCHLIST);
    }
}
