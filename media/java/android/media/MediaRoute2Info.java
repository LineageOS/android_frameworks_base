/*
 * Copyright 2019 The Android Open Source Project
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

package android.media;

import static android.media.MediaRouter2Utils.toUniqueId;
import static android.media.audio.Flags.FLAG_ENABLE_MULTICHANNEL_GROUP_DEVICE;

import static com.android.media.flags.Flags.FLAG_ENABLE_AUDIO_POLICIES_DEVICE_AND_BLUETOOTH_CONTROLLER;
import static com.android.media.flags.Flags.FLAG_ENABLE_BUILT_IN_SPEAKER_ROUTE_SUITABILITY_STATUSES;
import static com.android.media.flags.Flags.FLAG_ENABLE_MIRRORING_IN_MEDIA_ROUTER_2;
import static com.android.media.flags.Flags.FLAG_ENABLE_NEW_MEDIA_ROUTE_2_INFO_TYPES;
import static com.android.media.flags.Flags.FLAG_ENABLE_NEW_WIRED_MEDIA_ROUTE_2_INFO_TYPES;

import android.annotation.FlaggedApi;
import android.annotation.Hide;
import android.annotation.IntDef;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.annotation.SuppressLint;
import android.annotation.TestApi;
import android.content.Context;
import android.net.Uri;
import android.os.Bundle;
import android.os.Parcel;
import android.os.Parcelable;
import android.text.TextUtils;

import com.android.internal.util.Preconditions;
import com.android.media.flags.Flags;

import java.io.PrintWriter;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.stream.Collectors;

/**
 * Describes the properties of a route.
 */
public final class MediaRoute2Info implements Parcelable {
    @NonNull
    public static final Creator<MediaRoute2Info> CREATOR = new Creator<MediaRoute2Info>() {
        @Override
        public MediaRoute2Info createFromParcel(Parcel in) {
            return new MediaRoute2Info(in);
        }

        @Override
        public MediaRoute2Info[] newArray(int size) {
            return new MediaRoute2Info[size];
        }
    };

    /**
     * The {@link #getOriginalId() original id} of the route that represents the default system
     * media route.
     *
     * <p>A route id assigned to the active system route for apps that don't have permission to
     * see system routes. For example, if the two system routes are available (a Bluetooth speaker
     * and the built-in speaker), apps with no permission to see system routes will see a single
     * route with this id.
     */
    @Hide
    public static final String ROUTE_ID_DEFAULT = "DEFAULT_ROUTE";

    @Hide
    @IntDef({CONNECTION_STATE_DISCONNECTED, CONNECTION_STATE_CONNECTING,
            CONNECTION_STATE_CONNECTED})
    @Retention(RetentionPolicy.SOURCE)
    public @interface ConnectionState {}

    /**
     * The default connection state indicating the route is disconnected.
     *
     * @see #getConnectionState
     */
    public static final int CONNECTION_STATE_DISCONNECTED = 0;

    /**
     * A connection state indicating the route is in the process of connecting and is not yet
     * ready for use.
     *
     * @see #getConnectionState
     */
    public static final int CONNECTION_STATE_CONNECTING = 1;

    /**
     * A connection state indicating the route is connected.
     *
     * @see #getConnectionState
     */
    public static final int CONNECTION_STATE_CONNECTED = 2;

    @Hide
    @IntDef({PLAYBACK_VOLUME_FIXED, PLAYBACK_VOLUME_VARIABLE})
    @Retention(RetentionPolicy.SOURCE)
    public @interface PlaybackVolume {}

    /**
     * Playback information indicating the playback volume is fixed, i&#46;e&#46; it cannot be
     * controlled from this object. An example of fixed playback volume is a remote player,
     * playing over HDMI where the user prefers to control the volume on the HDMI sink, rather
     * than attenuate at the source.
     *
     * @see #getVolumeHandling()
     */
    public static final int PLAYBACK_VOLUME_FIXED = 0;
    /**
     * Playback information indicating the playback volume is variable and can be controlled
     * from this object.
     *
     * @see #getVolumeHandling()
     */
    public static final int PLAYBACK_VOLUME_VARIABLE = 1;

    @Hide
    @IntDef(
            prefix = {"TYPE_"},
            value = {
                TYPE_UNKNOWN,
                TYPE_BUILTIN_SPEAKER,
                TYPE_WIRED_HEADSET,
                TYPE_WIRED_HEADPHONES,
                TYPE_BLUETOOTH_A2DP,
                TYPE_HDMI,
                TYPE_HDMI_ARC,
                TYPE_HDMI_EARC,
                TYPE_LINE_DIGITAL,
                TYPE_LINE_ANALOG,
                TYPE_AUX_LINE,
                TYPE_USB_DEVICE,
                TYPE_USB_ACCESSORY,
                TYPE_DOCK,
                TYPE_USB_HEADSET,
                TYPE_HEARING_AID,
                TYPE_BLE_HEADSET,
                TYPE_BLE_HEARING_AID,
                TYPE_MULTICHANNEL_SPEAKER_GROUP,
                TYPE_REMOTE_TV,
                TYPE_REMOTE_SPEAKER,
                TYPE_REMOTE_AUDIO_VIDEO_RECEIVER,
                TYPE_REMOTE_TABLET,
                TYPE_REMOTE_TABLET_DOCKED,
                TYPE_REMOTE_COMPUTER,
                TYPE_REMOTE_GAME_CONSOLE,
                TYPE_REMOTE_CAR,
                TYPE_REMOTE_SMARTWATCH,
                TYPE_REMOTE_SMARTPHONE,
                TYPE_GROUP
            })
    @Retention(RetentionPolicy.SOURCE)
    public @interface Type {}

    /**
     * Indicates the route's type is unknown or undefined.
     *
     * @see #getType
     */
    public static final int TYPE_UNKNOWN = 0;

    /**
     * Indicates the route is the speaker system (i.e. a mono speaker or stereo speakers) built into
     * the device.
     *
     * @see #getType
     * @see AudioDeviceInfo#TYPE_BUILTIN_SPEAKER
     */
    public static final int TYPE_BUILTIN_SPEAKER = AudioDeviceInfo.TYPE_BUILTIN_SPEAKER;

    /**
     * Indicates the route is a headset, which is the combination of a headphones and a microphone.
     *
     * @see #getType
     * @see AudioDeviceInfo#TYPE_WIRED_HEADSET
     */
    public static final int TYPE_WIRED_HEADSET = AudioDeviceInfo.TYPE_WIRED_HEADSET;

    /**
     * Indicates the route is a pair of wired headphones.
     *
     * @see #getType
     * @see AudioDeviceInfo#TYPE_WIRED_HEADPHONES
     */
    public static final int TYPE_WIRED_HEADPHONES = AudioDeviceInfo.TYPE_WIRED_HEADPHONES;

    /**
     * Indicates the route is a bluetooth device, such as a bluetooth speaker or headphones.
     *
     * @see #getType
     * @see AudioDeviceInfo#TYPE_BLUETOOTH_A2DP
     */
    public static final int TYPE_BLUETOOTH_A2DP = AudioDeviceInfo.TYPE_BLUETOOTH_A2DP;

    /**
     * Indicates the route is an HDMI connection.
     *
     * @see #getType
     * @see AudioDeviceInfo#TYPE_HDMI
     */
    public static final int TYPE_HDMI = AudioDeviceInfo.TYPE_HDMI;

    /**
     * Indicates the route is an Audio Return Channel of an HDMI connection.
     *
     * @see #getType
     * @see AudioDeviceInfo#TYPE_HDMI_ARC
     */
    @FlaggedApi(FLAG_ENABLE_AUDIO_POLICIES_DEVICE_AND_BLUETOOTH_CONTROLLER)
    public static final int TYPE_HDMI_ARC = AudioDeviceInfo.TYPE_HDMI_ARC;

    /**
     * Indicates the route is an Enhanced Audio Return Channel of an HDMI connection.
     *
     * @see #getType
     * @see AudioDeviceInfo#TYPE_HDMI_EARC
     */
    @FlaggedApi(FLAG_ENABLE_AUDIO_POLICIES_DEVICE_AND_BLUETOOTH_CONTROLLER)
    public static final int TYPE_HDMI_EARC = AudioDeviceInfo.TYPE_HDMI_EARC;

    /**
     * Indicates the route is a digital line connection (for example S/PDIF).
     *
     * @see #getType
     * @see AudioDeviceInfo#TYPE_LINE_DIGITAL
     */
    @FlaggedApi(FLAG_ENABLE_NEW_WIRED_MEDIA_ROUTE_2_INFO_TYPES)
    public static final int TYPE_LINE_DIGITAL = AudioDeviceInfo.TYPE_LINE_DIGITAL;

    /**
     * Indicates the route is an analog line-level connection.
     *
     * @see #getType
     * @see AudioDeviceInfo#TYPE_LINE_ANALOG
     */
    @FlaggedApi(FLAG_ENABLE_NEW_WIRED_MEDIA_ROUTE_2_INFO_TYPES)
    public static final int TYPE_LINE_ANALOG = AudioDeviceInfo.TYPE_LINE_ANALOG;

    /**
     * Indicates the route is using the auxiliary line-level connectors.
     *
     * @see #getType
     * @see AudioDeviceInfo#TYPE_AUX_LINE
     */
    @FlaggedApi(FLAG_ENABLE_NEW_WIRED_MEDIA_ROUTE_2_INFO_TYPES)
    public static final int TYPE_AUX_LINE = AudioDeviceInfo.TYPE_AUX_LINE;

