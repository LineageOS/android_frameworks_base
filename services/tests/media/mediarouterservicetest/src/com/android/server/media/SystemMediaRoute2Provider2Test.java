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

package com.android.server.media;

import static android.media.MediaRoute2Info.ROUTING_TYPE_APP_PROJECTION;
import static android.media.MediaRoute2Info.ROUTING_TYPE_AUDIO_PROJECTION;
import static android.media.MediaRoute2Info.ROUTING_TYPE_DISPLAY_EXTENSION;
import static android.media.MediaRoute2Info.ROUTING_TYPE_DISPLAY_MIRRORING;
import static android.media.MediaRoute2Info.ROUTING_TYPE_DISPLAY_MIRRORING_AND_AUDIO_PROJECTION;
import static android.media.MediaRoute2ProviderService.REQUEST_ID_NONE;

import static com.google.common.truth.Truth.assertThat;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.app.ActivityManager;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.res.Resources;
import android.media.AudioDeviceAttributes;
import android.media.AudioDeviceInfo;
import android.media.AudioDevicePort;
import android.media.AudioManager;
import android.media.AudioSystem;
import android.media.MediaRoute2Info;
import android.media.MediaRoute2ProviderInfo;
import android.media.MediaRoute2ProviderService;
import android.media.MediaRouter2;
import android.media.RouteDiscoveryPreference;
import android.media.RoutingSessionInfo;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.Message;
import android.os.TestLooperManager;
import android.os.UserHandle;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.flag.junit.SetFlagsRule;

import androidx.test.platform.app.InstrumentationRegistry;

import com.android.media.flags.Flags;
import com.android.server.media.MediaRoute2ProviderServiceProxy.PrivilegedRoutingSessionCallback;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

@EnableFlags(Flags.FLAG_ENABLE_MIRRORING_IN_MEDIA_ROUTER_2)
@RunWith(JUnit4.class)
public class SystemMediaRoute2Provider2Test {

    private static final String FAKE_PACKAGE_NAME = "com.example.app";
    private static final int FAKE_UID = 10001;
    private static final String BUILTIN_SPEAKER_ROUTE_ID_SUFFIX =
            ":ROUTE_ID_BUILTIN_SPEAKER;address=";

    @Rule public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    @Mock private Context mContext;
    @Mock private PackageManager mPackageManager;
    @Mock private ActivityManager mActivityManager;
    @Mock private AudioManager mAudioManager;
    @Mock private MediaRoute2Provider.Callback mCallback;
    private ActivityManager.OnUidImportanceListener mOnUidImportanceListener;

    private HandlerThread mThread;
    private TestLooperManager mLooperManager;
    private Looper mLooper;

    private SystemMediaRoute2Provider2 mProvider;
    private MediaRoute2ProviderServiceProxy mProxy;
    private ComponentName mProxyComponentName;

    @Before
    public void setUp() throws Exception {
        MockitoAnnotations.initMocks(this);
        InstrumentationRegistry.getInstrumentation()
                .getUiAutomation()
                .adoptShellPermissionIdentity(
                        android.Manifest.permission.BLUETOOTH_PRIVILEGED,
                        android.Manifest.permission.MODIFY_AUDIO_ROUTING);

        when(mContext.getPackageManager()).thenReturn(mPackageManager);
        when(mContext.getSystemService(ActivityManager.class)).thenReturn(mActivityManager);
        when(mContext.getSystemService(Context.AUDIO_SERVICE)).thenReturn(mAudioManager);
        when(mContext.getSystemService(AudioManager.class)).thenReturn(mAudioManager);

        BluetoothManager bluetoothManager = mock(BluetoothManager.class);
        BluetoothAdapter bluetoothAdapter = mock(BluetoothAdapter.class);
        when(bluetoothManager.getAdapter()).thenReturn(bluetoothAdapter);
        when(mContext.getSystemService(BluetoothManager.class)).thenReturn(bluetoothManager);

        // Avoid NPEs when populating system routes.
        Resources resources = mock(Resources.class);
        when(resources.getInteger(anyInt())).thenReturn(0);
        when(resources.getText(anyInt())).thenReturn("Built-in speaker");
        when(mContext.getResources()).thenReturn(resources);

        when(mAudioManager.getStreamMaxVolume(anyInt())).thenReturn(15);
        when(mAudioManager.getStreamVolume(anyInt())).thenReturn(5);
        AudioDeviceInfo speakerInfo =
                createAudioDeviceInfo(AudioSystem.DEVICE_OUT_SPEAKER, "Built-in speaker", "");
        when(mAudioManager.getDevices(eq(AudioManager.GET_DEVICES_OUTPUTS)))
                .thenReturn(new AudioDeviceInfo[] {speakerInfo});
        when(mAudioManager.getDevicesForAttributes(any()))
                .thenReturn(
                        List.of(
                                new AudioDeviceAttributes(
                                        AudioDeviceAttributes.ROLE_OUTPUT,
                                        AudioSystem.DEVICE_OUT_SPEAKER,
                                        "")));

        ApplicationInfo appInfo = new ApplicationInfo();
        appInfo.uid = FAKE_UID;
        when(mPackageManager.getApplicationInfoAsUser(anyString(), anyInt(), any()))
                .thenReturn(appInfo);
        when(mPackageManager.getPackagesForUid(FAKE_UID))
                .thenReturn(new String[] {FAKE_PACKAGE_NAME});

        mThread = new HandlerThread("SystemMediaRoute2Provider2TestThread");
        mThread.start();
        mLooper = mThread.getLooper();
        mLooperManager = InstrumentationRegistry.getInstrumentation().acquireLooperManager(mLooper);

        mProxyComponentName = new ComponentName("proxy.package", "proxy.class");
        mProxy =
                spy(
                        new MediaRoute2ProviderServiceProxy(
                                mContext,
                                mLooper,
                                mProxyComponentName,
                                /* isSelfScanOnlyProvider= */ false,
                                /* supportsPrivilegedRouting= */ true,
                                /* userId= */ 0));

        mProvider = SystemMediaRoute2Provider2.create(mContext, UserHandle.of(0), mLooper);
        mProvider.setCallback(mCallback);

        ArgumentCaptor<ActivityManager.OnUidImportanceListener> listenerCaptor =
                ArgumentCaptor.forClass(ActivityManager.OnUidImportanceListener.class);
        verify(mActivityManager).addOnUidImportanceListener(listenerCaptor.capture(), anyInt());
        mOnUidImportanceListener = listenerCaptor.getValue();

        executeRemainingMessagesInTheLooper();
    }

