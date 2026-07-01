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

package com.android.server.display.persistence;

import static com.android.server.testutils.TestUtils.flushLoopers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import static java.nio.charset.StandardCharsets.UTF_8;

import android.os.Handler;
import android.os.Looper;
import android.os.TestLooperManager;
import android.platform.test.annotations.DisableFlags;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.flag.junit.SetFlagsRule;

import androidx.test.platform.app.InstrumentationRegistry;

import com.android.server.display.feature.flags.Flags;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;

public class PersistentDataStoreDelegateTest {
    private static final String OLD_XML_CONTENTS = """
            <?xml version='1.0' encoding='utf-8' standalone='yes' ?>
            <display-manager-state>
              <remembered-wifi-displays>
                <wifi-display deviceAddress="01:20:30:06:88:10" deviceName="someName1"
                    deviceAlias="someAlias1" />
                <wifi-display deviceAddress="08:02:00:10:00:22" deviceName="someName2"
                    deviceAlias="someAlias2" />
              </remembered-wifi-displays>
              <stable-device-values>
                <stable-display-width>1920</stable-display-width>
                <stable-display-height>1080</stable-display-height>
              </stable-device-values>
              <brightness-nits-for-default-display>600</brightness-nits-for-default-display>

              <brightness-configurations>
                <brightness-configuration user-serial="123" package-name="com.example"
                    timestamp="1234">
                  <brightness-curve description="some text">
                    <brightness-point lux="0" nits="13.25"/>
                    <brightness-point lux="20" nits="35.94"/>
                  </brightness-curve>
                  <brightness-corrections>
                    <brightness-correction package-name="com.correction">
                      <scale-and-translate-log scale="0.2" translate="0.3" />
                    </brightness-correction>
                    <brightness-correction package-name="com.correction2">
                      <scale-and-translate-log scale="0.1" translate="0.2" />
                    </brightness-correction>
                    <brightness-correction category="2">
                      <scale-and-translate-log scale="0.2" translate="0.3" />
                    </brightness-correction>
                  </brightness-corrections>
                  <brightness-params collect-color="true" model-timeout="2000"
                      model-lower-bound="0.2" model-upper-bound="0.8" />
                </brightness-configuration>
                <brightness-configuration user-serial="234" package-name="com.example"
                    timestamp="1234">
                  <brightness-curve description="some text">
                    <brightness-point lux="0" nits="13.25"/>
                    <brightness-point lux="20" nits="35.94"/>
                  </brightness-curve>
                </brightness-configuration>
              </brightness-configurations>

              <display-states>
                <display unique-id="test:12345">
                  <color-mode>2</color-mode>
                  <brightness-value user-serial="123">0.23</brightness-value>
                  <brightness-value user-serial="234">0.25</brightness-value>
                  <brightness-configurations>
                    <brightness-configuration user-serial="123" package-name="com.example"
                        timestamp="1234">
                      <brightness-curve description="some text">
                        <brightness-point lux="0" nits="13.25"/>
                        <brightness-point lux="20" nits="35.94"/>
                      </brightness-curve>
                    </brightness-configuration>
                    <brightness-configuration user-serial="234" package-name="com.example"
                        timestamp="1234">
                      <brightness-curve description="some text">
                        <brightness-point lux="0" nits="13.25"/>
                        <brightness-point lux="20" nits="35.94"/>
                      </brightness-curve>
                    </brightness-configuration>
                  </brightness-configurations>
                  <resolution-width>1000</resolution-width>
                  <resolution-height>500</resolution-height>
                  <refresh-rate>70</refresh-rate>
                  <connection-preference>1</connection-preference>
                  <hdr-preference>2</hdr-preference>
                </display>

                <display unique-id="test:678">
                  <color-mode>5</color-mode>
                  <brightness-value user-serial="123">0.73</brightness-value>
                  <brightness-value user-serial="234">0.75</brightness-value>
                  <brightness-configurations>
                    <brightness-configuration user-serial="123" package-name="com.example2"
                        timestamp="809">
                      <brightness-curve description="some text 2">
                        <brightness-point lux="0" nits="33.25"/>
                        <brightness-point lux="30" nits="55.94"/>
                        <brightness-point lux="50" nits="85.94"/>
                      </brightness-curve>
                      <brightness-corrections>
                        <brightness-correction package-name="com.correction.display">
                          <scale-and-translate-log scale="0.25" translate="0.35" />
                        </brightness-correction>
                        <brightness-correction package-name="com.correction.display2">
                          <scale-and-translate-log scale="0.15" translate="0.25" />
                        </brightness-correction>
                        <brightness-correction category="3">
                          <scale-and-translate-log scale="0.25" translate="0.35" />
                        </brightness-correction>
                      </brightness-corrections>
                      <brightness-params collect-color="true" model-timeout="5000"
                          model-lower-bound="0.25" model-upper-bound="0.85" />
                    </brightness-configuration>
                  </brightness-configurations>
                  <resolution-width>1200</resolution-width>
                  <resolution-height>800</resolution-height>
                  <refresh-rate>80</refresh-rate>
                  <connection-preference>2</connection-preference>
                  <hdr-preference>1</hdr-preference>
                </display>
              </display-states>
            </display-manager-state>
            """;