    /**
     * Indicates the route is a USB audio device.
     *
     * @see #getType
     * @see AudioDeviceInfo#TYPE_USB_DEVICE
     */
    public static final int TYPE_USB_DEVICE = AudioDeviceInfo.TYPE_USB_DEVICE;

    /**
     * Indicates the route is a USB audio device in accessory mode.
     *
     * @see #getType
     * @see AudioDeviceInfo#TYPE_USB_ACCESSORY
     */
    public static final int TYPE_USB_ACCESSORY = AudioDeviceInfo.TYPE_USB_ACCESSORY;

    /**
     * Indicates the route is the audio device associated with a dock.
     *
     * @see #getType
     * @see AudioDeviceInfo#TYPE_DOCK
     */
    public static final int TYPE_DOCK = AudioDeviceInfo.TYPE_DOCK;

    /**
     * Indicates the route is a USB audio headset.
     *
     * @see #getType
     * @see AudioDeviceInfo#TYPE_USB_HEADSET
     */
    public static final int TYPE_USB_HEADSET = AudioDeviceInfo.TYPE_USB_HEADSET;

    /**
     * Indicates the route is a hearing aid.
     *
     * @see #getType
     * @see AudioDeviceInfo#TYPE_HEARING_AID
     */
    public static final int TYPE_HEARING_AID = AudioDeviceInfo.TYPE_HEARING_AID;

    /**
     * Indicates the route is a Bluetooth Low Energy (BLE) HEADSET.
     *
     * @see #getType
     * @see AudioDeviceInfo#TYPE_BLE_HEADSET
     */
    public static final int TYPE_BLE_HEADSET = AudioDeviceInfo.TYPE_BLE_HEADSET;

    /**
     * Indicates the route is a Bluetooth Low Energy (BLE) HEARING AID.
     *
     * @see #getType
     * @see AudioDeviceInfo#TYPE_BLE_HEARING_AID
     */
    @Hide
    public static final int TYPE_BLE_HEARING_AID = AudioDeviceInfo.TYPE_BLE_HEARING_AID;

    /**
     * Indicates the route is a speaker group supporting multichannel contents.
     *
     * <p>The speakers in the group are connected together using local network based protocols. The
     * speaker group requires additional input of the physical positions of each individual speaker
     * to provide a better experience on multichannel contents.
     *
     * @see #getType
     * @see AudioDeviceInfo#TYPE_MULTICHANNEL_GROUP
     */
    @FlaggedApi(FLAG_ENABLE_MULTICHANNEL_GROUP_DEVICE)
    public static final int TYPE_MULTICHANNEL_SPEAKER_GROUP =
            AudioDeviceInfo.TYPE_MULTICHANNEL_GROUP;

    /**
     * Indicates the route is a remote TV.
     *
     * <p>A remote device uses a routing protocol managed by the application, as opposed to the
     * routing being done by the system.
     *
     * @see #getType
     */
    public static final int TYPE_REMOTE_TV = 1001;

    /**
     * Indicates the route is a remote speaker.
     *
     * <p>A remote device uses a routing protocol managed by the application, as opposed to the
     * routing being done by the system.
     *
     * @see #getType
     */
    public static final int TYPE_REMOTE_SPEAKER = 1002;

    /**
     * Indicates the route is a remote Audio/Video Receiver (AVR).
     *
     * <p>A remote device uses a routing protocol managed by the application, as opposed to the
     * routing being done by the system.
     *
     * @see #getType
     */
    public static final int TYPE_REMOTE_AUDIO_VIDEO_RECEIVER = 1003;

    /**
     * Indicates the route is a remote tablet.
     *
     * <p>A remote device uses a routing protocol managed by the application, as opposed to the
     * routing being done by the system.
     *
     * @see #getType
     */
    @FlaggedApi(FLAG_ENABLE_NEW_MEDIA_ROUTE_2_INFO_TYPES)
    public static final int TYPE_REMOTE_TABLET = 1004;

    /**
     * Indicates the route is a remote docked tablet.
     *
     * <p>A remote device uses a routing protocol managed by the application, as opposed to the
     * routing being done by the system.
     *
     * @see #getType
     */
    @FlaggedApi(FLAG_ENABLE_NEW_MEDIA_ROUTE_2_INFO_TYPES)
    public static final int TYPE_REMOTE_TABLET_DOCKED = 1005;

    /**
     * Indicates the route is a remote computer.
     *
     * <p>A remote device uses a routing protocol managed by the application, as opposed to the
     * routing being done by the system.
     *
     * @see #getType
     */
    @FlaggedApi(FLAG_ENABLE_NEW_MEDIA_ROUTE_2_INFO_TYPES)
    public static final int TYPE_REMOTE_COMPUTER = 1006;

    /**
     * Indicates the route is a remote gaming console.
     *
     * <p>A remote device uses a routing protocol managed by the application, as opposed to the
     * routing being done by the system.
     *
     * @see #getType
     */
    @FlaggedApi(FLAG_ENABLE_NEW_MEDIA_ROUTE_2_INFO_TYPES)
    public static final int TYPE_REMOTE_GAME_CONSOLE = 1007;

    /**
     * Indicates the route is a remote car.
     *
     * <p>A remote device uses a routing protocol managed by the application, as opposed to the
     * routing being done by the system.
     *
     * @see #getType
     */
    @FlaggedApi(FLAG_ENABLE_NEW_MEDIA_ROUTE_2_INFO_TYPES)
    public static final int TYPE_REMOTE_CAR = 1008;

    /**
     * Indicates the route is a remote smartwatch.
     *
     * <p>A remote device uses a routing protocol managed by the application, as opposed to the
     * routing being done by the system.
     *
     * @see #getType
     */
    @FlaggedApi(FLAG_ENABLE_NEW_MEDIA_ROUTE_2_INFO_TYPES)
    public static final int TYPE_REMOTE_SMARTWATCH = 1009;

    /**
     * Indicates the route is a remote smartphone.
     *
     * <p>A remote device uses a routing protocol managed by the application, as opposed to the
     * routing being done by the system.
     *
     * @see #getType
     */
    @FlaggedApi(FLAG_ENABLE_NEW_MEDIA_ROUTE_2_INFO_TYPES)
    public static final int TYPE_REMOTE_SMARTPHONE = 1010;

    /**
     * Indicates the route is a group of devices.
     *
     * @see #getType
     */
    public static final int TYPE_GROUP = 2000;

    @Hide
    @Target(ElementType.TYPE_USE)
    @IntDef(
            prefix = {"ROUTING_TYPE_"},
            value = {
                ROUTING_TYPE_OTHER,
                ROUTING_TYPE_REMOTE,
                ROUTING_TYPE_AUDIO_PROJECTION,
                ROUTING_TYPE_DISPLAY_MIRRORING,
                ROUTING_TYPE_DISPLAY_MIRRORING_AND_AUDIO_PROJECTION,
                ROUTING_TYPE_DISPLAY_EXTENSION,
                ROUTING_TYPE_APP_PROJECTION
            })
    @Retention(RetentionPolicy.SOURCE)
    public @interface RoutingType {}

    /**
     * Indicates that the route's routing type is not one of the other defined types.
     *
     * <p>This routing type can be used in the following cases:
     *
     * <ul>
     *   <li>For routes that do not support any of the other routing types.
     *   <li>For routes whose real routing type is hidden.
     *   <li>As a placeholder. For example, for backwards compatibility.
     * </ul>
     */
    @FlaggedApi(FLAG_ENABLE_MIRRORING_IN_MEDIA_ROUTER_2)
    public static final int ROUTING_TYPE_OTHER = 0;

    /**
     * Indicates that a route supports routing playback to remote devices through control commands.
     *
     * <p>This type of routing does not mirror or project the local device's video or audio, but
     * instead relies on the remote device that corresponds to this route to fetch and play the
     * media. It also requires the media app to take care of initializing and controlling playback.
     */
    @FlaggedApi(FLAG_ENABLE_MIRRORING_IN_MEDIA_ROUTER_2)
    public static final int ROUTING_TYPE_REMOTE = 1;

    /**
     * Indicates that a route supports redirecting local audio.
     *
     * <p>This routing type redirects the audio produced on the local device for playback on the
     * assigned route.
     *
     * <p>This routing type can be used to route a specific app's audio, or all apps' audio. This
     * distinction is communicated to the route provider through the {@link
     * MediaRoute2ProviderService.SessionCreationParams} passed to {@link
     * MediaRoute2ProviderService#onCreateSession(MediaRoute2ProviderService.SessionCreationParams)}
     * .
     *
     * <p>This is a privileged type of routing. Passing routes that support this type of routing to
     * {@link MediaRoute2ProviderService#notifyRoutes} requires {@link
     * android.Manifest.permission#REMOTE_DISPLAY_PROVIDER}.
     */
    @FlaggedApi(FLAG_ENABLE_MIRRORING_IN_MEDIA_ROUTER_2)
    public static final int ROUTING_TYPE_AUDIO_PROJECTION = 2;

    /**
     * Indicates that a route supports mirroring the local display to remote devices.
     *
     * <p>This routing type mirrors the screen contents produced on the local device, causing screen
     * contents to be rendered simultaneously on the local device, and the target route. This
     * routing type does not project audio. For display mirroring with audio projection, use {@link
     * #ROUTING_TYPE_DISPLAY_MIRRORING_AND_AUDIO_PROJECTION}.
     *
     * <p>This routing type can be used to mirror the display for a specific app only, or across
     * different apps. This distinction is communicated to the route provider through the {@link
     * MediaRoute2ProviderService.SessionCreationParams} passed to {@link
     * MediaRoute2ProviderService#onCreateSession(MediaRoute2ProviderService.SessionCreationParams)}
     * .
     *
     * <p>This is a privileged type of routing. Passing routes that support this type of routing to
     * {@link MediaRoute2ProviderService#notifyRoutes} requires {@link
     * android.Manifest.permission#REMOTE_DISPLAY_PROVIDER}.
     */
    @FlaggedApi(FLAG_ENABLE_MIRRORING_IN_MEDIA_ROUTER_2)
    public static final int ROUTING_TYPE_DISPLAY_MIRRORING = 3;