    @After
    public void tearDown() {
        mLooperManager.release();
        mThread.quitSafely();
        InstrumentationRegistry.getInstrumentation()
                .getUiAutomation()
                .dropShellPermissionIdentity();
    }

    @Test
    public void updateDiscoveryPreference_withoutPrivilegedRoutingTypes_routeNotExposed() {
        MediaRoute2Info route = createRoute("route_ap", ROUTING_TYPE_AUDIO_PROJECTION);
        updateProxyRoutes(route);
        RouteDiscoveryPreference preference =
                new RouteDiscoveryPreference.Builder(List.of(), /* activeScan= */ true)
                        .setRoutingTypes(Set.of(ROUTING_TYPE_DISPLAY_MIRRORING))
                        .build();

        mProvider.updateDiscoveryPreference(
                /* activelyScanningPackages= */ Set.of(),
                preference,
                /* perAppPreferences= */ Map.of());
        executeRemainingMessagesInTheLooper();

        Collection<MediaRoute2Info> routes = mProvider.getProviderInfo().getRoutes();
        assertThat(routes.stream().map(MediaRoute2Info::getId).toList())
                .containsExactly(mProvider.getUniqueId() + BUILTIN_SPEAKER_ROUTE_ID_SUFFIX);
    }

    @Test
    public void updateDiscoveryPreference_withMatchingPrivilegedRoutingTypes_exposesRoute() {
        MediaRoute2Info route = createRoute("route_ap", ROUTING_TYPE_AUDIO_PROJECTION);
        updateProxyRoutes(route);
        RouteDiscoveryPreference preference =
                new RouteDiscoveryPreference.Builder(List.of(), /* activeScan= */ true)
                        .setRoutingTypes(Set.of(ROUTING_TYPE_AUDIO_PROJECTION))
                        .build();

        mProvider.updateDiscoveryPreference(
                /* activelyScanningPackages= */ Set.of(),
                preference,
                /* perAppPreferences= */ Map.of());
        executeRemainingMessagesInTheLooper();

        assertThat(
                        mProvider.getProviderInfo().getRoutes().stream()
                                .filter(r -> r.getOriginalId().contains("route_ap"))
                                .findFirst()
                                .orElse(null))
                .isNotNull();
    }

    @Test
    public void updateDiscoveryPreference_matchingPrivilegedRoutingTypesRemoved_hidesRoute() {
        MediaRoute2Info route = createRoute("route_ap", ROUTING_TYPE_AUDIO_PROJECTION);
        updateProxyRoutes(route);
        scanFor(ROUTING_TYPE_AUDIO_PROJECTION);
        RouteDiscoveryPreference emptyPreference =
                new RouteDiscoveryPreference.Builder(List.of(), /* activeScan= */ true)
                        .setRoutingTypes(Set.of())
                        .build();

        mProvider.updateDiscoveryPreference(
                /* activelyScanningPackages= */ Set.of(),
                emptyPreference,
                /* perAppPreferences= */ Map.of());
        executeRemainingMessagesInTheLooper();

        Collection<MediaRoute2Info> routes = mProvider.getProviderInfo().getRoutes();
        assertThat(routes.stream().map(MediaRoute2Info::getId).toList())
                .containsExactly(mProvider.getUniqueId() + BUILTIN_SPEAKER_ROUTE_ID_SUFFIX);
    }

    @Test
    public void updateDiscoveryPreference_routeWithMultipleRoutingTypes_exposesMultipleRoutes() {
        MediaRoute2Info routeMulti =
                new MediaRoute2Info.Builder("route_multi", "Multi Type Route")
                        .addFeature(MediaRoute2Info.FEATURE_LIVE_AUDIO)
                        .addFeature(MediaRoute2Info.FEATURE_LIVE_VIDEO)
                        .setSupportedRoutingTypes(
                                Set.of(
                                        ROUTING_TYPE_AUDIO_PROJECTION,
                                        ROUTING_TYPE_DISPLAY_MIRRORING))
                        .build();

        updateProxyRoutes(routeMulti);
        scanFor(ROUTING_TYPE_AUDIO_PROJECTION, ROUTING_TYPE_DISPLAY_MIRRORING);

        Collection<MediaRoute2Info> routes = mProvider.getProviderInfo().getRoutes();
        int multiRouteCount = 0;
        Set<Integer> types = new HashSet<>();
        for (MediaRoute2Info r : routes) {
            if (r.getOriginalId().contains("route_multi")) {
                multiRouteCount++;
                types.addAll(r.getSupportedRoutingTypes());
            }
        }
        assertThat(multiRouteCount).isEqualTo(2);
        assertThat(types)
                .containsExactly(ROUTING_TYPE_AUDIO_PROJECTION, ROUTING_TYPE_DISPLAY_MIRRORING);
    }

    @Test
    public void updateDiscoveryPreference_routeWithMultipleRoutingTypes_onlyExposesRequestedType() {
        MediaRoute2Info routeMulti =
                new MediaRoute2Info.Builder("route_multi", "Multi Type Route")
                        .addFeature(MediaRoute2Info.FEATURE_LIVE_AUDIO)
                        .addFeature(MediaRoute2Info.FEATURE_LIVE_VIDEO)
                        .setSupportedRoutingTypes(
                                Set.of(
                                        ROUTING_TYPE_AUDIO_PROJECTION,
                                        ROUTING_TYPE_DISPLAY_MIRRORING))
                        .build();

        updateProxyRoutes(routeMulti);
        scanFor(ROUTING_TYPE_AUDIO_PROJECTION);

        Collection<MediaRoute2Info> routes = mProvider.getProviderInfo().getRoutes();
        int multiRouteCount = 0;
        Set<Integer> types = new HashSet<>();
        for (MediaRoute2Info r : routes) {
            if (r.getOriginalId().contains("route_multi")) {
                multiRouteCount++;
                types.addAll(r.getSupportedRoutingTypes());
            }
        }
        assertThat(multiRouteCount).isEqualTo(1);
        assertThat(types).containsExactly(ROUTING_TYPE_AUDIO_PROJECTION);
    }

