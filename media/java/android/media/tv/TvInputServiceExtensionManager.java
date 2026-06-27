/*
 * Copyright (C) 2024 The Android Open Source Project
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

package android.media.tv;

import android.annotation.Hide;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.annotation.StringDef;
import android.os.IBinder;
import android.os.RemoteException;
import android.util.Log;

import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;


/**
 * This class provides a list of available standardized TvInputService extension interface names
 * and checks if IBinder objects created by SoC/OEMs implement these interfaces.
 */
@Hide
public final class TvInputServiceExtensionManager {
    private static final String TAG = "TvInputServiceExtensionManager";
    private static final String SCAN_PACKAGE = "android.media.tv.extension.scan.";
    private static final String OAD_PACKAGE = "android.media.tv.extension.oad.";
    private static final String CAM_PACKAGE = "android.media.tv.extension.cam.";
    private static final String RATING_PACKAGE = "android.media.tv.extension.rating.";
    private static final String TIME_PACKAGE = "android.media.tv.extension.time.";
    private static final String TELETEXT_PACKAGE = "android.media.tv.extension.teletext.";
    private static final String CLIENT_TOKEN_PACKAGE = "android.media.tv.extension.clienttoken.";
    private static final String SIGNAL_PACKAGE = "android.media.tv.extension.signal.";
    private static final String SERVICE_DATABASE_PACKAGE = "android.media.tv.extension.servicedb.";
    private static final String PVR_PACKAGE = "android.media.tv.extension.pvr.";
    private static final String EVENT_PACKAGE = "android.media.tv.extension.event.";