    /**
     * Indicates that a route supports {@link #ROUTING_TYPE_DISPLAY_MIRRORING} and {@link
     * #ROUTING_TYPE_AUDIO_PROJECTION} simultaneously.
     *
     * <p>This routing type performs both display mirroring and audio projection to the remote
     * device simultaneously.
     *
     * <p>This routing type can be used to mirror the display for a specific app only, or across
     * different apps. This distinction is communicated to the route provider through the {@link
     * MediaRoute2ProviderService.SessionCreationParams} passed to {@link
     * MediaRoute2ProviderService#onCreateSession(MediaRoute2ProviderService.SessionCreationParams)}
     * .
     *
     * <p>This is a privileged type of routing. Passing routes that support this type of routing to
     * {@link MediaRoute2ProviderService#notifyRoutes} requires {@link
     * android.Manifest.permission#REMOTE_DISPLAY_PROVIDER}.
     */
    @FlaggedApi(FLAG_ENABLE_MIRRORING_IN_MEDIA_ROUTER_2)
    public static final int ROUTING_TYPE_DISPLAY_MIRRORING_AND_AUDIO_PROJECTION = 4;

    /**
     * Indicates that a route supports display extension.
     *
     * <p>This routing type allows a route with video playback capability to act as a secondary
     * display, possibly including audio presentation and input event injection.
     *
     * <p>This routing type is only be used in the context of the system as the target package. The
     * {@link MediaRoute2ProviderService.SessionCreationParams#getTargetPackageName() target
     * package} cannot be an app.
     *
     * <p>This is a privileged type of routing. Passing routes that support this type of routing to
     * {@link MediaRoute2ProviderService#notifyRoutes} requires {@link
     * android.Manifest.permission#REMOTE_DISPLAY_PROVIDER}.
     */
    // TODO: b/479156700 - Add a link to "system" proxy router package name once available.
    @FlaggedApi(FLAG_ENABLE_MIRRORING_IN_MEDIA_ROUTER_2)
    public static final int ROUTING_TYPE_DISPLAY_EXTENSION = 5;

    /**
     * Indicates that a route supports interactive app projection.
     *
     * <p>This routing type presents the target app on the target route, including both visual and
     * audio presentation. This routing type may also include input event injection.
     *
     * <p>This routing type is only be used in the context of an app as the target package. The
     * {@link MediaRoute2ProviderService.SessionCreationParams#getTargetPackageName() target
     * package} will always be an app.
     */
    @FlaggedApi(FLAG_ENABLE_MIRRORING_IN_MEDIA_ROUTER_2)
    public static final int ROUTING_TYPE_APP_PROJECTION = 6;

    /**
     * Route feature: Live audio.
     * <p>
     * A route that supports live audio routing will allow the media audio stream
     * to be sent to supported destinations.  This can include internal speakers or
     * audio jacks on the device itself, A2DP devices, and more.
     * </p><p>
     * When a live audio route is selected, audio routing is transparent to the application.
     * All audio played on the media stream will be routed to the selected destination.
     * </p><p>
     * Refer to the class documentation for details about live audio routes.
     * </p>
     */
    public static final String FEATURE_LIVE_AUDIO = "android.media.route.feature.LIVE_AUDIO";

    /**
     * Route feature: Live video.
     * <p>
     * A route that supports live video routing will allow a mirrored version
     * of the device's primary display or a customized
     * {@link android.app.Presentation Presentation} to be sent to supported
     * destinations.
     * </p><p>
     * When a live video route is selected, audio and video routing is transparent
     * to the application.  By default, audio and video is routed to the selected
     * destination.  For certain live video routes, the application may also use a
     * {@link android.app.Presentation Presentation} to replace the mirrored view
     * on the external display with different content.
     * </p><p>
     * Refer to the class documentation for details about live video routes.
     * </p>
     *
     * @see android.app.Presentation
     */
    public static final String FEATURE_LIVE_VIDEO = "android.media.route.feature.LIVE_VIDEO";

    /**
     * Route feature: Local playback.
     */
    @Hide
    public static final String FEATURE_LOCAL_PLAYBACK =
            "android.media.route.feature.LOCAL_PLAYBACK";

    /**
     * Route feature: Remote playback.
     * <p>
     * A route that supports remote playback routing will allow an application to send
     * requests to play content remotely to supported destinations.
     * A route may only support {@link #FEATURE_REMOTE_AUDIO_PLAYBACK audio playback} or
     * {@link #FEATURE_REMOTE_VIDEO_PLAYBACK video playback}.
     * </p><p>
     * Remote playback routes destinations operate independently of the local device.
     * When a remote playback route is selected, the application can control the content
     * playing on the destination using {@link MediaRouter2.RoutingController#getControlHints()}.
     * The application may also receive status updates from the route regarding remote playback.
     * </p><p>
     * Refer to the class documentation for details about remote playback routes.
     * </p>
     * @see #FEATURE_REMOTE_AUDIO_PLAYBACK
     * @see #FEATURE_REMOTE_VIDEO_PLAYBACK
     */
    public static final String FEATURE_REMOTE_PLAYBACK =
            "android.media.route.feature.REMOTE_PLAYBACK";

    /**
     * Route feature: Remote audio playback.
     * <p>
     * A route that supports remote audio playback routing will allow an application to send
     * requests to play audio content remotely to supported destinations.
     *
     * @see #FEATURE_REMOTE_PLAYBACK
     * @see #FEATURE_REMOTE_VIDEO_PLAYBACK
     */
    public static final String FEATURE_REMOTE_AUDIO_PLAYBACK =
            "android.media.route.feature.REMOTE_AUDIO_PLAYBACK";

    /**
     * Route feature: Remote video playback.
     * <p>
     * A route that supports remote video playback routing will allow an application to send
     * requests to play video content remotely to supported destinations.
     *
     * @see #FEATURE_REMOTE_PLAYBACK
     * @see #FEATURE_REMOTE_AUDIO_PLAYBACK
     */
    public static final String FEATURE_REMOTE_VIDEO_PLAYBACK =
            "android.media.route.feature.REMOTE_VIDEO_PLAYBACK";

    /**
     * Route feature: Remote group playback.
     * <p>
     */
    @Hide
    public static final String FEATURE_REMOTE_GROUP_PLAYBACK =
            "android.media.route.feature.REMOTE_GROUP_PLAYBACK";

    /** Indicates the route is always suitable for media playback. */
    @FlaggedApi(FLAG_ENABLE_BUILT_IN_SPEAKER_ROUTE_SUITABILITY_STATUSES)
    public static final int SUITABILITY_STATUS_SUITABLE_FOR_DEFAULT_TRANSFER = 0;

    /**
     * Indicates that the route is suitable for media playback only after explicit user selection.
     */
    @FlaggedApi(FLAG_ENABLE_BUILT_IN_SPEAKER_ROUTE_SUITABILITY_STATUSES)
    public static final int SUITABILITY_STATUS_SUITABLE_FOR_MANUAL_TRANSFER = 1;

    /** Indicates that the route is never suitable for media playback. */
    @FlaggedApi(FLAG_ENABLE_BUILT_IN_SPEAKER_ROUTE_SUITABILITY_STATUSES)
    public static final int SUITABILITY_STATUS_NOT_SUITABLE_FOR_TRANSFER = 2;

    /**
     * Route suitability status.
     *
     * <p>Signals whether the route is suitable to play media.
     */
    @Hide
    @IntDef(
            value = {
                SUITABILITY_STATUS_SUITABLE_FOR_DEFAULT_TRANSFER,
                SUITABILITY_STATUS_SUITABLE_FOR_MANUAL_TRANSFER,
                SUITABILITY_STATUS_NOT_SUITABLE_FOR_TRANSFER
            })
    @Retention(RetentionPolicy.SOURCE)
    @FlaggedApi(FLAG_ENABLE_BUILT_IN_SPEAKER_ROUTE_SUITABILITY_STATUSES)
    public @interface SuitabilityStatus {}

    /**
     * Indicates whether a route is public or has a package allowlist (possibly also allowing
     * privileged routers).
     */
    @Hide
    @IntDef(
            value = {
                    VISIBILITY_PUBLIC,
                    VISIBILITY_RESTRICTED_TO_ALLOWLIST,
                    VISIBILITY_RESTRICTED_TO_ALLOWLIST_AND_PRIVILEGED
            })
    @Retention(RetentionPolicy.SOURCE)
    private @interface Visibility {}

    @Hide
    public static final int VISIBILITY_PUBLIC = 0;

    @Hide
    public static final int VISIBILITY_RESTRICTED_TO_ALLOWLIST = 1;

    @Hide
    public static final int VISIBILITY_RESTRICTED_TO_ALLOWLIST_AND_PRIVILEGED = 2;