    @Test
    public void updateSessionInfo_categorizesRoutesCorrectly() {
        MediaRoute2Info routeAp = createRoute("route_ap", ROUTING_TYPE_AUDIO_PROJECTION);
        MediaRoute2Info routeApp = createRoute("route_app", ROUTING_TYPE_APP_PROJECTION);
        MediaRoute2Info routeDmAp =
                createRoute("route_dmap", ROUTING_TYPE_DISPLAY_MIRRORING_AND_AUDIO_PROJECTION);
        MediaRoute2Info routeDm = createRoute("route_dm", ROUTING_TYPE_DISPLAY_MIRRORING);

        updateProxyRoutes(routeAp, routeApp, routeDmAp, routeDm);
        scanFor(
                ROUTING_TYPE_AUDIO_PROJECTION,
                ROUTING_TYPE_APP_PROJECTION,
                ROUTING_TYPE_DISPLAY_MIRRORING_AND_AUDIO_PROJECTION,
                ROUTING_TYPE_DISPLAY_MIRRORING);

        List<RoutingSessionInfo> sessions = mProvider.getSessionInfos();
        assertThat(sessions).hasSize(1);
        RoutingSessionInfo systemSession = sessions.get(0);
        assertThat(
                        systemSession.getTransferableRoutes().stream()
                                .anyMatch(r -> r.contains("route_ap")))
                .isTrue();
        assertThat(
                        systemSession.getTransferableRoutes().stream()
                                .anyMatch(r -> r.contains("route_app")))
                .isTrue();
        assertThat(
                        systemSession.getTransferableRoutes().stream()
                                .anyMatch(r -> r.contains("route_dmap")))
                .isTrue();
        assertThat(
                        systemSession.getSelectableRoutes().stream()
                                .anyMatch(r -> r.contains("route_dm")))
                .isTrue();
    }

    @Test
    public void transferToRoute_audioProjection_requestsSessionCreation() {
        MediaRoute2Info routeAp = createRoute("route_ap", ROUTING_TYPE_AUDIO_PROJECTION);
        updateProxyRoutes(routeAp);
        scanFor(ROUTING_TYPE_AUDIO_PROJECTION);
        String translatedRouteId =
                mProvider.getProviderInfo().getRoutes().stream()
                        .filter(r -> r.getOriginalId().contains("route_ap"))
                        .findFirst()
                        .get()
                        .getOriginalId();
        long requestId = 1001;
        doNothing()
                .when(mProxy)
                .requestCreatePrivilegedRoutingSession(
                        anyLong(),
                        anyString(),
                        anyString(),
                        any(),
                        anyInt(),
                        any(),
                        anyString(),
                        anyInt(),
                        any());

        mProvider.transferToRoute(
                requestId,
                UserHandle.of(0),
                FAKE_PACKAGE_NAME,
                SystemMediaRoute2Provider.SYSTEM_SESSION_ID,
                translatedRouteId,
                RoutingSessionInfo.TRANSFER_REASON_APP);
        executeRemainingMessagesInTheLooper();

        verify(mProxy)
                .requestCreatePrivilegedRoutingSession(
                        eq(requestId),
                        eq(FAKE_PACKAGE_NAME),
                        eq("route_ap"),
                        any(),
                        eq(RoutingSessionInfo.TRANSFER_REASON_APP),
                        eq(UserHandle.of(0)),
                        eq(FAKE_PACKAGE_NAME),
                        eq(ROUTING_TYPE_AUDIO_PROJECTION),
                        any());
    }

    @Test
    public void transferToRoute_appProjection_requestsSessionCreation() {
        MediaRoute2Info routeApp = createRoute("route_app", ROUTING_TYPE_APP_PROJECTION);
        updateProxyRoutes(routeApp);
        scanFor(ROUTING_TYPE_APP_PROJECTION);
        String translatedRouteId =
                mProvider.getProviderInfo().getRoutes().stream()
                        .filter(r -> r.getOriginalId().contains("route_app"))
                        .findFirst()
                        .get()
                        .getOriginalId();
        long requestId = 1002;
        doNothing()
                .when(mProxy)
                .requestCreatePrivilegedRoutingSession(
                        anyLong(),
                        anyString(),
                        anyString(),
                        any(),
                        anyInt(),
                        any(),
                        anyString(),
                        anyInt(),
                        any());

        mProvider.transferToRoute(
                requestId,
                UserHandle.of(0),
                FAKE_PACKAGE_NAME,
                SystemMediaRoute2Provider.SYSTEM_SESSION_ID,
                translatedRouteId,
                RoutingSessionInfo.TRANSFER_REASON_APP);
        executeRemainingMessagesInTheLooper();

        verify(mProxy)
                .requestCreatePrivilegedRoutingSession(
                        eq(requestId),
                        eq(FAKE_PACKAGE_NAME),
                        eq("route_app"),
                        any(),
                        eq(RoutingSessionInfo.TRANSFER_REASON_APP),
                        eq(UserHandle.of(0)),
                        eq(FAKE_PACKAGE_NAME),
                        eq(ROUTING_TYPE_APP_PROJECTION),
                        any());
    }

    @Test
    public void transferToRoute_displayMirroringAndAudioProjection_requestsSessionCreation() {
        MediaRoute2Info routeDmAp =
                createRoute("route_dmap", ROUTING_TYPE_DISPLAY_MIRRORING_AND_AUDIO_PROJECTION);
        updateProxyRoutes(routeDmAp);
        scanFor(ROUTING_TYPE_DISPLAY_MIRRORING_AND_AUDIO_PROJECTION);
        String translatedRouteId =
                mProvider.getProviderInfo().getRoutes().stream()
                        .filter(r -> r.getOriginalId().contains("route_dmap"))
                        .findFirst()
                        .get()
                        .getOriginalId();
        long requestId = 1003;
        doNothing()
                .when(mProxy)
                .requestCreatePrivilegedRoutingSession(
                        anyLong(),
                        anyString(),
                        anyString(),
                        any(),
                        anyInt(),
                        any(),
                        anyString(),
                        anyInt(),
                        any());

        mProvider.transferToRoute(
                requestId,
                UserHandle.of(0),
                FAKE_PACKAGE_NAME,
                SystemMediaRoute2Provider.SYSTEM_SESSION_ID,
                translatedRouteId,
                RoutingSessionInfo.TRANSFER_REASON_APP);
        executeRemainingMessagesInTheLooper();

        verify(mProxy)
                .requestCreatePrivilegedRoutingSession(
                        eq(requestId),
                        eq(FAKE_PACKAGE_NAME),
                        eq("route_dmap"),
                        any(),
                        eq(RoutingSessionInfo.TRANSFER_REASON_APP),
                        eq(UserHandle.of(0)),
                        eq(FAKE_PACKAGE_NAME),
                        eq(ROUTING_TYPE_DISPLAY_MIRRORING_AND_AUDIO_PROJECTION),
                        any());
    }