    @StringDef({
            ISCAN_INTERFACE,
            ISCAN_SESSION,
            ISCAN_LISTENER,
            ISCAN_GLOBAL_LISTENER,
            IHDPLUS_INFO,
            IOPERATOR_DETECTION,
            IOPERATOR_DETECTION_LISTENER,
            IREGION_CHANNEL_LIST,
            IREGION_CHANNEL_LIST_LISTENER,
            ITARGET_REGION,
            ITARGET_REGION_LISTENER,
            ILCN_CONFLICT,
            ILCN_CONFLICT_LISTENER,
            ILCNV2_CHANNEL_LIST,
            ILCNV2_CHANNEL_LIST_LISTENER,
            IFAVORITE_NETWORK,
            IFAVORITE_NETWORK_LISTENER,
            ITKGS_INFO,
            ITKGS_INFO_LISTENER,
            ISCAN_SAT_SEARCH,
            IOAD_UPDATE_INTERFACE,
            IOAD_LISTENER,
            ICAM_APP_INFO_SERVICE,
            ICAM_APP_INFO_LISTENER,
            ICAM_MONITORING_SERVICE,
            ICAM_INFO_LISTENER,
            ICI_OPERATOR_INTERFACE,
            ICI_OPERATOR_LISTENER,
            ICAM_PROFILE_INTERFACE,
            ICAM_PROFILE_LISTENER,
            ICONTENT_CONTROL_SERVICE,
            ICAM_DRM_INFO_LISTENER,
            ICAM_PIN_SERVICE,
            ICAM_PIN_CAPABILITY_LISTENER,
            ICAM_PIN_STATUS_LISTENER,
            ICAM_HOST_CONTROL_SERVICE,
            ICAM_HOST_CONTROL_ASK_RELEASE_REPLY_CALLBACK,
            ICAM_HOST_CONTROL_INFO_LISTENER,
            ICAM_HOST_CONTROL_TUNE_QUIETLY_FLAG,
            ICAM_HOST_CONTROL_TUNE_QUIETLY_FLAG_LISTENER,
            IMMI_INTERFACE,
            IMMI_SESSION,
            IMMI_STATUS_CALLBACK,
            IENTER_MENU_ERROR_CALLBACK,
            IRATING_INTERFACE,
            IRATING_UPDATE_LISTENER,
            IPMT_RATING_INTERFACE,
            IPMT_RATING_LISTENER,
            IVBI_RATING_INTERFACE,
            IVBI_RATING_LISTENER,
            IPROGRAM_RATING_INFO,
            IPROGRAM_RATING_INFO_LISTENER,
            IBROADCAST_TIME,
            IBROADCAST_TIME_LISTENER,
            IDATA_SERVICE_SIGNAL_INFO,
            IDATA_SERVICE_SIGNAL_INFO_LISTENER,
            ITELETEXT_PAGE_SUB_CODE,
            ICLIENT_TOKEN,
            IHDMI_SIGNAL_INTERFACE,
            IHDMI_SIGNAL_INFO_LISTENER,
            IAUDIO_SIGNAL_INFO,
            IANALOG_AUDIO_INFO,
            IAUDIO_SIGNAL_INFO_LISTENER,
            IVIDEO_SIGNAL_INFO,
            IVIDEO_SIGNAL_INFO_LISTENER,
            ISERVICE_LIST_EDIT,
            ISERVICE_LIST_EDIT_LISTENER,
            ISERVICE_LIST,
            ISERVICE_LIST_TRANSFER_INTERFACE,
            ISERVICE_LIST_EXPORT_SESSION,
            ISERVICE_LIST_EXPORT_LISTENER,
            ISERVICE_LIST_IMPORT_SESSION,
            ISERVICE_LIST_IMPORT_LISTENER,
            ISERVICE_LIST_SET_CHANNEL_LIST_SESSION,
            ISERVICE_LIST_SET_CHANNEL_LIST_LISTENER,
            ICHANNEL_LIST_TRANSFER,
            IRECORDED_CONTENTS,
            IDELETE_RECORDED_CONTENTS_CALLBACK,
            IGET_INFO_RECORDED_CONTENTS_CALLBACK,
            IPVR_SESSION_MANAGER,
            IEVENT_MONITOR,
            IEVENT_MONITOR_LISTENER,
            IEVENT_DOWNLOAD,
            IEVENT_DOWNLOAD_LISTENER,
            IEVENT_DOWNLOAD_SESSION,
            ITUNER_FRONTEND_SIGNAL_INFO_INTERFACE,
            ITUNER_FRONTEND_SIGNAL_INFO_LISTENER
    })
    @Retention(RetentionPolicy.SOURCE)
    public @interface StandardizedExtensionName {}
    /**
     * Interface responsible for creating scan session and obtaining related parameters.
     */
    public static final String ISCAN_INTERFACE = SCAN_PACKAGE + "IScanInterface";
    /**
     * Interface that handles scan session and get/store related information.
     */
    public static final String ISCAN_SESSION = SCAN_PACKAGE + "IScanSession";
    /**
     * Interface that notifies changes related to a scan session.
     */
    public static final String ISCAN_LISTENER = SCAN_PACKAGE + "IScanListener";
    /**
     * Interface for scan global listener.
     */
    public static final String ISCAN_GLOBAL_LISTENER = SCAN_PACKAGE + "IScanGlobalListener";
    /**
     * Interface for setting HDPlus information.
     */
    public static final String IHDPLUS_INFO = SCAN_PACKAGE + "IHDPlusInfo";
    /**
     * Interface for handling operator detection for scanning.
     */
    public static final String IOPERATOR_DETECTION = SCAN_PACKAGE + "IOperatorDetection";
    /**
     * Interface for notifying changes related to operator detection searches.
     */
    public static final String IOPERATOR_DETECTION_LISTENER = SCAN_PACKAGE
            + "IOperatorDetectionListener";
    /**
     * Interface for handling region channel list for scanning.
     */
    public static final String IREGION_CHANNEL_LIST = SCAN_PACKAGE + "IRegionChannelList";
    /**
     * Interface for notifying changes related to changes in region channel list search.
     */
    public static final String IREGION_CHANNEL_LIST_LISTENER = SCAN_PACKAGE
            + "IRegionChannelListListener";
    /**
     * Interface for handling target region information.
     */
    public static final String ITARGET_REGION = SCAN_PACKAGE + "ITargetRegion";
    /**
     * Interface for detecting changes related to target regions.
     */
    public static final String ITARGET_REGION_LISTENER = SCAN_PACKAGE + "ITargetRegionListener";
    /**
     * Interface for handling logical channel number conflict groups.
     */
    public static final String ILCN_CONFLICT = SCAN_PACKAGE + "ILcnConflict";
    /**
     * Interface for notifying changes in handling logical channel number conflicts.
     */
    public static final String ILCN_CONFLICT_LISTENER = SCAN_PACKAGE + "ILcnConflictListener";
    /**
     * Interface for handling the updated standard for assigning logical channel numbers.
     */
    public static final String ILCNV2_CHANNEL_LIST = SCAN_PACKAGE + "ILcnV2ChannelList";
    /**
     * Interface for notifying changes in assigning logical channel numbers with updated standard.
     */
    public static final String ILCNV2_CHANNEL_LIST_LISTENER = SCAN_PACKAGE
            + "ILcnV2ChannelListListener";
    /**
     * Interface for handling favorite network related information.
     */
    public static final String IFAVORITE_NETWORK = SCAN_PACKAGE + "IFavoriteNetwork";
    /**
     * Interface for notifying changes favorite network during scanning.
     */
    public static final String IFAVORITE_NETWORK_LISTENER = SCAN_PACKAGE
            + "IFavoriteNetworkListener";
    /**
     * Interface for handling Turksat(TKGS) channel update system service.
     */
    public static final String ITKGS_INFO = SCAN_PACKAGE + "ITkgsInfo";
    /**
     * Interface for notifying changes related to Turksat(TKGS) information.
     */
    public static final String ITKGS_INFO_LISTENER = SCAN_PACKAGE + "ITkgsInfoListener";
    /**
     * Interface for satellite search related to low noise block downconverter.
     */
    public static final String ISCAN_SAT_SEARCH = SCAN_PACKAGE + "IScanSatSearch";
    /**
     * Interface for Over-the-Air Download.
     */
    public static final String IOAD_UPDATE_INTERFACE = OAD_PACKAGE + "IOadUpdateInterface";
    /**
     * Listener for OAD (Over-the-Air Download) status and progress events.
     */
    public static final String IOAD_LISTENER = OAD_PACKAGE + "IOadListener";
    /**
     * Interface for handling conditional access module app related information.
     */
    public static final String ICAM_APP_INFO_SERVICE = CAM_PACKAGE + "ICamAppInfoService";
    /**
     * Interface for notifying changes on conditional access module app related information.
     */
    public static final String ICAM_APP_INFO_LISTENER = CAM_PACKAGE + "ICamAppInfoListener";
    /**
     * Interface for handling conditional access module related information.
     */
    public static final String ICAM_MONITORING_SERVICE = CAM_PACKAGE + "ICamMonitoringService";
    /**
     * Interface for notifying changes on conditional access module related information.
     */
    public static final String ICAM_INFO_LISTENER = CAM_PACKAGE + "ICamInfoListener";
    /**
     * Interface for handling control of common interface plus operations.
     */
    public static final String ICI_OPERATOR_INTERFACE = CAM_PACKAGE + "ICiOperatorInterface";
    /**
     * Interfaces for notifying changes on common interface plus operations.
     */
    public static final String ICI_OPERATOR_LISTENER = CAM_PACKAGE + "ICiOperatorListener";
    /**
     * Interface for handling conditional access module profile related information.
     */
    public static final String ICAM_PROFILE_INTERFACE = CAM_PACKAGE + "ICamProfileInterface";
    /**
     * Interface for notifying changes on conditional access module profile.
     */
    public static final String ICAM_PROFILE_LISTENER = CAM_PACKAGE + "ICamProfileListener";
    /**
     * Interface for handling conditional access module digital rights management (DRM)
     * related information.
     */
    public static final String ICONTENT_CONTROL_SERVICE = CAM_PACKAGE + "IContentControlService";
    /**
     * Interface for notifying changes on digital rights management (DRM).
     */
    public static final String ICAM_DRM_INFO_LISTENER = CAM_PACKAGE + "ICamDrmInfoListener";
    /**
     * Interface for handling conditional access module pin related information.
     */
    public static final String ICAM_PIN_SERVICE = CAM_PACKAGE + "ICamPinService";
    /**
     * Interface for notifying changes on conditional access module pin capability.
     */
    public static final String ICAM_PIN_CAPABILITY_LISTENER = CAM_PACKAGE
            + "ICamPinCapabilityListener";
    /**
     * Interface for notifying changes on conditional access module pin status.
     */
    public static final String ICAM_PIN_STATUS_LISTENER = CAM_PACKAGE + "ICamPinStatusListener";
    /**
     * Interface for handling conditional access module host control service.
     */
    public static final String ICAM_HOST_CONTROL_SERVICE = CAM_PACKAGE + "ICamHostControlService";
    /**
     * Interface for handling conditional access module ask release reply.
     */
    public static final String ICAM_HOST_CONTROL_ASK_RELEASE_REPLY_CALLBACK = CAM_PACKAGE
            + "ICamHostControlAskReleaseReplyCallback";
    /**
     * Interface for notifying changes on conditional access module host control service.
     */
    public static final String ICAM_HOST_CONTROL_INFO_LISTENER = CAM_PACKAGE
            + "ICamHostControlInfoListener";
    /**
     * Interface for handling conditional access module host control service tune_quietly_flag.
     */
    public static final String ICAM_HOST_CONTROL_TUNE_QUIETLY_FLAG = CAM_PACKAGE
            + "ICamHostControlTuneQuietlyFlag";
    /**
     * Interface for notifying changes on conditional access module host control service
     * tune_quietly_flag.
     */
    public static final String ICAM_HOST_CONTROL_TUNE_QUIETLY_FLAG_LISTENER = CAM_PACKAGE
            + "ICamHostControlTuneQuietlyFlagListener";
    /**
     * Interface for handling conditional access module multi-media interface.
     */
    public static final String IMMI_INTERFACE = CAM_PACKAGE + "IMmiInterface";
    /**
     * Interface for controlling conditional access module multi-media session.
     */
    public static final String IMMI_SESSION = CAM_PACKAGE + "IMmiSession";
    /**
     * Interface for notifying changes on conditional access module multi-media session status.
     */
    public static final String IMMI_STATUS_CALLBACK = CAM_PACKAGE + "IMmiStatusCallback";
    /**
     * Interface for notifying changes on conditional access app info related to entering menu.
     */
    public static final String IENTER_MENU_ERROR_CALLBACK = CAM_PACKAGE + "IEnterMenuErrorCallback";
    /**
     * Interface for handling Region Rating Table rating system related information.
     */
    public static final String IRATING_INTERFACE = RATING_PACKAGE + "IRatingInterface";
    /**
     * Interface for notifying changes on rating.
     */
    public static final String IRATING_UPDATE_LISTENER = RATING_PACKAGE + "IRatingUpdateListener";
    /**
     * Interface for handling Program Map Table rating related information.
     */
    public static final String IPMT_RATING_INTERFACE = RATING_PACKAGE + "IPmtRatingInterface";
    /**
     * Interface for notifying changes on Program Map Table rating related information.
     */
    public static final String IPMT_RATING_LISTENER = RATING_PACKAGE + "IPmtRatingListener";
    /**
     * Interface for handling Vertical Blanking Interval rating related information.
     */
    public static final String IVBI_RATING_INTERFACE = RATING_PACKAGE + "IVbiRatingInterface";
    /**
     * Interface for notifying changes on Vertical Blanking Interval rating related information.
     */
    public static final String IVBI_RATING_LISTENER = RATING_PACKAGE + "IVbiRatingListener";
    /**
     * Interface for handling program rating related information.
     */
    public static final String IPROGRAM_RATING_INFO = RATING_PACKAGE + "IProgramRatingInfo";
    /**
     * Interface for notifying changes on program rating related information.
     */
    public static final String IPROGRAM_RATING_INFO_LISTENER = RATING_PACKAGE
            + "IProgramRatingInfoListener";
    /**
     * Interface for getting broadcast time related information.
     */
    public static final String IBROADCAST_TIME = TIME_PACKAGE + "IBroadcastTime";
    /**
     * Interface for notifying changes on broadcast time.
     */
    public static final String IBROADCAST_TIME_LISTENER = TIME_PACKAGE + "IBroadcastTimeListener";
    /**
     * Interface for handling data service signal information on teletext.
     */
    public static final String IDATA_SERVICE_SIGNAL_INFO = TELETEXT_PACKAGE
            + "IDataServiceSignalInfo";
    /**
     * Interface for notifying changes on data service signal information on teletext.
     */
    public static final String IDATA_SERVICE_SIGNAL_INFO_LISTENER = TELETEXT_PACKAGE
            + "IDataServiceSignalInfoListener";
    /**
     * Interface for handling teletext page information.
     */
    public static final String ITELETEXT_PAGE_SUB_CODE = TELETEXT_PACKAGE + "ITeletextPageSubCode";
    /**
     * Interface for generating client token.
     */
    public static final String ICLIENT_TOKEN = CLIENT_TOKEN_PACKAGE + "IClientToken";
    /**
     * Interfaces for handling HDMI signal information update.
     */
    public static final String IHDMI_SIGNAL_INTERFACE = SIGNAL_PACKAGE + "IHdmiSignalInterface";
    /**
     * Interfaces for notifying changes on HDMI signal information update.
     */
    public static final String IHDMI_SIGNAL_INFO_LISTENER = SIGNAL_PACKAGE
            + "IHdmiSignalInfoListener";
    /**
     * Interfaces for handling audio signal information update.
     */
    public static final String IAUDIO_SIGNAL_INFO = SIGNAL_PACKAGE + "IAudioSignalInfo";
    /**
     * Interfaces for handling analog audio signal information update.
     */
    public static final String IANALOG_AUDIO_INFO = SIGNAL_PACKAGE + "IAnalogAudioInfo";
    /**
     * Interfaces for notifying changes on audio signal information update.
     */
    public static final String IAUDIO_SIGNAL_INFO_LISTENER = SIGNAL_PACKAGE
            + "IAudioSignalInfoListener";
    /**
     * Interfaces for handling video signal information update.
     */
    public static final String IVIDEO_SIGNAL_INFO = SIGNAL_PACKAGE + "IVideoSignalInfo";
    /**
     * Interfaces for notifying changes on video signal information update.
     */
    public static final String IVIDEO_SIGNAL_INFO_LISTENER = SIGNAL_PACKAGE
            + "IVideoSignalInfoListener";
    /**
     * Interfaces for handling service database updates.
     */
    public static final String ISERVICE_LIST_EDIT = SERVICE_DATABASE_PACKAGE + "IServiceListEdit";
    /**
     * Interfaces for notifying changes on service database updates.
     */
    public static final String ISERVICE_LIST_EDIT_LISTENER = SERVICE_DATABASE_PACKAGE
            + "IServiceListEditListener";
    /**
     * Interfaces for getting service database related information.
     */
    public static final String ISERVICE_LIST = SERVICE_DATABASE_PACKAGE + "IServiceList";
    /**
     * Interfaces for transferring service database related information.
     */
    public static final String ISERVICE_LIST_TRANSFER_INTERFACE = SERVICE_DATABASE_PACKAGE
            + "IServiceListTransferInterface";
    /**
     * Interfaces for exporting service database session.
     */
    public static final String ISERVICE_LIST_EXPORT_SESSION = SERVICE_DATABASE_PACKAGE
            + "IServiceListExportSession";
    /**
     * Interfaces for notifying changes on exporting service database session.
     */
    public static final String ISERVICE_LIST_EXPORT_LISTENER = SERVICE_DATABASE_PACKAGE
            + "IServiceListExportListener";
    /**
     * Interfaces for importing service database session.
     */
    public static final String ISERVICE_LIST_IMPORT_SESSION = SERVICE_DATABASE_PACKAGE
            + "IServiceListImportSession";
    /**
     * Interfaces for notifying changes on importing service database session.
     */
    public static final String ISERVICE_LIST_IMPORT_LISTENER = SERVICE_DATABASE_PACKAGE
            + "IServiceListImportListener";
    /**
     * Interfaces for setting channel list resources.
     */
    public static final String ISERVICE_LIST_SET_CHANNEL_LIST_SESSION = SERVICE_DATABASE_PACKAGE
            + "IServiceListSetChannelListSession";
    /**
     * Interfaces for notifying changes on setting channel list resources.
     */
    public static final String ISERVICE_LIST_SET_CHANNEL_LIST_LISTENER = SERVICE_DATABASE_PACKAGE
            + "IServiceListSetChannelListListener";
    /**
     * Interfaces for transferring channel list resources.
     */
    public static final String ICHANNEL_LIST_TRANSFER = SERVICE_DATABASE_PACKAGE
            + "IChannelListTransfer";
    /**
     * Interface for operations related to recorded contents.
     */
    public static final String IRECORDED_CONTENTS = PVR_PACKAGE + "IRecordedContents";
    /**
     * Interfaces for notifying changes on deleting record contents.
     */
    public static final String IDELETE_RECORDED_CONTENTS_CALLBACK = PVR_PACKAGE
            + "IDeleteRecordedContentsCallback";
    /**
     * Interfaces for notifying changes on getting record contents.
     */
    public static final String IGET_INFO_RECORDED_CONTENTS_CALLBACK = PVR_PACKAGE
            + "IGetInfoRecordedContentsCallback";
    /**
     * Interface for handling PVR session manager.
     */
    public static final String IPVR_SESSION_MANAGER = PVR_PACKAGE + "IPvrSessionManager";
    /**
     * Interfaces for monitoring present event information.
     */
    public static final String IEVENT_MONITOR = EVENT_PACKAGE + "IEventMonitor";
    /**
     * Interfaces for notifying changes on present event information.
     */
    public static final String IEVENT_MONITOR_LISTENER = EVENT_PACKAGE + "IEventMonitorListener";
    /**
     * Interfaces for handling download event information.
     */
    public static final String IEVENT_DOWNLOAD = EVENT_PACKAGE + "IEventDownload";
    /**
     * Interfaces for notifying changes on downloading event information.
     */
    public static final String IEVENT_DOWNLOAD_LISTENER = EVENT_PACKAGE + "IEventDownloadListener";
    /**
     * Interfaces for handling download event information for Digital Video Broadcast
     * and Digital Terrestrial Multimedia Broadcast.
     */
    public static final String IEVENT_DOWNLOAD_SESSION = EVENT_PACKAGE + "IEventDownloadSession";
    /**
     * Interfaces for handling tuner frontend signal info.
     */
    public static final String ITUNER_FRONTEND_SIGNAL_INFO_INTERFACE = SIGNAL_PACKAGE
            + "ITunerFrontendSignalInfoInterface";
    /**
     * Interfaces for notifying changes on tuner frontend signal info.
     */
    public static final String ITUNER_FRONTEND_SIGNAL_INFO_LISTENER = SIGNAL_PACKAGE
            + "ITunerFrontendSignalInfoListener";

