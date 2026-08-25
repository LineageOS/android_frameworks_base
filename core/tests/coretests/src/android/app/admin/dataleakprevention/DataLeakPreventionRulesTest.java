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

package android.app.admin.dataleakprevention;

import static com.google.common.truth.Truth.assertThat;

import static org.junit.Assert.assertThrows;

import android.app.dataleakprevention.flags.Flags;
import android.os.Parcel;
import android.os.Parcelable;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.annotations.Presubmit;
import android.platform.test.flag.junit.SetFlagsRule;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Set;

@android.platform.test.annotations.DisabledOnRavenwood
@RunWith(AndroidJUnit4.class)
@SmallTest
@Presubmit
public class DataLeakPreventionRulesTest {

    @Rule public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    private static final String PACKAGE_1 = "com.example.app1";
    private static final String PACKAGE_2 = "com.example.app2";
    private static final String RULE_ID = "rule_id";

    @Test
    public void testAppDestinationMatcher_valid() {
        AppMatcher appMatcher = new AppMatcher(Arrays.asList(PACKAGE_1, PACKAGE_2));
        int[] userAffiliatedStates =
                new int[] {
                    DestinationMatcher.USER_AFFILIATED_STATE_SELF,
                    DestinationMatcher.USER_AFFILIATED_STATE_AFFILIATED,
                    DestinationMatcher.USER_AFFILIATED_STATE_OTHER,
                };
        AppDestinationMatcher destMatcher1 =
                new AppDestinationMatcher(userAffiliatedStates, appMatcher);
        assertThat(destMatcher1.getUserAffiliatedStates()).isEqualTo(userAffiliatedStates);
        assertThat(destMatcher1.getAppMatcher()).isEqualTo(appMatcher);
        assertThat(destMatcher1.describeContents()).isEqualTo(0);
        assertThat(destMatcher1.toString())
                .isEqualTo(
                        "AppDestinationMatcher {mUserAffiliatedStates="
                                + Arrays.toString(userAffiliatedStates)
                                + ", mAppMatcher="
                                + appMatcher
                                + "}");

        AppDestinationMatcher destMatcher2 =
                new AppDestinationMatcher(userAffiliatedStates.clone(), appMatcher);
        assertThat(destMatcher1).isEqualTo(destMatcher2);
        assertThat(destMatcher1.hashCode()).isEqualTo(destMatcher2.hashCode());
    }

    @Test
    public void testAppDestinationMatcher_nullAppMatcher_throws() {
        assertThrows(
                NullPointerException.class,
                () ->
                        new AppDestinationMatcher(
                                new int[] {DestinationMatcher.USER_AFFILIATED_STATE_SELF}, null));
    }

    @Test
    public void testAppDestinationMatcher_nullUserAffiliatedState_throws() {
        AppMatcher appMatcher = new AppMatcher(Arrays.asList(PACKAGE_1, PACKAGE_2));
        assertThrows(NullPointerException.class, () -> new AppDestinationMatcher(null, appMatcher));
    }

    @Test
    public void testAppDestinationMatcher_invalidUserAffiliatedState_throws() {
        AppMatcher appMatcher = new AppMatcher(Arrays.asList(PACKAGE_1, PACKAGE_2));
        assertThrows(
                IllegalArgumentException.class,
                () -> new AppDestinationMatcher(new int[] {-1}, appMatcher));
    }

    @Test
    public void testAppDestinationMatcher_parceling() {
        AppDestinationMatcher original =
                new AppDestinationMatcher(
                        new int[] {
                            DestinationMatcher.USER_AFFILIATED_STATE_SELF,
                            DestinationMatcher.USER_AFFILIATED_STATE_AFFILIATED,
                            DestinationMatcher.USER_AFFILIATED_STATE_OTHER,
                        },
                        new AppMatcher(Arrays.asList(PACKAGE_1, PACKAGE_2)));
        AppDestinationMatcher parceled = parcelAndUnparcel(original, AppDestinationMatcher.CREATOR);
        assertThat(original).isEqualTo(parceled);
    }

    @Test
    public void testAppMatcher_valid() {
        List<String> packages = Arrays.asList(PACKAGE_1, PACKAGE_2);
        AppMatcher matcher1 = new AppMatcher(packages);
        assertThat(matcher1.getPackageNames()).isEqualTo(packages);
        assertThat(matcher1.describeContents()).isEqualTo(0);
        assertThat(matcher1.toString()).isEqualTo("AppMatcher {mPackageNames=" + packages + "}");

        AppMatcher matcher2 = new AppMatcher(packages);
        assertThat(matcher1).isEqualTo(matcher2);
        assertThat(matcher1.hashCode()).isEqualTo(matcher2.hashCode());
    }

    @Test
    public void testAppMatcher_nullPackageNames_throws() {
        assertThrows(NullPointerException.class, () -> new AppMatcher(null));
    }

    @Test
    public void testAppMatcher_parceling() {
        AppMatcher original = new AppMatcher(Arrays.asList(PACKAGE_1, PACKAGE_2));
        AppMatcher parceled = parcelAndUnparcel(original, AppMatcher.CREATOR);
        assertThat(original).isEqualTo(parceled);
    }

    @Test
    public void testAppSourceMatcher_valid() {
        AppMatcher appMatcher = new AppMatcher(Arrays.asList(PACKAGE_1, PACKAGE_2));
        AppSourceMatcher sourceMatcher1 = new AppSourceMatcher(appMatcher);
        assertThat(sourceMatcher1.getAppMatcher()).isEqualTo(appMatcher);
        assertThat(sourceMatcher1.describeContents()).isEqualTo(0);
        assertThat(sourceMatcher1.toString())
                .isEqualTo("AppSourceMatcher {mAppMatcher=" + appMatcher + "}");

        AppSourceMatcher sourceMatcher2 = new AppSourceMatcher(appMatcher);
        assertThat(sourceMatcher1).isEqualTo(sourceMatcher2);
        assertThat(sourceMatcher1.hashCode()).isEqualTo(sourceMatcher2.hashCode());
    }

    @Test
    public void testAppSourceMatcher_nullAppMatcher_throws() {
        assertThrows(NullPointerException.class, () -> new AppSourceMatcher(null));
    }

    @Test
    public void testAppSourceMatcher_parceling() {
        AppSourceMatcher original =
                new AppSourceMatcher(new AppMatcher(Arrays.asList(PACKAGE_1, PACKAGE_2)));
        AppSourceMatcher parceled = parcelAndUnparcel(original, AppSourceMatcher.CREATOR);
        assertThat(original).isEqualTo(parceled);
    }

    @Test
    public void testDestinationMatcher_polymorphicParceling() {
        DestinationMatcher original =
                new AppDestinationMatcher(
                        new int[] {
                            DestinationMatcher.USER_AFFILIATED_STATE_SELF,
                            DestinationMatcher.USER_AFFILIATED_STATE_AFFILIATED,
                            DestinationMatcher.USER_AFFILIATED_STATE_OTHER,
                        },
                        new AppMatcher(Arrays.asList(PACKAGE_1, PACKAGE_2)));
        Parcel parcel = Parcel.obtain();
        try {
            parcel.writeParcelable((Parcelable) original, 0);
            parcel.setDataPosition(0);

            DestinationMatcher parceled =
                    parcel.readParcelable(
                            DestinationMatcher.class.getClassLoader(), DestinationMatcher.class);

            assertThat(parceled).isEqualTo(original);
            assertThat(parceled).isInstanceOf(AppDestinationMatcher.class);
        } finally {
            parcel.recycle();
        }
    }

    @Test
    public void testPortableStorageMatcher_valid() {
        PortableStorageMatcher matcher1 = new PortableStorageMatcher();
        PortableStorageMatcher matcher2 = new PortableStorageMatcher();
        assertThat(matcher1).isEqualTo(matcher2);
        assertThat(matcher1.hashCode()).isEqualTo(matcher2.hashCode());
        assertThat(matcher1.toString()).isEqualTo("PortableStorageMatcher {}");
        assertThat(matcher1.describeContents()).isEqualTo(0);
        assertThat(PortableStorageMatcher.CREATOR.newArray(3).length).isEqualTo(3);
    }