    @Test
    public void selectRoute_displayMirroring_requestsSessionCreation() {
        MediaRoute2Info routeDm = createRoute("route_dm", ROUTING_TYPE_DISPLAY_MIRRORING);
        updateProxyRoutes(routeDm);
        scanFor(ROUTING_TYPE_DISPLAY_MIRRORING);
        String translatedRouteId =
                mProvider.getProviderInfo().getRoutes().stream()
                        .filter(r -> r.getOriginalId().contains("route_dm"))
                        .findFirst()
                        .get()
                        .getOriginalId();
        long requestId = 1002;
        doNothing()
                .when(mProxy)
                .requestCreatePrivilegedRoutingSession(
                        anyLong(),
                        anyString(),
                        anyString(),
                        any(),
                        anyInt(),
                        any(),
                        anyString(),
                        anyInt(),
                        any());

        mProvider.selectRoute(
                requestId,
                UserHandle.of(/* userId= */ 0),
                FAKE_PACKAGE_NAME,
                SystemMediaRoute2Provider.SYSTEM_SESSION_ID,
                translatedRouteId);
        executeRemainingMessagesInTheLooper();

        verify(mProxy)
                .requestCreatePrivilegedRoutingSession(
                        eq(requestId),
                        eq(FAKE_PACKAGE_NAME),
                        eq("route_dm"),
                        any(),
                        eq(RoutingSessionInfo.TRANSFER_REASON_SYSTEM_REQUEST),
                        eq(UserHandle.of(/* userId= */ 0)),
                        eq(FAKE_PACKAGE_NAME),
                        eq(ROUTING_TYPE_DISPLAY_MIRRORING),
                        any());
    }

    @Test
    public void getSessionForPackage_withActiveProxySession_returnsOverriddenSession() {
        MediaRoute2Info routeAp = createRoute("route_ap", ROUTING_TYPE_AUDIO_PROJECTION);
        updateProxyRoutes(routeAp);
        scanFor(ROUTING_TYPE_AUDIO_PROJECTION);
        MediaRoute2Info translatedRoute =
                mProvider.getProviderInfo().getRoutes().stream()
                        .filter(r -> r.getOriginalId().contains("route_ap"))
                        .findFirst()
                        .get();
        String translatedRouteOriginalId = translatedRoute.getOriginalId();
        String translatedRouteUniqueId = translatedRoute.getId();
        long requestId = 1003;
        doAnswer(
                        invocation -> {
                            PrivilegedRoutingSessionCallback callback = invocation.getArgument(8);
                            RoutingSessionInfo serviceSession =
                                    new RoutingSessionInfo.Builder(
                                                    "service_session_id", FAKE_PACKAGE_NAME)
                                            .addSelectedRoute("route_ap")
                                            .setProviderId(mProxy.getUniqueId())
                                            .build();
                            callback.onSessionUpdate(serviceSession);
                            return null;
                        })
                .when(mProxy)
                .requestCreatePrivilegedRoutingSession(
                        anyLong(),
                        anyString(),
                        anyString(),
                        any(),
                        anyInt(),
                        any(),
                        anyString(),
                        anyInt(),
                        any());

        mProvider.transferToRoute(
                requestId,
                UserHandle.of(/* userId= */ 0),
                FAKE_PACKAGE_NAME,
                SystemMediaRoute2Provider.SYSTEM_SESSION_ID,
                translatedRouteOriginalId,
                RoutingSessionInfo.TRANSFER_REASON_APP);
        executeRemainingMessagesInTheLooper();

        RoutingSessionInfo session = mProvider.getSessionForPackage(FAKE_PACKAGE_NAME);
        assertThat(session).isNotNull();
        assertThat(session.getClientPackageName()).isEqualTo(FAKE_PACKAGE_NAME);
        List<String> selectedRoutes = session.getSelectedRoutes();
        assertThat(selectedRoutes).containsExactly(translatedRouteUniqueId);
        assertThat(
                        mProvider.getProviderInfo().getRoutes().stream()
                                .anyMatch(r -> r.getOriginalId().equals(translatedRouteOriginalId)))
                .isTrue();
        assertThat(
                        session.getTransferableRoutes()
                                .contains(
                                        mProvider.getUniqueId() + BUILTIN_SPEAKER_ROUTE_ID_SUFFIX))
                .isTrue();
        List<RoutingSessionInfo> providerSessions = mProvider.getSessionInfos();
        assertThat(providerSessions).hasSize(2);
        assertThat(providerSessions.stream().anyMatch(s -> s.getId().equals(session.getId())))
                .isTrue();
        verify(mCallback, atLeastOnce())
                .onSessionUpdated(eq(mProvider), any(), any(), anyBoolean());
    }

    @Test
    public void getSessionForPackage_withoutActiveProxySession_returnsGlobalSession() {
        RoutingSessionInfo session = mProvider.getSessionForPackage(FAKE_PACKAGE_NAME);

        assertThat(session).isNotNull();
        assertThat(session.getOriginalId()).isEqualTo(SystemMediaRoute2Provider.SYSTEM_SESSION_ID);
        assertThat(session.getClientPackageName()).isEqualTo(FAKE_PACKAGE_NAME);
        List<String> selectedRoutes = session.getSelectedRoutes();
        assertThat(selectedRoutes)
                .containsExactly(mProvider.getUniqueId() + BUILTIN_SPEAKER_ROUTE_ID_SUFFIX);
    }