    private final String mId;
    private final CharSequence mName;
    private final List<String> mFeatures;
    @Type
    private final int mType;
    @RoutingType private final int mRoutingType;
    private final boolean mIsSystem;
    private final Uri mIconUri;
    private final CharSequence mDescription;
    private final String mDeviceManufacturer;
    private final String mDeviceModel;
    @ConnectionState
    private final int mConnectionState;
    private final String mClientPackageName;
    private final String mProviderPackageName;
    @PlaybackVolume private final int mVolumeHandling;
    private final int mVolumeMax;
    private final int mVolume;
    private final String mAddress;
    private final Set<String> mDeduplicationIds;
    private final Bundle mExtras;
    private final String mProviderId;
    @Visibility private final int mVisibility;
    private final Set<String> mAllowedPackages;
    private final List<Set<String>> mRequiredPermissions;
    @SuitabilityStatus private final int mSuitabilityStatus;
    // Intentionally non-parceled fields. For in-process use.
    private Set<String> mTemporaryVisibilityPackages;
    private final boolean mRequiresTargetApplication;

    MediaRoute2Info(@NonNull Builder builder) {
        mId = builder.mId;
        mName = builder.mName;
        mFeatures = builder.mFeatures;
        mType = builder.mType;
        mRoutingType = builder.mRoutingType;
        mIsSystem = builder.mIsSystem;
        mIconUri = builder.mIconUri;
        mDescription = builder.mDescription;
        mDeviceManufacturer = builder.mDeviceManufacturer;
        mDeviceModel = builder.mDeviceModel;
        mConnectionState = builder.mConnectionState;
        mClientPackageName = builder.mClientPackageName;
        mProviderPackageName = builder.mProviderPackageName;
        mVolumeHandling = builder.mVolumeHandling;
        mVolumeMax = builder.mVolumeMax;
        mVolume = builder.mVolume;
        mAddress = builder.mAddress;
        mDeduplicationIds = builder.mDeduplicationIds;
        mExtras = builder.mExtras;
        mProviderId = builder.mProviderId;
        mVisibility = builder.mVisibility;
        mAllowedPackages = builder.mAllowedPackages;
        mSuitabilityStatus = builder.mSuitabilityStatus;
        mRequiredPermissions = List.copyOf(builder.mRequiredPermissions);
        mTemporaryVisibilityPackages = builder.mTemporaryVisibilityPackages;
        mRequiresTargetApplication = builder.mRequiresTargetApplication;
    }

    MediaRoute2Info(@NonNull Parcel in) {
        mId = in.readString();
        Preconditions.checkArgument(!TextUtils.isEmpty(mId));
        mName = TextUtils.CHAR_SEQUENCE_CREATOR.createFromParcel(in);
        mFeatures = in.createStringArrayList();
        mType = in.readInt();
        mRoutingType = validateRoutingType(in.readInt());
        mIsSystem = in.readBoolean();
        mIconUri = in.readParcelable(null, android.net.Uri.class);
        mDescription = TextUtils.CHAR_SEQUENCE_CREATOR.createFromParcel(in);
        mDeviceManufacturer = in.readString8();
        mDeviceModel = in.readString8();
        mConnectionState = in.readInt();
        mClientPackageName = in.readString();
        mProviderPackageName = in.readString();
        mVolumeHandling = in.readInt();
        mVolumeMax = in.readInt();
        mVolume = in.readInt();
        mAddress = in.readString();
        mDeduplicationIds = Set.of(in.readStringArray());
        mExtras = in.readBundle();
        mProviderId = in.readString();
        mVisibility = in.readInt();
        mAllowedPackages = Set.of(in.createString8Array());
        ArrayList<Set<String>> requiredPermissions = new ArrayList<>();
        int numRequiredPermissionSets = in.readInt();
        for (int i = 0; i < numRequiredPermissionSets; i++) {
            requiredPermissions.add(Set.of(in.createString8Array()));
        }
        mRequiredPermissions = List.copyOf(requiredPermissions); // Use copyOf to make it immutable.
        mSuitabilityStatus = in.readInt();
        // Intentionally non-parceled fields. For in-process use.
        mTemporaryVisibilityPackages = Set.of();
        mRequiresTargetApplication = true;
    }

    /**
     * Gets the unique id of the route, if available. Otherwise, returns the original id set by
     * {@link Builder#Builder(String, CharSequence)}.
     *
     * <p>The original id of a route is the id set by the {@link Builder} when the route is built.
     *
     * <p>The unique id of a route is based on the original id, and assigned by the system once a
     * route is published by calling {@link MediaRoute2ProviderService#notifyRoutes(Collection)}.
     * This ensures id uniqueness across routes from different providers, who assign original ids
     * which are only unique within the scope of a single provider. As a result, calling this method
     * on a route freshly created (which has not yet been published through {@link
     * MediaRoute2ProviderService#notifyRoutes(Collection)}) will return the original id, and will
     * differ from the unique id obtained from calling this method on a route obtained through
     * {@link MediaRouter2}.
     *
     * <p>Routes obtained from {@link MediaRouter2} will have unique IDs. For example, routes
     * obtained through {@link MediaRouter2#getRoutes()}, {@link
     * MediaRouter2.RouteCallback#onRoutesUpdated(List)}, or {@link
     * MediaRouter2.RoutingController#getSelectedRoutes()}.
     *
     * @see Builder#Builder(String, CharSequence)
     */
    @NonNull
    public String getId() {
        if (!TextUtils.isEmpty(mProviderId)) {
            return toUniqueId(mProviderId, mId);
        } else {
            return mId;
        }
    }

    /**
     * Gets the user-visible name of the route.
     */
    @NonNull
    public CharSequence getName() {
        return mName;
    }

    /**
     * Gets the supported features of the route.
     */
    @NonNull
    public List<String> getFeatures() {
        return mFeatures;
    }

    /**
     * Returns the type of this route.
     */
    @Type
    public int getType() {
        return mType;
    }

    /**
     * Returns the routing type of this route.
     *
     * <p>To differentiate {@link MediaRoute2Info} objects for the same physical device that use
     * different routing types, the provider should use a {@link #getDeduplicationIds()}
     * deduplication id.
     *
     * <p>A {@link MediaRoute2Info} object for the same physical device as another object with a
     * different routing type, can be added as a {@link RoutingSessionInfo#getTransferableRoutes()
     * transferable route} in a routing session in order to transfer the experience type offered to
     * the user. For example, if a {@link RoutingSessionInfo} has a sole selected route of routing
     * type {@link #ROUTING_TYPE_DISPLAY_MIRRORING}, a transferable route of routing type {@link
     * #ROUTING_TYPE_APP_PROJECTION} can be added to the session to offer the user the possibility
     * of upgrading the {@link #ROUTING_TYPE_DISPLAY_MIRRORING} experience to be {@link
     * #ROUTING_TYPE_APP_PROJECTION}.
     */
    @FlaggedApi(FLAG_ENABLE_MIRRORING_IN_MEDIA_ROUTER_2)
    @RoutingType
    public int getRoutingType() {
        return mRoutingType;
    }


    /**
     * Returns whether the route is a system route or not.
     * <p>
     * System routes are media routes directly controlled by the system
     * such as phone speaker, wired headset, and Bluetooth devices.
     * </p>
     */
    public boolean isSystemRoute() {
        return mIsSystem;
    }

    /**
     * Gets the URI of the icon representing this route.
     * <p>
     * This icon will be used in picker UIs if available.
     *
     * @return The URI of the icon representing this route, or null if none.
     */
    @Nullable
    public Uri getIconUri() {
        return mIconUri;
    }

    /**
     * Gets the user-visible description of the route.
     */
    @Nullable
    public CharSequence getDescription() {
        return mDescription;
    }

    /**
     * Gets a string that identifies the manufacturer of the underlying device.
     *
     * <p>May be null if the provider has not populated this information.
     *
     * <p>The returned string is intended for machine use, and should remain unlocalized and
     * unmodified when creating copies of this object. For example, if creating a new {@link
     * MediaRoute2Info} that points to the same physical device as the base object.
     *
     * <p>This value can be used to identify the underlying hardware in order to use special
     * iconography when the {@link #getType() device type} is not granular enough.
     *
     * @see #getDeviceModel()
     */
    @FlaggedApi(Flags.FLAG_ENABLE_DEVICE_MANUFACTURER_AND_MODEL_INFO)
    @Nullable
    public String getDeviceManufacturer() {
        return mDeviceManufacturer;
    }

    /**
     * Gets a string that identifies the model of the underlying device.
     *
     * <p>May be null if the provider has not populated this information.
     *
     * <p>The returned string is intended for machine use, and should remain unlocalized and
     * unmodified when creating copies of this object. For example, if creating a new {@link
     * MediaRoute2Info} that points to the same physical device as the base object.
     *
     * <p>This value can be used to identify the underlying hardware in order to use special
     * iconography when the {@link #getType() device type} is not granular enough.
     *
     * @see #getDeviceManufacturer()
     */
    @FlaggedApi(Flags.FLAG_ENABLE_DEVICE_MANUFACTURER_AND_MODEL_INFO)
    @Nullable
    public String getDeviceModel() {
        return mDeviceModel;
    }

    /**
     * Gets the connection state of the route.
     *
     * @return The connection state of this route: {@link #CONNECTION_STATE_DISCONNECTED},
     * {@link #CONNECTION_STATE_CONNECTING}, or {@link #CONNECTION_STATE_CONNECTED}.
     */
    @ConnectionState
    public int getConnectionState() {
        return mConnectionState;
    }

    /**
     * Gets the package name of the app using the route.
     * Returns null if no apps are using this route.
     */
    @Nullable
    public String getClientPackageName() {
        return mClientPackageName;
    }