    @Test
    public void testPortableStorageMatcher_parceling() {
        PortableStorageMatcher original = new PortableStorageMatcher();
        PortableStorageMatcher parceled =
                parcelAndUnparcel(original, PortableStorageMatcher.CREATOR);
        assertThat(original).isEqualTo(parceled);
    }

    @Test
    public void testSharedStorageMatcher_valid() {
        int[] userAffiliatedStates = new int[] {DestinationMatcher.USER_AFFILIATED_STATE_SELF};
        SharedStorageMatcher matcher1 = new SharedStorageMatcher(userAffiliatedStates);
        SharedStorageMatcher matcher2 = new SharedStorageMatcher(userAffiliatedStates);
        assertThat(matcher1.getUserAffiliatedStates()).isEqualTo(userAffiliatedStates);
        assertThat(matcher1).isEqualTo(matcher2);
        assertThat(matcher1.hashCode()).isEqualTo(matcher2.hashCode());
        assertThat(matcher1.describeContents()).isEqualTo(0);
        assertThat(SharedStorageMatcher.CREATOR.newArray(3).length).isEqualTo(3);
    }

    @Test
    public void testSharedStorageMatcher_invalidUserAffiliatedState_throws() {
        assertThrows(
                IllegalArgumentException.class, () -> new SharedStorageMatcher(new int[] {-1}));
    }

    @Test
    public void testSharedStorageMatcher_nullUserAffiliatedState_throws() {
        assertThrows(NullPointerException.class, () -> new SharedStorageMatcher(null));
    }

    @Test
    public void testSharedStorageMatcher_parceling() {
        int[] userAffiliatedStates =
                new int[] {DestinationMatcher.USER_AFFILIATED_STATE_AFFILIATED};
        SharedStorageMatcher original = new SharedStorageMatcher(userAffiliatedStates);
        SharedStorageMatcher parceled = parcelAndUnparcel(original, SharedStorageMatcher.CREATOR);
        assertThat(original).isEqualTo(parceled);
    }

    @Test
    public void testStorageMatcher_polymorphicParceling() {
        StorageMatcher original = new PortableStorageMatcher();
        Parcel parcel = Parcel.obtain();
        try {
            parcel.writeParcelable((Parcelable) original, 0);
            parcel.setDataPosition(0);

            StorageMatcher parceled =
                    parcel.readParcelable(
                            StorageMatcher.class.getClassLoader(), StorageMatcher.class);

            assertThat(parceled).isEqualTo(original);
            assertThat(parceled).isInstanceOf(PortableStorageMatcher.class);
        } finally {
            parcel.recycle();
        }
    }

    @Test
    public void testStorageDestinationMatcher_validSharedStorage() {
        StorageMatcher storageMatcher =
                new SharedStorageMatcher(new int[] {DestinationMatcher.USER_AFFILIATED_STATE_SELF});
        StorageDestinationMatcher destMatcher = new StorageDestinationMatcher(storageMatcher);
        assertThat(destMatcher.getStorageMatcher()).isEqualTo(storageMatcher);
        assertThat(destMatcher.describeContents()).isEqualTo(0);
        assertThat(StorageDestinationMatcher.CREATOR.newArray(3).length).isEqualTo(3);
    }

    @Test
    public void testStorageDestinationMatcher_validPortableStorage() {
        StorageMatcher storageMatcher = new PortableStorageMatcher();
        StorageDestinationMatcher destMatcher = new StorageDestinationMatcher(storageMatcher);
        assertThat(destMatcher.getStorageMatcher()).isEqualTo(storageMatcher);
    }

    @Test
    public void testStorageDestinationMatcher_invalidStorageMatcherInstance_throws() {
        StorageMatcher anonymousMatcher = new StorageMatcher() {};
        assertThrows(
                IllegalArgumentException.class,
                () -> new StorageDestinationMatcher(anonymousMatcher));
    }

    @Test
    public void testStorageDestinationMatcher_nullStorageMatcher_throws() {
        assertThrows(IllegalArgumentException.class, () -> new StorageDestinationMatcher(null));
    }

    @Test
    public void testStorageDestinationMatcher_parceling() {
        StorageDestinationMatcher original =
                new StorageDestinationMatcher(
                        new SharedStorageMatcher(
                                new int[] {DestinationMatcher.USER_AFFILIATED_STATE_AFFILIATED}));
        StorageDestinationMatcher parceled =
                parcelAndUnparcel(original, StorageDestinationMatcher.CREATOR);
        assertThat(original).isEqualTo(parceled);
    }

    @Test
    public void testStorageDestinationMatcher_polymorphicParceling() {
        DestinationMatcher original = new StorageDestinationMatcher(new PortableStorageMatcher());
        Parcel parcel = Parcel.obtain();
        try {
            parcel.writeParcelable((Parcelable) original, 0);
            parcel.setDataPosition(0);

            DestinationMatcher parceled =
                    parcel.readParcelable(
                            DestinationMatcher.class.getClassLoader(), DestinationMatcher.class);

            assertThat(parceled).isEqualTo(original);
            assertThat(parceled).isInstanceOf(StorageDestinationMatcher.class);
        } finally {
            parcel.recycle();
        }
    }

    @Test
    public void testEnforcementAction_allow_valid() {
        EnforcementAction enforcement1 =
                new EnforcementAction(
                        EnforcementAction.VERDICT_ALLOWED, /* reportingEnabled= */ false);
        assertThat(enforcement1.getVerdict()).isEqualTo(EnforcementAction.VERDICT_ALLOWED);
        assertThat(enforcement1.isReportingEnabled()).isFalse();
        assertThat(enforcement1.describeContents()).isEqualTo(0);
        assertThat(enforcement1.toString())
                .isEqualTo("EnforcementAction {mVerdict=1, mReportingEnabled=false}");

        EnforcementAction enforcement2 =
                new EnforcementAction(
                        EnforcementAction.VERDICT_ALLOWED, /* reportingEnabled= */ false);
        assertThat(enforcement1).isEqualTo(enforcement2);
        assertThat(enforcement1.hashCode()).isEqualTo(enforcement2.hashCode());
    }

    @Test
    public void testEnforcementAction_redacted_valid() {
        EnforcementAction enforcement1 =
                new EnforcementAction(
                        EnforcementAction.VERDICT_REDACTED, /* reportingEnabled= */ true);
        assertThat(enforcement1.getVerdict()).isEqualTo(EnforcementAction.VERDICT_REDACTED);
        assertThat(enforcement1.isReportingEnabled()).isTrue();
        assertThat(enforcement1.describeContents()).isEqualTo(0);
        assertThat(enforcement1.toString())
                .isEqualTo("EnforcementAction {mVerdict=3, mReportingEnabled=true}");

        EnforcementAction enforcement2 =
                new EnforcementAction(
                        EnforcementAction.VERDICT_REDACTED, /* reportingEnabled= */ true);
        assertThat(enforcement1).isEqualTo(enforcement2);
        assertThat(enforcement1.hashCode()).isEqualTo(enforcement2.hashCode());
    }

    @Test
    public void testEnforcementAction_blocked_valid() {
        EnforcementAction enforcement1 =
                new EnforcementAction(
                        EnforcementAction.VERDICT_BLOCKED, /* reportingEnabled= */ true);
        assertThat(enforcement1.getVerdict()).isEqualTo(EnforcementAction.VERDICT_BLOCKED);
        assertThat(enforcement1.isReportingEnabled()).isTrue();
        assertThat(enforcement1.describeContents()).isEqualTo(0);
        assertThat(enforcement1.toString())
                .isEqualTo("EnforcementAction {mVerdict=2, mReportingEnabled=true}");

        EnforcementAction enforcement2 =
                new EnforcementAction(
                        EnforcementAction.VERDICT_BLOCKED, /* reportingEnabled= */ true);
        assertThat(enforcement1).isEqualTo(enforcement2);
        assertThat(enforcement1.hashCode()).isEqualTo(enforcement2.hashCode());
    }