    @Test
    public void releaseSession_explicitly_cleansUpMapsAndNotifiesProxy() {
        MediaRoute2Info routeAp = createRoute("route_ap", ROUTING_TYPE_AUDIO_PROJECTION);
        updateProxyRoutes(routeAp);
        scanFor(ROUTING_TYPE_AUDIO_PROJECTION);
        MediaRoute2Info translatedRoute =
                mProvider.getProviderInfo().getRoutes().stream()
                        .filter(r -> r.getOriginalId().contains("route_ap"))
                        .findFirst()
                        .get();
        String translatedRouteOriginalId = translatedRoute.getOriginalId();
        long requestId = 1004;
        doAnswer(
                        invocation -> {
                            PrivilegedRoutingSessionCallback callback = invocation.getArgument(8);
                            RoutingSessionInfo serviceSession =
                                    new RoutingSessionInfo.Builder(
                                                    "service_session_id", FAKE_PACKAGE_NAME)
                                            .addSelectedRoute("route_ap")
                                            .setProviderId(mProxy.getUniqueId())
                                            .build();
                            callback.onSessionUpdate(serviceSession);
                            return null;
                        })
                .when(mProxy)
                .requestCreatePrivilegedRoutingSession(
                        anyLong(),
                        anyString(),
                        anyString(),
                        any(),
                        anyInt(),
                        any(),
                        anyString(),
                        anyInt(),
                        any());
        mProvider.transferToRoute(
                requestId,
                UserHandle.of(0),
                FAKE_PACKAGE_NAME,
                SystemMediaRoute2Provider.SYSTEM_SESSION_ID,
                translatedRouteOriginalId,
                RoutingSessionInfo.TRANSFER_REASON_APP);
        executeRemainingMessagesInTheLooper();
        RoutingSessionInfo session = mProvider.getSessionForPackage(FAKE_PACKAGE_NAME);
        String translatedSessionId = session.getOriginalId();

        mProvider.releaseSession(requestId, translatedSessionId);
        executeRemainingMessagesInTheLooper();

        RoutingSessionInfo releasedSession = mProvider.getSessionForPackage(FAKE_PACKAGE_NAME);
        assertThat(releasedSession.getOriginalId())
                .isEqualTo(SystemMediaRoute2Provider.SYSTEM_SESSION_ID);
        verify(mProxy).releaseSession(eq(requestId), eq("service_session_id"), eq(false));
    }

    @Test
    public void onUidImportanceChanged_appDropsBelowService_releasesSession() {
        MediaRoute2Info routeAp = createRoute("route_ap", ROUTING_TYPE_AUDIO_PROJECTION);
        updateProxyRoutes(routeAp);
        scanFor(ROUTING_TYPE_AUDIO_PROJECTION);
        MediaRoute2Info translatedRoute =
                mProvider.getProviderInfo().getRoutes().stream()
                        .filter(r -> r.getOriginalId().contains("route_ap"))
                        .findFirst()
                        .get();
        String translatedRouteOriginalId = translatedRoute.getOriginalId();
        long requestId = 1005;
        doAnswer(
                        invocation -> {
                            PrivilegedRoutingSessionCallback callback = invocation.getArgument(8);
                            RoutingSessionInfo serviceSession =
                                    new RoutingSessionInfo.Builder(
                                                    "service_session_id", FAKE_PACKAGE_NAME)
                                            .addSelectedRoute("route_ap")
                                            .setProviderId(mProxy.getUniqueId())
                                            .build();
                            callback.onSessionUpdate(serviceSession);
                            return null;
                        })
                .when(mProxy)
                .requestCreatePrivilegedRoutingSession(
                        anyLong(),
                        anyString(),
                        anyString(),
                        any(),
                        anyInt(),
                        any(),
                        anyString(),
                        anyInt(),
                        any());
        mProvider.transferToRoute(
                requestId,
                UserHandle.of(0),
                FAKE_PACKAGE_NAME,
                SystemMediaRoute2Provider.SYSTEM_SESSION_ID,
                translatedRouteOriginalId,
                RoutingSessionInfo.TRANSFER_REASON_APP);
        executeRemainingMessagesInTheLooper();

        mOnUidImportanceListener.onUidImportance(
                FAKE_UID, ActivityManager.RunningAppProcessInfo.IMPORTANCE_BACKGROUND);
        executeRemainingMessagesInTheLooper();

        verify(mProxy).releaseSession(eq(REQUEST_ID_NONE), eq("service_session_id"), eq(false));
        RoutingSessionInfo releasedSession = mProvider.getSessionForPackage(FAKE_PACKAGE_NAME);
        assertThat(releasedSession.getOriginalId())
                .isEqualTo(SystemMediaRoute2Provider.SYSTEM_SESSION_ID);
    }

    @Test
    public void setRouteVolume_forwardsToProxy() {
        MediaRoute2Info routeAp = createRoute("route_ap", ROUTING_TYPE_AUDIO_PROJECTION);
        updateProxyRoutes(routeAp);
        scanFor(ROUTING_TYPE_AUDIO_PROJECTION);
        String translatedRouteId =
                mProvider.getProviderInfo().getRoutes().stream()
                        .filter(r -> r.getOriginalId().contains("route_ap"))
                        .findFirst()
                        .get()
                        .getOriginalId();
        long requestId = 1006;
        int volume = 10;

        mProvider.setRouteVolume(requestId, translatedRouteId, volume);
        executeRemainingMessagesInTheLooper();

        verify(mProxy).setRouteVolume(eq(requestId), eq("route_ap"), eq(volume));
    }

    @Test
    public void maybeHandleVolumeKeyEvent_forwardsToActiveSessionProxy() {
        MediaRoute2Info routeAp = createRoute("route_ap", ROUTING_TYPE_AUDIO_PROJECTION);
        updateProxyRoutes(routeAp);
        scanFor(ROUTING_TYPE_AUDIO_PROJECTION);
        MediaRoute2Info translatedRoute =
                mProvider.getProviderInfo().getRoutes().stream()
                        .filter(r -> r.getOriginalId().contains("route_ap"))
                        .findFirst()
                        .get();
        String translatedRouteOriginalId = translatedRoute.getOriginalId();
        long requestId = 1007;
        doAnswer(
                        invocation -> {
                            PrivilegedRoutingSessionCallback callback = invocation.getArgument(8);
                            RoutingSessionInfo serviceSession =
                                    new RoutingSessionInfo.Builder(
                                                    "service_session_id", FAKE_PACKAGE_NAME)
                                            .addSelectedRoute("route_ap")
                                            .setProviderId(mProxy.getUniqueId())
                                            .setVolumeHandling(
                                                    MediaRoute2Info.PLAYBACK_VOLUME_VARIABLE)
                                            .setVolumeMax(100)
                                            .setVolume(50)
                                            .build();
                            callback.onSessionUpdate(serviceSession);
                            return null;
                        })
                .when(mProxy)
                .requestCreatePrivilegedRoutingSession(
                        anyLong(),
                        anyString(),
                        anyString(),
                        any(),
                        anyInt(),
                        any(),
                        anyString(),
                        anyInt(),
                        any());
        mProvider.transferToRoute(
                requestId,
                UserHandle.of(/* userId= */ 0),
                FAKE_PACKAGE_NAME,
                SystemMediaRoute2Provider.SYSTEM_SESSION_ID,
                translatedRouteOriginalId,
                RoutingSessionInfo.TRANSFER_REASON_APP);
        executeRemainingMessagesInTheLooper();

        RoutingSessionInfo session = mProvider.getSessionForPackage(FAKE_PACKAGE_NAME);
        List<RoutingSessionInfo> providerSessions = mProvider.getSessionInfos();
        assertThat(providerSessions).hasSize(2);
        assertThat(providerSessions.stream().anyMatch(s -> s.getId().equals(session.getId())))
                .isTrue();
        boolean handled =
                mProvider.maybeHandleVolumeKeyEventForSystemMediaSession(
                        requestId, AudioManager.ADJUST_RAISE);
        executeRemainingMessagesInTheLooper();

        assertThat(handled).isTrue();
        verify(mProxy).setSessionVolume(eq(requestId), eq("service_session_id"), eq(55));
    }

