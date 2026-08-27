/*
 * Copyright (C) 2017 The Android Open Source Project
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
package com.android.server.locksettings;

import static org.junit.Assert.assertFalse;

import android.content.Context;
import android.os.IBinder;
import android.os.RemoteException;
import android.os.UserManager;

import com.android.server.security.weaver.MockWeaverService;
import com.android.server.security.weaver.PasswordSlotManagerTestable;
import com.android.server.security.weaver.WeaverConnectionTestable;

import java.security.KeyStore;
import java.security.NoSuchAlgorithmException;
import java.security.spec.InvalidKeySpecException;
import java.time.Duration;
import java.time.Instant;
import java.util.function.Supplier;

import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;

public class MockSyntheticPasswordManager extends SyntheticPasswordManager {

    private final WeaverConnectionTestable mWeaverConnection;

    public MockSyntheticPasswordManager(
            Context context,
            LockSettingsStorage storage,
            UserManager userManager,
            PasswordSlotManagerTestable passwordSlotManager,
            KeyStore keyStore,
            Duration previousCredentialValidityPeriod,
            Supplier<Instant> systemTime,
            Supplier<Duration> timeSinceBoot) {
        this(
                context,
                storage,
                userManager,
                new WeaverConnectionTestable(passwordSlotManager),
                keyStore,
                previousCredentialValidityPeriod,
                systemTime,
                timeSinceBoot);
    }

    private MockSyntheticPasswordManager(
            Context context,
            LockSettingsStorage storage,
            UserManager userManager,
            WeaverConnectionTestable weaverConnection,
            KeyStore keyStore,
            Duration previousCredentialValidityPeriod,
            Supplier<Instant> systemTime,
            Supplier<Duration> timeSinceBoot) {
        super(
                context,
                storage,
                userManager,
                weaverConnection,
                keyStore,
                previousCredentialValidityPeriod,
                systemTime,
                timeSinceBoot);
        mWeaverConnection = weaverConnection;
    }

    @Override
    protected long sidFromPasswordHandle(byte[] handle) {
        return new FakeGateKeeperService.VerifyHandle(handle).sid;
    }

    @Override
    protected byte[] scrypt(byte[] password, byte[] salt, int n, int r, int p, int outLen) {
        try {
            char[] passwordChars = new char[password.length];
            for (int i = 0; i < password.length; i++) {
                passwordChars[i] = (char) password[i];
            }
            PBEKeySpec spec = new PBEKeySpec(passwordChars, salt, 10, outLen * 8);
            SecretKeyFactory f = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA1");
            return f.generateSecret(spec).getEncoded();
        } catch (InvalidKeySpecException | NoSuchAlgorithmException e) {
            e.printStackTrace();
            return null;
        }
    }

    /** Enables MockWeaverService. */
    public void enableWeaver() {
        enableWeaverAidl();
    }

    /** Enables MockWeaverService with the current (AIDL) interface. */
    public void enableWeaverAidl() {
        assertFalse(isWeaverEnabled());
        mWeaverConnection.enableAidl();
    }

    /** Enables MockWeaverService with the old (HIDL) interface. */
    public void enableWeaverHidl() {
        assertFalse(isWeaverEnabled());
        mWeaverConnection.enableHidl();
    }

    public boolean isWeaverEnabled() {
        return mWeaverConnection.isEnabled();
    }

    public IBinder getWeaverMockBinder() {
        return mWeaverConnection.getMockBinder();
    }

    public WeaverConnectionTestable getWeaverConnectionTestable() {
        return mWeaverConnection;
    }

    public int getSumOfWeaverFailureCounters() {
        return mWeaverConnection.getSumOfFailureCounters();
    }

    /** Returns the Weaver slots. The caller should not modify them. */
    public MockWeaverService.WeaverSlot[] getWeaverSlots() {
        return mWeaverConnection.getSlots();
    }

    /** Injects an exception to be returned by the next getConfig call to Weaver. */
    public void injectWeaverGetConfigException(RemoteException e) {
        mWeaverConnection.injectGetConfigException(e);
    }

    /** Injects a response to be returned by the next read from Weaver. */
    public void injectWeaverReadResponse(int status, Duration timeout) {
        mWeaverConnection.injectReadResponse(status, timeout);
    }

    /** Injects a timeout to be returned by the next getTimeout call to Weaver. */
    public void injectWeaverTimeout(Duration timeout) {
        mWeaverConnection.injectTimeout(timeout);
    }
}
