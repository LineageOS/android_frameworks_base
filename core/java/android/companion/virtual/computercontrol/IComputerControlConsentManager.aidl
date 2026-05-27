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

package android.companion.virtual.computercontrol;

/**
 * Interface for managing computer control automation consent.
 *
 * @hide
 */
interface IComputerControlConsentManager {
    /**
     * Sets the consent state for the agent application to automate the target application.
     */
    @EnforcePermission("MANAGE_COMPUTER_CONTROL_CONSENT")
    void setUserConsent(int agentUid, String agentPackageName, String targetPackageName, int consentState);

    /**
     * Returns the current consent state for the agent to automate the target application.
     * Returns 0 (DEFAULT) if no explicit consent has been set for this target package.
     */
    int getUserConsent(int agentUid, String agentPackageName, String targetPackageName);

    /**
     * Resets all user consents for the given agent to the default state.
     */
    @EnforcePermission("MANAGE_COMPUTER_CONTROL_CONSENT")
    void clearAllUserConsents(int agentUid, String agentPackageName);

    /**
     * Returns a map of target packages to their current consent states for the given agent.
     * The map only contains target applications for which the user has explicitly provided a consent.
     */
    @EnforcePermission("MANAGE_COMPUTER_CONTROL_CONSENT")
    Map getUserConsents(int agentUid, String agentPackageName);
}