    @Test
    public void testEnforcementAction_invalidVerdict_throws() {
        assertThrows(
                IllegalArgumentException.class,
                () -> new EnforcementAction(-1, /* reportingEnabled= */ true));
    }

    @Test
    public void testEnforcementAction_parceling() {
        EnforcementAction original =
                new EnforcementAction(
                        EnforcementAction.VERDICT_BLOCKED, /* reportingEnabled= */ true);
        EnforcementAction parceled = parcelAndUnparcel(original, EnforcementAction.CREATOR);
        assertThat(original).isEqualTo(parceled);
    }

    @Test
    public void testEnforcementAction_getRestrictivenessScore() {
        EnforcementAction allowWithoutReporting =
                new EnforcementAction(
                        EnforcementAction.VERDICT_ALLOWED, /* reportingEnabled= */ false);
        EnforcementAction allowWithReporting =
                new EnforcementAction(
                        EnforcementAction.VERDICT_ALLOWED, /* reportingEnabled= */ true);
        EnforcementAction redactWithoutReporting =
                new EnforcementAction(
                        EnforcementAction.VERDICT_REDACTED, /* reportingEnabled= */ false);
        EnforcementAction redactWithReporting =
                new EnforcementAction(
                        EnforcementAction.VERDICT_REDACTED, /* reportingEnabled= */ true);
        EnforcementAction blockWithoutReporting =
                new EnforcementAction(
                        EnforcementAction.VERDICT_BLOCKED, /* reportingEnabled= */ false);
        EnforcementAction blockWithReporting =
                new EnforcementAction(
                        EnforcementAction.VERDICT_BLOCKED, /* reportingEnabled= */ true);

        assertThat(allowWithoutReporting.getRestrictivenessScore())
                .isEqualTo(EnforcementAction.VERDICT_ALLOWED_PRIORITY);
        assertThat(allowWithReporting.getRestrictivenessScore())
                .isEqualTo(EnforcementAction.VERDICT_ALLOWED_PRIORITY + 100);
        assertThat(redactWithoutReporting.getRestrictivenessScore())
                .isEqualTo(EnforcementAction.VERDICT_REDACTED_PRIORITY);
        assertThat(redactWithReporting.getRestrictivenessScore())
                .isEqualTo(EnforcementAction.VERDICT_REDACTED_PRIORITY + 100);
        assertThat(blockWithoutReporting.getRestrictivenessScore())
                .isEqualTo(EnforcementAction.VERDICT_BLOCKED_PRIORITY);
        assertThat(blockWithReporting.getRestrictivenessScore())
                .isEqualTo(EnforcementAction.VERDICT_BLOCKED_PRIORITY + 100);

        assertThat(allowWithReporting.getRestrictivenessScore())
                .isGreaterThan(allowWithoutReporting.getRestrictivenessScore());
        assertThat(redactWithoutReporting.getRestrictivenessScore())
                .isGreaterThan(allowWithReporting.getRestrictivenessScore());
        assertThat(redactWithReporting.getRestrictivenessScore())
                .isGreaterThan(redactWithoutReporting.getRestrictivenessScore());
        assertThat(blockWithoutReporting.getRestrictivenessScore())
                .isGreaterThan(redactWithReporting.getRestrictivenessScore());
        assertThat(blockWithReporting.getRestrictivenessScore())
                .isGreaterThan(blockWithoutReporting.getRestrictivenessScore());
    }

    @Test
    public void testSourceMatcher_polymorphicParceling() {
        SourceMatcher original =
                new AppSourceMatcher(new AppMatcher(Arrays.asList(PACKAGE_1, PACKAGE_2)));
        Parcel parcel = Parcel.obtain();
        try {
            parcel.writeParcelable((Parcelable) original, 0);
            parcel.setDataPosition(0);

            SourceMatcher parceled =
                    parcel.readParcelable(
                            SourceMatcher.class.getClassLoader(), SourceMatcher.class);

            assertThat(parceled).isEqualTo(original);
            assertThat(parceled).isInstanceOf(AppSourceMatcher.class);
        } finally {
            parcel.recycle();
        }
    }

    @Test
    public void testTransferAction_dataTransfer_valid() {
        TransferAction action1 = new TransferAction(TransferAction.ACTION_TYPE_DATA_TRANSFER);
        assertThat(action1.getActionType()).isEqualTo(TransferAction.ACTION_TYPE_DATA_TRANSFER);
        assertThat(action1.describeContents()).isEqualTo(0);
        assertThat(action1.toString()).isEqualTo("TransferAction {mActionType=1}");

        TransferAction action2 = new TransferAction(TransferAction.ACTION_TYPE_DATA_TRANSFER);
        assertThat(action1).isEqualTo(action2);
        assertThat(action1.hashCode()).isEqualTo(action2.hashCode());
    }

    @Test
    public void testTransferAction_screenCapture_valid() {
        TransferAction action1 = new TransferAction(TransferAction.ACTION_TYPE_SCREEN_CAPTURE);
        assertThat(action1.getActionType()).isEqualTo(TransferAction.ACTION_TYPE_SCREEN_CAPTURE);
        assertThat(action1.describeContents()).isEqualTo(0);
        assertThat(action1.toString()).isEqualTo("TransferAction {mActionType=2}");

        TransferAction action2 = new TransferAction(TransferAction.ACTION_TYPE_SCREEN_CAPTURE);
        assertThat(action1).isEqualTo(action2);
        assertThat(action1.hashCode()).isEqualTo(action2.hashCode());
    }

    @Test
    public void testTransferAction_print_valid() {
        TransferAction action1 = new TransferAction(TransferAction.ACTION_TYPE_PRINT);
        assertThat(action1.getActionType()).isEqualTo(TransferAction.ACTION_TYPE_PRINT);
        assertThat(action1.describeContents()).isEqualTo(0);
        assertThat(action1.toString()).isEqualTo("TransferAction {mActionType=3}");

        TransferAction action2 = new TransferAction(TransferAction.ACTION_TYPE_PRINT);
        assertThat(action1).isEqualTo(action2);
        assertThat(action1.hashCode()).isEqualTo(action2.hashCode());
    }

    @Test
    public void testTransferAction_invalidActionType_throws() {
        assertThrows(IllegalArgumentException.class, () -> new TransferAction(-1));
    }

    @Test
    public void testTransferAction_parceling() {
        TransferAction original = new TransferAction(TransferAction.ACTION_TYPE_DATA_TRANSFER);
        TransferAction parceled = parcelAndUnparcel(original, TransferAction.CREATOR);
        assertThat(original).isEqualTo(parceled);
    }

    @Test
    public void testTransferActionMatcher_valid() {
        TransferAction action1 = new TransferAction(TransferAction.ACTION_TYPE_DATA_TRANSFER);
        TransferAction action2 = new TransferAction(TransferAction.ACTION_TYPE_SCREEN_CAPTURE);
        List<TransferAction> actions = Arrays.asList(action1, action2);
        TransferActionMatcher matcher1 = new TransferActionMatcher(actions);
        assertThat(matcher1.getTransferActions()).isEqualTo(actions);
        assertThat(matcher1.describeContents()).isEqualTo(0);
        assertThat(matcher1.toString())
                .isEqualTo("TransferActionMatcher {mTransferActions=" + actions + "}");

        TransferActionMatcher matcher2 = new TransferActionMatcher(actions);
        assertThat(matcher1).isEqualTo(matcher2);
        assertThat(matcher1.hashCode()).isEqualTo(matcher2.hashCode());
    }

    @Test
    public void testTransferActionMatcher_nullTransferActions_throws() {
        assertThrows(NullPointerException.class, () -> new TransferActionMatcher(null));
    }

    @Test
    public void testTransferActionMatcher_parceling() {
        TransferAction action = new TransferAction(TransferAction.ACTION_TYPE_DATA_TRANSFER);
        TransferActionMatcher original = new TransferActionMatcher(Arrays.asList(action));
        TransferActionMatcher parceled = parcelAndUnparcel(original, TransferActionMatcher.CREATOR);
        assertThat(original).isEqualTo(parceled);
    }