    @Test
    public void displayExtensionRoute_isExposedButNoTransferableOrSelectable() {
        MediaRoute2Info routeDe = createRoute("route_de", ROUTING_TYPE_DISPLAY_EXTENSION);

        updateProxyRoutes(routeDe);
        scanFor(ROUTING_TYPE_DISPLAY_EXTENSION);

        assertThat(
                        mProvider.getProviderInfo().getRoutes().stream()
                                .filter(r -> r.getOriginalId().contains("route_de"))
                                .findFirst()
                                .orElse(null))
                .isNotNull();
        List<RoutingSessionInfo> sessions = mProvider.getSessionInfos();
        assertThat(sessions).hasSize(1);
        RoutingSessionInfo systemSession = sessions.get(0);
        var transferableRoutes = systemSession.getTransferableRoutes();
        assertThat(transferableRoutes.stream().filter(r -> r.contains("route_de")).findFirst())
                .isEmpty();
        var selectableRoutes = systemSession.getSelectableRoutes();
        assertThat(selectableRoutes.stream().filter(r -> r.contains("route_de")).findFirst())
                .isEmpty();
    }

    private void executeRemainingMessagesInTheLooper() {
        Message msg = mLooperManager.poll();
        while (msg != null) {
            mLooperManager.execute(msg);
            msg = mLooperManager.poll();
        }
    }

    @Test
    public void selectRoute_notSelectableRoute_fails() {
        MediaRoute2Info routeAp = createRoute("route_ap", ROUTING_TYPE_AUDIO_PROJECTION);
        updateProxyRoutes(routeAp);
        scanFor(ROUTING_TYPE_AUDIO_PROJECTION);
        String translatedRouteId =
                mProvider.getProviderInfo().getRoutes().stream()
                        .filter(r -> r.getOriginalId().contains("route_ap"))
                        .findFirst()
                        .get()
                        .getOriginalId();
        long requestId = 1008;

        mProvider.selectRoute(
                requestId,
                UserHandle.of(0),
                FAKE_PACKAGE_NAME,
                SystemMediaRoute2Provider.SYSTEM_SESSION_ID,
                translatedRouteId);
        executeRemainingMessagesInTheLooper();

        verify(mCallback).onRequestFailed(eq(mProvider), eq(requestId), anyInt());
    }

    @Test
    public void transferToRoute_notTransferableRoute_fails() {
        MediaRoute2Info routeDm = createRoute("route_dm", ROUTING_TYPE_DISPLAY_MIRRORING);
        updateProxyRoutes(routeDm);
        scanFor(ROUTING_TYPE_DISPLAY_MIRRORING);
        String translatedRouteId =
                mProvider.getProviderInfo().getRoutes().stream()
                        .filter(r -> r.getOriginalId().contains("route_dm"))
                        .findFirst()
                        .get()
                        .getOriginalId();
        long requestId = 1009;

        mProvider.transferToRoute(
                requestId,
                UserHandle.of(0),
                FAKE_PACKAGE_NAME,
                SystemMediaRoute2Provider.SYSTEM_SESSION_ID,
                translatedRouteId,
                RoutingSessionInfo.TRANSFER_REASON_APP);
        executeRemainingMessagesInTheLooper();

        verify(mCallback)
                .onRequestFailed(
                        eq(mProvider),
                        eq(requestId),
                        eq(MediaRoute2ProviderService.REASON_REJECTED));
    }

    @Test
    public void selectRoute_displayMirroring_success_overridesSession() {
        MediaRoute2Info routeDm = createRoute("route_dm", ROUTING_TYPE_DISPLAY_MIRRORING);
        updateProxyRoutes(routeDm);
        scanFor(ROUTING_TYPE_DISPLAY_MIRRORING);
        MediaRoute2Info translatedRoute =
                mProvider.getProviderInfo().getRoutes().stream()
                        .filter(r -> r.getOriginalId().contains("route_dm"))
                        .findFirst()
                        .get();
        String translatedRouteOriginalId = translatedRoute.getOriginalId();
        String translatedRouteUniqueId = translatedRoute.getId();
        long requestId = 1010;
        doAnswer(
                        invocation -> {
                            PrivilegedRoutingSessionCallback callback = invocation.getArgument(8);
                            RoutingSessionInfo serviceSession =
                                    new RoutingSessionInfo.Builder(
                                                    "service_session_id", FAKE_PACKAGE_NAME)
                                            .addSelectedRoute("route_dm")
                                            .setProviderId(mProxy.getUniqueId())
                                            .build();
                            callback.onSessionUpdate(serviceSession);
                            return null;
                        })
                .when(mProxy)
                .requestCreatePrivilegedRoutingSession(
                        anyLong(),
                        anyString(),
                        anyString(),
                        any(),
                        anyInt(),
                        any(),
                        anyString(),
                        anyInt(),
                        any());

        mProvider.selectRoute(
                requestId,
                UserHandle.of(/* userId= */ 0),
                FAKE_PACKAGE_NAME,
                SystemMediaRoute2Provider.SYSTEM_SESSION_ID,
                translatedRouteOriginalId);
        executeRemainingMessagesInTheLooper();

        RoutingSessionInfo session = mProvider.getSessionForPackage(FAKE_PACKAGE_NAME);
        assertThat(session).isNotNull();
        assertThat(session.getClientPackageName()).isEqualTo(FAKE_PACKAGE_NAME);
        List<String> selectedRoutes = session.getSelectedRoutes();
        assertThat(selectedRoutes).containsExactly(translatedRouteUniqueId);
        assertThat(
                        session.getTransferableRoutes()
                                .contains(
                                        mProvider.getUniqueId() + BUILTIN_SPEAKER_ROUTE_ID_SUFFIX))
                .isTrue();
        List<RoutingSessionInfo> providerSessions = mProvider.getSessionInfos();
        assertThat(providerSessions).hasSize(2);
        assertThat(providerSessions.stream().anyMatch(s -> s.getId().equals(session.getId())))
                .isTrue();
        verify(mCallback, atLeastOnce())
                .onSessionUpdated(eq(mProvider), any(), any(), anyBoolean());
    }