    // Set of standardized AIDL interface canonical names
    private static final Set<String> sTisExtensions = new HashSet<>(Set.of(
            ISCAN_INTERFACE,
            ISCAN_SESSION,
            ISCAN_LISTENER,
            ISCAN_GLOBAL_LISTENER,
            IHDPLUS_INFO,
            IOPERATOR_DETECTION,
            IOPERATOR_DETECTION_LISTENER,
            IREGION_CHANNEL_LIST,
            IREGION_CHANNEL_LIST_LISTENER,
            ITARGET_REGION,
            ITARGET_REGION_LISTENER,
            ILCN_CONFLICT,
            ILCN_CONFLICT_LISTENER,
            ILCNV2_CHANNEL_LIST,
            ILCNV2_CHANNEL_LIST_LISTENER,
            IFAVORITE_NETWORK,
            IFAVORITE_NETWORK_LISTENER,
            ITKGS_INFO,
            ITKGS_INFO_LISTENER,
            ISCAN_SAT_SEARCH,
            IOAD_UPDATE_INTERFACE,
            IOAD_LISTENER,
            ICAM_APP_INFO_SERVICE,
            ICAM_APP_INFO_LISTENER,
            ICAM_MONITORING_SERVICE,
            ICAM_INFO_LISTENER,
            ICI_OPERATOR_INTERFACE,
            ICI_OPERATOR_LISTENER,
            ICAM_PROFILE_INTERFACE,
            ICAM_PROFILE_LISTENER,
            ICONTENT_CONTROL_SERVICE,
            ICAM_DRM_INFO_LISTENER,
            ICAM_PIN_SERVICE,
            ICAM_PIN_CAPABILITY_LISTENER,
            ICAM_PIN_STATUS_LISTENER,
            ICAM_HOST_CONTROL_SERVICE,
            ICAM_HOST_CONTROL_ASK_RELEASE_REPLY_CALLBACK,
            ICAM_HOST_CONTROL_INFO_LISTENER,
            ICAM_HOST_CONTROL_TUNE_QUIETLY_FLAG,
            ICAM_HOST_CONTROL_TUNE_QUIETLY_FLAG_LISTENER,
            IMMI_INTERFACE,
            IMMI_SESSION,
            IMMI_STATUS_CALLBACK,
            IENTER_MENU_ERROR_CALLBACK,
            IRATING_INTERFACE,
            IRATING_UPDATE_LISTENER,
            IPMT_RATING_INTERFACE,
            IPMT_RATING_LISTENER,
            IVBI_RATING_INTERFACE,
            IVBI_RATING_LISTENER,
            IPROGRAM_RATING_INFO,
            IPROGRAM_RATING_INFO_LISTENER,
            IBROADCAST_TIME,
            IBROADCAST_TIME_LISTENER,
            IDATA_SERVICE_SIGNAL_INFO,
            IDATA_SERVICE_SIGNAL_INFO_LISTENER,
            ITELETEXT_PAGE_SUB_CODE,
            ICLIENT_TOKEN,
            IHDMI_SIGNAL_INTERFACE,
            IHDMI_SIGNAL_INFO_LISTENER,
            IAUDIO_SIGNAL_INFO,
            IANALOG_AUDIO_INFO,
            IAUDIO_SIGNAL_INFO_LISTENER,
            IVIDEO_SIGNAL_INFO,
            IVIDEO_SIGNAL_INFO_LISTENER,
            ISERVICE_LIST_EDIT,
            ISERVICE_LIST_EDIT_LISTENER,
            ISERVICE_LIST,
            ISERVICE_LIST_TRANSFER_INTERFACE,
            ISERVICE_LIST_EXPORT_SESSION,
            ISERVICE_LIST_EXPORT_LISTENER,
            ISERVICE_LIST_IMPORT_SESSION,
            ISERVICE_LIST_IMPORT_LISTENER,
            ISERVICE_LIST_SET_CHANNEL_LIST_SESSION,
            ISERVICE_LIST_SET_CHANNEL_LIST_LISTENER,
            ICHANNEL_LIST_TRANSFER,
            IRECORDED_CONTENTS,
            IDELETE_RECORDED_CONTENTS_CALLBACK,
            IGET_INFO_RECORDED_CONTENTS_CALLBACK,
            IPVR_SESSION_MANAGER,
            IEVENT_MONITOR,
            IEVENT_MONITOR_LISTENER,
            IEVENT_DOWNLOAD,
            IEVENT_DOWNLOAD_LISTENER,
            IEVENT_DOWNLOAD_SESSION,
            ITUNER_FRONTEND_SIGNAL_INFO_INTERFACE,
            ITUNER_FRONTEND_SIGNAL_INFO_LISTENER
    ));

    /**
     * Function to return available extension interface names
     */
    public static @NonNull List<String> getStandardExtensionInterfaceNames() {
        return new ArrayList<>(sTisExtensions);
    }

    /**
     * Function to check if the extension is in the standardization list
     */
    static boolean checkIsStandardizedInterfaces(@NonNull String extensionName) {
        return sTisExtensions.contains(extensionName);
    }

    /**
     * Function check if the IBinder object implements standardized interface
     */
    public static boolean checkIsStandardizedIBinder(@NonNull String extensionName,
            @Nullable IBinder binder) {
        if (binder != null) {
            try {
                return binder.getInterfaceDescriptor().equals(extensionName);
            } catch (RemoteException e) {
                Log.e(TAG, "Fetching IBinder object failure due to " + e);
            }
        }
        return false;
    }

}
