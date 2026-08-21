/*
 * Copyright 2026 The Android Open Source Project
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

package com.android.packageinstaller.stats;

import com.android.packageinstaller.stats.StatsUtil.PiaDialogAction;
import com.android.packageinstaller.stats.StatsUtil.PiaInstallStage;

import java.util.List;
import java.util.Objects;

/**
 * Value class holding statistics for package installer activity dialog actions.
 */
public final class PackageInstallerActivityDialogActionReportedStats {

    private final int mSessionId;
    private final List<Integer> mInstallStages;
    private final List<Integer> mUserActions;

    private PackageInstallerActivityDialogActionReportedStats(Builder builder) {
        this.mSessionId = builder.mSessionId;
        this.mInstallStages = builder.mInstallStages;
        this.mUserActions = builder.mUserActions;
    }

    /**
     * Returns the session ID associated with this installation.
     */
    public int sessionId() {
        return mSessionId;
    }

    /**
     * Returns the current stage of the installation flow.
     */
    @PiaInstallStage
    public List<Integer> installStages() {
        return mInstallStages;
    }

    /**
     * Returns the user actions.
     */
    @PiaDialogAction
    public List<Integer> userActions() {
        return mUserActions;
    }

    /** Returns a {@link Builder} for {@link PackageInstallerActivityDialogActionReportedStats}. */
    public static Builder builder() {
        return new Builder();
    }

    /**
     * Builder for {@link PackageInstallerActivityDialogActionReportedStats}.
     */
    public static final class Builder {
        private int mSessionId;
        private List<Integer> mInstallStages;
        private List<Integer> mUserActions;

        private Builder() {
        }

        /** Sets the session ID. */
        public Builder setSessionId(int sessionId) {
            this.mSessionId = sessionId;
            return this;
        }

        /** Sets the current installation stage. */
        public Builder setInstallStages(List<Integer> installStages) {
            this.mInstallStages = installStages;
            return this;
        }

        /** Sets the user actions. */
        public Builder setUserActions(List<Integer> userActions) {
            this.mUserActions = userActions;
            return this;
        }

        /** Builds the {@link PackageInstallerActivityDialogActionReportedStats} instance. */
        public PackageInstallerActivityDialogActionReportedStats build() {
            return new PackageInstallerActivityDialogActionReportedStats(this);
        }
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof PackageInstallerActivityDialogActionReportedStats)) return false;
        PackageInstallerActivityDialogActionReportedStats that =
                (PackageInstallerActivityDialogActionReportedStats) o;
        return mSessionId == that.mSessionId
                && Objects.equals(mInstallStages, that.mInstallStages)
                && Objects.equals(mUserActions, that.mUserActions);
    }

    @Override
    public int hashCode() {
        return Objects.hash(mSessionId, mInstallStages, mUserActions);
    }

    @Override
    public String toString() {
        return "PackageInstallerActivityDialogActionReportedStats{"
                + "sessionId=" + mSessionId
                + ", installStages=" + mInstallStages
                + ", userActions=" + mUserActions
                + '}';
    }
}