    @Test
    public void requestCreateSession_displayExtension_requestsSessionCreation() {
        MediaRoute2Info routeDe = createRoute("route_de", ROUTING_TYPE_DISPLAY_EXTENSION);
        updateProxyRoutes(routeDe);
        scanFor(ROUTING_TYPE_DISPLAY_EXTENSION);
        String translatedRouteId =
                mProvider.getProviderInfo().getRoutes().stream()
                        .filter(r -> r.getOriginalId().contains("route_de"))
                        .findFirst()
                        .get()
                        .getOriginalId();
        long requestId = 1234;
        doNothing()
                .when(mProxy)
                .requestCreatePrivilegedRoutingSession(
                        anyLong(),
                        anyString(),
                        anyString(),
                        any(),
                        anyInt(),
                        any(),
                        anyString(),
                        anyInt(),
                        any());

        mProvider.requestCreateSession(
                requestId,
                MediaRouter2.PACKAGE_NAME_SYSTEM,
                translatedRouteId,
                /* sessionHints= */ null,
                RoutingSessionInfo.TRANSFER_REASON_APP,
                UserHandle.of(0),
                MediaRouter2.PACKAGE_NAME_SYSTEM);
        executeRemainingMessagesInTheLooper();

        verify(mProxy)
                .requestCreatePrivilegedRoutingSession(
                        eq(requestId),
                        eq(MediaRouter2.PACKAGE_NAME_SYSTEM),
                        eq("route_de"),
                        any(),
                        eq(RoutingSessionInfo.TRANSFER_REASON_APP),
                        eq(UserHandle.of(0)),
                        eq(MediaRouter2.PACKAGE_NAME_SYSTEM),
                        eq(ROUTING_TYPE_DISPLAY_EXTENSION),
                        any());
    }

    @Test
    public void requestCreateSession_displayExtension_wrongPackageName_rejects() {
        MediaRoute2Info routeDe = createRoute("route_de", ROUTING_TYPE_DISPLAY_EXTENSION);
        updateProxyRoutes(routeDe);
        scanFor(ROUTING_TYPE_DISPLAY_EXTENSION);
        String translatedRouteId =
                mProvider.getProviderInfo().getRoutes().stream()
                        .filter(r -> r.getOriginalId().contains("route_de"))
                        .findFirst()
                        .get()
                        .getOriginalId();
        long requestId = 1235;

        mProvider.requestCreateSession(
                requestId,
                FAKE_PACKAGE_NAME,
                translatedRouteId,
                /* sessionHints= */ null,
                RoutingSessionInfo.TRANSFER_REASON_APP,
                UserHandle.of(0),
                FAKE_PACKAGE_NAME);
        executeRemainingMessagesInTheLooper();

        verify(mCallback)
                .onRequestFailed(
                        eq(mProvider),
                        eq(requestId),
                        eq(MediaRoute2ProviderService.REASON_REJECTED));
    }

    @Test
    public void displayExtensionSession_created() {
        MediaRoute2Info routeDe = createRoute("route_de", ROUTING_TYPE_DISPLAY_EXTENSION);
        updateProxyRoutes(routeDe);
        scanFor(ROUTING_TYPE_DISPLAY_EXTENSION);
        MediaRoute2Info translatedRouteDe =
                mProvider.getProviderInfo().getRoutes().stream()
                        .filter(r -> r.getOriginalId().contains("route_de"))
                        .findFirst()
                        .get();
        String translatedRouteOriginalId = translatedRouteDe.getOriginalId();
        String translatedRouteUniqueId = translatedRouteDe.getId();
        long requestId = 1234;
        ArgumentCaptor<PrivilegedRoutingSessionCallback> callbackCaptor =
                ArgumentCaptor.forClass(PrivilegedRoutingSessionCallback.class);
        doNothing()
                .when(mProxy)
                .requestCreatePrivilegedRoutingSession(
                        anyLong(),
                        anyString(),
                        anyString(),
                        any(),
                        anyInt(),
                        any(),
                        anyString(),
                        anyInt(),
                        callbackCaptor.capture());
        mProvider.requestCreateSession(
                requestId,
                MediaRouter2.PACKAGE_NAME_SYSTEM,
                translatedRouteOriginalId,
                /* sessionHints= */ null,
                RoutingSessionInfo.TRANSFER_REASON_APP,
                UserHandle.of(0),
                MediaRouter2.PACKAGE_NAME_SYSTEM);
        executeRemainingMessagesInTheLooper();
        PrivilegedRoutingSessionCallback callback = callbackCaptor.getValue();
        RoutingSessionInfo sessionDe =
                new RoutingSessionInfo.Builder("session_de", MediaRouter2.PACKAGE_NAME_SYSTEM)
                        .setProviderId(mProxy.getUniqueId())
                        .addSelectedRoute("route_de")
                        .build();

        callback.onSessionUpdate(sessionDe);
        executeRemainingMessagesInTheLooper();

        ArgumentCaptor<RoutingSessionInfo> sessionCaptor =
                ArgumentCaptor.forClass(RoutingSessionInfo.class);
        verify(mCallback).onSessionCreated(eq(mProvider), eq(requestId), sessionCaptor.capture());
        RoutingSessionInfo translatedSession = sessionCaptor.getValue();
        assertThat(translatedSession).isNotNull();
        assertThat(translatedSession.getSelectedRoutes()).contains(translatedRouteUniqueId);
    }