    @Test
    public void testDataLeakPreventionRule_valid() {
        SourceMatcher sourceMatcher =
                new AppSourceMatcher(new AppMatcher(Arrays.asList(PACKAGE_1)));
        DestinationMatcher destMatcher =
                new AppDestinationMatcher(new int[0], new AppMatcher(Arrays.asList(PACKAGE_2)));
        TransferAction transferAction =
                new TransferAction(TransferAction.ACTION_TYPE_DATA_TRANSFER);
        TransferActionMatcher transferActionMatcher =
                new TransferActionMatcher(Arrays.asList(transferAction));
        EnforcementAction enforcement =
                new EnforcementAction(
                        EnforcementAction.VERDICT_BLOCKED, /* reportingEnabled= */ true);

        DataLeakPreventionRule rule1 =
                new DataLeakPreventionRule.Builder(RULE_ID, enforcement)
                        .setSourceMatcher(sourceMatcher)
                        .setDestinationMatcher(destMatcher)
                        .setTransferActionMatcher(transferActionMatcher)
                        .build();

        assertThat(rule1.getRuleId()).isEqualTo(RULE_ID);
        assertThat(rule1.getSourceMatcher()).isEqualTo(sourceMatcher);
        assertThat(rule1.getDestinationMatcher()).isEqualTo(destMatcher);
        assertThat(rule1.getTransferActionMatcher()).isEqualTo(transferActionMatcher);
        assertThat(rule1.getEnforcementAction()).isEqualTo(enforcement);
        assertThat(rule1.describeContents()).isEqualTo(0);
        assertThat(rule1.toString())
                .isEqualTo(
                        "DataLeakPreventionRule {mRuleId=rule_id, mSourceMatcher=AppSourceMatcher"
                                + " {mAppMatcher=AppMatcher {mPackageNames=[com.example.app1]}},"
                                + " mDestinationMatcher=AppDestinationMatcher"
                                + " {mUserAffiliatedStates=[], mAppMatcher=AppMatcher"
                                + " {mPackageNames=[com.example.app2]}},"
                                + " mTransferActionMatcher=TransferActionMatcher"
                                + " {mTransferActions=[TransferAction {mActionType=1}]},"
                                + " mEnforcement=EnforcementAction {mVerdict=2,"
                                + " mReportingEnabled=true}}");

        DataLeakPreventionRule rule2 =
                new DataLeakPreventionRule.Builder(RULE_ID, enforcement)
                        .setSourceMatcher(sourceMatcher)
                        .setDestinationMatcher(destMatcher)
                        .setTransferActionMatcher(transferActionMatcher)
                        .build();
        assertThat(rule1).isEqualTo(rule2);
        assertThat(rule1.hashCode()).isEqualTo(rule2.hashCode());
    }

    @Test
    public void testDataLeakPreventionRule_valid_storageDestinationMatcher_sharedStorage() {
        SourceMatcher sourceMatcher =
                new AppSourceMatcher(new AppMatcher(Arrays.asList(PACKAGE_1)));
        DestinationMatcher destMatcher =
                new StorageDestinationMatcher(
                        new SharedStorageMatcher(
                                new int[] {DestinationMatcher.USER_AFFILIATED_STATE_AFFILIATED}));
        TransferAction transferAction =
                new TransferAction(TransferAction.ACTION_TYPE_DATA_TRANSFER);
        TransferActionMatcher transferActionMatcher =
                new TransferActionMatcher(Arrays.asList(transferAction));
        EnforcementAction enforcement =
                new EnforcementAction(
                        EnforcementAction.VERDICT_BLOCKED, /* reportingEnabled= */ true);

        DataLeakPreventionRule rule =
                new DataLeakPreventionRule.Builder(RULE_ID, enforcement)
                        .setSourceMatcher(sourceMatcher)
                        .setDestinationMatcher(destMatcher)
                        .setTransferActionMatcher(transferActionMatcher)
                        .build();

        assertThat(rule.getRuleId()).isEqualTo(RULE_ID);
        assertThat(rule.getSourceMatcher()).isEqualTo(sourceMatcher);
        assertThat(rule.getDestinationMatcher()).isEqualTo(destMatcher);
        assertThat(rule.getTransferActionMatcher()).isEqualTo(transferActionMatcher);
        assertThat(rule.getEnforcementAction()).isEqualTo(enforcement);
    }

    @Test
    public void testDataLeakPreventionRule_valid_emptySourceMatcher() {
        EnforcementAction enforcement =
                new EnforcementAction(
                        EnforcementAction.VERDICT_BLOCKED, /* reportingEnabled= */ true);
        SourceMatcher sourceMatcher = new AppSourceMatcher(new AppMatcher(Collections.emptyList()));

        DataLeakPreventionRule rule =
                new DataLeakPreventionRule.Builder(RULE_ID, enforcement)
                        .setSourceMatcher(sourceMatcher)
                        .build();

        assertThat(((AppSourceMatcher) rule.getSourceMatcher()).getAppMatcher().getPackageNames())
                .isEmpty();
    }

    @Test
    public void testDataLeakPreventionRule_valid_nullSourceMatcher() {
        EnforcementAction enforcement =
                new EnforcementAction(
                        EnforcementAction.VERDICT_BLOCKED, /* reportingEnabled= */ true);

        DataLeakPreventionRule rule =
                new DataLeakPreventionRule.Builder(RULE_ID, enforcement).build();

        assertThat(rule.getSourceMatcher()).isNull();
    }

    @Test
    public void testDataLeakPreventionRule_valid_storageDestinationMatcher_portableStorage() {
        SourceMatcher sourceMatcher =
                new AppSourceMatcher(new AppMatcher(Arrays.asList(PACKAGE_1)));
        DestinationMatcher destMatcher =
                new StorageDestinationMatcher(new PortableStorageMatcher());
        TransferAction transferAction =
                new TransferAction(TransferAction.ACTION_TYPE_DATA_TRANSFER);
        TransferActionMatcher transferActionMatcher =
                new TransferActionMatcher(Arrays.asList(transferAction));
        EnforcementAction enforcement =
                new EnforcementAction(
                        EnforcementAction.VERDICT_BLOCKED, /* reportingEnabled= */ true);

        DataLeakPreventionRule rule =
                new DataLeakPreventionRule.Builder(RULE_ID, enforcement)
                        .setSourceMatcher(sourceMatcher)
                        .setDestinationMatcher(destMatcher)
                        .setTransferActionMatcher(transferActionMatcher)
                        .build();

        assertThat(rule.getRuleId()).isEqualTo(RULE_ID);
        assertThat(rule.getSourceMatcher()).isEqualTo(sourceMatcher);
        assertThat(rule.getDestinationMatcher()).isEqualTo(destMatcher);
        assertThat(rule.getTransferActionMatcher()).isEqualTo(transferActionMatcher);
        assertThat(rule.getEnforcementAction()).isEqualTo(enforcement);
    }

    @Test
    public void testDataLeakPreventionRule_invalidSourceMatcher_throws() {
        EnforcementAction enforcement =
                new EnforcementAction(
                        EnforcementAction.VERDICT_BLOCKED, /* reportingEnabled= */ true);
        SourceMatcher customSourceMatcher = new CustomSourceMatcher();

        IllegalArgumentException e =
                assertThrows(
                        IllegalArgumentException.class,
                        () ->
                                new DataLeakPreventionRule.Builder(RULE_ID, enforcement)
                                        .setSourceMatcher(customSourceMatcher));
        assertThat(e)
                .hasMessageThat()
                .contains("sourceMatcher must be an instance of AppSourceMatcher");
    }

