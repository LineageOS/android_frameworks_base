/*
 * Copyright (C) 2020 The Android Open Source Project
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

package com.android.server.powerstats;

import static com.google.common.truth.Truth.assertThat;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import android.content.Context;
import android.hardware.power.stats.Channel;
import android.hardware.power.stats.EnergyConsumer;
import android.hardware.power.stats.EnergyConsumerAttribution;
import android.hardware.power.stats.EnergyConsumerResult;
import android.hardware.power.stats.EnergyMeasurement;
import android.hardware.power.stats.PowerEntity;
import android.hardware.power.stats.State;
import android.hardware.power.stats.StateResidency;
import android.hardware.power.stats.StateResidencyResult;
import android.os.Binder;
import android.os.Bundle;
import android.os.IBinder;
import android.os.IPowerStatsService;
import android.os.Looper;
import android.os.PowerMonitor;
import android.os.PowerMonitorReadings;
import android.os.ResultReceiver;
import android.platform.test.flag.junit.SetFlagsRule;
import android.provider.DeviceConfig;
import android.provider.DeviceConfigInterface;
import android.util.IntArray;

import androidx.test.InstrumentationRegistry;

import com.android.internal.os.Clock;
import com.android.server.SystemService;
import com.android.server.flags.Flags;
import com.android.server.powerstats.PowerStatsHALWrapper.IPowerStatsHALWrapper;
import com.android.server.powerstats.ProtoStreamUtils.ChannelUtils;
import com.android.server.powerstats.ProtoStreamUtils.EnergyConsumerUtils;
import com.android.server.powerstats.ProtoStreamUtils.PowerEntityUtils;
import com.android.server.powerstats.nano.PowerEntityProto;
import com.android.server.powerstats.nano.PowerStatsServiceMeterProto;
import com.android.server.powerstats.nano.PowerStatsServiceModelProto;
import com.android.server.powerstats.nano.PowerStatsServiceResidencyProto;
import com.android.server.powerstats.nano.StateProto;
import com.android.server.powerstats.nano.StateResidencyProto;
import com.android.server.powerstats.nano.StateResidencyResultProto;
import com.android.server.testutils.FakeDeviceConfigInterface;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.stream.Collectors;

/**
 * Tests for {@link com.android.server.powerstats.PowerStatsService}.
 *
 * <p>Build/Install/Run: atest FrameworksServicesTests:PowerStatsServiceTest
 */
public class PowerStatsServiceTest {
    private static final String TAG = PowerStatsServiceTest.class.getSimpleName();
    private static final String DATA_STORAGE_SUBDIR = "powerstatstest";
    private static final String METER_FILENAME = "log.powerstats.metertest.0";
    private static final String MODEL_FILENAME = "log.powerstats.modeltest.0";
    private static final String RESIDENCY_FILENAME = "log.powerstats.residencytest.0";
    private static final String PROTO_OUTPUT_FILENAME = "powerstats.proto";
    private static final String CHANNEL_NAME = "channelname";
    private static final String CHANNEL_SUBSYSTEM = "channelsubsystem";
    private static final String POWER_ENTITY_NAME = "powerentityinfo";
    private static final String STATE_NAME = "stateinfo";
    private static final String ENERGY_CONSUMER_NAME = "energyconsumer";
    private static final String METER_CACHE_FILENAME = "meterCacheTest";
    private static final String MODEL_CACHE_FILENAME = "modelCacheTest";
    private static final String RESIDENCY_CACHE_FILENAME = "residencyCacheTest";
    private static final int ENERGY_METER_COUNT = 8;
    private static final int ENERGY_CONSUMER_COUNT = 2;
    private static final int ENERGY_CONSUMER_ATTRIBUTION_COUNT = 5;
    private static final int POWER_ENTITY_COUNT = 3;
    private static final int STATE_INFO_COUNT = 5;
    private static final int STATE_RESIDENCY_COUNT = 4;
    private static final int APP_UID = 10042;

    @Rule public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    private final Context mContext = InstrumentationRegistry.getInstrumentation().getContext();
    private PowerStatsService mService;
    private TestPowerStatsHALWrapper mPowerStatsHALWrapper = new TestPowerStatsHALWrapper();
    private File mDataStorageDir;
    private TimerTrigger mTimerTrigger;
    private BatteryTrigger mBatteryTrigger;
    private PowerStatsLogger mPowerStatsLogger;
    private MockClock mMockClock = new MockClock();
    private DeviceConfigInterface mMockDeviceConfig = new FakeDeviceConfigInterface();
    private IntervalRandomNoiseGenerator mMockNoiseGenerator = new IntervalRandomNoiseGenerator(42);

    private class MockClock extends Clock {
        public long realtime;

        @Override
        public long elapsedRealtime() {
            return realtime;
        }
    }

    private final IntArray mFinePowerMonitorsPermissionGranted = new IntArray();

    private final PowerStatsService.Injector mInjector =
            new PowerStatsService.Injector() {

                @Override
                Clock getClock() {
                    return mMockClock;
                }

                @Override
                File createDataStoragePath() {
                    if (mDataStorageDir == null) {
                        try {
                            mDataStorageDir =
                                    Files.createTempDirectory(DATA_STORAGE_SUBDIR).toFile();
                        } catch (IOException e) {
                            throw new AssertionError("Could not create temp directory.", e);
                        }
                    }

                    return mDataStorageDir;
                }

                @Override
                String createMeterFilename() {
                    return METER_FILENAME;
                }

                @Override
                String createModelFilename() {
                    return MODEL_FILENAME;
                }

                @Override
                String createResidencyFilename() {
                    return RESIDENCY_FILENAME;
                }

                @Override
                String createMeterCacheFilename() {
                    return METER_CACHE_FILENAME;
                }

                @Override
                String createModelCacheFilename() {
                    return MODEL_CACHE_FILENAME;
                }

                @Override
                String createResidencyCacheFilename() {
                    return RESIDENCY_CACHE_FILENAME;
                }

                @Override
                IPowerStatsHALWrapper getPowerStatsHALWrapperImpl() {
                    return mPowerStatsHALWrapper;
                }

                @Override
                PowerStatsLogger createPowerStatsLogger(
                        Context context,
                        Looper looper,
                        File dataStoragePath,
                        String meterFilename,
                        String meterCacheFilename,
                        String modelFilename,
                        String modelCacheFilename,
                        String residencyFilename,
                        String residencyCacheFilename,
                        IPowerStatsHALWrapper powerStatsHALWrapper) {
                    mPowerStatsLogger =
                            new PowerStatsLogger(
                                    context,
                                    looper,
                                    dataStoragePath,
                                    meterFilename,
                                    meterCacheFilename,
                                    modelFilename,
                                    modelCacheFilename,
                                    residencyFilename,
                                    residencyCacheFilename,
                                    powerStatsHALWrapper);
                    return mPowerStatsLogger;
                }

                @Override
                BatteryTrigger createBatteryTrigger(
                        Context context, PowerStatsLogger powerStatsLogger) {
                    mBatteryTrigger =
                            new BatteryTrigger(
                                    context, powerStatsLogger, false /* trigger enabled */);
                    return mBatteryTrigger;
                }

                @Override
                TimerTrigger createTimerTrigger(
                        Context context, PowerStatsLogger powerStatsLogger) {
                    mTimerTrigger =
                            new TimerTrigger(
                                    context, powerStatsLogger, false /* trigger enabled */);
                    return mTimerTrigger;
                }

                DeviceConfigInterface getDeviceConfig() {
                    return mMockDeviceConfig;
                }

                @Override
                IntervalRandomNoiseGenerator createIntervalRandomNoiseGenerator() {
                    return mMockNoiseGenerator;
                }

                @Override
                boolean checkFinePowerMonitorsPermission(Context context, int callingUid) {
                    return mFinePowerMonitorsPermissionGranted.contains(callingUid);
                }
            };

    public static final class TestPowerStatsHALWrapper implements IPowerStatsHALWrapper {
        public RuntimeException exception;
        public EnergyConsumerResult[] energyConsumerResults;
        public EnergyMeasurement[] energyMeasurements;
        public boolean failBatchQuery = false;
        public boolean[] failConsumerIds = new boolean[ENERGY_CONSUMER_COUNT];
        public boolean failMeasurementBatchQuery = false;
        public boolean[] failMeasurementIds = new boolean[ENERGY_METER_COUNT];
        public boolean binderAlive = true;
        public IBinder ibinder =
                new Binder() {
                    @Override
                    public boolean isBinderAlive() {
                        return binderAlive;
                    }
                };
        public boolean changeBinderOnBatchQuery = false;
        public boolean changeBinderOnGetEnergyConsumerInfo = false;
        public int getEnergyConsumedCallCount = 0;
        public int readEnergyMeterCallCount = 0;

        @Override
        public PowerEntity[] getPowerEntityInfo() {
            PowerEntity[] powerEntityList = new PowerEntity[POWER_ENTITY_COUNT];
            for (int i = 0; i < powerEntityList.length; i++) {
                powerEntityList[i] = new PowerEntity();
                powerEntityList[i].id = i;
                powerEntityList[i].name = new String(POWER_ENTITY_NAME + i);
                powerEntityList[i].states = new State[STATE_INFO_COUNT];
                for (int j = 0; j < powerEntityList[i].states.length; j++) {
                    powerEntityList[i].states[j] = new State();
                    powerEntityList[i].states[j].id = j;
                    powerEntityList[i].states[j].name = new String(STATE_NAME + j);
                }
            }
            return powerEntityList;
        }

        @Override
        public StateResidencyResult[] getStateResidency(int[] powerEntityIds) {
            if (exception != null) {
                throw exception;
            }
            StateResidencyResult[] stateResidencyResultList =
                    new StateResidencyResult[POWER_ENTITY_COUNT];
            for (int i = 0; i < stateResidencyResultList.length; i++) {
                stateResidencyResultList[i] = new StateResidencyResult();
                stateResidencyResultList[i].id = i;
                stateResidencyResultList[i].stateResidencyData =
                        new StateResidency[STATE_RESIDENCY_COUNT];
                for (int j = 0; j < stateResidencyResultList[i].stateResidencyData.length; j++) {
                    stateResidencyResultList[i].stateResidencyData[j] = new StateResidency();
                    stateResidencyResultList[i].stateResidencyData[j].id = j;
                    stateResidencyResultList[i].stateResidencyData[j].totalTimeInStateMs = j;
                    stateResidencyResultList[i].stateResidencyData[j].totalStateEntryCount = j;
                    stateResidencyResultList[i].stateResidencyData[j].lastEntryTimestampMs = j;
                }
            }

            return stateResidencyResultList;
        }

        @Override
        public EnergyConsumer[] getEnergyConsumerInfo() {
            if (changeBinderOnGetEnergyConsumerInfo) {
                ibinder = new Binder();
                changeBinderOnGetEnergyConsumerInfo = false;
            }
            EnergyConsumer[] energyConsumerList = new EnergyConsumer[ENERGY_CONSUMER_COUNT];
            for (int i = 0; i < energyConsumerList.length; i++) {
                energyConsumerList[i] = new EnergyConsumer();
                energyConsumerList[i].id = i;
                energyConsumerList[i].ordinal = i;
                energyConsumerList[i].type = (byte) i;
                energyConsumerList[i].name = new String(ENERGY_CONSUMER_NAME + i);
            }
            return energyConsumerList;
        }