    @Test
    public void displayExtensionSession_updated() {
        MediaRoute2Info routeDe = createRoute("route_de", ROUTING_TYPE_DISPLAY_EXTENSION);
        updateProxyRoutes(routeDe);
        scanFor(ROUTING_TYPE_DISPLAY_EXTENSION);
        MediaRoute2Info translatedRouteDe =
                mProvider.getProviderInfo().getRoutes().stream()
                        .filter(r -> r.getOriginalId().contains("route_de"))
                        .findFirst()
                        .get();
        String translatedRouteOriginalId = translatedRouteDe.getOriginalId();
        long requestId = 1234;
        ArgumentCaptor<PrivilegedRoutingSessionCallback> callbackCaptor =
                ArgumentCaptor.forClass(PrivilegedRoutingSessionCallback.class);
        doNothing()
                .when(mProxy)
                .requestCreatePrivilegedRoutingSession(
                        anyLong(),
                        anyString(),
                        anyString(),
                        any(),
                        anyInt(),
                        any(),
                        anyString(),
                        anyInt(),
                        callbackCaptor.capture());
        mProvider.requestCreateSession(
                requestId,
                MediaRouter2.PACKAGE_NAME_SYSTEM,
                translatedRouteOriginalId,
                /* sessionHints= */ null,
                RoutingSessionInfo.TRANSFER_REASON_APP,
                UserHandle.of(0),
                MediaRouter2.PACKAGE_NAME_SYSTEM);
        executeRemainingMessagesInTheLooper();
        PrivilegedRoutingSessionCallback callback = callbackCaptor.getValue();
        RoutingSessionInfo sessionDe =
                new RoutingSessionInfo.Builder("session_de", MediaRouter2.PACKAGE_NAME_SYSTEM)
                        .setProviderId(mProxy.getUniqueId())
                        .addSelectedRoute("route_de")
                        .build();
        callback.onSessionUpdate(sessionDe);
        executeRemainingMessagesInTheLooper();
        reset(mCallback);
        RoutingSessionInfo sessionDeUpdated =
                new RoutingSessionInfo.Builder(sessionDe)
                        .addSelectedRoute("route_de")
                        .setVolume(10)
                        .build();

        callback.onSessionUpdate(sessionDeUpdated);
        executeRemainingMessagesInTheLooper();

        ArgumentCaptor<RoutingSessionInfo> sessionCaptor =
                ArgumentCaptor.forClass(RoutingSessionInfo.class);
        verify(mCallback)
                .onSessionUpdated(eq(mProvider), sessionCaptor.capture(), any(), anyBoolean());
        RoutingSessionInfo translatedSessionUpdated = sessionCaptor.getValue();
        assertThat(translatedSessionUpdated.getVolume()).isEqualTo(10);
    }

    @Test
    public void updateProviderInfo_whenRouteIsSelectedInSession_includesRoute() {
        MediaRoute2Info routeDe = createRoute("route_de", ROUTING_TYPE_DISPLAY_EXTENSION);
        updateProxyRoutes(routeDe);
        scanFor(ROUTING_TYPE_DISPLAY_EXTENSION);
        MediaRoute2Info translatedRoute =
                mProvider.getProviderInfo().getRoutes().stream()
                        .filter(r -> r.getOriginalId().contains("route_de"))
                        .findFirst()
                        .get();
        String translatedRouteOriginalId = translatedRoute.getOriginalId();
        long requestId = 1008;
        ArgumentCaptor<PrivilegedRoutingSessionCallback> callbackCaptor =
                ArgumentCaptor.forClass(PrivilegedRoutingSessionCallback.class);
        doNothing()
                .when(mProxy)
                .requestCreatePrivilegedRoutingSession(
                        anyLong(),
                        anyString(),
                        anyString(),
                        any(),
                        anyInt(),
                        any(),
                        anyString(),
                        anyInt(),
                        callbackCaptor.capture());
        mProvider.requestCreateSession(
                requestId,
                MediaRouter2.PACKAGE_NAME_SYSTEM,
                translatedRouteOriginalId,
                /* sessionHints= */ null,
                RoutingSessionInfo.TRANSFER_REASON_APP,
                UserHandle.of(/* userId= */ 0),
                MediaRouter2.PACKAGE_NAME_SYSTEM);
        executeRemainingMessagesInTheLooper();
        PrivilegedRoutingSessionCallback callback = callbackCaptor.getValue();
        RoutingSessionInfo serviceSession =
                new RoutingSessionInfo.Builder(
                                "service_session_id", MediaRouter2.PACKAGE_NAME_SYSTEM)
                        .addSelectedRoute("route_de")
                        .setProviderId(mProxy.getUniqueId())
                        .build();
        callback.onSessionUpdate(serviceSession);
        executeRemainingMessagesInTheLooper();

        // Change discovering preference to drop scanning for display extension.
        scanFor(ROUTING_TYPE_AUDIO_PROJECTION);

        boolean routeIncluded =
                mProvider.getProviderInfo().getRoutes().stream()
                        .anyMatch(r -> r.getOriginalId().equals(translatedRouteOriginalId));
        assertThat(routeIncluded).isTrue();
    }

    private MediaRoute2Info createRoute(String id, int type) {
        return new MediaRoute2Info.Builder(id, "Route Name")
                .setType(type)
                .setSupportedRoutingTypes(Set.of(type))
                .addFeature("sample_feature")
                .build();
    }

    private void updateProxyRoutes(MediaRoute2Info... routes) {
        MediaRoute2ProviderInfo providerInfo =
                new MediaRoute2ProviderInfo.Builder()
                        .setUniqueId("proxy.package", mProxy.getUniqueId())
                        .addRoutes(List.of(routes))
                        .build();
        when(mProxy.getProviderInfo()).thenReturn(providerInfo);
        mProvider.updateSystemMediaRoutesFromProxy(mProxy);
        executeRemainingMessagesInTheLooper();
    }

    private void scanFor(int... routingTypes) {
        Set<Integer> types = new HashSet<>();
        for (int type : routingTypes) {
            types.add(type);
        }
        RouteDiscoveryPreference preference =
                new RouteDiscoveryPreference.Builder(List.of(), /* activeScan= */ true)
                        .setRoutingTypes(types)
                        .build();
        mProvider.updateDiscoveryPreference(
                /* activelyScanningPackages= */ Set.of(),
                preference,
                /* perAppPreferences= */ Map.of());
        executeRemainingMessagesInTheLooper();
    }

    private static AudioDeviceInfo createAudioDeviceInfo(
            @AudioDeviceInfo.AudioDeviceType int type, String name, String address) {
        return new AudioDeviceInfo(AudioDevicePort.createForTesting(type, name, address));
    }
}
