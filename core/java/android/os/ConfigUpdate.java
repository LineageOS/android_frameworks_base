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

package android.os;

import android.annotation.FlaggedApi;
import android.annotation.SdkConstant;
import android.annotation.SdkConstant.SdkConstantType;
import android.annotation.SystemApi;

/**
 * Intents used to provide unbundled updates of system data.
 * All require the UPDATE_CONFIG permission.
 *
 * @see com.android.server.updates
 */
@android.ravenwood.annotation.RavenwoodKeepWholeClass
@SystemApi
public final class ConfigUpdate {

    /**
     * Update system wide certificate pins for TLS connections.
     */
    @SystemApi
    public static final String ACTION_UPDATE_PINS = "android.intent.action.UPDATE_PINS";

    /**
     * Update system wide Intent firewall.
     */
    @SystemApi
    public static final String ACTION_UPDATE_INTENT_FIREWALL
            = "android.intent.action.UPDATE_INTENT_FIREWALL";

    /**
     * Update list of permium SMS short codes.
     */
    @SystemApi
    public static final String ACTION_UPDATE_SMS_SHORT_CODES
            = "android.intent.action.UPDATE_SMS_SHORT_CODES";

    /**
     * Update list of carrier provisioning URLs.
     */
    @SystemApi
    public static final String ACTION_UPDATE_CARRIER_PROVISIONING_URLS
            = "android.intent.action.UPDATE_CARRIER_PROVISIONING_URLS";

    /**
     * Update set of trusted logs used for Certificate Transparency support for TLS connections.
     */
    @SystemApi
    public static final String ACTION_UPDATE_CT_LOGS
            = "android.intent.action.UPDATE_CT_LOGS";

    /**
     * Update language detection model file.
     */
    @SystemApi
    public static final String ACTION_UPDATE_LANG_ID = "android.intent.action.UPDATE_LANG_ID";

    /**
     * Update smart selection model file.
     */
    @SystemApi
    public static final String ACTION_UPDATE_SMART_SELECTION
            = "android.intent.action.UPDATE_SMART_SELECTION";

    /**
     * Update conversation actions model file.
     */
    @SystemApi
    public static final String ACTION_UPDATE_CONVERSATION_ACTIONS
            = "android.intent.action.UPDATE_CONVERSATION_ACTIONS";

    /**
     * Update network watchlist config file.
     */
    @SystemApi
    public static final String ACTION_UPDATE_NETWORK_WATCHLIST
            = "android.intent.action.UPDATE_NETWORK_WATCHLIST";

    /**
     * Broadcast intent action indicating that the updated carrier id config is available.
     * <p>Extra: {@link #EXTRA_VERSION} the numeric version of the new data. Devices should only
     * install if the update version is newer than the current one.
     * <p>Extra: {@link #EXTRA_REQUIRED_HASH} the hash of the current update data.
     * <p>Input: {@link android.content.Intent#getData} is URI of downloaded carrier id file.
     * Devices should pick up the downloaded file and persist to the database
     * {@link com.android.providers.telephony.CarrierIdProvider}.
     */
    @SystemApi
    public static final String ACTION_UPDATE_CARRIER_ID_DB
            = "android.os.action.UPDATE_CARRIER_ID_DB";

    /**
     * Broadcast intent action indicating that the updated carrier privileges config is available.
     * <p>Extra: {@link #EXTRA_VERSION} the numeric version of the new data. Devices should only
     * install if the update version is newer than the current one.
     * <p>Extra: {@link #EXTRA_REQUIRED_HASH} the hash of the current update data.
     * <p>Input: {@link android.content.Intent#getData} is URI of downloaded carrier privileges
     * file. Devices should pick up the downloaded file and persist to the database
     * {@link com.android.providers.telephony.CarrierPrivilegesProvider}.
     */
    @SystemApi
    @SdkConstant(SdkConstantType.BROADCAST_INTENT_ACTION)
    @FlaggedApi(com.android.internal.telephony.flags.Flags.FLAG_CARRIER_PRIVILEGE_SEGMENTATION)
    public static final String ACTION_UPDATE_CARRIER_PRIVILEGES_DB
            = "android.os.action.UPDATE_CARRIER_PRIVILEGES_DB";

