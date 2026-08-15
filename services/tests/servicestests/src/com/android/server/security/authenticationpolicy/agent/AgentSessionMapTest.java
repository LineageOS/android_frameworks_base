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

package com.android.server.security.authenticationpolicy.agent;

import static com.google.common.truth.Truth.assertThat;

import android.content.Context;
import android.platform.test.annotations.Presubmit;
import android.security.authenticationpolicy.CrossDeviceAuthenticationSourceDeviceInfo;
import android.testing.AndroidTestingRunner;

import androidx.test.core.app.ApplicationProvider;

import com.android.server.security.authenticationpolicy.agent.AgentSessionMap.Key;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

@Presubmit
@RunWith(AndroidTestingRunner.class)
public class AgentSessionMapTest {

    private static final int USER_ID = 10;
    private static final long VALIDITY_INTERVAL = TimeUnit.MINUTES.toMillis(2);

    private Context mContext;
    private FakeClock mClock;
    private AgentSessionMap mAgentSessionMap;

    @Before
    public void setUp() {
        mContext = ApplicationProvider.getApplicationContext();
        mClock = new FakeClock();
        mAgentSessionMap = new AgentSessionMap(mContext, mClock, () -> VALIDITY_INTERVAL, USER_ID);
    }

    @Test
    public void testConstructor_initializesEmptyMap() {
        assertThat(mAgentSessionMap.get(Key.ofRemote(1))).isNull();
    }

    @Test
    public void testPut_allowedSession_savesSuccessfully() {
        AgentSession session = new AgentSession(USER_ID, Instant.now(mClock), true);
        boolean success = mAgentSessionMap.put(Key.ofRemote(1), session);

        assertThat(success).isTrue();
        assertThat(mAgentSessionMap.get(Key.ofRemote(1))).isEqualTo(session);
    }

    @Test
    public void testPut_wrongUserId_ignoresSession() {
        AgentSession session = new AgentSession(USER_ID + 1, Instant.now(mClock), true);
        boolean success = mAgentSessionMap.put(Key.ofRemote(1), session);

        assertThat(success).isFalse();
        assertThat(mAgentSessionMap.get(Key.ofRemote(1))).isNull();
    }

    @Test
    public void testRemove_removesSession() {
        AgentSession session = new AgentSession(USER_ID, Instant.now(mClock), true);
        mAgentSessionMap.put(Key.ofRemote(1), session);
        assertThat(mAgentSessionMap.get(Key.ofRemote(1))).isEqualTo(session);

        AgentSession removed = mAgentSessionMap.remove(Key.ofRemote(1));
        assertThat(removed).isEqualTo(session);
        assertThat(mAgentSessionMap.get(Key.ofRemote(1))).isNull();
    }

    @Test
    public void testClear_clearsAllSessions() {
        mAgentSessionMap.put(Key.ofRemote(1), new AgentSession(USER_ID, Instant.now(mClock), true));
        mAgentSessionMap.put(Key.ofRemote(2), new AgentSession(USER_ID, Instant.now(mClock), true));

        mAgentSessionMap.clear();
        assertThat(mAgentSessionMap.get(Key.ofRemote(1))).isNull();
        assertThat(mAgentSessionMap.get(Key.ofRemote(2))).isNull();
    }

    @Test
    public void testUpdateSessionsForStrongAuth_updatesSessions() {
        mAgentSessionMap.put(Key.ofRemote(1), new AgentSession(USER_ID, Instant.now(mClock), false));
        mAgentSessionMap.put(Key.ofRemote(2), new AgentSession(USER_ID, Instant.now(mClock), false));

        mAgentSessionMap.updateSessionsForStrongAuth();

        assertThat(mAgentSessionMap.get(Key.ofRemote(1)).hasStrongAuthSinceConnection()).isTrue();
        assertThat(mAgentSessionMap.get(Key.ofRemote(2)).hasStrongAuthSinceConnection()).isTrue();
    }

    private static class FakeClock extends Clock {
        private long mNowMillis = 100000000L;