        private void buildEnergyConsumerResult() {
            energyConsumerResults = new EnergyConsumerResult[ENERGY_CONSUMER_COUNT];
            for (int i = 0; i < energyConsumerResults.length; i++) {
                energyConsumerResults[i] = new EnergyConsumerResult();
                energyConsumerResults[i].id = i;
                energyConsumerResults[i].timestampMs = i;
                energyConsumerResults[i].energyUWs = i;
                energyConsumerResults[i].attribution =
                        new EnergyConsumerAttribution[ENERGY_CONSUMER_ATTRIBUTION_COUNT];
                for (int j = 0; j < energyConsumerResults[i].attribution.length; j++) {
                    energyConsumerResults[i].attribution[j] = new EnergyConsumerAttribution();
                    energyConsumerResults[i].attribution[j].uid = j;
                    energyConsumerResults[i].attribution[j].energyUWs = j;
                }
            }
        }

        @Override
        public EnergyConsumerResult[] getEnergyConsumed(int[] energyConsumerIds) {
            getEnergyConsumedCallCount++;
            if (exception != null) {
                throw exception;
            }
            if (failBatchQuery && energyConsumerIds.length > 1) {
                if (changeBinderOnBatchQuery) {
                    ibinder = new Binder();
                }
                throw new IllegalArgumentException("Batch query failed");
            }
            if (energyConsumerIds.length == 1) {
                int id = energyConsumerIds[0];
                if (id >= 0 && id < failConsumerIds.length && failConsumerIds[id]) {
                    throw new IllegalArgumentException("Single query failed for ID " + id);
                }
                // Return only the requested result
                if (energyConsumerResults != null) {
                    for (EnergyConsumerResult result : energyConsumerResults) {
                        if (result.id == id) {
                            return new EnergyConsumerResult[] {result};
                        }
                    }
                }
                return new EnergyConsumerResult[0];
            }
            return energyConsumerResults;
        }

        @Override
        public IBinder getBinder() {
            return ibinder;
        }

        @Override
        public Channel[] getEnergyMeterInfo() {
            Channel[] energyMeterList = new Channel[ENERGY_METER_COUNT];
            for (int i = 0; i < energyMeterList.length; i++) {
                energyMeterList[i] = new Channel();
                energyMeterList[i].id = i;
                energyMeterList[i].name = new String(CHANNEL_NAME + i);
                energyMeterList[i].subsystem = new String(CHANNEL_SUBSYSTEM + i);
            }
            return energyMeterList;
        }

        private void buildEnergyMeasurements() {
            energyMeasurements = new EnergyMeasurement[ENERGY_METER_COUNT];
            for (int i = 0; i < energyMeasurements.length; i++) {
                energyMeasurements[i] = new EnergyMeasurement();
                energyMeasurements[i].id = i;
                energyMeasurements[i].timestampMs = i;
                energyMeasurements[i].durationMs = i;
                energyMeasurements[i].energyUWs = i;
            }
        }

        @Override
        public EnergyMeasurement[] readEnergyMeter(int[] channelIds) {
            readEnergyMeterCallCount++;
            if (exception != null) {
                throw exception;
            }
            if (failMeasurementBatchQuery && channelIds.length > 1) {
                if (changeBinderOnBatchQuery) {
                    ibinder = new Binder();
                }
                throw new IllegalArgumentException("Batch query failed");
            }
            if (channelIds.length == 1) {
                int id = channelIds[0];
                if (id >= 0 && id < failMeasurementIds.length && failMeasurementIds[id]) {
                    throw new IllegalArgumentException("Single query failed for ID " + id);
                }
                // Return only the requested result
                if (energyMeasurements != null) {
                    for (EnergyMeasurement measurement : energyMeasurements) {
                        if (measurement.id == id) {
                            return new EnergyMeasurement[] {measurement};
                        }
                    }
                }
                return new EnergyMeasurement[0];
            }
            return energyMeasurements;
        }

        @Override
        public boolean isInitialized() {
            return true;
        }
    }

    @Before
    public void setUp() {
        mService = new PowerStatsService(mContext, mInjector);
        mSetFlagsRule.enableFlags(Flags.FLAG_POWERSTATS_HAL_CRASH_MITIGATION);
    }

    @Test
    public void testWrittenMeterDataMatchesReadIncidentReportData()
            throws InterruptedException, IOException {
        mService.onBootPhase(SystemService.PHASE_BOOT_COMPLETED);
        mPowerStatsHALWrapper.buildEnergyMeasurements();

        // Write data to on-device storage.
        mTimerTrigger.logPowerStatsData(PowerStatsLogger.MSG_LOG_TO_DATA_STORAGE_HIGH_FREQUENCY);

        // The above call puts a message on a handler.  Wait for
        // it to be processed.
        Thread.sleep(100);

        // Write on-device storage to an incident report.
        File incidentReport = new File(mDataStorageDir, PROTO_OUTPUT_FILENAME);
        FileOutputStream fos = new FileOutputStream(incidentReport);
        mPowerStatsLogger.writeMeterDataToFile(fos.getFD());

        // Read the incident report in to a byte array.
        FileInputStream fis = new FileInputStream(incidentReport);
        byte[] fileContent = new byte[(int) incidentReport.length()];
        fis.read(fileContent);

        // Parse the incident data into a PowerStatsServiceMeterProto object.
        PowerStatsServiceMeterProto pssProto = PowerStatsServiceMeterProto.parseFrom(fileContent);

        // Validate the channel array matches what was written to on-device storage.
        assertTrue(pssProto.channel.length == ENERGY_METER_COUNT);
        for (int i = 0; i < pssProto.channel.length; i++) {
            assertTrue(pssProto.channel[i].id == i);
            assertTrue(pssProto.channel[i].name.equals(CHANNEL_NAME + i));
            assertTrue(pssProto.channel[i].subsystem.equals(CHANNEL_SUBSYSTEM + i));
        }

        // Validate the energyMeasurement array matches what was written to on-device storage.
        assertTrue(pssProto.energyMeasurement.length == ENERGY_METER_COUNT);
        for (int i = 0; i < pssProto.energyMeasurement.length; i++) {
            assertTrue(pssProto.energyMeasurement[i].id == i);
            assertTrue(
                    pssProto.energyMeasurement[i].timestampMs
                            == i + mPowerStatsLogger.getStartWallTime());
            assertTrue(pssProto.energyMeasurement[i].durationMs == i);
            assertTrue(pssProto.energyMeasurement[i].energyUws == i);
        }
    }

    @Test
    public void testWrittenModelDataMatchesReadIncidentReportData()
            throws InterruptedException, IOException {
        mService.onBootPhase(SystemService.PHASE_BOOT_COMPLETED);

        mPowerStatsHALWrapper.buildEnergyConsumerResult();

        // Write data to on-device storage.
        mTimerTrigger.logPowerStatsData(PowerStatsLogger.MSG_LOG_TO_DATA_STORAGE_LOW_FREQUENCY);

        // The above call puts a message on a handler.  Wait for
        // it to be processed.
        Thread.sleep(100);

        // Write on-device storage to an incident report.
        File incidentReport = new File(mDataStorageDir, PROTO_OUTPUT_FILENAME);
        FileOutputStream fos = new FileOutputStream(incidentReport);
        mPowerStatsLogger.writeModelDataToFile(fos.getFD());

        // Read the incident report in to a byte array.
        FileInputStream fis = new FileInputStream(incidentReport);
        byte[] fileContent = new byte[(int) incidentReport.length()];
        fis.read(fileContent);

        // Parse the incident data into a PowerStatsServiceModelProto object.
        PowerStatsServiceModelProto pssProto = PowerStatsServiceModelProto.parseFrom(fileContent);

        // Validate the energyConsumer array matches what was written to on-device storage.
        assertTrue(pssProto.energyConsumer.length == ENERGY_CONSUMER_COUNT);
        for (int i = 0; i < pssProto.energyConsumer.length; i++) {
            assertTrue(pssProto.energyConsumer[i].id == i);
        }

        // Validate the energyConsumerResult array matches what was written to on-device storage.
        assertTrue(pssProto.energyConsumerResult.length == ENERGY_CONSUMER_COUNT);
        for (int i = 0; i < pssProto.energyConsumerResult.length; i++) {
            assertTrue(pssProto.energyConsumerResult[i].id == i);
            assertTrue(
                    pssProto.energyConsumerResult[i].timestampMs
                            == i + mPowerStatsLogger.getStartWallTime());
            assertTrue(pssProto.energyConsumerResult[i].energyUws == i);
            assertTrue(
                    pssProto.energyConsumerResult[i].attribution.length
                            == ENERGY_CONSUMER_ATTRIBUTION_COUNT);
            for (int j = 0; j < pssProto.energyConsumerResult[i].attribution.length; j++) {
                assertTrue(pssProto.energyConsumerResult[i].attribution[j].uid == j);
                assertTrue(pssProto.energyConsumerResult[i].attribution[j].energyUws == j);
            }
        }
    }

    @Test
    public void testWrittenResidencyDataMatchesReadIncidentReportData()
            throws InterruptedException, IOException {
        mService.onBootPhase(SystemService.PHASE_BOOT_COMPLETED);

        // Write data to on-device storage.
        mBatteryTrigger.logPowerStatsData(PowerStatsLogger.MSG_LOG_TO_DATA_STORAGE_BATTERY_DROP);

        // The above call puts a message on a handler.  Wait for
        // it to be processed.
        Thread.sleep(100);

        // Write on-device storage to an incident report.
        File incidentReport = new File(mDataStorageDir, PROTO_OUTPUT_FILENAME);
        FileOutputStream fos = new FileOutputStream(incidentReport);
        mPowerStatsLogger.writeResidencyDataToFile(fos.getFD());

        // Read the incident report in to a byte array.
        FileInputStream fis = new FileInputStream(incidentReport);
        byte[] fileContent = new byte[(int) incidentReport.length()];
        fis.read(fileContent);

        // Parse the incident data into a PowerStatsServiceResidencyProto object.
        PowerStatsServiceResidencyProto pssProto =
                PowerStatsServiceResidencyProto.parseFrom(fileContent);

        // Validate the powerEntity array matches what was written to on-device storage.
        assertTrue(pssProto.powerEntity.length == POWER_ENTITY_COUNT);
        for (int i = 0; i < pssProto.powerEntity.length; i++) {
            PowerEntityProto powerEntity = pssProto.powerEntity[i];
            assertTrue(powerEntity.id == i);
            assertTrue(powerEntity.name.equals(POWER_ENTITY_NAME + i));
            for (int j = 0; j < powerEntity.states.length; j++) {
                StateProto state = powerEntity.states[j];
                assertTrue(state.id == j);
                assertTrue(state.name.equals(STATE_NAME + j));
            }
        }

        // Validate the stateResidencyResult array matches what was written to on-device storage.
        assertTrue(pssProto.stateResidencyResult.length == POWER_ENTITY_COUNT);
        for (int i = 0; i < pssProto.stateResidencyResult.length; i++) {
            StateResidencyResultProto stateResidencyResult = pssProto.stateResidencyResult[i];
            assertTrue(stateResidencyResult.id == i);
            assertTrue(stateResidencyResult.stateResidencyData.length == STATE_RESIDENCY_COUNT);
            for (int j = 0; j < stateResidencyResult.stateResidencyData.length; j++) {
                StateResidencyProto stateResidency = stateResidencyResult.stateResidencyData[j];
                assertTrue(stateResidency.id == j);
                assertTrue(stateResidency.totalTimeInStateMs == j);
                assertTrue(stateResidency.totalStateEntryCount == j);
                assertTrue(
                        stateResidency.lastEntryTimestampMs
                                == j + mPowerStatsLogger.getStartWallTime());
            }
        }
    }