    /**
     * Gets the package name of the {@link MediaRoute2ProviderService provider} that published the
     * route, or null if it has not yet been populated.
     *
     * <p>The package name of the route provider is populated by the system as part of {@link
     * MediaRoute2ProviderService#notifyRoutes(java.util.Collection)}. As a result, it's expectable
     * that a {@link MediaRoute2Info} instance that hasn't yet been published will have a null
     * provider package name. Otherwise, routes obtained via {@link MediaRouter2} should have a
     * populated provider package name.
     */
    @Nullable
    public String getProviderPackageName() {
        return mProviderPackageName;
    }

    /**
     * Gets information about how volume is handled on the route.
     *
     * @return {@link #PLAYBACK_VOLUME_FIXED} or {@link #PLAYBACK_VOLUME_VARIABLE}
     */
    @PlaybackVolume
    public int getVolumeHandling() {
        return mVolumeHandling;
    }

    /**
     * Gets the maximum volume of the route.
     */
    public int getVolumeMax() {
        return mVolumeMax;
    }

    /**
     * Gets the current volume of the route. This may be invalid if the route is not selected.
     */
    public int getVolume() {
        return mVolume;
    }

    /**
     * Gets the hardware address of the route if available.
     */
    @Hide
    @Nullable
    public String getAddress() {
        return mAddress;
    }

    /**
     * Gets the deduplication IDs associated to the route.
     *
     * <p>Two routes with a matching deduplication ID originate from the same receiver device.
     */
    @NonNull
    public Set<String> getDeduplicationIds() {
        return mDeduplicationIds;
    }

    /**
     * Gets an optional bundle with extra data.
     */
    @Nullable
    public Bundle getExtras() {
        return mExtras == null ? null : new Bundle(mExtras);
    }

    /**
     * Gets the original id set by {@link Builder#Builder(String, CharSequence)}.
     */
    @NonNull
    @TestApi
    public String getOriginalId() {
        return mId;
    }

    /**
     * Gets the provider id of the route. It is assigned automatically by
     * {@link com.android.server.media.MediaRouterService}.
     *
     * @return provider id of the route or null if it's not set.
     */
    @Hide
    @Nullable
    public String getProviderId() {
        return mProviderId;
    }

    /**
     * Returns if the route has at least one of the specified route features.
     *
     * @param features the list of route features to consider
     * @return {@code true} if the route has at least one feature in the list
     */
    @Hide
    public boolean hasAnyFeatures(@NonNull Collection<String> features) {
        Objects.requireNonNull(features, "features must not be null");
        for (String feature : features) {
            if (getFeatures().contains(feature)) {
                return true;
            }
        }
        return false;
    }

    /** Returns whether this route supports {@link #ROUTING_TYPE_REMOTE remote routing}. */
    @Hide
    public boolean isRemoteRoute() {
        return mRoutingType == ROUTING_TYPE_REMOTE;
    }

    /**
     * Returns whether this route requires a target application to be routed.
     *
     * <p>This media route can be used by the system as a whole if this returns {@code false}. Some
     * experiences, like app projection require a target application. Others, like display
     * mirroring, can target a specific app or the display itself.
     *
     * <p>This field is intentionally non-parcelable, because it is intended to be used only within
     * system_server.
     */
    @Hide
    public boolean requiresTargetApplication() {
        return mRequiresTargetApplication;
    }

    /**
     * Returns true if the route info has all of the required field.
     * A route is valid if and only if it is obtained from
     * {@link com.android.server.media.MediaRouterService}.
     */
    @Hide
    public boolean isValid() {
        if (TextUtils.isEmpty(getId()) || TextUtils.isEmpty(getName())
                || TextUtils.isEmpty(getProviderId())) {
            return false;
        }
        return true;
    }

    /**
     * Returns whether this route can be seen by any router (i.e. has no visibility or permissions
     * restrictions).
     */
    @Hide
    public boolean isPublic() {
        return mVisibility == VISIBILITY_PUBLIC && mRequiredPermissions.isEmpty();
    }

    /**
     * Returns whether this route is visible to the package with the given name.
     */
    @Hide
    public boolean isVisibleTo(@NonNull String packageName) {
        return mVisibility == VISIBILITY_PUBLIC
                || TextUtils.equals(getProviderPackageName(), packageName)
                || mAllowedPackages.contains(packageName)
                || mTemporaryVisibilityPackages.contains(packageName);
    }

    @Hide
    public boolean isVisibleTo(@NonNull String packageName, boolean callerIsPrivileged) {
        return isVisibleTo(packageName)
                || (callerIsPrivileged
                && mVisibility == VISIBILITY_RESTRICTED_TO_ALLOWLIST_AND_PRIVILEGED)
                || mTemporaryVisibilityPackages.contains(packageName);
    }

    /**
     * @return a list of permission sets - all the permissions in at least one of these sets must be
     * held to see this route.
     */
    @NonNull
    public List<Set<String>> getRequiredPermissions() {
        return mRequiredPermissions;
    }

    /**
     * Returns a set of packages that should be allowed to see this route regardless of other
     * visibility or permissions-based restrictions.
     */
    @Hide
    public Set<String> getTemporaryVisibilityPackages() {
        return mTemporaryVisibilityPackages;
    }

    /**
     * Returns whether this route's type can only be published by the system route provider.
     *
     * @see #isSystemRoute()
     */
    @Hide
    // The default case catches all other types.
    @SuppressLint("SwitchIntDef")
    public boolean isSystemRouteType() {
        return switch (mType) {
            case TYPE_BUILTIN_SPEAKER,
                            TYPE_AUX_LINE,
                            TYPE_BLUETOOTH_A2DP,
                            TYPE_DOCK,
                            TYPE_BLE_HEADSET,
                            TYPE_BLE_HEARING_AID,
                            TYPE_HEARING_AID,
                            TYPE_HDMI,
                            TYPE_HDMI_ARC,
                            TYPE_HDMI_EARC,
                            TYPE_LINE_DIGITAL,
                            TYPE_LINE_ANALOG,
                            TYPE_USB_ACCESSORY,
                            TYPE_USB_DEVICE,
                            TYPE_USB_HEADSET,
                            TYPE_WIRED_HEADPHONES,
                            TYPE_WIRED_HEADSET ->
                    true;
            default -> false;
        };
    }

    /** Returns the route suitability status. */
    @SuitabilityStatus
    @FlaggedApi(FLAG_ENABLE_BUILT_IN_SPEAKER_ROUTE_SUITABILITY_STATUSES)
    public int getSuitabilityStatus() {
        return mSuitabilityStatus;
    }

    /**
     * Dumps the current state of the object to the given {@code pw} as a human-readable string.
     *
     * <p> Used in the context of dumpsys. </p>
     */
    @Hide
    public void dump(@NonNull PrintWriter pw, @NonNull String prefix) {
        pw.println(prefix + "MediaRoute2Info");

        String indent = prefix + "  ";

        pw.println(indent + "mId=" + mId);
        pw.println(indent + "mName=" + mName);
        pw.println(indent + "mFeatures=" + mFeatures);
        pw.println(indent + "mType=" + getDeviceTypeString(mType));
        pw.println(indent + "mRoutingType=" + getRoutingTypeString(mRoutingType));
        pw.println(indent + "mIsSystem=" + mIsSystem);
        pw.println(indent + "mIconUri=" + mIconUri);
        pw.println(indent + "mDescription=" + mDescription);
        pw.println(indent + "mDeviceManufacturer=" + mDeviceManufacturer);
        pw.println(indent + "mDeviceModel=" + mDeviceModel);
        pw.println(indent + "mConnectionState=" + mConnectionState);
        pw.println(indent + "mClientPackageName=" + mClientPackageName);
        pw.println(indent + "mProviderPackageName=" + mProviderPackageName);

        dumpVolume(pw, indent);

        pw.println(indent + "mAddress=" + mAddress);
        pw.println(indent + "mDeduplicationIds=" + mDeduplicationIds);
        pw.println(indent + "mExtras=" + mExtras);
        pw.println(indent + "mProviderId=" + mProviderId);
        pw.println(indent + "mVisibility=" + mVisibility);
        pw.println(indent + "mAllowedPackages=" + mAllowedPackages);
        pw.println(indent + "mSuitabilityStatus=" + mSuitabilityStatus);
        pw.println(indent + "mRequiredPermissions=" + mRequiredPermissions);
    }

    private void dumpVolume(@NonNull PrintWriter pw, @NonNull String prefix) {
        pw.println(prefix + getVolumeString(mVolume, mVolumeMax, mVolumeHandling));
    }

    @Override
    public boolean equals(Object obj) {
        if (this == obj) {
            return true;
        }
        if (!(obj instanceof MediaRoute2Info)) {
            return false;
        }
        MediaRoute2Info other = (MediaRoute2Info) obj;

        // Note: mExtras is not included.
        return Objects.equals(mId, other.mId)
                && Objects.equals(mName, other.mName)
                && Objects.equals(mFeatures, other.mFeatures)
                && (mType == other.mType)
                && (mRoutingType == other.mRoutingType)
                && (mIsSystem == other.mIsSystem)
                && Objects.equals(mIconUri, other.mIconUri)
                && Objects.equals(mDescription, other.mDescription)
                && Objects.equals(mDeviceManufacturer, other.mDeviceManufacturer)
                && Objects.equals(mDeviceModel, other.mDeviceModel)
                && (mConnectionState == other.mConnectionState)
                && Objects.equals(mClientPackageName, other.mClientPackageName)
                && Objects.equals(mProviderPackageName, other.mProviderPackageName)
                && (mVolumeHandling == other.mVolumeHandling)
                && (mVolumeMax == other.mVolumeMax)
                && (mVolume == other.mVolume)
                && Objects.equals(mAddress, other.mAddress)
                && Objects.equals(mDeduplicationIds, other.mDeduplicationIds)
                && Objects.equals(mProviderId, other.mProviderId)
                && (mVisibility == other.mVisibility)
                && Objects.equals(mAllowedPackages, other.mAllowedPackages)
                && Objects.equals(mRequiredPermissions, other.mRequiredPermissions)
                && mSuitabilityStatus == other.mSuitabilityStatus
                && Objects.equals(mTemporaryVisibilityPackages, other.mTemporaryVisibilityPackages);
    }