    private static final String NEW_XML_CONTENTS = """
            <?xml version='1.0' encoding='utf-8' standalone='yes' ?>
            <display-manager-state>
              <remembered-wifi-displays>
                <wifi-display deviceAddress="01:20:30:06:88:10" deviceName="someName1"
                    deviceAlias="someAlias1" />
                <wifi-display deviceAddress="08:02:00:10:00:22" deviceName="someName2"
                    deviceAlias="someAlias2" />
              </remembered-wifi-displays>
              <stable-device-values>
                <stable-display-width>1920</stable-display-width>
                <stable-display-height>1080</stable-display-height>
              </stable-device-values>
              <brightness-nits-for-default-display>600</brightness-nits-for-default-display>

              <user-states>
                <user user-serial="0">
                  <display-states>
                    <display unique-id="test:12345">
                      <color-mode>2</color-mode>
                      <display-mode>
                        <resolution-width>1000</resolution-width>
                        <resolution-height>500</resolution-height>
                        <refresh-rate>70</refresh-rate>
                      </display-mode>
                      <connection-preference>1</connection-preference>
                      <hdr-preference>2</hdr-preference>
                    </display>
                    <display unique-id="test:678">
                      <color-mode>5</color-mode>
                      <display-mode>
                        <resolution-width>1200</resolution-width>
                        <resolution-height>800</resolution-height>
                        <refresh-rate>80</refresh-rate>
                      </display-mode>
                      <connection-preference>2</connection-preference>
                      <hdr-preference>1</hdr-preference>
                    </display>
                  </display-states>
                </user>

                <user user-serial="123">
                  <brightness-configuration package-name="com.example" timestamp="1234">
                    <brightness-curve description="some text">
                      <brightness-point lux="0" nits="13.25"/>
                      <brightness-point lux="20" nits="35.94"/>
                    </brightness-curve>
                    <brightness-corrections>
                      <brightness-correction package-name="com.correction">
                        <scale-and-translate-log scale="0.2" translate="0.3" />
                      </brightness-correction>
                      <brightness-correction package-name="com.correction2">
                        <scale-and-translate-log scale="0.1" translate="0.2" />
                      </brightness-correction>
                      <brightness-correction category="2">
                        <scale-and-translate-log scale="0.2" translate="0.3" />
                      </brightness-correction>
                    </brightness-corrections>
                    <brightness-params collect-color="true" model-timeout="2000"
                        model-lower-bound="0.2" model-upper-bound="0.8" />
                  </brightness-configuration>

                  <display-states>
                    <display unique-id="test:12345">
                      <brightness>0.23</brightness>
                      <brightness-configuration package-name="com.example" timestamp="1234">
                        <brightness-curve description="some text">
                          <brightness-point lux="0" nits="13.25"/>
                          <brightness-point lux="20" nits="35.94"/>
                        </brightness-curve>
                      </brightness-configuration>
                    </display>

                    <display unique-id="test:678">
                      <brightness>0.73</brightness>
                      <brightness-configuration package-name="com.example2" timestamp="809">
                        <brightness-curve description="some text 2">
                          <brightness-point lux="0" nits="33.25"/>
                          <brightness-point lux="30" nits="55.94"/>
                          <brightness-point lux="50" nits="85.94"/>
                        </brightness-curve>
                        <brightness-corrections>
                          <brightness-correction package-name="com.correction.display">
                            <scale-and-translate-log scale="0.25" translate="0.35" />
                          </brightness-correction>
                          <brightness-correction package-name="com.correction.display2">
                            <scale-and-translate-log scale="0.15" translate="0.25" />
                          </brightness-correction>
                          <brightness-correction category="3">
                            <scale-and-translate-log scale="0.25" translate="0.35" />
                          </brightness-correction>
                        </brightness-corrections>
                        <brightness-params collect-color="true" model-timeout="5000"
                            model-lower-bound="0.25" model-upper-bound="0.85" />
                      </brightness-configuration>
                    </display>
                  </display-states>
                </user>

                <user user-serial="234">
                  <brightness-configuration package-name="com.example" timestamp="1234">
                    <brightness-curve description="some text">
                      <brightness-point lux="0" nits="13.25"/>
                      <brightness-point lux="20" nits="35.94"/>
                    </brightness-curve>
                  </brightness-configuration>

                  <display-states>
                    <display unique-id="test:12345">
                      <brightness>0.25</brightness>
                      <brightness-configuration package-name="com.example" timestamp="1234">
                        <brightness-curve description="some text">
                          <brightness-point lux="0" nits="13.25"/>
                          <brightness-point lux="20" nits="35.94"/>
                        </brightness-curve>
                      </brightness-configuration>
                    </display>

                    <display unique-id="test:678">
                      <brightness>0.75</brightness>
                    </display>
                  </display-states>
                </user>
              </user-states>
            </display-manager-state>
            """;