    @Test
    public void testCorruptOnDeviceMeterStorage() throws IOException {
        mService.onBootPhase(SystemService.PHASE_BOOT_COMPLETED);

        // Generate random array of bytes to emulate corrupt data.
        Random rd = new Random();
        byte[] bytes = new byte[100];
        rd.nextBytes(bytes);

        // Store corrupt data in on-device storage.  Add fake timestamp to filename
        // to match format expected by FileRotator.
        File onDeviceStorageFile = new File(mDataStorageDir, METER_FILENAME + ".1234-2234");
        FileOutputStream onDeviceStorageFos = new FileOutputStream(onDeviceStorageFile);
        onDeviceStorageFos.write(bytes);
        onDeviceStorageFos.close();

        // Write on-device storage to an incident report.
        File incidentReport = new File(mDataStorageDir, PROTO_OUTPUT_FILENAME);
        FileOutputStream incidentReportFos = new FileOutputStream(incidentReport);
        mPowerStatsLogger.writeMeterDataToFile(incidentReportFos.getFD());

        // Read the incident report in to a byte array.
        FileInputStream fis = new FileInputStream(incidentReport);
        byte[] fileContent = new byte[(int) incidentReport.length()];
        fis.read(fileContent);

        // Parse the incident data into a PowerStatsServiceMeterProto object.
        PowerStatsServiceMeterProto pssProto = PowerStatsServiceMeterProto.parseFrom(fileContent);

        // Valid channel data is written to the incident report in the call to
        // mPowerStatsLogger.writeMeterDataToFile().
        assertTrue(pssProto.channel.length == ENERGY_METER_COUNT);
        for (int i = 0; i < pssProto.channel.length; i++) {
            assertTrue(pssProto.channel[i].id == i);
            assertTrue(pssProto.channel[i].name.equals(CHANNEL_NAME + i));
            assertTrue(pssProto.channel[i].subsystem.equals(CHANNEL_SUBSYSTEM + i));
        }

        // No energyMeasurements should be written to the incident report since it
        // is all corrupt (random bytes generated above).
        assertTrue(pssProto.energyMeasurement.length == 0);
    }

    @Test
    public void testCorruptOnDeviceModelStorage() throws IOException {
        mService.onBootPhase(SystemService.PHASE_BOOT_COMPLETED);

        // Generate random array of bytes to emulate corrupt data.
        Random rd = new Random();
        byte[] bytes = new byte[100];
        rd.nextBytes(bytes);

        // Store corrupt data in on-device storage.  Add fake timestamp to filename
        // to match format expected by FileRotator.
        File onDeviceStorageFile = new File(mDataStorageDir, MODEL_FILENAME + ".1234-2234");
        FileOutputStream onDeviceStorageFos = new FileOutputStream(onDeviceStorageFile);
        onDeviceStorageFos.write(bytes);
        onDeviceStorageFos.close();

        // Write on-device storage to an incident report.
        File incidentReport = new File(mDataStorageDir, PROTO_OUTPUT_FILENAME);
        FileOutputStream incidentReportFos = new FileOutputStream(incidentReport);
        mPowerStatsLogger.writeModelDataToFile(incidentReportFos.getFD());

        // Read the incident report in to a byte array.
        FileInputStream fis = new FileInputStream(incidentReport);
        byte[] fileContent = new byte[(int) incidentReport.length()];
        fis.read(fileContent);

        // Parse the incident data into a PowerStatsServiceModelProto object.
        PowerStatsServiceModelProto pssProto = PowerStatsServiceModelProto.parseFrom(fileContent);

        // Valid energyConsumer data is written to the incident report in the call to
        // mPowerStatsLogger.writeModelDataToFile().
        assertTrue(pssProto.energyConsumer.length == ENERGY_CONSUMER_COUNT);
        for (int i = 0; i < pssProto.energyConsumer.length; i++) {
            assertTrue(pssProto.energyConsumer[i].id == i);
        }

        // No energyConsumerResults should be written to the incident report since it
        // is all corrupt (random bytes generated above).
        assertTrue(pssProto.energyConsumerResult.length == 0);
    }

    @Test
    public void testCorruptOnDeviceResidencyStorage() throws IOException {
        mService.onBootPhase(SystemService.PHASE_BOOT_COMPLETED);

        // Generate random array of bytes to emulate corrupt data.
        Random rd = new Random();
        byte[] bytes = new byte[100];
        rd.nextBytes(bytes);

        // Store corrupt data in on-device storage.  Add fake timestamp to filename
        // to match format expected by FileRotator.
        File onDeviceStorageFile = new File(mDataStorageDir, RESIDENCY_FILENAME + ".1234-2234");
        FileOutputStream onDeviceStorageFos = new FileOutputStream(onDeviceStorageFile);
        onDeviceStorageFos.write(bytes);
        onDeviceStorageFos.close();

        // Write on-device storage to an incident report.
        File incidentReport = new File(mDataStorageDir, PROTO_OUTPUT_FILENAME);
        FileOutputStream incidentReportFos = new FileOutputStream(incidentReport);
        mPowerStatsLogger.writeResidencyDataToFile(incidentReportFos.getFD());

        // Read the incident report in to a byte array.
        FileInputStream fis = new FileInputStream(incidentReport);
        byte[] fileContent = new byte[(int) incidentReport.length()];
        fis.read(fileContent);

        // Parse the incident data into a PowerStatsServiceResidencyProto object.
        PowerStatsServiceResidencyProto pssProto =
                PowerStatsServiceResidencyProto.parseFrom(fileContent);

        // Valid powerEntity data is written to the incident report in the call to
        // mPowerStatsLogger.writeResidencyDataToFile().
        assertTrue(pssProto.powerEntity.length == POWER_ENTITY_COUNT);
        for (int i = 0; i < pssProto.powerEntity.length; i++) {
            PowerEntityProto powerEntity = pssProto.powerEntity[i];
            assertTrue(powerEntity.id == i);
            assertTrue(powerEntity.name.equals(POWER_ENTITY_NAME + i));
            for (int j = 0; j < powerEntity.states.length; j++) {
                StateProto state = powerEntity.states[j];
                assertTrue(state.id == j);
                assertTrue(state.name.equals(STATE_NAME + j));
            }
        }

        // No stateResidencyResults should be written to the incident report since it
        // is all corrupt (random bytes generated above).
        assertTrue(pssProto.stateResidencyResult.length == 0);
    }

    @Test
    public void testNotEnoughBytesAfterMeterLengthField() throws IOException {
        mService.onBootPhase(SystemService.PHASE_BOOT_COMPLETED);

        // Create corrupt data.
        // Length field is correct, but there is no data following the length.
        ByteArrayOutputStream data = new ByteArrayOutputStream();
        data.write(ByteBuffer.allocate(4).putInt(50).array());
        byte[] test = data.toByteArray();

        // Store corrupt data in on-device storage.  Add fake timestamp to filename
        // to match format expected by FileRotator.
        File onDeviceStorageFile = new File(mDataStorageDir, METER_FILENAME + ".1234-2234");
        FileOutputStream onDeviceStorageFos = new FileOutputStream(onDeviceStorageFile);
        onDeviceStorageFos.write(data.toByteArray());
        onDeviceStorageFos.close();

        // Write on-device storage to an incident report.
        File incidentReport = new File(mDataStorageDir, PROTO_OUTPUT_FILENAME);
        FileOutputStream incidentReportFos = new FileOutputStream(incidentReport);
        mPowerStatsLogger.writeMeterDataToFile(incidentReportFos.getFD());

        // Read the incident report in to a byte array.
        FileInputStream fis = new FileInputStream(incidentReport);
        byte[] fileContent = new byte[(int) incidentReport.length()];
        fis.read(fileContent);

        // Parse the incident data into a PowerStatsServiceMeterProto object.
        PowerStatsServiceMeterProto pssProto = PowerStatsServiceMeterProto.parseFrom(fileContent);

        // Valid channel data is written to the incident report in the call to
        // mPowerStatsLogger.writeMeterDataToFile().
        assertTrue(pssProto.channel.length == ENERGY_METER_COUNT);
        for (int i = 0; i < pssProto.channel.length; i++) {
            assertTrue(pssProto.channel[i].id == i);
            assertTrue(pssProto.channel[i].name.equals(CHANNEL_NAME + i));
            assertTrue(pssProto.channel[i].subsystem.equals(CHANNEL_SUBSYSTEM + i));
        }

        // No energyMeasurements should be written to the incident report since the
        // input buffer had only length and no data.
        assertTrue(pssProto.energyMeasurement.length == 0);
    }

    @Test
    public void testNotEnoughBytesAfterModelLengthField() throws IOException {
        mService.onBootPhase(SystemService.PHASE_BOOT_COMPLETED);

        // Create corrupt data.
        // Length field is correct, but there is no data following the length.
        ByteArrayOutputStream data = new ByteArrayOutputStream();
        data.write(ByteBuffer.allocate(4).putInt(50).array());
        byte[] test = data.toByteArray();

        // Store corrupt data in on-device storage.  Add fake timestamp to filename
        // to match format expected by FileRotator.
        File onDeviceStorageFile = new File(mDataStorageDir, MODEL_FILENAME + ".1234-2234");
        FileOutputStream onDeviceStorageFos = new FileOutputStream(onDeviceStorageFile);
        onDeviceStorageFos.write(data.toByteArray());
        onDeviceStorageFos.close();

        // Write on-device storage to an incident report.
        File incidentReport = new File(mDataStorageDir, PROTO_OUTPUT_FILENAME);
        FileOutputStream incidentReportFos = new FileOutputStream(incidentReport);
        mPowerStatsLogger.writeModelDataToFile(incidentReportFos.getFD());

        // Read the incident report in to a byte array.
        FileInputStream fis = new FileInputStream(incidentReport);
        byte[] fileContent = new byte[(int) incidentReport.length()];
        fis.read(fileContent);

        // Parse the incident data into a PowerStatsServiceModelProto object.
        PowerStatsServiceModelProto pssProto = PowerStatsServiceModelProto.parseFrom(fileContent);

        // Valid energyConsumer data is written to the incident report in the call to
        // mPowerStatsLogger.writeModelDataToFile().
        assertTrue(pssProto.energyConsumer.length == ENERGY_CONSUMER_COUNT);
        for (int i = 0; i < pssProto.energyConsumer.length; i++) {
            assertTrue(pssProto.energyConsumer[i].id == i);
        }

        // No energyConsumerResults should be written to the incident report since the
        // input buffer had only length and no data.
        assertTrue(pssProto.energyConsumerResult.length == 0);
    }

