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

package perfetto.protos;

public final class AndroidTrackEventOuterClass {
    private AndroidTrackEventOuterClass() {}

    /**
     * Placeholder registration method to keep unmigrated test references compiling
     * without pulling in Protobuf Lite runtime classes.
     *
     * @param registry The extension registry.
     */
    public static void registerAllExtensions(Object registry) {}

    public static final class AndroidTrackEvent {
        private AndroidTrackEvent() {}

        // streamprotobuf-style long tokens for each extension field on TrackEvent.
        // Format: (NON_REPEATED << 40) | (TYPE << 32) | FIELD_NUMBER.
        // TYPE 9 = TYPE_STRING (fields 2001-2003), TYPE 11 = TYPE_MESSAGE (rest).
        public static final long BINDER_SERVICE_NAME            = (1L << 40) | (9L  << 32) | 2001L;
        public static final long BINDER_INTERFACE_NAME          = (1L << 40) | (9L  << 32) | 2002L;
        public static final long APEX_NAME                      = (1L << 40) | (9L  << 32) | 2003L;
        public static final long MESSAGE_QUEUE                  = (1L << 40) | (11L << 32) | 2004L;
        public static final long BITMAP                         = (1L << 40) | (11L << 32) | 2005L;
        public static final long JOB_SCHEDULER_JOB              = (1L << 40) | (11L << 32) | 2006L;
        public static final long BROADCAST_EVENT                = (1L << 40) | (11L << 32) | 2008L;
        public static final long FREEZER_EVENT                  = (1L << 40) | (11L << 32) | 2009L;
        public static final long PROCESS_START_EVENT            = (1L << 40) | (11L << 32) | 2010L;
        public static final long PROCESS_DIED_EVENT             = (1L << 40) | (11L << 32) | 2011L;
        public static final long PROCESS_STATE_CHANGED_EVENT    = (1L << 40) | (11L << 32) | 2012L;
        public static final long BINDER_DIED_EVENT              = (1L << 40) | (11L << 32) | 2013L;
        public static final long SERVICE_STATE_CHANGED_EVENT    = (1L << 40) | (11L << 32) | 2014L;
        public static final long PROVIDER_STATE_CHANGED_EVENT   = (1L << 40) | (11L << 32) | 2015L;
        public static final long FG_SERVICE_STATE_CHANGED_EVENT = (1L << 40) | (11L << 32) | 2016L;
    }

    public static final class AndroidMessageQueue {
        private AndroidMessageQueue() {}
        public static final int SENDING_THREAD_NAME_FIELD_NUMBER = 1;
        public static final int RECEIVING_THREAD_NAME_FIELD_NUMBER = 2;
        public static final int MESSAGE_CODE_FIELD_NUMBER = 3;
        public static final int MESSAGE_DELAY_MS_FIELD_NUMBER = 4;
        public static final long SENDING_THREAD_NAME = (1L << 40) | (9L << 32) | 1L;
        public static final long RECEIVING_THREAD_NAME = (1L << 40) | (9L << 32) | 2L;
        public static final long MESSAGE_CODE = (1L << 40) | (5L << 32) | 3L;
        public static final long MESSAGE_DELAY_MS = (1L << 40) | (4L << 32) | 4L;
    }

