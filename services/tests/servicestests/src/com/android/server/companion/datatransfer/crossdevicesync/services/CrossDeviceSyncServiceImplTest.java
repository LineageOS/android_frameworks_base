/*
 * Copyright (C) 2025 The Android Open Source Project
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
package com.android.server.companion.datatransfer.crossdevicesync.services;

import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.android.internal.util.FunctionalUtils.ThrowingRunnable;
import com.android.server.companion.datatransfer.crossdevicesync.common.DelayedExecutor;
import com.android.server.companion.datatransfer.crossdevicesync.common.fake.ClockBasedExecutor;
import com.android.server.companion.datatransfer.crossdevicesync.common.fake.FakeClock;
import com.android.server.companion.datatransfer.crossdevicesync.data.storage.IStorage;
import com.android.server.companion.datatransfer.crossdevicesync.feature.FeatureManager;
import com.android.server.companion.datatransfer.crossdevicesync.metadata.MetadataPublisher;
import com.android.server.companion.datatransfer.crossdevicesync.network.NetworkManager;
import com.android.server.companion.datatransfer.crossdevicesync.notification.NotificationHelper;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;

import java.util.Map;
import java.util.function.Supplier;

@RunWith(AndroidJUnit4.class)
public final class CrossDeviceSyncServiceImplTest {
    private final NetworkManager mNetworkManager = mock(NetworkManager.class);
    private final MetadataPublisher mMetadataPublisher = mock(MetadataPublisher.class);
    private final NotificationHelper mNotificationHelper = mock(NotificationHelper.class);
    private final IStorage mStorage = mock(IStorage.class);
    private final FeatureManager mFeatureManager = mock(FeatureManager.class);
    private final FakeClock mFakeClock = new FakeClock();
    private final CrossDeviceSyncServiceInjector mInjector =
            new CrossDeviceSyncServiceInjector() {
                @Override
                public NetworkManager getNetworkManager() {
                    return mNetworkManager;
                }

                @Override
                public MetadataPublisher getMetadataPublisher() {
                    return mMetadataPublisher;
                }

                @Override
                public NotificationHelper getNotificationHelper() {
                    return mNotificationHelper;
                }

                @Override
                public IStorage getGlobalStorage() {
                    return mStorage;
                }

                @Override
                public CrossDeviceSyncServiceShellCommand getSyncServiceShellCommand() {
                    return new CrossDeviceSyncServiceShellCommand(mock(NotificationHelper.class));
                }

                @Override
                public Map<String, Supplier<FeatureManager>> getFeatureManagers() {
                    return Map.of(
                            mFeatureManager.getClass().getSimpleName(), () -> mFeatureManager);
                }

                @Override
                public DelayedExecutor getDelayedExecutor() {
                    return new ClockBasedExecutor(mFakeClock);
                }
            };

    @Test
    public void testFeatureManagerLifeCycle() {
        CrossDeviceSyncServiceImpl service =
                new CrossDeviceSyncServiceImpl(
                        ApplicationProvider.getApplicationContext(), mInjector);
        InOrder inOrder =
                inOrder(
                        mNetworkManager,
                        mMetadataPublisher,
                        mNotificationHelper,
                        mFeatureManager,
                        mStorage);

        // Service created.
        service.onCreate();

        // Make sure it's initialized
        mFakeClock.advanceTime(CrossDeviceSyncServiceImpl.INIT_DELAY_MS);

        inOrder.verify(mNetworkManager).init();
        inOrder.verify(mMetadataPublisher).init();
        inOrder.verify(mNotificationHelper).init();
        inOrder.verify(mFeatureManager).init();

        // Service destroyed.
        service.onDestroy();

        // Verify destroying each feature before destroying the metadata publisher and the
        // networkManager.
        inOrder.verify(mFeatureManager).destroy();
        inOrder.verify(mNotificationHelper).destroy();
        inOrder.verify(mMetadataPublisher).destroy();
        inOrder.verify(mNetworkManager).destroy();
        ArgumentCaptor<ThrowingRunnable> captor = ArgumentCaptor.forClass(ThrowingRunnable.class);
        inOrder.verify(mStorage).runInIoThread(captor.capture());
        inOrder.verify(mStorage).shutdownIoThread();

        captor.getValue().run();
        verify(mStorage).close();
    }
}