    @Test
    public void testNotEnoughBytesAfterResidencyLengthField() throws IOException {
        mService.onBootPhase(SystemService.PHASE_BOOT_COMPLETED);

        // Create corrupt data.
        // Length field is correct, but there is no data following the length.
        ByteArrayOutputStream data = new ByteArrayOutputStream();
        data.write(ByteBuffer.allocate(4).putInt(50).array());
        byte[] test = data.toByteArray();

        // Store corrupt data in on-device storage.  Add fake timestamp to filename
        // to match format expected by FileRotator.
        File onDeviceStorageFile = new File(mDataStorageDir, RESIDENCY_FILENAME + ".1234-2234");
        FileOutputStream onDeviceStorageFos = new FileOutputStream(onDeviceStorageFile);
        onDeviceStorageFos.write(data.toByteArray());
        onDeviceStorageFos.close();

        // Write on-device storage to an incident report.
        File incidentReport = new File(mDataStorageDir, PROTO_OUTPUT_FILENAME);
        FileOutputStream incidentReportFos = new FileOutputStream(incidentReport);
        mPowerStatsLogger.writeResidencyDataToFile(incidentReportFos.getFD());

        // Read the incident report in to a byte array.
        FileInputStream fis = new FileInputStream(incidentReport);
        byte[] fileContent = new byte[(int) incidentReport.length()];
        fis.read(fileContent);

        // Parse the incident data into a PowerStatsServiceResidencyProto object.
        PowerStatsServiceResidencyProto pssProto =
                PowerStatsServiceResidencyProto.parseFrom(fileContent);

        // Valid powerEntity data is written to the incident report in the call to
        // mPowerStatsLogger.writeResidencyDataToFile().
        assertTrue(pssProto.powerEntity.length == POWER_ENTITY_COUNT);
        for (int i = 0; i < pssProto.powerEntity.length; i++) {
            PowerEntityProto powerEntity = pssProto.powerEntity[i];
            assertTrue(powerEntity.id == i);
            assertTrue(powerEntity.name.equals(POWER_ENTITY_NAME + i));
            for (int j = 0; j < powerEntity.states.length; j++) {
                StateProto state = powerEntity.states[j];
                assertTrue(state.id == j);
                assertTrue(state.name.equals(STATE_NAME + j));
            }
        }

        // No stateResidencyResults should be written to the incident report since the
        // input buffer had only length and no data.
        assertTrue(pssProto.stateResidencyResult.length == 0);
    }

    @Test
    public void testDataStorageDeletedMeterMismatch() throws IOException {
        // Create the directory where cached data will be stored.
        mInjector.createDataStoragePath();

        // In order to create cached data that will match the current data read by the
        // PowerStatsService we need to write valid data from the TestPowerStatsHALWrapper that is
        // returned from the Injector.
        IPowerStatsHALWrapper powerStatsHALWrapper = mInjector.getPowerStatsHALWrapperImpl();

        // Generate random array of bytes to emulate cached meter data.  Store to file.
        Random rd = new Random();
        byte[] bytes = new byte[100];
        rd.nextBytes(bytes);
        File onDeviceStorageFile = new File(mDataStorageDir, mInjector.createMeterCacheFilename());
        FileOutputStream onDeviceStorageFos = new FileOutputStream(onDeviceStorageFile);
        onDeviceStorageFos.write(bytes);
        onDeviceStorageFos.close();

        // Create cached energy consumer data and write to file.
        EnergyConsumer[] energyConsumers = powerStatsHALWrapper.getEnergyConsumerInfo();
        bytes = EnergyConsumerUtils.getProtoBytes(energyConsumers);
        onDeviceStorageFile = new File(mDataStorageDir, mInjector.createModelCacheFilename());
        onDeviceStorageFos = new FileOutputStream(onDeviceStorageFile);
        onDeviceStorageFos.write(bytes);
        onDeviceStorageFos.close();

        // Create cached power entity info data and write to file.
        PowerEntity[] powerEntityInfo = powerStatsHALWrapper.getPowerEntityInfo();
        bytes = PowerEntityUtils.getProtoBytes(powerEntityInfo);
        onDeviceStorageFile = new File(mDataStorageDir, mInjector.createResidencyCacheFilename());
        onDeviceStorageFos = new FileOutputStream(onDeviceStorageFile);
        onDeviceStorageFos.write(bytes);
        onDeviceStorageFos.close();

        // Create log files.
        File meterFile = new File(mDataStorageDir, mInjector.createMeterFilename());
        File modelFile = new File(mDataStorageDir, mInjector.createModelFilename());
        File residencyFile = new File(mDataStorageDir, mInjector.createResidencyFilename());
        meterFile.createNewFile();
        modelFile.createNewFile();
        residencyFile.createNewFile();

        // Verify log files exist.
        assertTrue(meterFile.exists());
        assertTrue(modelFile.exists());
        assertTrue(residencyFile.exists());

        // Boot device after creating old cached data.
        mService.onBootPhase(SystemService.PHASE_BOOT_COMPLETED);

        // Since cached meter data is just random bytes it won't match the data read from the HAL.
        // This mismatch of cached and current HAL data should force a delete.
        assertTrue(mService.getDeleteMeterDataOnBoot());
        assertFalse(mService.getDeleteModelDataOnBoot());
        assertFalse(mService.getDeleteResidencyDataOnBoot());

        // Verify log files were deleted.
        assertFalse(meterFile.exists());
        assertTrue(modelFile.exists());
        assertTrue(residencyFile.exists());

        // Verify cached meter data was updated to new HAL output.
        Channel[] channels = powerStatsHALWrapper.getEnergyMeterInfo();
        byte[] bytesExpected = ChannelUtils.getProtoBytes(channels);
        onDeviceStorageFile = new File(mDataStorageDir, mInjector.createMeterCacheFilename());
        byte[] bytesActual = new byte[(int) onDeviceStorageFile.length()];
        FileInputStream onDeviceStorageFis = new FileInputStream(onDeviceStorageFile);
        onDeviceStorageFis.read(bytesActual);
        assertTrue(Arrays.equals(bytesExpected, bytesActual));
    }

    @Test
    public void testDataStorageDeletedModelMismatch() throws IOException {
        // Create the directory where cached data will be stored.
        mInjector.createDataStoragePath();

        // In order to create cached data that will match the current data read by the
        // PowerStatsService we need to write valid data from the TestPowerStatsHALWrapper that is
        // returned from the Injector.
        IPowerStatsHALWrapper powerStatsHALWrapper = mInjector.getPowerStatsHALWrapperImpl();

        // Create cached channel data and write to file.
        Channel[] channels = powerStatsHALWrapper.getEnergyMeterInfo();
        byte[] bytes = ChannelUtils.getProtoBytes(channels);
        File onDeviceStorageFile = new File(mDataStorageDir, mInjector.createMeterCacheFilename());
        FileOutputStream onDeviceStorageFos = new FileOutputStream(onDeviceStorageFile);
        onDeviceStorageFos.write(bytes);
        onDeviceStorageFos.close();

        // Generate random array of bytes to emulate cached energy consumer data.  Store to file.
        Random rd = new Random();
        bytes = new byte[100];
        rd.nextBytes(bytes);
        onDeviceStorageFile = new File(mDataStorageDir, mInjector.createModelCacheFilename());
        onDeviceStorageFos = new FileOutputStream(onDeviceStorageFile);
        onDeviceStorageFos.write(bytes);
        onDeviceStorageFos.close();

        // Create cached power entity info data and write to file.
        PowerEntity[] powerEntityInfo = powerStatsHALWrapper.getPowerEntityInfo();
        bytes = PowerEntityUtils.getProtoBytes(powerEntityInfo);
        onDeviceStorageFile = new File(mDataStorageDir, mInjector.createResidencyCacheFilename());
        onDeviceStorageFos = new FileOutputStream(onDeviceStorageFile);
        onDeviceStorageFos.write(bytes);
        onDeviceStorageFos.close();

        // Create log files.
        File meterFile = new File(mDataStorageDir, mInjector.createMeterFilename());
        File modelFile = new File(mDataStorageDir, mInjector.createModelFilename());
        File residencyFile = new File(mDataStorageDir, mInjector.createResidencyFilename());
        meterFile.createNewFile();
        modelFile.createNewFile();
        residencyFile.createNewFile();

        // Verify log files exist.
        assertTrue(meterFile.exists());
        assertTrue(modelFile.exists());
        assertTrue(residencyFile.exists());

        // Boot device after creating old cached data.
        mService.onBootPhase(SystemService.PHASE_BOOT_COMPLETED);

        // Since cached energy consumer data is just random bytes it won't match the data read from
        // the HAL.  This mismatch of cached and current HAL data should force a delete.
        assertFalse(mService.getDeleteMeterDataOnBoot());
        assertTrue(mService.getDeleteModelDataOnBoot());
        assertFalse(mService.getDeleteResidencyDataOnBoot());

        // Verify log files were deleted.
        assertTrue(meterFile.exists());
        assertFalse(modelFile.exists());
        assertTrue(residencyFile.exists());

        // Verify cached energy consumer data was updated to new HAL output.
        EnergyConsumer[] energyConsumers = powerStatsHALWrapper.getEnergyConsumerInfo();
        byte[] bytesExpected = EnergyConsumerUtils.getProtoBytes(energyConsumers);
        onDeviceStorageFile = new File(mDataStorageDir, mInjector.createModelCacheFilename());
        byte[] bytesActual = new byte[(int) onDeviceStorageFile.length()];
        FileInputStream onDeviceStorageFis = new FileInputStream(onDeviceStorageFile);
        onDeviceStorageFis.read(bytesActual);
        assertTrue(Arrays.equals(bytesExpected, bytesActual));
    }