    public static final class AndroidJobSchedulerJob {
        private AndroidJobSchedulerJob() {}
        public static final int JOB_ID_FIELD_NUMBER = 1;
        public static final int SOURCE_UID_FIELD_NUMBER = 2;
        public static final int PROXY_UID_FIELD_NUMBER = 3;
        public static final int STATE_FIELD_NUMBER = 4;
        public static final int STANDBY_BUCKET_FIELD_NUMBER = 5;
        public static final int REQUESTED_PRIORITY_FIELD_NUMBER = 6;
        public static final int EFFECTIVE_PRIORITY_FIELD_NUMBER = 7;
        public static final int NUM_PREVIOUS_ATTEMPTS_FIELD_NUMBER = 8;
        public static final int DEADLINE_MS_FIELD_NUMBER = 9;
        public static final int DELAY_MS_FIELD_NUMBER = 10;
        public static final int JOB_START_LATENCY_MS_FIELD_NUMBER = 11;
        public static final int NUM_UNCOMPLETED_WORK_ITEMS_FIELD_NUMBER = 12;
        public static final int PROC_STATE_FIELD_NUMBER = 13;
        public static final int PERIODIC_JOB_INTERVAL_MS_FIELD_NUMBER = 14;
        public static final int PERIODIC_JOB_FLEX_INTERVAL_MS_FIELD_NUMBER = 15;
        public static final int NUM_RESCHEDULES_DUE_TO_ABANDONMENT_FIELD_NUMBER = 16;
        public static final int BACK_OFF_POLICY_TYPE_FIELD_NUMBER = 17;
        public static final int INTERNAL_STOP_REASON_FIELD_NUMBER = 18;
        public static final int PUBLIC_STOP_REASON_FIELD_NUMBER = 19;
        public static final int JOB_STATE_FLAGS_FIELD_NUMBER = 20;
        public static final int JOB_NAME_IID_FIELD_NUMBER = 21;
        public static final long JOB_ID = (1L << 40) | (5L << 32) | 1L;
        public static final long SOURCE_UID = (1L << 40) | (5L << 32) | 2L;
        public static final long PROXY_UID = (1L << 40) | (5L << 32) | 3L;
        public static final long STATE = (1L << 40) | (5L << 32) | 4L;
        public static final long STANDBY_BUCKET = (1L << 40) | (5L << 32) | 5L;
        public static final long REQUESTED_PRIORITY = (1L << 40) | (5L << 32) | 6L;
        public static final long EFFECTIVE_PRIORITY = (1L << 40) | (5L << 32) | 7L;
        public static final long NUM_PREVIOUS_ATTEMPTS = (1L << 40) | (5L << 32) | 8L;
        public static final long DEADLINE_MS = (1L << 40) | (3L << 32) | 9L;
        public static final long DELAY_MS = (1L << 40) | (3L << 32) | 10L;
        public static final long JOB_START_LATENCY_MS = (1L << 40) | (3L << 32) | 11L;
        public static final long NUM_UNCOMPLETED_WORK_ITEMS = (1L << 40) | (5L << 32) | 12L;
        public static final long PROC_STATE = (1L << 40) | (5L << 32) | 13L;
        public static final long PERIODIC_JOB_INTERVAL_MS = (1L << 40) | (3L << 32) | 14L;
        public static final long PERIODIC_JOB_FLEX_INTERVAL_MS = (1L << 40) | (3L << 32) | 15L;
        public static final long NUM_RESCHEDULES_DUE_TO_ABANDONMENT = (1L << 40) | (5L << 32) | 16L;
        public static final long BACK_OFF_POLICY_TYPE = (1L << 40) | (5L << 32) | 17L;
        public static final long INTERNAL_STOP_REASON = (1L << 40) | (5L << 32) | 18L;
        public static final long PUBLIC_STOP_REASON = (1L << 40) | (5L << 32) | 19L;
        public static final long JOB_STATE_FLAGS = (1L << 40) | (3L << 32) | 20L;
        public static final long JOB_NAME_IID = (1L << 40) | (4L << 32) | 21L;
    }

    public static final class AndroidBitmap {
        private AndroidBitmap() {}
        public static final int SIZE_FIELD_NUMBER = 1;
        public static final int WIDTH_FIELD_NUMBER = 2;
        public static final int HEIGHT_FIELD_NUMBER = 3;
        public static final int DENSITY_FIELD_NUMBER = 4;
        public static final int CONFIG_FIELD_NUMBER = 5;
        public static final int MUTABLE_PIXELS_FIELD_NUMBER = 6;
        public static final int PIXEL_STORAGE_TYPE_FIELD_NUMBER = 7;
        public static final int ID_FIELD_NUMBER = 8;
        public static final long SIZE = (1L << 40) | (3L << 32) | 1L;
        public static final long WIDTH = (1L << 40) | (5L << 32) | 2L;
        public static final long HEIGHT = (1L << 40) | (5L << 32) | 3L;
        public static final long DENSITY = (1L << 40) | (5L << 32) | 4L;
        public static final long CONFIG = (1L << 40) | (5L << 32) | 5L;
        public static final long MUTABLE_PIXELS = (1L << 40) | (5L << 32) | 6L;
        public static final long PIXEL_STORAGE_TYPE = (1L << 40) | (5L << 32) | 7L;
        public static final long ID = (1L << 40) | (3L << 32) | 8L;
    }