    @Override
    public int hashCode() {
        // Note: mExtras is not included.
        return Objects.hash(
                mId,
                mName,
                mFeatures,
                mType,
                mRoutingType,
                mIsSystem,
                mIconUri,
                mDescription,
                mDeviceManufacturer,
                mDeviceModel,
                mConnectionState,
                mClientPackageName,
                mProviderPackageName,
                mVolumeHandling,
                mVolumeMax,
                mVolume,
                mAddress,
                mDeduplicationIds,
                mProviderId,
                mVisibility,
                mAllowedPackages,
                mRequiredPermissions,
                mSuitabilityStatus);
    }

    @Override
    public String toString() {
        // Note: mExtras is not printed here.
        return new StringBuilder()
                .append("MediaRoute2Info{ ")
                .append("id=")
                .append(getId())
                .append(", name=")
                .append(getName())
                .append(", type=")
                .append(getDeviceTypeString(getType()))
                .append(", routingType=")
                .append(getRoutingTypeString(getRoutingType()))
                .append(", isSystem=")
                .append(isSystemRoute())
                .append(", features=")
                .append(getFeatures())
                .append(", iconUri=")
                .append(getIconUri())
                .append(", description=")
                .append(getDescription())
                .append(", deviceManufacturer=")
                .append(getDeviceManufacturer())
                .append(", deviceModel=")
                .append(getDeviceModel())
                .append(", connectionState=")
                .append(getConnectionState())
                .append(", clientPackageName=")
                .append(getClientPackageName())
                .append(", ")
                .append(getVolumeString(mVolume, mVolumeMax, mVolumeHandling))
                .append(", address=")
                .append(getAddress())
                .append(", deduplicationIds=")
                .append(String.join(",", getDeduplicationIds()))
                .append(", providerId=")
                .append(getProviderId())
                .append(", visibility=")
                .append(mVisibility)
                .append(", allowedPackages=")
                .append(String.join(",", mAllowedPackages))
                .append(", mRequiredPermissions=")
                .append(
                        mRequiredPermissions.stream()
                                .map(set -> String.join(",", set))
                                .collect(Collectors.joining("),(", "(", ")")))
                .append(", suitabilityStatus=")
                .append(mSuitabilityStatus)
                .append(" }")
                .toString();
    }

    @Override
    public int describeContents() {
        return 0;
    }

    @Override
    public void writeToParcel(@NonNull Parcel dest, int flags) {
        dest.writeString(mId);
        TextUtils.writeToParcel(mName, dest, flags);
        dest.writeStringList(mFeatures);
        dest.writeInt(mType);
        dest.writeInt(mRoutingType);
        dest.writeBoolean(mIsSystem);
        dest.writeParcelable(mIconUri, flags);
        TextUtils.writeToParcel(mDescription, dest, flags);
        dest.writeString8(mDeviceManufacturer);
        dest.writeString8(mDeviceModel);
        dest.writeInt(mConnectionState);
        dest.writeString(mClientPackageName);
        dest.writeString(mProviderPackageName);
        dest.writeInt(mVolumeHandling);
        dest.writeInt(mVolumeMax);
        dest.writeInt(mVolume);
        dest.writeString(mAddress);
        dest.writeStringArray(mDeduplicationIds.toArray(new String[mDeduplicationIds.size()]));
        dest.writeBundle(mExtras);
        dest.writeString(mProviderId);
        dest.writeInt(mVisibility);
        dest.writeString8Array(mAllowedPackages.toArray(new String[0]));
        dest.writeInt(mRequiredPermissions.size());
        for (Set<String> permissionSet : mRequiredPermissions) {
            dest.writeString8Array(permissionSet.toArray(new String[0]));
        }
        dest.writeInt(mSuitabilityStatus);
    }

    /**
     * Returns a human readable string describing the given volume values.
     *
     * @param volume The current volume.
     * @param maxVolume The maximum volume.
     * @param volumeHandling The {@link PlaybackVolume}.
     */
    /* package */ static String getVolumeString(
            int volume, int maxVolume, @PlaybackVolume int volumeHandling) {
        String volumeHandlingName;
        switch (volumeHandling) {
            case PLAYBACK_VOLUME_FIXED:
                volumeHandlingName = "FIXED";
                break;
            case PLAYBACK_VOLUME_VARIABLE:
                volumeHandlingName = "VARIABLE";
                break;
            default:
                volumeHandlingName = "UNKNOWN";
                break;
        }
        return String.format(
                Locale.US,
                "volume(current=%d, max=%d, handling=%s(%d))",
                volume,
                maxVolume,
                volumeHandlingName,
                volumeHandling);
    }

    private static String getDeviceTypeString(@Type int deviceType) {
        switch (deviceType) {
            case TYPE_BUILTIN_SPEAKER:
                return "BUILTIN_SPEAKER";
            case TYPE_WIRED_HEADSET:
                return "WIRED_HEADSET";
            case TYPE_WIRED_HEADPHONES:
                return "WIRED_HEADPHONES";
            case TYPE_BLUETOOTH_A2DP:
                return "BLUETOOTH_A2DP";
            case TYPE_HDMI:
                return "HDMI";
            case TYPE_HDMI_ARC:
                return "HDMI_ARC";
            case TYPE_HDMI_EARC:
                return "HDMI_EARC";
            case TYPE_LINE_DIGITAL:
                return "LINE_DIGITAL";
            case TYPE_LINE_ANALOG:
                return "LINE_ANALOG";
            case TYPE_AUX_LINE:
                return "AUX_LINE";
            case TYPE_DOCK:
                return "DOCK";
            case TYPE_USB_DEVICE:
                return "USB_DEVICE";
            case TYPE_USB_ACCESSORY:
                return "USB_ACCESSORY";
            case TYPE_USB_HEADSET:
                return "USB_HEADSET";
            case TYPE_BLE_HEADSET:
                return "BLE_HEADSET";
            case TYPE_BLE_HEARING_AID:
                return "BLE_HEARING_AID";
            case TYPE_HEARING_AID:
                return "HEARING_AID";
            case TYPE_MULTICHANNEL_SPEAKER_GROUP:
                return "TYPE_MULTICHANNEL_SPEAKER_GROUP";
            case TYPE_REMOTE_TV:
                return "REMOTE_TV";
            case TYPE_REMOTE_SPEAKER:
                return "REMOTE_SPEAKER";
            case TYPE_REMOTE_AUDIO_VIDEO_RECEIVER:
                return "REMOTE_AUDIO_VIDEO_RECEIVER";
            case TYPE_REMOTE_TABLET:
                return "REMOTE_TABLET";
            case TYPE_REMOTE_TABLET_DOCKED:
                return "REMOTE_TABLET_DOCKED";
            case TYPE_REMOTE_COMPUTER:
                return "REMOTE_COMPUTER";
            case TYPE_REMOTE_GAME_CONSOLE:
                return "REMOTE_GAME_CONSOLE";
            case TYPE_REMOTE_CAR:
                return "REMOTE_CAR";
            case TYPE_REMOTE_SMARTWATCH:
                return "REMOTE_SMARTWATCH";
            case TYPE_REMOTE_SMARTPHONE:
                return "REMOTE_SMARTPHONE";
            case TYPE_GROUP:
                return "GROUP";
            case TYPE_UNKNOWN:
            default:
                return TextUtils.formatSimple("UNKNOWN(%d)", deviceType);
        }
    }

    /** Returns a human-readable representation of the given {@code routingTypes}. */
    @Hide
    public static String getRoutingTypesString(@NonNull Set<@RoutingType Integer> routingTypes) {
        List<String> typeStrings = new ArrayList<>();
        for (@RoutingType int type : routingTypes) {
            typeStrings.add(getRoutingTypeString(type));
        }
        return String.join("|", typeStrings);
    }

    /**
     * Whether the given routing type is a privileged type.
     */
    @Hide
    public static boolean isPrivilegedRoutingType(@RoutingType int routingType) {
        return switch (routingType) {
            case ROUTING_TYPE_AUDIO_PROJECTION,
                    ROUTING_TYPE_DISPLAY_MIRRORING,
                    ROUTING_TYPE_DISPLAY_MIRRORING_AND_AUDIO_PROJECTION,
                    ROUTING_TYPE_DISPLAY_EXTENSION,
                    ROUTING_TYPE_APP_PROJECTION ->
                    true;
            case ROUTING_TYPE_OTHER, ROUTING_TYPE_REMOTE -> false;
            default -> throw new IllegalArgumentException();
        };
    }

    /**
     * Returns the string representation of a specific {@code routingType}.
     */
    @Hide
    public static String getRoutingTypeString(@RoutingType int routingType) {
        return switch (routingType) {
            case ROUTING_TYPE_OTHER -> "OTHER";
            case ROUTING_TYPE_AUDIO_PROJECTION -> "AUDIO_PROJECTION";
            case ROUTING_TYPE_DISPLAY_MIRRORING -> "DISPLAY_MIRRORING";
            case ROUTING_TYPE_DISPLAY_MIRRORING_AND_AUDIO_PROJECTION ->
                    "DISPLAY_MIRRORING_AND_AUDIO_PROJECTION";
            case ROUTING_TYPE_DISPLAY_EXTENSION -> "DISPLAY_EXTENSION";
            case ROUTING_TYPE_APP_PROJECTION -> "APP_PROJECTION";
            case ROUTING_TYPE_REMOTE -> "REMOTE";
            default -> "UNKNOWN(" + routingType + ")";
        };
    }