        @Override
        public Instant instant() {
            return Instant.ofEpochMilli(mNowMillis);
        }

        @Override
        public ZoneId getZone() {
            return ZoneId.systemDefault();
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        public void advanceBy(long millis) {
            mNowMillis += millis;
        }
    }

    @Test
    public void testPutPayload_getRequest_returnsRequest() {
        final UUID uuid = UUID.randomUUID();
        final CrossDeviceAuthenticationSourceDeviceInfo payload =
                new CrossDeviceAuthenticationSourceDeviceInfo.Builder(uuid)
                        .setPackageName("pkg")
                        .setTimestamp(Instant.now(mClock))
                        .build();
        final Key key = Key.ofRemote(1);
        final AgentSession session = new AgentSession(USER_ID, Instant.now(mClock), true);

        mAgentSessionMap.put(key, session);
        mAgentSessionMap.put(key, payload);

        AgentSessionMap.Request request = mAgentSessionMap.getRequest(uuid);
        assertThat(request).isNotNull();
        assertThat(request.getKey()).isEqualTo(key);
        assertThat(request.getSession()).isEqualTo(session);
        assertThat(request.getPayload().getUuid()).isEqualTo(uuid);
    }

    @Test
    public void testPutPayload_getRequest_preservesRolesAndUserId() {
        final UUID uuid = UUID.randomUUID();
        final List<String> roles = List.of("android.app.role.ASSISTANT");
        final CrossDeviceAuthenticationSourceDeviceInfo payload =
                new CrossDeviceAuthenticationSourceDeviceInfo.Builder(uuid)
                        .setPackageName("pkg")
                        .setUserId(USER_ID)
                        .setRoles(roles)
                        .setTimestamp(Instant.now(mClock))
                        .build();
        final Key key = Key.ofRemote(1);
        final AgentSession session = new AgentSession(USER_ID, Instant.now(mClock), true);

        mAgentSessionMap.put(key, session);
        mAgentSessionMap.put(key, payload);

        AgentSessionMap.Request request = mAgentSessionMap.getRequest(uuid);
        assertThat(request).isNotNull();
        assertThat(request.getPayload().getRoles()).containsExactlyElementsIn(roles);
        assertThat(request.getPayload().getUserId()).isEqualTo(USER_ID);
    }

    @Test
    public void testGetRequest_expiredPayload_returnsNull() {
        final UUID uuid = UUID.randomUUID();
        final CrossDeviceAuthenticationSourceDeviceInfo payload =
                new CrossDeviceAuthenticationSourceDeviceInfo.Builder(uuid)
                        .setPackageName("pkg")
                        .setTimestamp(Instant.now(mClock))
                        .build();
        final Key key = Key.ofRemote(1);
        final AgentSession session = new AgentSession(USER_ID, Instant.now(mClock), true);

        mAgentSessionMap.put(key, session);
        mAgentSessionMap.put(key, payload);

        // Advance clock past validity interval (2 minutes)
        mClock.advanceBy(VALIDITY_INTERVAL + 1);

        AgentSessionMap.Request request = mAgentSessionMap.getRequest(uuid);
        assertThat(request).isNull();
    }

    @Test
    public void testRemoveRequest_removesFromCache() {
        final UUID uuid = UUID.randomUUID();
        final CrossDeviceAuthenticationSourceDeviceInfo payload =
                new CrossDeviceAuthenticationSourceDeviceInfo.Builder(uuid)
                        .setPackageName("pkg")
                        .setTimestamp(Instant.now(mClock))
                        .build();
        final Key key = Key.ofRemote(1);
        final AgentSession session = new AgentSession(USER_ID, Instant.now(mClock), true);

        mAgentSessionMap.put(key, session);
        mAgentSessionMap.put(key, payload);

        AgentSessionMap.Request request = mAgentSessionMap.getRequest(uuid);
        assertThat(request).isNotNull();

        mAgentSessionMap.removeRequest(request);

        assertThat(mAgentSessionMap.getRequest(uuid)).isNull();
    }
}