    public static final class AndroidBroadcastEvent {
        private AndroidBroadcastEvent() {}
        public static final int RECEIVER_UID_FIELD_NUMBER = 1;
        public static final int RECEIVER_PID_FIELD_NUMBER = 2;
        public static final int SENDER_UID_FIELD_NUMBER = 3;
        public static final int SENDER_PID_FIELD_NUMBER = 4;
        public static final int ACTION_NAME_FIELD_NUMBER = 5;
        public static final int RECEIVER_TYPE_FIELD_NUMBER = 6;
        public static final int PROC_START_TYPE_FIELD_NUMBER = 7;
        public static final int DISPATCH_DELAY_MS_FIELD_NUMBER = 8;
        public static final int RECEIVE_DELAY_MS_FIELD_NUMBER = 9;
        public static final int FINISH_DELAY_MS_FIELD_NUMBER = 10;
        public static final int PACKAGE_STOPPED_STATE_FIELD_NUMBER = 11;
        public static final int BROADCAST_TYPE_FIELD_NUMBER = 12;
        public static final int DELIVERY_GROUP_POLICY_FIELD_NUMBER = 13;
        public static final int INTENT_FLAGS_FIELD_NUMBER = 14;
        public static final int FILTER_PRIORITY_FIELD_NUMBER = 15;
        public static final int SENDER_PROCESS_STATE_FIELD_NUMBER = 16;
        public static final int RECEIVER_PROCESS_STATE_FIELD_NUMBER = 17;
        public static final int FIRST_LAUNCH_FIELD_NUMBER = 18;
        public static final long RECEIVER_UID = (1L << 40) | (5L << 32) | 1L;
        public static final long RECEIVER_PID = (1L << 40) | (5L << 32) | 2L;
        public static final long SENDER_UID = (1L << 40) | (5L << 32) | 3L;
        public static final long SENDER_PID = (1L << 40) | (5L << 32) | 4L;
        public static final long ACTION_NAME = (1L << 40) | (9L << 32) | 5L;
        public static final long RECEIVER_TYPE = (1L << 40) | (14L << 32) | 6L;
        public static final long PROC_START_TYPE = (1L << 40) | (14L << 32) | 7L;
        public static final long DISPATCH_DELAY_MS = (1L << 40) | (3L << 32) | 8L;
        public static final long RECEIVE_DELAY_MS = (1L << 40) | (3L << 32) | 9L;
        public static final long FINISH_DELAY_MS = (1L << 40) | (3L << 32) | 10L;
        public static final long PACKAGE_STOPPED_STATE = (1L << 40) | (14L << 32) | 11L;
        public static final long BROADCAST_TYPE = (1L << 40) | (5L << 32) | 12L;
        public static final long DELIVERY_GROUP_POLICY = (1L << 40) | (14L << 32) | 13L;
        public static final long INTENT_FLAGS = (1L << 40) | (5L << 32) | 14L;
        public static final long FILTER_PRIORITY = (1L << 40) | (5L << 32) | 15L;
        public static final long SENDER_PROCESS_STATE = (1L << 40) | (14L << 32) | 16L;
        public static final long RECEIVER_PROCESS_STATE = (1L << 40) | (14L << 32) | 17L;
        public static final long FIRST_LAUNCH = (1L << 40) | (13L << 32) | 18L;
    }

    public static final class AndroidFreezerEvent {
        private AndroidFreezerEvent() {}
        public static final int UID_FIELD_NUMBER = 1;
        public static final int PID_FIELD_NUMBER = 2;
        public static final int UNFROZEN_DUR_MS_FIELD_NUMBER = 3;
        public static final int FROZEN_DUR_MS_FIELD_NUMBER = 4;
        public static final int UNFREEZE_REASON_FIELD_NUMBER = 5;
        public static final long UID = (1L << 40) | (5L << 32) | 1L;
        public static final long PID = (1L << 40) | (5L << 32) | 2L;
        public static final long UNFROZEN_DUR_MS = (1L << 40) | (3L << 32) | 3L;
        public static final long FROZEN_DUR_MS = (1L << 40) | (3L << 32) | 4L;
        public static final long UNFREEZE_REASON = (1L << 40) | (14L << 32) | 5L;
    }