    /**
     * Validates the given {@code routingType}.
     *
     * @throws IllegalArgumentException if the given routing type is invalid.
     */
    @Hide
    public static @RoutingType int validateRoutingType(@RoutingType int routingType) {
        switch (routingType) {
            case ROUTING_TYPE_OTHER:
            case ROUTING_TYPE_REMOTE:
            case ROUTING_TYPE_AUDIO_PROJECTION:
            case ROUTING_TYPE_DISPLAY_MIRRORING:
            case ROUTING_TYPE_DISPLAY_MIRRORING_AND_AUDIO_PROJECTION:
            case ROUTING_TYPE_DISPLAY_EXTENSION:
            case ROUTING_TYPE_APP_PROJECTION:
                break;
            default:
                throw new IllegalArgumentException("Invalid routing type: " + routingType);
        }
        return routingType;
    }

    /**
     * Validates that the provided routing types are valid.
     *
     * @param routingTypes The routing types to validate.
     * @param allowEmpty Whether an empty set of routing types is valid.
     * @return The original set of routing types, if they are valid.
     * @throws IllegalArgumentException If the provided {@code routingTypes} is null, empty and
     *     {@code allowEmpty} is false, or if one of the contained ints is not one of the supported
     *     {@code ROUTING_TYPE_*} constants.
     */
    @Hide
    public static Set<Integer> validateRoutingTypes(
            Set<@RoutingType Integer> routingTypes, boolean allowEmpty) {
        if (!allowEmpty && routingTypes.isEmpty()) {
            throw new IllegalArgumentException("Routing types cannot be empty");
        }
        for (int type : routingTypes) {
            validateRoutingType(type);
        }
        return routingTypes;
    }

    /**
     * Builder for {@link MediaRoute2Info media route info}.
     */
    public static final class Builder {
        private final String mId;
        private final CharSequence mName;
        private final List<String> mFeatures;

        @Type
        private int mType = TYPE_UNKNOWN;
        @RoutingType private int mRoutingType = ROUTING_TYPE_REMOTE;
        private boolean mIsSystem;
        private Uri mIconUri;
        private CharSequence mDescription;
        private String mDeviceManufacturer;
        private String mDeviceModel;
        @ConnectionState
        private int mConnectionState;
        private String mClientPackageName;
        private String mProviderPackageName;
        @PlaybackVolume private int mVolumeHandling = PLAYBACK_VOLUME_FIXED;
        private int mVolumeMax;
        private int mVolume;
        private String mAddress;
        private Set<String> mDeduplicationIds;
        private Bundle mExtras;
        private String mProviderId;
        @Visibility private int mVisibility;
        private Set<String> mAllowedPackages;
        private List<Set<String>> mRequiredPermissions;
        @SuitabilityStatus private int mSuitabilityStatus;
        // Intentionally non-parceled fields. For in-process use.
        private Set<String> mTemporaryVisibilityPackages;
        private boolean mRequiresTargetApplication = true;

        /**
         * Constructor for builder to create {@link MediaRoute2Info}.
         * <p>
         * In order to ensure ID uniqueness, the {@link MediaRoute2Info#getId() ID} of a route info
         * obtained from {@link MediaRouter2} can be different from what was set in
         * {@link MediaRoute2ProviderService}.
         * </p>
         * @param id The ID of the route. Must not be empty.
         * @param name The user-visible name of the route.
         */
        public Builder(@NonNull String id, @NonNull CharSequence name) {
            if (TextUtils.isEmpty(id)) {
                throw new IllegalArgumentException("id must not be empty");
            }
            if (TextUtils.isEmpty(name)) {
                throw new IllegalArgumentException("name must not be empty");
            }
            mId = id;
            mName = name;
            mFeatures = new ArrayList<>();
            mDeduplicationIds = Set.of();
            mAllowedPackages = Set.of();
            mSuitabilityStatus = SUITABILITY_STATUS_SUITABLE_FOR_DEFAULT_TRANSFER;
            mVisibility = VISIBILITY_PUBLIC;
            mRequiredPermissions = List.of();
            mTemporaryVisibilityPackages = Set.of();
        }

        /**
         * Constructor for builder to create {@link MediaRoute2Info} with existing
         * {@link MediaRoute2Info} instance.
         *
         * @param routeInfo the existing instance to copy data from.
         */
        public Builder(@NonNull MediaRoute2Info routeInfo) {
            this(routeInfo.mId, routeInfo);
        }

        /**
         * Constructor for builder to create {@link MediaRoute2Info} with existing
         * {@link MediaRoute2Info} instance and replace ID with the given {@code id}.
         *
         * @param id The ID of the new route. Must not be empty.
         * @param routeInfo the existing instance to copy data from.
         */
        @Hide
        public Builder(@NonNull String id, @NonNull MediaRoute2Info routeInfo) {
            if (TextUtils.isEmpty(id)) {
                throw new IllegalArgumentException("id must not be empty");
            }
            Objects.requireNonNull(routeInfo, "routeInfo must not be null");

            mId = id;
            mName = routeInfo.mName;
            mFeatures = new ArrayList<>(routeInfo.mFeatures);
            mType = routeInfo.mType;
            mRoutingType = routeInfo.mRoutingType;
            mIsSystem = routeInfo.mIsSystem;
            mIconUri = routeInfo.mIconUri;
            mDescription = routeInfo.mDescription;
            mDeviceManufacturer = routeInfo.mDeviceManufacturer;
            mDeviceModel = routeInfo.mDeviceModel;
            mConnectionState = routeInfo.mConnectionState;
            mClientPackageName = routeInfo.mClientPackageName;
            mProviderPackageName = routeInfo.mProviderPackageName;
            mVolumeHandling = routeInfo.mVolumeHandling;
            mVolumeMax = routeInfo.mVolumeMax;
            mVolume = routeInfo.mVolume;
            mAddress = routeInfo.mAddress;
            mDeduplicationIds = Set.copyOf(routeInfo.mDeduplicationIds);
            if (routeInfo.mExtras != null) {
                mExtras = new Bundle(routeInfo.mExtras);
            }
            mProviderId = routeInfo.mProviderId;
            mVisibility = routeInfo.mVisibility;
            mAllowedPackages = routeInfo.mAllowedPackages;
            mSuitabilityStatus = routeInfo.mSuitabilityStatus;
            mRequiredPermissions = routeInfo.mRequiredPermissions;
            mTemporaryVisibilityPackages = routeInfo.mTemporaryVisibilityPackages;
            mRequiresTargetApplication = routeInfo.mRequiresTargetApplication;
        }

        /**
         * Adds a feature for the route.
         * @param feature a feature that the route has. May be one of predefined features
         *                such as {@link #FEATURE_LIVE_AUDIO}, {@link #FEATURE_LIVE_VIDEO} or
         *                {@link #FEATURE_REMOTE_PLAYBACK} or a custom feature defined by
         *                a provider.
         *
         * @see #addFeatures(Collection)
         */
        @NonNull
        public Builder addFeature(@NonNull String feature) {
            if (TextUtils.isEmpty(feature)) {
                throw new IllegalArgumentException("feature must not be null or empty");
            }
            mFeatures.add(feature);
            return this;
        }

        /**
         * Adds features for the route. A route must support at least one route type.
         * @param features features that the route has. May include predefined features
         *                such as {@link #FEATURE_LIVE_AUDIO}, {@link #FEATURE_LIVE_VIDEO} or
         *                {@link #FEATURE_REMOTE_PLAYBACK} or custom features defined by
         *                a provider.
         *
         * @see #addFeature(String)
         */
        @NonNull
        public Builder addFeatures(@NonNull Collection<String> features) {
            Objects.requireNonNull(features, "features must not be null");
            for (String feature : features) {
                addFeature(feature);
            }
            return this;
        }

        /**
         * Clears the features of the route. A route must support at least one route type.
         */
        @NonNull
        public Builder clearFeatures() {
            mFeatures.clear();
            return this;
        }

        /**
         * Sets the route's type.
         *
         * @see MediaRoute2Info#getType()
         */
        @NonNull
        public Builder setType(@Type int type) {
            mType = type;
            return this;
        }

        /**
         * Sets the routing type of this route.
         *
         * <p>By default, the routing type is {@link #ROUTING_TYPE_REMOTE}.
         *
         * @see MediaRoute2Info#getRoutingType()
         * @throws IllegalArgumentException If the provided {@code routingType} is not one of the
         *     supported {@code ROUTING_TYPE_*} constants.
         */
        @NonNull
        @FlaggedApi(FLAG_ENABLE_MIRRORING_IN_MEDIA_ROUTER_2)
        public Builder setRoutingType(@RoutingType int routingType) {
            mRoutingType = validateRoutingType(routingType);
            return this;
        }

        /**
         * Sets whether the route is a system route or not.
         */
        @TestApi
        @SuppressWarnings("UnflaggedApi") // @TestApi without associated feature.
        @NonNull
        public Builder setSystemRoute(boolean isSystem) {
            mIsSystem = isSystem;
            return this;
        }