    @Test
    public void testDataStorageDeletedResidencyMismatch() throws IOException {
        // Create the directory where cached data will be stored.
        mInjector.createDataStoragePath();

        // In order to create cached data that will match the current data read by the
        // PowerStatsService we need to write valid data from the TestPowerStatsHALWrapper that is
        // returned from the Injector.
        IPowerStatsHALWrapper powerStatsHALWrapper = mInjector.getPowerStatsHALWrapperImpl();

        // Create cached channel data and write to file.
        Channel[] channels = powerStatsHALWrapper.getEnergyMeterInfo();
        byte[] bytes = ChannelUtils.getProtoBytes(channels);
        File onDeviceStorageFile = new File(mDataStorageDir, mInjector.createMeterCacheFilename());
        FileOutputStream onDeviceStorageFos = new FileOutputStream(onDeviceStorageFile);
        onDeviceStorageFos.write(bytes);
        onDeviceStorageFos.close();

        // Create cached energy consumer data and write to file.
        EnergyConsumer[] energyConsumers = powerStatsHALWrapper.getEnergyConsumerInfo();
        bytes = EnergyConsumerUtils.getProtoBytes(energyConsumers);
        onDeviceStorageFile = new File(mDataStorageDir, mInjector.createModelCacheFilename());
        onDeviceStorageFos = new FileOutputStream(onDeviceStorageFile);
        onDeviceStorageFos.write(bytes);
        onDeviceStorageFos.close();

        // Generate random array of bytes to emulate cached power entity info data.  Store to file.
        Random rd = new Random();
        bytes = new byte[100];
        rd.nextBytes(bytes);
        onDeviceStorageFile = new File(mDataStorageDir, mInjector.createResidencyCacheFilename());
        onDeviceStorageFos = new FileOutputStream(onDeviceStorageFile);
        onDeviceStorageFos.write(bytes);
        onDeviceStorageFos.close();

        // Create log files.
        File meterFile = new File(mDataStorageDir, mInjector.createMeterFilename());
        File modelFile = new File(mDataStorageDir, mInjector.createModelFilename());
        File residencyFile = new File(mDataStorageDir, mInjector.createResidencyFilename());
        meterFile.createNewFile();
        modelFile.createNewFile();
        residencyFile.createNewFile();

        // Verify log files exist.
        assertTrue(meterFile.exists());
        assertTrue(modelFile.exists());
        assertTrue(residencyFile.exists());

        // Boot device after creating old cached data.
        mService.onBootPhase(SystemService.PHASE_BOOT_COMPLETED);

        // Since cached power entity info data is just random bytes it won't match the data read
        // from the HAL.  This mismatch of cached and current HAL data should force a delete.
        assertFalse(mService.getDeleteMeterDataOnBoot());
        assertFalse(mService.getDeleteModelDataOnBoot());
        assertTrue(mService.getDeleteResidencyDataOnBoot());

        // Verify log files were deleted.
        assertTrue(meterFile.exists());
        assertTrue(modelFile.exists());
        assertFalse(residencyFile.exists());

        // Verify cached power entity data was updated to new HAL output.
        PowerEntity[] powerEntityInfo = powerStatsHALWrapper.getPowerEntityInfo();
        byte[] bytesExpected = PowerEntityUtils.getProtoBytes(powerEntityInfo);
        onDeviceStorageFile = new File(mDataStorageDir, mInjector.createResidencyCacheFilename());
        byte[] bytesActual = new byte[(int) onDeviceStorageFile.length()];
        FileInputStream onDeviceStorageFis = new FileInputStream(onDeviceStorageFile);
        onDeviceStorageFis.read(bytesActual);
        assertTrue(Arrays.equals(bytesExpected, bytesActual));
    }

    @Test
    public void testDataStorageNotDeletedNoCachedData() throws IOException {
        // Create the directory where log files will be stored.
        mInjector.createDataStoragePath();

        // Create log files.
        File meterFile = new File(mDataStorageDir, mInjector.createMeterFilename());
        File modelFile = new File(mDataStorageDir, mInjector.createModelFilename());
        File residencyFile = new File(mDataStorageDir, mInjector.createResidencyFilename());
        meterFile.createNewFile();
        modelFile.createNewFile();
        residencyFile.createNewFile();

        // Verify log files exist.
        assertTrue(meterFile.exists());
        assertTrue(modelFile.exists());
        assertTrue(residencyFile.exists());

        // This test mimics the device's first boot where there is no cached data.
        mService.onBootPhase(SystemService.PHASE_BOOT_COMPLETED);

        // Since there is no cached data on the first boot any log files that happen to exist
        // should be deleted.
        assertTrue(mService.getDeleteMeterDataOnBoot());
        assertTrue(mService.getDeleteModelDataOnBoot());
        assertTrue(mService.getDeleteResidencyDataOnBoot());

        // Verify log files were deleted.
        assertFalse(meterFile.exists());
        assertFalse(modelFile.exists());
        assertFalse(residencyFile.exists());
    }

    @Test
    public void testDataStorageNotDeletedAllDataMatches() throws IOException {
        // Create the directory where cached data will be stored.
        mInjector.createDataStoragePath();

        // In order to create cached data that will match the current data read by the
        // PowerStatsService we need to write valid data from the TestPowerStatsHALWrapper that is
        // returned from the Injector.
        IPowerStatsHALWrapper powerStatsHALWrapper = mInjector.getPowerStatsHALWrapperImpl();

        // Create cached channel data and write to file.
        Channel[] channels = powerStatsHALWrapper.getEnergyMeterInfo();
        byte[] bytes = ChannelUtils.getProtoBytes(channels);
        File onDeviceStorageFile = new File(mDataStorageDir, mInjector.createMeterCacheFilename());
        FileOutputStream onDeviceStorageFos = new FileOutputStream(onDeviceStorageFile);
        onDeviceStorageFos.write(bytes);
        onDeviceStorageFos.close();

        // Create cached energy consumer data and write to file.
        EnergyConsumer[] energyConsumers = powerStatsHALWrapper.getEnergyConsumerInfo();
        bytes = EnergyConsumerUtils.getProtoBytes(energyConsumers);
        onDeviceStorageFile = new File(mDataStorageDir, mInjector.createModelCacheFilename());
        onDeviceStorageFos = new FileOutputStream(onDeviceStorageFile);
        onDeviceStorageFos.write(bytes);
        onDeviceStorageFos.close();

        // Create cached power entity info data and write to file.
        PowerEntity[] powerEntityInfo = powerStatsHALWrapper.getPowerEntityInfo();
        bytes = PowerEntityUtils.getProtoBytes(powerEntityInfo);
        onDeviceStorageFile = new File(mDataStorageDir, mInjector.createResidencyCacheFilename());
        onDeviceStorageFos = new FileOutputStream(onDeviceStorageFile);
        onDeviceStorageFos.write(bytes);
        onDeviceStorageFos.close();

        // Create log files.
        File meterFile = new File(mDataStorageDir, mInjector.createMeterFilename());
        File modelFile = new File(mDataStorageDir, mInjector.createModelFilename());
        File residencyFile = new File(mDataStorageDir, mInjector.createResidencyFilename());
        meterFile.createNewFile();
        modelFile.createNewFile();
        residencyFile.createNewFile();

        // Verify log files exist.
        assertTrue(meterFile.exists());
        assertTrue(modelFile.exists());
        assertTrue(residencyFile.exists());

        // Boot device after creating old cached data.
        mService.onBootPhase(SystemService.PHASE_BOOT_COMPLETED);

        // All cached data created above should match current data read in PowerStatsService so we
        // expect the data not to be deleted.
        assertFalse(mService.getDeleteMeterDataOnBoot());
        assertFalse(mService.getDeleteModelDataOnBoot());
        assertFalse(mService.getDeleteResidencyDataOnBoot());

        // Verify log files were not deleted.
        assertTrue(meterFile.exists());
        assertTrue(modelFile.exists());
        assertTrue(residencyFile.exists());
    }

    private static class GetSupportedPowerMonitorsResult extends ResultReceiver {
        public PowerMonitor[] powerMonitors;

        GetSupportedPowerMonitorsResult() {
            super(null);
        }

        @Override
        protected void onReceiveResult(int resultCode, Bundle resultData) {
            powerMonitors =
                    resultData.getParcelableArray(
                            IPowerStatsService.KEY_MONITORS, PowerMonitor.class);
        }
    }

    @Test
    public void getSupportedPowerMonitors() {
        GetSupportedPowerMonitorsResult result = new GetSupportedPowerMonitorsResult();
        mService.getSupportedPowerMonitorsImpl(result);
        assertThat(result.powerMonitors).isNotNull();
        assertThat(Arrays.stream(result.powerMonitors).map(PowerMonitor::getName).toList())
                .containsAtLeast(
                        "ENERGYCONSUMER0",
                        "BLUETOOTH/1",
                        "[channelname0]:channelsubsystem0",
                        "[channelname1]:channelsubsystem1");
    }

    private static class GetPowerMonitorsResult extends ResultReceiver {
        public int resultCode;
        public long[] energyUws;
        public long[] timestamps;
        @PowerMonitorReadings.PowerMonitorGranularity public int granularity;

        GetPowerMonitorsResult() {
            super(null);
        }

        @Override
        protected void onReceiveResult(int resultCode, Bundle resultData) {
            this.resultCode = resultCode;
            if (resultData != null) {
                energyUws = resultData.getLongArray(IPowerStatsService.KEY_ENERGY);
                timestamps = resultData.getLongArray(IPowerStatsService.KEY_TIMESTAMPS);
                granularity = resultData.getInt(IPowerStatsService.KEY_GRANULARITY);
            }
        }
    }

    @Test
    public void getPowerMonitors() {
        testGetPowerMonitors(PowerMonitorReadings.GRANULARITY_UNSPECIFIED);
    }

    @Test
    public void getPowerMonitors_finePowerMonitorPermissionGranted() {
        mFinePowerMonitorsPermissionGranted.add(APP_UID);
        testGetPowerMonitors(PowerMonitorReadings.GRANULARITY_FINE);
    }

    private void testGetPowerMonitors(int expectedGranularity) {
        mMockClock.realtime = 10 * 60_000;
        mMockNoiseGenerator.reseed(314);

        mPowerStatsHALWrapper.buildEnergyConsumerResult();
        EnergyConsumerResult[] energyConsumerResults = mPowerStatsHALWrapper.energyConsumerResults;
        for (int i = 0; i < energyConsumerResults.length; i++) {
            energyConsumerResults[i].energyUWs = 42 + 100L * i;
            energyConsumerResults[i].timestampMs = mMockClock.realtime + 100L * i;
        }

        mPowerStatsHALWrapper.buildEnergyMeasurements();
        EnergyMeasurement[] energyMeasurements = mPowerStatsHALWrapper.energyMeasurements;
        for (int i = 0; i < energyMeasurements.length; i++) {
            energyMeasurements[i].energyUWs = 314 + 200L * i;
            energyMeasurements[i].timestampMs = mMockClock.realtime + 200L * i;
        }

        GetSupportedPowerMonitorsResult supportedPowerMonitorsResult =
                new GetSupportedPowerMonitorsResult();
        mService.getSupportedPowerMonitorsImpl(supportedPowerMonitorsResult);
        Map<String, PowerMonitor> map =
                Arrays.stream(supportedPowerMonitorsResult.powerMonitors)
                        .collect(Collectors.toMap(PowerMonitor::getName, pm -> pm));
        PowerMonitor consumer1 = map.get("ENERGYCONSUMER0");
        PowerMonitor consumer2 = map.get("BLUETOOTH/1");
        PowerMonitor measurement1 = map.get("[channelname0]:channelsubsystem0");
        PowerMonitor measurement2 = map.get("[channelname1]:channelsubsystem1");

        GetPowerMonitorsResult result = new GetPowerMonitorsResult();
        mService.getPowerMonitorReadingsImpl(
                new int[] {
                    consumer1.index, consumer2.index, measurement1.index, measurement2.index
                },
                result,
                APP_UID);

        assertThat(result.energyUws).isEqualTo(new long[] {42, 142, 314, 514});
        assertThat(result.timestamps).isEqualTo(new long[] {600_000, 600_100, 600_000, 600_200});
        assertThat(result.granularity).isEqualTo(expectedGranularity);

        // Test caching/throttling
        mMockClock.realtime += 1;

        for (EnergyConsumerResult energyConsumerResult : energyConsumerResults) {
            energyConsumerResult.energyUWs = 300;
            energyConsumerResult.timestampMs = mMockClock.realtime + 300;
        }

        for (EnergyMeasurement energyMeasurement : energyMeasurements) {
            energyMeasurement.energyUWs = 400;
            energyMeasurement.timestampMs = mMockClock.realtime + 400;
        }

        mService.getPowerMonitorReadingsImpl(
                new int[] {consumer1.index, measurement1.index}, result, APP_UID);

        assertThat(result.energyUws).isEqualTo(new long[] {42, 314});
        assertThat(result.timestamps).isEqualTo(new long[] {600_000, 600_000});
        assertThat(result.granularity).isEqualTo(expectedGranularity);

        mMockClock.realtime += 10 * 60000;

        mService.getPowerMonitorReadingsImpl(
                new int[] {consumer1.index, measurement1.index}, result, APP_UID);

        // This time, random noise is added
        assertThat(result.energyUws).isEqualTo(new long[] {298, 399});
        assertThat(result.timestamps).isEqualTo(new long[] {600_301, 600_401});
        assertThat(result.granularity).isEqualTo(expectedGranularity);
    }

