# AudioService - Removable Audio Device Management

## Overview
This document describes how [`AudioService`](https://cs.android.com/android/platform/superproject/+/android-latest-release:frameworks/base/services/core/java/com/android/server/audio/AudioService.java;l=364) (and its helper classes [`AudioDeviceBroker`](https://cs.android.com/android/platform/superproject/+/android-latest-release:frameworks/base/services/core/java/com/android/server/audio/AudioDeviceBroker.java;l=125), [`AudioDeviceInventory`](https://cs.android.com/android/platform/superproject/+/android-latest-release:frameworks/base/services/core/java/com/android/server/audio/AudioDeviceInventory.java;l=103), and [`BtHelper`](https://cs.android.com/android/platform/superproject/+/android-latest-release:frameworks/base/services/core/java/com/android/server/audio/BtHelper.java;l=81)) manages connected audio devices (Bluetooth, USB, wired headsets, HDMI, etc.) in Android. It covers the data structures used for state maintenance, the connection/disconnection sequences, the locking scheme, and the interaction with the native [`AudioPolicyService`](https://cs.android.com/android/platform/superproject/+/android-latest-release:frameworks/av/services/audiopolicy/service/AudioPolicyService.h;l=105).

## Key Components and Data Structures

### AudioDeviceInventory
The central repository for all currently connected and available devices.

*   **[`mConnectedDevices`](https://cs.android.com/android/platform/superproject/+/android-latest-release:frameworks/base/services/core/java/com/android/server/audio/AudioDeviceInventory.java;l=508)**: A `LinkedHashMap<String, [`DeviceInfo`](https://cs.android.com/android/platform/superproject/+/android-latest-release:frameworks/base/services/core/java/com/android/server/audio/AudioDeviceInventory.java;l=685)>` maintaining the live list of devices.
    *   **Key**: Generated via `DeviceInfo.makeDeviceListKey(deviceType, address)`, typically `0x<type>:<address>`.
*   **[`mApmConnectedDevices`](https://cs.android.com/android/platform/superproject/+/android-latest-release:frameworks/base/services/core/java/com/android/server/audio/AudioDeviceInventory.java;l=620)**: An `ArrayList<String>` of keys successfully reported to the native [**Audio Policy Manager (APM)**](https://cs.android.com/android/platform/superproject/+/android-latest-release:frameworks/av/services/audiopolicy/managerdefault/AudioPolicyManager.h;l=108). Used for state restoration if `audioserver` restarts.
*   **[`mDeviceInventory`](https://cs.android.com/android/platform/superproject/+/android-latest-release:frameworks/base/services/core/java/com/android/server/audio/AudioDeviceInventory.java;l=130)**: A `LinkedHashMap<Pair<Integer, String>, [`AdiDeviceState`](https://cs.android.com/android/platform/superproject/+/android-latest-release:frameworks/base/services/core/java/com/android/server/audio/AdiDeviceState.java;l=44)>` storing persistent settings in [`Settings.Secure`](https://cs.android.com/android/platform/superproject/+/android-latest-release:frameworks/base/core/java/android/provider/Settings.java;l=7300).

#### Device State Details
Information stored for connected devices:

| Information | State Type | Source / Profile | Usage                                                         |
| :--- | :--- | :--- |:--------------------------------------------------------------|
| **MAC Address** | Live & Persistent | All Profiles | Primary key for identification ([`mDeviceAddress`](https://cs.android.com/android/platform/superproject/+/android-latest-release:frameworks/base/services/core/java/com/android/server/audio/AudioDeviceInventory.java;l=688)).            |
| **Identity Address**| Live | LE Audio / BLE | Maintains consistent identity for LE devices.                 |
| **Codec Format** | Live | A2DP / LE Audio | Negotiated format (SBC, AAC, LDAC, LC3).                      |
| **Group ID** | Live | LE Audio | Identifies coordinated sets for LE Audio (e.g., L/R earbuds). |
| **Audio Mode** | Live | Dual Mode Mgmt | Indicates if device is in Duplex or Output-only mode.         |
| **Device Category** | Persistent | BtHelper/Settings | Headphones, Speaker, Carkit, etc. Used by [`Spatializer`](https://cs.android.com/android/platform/superproject/+/android-latest-release:frameworks/base/media/java/android/media/Spatializer.java;l=55).        |
| **Spatial Audio** | Persistent | AdiDeviceState | Whether SA is enabled/compatible for the device.              |
| **Head Tracking** | Persistent | AdiDeviceState | Availability and enablement of head tracker sensors.          |
| **Volume Level** | Live | A2DP / LE / HA | Last known index for absolute volume control.                 |
| **Encapsulation** | Live | Bluetooth | Profile-specific parameters (e.g., SCO settings).             |

### AudioDeviceBroker
Acts as a coordinator and thread-switcher. It handles all asynchronous operations related to device state changes via an internal `Handler` ([`mBrokerHandler`](https://cs.android.com/android/platform/superproject/+/android-latest-release:frameworks/base/services/core/java/com/android/server/audio/AudioDeviceBroker.java;l=1787)).

### BtHelper
Handles all interactions with the Bluetooth stack.
*   **Profile Proxy Management**: Implements [`BluetoothProfile.ServiceListener`](https://cs.android.com/android/platform/superproject/+/android-latest-release:frameworks/base/core/java/android/bluetooth/BluetoothProfile.java;l=110) to track connection state of profile proxies (A2DP, LE Audio, etc.).
*   **Routing & Type Conversion**: Provides mapping between [`BluetoothProfile`](https://cs.android.com/android/platform/superproject/+/android-latest-release:frameworks/base/core/java/android/bluetooth/BluetoothProfile.java;l=101) IDs and [`AudioSystem`](https://cs.android.com/android/platform/superproject/+/android-latest-release:frameworks/base/media/java/android/media/AudioSystem.java;l=67) device types (e.g., [`getProfileFromType`](https://cs.android.com/android/platform/superproject/+/android-latest-release:frameworks/base/services/core/java/com/android/server/audio/BtHelper.java;l=1610), [`getTypeFromProfile`](https://cs.android.com/android/platform/superproject/+/android-latest-release:frameworks/base/services/core/java/com/android/server/audio/BtHelper.java;l=1627)).
*   **Codec Management**: Retrieves negotiated audio formats via [`getCodec`](https://cs.android.com/android/platform/superproject/+/android-latest-release:frameworks/base/services/core/java/com/android/server/audio/BtHelper.java;l=814) and [`getCodecWithFallback`](https://cs.android.com/android/platform/superproject/+/android-latest-release:frameworks/base/services/core/java/com/android/server/audio/BtHelper.java;l=904).

## State Management and Locking Scheme
A strict locking hierarchy is maintained to prevent deadlocks:
1.  **[`mSetModeLock`](https://cs.android.com/android/platform/superproject/+/android-latest-release:frameworks/base/services/core/java/com/android/server/audio/AudioDeviceBroker.java;l=185)** (Broker): Outermost lock for mode transitions.
2.  **[`mDeviceStateLock`](https://cs.android.com/android/platform/superproject/+/android-latest-release:frameworks/base/services/core/java/com/android/server/audio/AudioDeviceBroker.java;l=176)** (Broker): Protects helper classes and profile proxies.
3.  **[`mDevicesLock`](https://cs.android.com/android/platform/superproject/+/android-latest-release:frameworks/base/services/core/java/com/android/server/audio/AudioDeviceInventory.java;l=122)** (Inventory): Synchronizes the live connected device list.
4.  **[`mDeviceInventoryLock`](https://cs.android.com/android/platform/superproject/+/android-latest-release:frameworks/base/services/core/java/com/android/server/audio/AudioDeviceInventory.java;l=127)** (Inventory): Innermost lock for persistent settings.

Operations flow top-down, and inventory-to-broker callbacks are performed asynchronously to maintain this order.

## Bluetooth Device Connection and Disconnection
### Connection (Active Device Change)
1.  **External Trigger**: Bluetooth stack notifies `AudioService`.
2.  **AudioService**: [`handleBluetoothActiveDeviceChanged`](https://cs.android.com/android/platform/superproject/+/android-latest-release:frameworks/base/services/core/java/com/android/server/audio/AudioService.java;l=9706) is called.
3.  **AudioDeviceBroker**: Posts [`MSG_L_BT_ACTIVE_DEVICE_CHANGE_EXT`](https://cs.android.com/android/platform/superproject/+/android-latest-release:frameworks/base/services/core/java/com/android/server/audio/AudioDeviceBroker.java;l=2212).
4.  **AudioDeviceInventory**: Performs "Becoming Noisy" checks and calls [`mDeviceBroker.postBluetoothActiveDevice`](https://cs.android.com/android/platform/superproject/+/android-latest-release:frameworks/base/services/core/java/com/android/server/audio/AudioDeviceBroker.java;l=1506).
5.  **Broker Handler**: Receives [`MSG_L_SET_BT_ACTIVE_DEVICE`](https://cs.android.com/android/platform/superproject/+/android-latest-release:frameworks/base/services/core/java/com/android/server/audio/AudioDeviceBroker.java;l=2186), retrieves codec via `BtHelper`, and calls [`mDeviceInventory.onSetBtActiveDevice`](https://cs.android.com/android/platform/superproject/+/android-latest-release:frameworks/base/services/core/java/com/android/server/audio/AudioDeviceInventory.java;l=976).
6.  **Finalization**: `AudioDeviceInventory` calls [`AudioSystem.setDeviceConnectionState`](https://cs.android.com/android/platform/superproject/+/android-latest-release:frameworks/base/media/java/android/media/AudioSystem.java;l=1981)([**`AVAILABLE`**](https://cs.android.com/android/platform/superproject/+/android-latest-release:frameworks/base/media/java/android/media/AudioSystem.java;l=1618)) and updates `mConnectedDevices`.

### Disconnection
*   **Immediate (`UnavailableNow`)**: Native [`AudioPolicyManager`](https://cs.android.com/android/platform/superproject/+/android-latest-release:frameworks/av/services/audiopolicy/managerdefault/AudioPolicyManager.h;l=108) is notified immediately.
*   **Delayed (`UnavailableLater`)**: Used for A2DP/LE Audio profile disconnection. Becoming noisy intent is broadcast, the actual device disconnection from APM is delayed.

### Media Muting During Transitions
`AudioDeviceBroker` automatically mutes media during device switches to prevent audio bursts on speakers and avoid audible artifacts during codec changes.
*   **Trigger**: Posting any message in [`MESSAGES_MUTE_MUSIC`](https://cs.android.com/android/platform/superproject/+/android-latest-release:frameworks/base/services/core/java/com/android/server/audio/AudioDeviceBroker.java;l=2360) (e.g., `SET_BT_ACTIVE_DEVICE`) list.
*   **Unmute**: Triggered by a delayed [`MSG_CHECK_MUTE_MUSIC`](https://cs.android.com/android/platform/superproject/+/android-latest-release:frameworks/base/services/core/java/com/android/server/audio/AudioDeviceBroker.java;l=2204) which only restores audio once the message queue is clear of transition events.

## Wired Device Connection and Disconnection
Triggered by [`WiredAccessoryManager`](https://cs.android.com/android/platform/superproject/+/android-latest-release:frameworks/base/services/core/java/com/android/server/WiredAccessoryManager.java;l=60) calling [`AudioManager.setWiredDeviceConnectionState`](https://cs.android.com/android/platform/superproject/+/android-latest-release:frameworks/base/media/java/android/media/AudioManager.java;l=7276). Follows a simplified sequence through [`MSG_L_SET_WIRED_DEVICE_CONNECTION_STATE`](https://cs.android.com/android/platform/superproject/+/android-latest-release:frameworks/base/services/core/java/com/android/server/audio/AudioDeviceBroker.java;l=2181) to `AudioSystem.setDeviceConnectionState`.

## Reconciliation of Persistent Bluetooth State
`AudioService` ensures that user settings (like audio category and spatial audio enablement) are maintained across subsequent connections and synchronized between devices in a coordinated set (e.g., Left and Right earbuds).

### Identity Address
Bluetooth devices, especially those using LE Audio, may use **Resolvable Private Addresses (RPA)** for privacy, which change over time.
*   **The Problem**: If settings were keyed solely by the transient MAC address, they would be lost whenever the device rotates its address.
*   **The Solution**: `DeviceInfo` stores both the current `mDeviceAddress` and a stable [`mDeviceIdentityAddress`](https://cs.android.com/android/platform/superproject/+/android-latest-release:frameworks/base/services/core/java/com/android/server/audio/AudioDeviceInventory.java;l=689). When a device connects, the Bluetooth stack provides the identity address if available.
*   **Lookup Preference**: When searching for a connected device via [`getConnectedDeviceForAddress`](https://cs.android.com/android/platform/superproject/+/android-latest-release:frameworks/base/services/core/java/com/android/server/audio/AudioDeviceInventory.java;l=2858), `AudioDeviceInventory` uses a hierarchy:
    1.  Current MAC address (`mDeviceAddress`).
    2.  Identity address ([`mDeviceIdentityAddress`](https://cs.android.com/android/platform/superproject/+/android-latest-release:frameworks/base/services/core/java/com/android/server/audio/AudioDeviceInventory.java;l=689)).
    3.  Peer address ([`mPeerDeviceAddress`](https://cs.android.com/android/platform/superproject/+/android-latest-release:frameworks/base/services/core/java/com/android/server/audio/AudioDeviceInventory.java;l=692)).

### Peer Address
For devices that work in pairs (like earbuds), settings applied to one must typically apply to both.
*   **State Propagation**: [`AudioDeviceInventory.synchronizeBleDeviceInInventory`](https://cs.android.com/android/platform/superproject/+/android-latest-release:frameworks/base/services/core/java/com/android/server/audio/AudioDeviceInventory.java;l=342) is responsible for this. When a device state is updated (e.g., user enables Spatial Audio for the Left bud), the system identifies its peer via `mPeerDeviceAddress` or [`mPeerIdentityDeviceAddress`](https://cs.android.com/android/platform/superproject/+/android-latest-release:frameworks/base/services/core/java/com/android/server/audio/AudioDeviceInventory.java;l=693) and applies the same settings to the peer's `AdiDeviceState`.
*   **Inventory Reconciliation**: In [`addAudioDeviceInInventoryIfNeeded`](https://cs.android.com/android/platform/superproject/+/android-latest-release:frameworks/base/services/core/java/com/android/server/audio/AudioDeviceInventory.java;l=170), if a device is being added but no entry exists for its current address, the system checks if an entry exists for its `peerAddress` to initialize the new device's state.

### Profile Reconciliation (A2DP vs. LE Audio)
Headsets supporting both Classic (A2DP) and LE Audio profiles are treated as a single logical entity for settings. [`synchronizeDeviceProfilesInInventory`](https://cs.android.com/android/platform/superproject/+/android-latest-release:frameworks/base/services/core/java/com/android/server/audio/AudioDeviceInventory.java;l=417) ensures that if a user categorizes a device while connected via A2DP, that category is automatically applied when the device later connects via LE Audio (and vice versa).

## Bluetooth Stream Suspension Logic
`AudioDeviceBroker` manages the suspension of high-bandwidth streams (A2DP and LE Audio) when certain conditions are met, such as an active SCO link for a phone call, to take into account the technical limitations of Bluetooth software and hardware stacks.

*   **Rationale**: Bluetooth controllers have limited bandwidth. Simultaneously streaming high-quality music (A2DP) and active SCO can lead to audio stuttering or dropouts.
*   **Sources**: SCO link activation (`mBluetoothScoOn`), external API requests (`mBluetooth...SuspendedExt`), or internal system logic (`mBluetooth...SuspendedInt`).
*   **Mechanism**: [`updateAudioHalBluetoothState()`](https://cs.android.com/android/platform/superproject/+/android-latest-release:frameworks/base/services/core/java/com/android/server/audio/AudioDeviceBroker.java;l=1047) aggregates the desired state and communicates with the **Audio HAL** via native parameters:
    *   `AudioSystem.setParameters("A2dpSuspended=true/false")`
    *   `AudioSystem.setParameters("LeAudioSuspended=true/false")`
    *   `AudioSystem.setParameters("BT_SCO=on/off")`

## Bluetooth Dual Mode Management
Manages devices with concurrent profiles (e.g., A2DP + LE Audio).
*   **Preferred Modes**: System identifies preferred profiles for `OUTPUT_ONLY` (Media) and `DUPLEX` (Calls) via [`BtHelper.getPreferredAudioProfiles`](https://cs.android.com/android/platform/superproject/+/android-latest-release:frameworks/base/services/core/java/com/android/server/audio/BtHelper.java;l=1672).
*   **Prioritization**: LE Audio > SCO (HFP) > A2DP.
*   **Enforcement**: Conflicting lower-priority profiles are disabled by use of [`AudioSystem.setDevicesRoleForStrategy`](https://cs.android.com/android/platform/superproject/+/android-latest-release:frameworks/base/media/java/android/media/AudioSystem.java;l=2535), [`DEVICE_ROLE_DISABLED`](https://cs.android.com/android/platform/superproject/+/android-latest-release:frameworks/base/media/java/android/media/AudioSystem.java;l=1940) in the native APM.

## Device Role and Strategy Management
The `AudioDeviceInventory` reconciles app requests received via `AudioManager` APIs with internal system logic by use of internal cache for requested roles and devices (preferred, disabled...) for playback strategies or capture presets.
*   **Role Collections**: Tracks [`mPreferredDevices`](https://cs.android.com/android/platform/superproject/+/android-latest-release:frameworks/base/services/core/java/com/android/server/audio/AudioDeviceInventory.java;l=624), [`mNonDefaultDevices`](https://cs.android.com/android/platform/superproject/+/android-latest-release:frameworks/base/services/core/java/com/android/server/audio/AudioDeviceInventory.java;l=629), and [`mPreferredDevicesForCapturePreset`](https://cs.android.com/android/platform/superproject/+/android-latest-release:frameworks/base/services/core/java/com/android/server/audio/AudioDeviceInventory.java;l=634).
*   **Applied Caches**: [`mAppliedStrategyRoles`](https://cs.android.com/android/platform/superproject/+/android-latest-release:frameworks/base/services/core/java/com/android/server/audio/AudioDeviceInventory.java;l=1738) (External API) and [`mAppliedStrategyRolesInt`](https://cs.android.com/android/platform/superproject/+/android-latest-release:frameworks/base/services/core/java/com/android/server/audio/AudioDeviceInventory.java;l=1740) (Internal System) ensure app preferences don't overwrite system mandates.
*   **Cache Shielding**: Public getters return the contents of the *external* cache so apps see a consistent state, even if the system has temporarily overridden routing.

