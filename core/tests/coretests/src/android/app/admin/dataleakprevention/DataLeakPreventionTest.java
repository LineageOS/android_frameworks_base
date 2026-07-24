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

import android.os.Parcel;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Set;

@RunWith(AndroidJUnit4.class)
@SmallTest
public class DataLeakPreventionTest {

    private static final String PACKAGE_1 = "com.example.app1";
    private static final String PACKAGE_2 = "com.example.app2";
    private static final String RULE_ID = "rule_1";

    @Test
    public void testAppMatcher_valid() {
        List<String> packages = Arrays.asList(PACKAGE_1, PACKAGE_2);
        AppMatcher matcher = new AppMatcher(packages);
        assertThat(matcher.getPackageNames()).isEqualTo(packages);

        AppMatcher matcher2 = new AppMatcher(packages);
        assertThat(matcher).isEqualTo(matcher2);
        assertThat(matcher.hashCode()).isEqualTo(matcher2.hashCode());
    }

    @Test
    public void testAppMatcher_nullPackageNames_throws() {
        assertThrows(NullPointerException.class, () -> new AppMatcher(null));
    }

    @Test
    public void testAppMatcher_parceling() {
        AppMatcher original = new AppMatcher(Arrays.asList(PACKAGE_1));
        AppMatcher parceled = parcelAndUnparcel(original, AppMatcher.CREATOR);
        assertThat(original).isEqualTo(parceled);
    }

    @Test
    public void testSourceMatcher_valid() {
        AppMatcher appMatcher = new AppMatcher(Arrays.asList(PACKAGE_1));
        SourceMatcher sourceMatcher = new SourceMatcher(appMatcher);
        assertThat(sourceMatcher.getAppMatcher()).isEqualTo(appMatcher);
    }

    @Test
    public void testSourceMatcher_nullAppMatcher_throws() {
        assertThrows(NullPointerException.class, () -> new SourceMatcher(null));
    }

    @Test
    public void testDestinationMatcher_valid() {
        AppMatcher appMatcher = new AppMatcher(Arrays.asList(PACKAGE_1));
        int[] trustedLevels = new int[] {DestinationMatcher.TRUSTED_MANAGED_LEVEL_SELF};
        DestinationMatcher destMatcher = new DestinationMatcher(trustedLevels, appMatcher);
        assertThat(destMatcher.getDestinationTrustedManagedLevels()).isEqualTo(trustedLevels);
        assertThat(destMatcher.getAppMatcher()).isEqualTo(appMatcher);
    }

    @Test
    public void testDestinationMatcher_invalidTrustedLevel_throws() {
        AppMatcher appMatcher = new AppMatcher(Arrays.asList(PACKAGE_1));
        assertThrows(
                IllegalArgumentException.class,
                () -> new DestinationMatcher(new int[] {-1}, appMatcher));
    }

    @Test
    public void testDestinationMatcher_nullTrustedLevels_throws() {
        AppMatcher appMatcher = new AppMatcher(Arrays.asList(PACKAGE_1));
        assertThrows(NullPointerException.class, () -> new DestinationMatcher(null, appMatcher));
    }

    @Test
    public void testEnforcementAction_valid() {
        EnforcementAction enforcement =
                new EnforcementAction(
                        EnforcementAction.ACCESS_CONTROL_BLOCKED,
                        EnforcementAction.REPORTING_ENABLED);
        assertThat(enforcement.getAccessControl())
                .isEqualTo(EnforcementAction.ACCESS_CONTROL_BLOCKED);
        assertThat(enforcement.getReporting()).isEqualTo(EnforcementAction.REPORTING_ENABLED);
    }

    @Test
    public void testEnforcementAction_redacted_valid() {
        EnforcementAction enforcement =
                new EnforcementAction(
                        EnforcementAction.ACCESS_CONTROL_REDACTED,
                        EnforcementAction.REPORTING_ENABLED);
        assertThat(enforcement.getAccessControl())
                .isEqualTo(EnforcementAction.ACCESS_CONTROL_REDACTED);
        assertThat(enforcement.getReporting()).isEqualTo(EnforcementAction.REPORTING_ENABLED);
    }