    @Test
    public void featureFlag() {
        mMockDeviceConfig.setProperty(
                DeviceConfig.NAMESPACE_BATTERY_STATS,
                PowerStatsService.KEY_POWER_MONITOR_API_ENABLED,
                "false",
                false);

        mService.onBootPhase(SystemService.PHASE_SYSTEM_SERVICES_READY);

        GetSupportedPowerMonitorsResult supportedPowerMonitorsResult =
                new GetSupportedPowerMonitorsResult();
        mService.getSupportedPowerMonitorsImpl(supportedPowerMonitorsResult);
        assertThat(supportedPowerMonitorsResult.powerMonitors).isNotNull();
        assertThat(supportedPowerMonitorsResult.powerMonitors).isEmpty();

        GetPowerMonitorsResult getPowerMonitorsResult = new GetPowerMonitorsResult();
        mService.getPowerMonitorReadingsImpl(new int[] {0}, getPowerMonitorsResult, APP_UID);
        assertThat(getPowerMonitorsResult.resultCode)
                .isEqualTo(IPowerStatsService.RESULT_UNSUPPORTED_POWER_MONITOR);

        mMockDeviceConfig.setProperty(
                DeviceConfig.NAMESPACE_BATTERY_STATS,
                PowerStatsService.KEY_POWER_MONITOR_API_ENABLED,
                "true",
                false);
        supportedPowerMonitorsResult = new GetSupportedPowerMonitorsResult();
        mService.getSupportedPowerMonitorsImpl(supportedPowerMonitorsResult);
        assertThat(
                        Arrays.stream(supportedPowerMonitorsResult.powerMonitors)
                                .map(PowerMonitor::getName)
                                .toList())
                .contains("ENERGYCONSUMER0");
    }

    @Test
    public void testGetSupportedPowerMonitors_withNullArguments() {
        IPowerStatsService iPowerStatsService = mService.getIPowerStatsServiceForTest();
        assertThrows(
                NullPointerException.class,
                () -> iPowerStatsService.getSupportedPowerMonitors(null));
    }

    @Test
    public void testGetPowerMonitorReadings_withNullArguments() {
        IPowerStatsService iPowerStatsService = mService.getIPowerStatsServiceForTest();
        assertThrows(
                NullPointerException.class,
                () ->
                        iPowerStatsService.getPowerMonitorReadings(
                                null, new GetPowerMonitorsResult()));
        assertThrows(
                NullPointerException.class,
                () -> iPowerStatsService.getPowerMonitorReadings(new int[] {0}, null));
    }