    public static final class AndroidProcessStartEvent {
        private AndroidProcessStartEvent() {}
        public static final int UID_FIELD_NUMBER = 1;
        public static final int PID_FIELD_NUMBER = 2;
        public static final int PROCESS_NAME_FIELD_NUMBER = 3;
        public static final int BIND_APPLICATION_DELAY_MS_FIELD_NUMBER = 4;
        public static final int PROCESS_START_DELAY_MS_FIELD_NUMBER = 5;
        public static final int HOSTING_NAME_FIELD_NUMBER = 6;
        public static final int HOSTING_TYPE_FIELD_NUMBER = 7;
        public static final int TRIGGER_TYPE_FIELD_NUMBER = 8;
        public static final long UID = (1L << 40) | (5L << 32) | 1L;
        public static final long PID = (1L << 40) | (5L << 32) | 2L;
        public static final long PROCESS_NAME = (1L << 40) | (9L << 32) | 3L;
        public static final long BIND_APPLICATION_DELAY_MS = (1L << 40) | (3L << 32) | 4L;
        public static final long PROCESS_START_DELAY_MS = (1L << 40) | (3L << 32) | 5L;
        public static final long HOSTING_NAME = (1L << 40) | (9L << 32) | 6L;
        public static final long HOSTING_TYPE = (1L << 40) | (14L << 32) | 7L;
        public static final long TRIGGER_TYPE = (1L << 40) | (14L << 32) | 8L;
    }

    public static final class AndroidProcessDiedEvent {
        private AndroidProcessDiedEvent() {}
        public static final int UID_FIELD_NUMBER = 1;
        public static final int PID_FIELD_NUMBER = 2;
        public static final int PROCESS_NAME_FIELD_NUMBER = 3;
        public static final int REASON_FIELD_NUMBER = 4;
        public static final int SUB_REASON_FIELD_NUMBER = 5;
        public static final int IMPORTANCE_FIELD_NUMBER = 6;
        public static final int RSS_KB_FIELD_NUMBER = 7;
        public static final int HAS_FOREGROUND_SERVICES_FIELD_NUMBER = 8;
        public static final long UID = (1L << 40) | (5L << 32) | 1L;
        public static final long PID = (1L << 40) | (5L << 32) | 2L;
        public static final long PROCESS_NAME = (1L << 40) | (9L << 32) | 3L;
        public static final long REASON = (1L << 40) | (14L << 32) | 4L;
        public static final long SUB_REASON = (1L << 40) | (14L << 32) | 5L;
        public static final long IMPORTANCE = (1L << 40) | (14L << 32) | 6L;
        public static final long RSS_KB = (1L << 40) | (5L << 32) | 7L;
        public static final long HAS_FOREGROUND_SERVICES = (1L << 40) | (5L << 32) | 8L;
    }

    public static final class AndroidBinderDiedEvent {
        private AndroidBinderDiedEvent() {}
        public static final int UID_FIELD_NUMBER = 1;
        public static final int PID_FIELD_NUMBER = 2;
        public static final int PROCESS_NAME_FIELD_NUMBER = 3;
        public static final long UID = (1L << 40) | (5L << 32) | 1L;
        public static final long PID = (1L << 40) | (5L << 32) | 2L;
        public static final long PROCESS_NAME = (1L << 40) | (9L << 32) | 3L;
    }

