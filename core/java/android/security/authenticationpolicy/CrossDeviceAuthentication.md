# Cross-Device Authentication Developer Guide

> [!NOTE] **Target Audience:** This document is intended for **system and
> framework developers** integrating with or extending the Android Cross-Device
> Authentication Framework. Application developers should refer to the public
> Javadoc for [AuthenticationPolicyManager](AuthenticationPolicyManager.java) as
> their primary reference.

The Cross-Device Authentication Framework allows privileged components to gate
access to select functionality by verifying the security state of a remote
device. It decouples form-factor specific security checks from the services
being guarded.

This framework is largely targeted at services that integrate with AI agent apps
which need to access data or resources on multiple devices. For example, a
common scenario is receiving a query on a peripheral device, like a watch, that
is executed on a user's primary device, like a phone, via an agent app installed
on both devices.

--------------------------------------------------------------------------------

## 1. Security Policy

The framework enforces a set of common security checks, as well as form-factor
specific rules on the originating device before a request is considered
authenticated. The framework securely transmits a "snapshot" of the system state
on the originating device to the receiving device so that the receiving device
is assured that the remote device was in a specific state at the time a request
was created. This is done to ensure that the user is aware of and actively
issuing these requests themselves on one of their connected devices.

This framework is meant to be a minimum baseline for cross-device use cases.
Services may implement their own additional policies on top of those performed
by this framework based on their unique needs.

### Common Checks

Regardless of the form-factor, the following conditions must be met for
`parseCrossDeviceAuthenticationRequest` to succeed:

*   **Device Association:** The originating device must be associated with the
    verifier device via `CompanionDeviceManager` (CDM).
*   **Token Validity:** The token (i.e., snapshot data) from the originating
    device must exist in the local cache on the receiving device (i.e., it has
    not expired or already been consumed).
*   **Timestamp Window:** The request timestamp must be within a short window of
    the verifier device's current time. Note that this relies on local clocks
    that can easily be changed.
*   **Foreground Status:** The calling application on the originating device
    must have been in the foreground when the request was initiated.
*   **Package & Signature Alignment:**
    *   The package name of the agent app on the verifier device must match the
        package name in the token (aliases can be configured).
    *   The signing certificates must match (alternatives can be configured).

**Note**: The service sends data between two devices using a CDM-managed secure
system-level transport. There are two important considerations to keep in mind:

1.  The API returns a UUID token associated with an internal token/payload
    containing the snapshot data. That UUID can, by design, be transmitted to
    the receiving app using any means (which may not use the same transport).
    Hence, ordering is not guaranteed, and the app or service that uses the
    token may need to retry if the UUID is transmitted before the system
    exchanges the internal data.
2.  A **Companion App** (or another system service) must manage the system-level
    transports on behalf of this service (i.e., by responding to the CDM
    `onActionRequested` API and calling `attachSystemDataTransport`).

### Form-Factor Specific Rules

The originating device's state is evaluated during
`parseCrossDeviceAuthenticationRequest` based on its form factor:

Originating Device Type | Required Conditions for Success                                                                                                                                                 | Error on Failure
:---------------------- | :------------------------------------------------------------------------------------------------------------------------------------------------------------------------------ | :---------------
**Watch**               | Must be **secure** (has PIN/Pattern/Password) AND **unlocked**.                                                                                                                 | `ERROR_UNAUTHORIZED` (Watch must be secure and unlocked)
**PC**                  | Must be **secure** AND **unlocked**.                                                                                                                                            | `ERROR_UNAUTHORIZED` (Desktop must be secure and unlocked)
**Automotive**          | Must be **secure** AND **unlocked** <br>**OR**<br>The local device (e.g., Phone) must have been **unlocked recently** (within 10 minutes) since the connection was established. | `ERROR_UNAUTHORIZED` (Automotive must be secure and unlocked, or phone must be unlocked recently)
**Other / Unsupported** | Always fails.                                                                                                                                                                   | `ERROR_UNAUTHORIZED` (Unsupported device type)

--------------------------------------------------------------------------------