    private final Looper mLooper = Looper.getMainLooper();
    private TestLooperManager mLooperManager;
    private final ByteArrayOutputStream mBaos = new ByteArrayOutputStream();
    private boolean mFileDeleted;

    @Rule
    public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    @Before
    public void setUp() {
        try {
            mLooperManager =
                    InstrumentationRegistry.getInstrumentation().acquireLooperManager(mLooper);
        } catch (Throwable t) {
            if (mLooperManager != null) {
                mLooperManager.release();
            }
            throw t;
        }
    }

    @After
    public void tearDown() throws Exception {
        try {
            flushLoopers(mLooperManager);
        } finally {
            if (mLooperManager != null) {
                mLooperManager.release();
            }
        }
    }

    @Test
    @EnableFlags(Flags.FLAG_REFACTOR_PERSISTENT_DATA_STORE)
    public void testMigration() {
        createDelegate(/* doesFileForNewStoreExist= */ false);

        // Create a new store with the expected XML contents
        TestInjector newInjector = new TestInjector();
        PersistentDataStore newDataStore = new PersistentDataStore(newInjector,
                new Handler(mLooper));
        newInjector.setReadStream(new ByteArrayInputStream(NEW_XML_CONTENTS.getBytes(UTF_8)));
        ByteArrayOutputStream newBaos = new ByteArrayOutputStream();
        newInjector.setWriteStream(newBaos);
        newDataStore.loadIfNeeded();
        newDataStore.setDirty();
        newDataStore.saveIfNeeded();
        flushLoopers(mLooperManager);

        assertEquals(newBaos.toString(UTF_8), mBaos.toString(UTF_8));
    }

    @Test
    @DisableFlags(Flags.FLAG_REFACTOR_PERSISTENT_DATA_STORE)
    public void testDoesNotMigrateIfFlagDisabled() {
        createDelegate(/* doesFileForNewStoreExist= */ false);
        assertEquals(0, mBaos.size());
    }

    @Test
    @EnableFlags(Flags.FLAG_REFACTOR_PERSISTENT_DATA_STORE)
    public void testDoesNotMigrateIfFileExists() {
        createDelegate(/* doesFileForNewStoreExist= */ true);
        assertEquals(0, mBaos.size());
    }

    @Test
    @DisableFlags(Flags.FLAG_REFACTOR_PERSISTENT_DATA_STORE)
    public void testDeleteFileForNewStoreWhenFlagDisabled() {
        createDelegate(/* doesFileForNewStoreExist= */ true);
        assertTrue(mFileDeleted);
    }

    private void createDelegate(boolean doesFileForNewStoreExist) {
        Handler handler = new Handler(mLooper);

        TestInjector injectorForOldStore = new TestInjector();
        injectorForOldStore.setReadStream(
                new ByteArrayInputStream(OLD_XML_CONTENTS.getBytes(UTF_8)));

        TestInjector injectorForNewStore = new TestInjector() {
            @Override
            public boolean doesFileExist() {
                return doesFileForNewStoreExist;
            }

            @Override
            void deleteFile() {
                mFileDeleted = true;
            }
        };
        injectorForNewStore.setWriteStream(mBaos);

        new PersistentDataStoreDelegate(injectorForOldStore, injectorForNewStore, handler);
        flushLoopers(mLooperManager);
    }
}