    @Test
    public void getEnergyConsumedAsync_halException() {
        mPowerStatsHALWrapper.exception = new IllegalArgumentException();
        CompletableFuture<EnergyConsumerResult[]> future =
                mService.getPowerStatsInternal().getEnergyConsumedAsync(new int[] {1});
        ExecutionException exception = assertThrows(ExecutionException.class, future::get);
        assertThat(exception.getCause()).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    public void getStateResidencyAsync_halException() {
        mPowerStatsHALWrapper.exception = new IllegalArgumentException();
        CompletableFuture<StateResidencyResult[]> future =
                mService.getPowerStatsInternal().getStateResidencyAsync(new int[] {1});
        ExecutionException exception = assertThrows(ExecutionException.class, future::get);
        assertThat(exception.getCause()).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    public void readEnergyMeterAsync_halException() {
        mPowerStatsHALWrapper.exception = new IllegalArgumentException();
        CompletableFuture<EnergyMeasurement[]> future =
                mService.getPowerStatsInternal().readEnergyMeterAsync(new int[] {1});
        ExecutionException exception = assertThrows(ExecutionException.class, future::get);
        assertThat(exception.getCause()).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    public void getPowerMonitorReadings_halException() {
        mService.onBootPhase(SystemService.PHASE_SYSTEM_SERVICES_READY);

        GetSupportedPowerMonitorsResult supportedPowerMonitorsResult =
                new GetSupportedPowerMonitorsResult();
        mService.getSupportedPowerMonitorsImpl(supportedPowerMonitorsResult);
        Map<String, PowerMonitor> map =
                Arrays.stream(supportedPowerMonitorsResult.powerMonitors)
                        .collect(Collectors.toMap(PowerMonitor::getName, pm -> pm));
        PowerMonitor consumer = map.get("ENERGYCONSUMER0");
        PowerMonitor measurement = map.get("[channelname0]:channelsubsystem0");

        mPowerStatsHALWrapper.exception = new IllegalArgumentException();

        GetPowerMonitorsResult result = new GetPowerMonitorsResult();
        // This should not throw exception
        mService.getPowerMonitorReadingsImpl(
                new int[] {consumer.index, measurement.index}, result, APP_UID);

        assertThat(result.energyUws)
                .isEqualTo(
                        new long[] {
                            PowerMonitorReadings.ENERGY_UNAVAILABLE,
                            PowerMonitorReadings.ENERGY_UNAVAILABLE
                        });
    }

    /**
     * Tests that if a batch query for energy consumers fails with IllegalArgumentException, the
     * service falls back to querying them individually, isolating the failing one.
     */
    @Test
    public void getPowerMonitorReadings_fallbackToIsolation() {
        mService.onBootPhase(SystemService.PHASE_SYSTEM_SERVICES_READY);

        GetSupportedPowerMonitorsResult supportedPowerMonitorsResult =
                new GetSupportedPowerMonitorsResult();
        mService.getSupportedPowerMonitorsImpl(supportedPowerMonitorsResult);
        Map<String, PowerMonitor> map =
                Arrays.stream(supportedPowerMonitorsResult.powerMonitors)
                        .collect(Collectors.toMap(PowerMonitor::getName, pm -> pm));
        PowerMonitor consumer0 = map.get("ENERGYCONSUMER0");
        PowerMonitor consumer1 = map.get("BLUETOOTH/1");

        mPowerStatsHALWrapper.failBatchQuery = true;
        mPowerStatsHALWrapper.failConsumerIds[0] = false;
        mPowerStatsHALWrapper.failConsumerIds[1] = true;
        mPowerStatsHALWrapper.buildEnergyConsumerResult();

        GetPowerMonitorsResult result = new GetPowerMonitorsResult();
        mService.getPowerMonitorReadingsImpl(
                new int[] {consumer0.index, consumer1.index}, result, APP_UID);

        assertThat(result.energyUws)
                .isEqualTo(new long[] {0, PowerMonitorReadings.ENERGY_UNAVAILABLE});

        mMockClock.realtime += 60000;

        mService.getPowerMonitorReadingsImpl(
                new int[] {consumer0.index, consumer1.index}, result, APP_UID);

        assertThat(result.energyUws[0]).isNotEqualTo(PowerMonitorReadings.ENERGY_UNAVAILABLE);
        assertThat(result.energyUws[1]).isEqualTo(PowerMonitorReadings.ENERGY_UNAVAILABLE);
    }

    /**
     * Tests that if an energy consumer repeatedly fails during the isolated fallback query, it is
     * dynamically denylisted to prevent future queries from attempting to call it.
     */
    @Test
    public void getPowerMonitorReadings_denylisting() {
        mService.onBootPhase(SystemService.PHASE_SYSTEM_SERVICES_READY);

        GetSupportedPowerMonitorsResult supportedPowerMonitorsResult =
                new GetSupportedPowerMonitorsResult();
        mService.getSupportedPowerMonitorsImpl(supportedPowerMonitorsResult);
        Map<String, PowerMonitor> map =
                Arrays.stream(supportedPowerMonitorsResult.powerMonitors)
                        .collect(Collectors.toMap(PowerMonitor::getName, pm -> pm));
        PowerMonitor consumer0 = map.get("ENERGYCONSUMER0");
        PowerMonitor consumer1 = map.get("BLUETOOTH/1");

        mPowerStatsHALWrapper.failBatchQuery = true;
        mPowerStatsHALWrapper.failConsumerIds[0] = false;
        mPowerStatsHALWrapper.failConsumerIds[1] = true;
        mPowerStatsHALWrapper.buildEnergyConsumerResult();

        GetPowerMonitorsResult result = new GetPowerMonitorsResult();
        mService.getPowerMonitorReadingsImpl(
                new int[] {consumer0.index, consumer1.index}, result, APP_UID);

        mPowerStatsHALWrapper.failConsumerIds[1] = false;

        mMockClock.realtime += 60000;

        mService.getPowerMonitorReadingsImpl(
                new int[] {consumer0.index, consumer1.index}, result, APP_UID);

        assertThat(result.energyUws[0]).isNotEqualTo(PowerMonitorReadings.ENERGY_UNAVAILABLE);
        assertThat(result.energyUws[1]).isEqualTo(PowerMonitorReadings.ENERGY_UNAVAILABLE);
    }

    /**
     * Tests that when the HAL service restarts (new binder detected), the denylist is cleared and
     * cached states are reset, allowing previously denylisted consumers to recover.
     */
    @Test
    public void getPowerMonitorReadings_reconnectionRecovery() {
        mService.onBootPhase(SystemService.PHASE_SYSTEM_SERVICES_READY);

        GetSupportedPowerMonitorsResult supportedPowerMonitorsResult =
                new GetSupportedPowerMonitorsResult();
        mService.getSupportedPowerMonitorsImpl(supportedPowerMonitorsResult);
        Map<String, PowerMonitor> map =
                Arrays.stream(supportedPowerMonitorsResult.powerMonitors)
                        .collect(Collectors.toMap(PowerMonitor::getName, pm -> pm));
        PowerMonitor consumer0 = map.get("ENERGYCONSUMER0");
        PowerMonitor consumer1 = map.get("BLUETOOTH/1");

        mPowerStatsHALWrapper.failBatchQuery = true;
        mPowerStatsHALWrapper.failConsumerIds[0] = false;
        mPowerStatsHALWrapper.failConsumerIds[1] = true;
        mPowerStatsHALWrapper.buildEnergyConsumerResult();

        GetPowerMonitorsResult result = new GetPowerMonitorsResult();
        mService.getPowerMonitorReadingsImpl(
                new int[] {consumer0.index, consumer1.index}, result, APP_UID);

        mPowerStatsHALWrapper.failConsumerIds[1] = false;
        mPowerStatsHALWrapper.ibinder = new Binder();

        mMockClock.realtime += 60000;

        mService.getPowerMonitorReadingsImpl(
                new int[] {consumer0.index, consumer1.index}, result, APP_UID);

        assertThat(result.energyUws[0]).isNotEqualTo(PowerMonitorReadings.ENERGY_UNAVAILABLE);
        assertThat(result.energyUws[1]).isNotEqualTo(PowerMonitorReadings.ENERGY_UNAVAILABLE);
    }

    /**
     * Tests that if a batch query for energy measurements (channels) fails, the service falls back
     * to querying them individually, isolating the failing ones.
     */
    @Test
    public void getPowerMonitorReadings_measurementFallbackToIsolation() {
        mService.onBootPhase(SystemService.PHASE_SYSTEM_SERVICES_READY);

        GetSupportedPowerMonitorsResult supportedPowerMonitorsResult =
                new GetSupportedPowerMonitorsResult();
        mService.getSupportedPowerMonitorsImpl(supportedPowerMonitorsResult);
        Map<String, PowerMonitor> map =
                Arrays.stream(supportedPowerMonitorsResult.powerMonitors)
                        .collect(Collectors.toMap(PowerMonitor::getName, pm -> pm));
        PowerMonitor measurement0 = map.get("[channelname0]:channelsubsystem0");
        PowerMonitor measurement1 = map.get("[channelname1]:channelsubsystem1");

        mPowerStatsHALWrapper.failMeasurementBatchQuery = true;
        mPowerStatsHALWrapper.failMeasurementIds[0] = false;
        mPowerStatsHALWrapper.failMeasurementIds[1] = true;
        mPowerStatsHALWrapper.buildEnergyMeasurements();

        GetPowerMonitorsResult result = new GetPowerMonitorsResult();
        mService.getPowerMonitorReadingsImpl(
                new int[] {measurement0.index, measurement1.index}, result, APP_UID);

        assertThat(result.energyUws)
                .isEqualTo(new long[] {0, PowerMonitorReadings.ENERGY_UNAVAILABLE});

        mMockClock.realtime += 60000;

        mService.getPowerMonitorReadingsImpl(
                new int[] {measurement0.index, measurement1.index}, result, APP_UID);

        assertThat(result.energyUws[0]).isNotEqualTo(PowerMonitorReadings.ENERGY_UNAVAILABLE);
        assertThat(result.energyUws[1]).isEqualTo(PowerMonitorReadings.ENERGY_UNAVAILABLE);
    }

    /**
     * Tests that if an energy measurement repeatedly fails during the isolated fallback, it is
     * dynamically denylisted to prevent future query attempts.
     */
    @Test
    public void getPowerMonitorReadings_measurementDenylisting() {
        mService.onBootPhase(SystemService.PHASE_SYSTEM_SERVICES_READY);

        GetSupportedPowerMonitorsResult supportedPowerMonitorsResult =
                new GetSupportedPowerMonitorsResult();
        mService.getSupportedPowerMonitorsImpl(supportedPowerMonitorsResult);
        Map<String, PowerMonitor> map =
                Arrays.stream(supportedPowerMonitorsResult.powerMonitors)
                        .collect(Collectors.toMap(PowerMonitor::getName, pm -> pm));
        PowerMonitor measurement0 = map.get("[channelname0]:channelsubsystem0");
        PowerMonitor measurement1 = map.get("[channelname1]:channelsubsystem1");

        mPowerStatsHALWrapper.failMeasurementBatchQuery = true;
        mPowerStatsHALWrapper.failMeasurementIds[0] = false;
        mPowerStatsHALWrapper.failMeasurementIds[1] = true;
        mPowerStatsHALWrapper.buildEnergyMeasurements();

        GetPowerMonitorsResult result = new GetPowerMonitorsResult();
        mService.getPowerMonitorReadingsImpl(
                new int[] {measurement0.index, measurement1.index}, result, APP_UID);

        mPowerStatsHALWrapper.failMeasurementIds[1] = false;

        mMockClock.realtime += 60000;

        mService.getPowerMonitorReadingsImpl(
                new int[] {measurement0.index, measurement1.index}, result, APP_UID);

        assertThat(result.energyUws[0]).isNotEqualTo(PowerMonitorReadings.ENERGY_UNAVAILABLE);
        assertThat(result.energyUws[1]).isEqualTo(PowerMonitorReadings.ENERGY_UNAVAILABLE);
    }

    /**
     * Tests that when the HAL restarts (new binder), the measurement denylist is cleared and cached
     * states are reset, allowing previously denylisted measurements to recover.
     */
    @Test
    public void getPowerMonitorReadings_measurementReconnectionRecovery() {
        mService.onBootPhase(SystemService.PHASE_SYSTEM_SERVICES_READY);

        GetSupportedPowerMonitorsResult supportedPowerMonitorsResult =
                new GetSupportedPowerMonitorsResult();
        mService.getSupportedPowerMonitorsImpl(supportedPowerMonitorsResult);
        Map<String, PowerMonitor> map =
                Arrays.stream(supportedPowerMonitorsResult.powerMonitors)
                        .collect(Collectors.toMap(PowerMonitor::getName, pm -> pm));
        PowerMonitor measurement0 = map.get("[channelname0]:channelsubsystem0");
        PowerMonitor measurement1 = map.get("[channelname1]:channelsubsystem1");

        mPowerStatsHALWrapper.failMeasurementBatchQuery = true;
        mPowerStatsHALWrapper.failMeasurementIds[0] = false;
        mPowerStatsHALWrapper.failMeasurementIds[1] = true;
        mPowerStatsHALWrapper.buildEnergyMeasurements();

        GetPowerMonitorsResult result = new GetPowerMonitorsResult();
        mService.getPowerMonitorReadingsImpl(
                new int[] {measurement0.index, measurement1.index}, result, APP_UID);

        mPowerStatsHALWrapper.failMeasurementIds[1] = false;
        mPowerStatsHALWrapper.ibinder = new Binder();

        mMockClock.realtime += 60000;

        mService.getPowerMonitorReadingsImpl(
                new int[] {measurement0.index, measurement1.index}, result, APP_UID);

        assertThat(result.energyUws[0]).isNotEqualTo(PowerMonitorReadings.ENERGY_UNAVAILABLE);
        assertThat(result.energyUws[1]).isNotEqualTo(PowerMonitorReadings.ENERGY_UNAVAILABLE);
    }

    /**
     * Tests that if the HAL restarts *during* a query cycle (after batch failure but before
     * denylisting in fallback), the service does NOT denylist the IDs since the failure was likely
     * due to stale IDs on the new HAL.
     */
    @Test
    public void getPowerMonitorReadings_halRestartDuringQueryDoesNotDenylist() {
        mService.onBootPhase(SystemService.PHASE_SYSTEM_SERVICES_READY);

        GetSupportedPowerMonitorsResult supportedPowerMonitorsResult =
                new GetSupportedPowerMonitorsResult();
        mService.getSupportedPowerMonitorsImpl(supportedPowerMonitorsResult);
        Map<String, PowerMonitor> map =
                Arrays.stream(supportedPowerMonitorsResult.powerMonitors)
                        .collect(Collectors.toMap(PowerMonitor::getName, pm -> pm));
        PowerMonitor consumer0 = map.get("ENERGYCONSUMER0");
        PowerMonitor consumer1 = map.get("BLUETOOTH/1");

        // Configure HAL to fail batch and change binder, and also fail individual queries
        mPowerStatsHALWrapper.failBatchQuery = true;
        mPowerStatsHALWrapper.changeBinderOnBatchQuery = true;
        mPowerStatsHALWrapper.failConsumerIds[0] = true;
        mPowerStatsHALWrapper.failConsumerIds[1] = true;
        mPowerStatsHALWrapper.buildEnergyConsumerResult();

        GetPowerMonitorsResult result = new GetPowerMonitorsResult();
        mService.getPowerMonitorReadingsImpl(
                new int[] {consumer0.index, consumer1.index}, result, APP_UID);

        // Verify that they returned UNAVAILABLE (since they failed)
        assertThat(result.energyUws)
                .isEqualTo(
                        new long[] {
                            PowerMonitorReadings.ENERGY_UNAVAILABLE,
                            PowerMonitorReadings.ENERGY_UNAVAILABLE
                        });

        // Verify that they were NOT denylisted.
        // We can verify this by making them succeed now.
        mPowerStatsHALWrapper.failBatchQuery = false;
        mPowerStatsHALWrapper.failConsumerIds[0] = false;
        mPowerStatsHALWrapper.failConsumerIds[1] = false;

        mMockClock.realtime += 60000;

        mService.getPowerMonitorReadingsImpl(
                new int[] {consumer0.index, consumer1.index}, result, APP_UID);

        // If they were denylisted, they would still return UNAVAILABLE.
        // Since they were NOT denylisted, they should return valid values now.
        assertThat(result.energyUws[0]).isNotEqualTo(PowerMonitorReadings.ENERGY_UNAVAILABLE);
        assertThat(result.energyUws[1]).isNotEqualTo(PowerMonitorReadings.ENERGY_UNAVAILABLE);
    }

    /**
     * Tests that when the backstage_power/powerstats_hal_crash_mitigation flag is disabled, the
     * mitigation/fallback logic is bypassed, and the HAL's IllegalArgumentException is propagated
     * normally (which would crash system_server).
     */
    @Test
    public void getPowerMonitorReadings_flagDisabled_propagatesCrash() {
        mService.onBootPhase(SystemService.PHASE_SYSTEM_SERVICES_READY);

        // Disable flag
        mSetFlagsRule.disableFlags(Flags.FLAG_POWERSTATS_HAL_CRASH_MITIGATION);

        GetSupportedPowerMonitorsResult supportedPowerMonitorsResult =
                new GetSupportedPowerMonitorsResult();
        mService.getSupportedPowerMonitorsImpl(supportedPowerMonitorsResult);
        Map<String, PowerMonitor> map =
                Arrays.stream(supportedPowerMonitorsResult.powerMonitors)
                        .collect(Collectors.toMap(PowerMonitor::getName, pm -> pm));
        PowerMonitor consumer0 = map.get("ENERGYCONSUMER0");
        PowerMonitor consumer1 = map.get("BLUETOOTH/1");

        // Configure HAL to fail batch
        mPowerStatsHALWrapper.failBatchQuery = true;
        mPowerStatsHALWrapper.buildEnergyConsumerResult();

        GetPowerMonitorsResult result = new GetPowerMonitorsResult();

        // Verify that it throws IllegalArgumentException
        assertThrows(
                IllegalArgumentException.class,
                () ->
                        mService.getPowerMonitorReadingsImpl(
                                new int[] {consumer0.index, consumer1.index}, result, APP_UID));
    }

    /**
     * Tests that query frequency behavior for healthy rails remains throttled by maxAge even when
     * querying denylisted rails simultaneously.
     */
    @Test
    public void getPowerMonitorReadings_withDenylistedRails_throttlesHealthyRails() {
        mService.onBootPhase(SystemService.PHASE_SYSTEM_SERVICES_READY);

        // Initialize clock to a non-zero value and ensure mock result timestamps align with it
        mMockClock.realtime = 10 * 60_000;

        GetSupportedPowerMonitorsResult supportedPowerMonitorsResult =
                new GetSupportedPowerMonitorsResult();
        mService.getSupportedPowerMonitorsImpl(supportedPowerMonitorsResult);
        Map<String, PowerMonitor> map =
                Arrays.stream(supportedPowerMonitorsResult.powerMonitors)
                        .collect(Collectors.toMap(PowerMonitor::getName, pm -> pm));
        PowerMonitor consumer0 = map.get("ENERGYCONSUMER0");
        PowerMonitor consumer1 = map.get("BLUETOOTH/1");

        // First query: fail batch and isolate consumer1 so it gets denylisted
        mPowerStatsHALWrapper.failBatchQuery = true;
        mPowerStatsHALWrapper.failConsumerIds[1] = true;
        mPowerStatsHALWrapper.buildEnergyConsumerResult();
        // Override mock result timestamps to align with mock clock
        for (int i = 0; i < ENERGY_CONSUMER_COUNT; i++) {
            mPowerStatsHALWrapper.energyConsumerResults[i].timestampMs =
                    mMockClock.realtime + 100L * i;
        }

        GetPowerMonitorsResult result = new GetPowerMonitorsResult();
        mService.getPowerMonitorReadingsImpl(
                new int[] {consumer0.index, consumer1.index}, result, APP_UID);

        // Verify that consumer0 returned a valid value (0) and consumer1 returned UNAVAILABLE
        assertThat(result.energyUws[0]).isNotEqualTo(PowerMonitorReadings.ENERGY_UNAVAILABLE);
        assertThat(result.energyUws[1]).isEqualTo(PowerMonitorReadings.ENERGY_UNAVAILABLE);

        // Reset call count and failBatchQuery (we can keep failBatchQuery false now)
        mPowerStatsHALWrapper.failBatchQuery = false;
        mPowerStatsHALWrapper.getEnergyConsumedCallCount = 0;

        // Advance mock clock by a small amount, less than MAX_POWER_MONITOR_AGE_MILLIS (20_000)
        mMockClock.realtime += 5000;

        // Query again
        mService.getPowerMonitorReadingsImpl(
                new int[] {consumer0.index, consumer1.index}, result, APP_UID);

        // Verify that it did NOT trigger a new HAL query (call count remains 0
        // because the cache was used)
        assertThat(mPowerStatsHALWrapper.getEnergyConsumedCallCount).isEqualTo(0);

        // Verify that the returned value for consumer0 is the cached value
        assertThat(result.energyUws[0]).isNotEqualTo(PowerMonitorReadings.ENERGY_UNAVAILABLE);
        assertThat(result.energyUws[1]).isEqualTo(PowerMonitorReadings.ENERGY_UNAVAILABLE);

        // Now advance mock clock past MAX_POWER_MONITOR_AGE_MILLIS (20_000)
        mMockClock.realtime += 25000;

        // Query again
        mService.getPowerMonitorReadingsImpl(
                new int[] {consumer0.index, consumer1.index}, result, APP_UID);

        // Verify that it did trigger a new HAL query (call count should be 1)
        assertThat(mPowerStatsHALWrapper.getEnergyConsumedCallCount).isEqualTo(1);
    }

    /**
     * Tests that if a query fails with a non-IllegalArgumentException RuntimeException (e.g.
     * IllegalStateException), the service handles it and denylists the failing ID.
     */
    @Test
    public void getPowerMonitorReadings_denylistingOnRuntimeException() {
        mService.onBootPhase(SystemService.PHASE_SYSTEM_SERVICES_READY);

        GetSupportedPowerMonitorsResult supportedPowerMonitorsResult =
                new GetSupportedPowerMonitorsResult();
        mService.getSupportedPowerMonitorsImpl(supportedPowerMonitorsResult);
        Map<String, PowerMonitor> map =
                Arrays.stream(supportedPowerMonitorsResult.powerMonitors)
                        .collect(Collectors.toMap(PowerMonitor::getName, pm -> pm));
        PowerMonitor consumer0 = map.get("ENERGYCONSUMER0");
        PowerMonitor consumer1 = map.get("BLUETOOTH/1");

        // Force HAL to throw IllegalStateException for all calls
        mPowerStatsHALWrapper.exception = new IllegalStateException("Test exception");

        GetPowerMonitorsResult result = new GetPowerMonitorsResult();
        mService.getPowerMonitorReadingsImpl(
                new int[] {consumer0.index, consumer1.index}, result, APP_UID);

        // Verify that they returned UNAVAILABLE
        assertThat(result.energyUws)
                .isEqualTo(
                        new long[] {
                            PowerMonitorReadings.ENERGY_UNAVAILABLE,
                            PowerMonitorReadings.ENERGY_UNAVAILABLE
                        });

        // Now clear the exception (HAL is now healthy)
        mPowerStatsHALWrapper.exception = null;

        mMockClock.realtime += 60000;

        // Query again. They should still return UNAVAILABLE because they were denylisted.
        mService.getPowerMonitorReadingsImpl(
                new int[] {consumer0.index, consumer1.index}, result, APP_UID);

        assertThat(result.energyUws)
                .isEqualTo(
                        new long[] {
                            PowerMonitorReadings.ENERGY_UNAVAILABLE,
                            PowerMonitorReadings.ENERGY_UNAVAILABLE
                        });
    }

    @Test
    public void getPowerMonitorReadings_deadBinderAbortsFallbackLoop() {
        mService.onBootPhase(SystemService.PHASE_SYSTEM_SERVICES_READY);

        GetSupportedPowerMonitorsResult supportedPowerMonitorsResult =
                new GetSupportedPowerMonitorsResult();
        mService.getSupportedPowerMonitorsImpl(supportedPowerMonitorsResult);
        Map<String, PowerMonitor> map =
                Arrays.stream(supportedPowerMonitorsResult.powerMonitors)
                        .collect(Collectors.toMap(PowerMonitor::getName, pm -> pm));
        PowerMonitor consumer0 = map.get("ENERGYCONSUMER0");
        PowerMonitor consumer1 = map.get("BLUETOOTH/1");

        // Force batch query failure and simulate dead binder
        mPowerStatsHALWrapper.failBatchQuery = true;
        mPowerStatsHALWrapper.binderAlive = false;

        GetPowerMonitorsResult result = new GetPowerMonitorsResult();
        mService.getPowerMonitorReadingsImpl(
                new int[] {consumer0.index, consumer1.index}, result, APP_UID);

        // Verify that they returned UNAVAILABLE
        assertThat(result.energyUws)
                .isEqualTo(
                        new long[] {
                            PowerMonitorReadings.ENERGY_UNAVAILABLE,
                            PowerMonitorReadings.ENERGY_UNAVAILABLE
                        });

        // Verify that getEnergyConsumed was only called once (for the batch query)
        // and aborted early without making fallback individual calls.
        assertThat(mPowerStatsHALWrapper.getEnergyConsumedCallCount).isEqualTo(1);
    }

    @Test
    public void getPowerMonitorReadings_nullBinderDoesNotDenylist() {
        mService.onBootPhase(SystemService.PHASE_SYSTEM_SERVICES_READY);

        GetSupportedPowerMonitorsResult supportedPowerMonitorsResult =
                new GetSupportedPowerMonitorsResult();
        mService.getSupportedPowerMonitorsImpl(supportedPowerMonitorsResult);
        Map<String, PowerMonitor> map =
                Arrays.stream(supportedPowerMonitorsResult.powerMonitors)
                        .collect(Collectors.toMap(PowerMonitor::getName, pm -> pm));
        PowerMonitor consumer0 = map.get("ENERGYCONSUMER0");

        // Set binder to null and configure query to fail (throw exception)
        mPowerStatsHALWrapper.ibinder = null;
        mPowerStatsHALWrapper.exception = new RuntimeException("HAL is down");

        GetPowerMonitorsResult result = new GetPowerMonitorsResult();
        mService.getPowerMonitorReadingsImpl(new int[] {consumer0.index}, result, APP_UID);

        // Verify that it returned UNAVAILABLE
        assertThat(result.energyUws[0]).isEqualTo(PowerMonitorReadings.ENERGY_UNAVAILABLE);

        // Now restore binder and clear exception
        mPowerStatsHALWrapper.ibinder = new Binder();
        mPowerStatsHALWrapper.exception = null;
        mPowerStatsHALWrapper.buildEnergyConsumerResult();

        mMockClock.realtime += 60000;

        // Query again. Since it was not denylisted, it should now return the valid value (0)
        mService.getPowerMonitorReadingsImpl(new int[] {consumer0.index}, result, APP_UID);
        assertThat(result.energyUws[0]).isEqualTo(0);
    }

    @Test
    public void ensurePowerMonitors_retryOnHalRestart() {
        mService.onBootPhase(SystemService.PHASE_SYSTEM_SERVICES_READY);

        GetSupportedPowerMonitorsResult supportedPowerMonitorsResult =
                new GetSupportedPowerMonitorsResult();
        mService.getSupportedPowerMonitorsImpl(supportedPowerMonitorsResult);
        Map<String, PowerMonitor> map =
                Arrays.stream(supportedPowerMonitorsResult.powerMonitors)
                        .collect(Collectors.toMap(PowerMonitor::getName, pm -> pm));
        PowerMonitor consumer0 = map.get("ENERGYCONSUMER0");
        PowerMonitor consumer1 = map.get("BLUETOOTH/1");

        // Force a binder change during getEnergyConsumerInfo inside ensurePowerMonitors
        mPowerStatsHALWrapper.changeBinderOnGetEnergyConsumerInfo = true;

        // Trigger getPowerMonitorReadingsImpl. Because the binder changes, ensurePowerMonitors
        // should retry and still successfully initialize consistent layouts.
        mPowerStatsHALWrapper.buildEnergyConsumerResult();
        GetPowerMonitorsResult result = new GetPowerMonitorsResult();
        mService.getPowerMonitorReadingsImpl(
                new int[] {consumer0.index, consumer1.index}, result, APP_UID);

        // Verify we successfully initialized mPowerMonitors and returned valid values
        assertThat(result.energyUws[0]).isNotEqualTo(PowerMonitorReadings.ENERGY_UNAVAILABLE);
        assertThat(result.energyUws[1]).isNotEqualTo(PowerMonitorReadings.ENERGY_UNAVAILABLE);
    }
}