    /**
    * Update the emergency number database into the devices.
    * <p>Extra: {@link #EXTRA_VERSION} the numeric version of the database.
    * <p>Extra: {@link #EXTRA_REQUIRED_HASH} hash of the database, which is encoded by base-16
     * SHA512.
    * <p>Input: {@link android.content.Intent#getData} the URI to download emergency number
    * database.
    */
    @SystemApi
    @SdkConstant(SdkConstantType.BROADCAST_INTENT_ACTION)
    public static final String ACTION_UPDATE_EMERGENCY_NUMBER_DB =
            "android.os.action.UPDATE_EMERGENCY_NUMBER_DB";

    /**
     * Update the carrier factory-preset SIM PIN database. This database is used during enrollment
     * into automatic SIM PIN management to simplify the enrollment flow for the user in case the
     * PIN preset by the carrier for the SIM card is known.
     *
     * The structure of the XML database can be seen in
     * {@code frameworks/base/core/res/res/xml/carrier_pins.xml}. Each {@code <carrier>} element
     * has a {@code <canonical_id>} node with the carrier's canonical ID and a
     * {@code <default_sim_pin>} node with the carrier-preset SIM PIN. For example:
     * <pre>
     * {@code
     * <carrier>
     *     <canonical_id>310260</canonical_id>
     *     <default_sim_pin>1234</default_sim_pin>
     * </carrier>
     * }
     * </pre>
     *
     *
     * <p>Extra: {@link #EXTRA_VERSION} the numeric version of the database.
     * <p>Extra: {@link #EXTRA_REQUIRED_HASH} hash of the database, which is encoded by base-16
     * SHA512
     * <p>Input: {@link android.content.Intent#getData} the data to install, in the format mentioned
     * above. If the data is not a valid XML file, or if the XML file does not contain a valid
     * carrier preset SIM PIN database, the database file bundled with the platform will be used.
     */
    @SystemApi
    @SdkConstant(SdkConstantType.BROADCAST_INTENT_ACTION)
    @FlaggedApi(android.security.Flags.FLAG_SIM_PIN_AUTO_MANAGEMENT_ADDITIONS)
    public static final String ACTION_UPDATE_CARRIER_PRESET_SIM_PIN_DB =
            "android.os.action.UPDATE_CARRIER_PRESET_SIM_PIN_DB";

    /**
     * Broadcast intent action indicating that the updated config data is available.
     * This broadcast intent action is to be sent by the config updater app, and will be received
     * and handled by the platform.
     * <p>Extra: {@link #EXTRA_VERSION} the numeric version of the database.
     * <p>Extra: {@link #EXTRA_REQUIRED_HASH} hash of the database, which is encoded by base-16
     * SHA512
     * <p>Extra: {@link #EXTRA_DOMAIN} the string identifying the affected module
     * <p>Input: {@link android.content.Intent#getData} the URI to download config data file
     */
    @SystemApi
    @SdkConstant(SdkConstantType.BROADCAST_INTENT_ACTION)
    public static final String ACTION_UPDATE_CONFIG = "android.os.action.UPDATE_CONFIG";

    /**
     * An integer to indicate the numeric version of the new data. Devices should only install
     * if the update version is newer than the current one.
     */
    @SystemApi
    public static final String EXTRA_VERSION = "android.os.extra.VERSION";

    /**
     * Hash of the database, which is encoded by base-16 SHA512.
     */
    @SystemApi
    public static final String EXTRA_REQUIRED_HASH = "android.os.extra.REQUIRED_HASH";

    /**
     * String identifying the affected module.
     * Devices apply the updated config data to the module specified in the string.
     */
    @SystemApi
    public static final String EXTRA_DOMAIN  = "android.os.extra.DOMAIN";

    private ConfigUpdate() {
    }
}