    @Test
    public void testDataLeakPreventionRule_valid_emptyDestinationMatcher() {
        EnforcementAction enforcement =
                new EnforcementAction(
                        EnforcementAction.VERDICT_BLOCKED, /* reportingEnabled= */ true);
        DestinationMatcher destMatcher =
                new AppDestinationMatcher(new int[0], new AppMatcher(Collections.emptyList()));
        DataLeakPreventionRule rule =
                new DataLeakPreventionRule.Builder(RULE_ID, enforcement)
                        .setDestinationMatcher(destMatcher)
                        .build();
        assertThat(
                        ((AppDestinationMatcher) rule.getDestinationMatcher())
                                .getAppMatcher()
                                .getPackageNames())
                .isEmpty();
    }

    @Test
    public void testDataLeakPreventionRule_valid_nullDestinationMatcher() {
        EnforcementAction enforcement =
                new EnforcementAction(
                        EnforcementAction.VERDICT_BLOCKED, /* reportingEnabled= */ true);
        DataLeakPreventionRule rule =
                new DataLeakPreventionRule.Builder(RULE_ID, enforcement).build();

        assertThat(rule.getDestinationMatcher()).isNull();
    }

    @Test
    public void testDataLeakPreventionRule_invalidDestinationMatcher_throws() {
        EnforcementAction enforcement =
                new EnforcementAction(
                        EnforcementAction.VERDICT_BLOCKED, /* reportingEnabled= */ true);
        DestinationMatcher customDestMatcher = new CustomDestinationMatcher();

        IllegalArgumentException e =
                assertThrows(
                        IllegalArgumentException.class,
                        () ->
                                new DataLeakPreventionRule.Builder(RULE_ID, enforcement)
                                        .setDestinationMatcher(customDestMatcher));
        assertThat(e)
                .hasMessageThat()
                .contains(
                        "destinationMatcher must be an instance of either AppDestinationMatcher or"
                                + " StorageDestinationMatcher");
    }

    @Test
    public void testDataLeakPreventionRule_valid_emptyTransferActionMatcher() {
        EnforcementAction enforcement =
                new EnforcementAction(
                        EnforcementAction.VERDICT_BLOCKED, /* reportingEnabled= */ true);
        TransferActionMatcher transferActionMatcher =
                new TransferActionMatcher(Collections.emptyList());

        DataLeakPreventionRule rule =
                new DataLeakPreventionRule.Builder(RULE_ID, enforcement)
                        .setTransferActionMatcher(transferActionMatcher)
                        .build();

        assertThat(rule.getTransferActionMatcher().getTransferActions()).isEmpty();
    }

    @Test
    public void testDataLeakPreventionRule_valid_nullTransferActionMatcher() {
        EnforcementAction enforcement =
                new EnforcementAction(
                        EnforcementAction.VERDICT_BLOCKED, /* reportingEnabled= */ true);

        DataLeakPreventionRule rule =
                new DataLeakPreventionRule.Builder(RULE_ID, enforcement).build();

        assertThat(rule.getTransferActionMatcher()).isNull();
    }

    @Test
    public void testDataLeakPreventionRule_redactWithScreenCapture_valid() {
        EnforcementAction redactAction =
                new EnforcementAction(
                        EnforcementAction.VERDICT_REDACTED, /* reportingEnabled= */ true);
        TransferActionMatcher screenCaptureMatcher =
                new TransferActionMatcher(
                        Arrays.asList(
                                new TransferAction(TransferAction.ACTION_TYPE_SCREEN_CAPTURE)));

        DataLeakPreventionRule rule =
                new DataLeakPreventionRule.Builder(RULE_ID, redactAction)
                        .setTransferActionMatcher(screenCaptureMatcher)
                        .build();

        assertThat(rule.getRuleId()).isEqualTo(RULE_ID);
        assertThat(rule.getEnforcementAction()).isEqualTo(redactAction);
        assertThat(rule.getTransferActionMatcher()).isEqualTo(screenCaptureMatcher);
    }

    @Test
    public void testDataLeakPreventionRule_redactWithDataTransfer_throws() {
        EnforcementAction redactAction =
                new EnforcementAction(
                        EnforcementAction.VERDICT_REDACTED, /* reportingEnabled= */ true);
        TransferActionMatcher dataTransferMatcher =
                new TransferActionMatcher(
                        Arrays.asList(
                                new TransferAction(TransferAction.ACTION_TYPE_DATA_TRANSFER)));

        assertThrows(
                IllegalArgumentException.class,
                () ->
                        new DataLeakPreventionRule.Builder(RULE_ID, redactAction)
                                .setTransferActionMatcher(dataTransferMatcher)
                                .build());
    }

    @Test
    public void testDataLeakPreventionRule_redactWithMixedActions_throws() {
        EnforcementAction redactAction =
                new EnforcementAction(
                        EnforcementAction.VERDICT_REDACTED, /* reportingEnabled= */ true);
        TransferActionMatcher mixedMatcher =
                new TransferActionMatcher(
                        Arrays.asList(
                                new TransferAction(TransferAction.ACTION_TYPE_SCREEN_CAPTURE),
                                new TransferAction(TransferAction.ACTION_TYPE_DATA_TRANSFER)));

        assertThrows(
                IllegalArgumentException.class,
                () ->
                        new DataLeakPreventionRule.Builder(RULE_ID, redactAction)
                                .setTransferActionMatcher(mixedMatcher)
                                .build());
    }

    @Test
    public void testDataLeakPreventionRule_redactWithNullTransferActionMatcher_throws() {
        EnforcementAction redactAction =
                new EnforcementAction(
                        EnforcementAction.VERDICT_REDACTED, /* reportingEnabled= */ true);

        assertThrows(
                IllegalArgumentException.class,
                () ->
                        new DataLeakPreventionRule.Builder(RULE_ID, redactAction)
                                .setTransferActionMatcher(null) // TransferActionMatcher is null
                                .build());
    }

    @Test
    public void testDataLeakPreventionRule_redactWithEmptyTransferActionMatcher_throws() {
        EnforcementAction redactAction =
                new EnforcementAction(
                        EnforcementAction.VERDICT_REDACTED, /* reportingEnabled= */ true);
        TransferActionMatcher emptyMatcher = new TransferActionMatcher(Collections.emptyList());

        assertThrows(
                IllegalArgumentException.class,
                () ->
                        new DataLeakPreventionRule.Builder(RULE_ID, redactAction)
                                .setTransferActionMatcher(
                                        emptyMatcher) // TransferActionMatcher is empty
                                .build());
    }

    @Test
    public void testDataLeakPreventionRule_emptyRuleId_throws() {
        EnforcementAction enforcement =
                new EnforcementAction(
                        EnforcementAction.VERDICT_BLOCKED, /* reportingEnabled= */ true);
        IllegalArgumentException e =
                assertThrows(
                        IllegalArgumentException.class,
                        () -> new DataLeakPreventionRule.Builder("", enforcement));
        assertThat(e).hasMessageThat().contains("ruleId cannot be empty");
    }

    @Test
    public void testDataLeakPreventionRule_nullRuleId_throws() {
        EnforcementAction enforcement =
                new EnforcementAction(
                        EnforcementAction.VERDICT_BLOCKED, /* reportingEnabled= */ true);

        NullPointerException e =
                assertThrows(
                        NullPointerException.class,
                        () -> new DataLeakPreventionRule.Builder(null, enforcement));
        assertThat(e).hasMessageThat().contains("ruleId cannot be null");
    }

    @Test
    public void testDataLeakPreventionRule_nullEnforcementAction_throws() {
        NullPointerException e =
                assertThrows(
                        NullPointerException.class,
                        () -> new DataLeakPreventionRule.Builder(RULE_ID, null));
        assertThat(e).hasMessageThat().contains("enforcementAction cannot be null");
    }

    @Test
    public void testDataLeakPreventionRule_parceling() {
        DataLeakPreventionRule original = createDefaultAppMatchingRule();
        DataLeakPreventionRule parceled =
                parcelAndUnparcel(original, DataLeakPreventionRule.CREATOR);
        assertThat(original).isEqualTo(parceled);
    }