## 2. Integration Flow

Integrating with the Cross-Device Authentication Framework involves a few roles:

1.  **Requestor/Agent App**: A normal app or service that requests
    authentication to use your service. This app should be installed on both the
    device where the request will originate and the device where it will use
    your service.
2.  **Companion**: An privileged companion app that manages the associations
    between connected devices using the CompanionDeviceManager. This should also
    exist on both devices since it has a role in managing the secure
    communication channels.
3.  **Your Service**: A privileged service that the requestor wants to access.
    This service integrates with this framework to ensure that access
    originating from a remote device is authorized and only needs to exist on
    the target device.

### Sequence Diagram

```mermaid
sequenceDiagram
    autonumber
    participant AgentR as Agent App (remote)
    participant APMR as APM (remote)
    participant AgentL as Agent App (local)
    participant ServiceL as Protected Service (local)
    participant APML as APM (local)
    participant Companion as Companion app (local)
    participant CDM as CompanionDeviceManager

    Note over AgentR, ServiceL: Devices are associated via CDM

    AgentR->>APMR: createCrossDeviceAuthenticationRequest(associationToken)

    Note over APMR: Generates UUID & serializes device state

    par App-to-App (App-defined Transport / QR Code)
        APMR-->>AgentR: Return token (UUID)
        AgentR->>AgentL: Transmit token (UUID)
    and System-to-System (CDM Transport Setup & Transfer)
        APMR->>CDM: Request Transport / Initiate Auth
        CDM->>Companion: onActionRequested(REQUEST_TRANSPORT, OP_ACTIVATE)
        Companion->>CDM: attachSystemDataTransport(...)
        Note over CDM: System transport established
        APMR->>APML: Send encrypted snapshot payload (UUID + State)
        Note over APML: Caches payload by UUID
    end

    AgentL->>ServiceL: Request access to protected service (token)
    ServiceL->>APML: parseCrossDeviceAuthenticationRequest(token, agentPackageName)
    Note over APML: Matches token (UUID) with cached payload,<br/>verifies signatures, lock states & timestamps
    APML-->>ServiceL: Return CrossDeviceAuthenticatedMessage (Success)

    Note over ServiceL: Perform app-specific authorization & return result to AgentL
```

### Integration Steps

#### A. Request Setup (e.g., your service running on a watch, car, etc.)

1.  **Establish Association:** Ensure the devices are associated using
    `CompanionDeviceManager`. Your app or service can do this however it likes,
    but it must inform the user of the implications when creating the
    association by calling CompanionDeviceManager#requestDeviceTrustPairing with
    a supported trust type (i.e. TRUST_TYPE_SCREEN_AUTOMATION).
2.  **Generate Tokens:** Apps that want to use your service should from a remote
    device should call the public API below, which will create a token that they
    can later pass to your service on the target device.

    ```kotlin
    // Called by an agent app
    authPolicyManager.createCrossDeviceAuthenticationRequest(
        associationToken,
        Runnable::run,
        object : OutcomeReceiver<ByteArray, CrossDeviceAuthenticationException> {
            override fun onResult(result: ByteArray) {
                // 'result' is an opaque token (`byte[]`) that can be used on the target device
                sendTokenToLocalDevice(result)
            }
            override fun onError(error: CrossDeviceAuthenticationException) {
                // Handle error
            }
        }
    )
    ```

3.  **Transmit Token:** The app that creates these requests can send the
    resulting `byte[]` to the other device using their preferred communication
    channel (e.g., Bluetooth, Wi-Fi, QR code). Alternatively, if your service
    exists on both the source and target devices you can create an API to wrap
    the token to encapsulate this into your own API.

#### B. Recipient / Verifier Role (e.g., your service running on a phone)