    @Test
    public void testEnforcementAction_invalidAccessControl_throws() {
        assertThrows(
                IllegalArgumentException.class,
                () -> new EnforcementAction(-1, EnforcementAction.REPORTING_ENABLED));
    }

    @Test
    public void testEnforcementAction_invalidReporting_throws() {
        assertThrows(
                IllegalArgumentException.class,
                () -> new EnforcementAction(EnforcementAction.ACCESS_CONTROL_BLOCKED, -1));
    }

    @Test
    public void testTransferAction_valid() {
        TransferAction action = new TransferAction(TransferAction.ACTION_TYPE_DATA_TRANSFER);
        assertThat(action.getActionType()).isEqualTo(TransferAction.ACTION_TYPE_DATA_TRANSFER);
    }

    @Test
    public void testTransferAction_invalidActionType_throws() {
        assertThrows(IllegalArgumentException.class, () -> new TransferAction(-1));
    }

    @Test
    public void testTransferActionMatcher_valid() {
        TransferAction action = new TransferAction(TransferAction.ACTION_TYPE_DATA_TRANSFER);
        List<TransferAction> actions = Arrays.asList(action);
        TransferActionMatcher matcher = new TransferActionMatcher(actions);
        assertThat(matcher.getTransferActions()).isEqualTo(actions);

        TransferActionMatcher matcher2 = new TransferActionMatcher(actions);
        assertThat(matcher).isEqualTo(matcher2);
        assertThat(matcher.hashCode()).isEqualTo(matcher2.hashCode());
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
        SourceMatcher sourceMatcher = new SourceMatcher(new AppMatcher(Arrays.asList(PACKAGE_1)));
        DestinationMatcher destMatcher =
                new DestinationMatcher(new int[0], new AppMatcher(Arrays.asList(PACKAGE_2)));
        TransferAction transferAction =
                new TransferAction(TransferAction.ACTION_TYPE_DATA_TRANSFER);
        TransferActionMatcher transferActionMatcher =
                new TransferActionMatcher(Arrays.asList(transferAction));
        EnforcementAction enforcement =
                new EnforcementAction(
                        EnforcementAction.ACCESS_CONTROL_BLOCKED,
                        EnforcementAction.REPORTING_ENABLED);

        DataLeakPreventionRule rule =
                new DataLeakPreventionRule(
                        RULE_ID, sourceMatcher, destMatcher, transferActionMatcher, enforcement);

        assertThat(rule.getRuleId()).isEqualTo(RULE_ID);
        assertThat(rule.getSourceMatcher()).isEqualTo(sourceMatcher);
        assertThat(rule.getDestinationMatcher()).isEqualTo(destMatcher);
        assertThat(rule.getTransferActionMatcher()).isEqualTo(transferActionMatcher);
        assertThat(rule.getEnforcementAction()).isEqualTo(enforcement);
    }

    @Test
    public void testDataLeakPreventionRule_valid_emptyTransferActionMatcher() {
        EnforcementAction enforcement =
                new EnforcementAction(
                        EnforcementAction.ACCESS_CONTROL_BLOCKED,
                        EnforcementAction.REPORTING_ENABLED);
        TransferActionMatcher transferActionMatcher =
                new TransferActionMatcher(Collections.emptyList());

        DataLeakPreventionRule rule =
                new DataLeakPreventionRule(RULE_ID, null, null, transferActionMatcher, enforcement);

        assertThat(rule.getTransferActionMatcher().getTransferActions()).isEmpty();
    }

    @Test
    public void testDataLeakPreventionRule_valid_nullTransferActionMatcher() {
        EnforcementAction enforcement =
                new EnforcementAction(
                        EnforcementAction.ACCESS_CONTROL_BLOCKED,
                        EnforcementAction.REPORTING_ENABLED);

        DataLeakPreventionRule rule =
                new DataLeakPreventionRule(RULE_ID, null, null, null, enforcement);

        assertThat(rule.getTransferActionMatcher()).isNull();
    }

    @Test
    public void testDataLeakPreventionRule_emptyRuleId_throws() {
        EnforcementAction enforcement =
                new EnforcementAction(
                        EnforcementAction.ACCESS_CONTROL_BLOCKED,
                        EnforcementAction.REPORTING_ENABLED);

        assertThrows(
                IllegalArgumentException.class,
                () -> new DataLeakPreventionRule("", null, null, null, enforcement));
    }