    @Test
    public void testDataLeakPreventionRules_valid() {
        DataLeakPreventionRule rule = createDefaultAppMatchingRule();
        DataLeakPreventionRules policy1 = new DataLeakPreventionRules(Arrays.asList(rule));
        assertThat(policy1.getRules()).containsExactly(rule);
        assertThat(policy1.describeContents()).isEqualTo(0);
        assertThat(policy1.toString())
                .isEqualTo(
                        "DataLeakPreventionRules {mRules=[DataLeakPreventionRule"
                                + " {mRuleId=rule_id, mSourceMatcher=AppSourceMatcher"
                                + " {mAppMatcher=AppMatcher {mPackageNames=[com.example.app1]}},"
                                + " mDestinationMatcher=AppDestinationMatcher"
                                + " {mUserAffiliatedStates=[], mAppMatcher=AppMatcher"
                                + " {mPackageNames=[com.example.app2]}},"
                                + " mTransferActionMatcher=TransferActionMatcher"
                                + " {mTransferActions=[TransferAction {mActionType=1}]},"
                                + " mEnforcement=EnforcementAction {mVerdict=2,"
                                + " mReportingEnabled=true}}]}");

        DataLeakPreventionRules policy2 = new DataLeakPreventionRules(Arrays.asList(rule));
        assertThat(policy1).isEqualTo(policy2);
        assertThat(policy1.hashCode()).isEqualTo(policy2.hashCode());
    }

    @Test
    public void testDataLeakPreventionRules_parceling() {
        DataLeakPreventionRules original =
                new DataLeakPreventionRules(Arrays.asList(createDefaultAppMatchingRule()));
        DataLeakPreventionRules parceled =
                parcelAndUnparcel(original, DataLeakPreventionRules.CREATOR);
        assertThat(original).isEqualTo(parceled);
    }

    @Test
    public void testDataLeakPreventionRulesPolicyValue_valid() {
        DataLeakPreventionRules policy =
                new DataLeakPreventionRules(Arrays.asList(createDefaultAppMatchingRule()));
        DataLeakPreventionRulesPolicyValue policyValue1 =
                new DataLeakPreventionRulesPolicyValue(policy);
        assertThat(policyValue1.getValue()).isEqualTo(policy);
        assertThat(policyValue1.describeContents()).isEqualTo(0);
        assertThat(policyValue1.toString())
                .isEqualTo(
                        "DataLeakPreventionRulesPolicyValue {mValue=DataLeakPreventionRules {"
                                + "mRules=[DataLeakPreventionRule {mRuleId=rule_id,"
                                + " mSourceMatcher=AppSourceMatcher {mAppMatcher=AppMatcher"
                                + " {mPackageNames=[com.example.app1]}},"
                                + " mDestinationMatcher=AppDestinationMatcher"
                                + " {mUserAffiliatedStates=[], mAppMatcher=AppMatcher"
                                + " {mPackageNames=[com.example.app2]}},"
                                + " mTransferActionMatcher=TransferActionMatcher"
                                + " {mTransferActions=[TransferAction {mActionType=1}]},"
                                + " mEnforcement=EnforcementAction {mVerdict=2,"
                                + " mReportingEnabled=true}}]}}");

        DataLeakPreventionRulesPolicyValue policyValue2 =
                new DataLeakPreventionRulesPolicyValue(policy);
        assertThat(policyValue1).isEqualTo(policyValue2);
        assertThat(policyValue1.hashCode()).isEqualTo(policyValue2.hashCode());
    }

    @Test
    public void testDataLeakPreventionRulesPolicyValue_nullPolicy_throws() {
        assertThrows(
                NullPointerException.class, () -> new DataLeakPreventionRulesPolicyValue(null));
    }

    @Test
    public void testDataLeakPreventionRulesPolicyValue_parceling() {
        DataLeakPreventionRulesPolicyValue original =
                new DataLeakPreventionRulesPolicyValue(
                        new DataLeakPreventionRules(Arrays.asList(createDefaultAppMatchingRule())));
        DataLeakPreventionRulesPolicyValue parceled =
                parcelAndUnparcel(original, DataLeakPreventionRulesPolicyValue.CREATOR);
        assertThat(original).isEqualTo(parceled);
    }

    @Test
    public void testDataLeakPreventionVerdictAllow_toString() {
        DataLeakPreventionVerdictAllow verdict = new DataLeakPreventionVerdictAllow();
        assertThat(verdict.toString()).isEqualTo("DataLeakPreventionVerdictAllow{}");
    }

    @Test
    public void testDataLeakPreventionVerdictBlock_toString() {
        DataLeakPreventionVerdictBlock verdict = new DataLeakPreventionVerdictBlock();
        assertThat(verdict.toString()).isEqualTo("DataLeakPreventionVerdictBlock{}");
    }

    @Test
    public void testDataLeakPreventionVerdictRedact_valid() {
        Set<Integer> uids = Set.of(10001, 10002);
        DataLeakPreventionVerdictRedact verdict = new DataLeakPreventionVerdictRedact(uids);
        assertThat(verdict.getRedactAppUids()).isEqualTo(uids);

        DataLeakPreventionVerdictRedact verdict2 = new DataLeakPreventionVerdictRedact(uids);
        assertThat(verdict).isEqualTo(verdict2);
        assertThat(verdict.hashCode()).isEqualTo(verdict2.hashCode());
    }

    @Test
    public void testDataLeakPreventionVerdictRedact_constructWithArray() {
        int[] uids = new int[] {10001, 10002};
        DataLeakPreventionVerdictRedact verdict = new DataLeakPreventionVerdictRedact(uids);
        assertThat(verdict.getRedactAppUids()).containsExactly(10001, 10002);
    }

    @Test
    public void testDataLeakPreventionVerdictRedact_constructWithList() {
        List<Integer> uids = Arrays.asList(10001, 10002);
        DataLeakPreventionVerdictRedact verdict = new DataLeakPreventionVerdictRedact(uids);
        assertThat(verdict.getRedactAppUids()).containsExactly(10001, 10002);
    }

    @Test
    public void testDataLeakPreventionVerdictRedact_toString() {
        DataLeakPreventionVerdictRedact verdict = new DataLeakPreventionVerdictRedact(Set.of(1));
        assertThat(verdict.toString())
                .isEqualTo("DataLeakPreventionVerdictRedact{redactAppUids={1}}");
    }

    @Test
    public void testDataLeakPreventionVerdictTransport_valid() {
        DataLeakPreventionVerdict allow = new DataLeakPreventionVerdictAllow();
        DataLeakPreventionVerdictTransport tAllow = new DataLeakPreventionVerdictTransport(allow);
        assertThat(tAllow.getVerdict()).isEqualTo(allow);

        DataLeakPreventionVerdict block = new DataLeakPreventionVerdictBlock();
        DataLeakPreventionVerdictTransport tBlock = new DataLeakPreventionVerdictTransport(block);
        assertThat(tBlock.getVerdict()).isEqualTo(block);

        DataLeakPreventionVerdict redact = new DataLeakPreventionVerdictRedact(Set.of(1, 2));
        DataLeakPreventionVerdictTransport tRedact = new DataLeakPreventionVerdictTransport(redact);
        assertThat(tRedact.getVerdict()).isEqualTo(redact);
    }

    @Test
    public void testDataLeakPreventionVerdictTransport_invalidVerdict_throws() {
        DataLeakPreventionVerdict unknownVerdict = new DataLeakPreventionVerdict() {};
        assertThrows(
                IllegalArgumentException.class,
                () -> new DataLeakPreventionVerdictTransport(unknownVerdict));
    }

    @Test
    public void testDataLeakPreventionVerdictTransport_nullVerdict_throws() {
        assertThrows(
                NullPointerException.class, () -> new DataLeakPreventionVerdictTransport(null));
    }