    public static final class AndroidProcessStateChangedEvent {
        private AndroidProcessStateChangedEvent() {}
        public static final int UID_FIELD_NUMBER = 1;
        public static final int PID_FIELD_NUMBER = 2;
        public static final int PREV_PROC_STATE_FIELD_NUMBER = 3;
        public static final int CUR_PROC_STATE_FIELD_NUMBER = 4;
        public static final int PREV_CAPABILITY_FLAGS_FIELD_NUMBER = 5;
        public static final int CUR_CAPABILITY_FLAGS_FIELD_NUMBER = 6;
        public static final int PREV_OOM_SCORE_FIELD_NUMBER = 7;
        public static final int CUR_OOM_SCORE_FIELD_NUMBER = 8;
        public static final int REASON_FIELD_NUMBER = 9;
        public static final int SEQ_ID_FIELD_NUMBER = 10;
        public static final int CPU_TIME_REASONS_FIELD_NUMBER = 11;
        public static final int IMPLICIT_CPU_TIME_REASONS_FIELD_NUMBER = 12;
        public static final int FREEZE_POLICY_FLAGS_FIELD_NUMBER = 13;
        public static final long UID = (1L << 40) | (5L << 32) | 1L;
        public static final long PID = (1L << 40) | (5L << 32) | 2L;
        public static final long PREV_PROC_STATE = (1L << 40) | (14L << 32) | 3L;
        public static final long CUR_PROC_STATE = (1L << 40) | (14L << 32) | 4L;
        public static final long PREV_CAPABILITY_FLAGS = (1L << 40) | (5L << 32) | 5L;
        public static final long CUR_CAPABILITY_FLAGS = (1L << 40) | (5L << 32) | 6L;
        public static final long PREV_OOM_SCORE = (1L << 40) | (5L << 32) | 7L;
        public static final long CUR_OOM_SCORE = (1L << 40) | (5L << 32) | 8L;
        public static final long REASON = (1L << 40) | (14L << 32) | 9L;
        public static final long SEQ_ID = (1L << 40) | (3L << 32) | 10L;
        public static final long CPU_TIME_REASONS = (1L << 40) | (5L << 32) | 11L;
        public static final long IMPLICIT_CPU_TIME_REASONS = (1L << 40) | (5L << 32) | 12L;
        public static final long FREEZE_POLICY_FLAGS = (1L << 40) | (5L << 32) | 13L;
    }

    public static final class AndroidServiceStateChangedEvent {
        private AndroidServiceStateChangedEvent() {}
        public static final int UID_FIELD_NUMBER = 1;
        public static final int PID_FIELD_NUMBER = 2;
        public static final int COMPONENT_NAME_FIELD_NUMBER = 3;
        public static final int INTENT_ACTION_FIELD_NUMBER = 4;
        public static final int BIND_ID_FIELD_NUMBER = 5;
        public static final int FOREGROUND_SERVICE_TYPE_FIELD_NUMBER = 6;
        public static final long UID = (1L << 40) | (5L << 32) | 1L;
        public static final long PID = (1L << 40) | (5L << 32) | 2L;
        public static final long COMPONENT_NAME = (1L << 40) | (9L << 32) | 3L;
        public static final long INTENT_ACTION = (1L << 40) | (9L << 32) | 4L;
        public static final long BIND_ID = (1L << 40) | (5L << 32) | 5L;
        public static final long FOREGROUND_SERVICE_TYPE = (1L << 40) | (5L << 32) | 6L;
    }

    public static final class AndroidProviderStateChangedEvent {
        private AndroidProviderStateChangedEvent() {}
        public static final int UID_FIELD_NUMBER = 1;
        public static final int PID_FIELD_NUMBER = 2;
        public static final int AUTHORITY_FIELD_NUMBER = 3;
        public static final int CALLER_UID_FIELD_NUMBER = 4;
        public static final int CALLER_PID_FIELD_NUMBER = 5;
        public static final int IS_STABLE_FIELD_NUMBER = 6;
        public static final long UID = (1L << 40) | (5L << 32) | 1L;
        public static final long PID = (1L << 40) | (5L << 32) | 2L;
        public static final long AUTHORITY = (1L << 40) | (9L << 32) | 3L;
        public static final long CALLER_UID = (1L << 40) | (5L << 32) | 4L;
        public static final long CALLER_PID = (1L << 40) | (5L << 32) | 5L;
        public static final long IS_STABLE = (1L << 40) | (5L << 32) | 6L;
    }


}