        /**
         * Sets whether this route requires a target application to be routed.
         *
         * <p>By default, this is {@code true}.
         */
        @Hide
        @NonNull
        public Builder setRequiresTargetApplication(boolean requiresTargetApplication) {
            mRequiresTargetApplication = requiresTargetApplication;
            return this;
        }

        /**
         * Sets the URI of the icon representing this route.
         * <p>
         * This icon will be used in picker UIs if available.
         * </p><p>
         * The URI must be one of the following formats:
         * <ul>
         * <li>content ({@link android.content.ContentResolver#SCHEME_CONTENT})</li>
         * <li>android.resource ({@link android.content.ContentResolver#SCHEME_ANDROID_RESOURCE})
         * </li>
         * <li>file ({@link android.content.ContentResolver#SCHEME_FILE})</li>
         * </ul>
         * </p>
         */
        @NonNull
        public Builder setIconUri(@Nullable Uri iconUri) {
            mIconUri = iconUri;
            return this;
        }

        /**
         * Sets the user-visible description of the route.
         */
        @NonNull
        public Builder setDescription(@Nullable CharSequence description) {
            mDescription = description;
            return this;
        }

        /**
         * Sets a string that identifies the manufacturer of the underlying device.
         *
         * <p>The provided string may be null if the manufacturer is not available, or if the
         * provider does not intend to share it.
         *
         * <p>See {@link #getDeviceManufacturer()}.
         */
        @FlaggedApi(Flags.FLAG_ENABLE_DEVICE_MANUFACTURER_AND_MODEL_INFO)
        @NonNull
        public Builder setDeviceManufacturer(@Nullable String deviceManufacturer) {
            mDeviceManufacturer = deviceManufacturer;
            return this;
        }

        /**
         * Sets a string that identifies the model of the underlying device.
         *
         * <p>The provided string may be null if the model is not available, or if the provider does
         * not intend to share it.
         *
         * <p>See {@link #getDeviceModel()}.
         */
        @FlaggedApi(Flags.FLAG_ENABLE_DEVICE_MANUFACTURER_AND_MODEL_INFO)
        @NonNull
        public Builder setDeviceModel(@Nullable String deviceModel) {
            mDeviceModel = deviceModel;
            return this;
        }

        /**
        * Sets the route's connection state.
        *
        * {@link #CONNECTION_STATE_DISCONNECTED},
        * {@link #CONNECTION_STATE_CONNECTING}, or
        * {@link #CONNECTION_STATE_CONNECTED}.
        */
        @NonNull
        public Builder setConnectionState(@ConnectionState int connectionState) {
            mConnectionState = connectionState;
            return this;
        }

        /**
         * Sets the package name of the app using the route.
         */
        @NonNull
        public Builder setClientPackageName(@Nullable String packageName) {
            mClientPackageName = packageName;
            return this;
        }

        /**
         * Sets the package name of the route.
         */
        @Hide
        // It is set by the MediaRouterService.
        @NonNull
        public Builder setProviderPackageName(@NonNull String providerPackageName) {
            mProviderPackageName = providerPackageName;
            return this;
        }

        /**
         * Sets the route's volume handling.
         */
        @NonNull
        public Builder setVolumeHandling(@PlaybackVolume int volumeHandling) {
            mVolumeHandling = volumeHandling;
            return this;
        }

        /**
         * Sets the route's maximum volume, or 0 if unknown.
         */
        @NonNull
        public Builder setVolumeMax(int volumeMax) {
            mVolumeMax = volumeMax;
            return this;
        }

        /**
         * Sets the route's current volume, or 0 if unknown.
         */
        @NonNull
        public Builder setVolume(int volume) {
            mVolume = volume;
            return this;
        }

        /**
         * Sets the hardware address of the route.
         */
        @Hide
        @NonNull
        public Builder setAddress(String address) {
            mAddress = address;
            return this;
        }

        /**
         * Sets the {@link MediaRoute2Info#getDeduplicationIds() deduplication IDs} of the route.
         */
        @NonNull
        public Builder setDeduplicationIds(@NonNull Set<String> id) {
            mDeduplicationIds = Set.copyOf(id);
            return this;
        }

        /**
         * Sets a bundle of extras for the route.
         * <p>
         * Note: The extras will not affect the result of {@link MediaRoute2Info#equals(Object)}.
         */
        @NonNull
        public Builder setExtras(@Nullable Bundle extras) {
            if (extras == null) {
                mExtras = null;
                return this;
            }
            mExtras = new Bundle(extras);
            return this;
        }

        /**
         * Sets the provider id of the route.
         */
        @Hide
        @NonNull
        public Builder setProviderId(@NonNull String providerId) {
            if (TextUtils.isEmpty(providerId)) {
                throw new IllegalArgumentException("providerId must not be null or empty");
            }
            mProviderId = providerId;
            return this;
        }

        /**
         * Sets the visibility of this route to public.
         *
         * <p>By default, unless you call {@link #setVisibilityRestricted}, the new route will be
         * public.
         *
         * <p>Public routes are visible to any application with a matching {@link
         * RouteDiscoveryPreference#getPreferredFeatures feature}.
         *
         * <p>Calls to this method override previous calls to {@link #setVisibilityPublic} and
         * {@link #setVisibilityRestricted}.
         */
        @NonNull
        public Builder setVisibilityPublic() {
            mVisibility = VISIBILITY_PUBLIC;
            mAllowedPackages = Set.of();
            mRequiredPermissions = List.of();
            return this;
        }

        /**
         * Sets the visibility of this route to restricted.
         *
         * <p>Routes with restricted visibility are only visible to its publisher application and
         * applications whose package name is included in the provided {@code allowedPackages} set
         * with a matching {@link RouteDiscoveryPreference#getPreferredFeatures feature}.
         *
         * <p>Calls to this method override previous calls to {@link #setVisibilityPublic} and
         * {@link #setVisibilityRestricted}.
         *
         * @see #setVisibilityPublic
         * @param allowedPackages set of package names which are allowed to see this route.
         */
        @NonNull
        public Builder setVisibilityRestricted(@NonNull Set<String> allowedPackages) {
            return setVisibilityRestricted(allowedPackages, /* alsoAllowPrivileged= */ false);
        }

        /**
         * Sets the visibility of this route to restricted.
         *
         * @param allowedPackages set of package names which are allowed to see this route.
         * @param alsoAllowPrivileged whether packages not explicitly listed in allowedPackages, but
         *              holding {@link MediaRouter2#getInstance(Context, String, Executor, Runnable)
         *              privileged routing permissions}, can also see this route.
         */
        @NonNull
        // No getter, as we don't want to leak information about other installed packages.
        @SuppressLint("MissingGetterMatchingBuilder")
        public Builder setVisibilityRestricted(@NonNull Set<String> allowedPackages,
                boolean alsoAllowPrivileged) {
            if (alsoAllowPrivileged) {
                mVisibility = VISIBILITY_RESTRICTED_TO_ALLOWLIST_AND_PRIVILEGED;
            } else {
                mVisibility = VISIBILITY_RESTRICTED_TO_ALLOWLIST;
            }
            mAllowedPackages = Set.copyOf(allowedPackages);
            return this;
        }

        /**
         * Limits the visibility of this route to holders of a set of permissions.
         *
         * <p>Calls to this method override any previous calls of
         * {@link #setRequiredPermissions(Set)} or {@link #setRequiredPermissions(List)}.
         *
         * @param requiredPermissions the list of all permissions which must be held in order to
         *                            see this route.
         */
        @NonNull
        public Builder setRequiredPermissions(@NonNull Set<String> requiredPermissions) {
            return setRequiredPermissions(List.of(requiredPermissions));
        }

        /**
         * Limits the visibility of this route to holders of one of a set of permissions.
         *
         * <p>Calls to this method override any previous calls of
         * {@link #setRequiredPermissions(Set)} or {@link #setRequiredPermissions(List)}.
         *
         * @param requiresOneOf a list of Sets of permissions. Holding all permissions in at least
         *                      one of the Sets is required for the route to be visible.
         */
        @NonNull
        public Builder setRequiredPermissions(@NonNull List<Set<String>> requiresOneOf) {
            mRequiredPermissions = List.copyOf(requiresOneOf);
            return this;
        }

        /**
         * Sets a list of package names that will be temporarily given access to this route, even
         * if those apps otherwise would not have access due to visibility or permissions.
         */
        @Hide
        public Builder setTemporaryAllowedPackages(@NonNull Set<String> packageNames) {
            mTemporaryVisibilityPackages = Set.copyOf(packageNames);
            return this;
        }

        /**
         * Sets route suitability status.
         *
         * <p>The default value is {@link
         * MediaRoute2Info#SUITABILITY_STATUS_SUITABLE_FOR_DEFAULT_TRANSFER}.
         *
         * <p> Apps are not supposed to set {@link
         * MediaRoute2Info#SUITABILITY_STATUS_NOT_SUITABLE_FOR_TRANSFER}. Publishing a non-system
         * route with such status throws {@link SecurityException}.
         */
        @NonNull
        @FlaggedApi(FLAG_ENABLE_BUILT_IN_SPEAKER_ROUTE_SUITABILITY_STATUSES)
        public Builder setSuitabilityStatus(@SuitabilityStatus int suitabilityStatus) {
            mSuitabilityStatus = suitabilityStatus;
            return this;
        }

        /**
         * Builds the {@link MediaRoute2Info media route info}.
         *
         * @throws IllegalArgumentException if no features are added.
         */
        @NonNull
        public MediaRoute2Info build() {
            if (mFeatures.isEmpty()) {
                throw new IllegalArgumentException("features must not be empty!");
            }
            return new MediaRoute2Info(this);
        }
    }
}