    @Test
    public void testDataLeakPreventionVerdictTransport_parceling() {
        DataLeakPreventionVerdict allow = new DataLeakPreventionVerdictAllow();
        DataLeakPreventionVerdictTransport tAllow = new DataLeakPreventionVerdictTransport(allow);
        DataLeakPreventionVerdictTransport pAllow =
                parcelAndUnparcel(tAllow, DataLeakPreventionVerdictTransport.CREATOR);
        assertThat(pAllow.getVerdict()).isInstanceOf(DataLeakPreventionVerdictAllow.class);

        DataLeakPreventionVerdict block = new DataLeakPreventionVerdictBlock();
        DataLeakPreventionVerdictTransport tBlock = new DataLeakPreventionVerdictTransport(block);
        DataLeakPreventionVerdictTransport pBlock =
                parcelAndUnparcel(tBlock, DataLeakPreventionVerdictTransport.CREATOR);
        assertThat(pBlock.getVerdict()).isInstanceOf(DataLeakPreventionVerdictBlock.class);

        Set<Integer> uids = Set.of(10001, 10002);
        DataLeakPreventionVerdict redact = new DataLeakPreventionVerdictRedact(uids);
        DataLeakPreventionVerdictTransport tRedact = new DataLeakPreventionVerdictTransport(redact);
        DataLeakPreventionVerdictTransport pRedact =
                parcelAndUnparcel(tRedact, DataLeakPreventionVerdictTransport.CREATOR);
        assertThat(pRedact.getVerdict()).isInstanceOf(DataLeakPreventionVerdictRedact.class);
        assertThat(((DataLeakPreventionVerdictRedact) pRedact.getVerdict()).getRedactAppUids())
                .containsExactly(10001, 10002);
    }

    @Test
    public void testDataLeakPreventionVerdictTransport_equalsAndHashCode() {
        DataLeakPreventionVerdict allow = new DataLeakPreventionVerdictAllow();
        DataLeakPreventionVerdictTransport t1 = new DataLeakPreventionVerdictTransport(allow);
        DataLeakPreventionVerdictTransport t2 = new DataLeakPreventionVerdictTransport(allow);
        assertThat(t1).isEqualTo(t2);
        assertThat(t1.hashCode()).isEqualTo(t2.hashCode());
        assertThat(t1.toString()).contains("DataLeakPreventionVerdictTransport");
    }

    @Test
    public void testDataLeakPreventionVerdictTransport_describeContents() {
        DataLeakPreventionVerdictTransport t =
                new DataLeakPreventionVerdictTransport(new DataLeakPreventionVerdictAllow());
        assertThat(t.describeContents()).isEqualTo(0);
    }

    @Test
    public void testDataLeakPreventionVerdictTransport_newArray() {
        DataLeakPreventionVerdictTransport[] array =
                DataLeakPreventionVerdictTransport.CREATOR.newArray(5);
        assertThat(array.length).isEqualTo(5);
    }

    @Test
    public void testDataLeakPreventionVerdictAllow_creatorParceling() {
        DataLeakPreventionVerdictAllow original = new DataLeakPreventionVerdictAllow();
        DataLeakPreventionVerdictAllow parceled =
                parcelAndUnparcel(original, DataLeakPreventionVerdictAllow.CREATOR);
        assertThat(parceled).isEqualTo(original);
    }

    @Test
    public void testDataLeakPreventionVerdictAllow_equalsAndHashCode() {
        DataLeakPreventionVerdictAllow v1 = new DataLeakPreventionVerdictAllow();
        DataLeakPreventionVerdictAllow v2 = new DataLeakPreventionVerdictAllow();
        assertThat(v1).isEqualTo(v2);
        assertThat(v1.hashCode()).isEqualTo(v2.hashCode());
    }

    @Test
    public void testDataLeakPreventionVerdictAllow_describeContents() {
        assertThat(new DataLeakPreventionVerdictAllow().describeContents()).isEqualTo(0);
    }

    @Test
    public void testDataLeakPreventionVerdictAllow_newArray() {
        DataLeakPreventionVerdictAllow[] array = DataLeakPreventionVerdictAllow.CREATOR.newArray(5);
        assertThat(array.length).isEqualTo(5);
    }

    @Test
    public void testDataLeakPreventionVerdictBlock_creatorParceling() {
        DataLeakPreventionVerdictBlock original = new DataLeakPreventionVerdictBlock();
        DataLeakPreventionVerdictBlock parceled =
                parcelAndUnparcel(original, DataLeakPreventionVerdictBlock.CREATOR);
        assertThat(parceled).isEqualTo(original);
    }

    @Test
    public void testDataLeakPreventionVerdictBlock_equalsAndHashCode() {
        DataLeakPreventionVerdictBlock v1 = new DataLeakPreventionVerdictBlock();
        DataLeakPreventionVerdictBlock v2 = new DataLeakPreventionVerdictBlock();
        assertThat(v1).isEqualTo(v2);
        assertThat(v1.hashCode()).isEqualTo(v2.hashCode());
    }

    @Test
    public void testDataLeakPreventionVerdictBlock_describeContents() {
        assertThat(new DataLeakPreventionVerdictBlock().describeContents()).isEqualTo(0);
    }

    @Test
    public void testDataLeakPreventionVerdictBlock_newArray() {
        DataLeakPreventionVerdictBlock[] array = DataLeakPreventionVerdictBlock.CREATOR.newArray(5);
        assertThat(array.length).isEqualTo(5);
    }

    @Test
    public void testDataLeakPreventionVerdictRedact_creatorParceling() {
        Set<Integer> uids = Set.of(10001, 10002);
        DataLeakPreventionVerdictRedact original = new DataLeakPreventionVerdictRedact(uids);
        DataLeakPreventionVerdictRedact parceled =
                parcelAndUnparcel(original, DataLeakPreventionVerdictRedact.CREATOR);
        assertThat(parceled).isEqualTo(original);
    }

    @Test
    public void testDataLeakPreventionVerdictRedact_describeContents() {
        assertThat(new DataLeakPreventionVerdictRedact(Set.of(10001)).describeContents())
                .isEqualTo(0);
    }

    @Test
    public void testDataLeakPreventionVerdictRedact_newArray() {
        DataLeakPreventionVerdictRedact[] array =
                DataLeakPreventionVerdictRedact.CREATOR.newArray(5);
        assertThat(array.length).isEqualTo(5);
    }