1.  **Receive Token:** Receive the `byte[]` token from the remote device.
2.  **Manage Transport (Companion App):** The **Companion App** on both devices
    must ensure the system-level transport is active. It does this by extending
    `CompanionDeviceService` and attaching a transport when requested:

    ```kotlin
    override fun onActionRequested(associationInfo: AssociationInfo, request: ActionRequest) {
        if (request.action == ActionRequest.REQUEST_TRANSPORT && request.operation == ActionRequest.OP_ACTIVATE) {
            // Establish socket connection and attach to CDM
            val socket = connectToRemoteDevice(associationInfo)
            companionDeviceManager.attachSystemDataTransport(
                associationInfo.id,
                socket.inputStream,
                socket.outputStream
            )
        }
    }
    ```

3.  **Verify Token:** Your local service calls
    `AuthenticationPolicyManager.parseCrossDeviceAuthenticationRequest` to
    validate the token against the security policy.

    ```kotlin
    authPolicyManager.parseCrossDeviceAuthenticationRequest(
        tokenBytes,
        agentPackageName,
        Runnable::run,
        object : OutcomeReceiver<CrossDeviceAuthenticatedMessage, CrossDeviceAuthenticationException> {
            override fun onResult(result: CrossDeviceAuthenticatedMessage) {
                // Token is valid.
                // 'result' contains verified states (e.g., result.isDeviceSecure, result.isDeviceLocked)
                // Use this information, along with any other relevant data, to implement additional checks before proceeding
                proceedWithAuthorizedAction(result)
            }
            override fun onError(error: CrossDeviceAuthenticationException) {
                // Verification failed (e.g., expired, signature mismatch, device locked)
                denyAccess(error)
            }
        }
    )
    ```

--------------------------------------------------------------------------------

## 3. Manifest Configuration

Apps can configure trust relationships using `<property>` tags in their
`AndroidManifest.xml` under the `<application>` element.

### Package Aliases (Originator)

If the agent application uses different package names on different form factors
(e.g., `com.example.watch` vs `com.example.phone`), define the aliases on the
agent app on the **originating** device:

```xml
<application>
    <property
        android:name="android.security.authenticationpolicy.CROSS_DEVICE_TRUSTED_PACKAGES"
        android:value="com.example.phone,com.example.car" />
</application>
```

### Trusted Certificates (Recipient)

To trust requests from originators signed with different certificates, define
the trusted SHA-256 fingerprints (up to 50) on the agent app on the **recipient**
device:

```xml
<application>
    <property
        android:name="android.security.authenticationpolicy.CROSS_DEVICE_TRUSTED_CERTIFICATES"
        android:value="A1:B2:C3:...:D4,E5:F6:..." />
</application>
```

--------------------------------------------------------------------------------

## 4. Reference Implementation & Demo Apps

For complete architecture overview, setup guides, and build instructions, see
the primary demo suite and README:

*   [**CrossDeviceAuthDemo README**](../../../../../../../development/apps/CrossDeviceAuthDemo/README.md)

### Sample Application Components

*   **Sending Agent App (Source):**
    [SendingAgentRepository.kt](../../../../../../../development/apps/CrossDeviceAuthDemo/SendingAgentAppDemo/src/com/android/development/apps/crossdevice/demo/agentsource/SendingAgentRepository.kt)
*   **Receiving Agent App (Target):**
    [ReceivingAgentRepository.kt](../../../../../../../development/apps/CrossDeviceAuthDemo/ReceivingAgentAppDemo/src/com/android/development/apps/crossdevice/demo/agenttarget/ReceivingAgentRepository.kt)
*   **Protected System Service:**
    [ProtectedService.kt](../../../../../../../development/apps/CrossDeviceAuthDemo/ProtectedServiceDemo/src/com/android/development/apps/crossdevice/demo/protectedservice/ProtectedService.kt)
*   **Companion Service & Transport Manager:**
    [SimpleCompanionService.kt](../../../../../../../development/apps/CrossDeviceAuthDemo/SimpleCompanionDemo/src/com/android/development/apps/crossdevice/demo/samplecompanion/SimpleCompanionService.kt)
    and
    [CompanionStatusService.kt](../../../../../../../development/apps/CrossDeviceAuthDemo/SimpleCompanionDemo/src/com/android/development/apps/crossdevice/demo/samplecompanion/CompanionStatusService.kt)