    @Test
    public void testDataLeakPrevention_valid() {
        DataLeakPreventionRule rule = createDummyRule();
        DataLeakPrevention policy = new DataLeakPrevention(Arrays.asList(rule));
        assertThat(policy.getRules()).containsExactly(rule);

        DataLeakPrevention policy2 = new DataLeakPrevention(Arrays.asList(rule));
        assertThat(policy).isEqualTo(policy2);
        assertThat(policy.hashCode()).isEqualTo(policy2.hashCode());
    }

    @Test
    public void testDataLeakPrevention_parceling() {
        DataLeakPrevention original = new DataLeakPrevention(Arrays.asList(createDummyRule()));
        DataLeakPrevention parceled = parcelAndUnparcel(original, DataLeakPrevention.CREATOR);
        assertThat(original).isEqualTo(parceled);
    }

    @Test
    public void testDataLeakPreventionPolicyValue_valid() {
        DataLeakPrevention rule = new DataLeakPrevention(Arrays.asList(createDummyRule()));
        DataLeakPreventionPolicyValue policyValue = new DataLeakPreventionPolicyValue(rule);
        assertThat(policyValue.getValue()).isEqualTo(rule);

        DataLeakPreventionPolicyValue policyValue2 = new DataLeakPreventionPolicyValue(rule);
        assertThat(policyValue).isEqualTo(policyValue2);
        assertThat(policyValue.hashCode()).isEqualTo(policyValue2.hashCode());
    }

    @Test
    public void testDataLeakPreventionPolicyValue_parceling() {
        DataLeakPreventionPolicyValue original =
                new DataLeakPreventionPolicyValue(
                        new DataLeakPrevention(Arrays.asList(createDummyRule())));
        DataLeakPreventionPolicyValue parceled =
                parcelAndUnparcel(original, DataLeakPreventionPolicyValue.CREATOR);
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
        int[] uids = new int[] {10001, 10002, 10001};
        DataLeakPreventionVerdictRedact verdict = new DataLeakPreventionVerdictRedact(uids);
        assertThat(verdict.getRedactAppUids()).containsExactly(10001, 10002);
    }

    @Test
    public void testDataLeakPreventionVerdictRedact_constructWithList() {
        List<Integer> uids = Arrays.asList(10001, 10002, 10001);
        DataLeakPreventionVerdictRedact verdict = new DataLeakPreventionVerdictRedact(uids);
        assertThat(verdict.getRedactAppUids()).containsExactly(10001, 10002);
    }

    @Test
    public void testDataLeakPreventionVerdictRedact_toString() {
        DataLeakPreventionVerdictRedact verdict = new DataLeakPreventionVerdictRedact(Set.of(1));
        assertThat(verdict.toString())
                .isEqualTo("DataLeakPreventionVerdictRedact{redactAppUids=[1]}");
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

    private DataLeakPreventionRule createDummyRule() {
        SourceMatcher sourceMatcher = new SourceMatcher(new AppMatcher(Arrays.asList(PACKAGE_1)));
        DestinationMatcher destMatcher =
                new DestinationMatcher(new int[0], new AppMatcher(Arrays.asList(PACKAGE_2)));
        TransferAction transferAction =
                new TransferAction(TransferAction.ACTION_TYPE_DATA_TRANSFER);
        TransferActionMatcher transferActionMatcher =
                new TransferActionMatcher(Arrays.asList(transferAction));
        EnforcementAction enforcement =
                new EnforcementAction(
                        EnforcementAction.ACCESS_CONTROL_BLOCKED,
                        EnforcementAction.REPORTING_ENABLED);

        return new DataLeakPreventionRule(
                RULE_ID, sourceMatcher, destMatcher, transferActionMatcher, enforcement);
    }

    private <T> T parcelAndUnparcel(T obj, android.os.Parcelable.Creator<T> creator) {
        Parcel parcel = Parcel.obtain();
        try {
            ((android.os.Parcelable) obj).writeToParcel(parcel, 0);
            parcel.setDataPosition(0);
            return creator.createFromParcel(parcel);
        } finally {
            parcel.recycle();
        }
    }
}