    @Test
    public void testDataLeakPreventionVerdictRedact_nullConstructorArguments_throws() {
        assertThrows(
                NullPointerException.class,
                () -> new DataLeakPreventionVerdictRedact((Set<Integer>) null));
        assertThrows(
                NullPointerException.class,
                () -> new DataLeakPreventionVerdictRedact((int[]) null));
        assertThrows(
                NullPointerException.class,
                () -> new DataLeakPreventionVerdictRedact((List<Integer>) null));
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_DATA_LEAK_PREVENTION)
    public void testResolveMostRestrictive_firstNull_returnsSecond() {
        DataLeakPreventionRule rule2 =
                createRuleWithVerdict(
                        "rule_2", EnforcementAction.VERDICT_BLOCKED, /* reportingEnabled= */ true);
        assertThat(DataLeakPreventionRule.resolveMostRestrictive(null, rule2)).isEqualTo(rule2);
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_DATA_LEAK_PREVENTION)
    public void testResolveMostRestrictive_secondNull_returnsFirst() {
        DataLeakPreventionRule rule1 =
                createRuleWithVerdict(
                        "rule_1", EnforcementAction.VERDICT_BLOCKED, /* reportingEnabled= */ true);
        assertThat(DataLeakPreventionRule.resolveMostRestrictive(rule1, null)).isEqualTo(rule1);
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_DATA_LEAK_PREVENTION)
    public void testResolveMostRestrictive_blockedAndAllowed_returnsBlocked() {
        DataLeakPreventionRule blockedRule =
                createRuleWithVerdict(
                        "blocked_rule",
                        EnforcementAction.VERDICT_BLOCKED,
                        /* reportingEnabled= */ false);
        DataLeakPreventionRule allowedRule =
                createRuleWithVerdict(
                        "allowed_rule",
                        EnforcementAction.VERDICT_ALLOWED,
                        /* reportingEnabled= */ true);

        assertThat(DataLeakPreventionRule.resolveMostRestrictive(blockedRule, allowedRule))
                .isEqualTo(blockedRule);
        assertThat(DataLeakPreventionRule.resolveMostRestrictive(allowedRule, blockedRule))
                .isEqualTo(blockedRule);
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_DATA_LEAK_PREVENTION)
    public void testResolveMostRestrictive_blockedAndRedacted_returnsBlocked() {
        DataLeakPreventionRule blockedRule =
                createRuleWithVerdict(
                        "blocked_rule",
                        EnforcementAction.VERDICT_BLOCKED,
                        /* reportingEnabled= */ false);
        DataLeakPreventionRule redactedRule =
                createRuleWithVerdict(
                        "redacted_rule",
                        EnforcementAction.VERDICT_REDACTED,
                        /* reportingEnabled= */ true);

        assertThat(DataLeakPreventionRule.resolveMostRestrictive(blockedRule, redactedRule))
                .isEqualTo(blockedRule);
        assertThat(DataLeakPreventionRule.resolveMostRestrictive(redactedRule, blockedRule))
                .isEqualTo(blockedRule);
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_DATA_LEAK_PREVENTION)
    public void testResolveMostRestrictive_redactedAndAllowed_returnsRedacted() {
        DataLeakPreventionRule allowedNoReport =
                createRuleWithVerdict(
                        "allowed_no_report",
                        EnforcementAction.VERDICT_ALLOWED,
                        /* reportingEnabled= */ false);
        DataLeakPreventionRule redactedWithReport =
                createRuleWithVerdict(
                        "redacted_with_report",
                        EnforcementAction.VERDICT_REDACTED,
                        /* reportingEnabled= */ true);
        DataLeakPreventionRule allowedWithReport =
                createRuleWithVerdict(
                        "allowed_with_report",
                        EnforcementAction.VERDICT_ALLOWED,
                        /* reportingEnabled= */ true);
        DataLeakPreventionRule redactedNoReport =
                createRuleWithVerdict(
                        "redacted_no_report",
                        EnforcementAction.VERDICT_REDACTED,
                        /* reportingEnabled= */ false);

        assertThat(
                        DataLeakPreventionRule.resolveMostRestrictive(
                                allowedNoReport, redactedWithReport))
                .isEqualTo(redactedWithReport);
        assertThat(
                        DataLeakPreventionRule.resolveMostRestrictive(
                                redactedNoReport, allowedWithReport))
                .isEqualTo(redactedNoReport);

        assertThat(
                        DataLeakPreventionRule.resolveMostRestrictive(
                                redactedWithReport, allowedNoReport))
                .isEqualTo(redactedWithReport);
        assertThat(
                        DataLeakPreventionRule.resolveMostRestrictive(
                                allowedWithReport, redactedWithReport))
                .isEqualTo(redactedWithReport);

        assertThat(DataLeakPreventionRule.resolveMostRestrictive(allowedNoReport, redactedNoReport))
                .isEqualTo(redactedNoReport);
        assertThat(DataLeakPreventionRule.resolveMostRestrictive(redactedNoReport, allowedNoReport))
                .isEqualTo(redactedNoReport);
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_DATA_LEAK_PREVENTION)
    public void testResolveMostRestrictive_bothBlocked_prefersReportingEnabled() {
        DataLeakPreventionRule blockedNoReport1 =
                createRuleWithVerdict(
                        "blocked_no_report_1",
                        EnforcementAction.VERDICT_BLOCKED,
                        /* reportingEnabled= */ false);
        DataLeakPreventionRule blockedNoReport2 =
                createRuleWithVerdict(
                        "blocked_no_report_2",
                        EnforcementAction.VERDICT_BLOCKED,
                        /* reportingEnabled= */ false);
        DataLeakPreventionRule blockedWithReport1 =
                createRuleWithVerdict(
                        "blocked_with_report_1",
                        EnforcementAction.VERDICT_BLOCKED,
                        /* reportingEnabled= */ true);
        DataLeakPreventionRule blockedWithReport2 =
                createRuleWithVerdict(
                        "blocked_with_report_2",
                        EnforcementAction.VERDICT_BLOCKED,
                        /* reportingEnabled= */ true);

        assertThat(
                        DataLeakPreventionRule.resolveMostRestrictive(
                                blockedNoReport1, blockedWithReport1))
                .isEqualTo(blockedWithReport1);
        assertThat(
                        DataLeakPreventionRule.resolveMostRestrictive(
                                blockedWithReport1, blockedNoReport1))
                .isEqualTo(blockedWithReport1);
        assertThat(
                        DataLeakPreventionRule.resolveMostRestrictive(
                                blockedWithReport1, blockedWithReport2))
                .isEqualTo(blockedWithReport1);
        assertThat(
                        DataLeakPreventionRule.resolveMostRestrictive(
                                blockedNoReport1, blockedNoReport2))
                .isEqualTo(blockedNoReport1);
    }

    private DataLeakPreventionRule createDefaultAppMatchingRule() {
        SourceMatcher sourceMatcher =
                new AppSourceMatcher(new AppMatcher(Arrays.asList(PACKAGE_1)));
        DestinationMatcher destMatcher =
                new AppDestinationMatcher(new int[0], new AppMatcher(Arrays.asList(PACKAGE_2)));
        TransferAction transferAction =
                new TransferAction(TransferAction.ACTION_TYPE_DATA_TRANSFER);
        TransferActionMatcher transferActionMatcher =
                new TransferActionMatcher(Arrays.asList(transferAction));
        EnforcementAction enforcement =
                new EnforcementAction(
                        EnforcementAction.VERDICT_BLOCKED, /* reportingEnabled= */ true);

        return new DataLeakPreventionRule.Builder(RULE_ID, enforcement)
                .setSourceMatcher(sourceMatcher)
                .setDestinationMatcher(destMatcher)
                .setTransferActionMatcher(transferActionMatcher)
                .build();
    }

    private DataLeakPreventionRule createRuleWithVerdict(
            String ruleId, int verdict, boolean reportingEnabled) {
        EnforcementAction enforcement = new EnforcementAction(verdict, reportingEnabled);
        DataLeakPreventionRule.Builder builder =
                new DataLeakPreventionRule.Builder(ruleId, enforcement);
        if (verdict == EnforcementAction.VERDICT_REDACTED) {
            builder.setTransferActionMatcher(
                    new TransferActionMatcher(
                            Arrays.asList(
                                    new TransferAction(
                                            TransferAction.ACTION_TYPE_SCREEN_CAPTURE))));
        }
        return builder.build();
    }

    private static class CustomSourceMatcher implements SourceMatcher, Parcelable {
        @Override
        public int describeContents() {
            return 0;
        }

        @Override
        public void writeToParcel(Parcel dest, int flags) {}

        public static final Parcelable.Creator<CustomSourceMatcher> CREATOR =
                new Parcelable.Creator<CustomSourceMatcher>() {
                    @Override
                    public CustomSourceMatcher createFromParcel(Parcel in) {
                        return new CustomSourceMatcher();
                    }

                    @Override
                    public CustomSourceMatcher[] newArray(int size) {
                        return new CustomSourceMatcher[size];
                    }
                };
    }

    private static class CustomDestinationMatcher implements DestinationMatcher, Parcelable {
        @Override
        public int describeContents() {
            return 0;
        }

        @Override
        public void writeToParcel(Parcel dest, int flags) {}

        public static final Parcelable.Creator<CustomDestinationMatcher> CREATOR =
                new Parcelable.Creator<CustomDestinationMatcher>() {
                    @Override
                    public CustomDestinationMatcher createFromParcel(Parcel in) {
                        return new CustomDestinationMatcher();
                    }

                    @Override
                    public CustomDestinationMatcher[] newArray(int size) {
                        return new CustomDestinationMatcher[size];
                    }
                };
    }

    private <T> T parcelAndUnparcel(T obj, Parcelable.Creator<T> creator) {
        Parcel parcel = Parcel.obtain();
        try {
            ((Parcelable) obj).writeToParcel(parcel, 0);
            parcel.setDataPosition(0);
            return creator.createFromParcel(parcel);
        } finally {
            parcel.recycle();
        }
    }
}
