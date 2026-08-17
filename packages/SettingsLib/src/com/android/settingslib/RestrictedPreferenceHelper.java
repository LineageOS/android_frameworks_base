/*
 * Copyright (C) 2016 The Android Open Source Project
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
 * limitations under the License
 */

package com.android.settingslib;

import static android.app.admin.DevicePolicyResources.Strings.Settings.CONTROLLED_BY_ADMIN_SUMMARY;
import static android.app.supervision.flags.Flags.enableSupervisionSettingsSessionUpdates;

import static com.android.internal.R.drawable.ic_account_child_invert;
import static com.android.settingslib.RestrictedLockUtils.EnforcedAdmin;

import android.app.admin.DevicePolicyIdentifiers;
import android.app.admin.DevicePolicyManager;
import android.app.admin.EnforcingAdmin;
import android.app.admin.PolicyEnforcementInfo;
import android.app.admin.SystemAuthority;
import android.app.admin.UnknownAuthority;
import android.app.admin.flags.Flags;
import android.app.supervision.SupervisionManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.res.TypedArray;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.os.UserHandle;
import android.os.UserManager;
import android.provider.Settings;
import android.security.advancedprotection.AdvancedProtectionManager;
import android.text.TextUtils;
import android.util.ArraySet;
import android.util.AttributeSet;
import android.util.Log;
import android.util.TypedValue;
import android.widget.TextView;

import androidx.annotation.DrawableRes;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;
import androidx.preference.Preference;
import androidx.preference.PreferenceViewHolder;

import java.util.Objects;
import java.util.Set;

/**
 * Helper class for managing settings preferences that can be disabled
 * by device admins via user restrictions.
 */
public class RestrictedPreferenceHelper {

    /**
     * Represents a restriction that a RestrictedPreference tracks. A restriction can either
     * be a user restriction represented by a constant from {@link android.os.UserManager} or
     * a policy represented by a constant from {@link DevicePolicyIdentifiers}.
     */
    @VisibleForTesting
    static class Restriction {
        private final String mRestriction;
        private final boolean mIsUserRestriction;

        private Restriction(String restriction, boolean isUserRestriction) {
            mRestriction = restriction;
            mIsUserRestriction = isUserRestriction;
        }

        /**
         * Creates a user restriction. {@code userRestriction} must be a user restriction
         * constant from {@link android.os.UserManager}.
         */
        static Restriction ofUserRestriction(@NonNull String userRestriction) {
            return new Restriction(userRestriction, /* isUserRestriction= */true);
        }

        /**
         * Creates a restriction that represents an admin policy. {@code policyIdentifier} must be a
         * constant from {@link DevicePolicyIdentifiers}.
         */
        static Restriction ofPolicyIdentifier(@NonNull String policyIdentifier) {
            return new Restriction(policyIdentifier, /* isUserRestriction= */false);
        }

        String getRestriction() {
            return mRestriction;
        }

        boolean isUserRestriction() {
            return mIsUserRestriction;
        }

        /**
         * Returns the device policy identifier of the restriction.
         */
        String getDevicePolicyIdentifier() {
            if (mIsUserRestriction) {
                return DevicePolicyIdentifiers.getIdentifierForUserRestriction(mRestriction);
            }
            return mRestriction;
        }
    }

    private static final String TAG = "RestrictedPreferenceHelper";

    // LINT.IfChange(default_supervision_restrictions)
    private static Set<String> getDefaultSupervisionRestrictions() {
        // TODO: Once enableDevOptionsRestrictionOverride is rolled out, turn this back into
        // the DEFAULT_SUPERVISION_RESTRICTIONS static final constant.
        if (android.app.supervision.flags.Flags.enableDevOptionsRestrictionOverride()) {
            return Set.of(
                    UserManager.DISALLOW_FACTORY_RESET,
                    UserManager.DISALLOW_CONFIG_DATE_TIME,
                    UserManager.DISALLOW_ADD_USER,
                    UserManager.DISALLOW_REMOVE_USER,
                    UserManager.DISALLOW_GRANT_ADMIN,
                    UserManager.DISALLOW_DEBUGGING_FEATURES);
        }
        return Set.of(
                UserManager.DISALLOW_FACTORY_RESET,
                UserManager.DISALLOW_CONFIG_DATE_TIME,
                UserManager.DISALLOW_ADD_USER,
                UserManager.DISALLOW_REMOVE_USER,
                UserManager.DISALLOW_GRANT_ADMIN);
    }
    // LINT.ThenChange(/services/core/java/com/android/server/pm/UserRestrictionsUtils.java:default_supervision_restrictions)

    private static final String REASON_PHONE_STATE = "phone_state";
    // For the admin components that don't have any package name defined, we use default one as
    // empty string.
    private static final String DEFAULT_ADMIN_PACKAGE_NAME = "";

    private final Context mContext;
    private final Preference mPreference;
    String packageName;

    /**
     * @deprecated TODO(b/308921175): This will be deleted with the
     * {@link android.security.Flags#extendEcmToAllSettings} feature flag. Do not use for any new
     * code.
     */
    int uid;

    private boolean mDisabledByAdmin;
    private EnforcingAdmin mEnforcingAdmin;
    @VisibleForTesting
    // TODO(b/414733570): Remove when feature is enabled and all calls have moved to use
    //  mEnforcingAdmin.
    EnforcedAdmin mEnforcedAdmin;
    @VisibleForTesting
    // TODO: Refactor to use a stateful helper object for mRestriction and mUserForRestriction.
    Restriction mRestriction = null;
    private int mUserForRestriction = UserHandle.myUserId();
    private boolean mDisabledSummary = false;

    private boolean mDisabledByEcm;
    private Intent mDisabledByEcmIntent = null;

    private boolean mDisabledBySupervision;
    private boolean mDisabledBySupervisionOverridable;
    private boolean mIsSupervisionEnabled;
    private boolean mAllowSupervisionOverride = true;

    private Runnable mOnStateChangedListener;

    /**
     * Request code used when starting the activity to bypass a parental control restriction.
     *
     * This code is sent when launching the bypass flow (e.g., Parent PIN entry dialog)
     * and is verified in {@code onActivityResult} to temporarily lift the restriction
     * and perform the preference click if the bypass was successful.
     */
    public static final int REQUEST_BYPASS_SUPERVISION_RESTRICTION = 200;

    /**
     * Tag used to identify the trailing icon view added to the preference.
     */
    public static final String TAG_TRAILING_ICON = "trailing_icon";

    /**
     * Registers a callback to be invoked when the restriction state changes.
     */
    public void setOnStateChangedListener(@Nullable Runnable listener) {
        mOnStateChangedListener = listener;
    }

    /**
     * Notifies the registered listener to perform a UI refresh.
     */
    public void notifyStateChanged() {
        if (mOnStateChangedListener != null) {
            mOnStateChangedListener.run();
        }
    }

    /**
     * Called when the Preference is attached to the view hierarchy (enters screen).
     */
    public void onAttached() {
        if (enableSupervisionSettingsSessionUpdates()) {
            UserRestrictionsListenerRegistry.getInstance(mContext).registerListener(this);
        }
    }

    /**
     * Called when the Preference is detached from the view hierarchy (leaves screen).
     */
    public void onDetached() {
        if (enableSupervisionSettingsSessionUpdates()) {
            UserRestrictionsListenerRegistry.getInstance(mContext).unregisterListener(this);
        }
    }

    /**
     * Called when system restrictions change, dispatched by the registry singleton.
     */
    public void onUserRestrictionsChanged() {
        if (mRestriction == null || !mRestriction.isUserRestriction()) {
            return;
        }
        if (setUserRestriction(mRestriction.getRestriction())) {
            notifyStateChanged();
        }
    }

    public RestrictedPreferenceHelper(Context context, Preference preference,
            AttributeSet attrs, String packageName, int uid) {
        mContext = context;
        mPreference = preference;
        this.packageName = packageName;
        this.uid = uid;

        if (attrs != null) {
            final TypedArray attributes = context.obtainStyledAttributes(attrs,
                    R.styleable.RestrictedPreference);
            final TypedValue userRestriction =
                    attributes.peekValue(R.styleable.RestrictedPreference_userRestriction);
            CharSequence data = null;
            if (userRestriction != null && userRestriction.type == TypedValue.TYPE_STRING) {
                if (userRestriction.resourceId != 0) {
                    data = context.getText(userRestriction.resourceId);
                } else {
                    data = userRestriction.string;
                }
            }
            if (data == null) {
                return;
            }
            if (Flags.policyTransparencyRefactorEnabled()) {
                if (android.app.supervision.flags.Flags.enableSupervisionSettingsSessionUpdates()) {
                    mRestriction = Restriction.ofUserRestriction(data.toString());
                } else {
                    PolicyEnforcementInfo policyEnforcementInfo =
                        getPolicyEnforcementInfo(
                                mContext,
                                DevicePolicyIdentifiers.getIdentifierForUserRestriction(
                                        data.toString()),
                                UserHandle.myUserId());
                    if (policyEnforcementInfo != null
                            && policyEnforcementInfo.shouldShowEnforcingAdminDetails()) {
                        // Set mRestriction if and only if the restriction is enforced and
                        // admin details should be shown. Leave it to null if there is no
                        // need to show admin details, for example when this preference is
                        // only disabled by a base restriction.
                        mRestriction = Restriction.ofUserRestriction(data.toString());
                    }
                }
            } else if (!RestrictedLockUtilsInternal.hasBaseUserRestriction(
                    mContext, data.toString(), UserHandle.myUserId())) {
                mRestriction = Restriction.ofUserRestriction(data.toString());
            }

            final TypedValue useAdminDisabledSummary =
                    attributes.peekValue(R.styleable.RestrictedPreference_useAdminDisabledSummary);
            if (useAdminDisabledSummary != null) {
                mDisabledSummary =
                        (useAdminDisabledSummary.type == TypedValue.TYPE_INT_BOOLEAN
                                && useAdminDisabledSummary.data != 0);
            }
        }
    }

    public RestrictedPreferenceHelper(Context context, Preference preference,
            AttributeSet attrs) {
        this(context, preference, attrs, null, android.os.Process.INVALID_UID);
    }

    /**
     * Modify PreferenceViewHolder to add padlock if restriction is disabled.
     */
    public void onBindViewHolder(PreferenceViewHolder holder) {
        if (mDisabledByAdmin || mDisabledByEcm) {
            holder.itemView.setEnabled(true);
        }
        if (mDisabledSummary) {
            final TextView summaryView = (TextView) holder.findViewById(android.R.id.summary);
            if (summaryView != null) {
                final CharSequence disabledText = getDisabledByAdminSummaryString();
                if (mDisabledByAdmin && disabledText != null) {
                    summaryView.setText(disabledText);
                } else if (mDisabledByEcm) {
                    summaryView.setText(getEcmTextResId());
                } else if (TextUtils.equals(disabledText, summaryView.getText())) {
                    // It's previously set to disabled text, clear it.
                    summaryView.setText(null);
                }
            }
        }
    }

    private @Nullable String getDisabledByAdminSummaryString() {
        if (isRestrictionEnforcedByAdvancedProtection() || mDisabledBySupervision) {
            // Advanced Protection and Supervision don't set the summary string, they keep the
            // current summary.
            return null;
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            return mContext.getSystemService(DevicePolicyManager.class).getResources().getString(
                    CONTROLLED_BY_ADMIN_SUMMARY,
                    () -> mContext.getString(R.string.disabled_by_admin_summary_text));
        }
        return mContext.getString(R.string.disabled_by_admin_summary_text);
    }

    public boolean isRestrictionEnforcedByAdvancedProtection() {
        if (Flags.policyTransparencyRefactorEnabled()) {
            if (mRestriction == null || mEnforcingAdmin == null) {
                return false;
            }
            return mEnforcingAdmin.getAuthority() instanceof SystemAuthority authority
                    && AdvancedProtectionManager.ADVANCED_PROTECTION_SYSTEM_ENTITY.equals(
                            authority.getSystemEntity());
        } else {
            return mEnforcedAdmin != null
                    && RestrictedLockUtilsInternal.isPolicyEnforcedByAdvancedProtection(mContext,
                    mEnforcedAdmin.enforcedRestriction, UserHandle.myUserId());
        }
    }

    /**
     * Configures the user restriction that this preference will track and updates the disabled
     * state. This is equivalent to specifying {@link
     * R.styleable#RestrictedPreference_userRestriction} in XML and allows configuring user
     * restriction at runtime. Note that this will overwrite the policy value if it's set previously
     * set by {@link #setAdminPolicyRestriction(String)}.
     *
     * @param userRestriction constant from {@link android.os.UserManager}
     * @return {@code true} if the disabled state was changed, {@code false}
     *     otherwise.
     */
    public boolean setUserRestriction(@Nullable String userRestriction) {
        updateSupervisionState(userRestriction);
        if (Flags.policyTransparencyRefactorEnabled()) {
            if (userRestriction == null) {
                return false;
            }
            // We don't need to check for base restriction here because {@link
            // checkAdminRestrictionEnforced} method considers it.
            mRestriction = Restriction.ofUserRestriction(userRestriction);
            return setDisabledByEnforcingAdmin(checkAdminRestrictionEnforced());
        }
        mRestriction =
                userRestriction == null
                                || RestrictedLockUtilsInternal.hasBaseUserRestriction(
                                        mContext, userRestriction, UserHandle.myUserId())
                        ? null
                        : Restriction.ofUserRestriction(userRestriction);
        return setDisabledByAdmin(checkRestrictionEnforced());
    }

    /**
     * Configures the admin policy that this preference will track and updates the disabled state.
     * This option is for setting the policy identifier. For user restrictions, see
     * {@link #setUserRestriction(String)}. Note that setting this value will overwrite the user
     * restriction value that was previously set.
     */
    public void setAdminPolicyRestriction(@NonNull String adminPolicyIdentifier) {
        Objects.requireNonNull(adminPolicyIdentifier);
        mRestriction = Restriction.ofPolicyIdentifier(adminPolicyIdentifier);
        if (Flags.policyTransparencyRefactorEnabled()) {
            setDisabledByEnforcingAdmin(checkAdminRestrictionEnforced());
            return;
        }
        setDisabledByAdmin(checkRestrictionEnforced());
    }

    public void useAdminDisabledSummary(boolean useSummary) {
        mDisabledSummary = useSummary;
    }

    /**
     * Check if the preference is disabled if so handle the click by informing the user.
     *
     * @return true if the method handled the click.
     */
    @SuppressWarnings("NewApi")
    public boolean performClick() {
        if (mDisabledByAdmin) {
            if (Flags.policyTransparencyRefactorEnabled()) {
                RestrictedLockUtils.sendShowAdminSupportDetailsIntent(
                        mContext, mEnforcingAdmin,
                        mRestriction != null ? mRestriction.getRestriction() : null);
            } else {
                RestrictedLockUtils.sendShowAdminSupportDetailsIntent(mContext, mEnforcedAdmin);
            }
            return true;
        }
        if (mDisabledByEcm) {
            if (android.permission.flags.Flags.enhancedConfirmationModeApisEnabled()
                    && android.security.Flags.extendEcmToAllSettings()) {
                mContext.startActivity(mDisabledByEcmIntent);
                return true;
            } else {
                RestrictedLockUtilsInternal.sendShowRestrictedSettingDialogIntent(mContext,
                        packageName, uid);
                return true;
            }
        }
        if (mDisabledBySupervisionOverridable
                && mRestriction != null
                && mContext.canStartActivityForResult()) {
            Intent intent =
                    new Intent(Settings.ACTION_BYPASS_SUPERVISION_RESTRICTION)
                            .setPackage(mContext.getPackageName())
                            .putExtra(
                                    Settings.EXTRA_SUPERVISION_RESTRICTION,
                                    mRestriction.getRestriction())
                            .putExtra(
                                    Settings.EXTRA_SUPERVISION_PREFERENCE_KEY,
                                    mPreference.getKey());
            mContext.startActivityForResult(
                    /* who= */ null,
                    intent,
                    REQUEST_BYPASS_SUPERVISION_RESTRICTION,
                    /* options= */ null);
            return true;
        }
        return false;
    }

    /**
     * Sets whether the supervision restriction on this preference is overridable.
     *
     * <p>When set to {@code false}, the preference will be disabled and non-overridable if a
     * restriction is present.
     *
     * <p>When set to {@code true}, the preference is overridable with parent verification if the
     * restriction is enforced only by the supervision system entity.
     *
     * @param overridable whether parental verification override is allowed for this preference.
     * @return {@code true} if the disabled state was changed, {@code false} otherwise.
     */
    public boolean setSupervisionOverridable(boolean overridable) {
        if (!enableSupervisionSettingsSessionUpdates()) {
            return false;
        }
        if (mAllowSupervisionOverride != overridable) {
            mAllowSupervisionOverride = overridable;
            if (!overridable) {
                mDisabledBySupervisionOverridable = false;
            } else if (mRestriction != null && mRestriction.isUserRestriction()) {
                updateSupervisionState(mRestriction.getRestriction());
            }
            if (Flags.policyTransparencyRefactorEnabled()) {
                return setDisabledByEnforcingAdmin(mEnforcingAdmin);
            } else {
                return setDisabledByAdmin(mEnforcedAdmin);
            }
        }
        return false;
    }

    /**
     * Disable / enable if we have been passed the restriction in the xml.
     */
    public void onAttachedToHierarchy() {
        // mRestriction will be set as a user restriction if it's passed in xml.
        if (mRestriction != null && mRestriction.isUserRestriction()) {
            checkRestrictionAndSetDisabled(mRestriction.getRestriction(), mUserForRestriction);
        }
    }

    /**
     * Checks if the user restriction is enforced by the admin and updates the disabled state.
     *
     * @param userRestriction constant from {@link android.os.UserManager}
     * @param userId user to check the restriction for.
     */
    public void checkRestrictionAndSetDisabled(@NonNull String userRestriction, int userId) {
        Objects.requireNonNull(userRestriction);
        // Automatically evaluate the supervision state here.
        // This ensures that preferences inflated from XML automatically update their supervision UI
        // state without requiring manual updates across individual fragments.
        updateSupervisionState(userRestriction);
        if (Flags.policyTransparencyRefactorEnabled()) {
            mRestriction = Restriction.ofUserRestriction(userRestriction);
            mUserForRestriction = userId;
            setDisabledByEnforcingAdmin(checkAdminRestrictionEnforced(mRestriction, userId));
            return;
        }
        EnforcedAdmin admin = RestrictedLockUtilsInternal.checkIfRestrictionEnforced(mContext,
                userRestriction, userId);
        setDisabledByAdmin(admin);
    }

    /**
     * Checks if the admin policy is enforced by the admin and updates the disabled state.
     *
     * @param policyIdentifier constant from {@link DevicePolicyIdentifiers}
     * @param userId user to check the policy for.
     */
    public void checkPolicyAndSetDisabled(@NonNull String policyIdentifier, int userId) {
        Objects.requireNonNull(policyIdentifier);
        mRestriction = Restriction.ofPolicyIdentifier(policyIdentifier);
        mUserForRestriction = userId;
        setDisabledByEnforcingAdmin(checkAdminRestrictionEnforced(mRestriction, userId));
    }

    /**
     * Checks if the given setting is subject to Enhanced Confirmation Mode restrictions for this
     * package. Marks the preference as disabled if so.
     * @param settingIdentifier The key identifying the setting
     * @param packageName the package to check the settingIdentifier for
     * @param settingEnabled Whether the setting in question is enabled
     */
    public void checkEcmRestrictionAndSetDisabled(@NonNull String settingIdentifier,
            @NonNull String packageName, boolean settingEnabled) {
        updatePackageDetails(packageName, android.os.Process.INVALID_UID);
        if (settingEnabled) {
            setDisabledByEcm(null);
            return;
        }
        Intent intent = RestrictedLockUtilsInternal.checkIfRequiresEnhancedConfirmation(
                mContext, settingIdentifier, packageName);
        setDisabledByEcm(intent);
    }

    /**
     * Checks if the given setting is subject to Enhanced Confirmation Mode restrictions for this
     * package. Marks the preference as disabled if so.
     * TODO b/390196024: remove this and update all callers to use the "settingEnabled" version
     * @param settingIdentifier The key identifying the setting
     * @param packageName the package to check the settingIdentifier for
     */
    public void checkEcmRestrictionAndSetDisabled(@NonNull String settingIdentifier,
            @NonNull String packageName) {
        checkEcmRestrictionAndSetDisabled(settingIdentifier, packageName, false);
    }

    /**
     * @return EnforcedAdmin if we have been passed the restriction in the xml.
     */
    public EnforcedAdmin checkRestrictionEnforced() {
        if (mRestriction == null) {
            return null;
        }
        if (Flags.policyTransparencyRefactorEnabled()) {
            // Use new DPM API if the flag is enabled.
            EnforcingAdmin enforcingAdmin = checkAdminRestrictionEnforced();
            if (enforcingAdmin == null) {
                return null;
            }
            return new EnforcedAdmin(enforcingAdmin.getComponentName(),
                    mRestriction.getRestriction(), enforcingAdmin.getUserHandle());
        }
        return RestrictedLockUtilsInternal.checkIfRestrictionEnforced(mContext,
                mRestriction.getRestriction(), UserHandle.myUserId());
    }

    /**
     * Checks if the restriction represented by this preference is enforced by an admin on the
     * current running user and returns that admin. If not, returns null. The restriction should be
     * set by {@link #setUserRestriction(String)} or {@link #setAdminPolicyRestriction(String)} or
     * through XML attribute {@link R.styleable#RestrictedPreference_userRestriction} before calling
     * this.
     */
    @Nullable
    public EnforcingAdmin checkAdminRestrictionEnforced() {
        if (mRestriction == null) {
            return null;
        }
        return checkAdminRestrictionEnforced(mRestriction, mUserForRestriction);
    }

    /**
     * Checks if the restriction represented by the given user restriction is enforced by an admin
     * on the current running user and returns that admin. If not, returns null.
     *
     * @param context context to get the DevicePolicyManager service.
     * @param userRestriction constant from {@link android.os.UserManager}
     * @param userId user to check the restriction for.
     */
    @Nullable
    public static EnforcingAdmin checkAdminRestrictionEnforced(Context context,
            @NonNull String userRestriction, int userId) {
        if(TextUtils.isEmpty(userRestriction)) {
            return null;
        }
        return checkAdminRestrictionEnforced(context,
                Restriction.ofUserRestriction(userRestriction), userId);
    }

    private EnforcingAdmin checkAdminRestrictionEnforced(Restriction restriction, int userId) {
        return checkAdminRestrictionEnforced(mContext, restriction, userId);
    }

    private static EnforcingAdmin checkAdminRestrictionEnforced(
            Context context, Restriction restriction, int userId) {
        PolicyEnforcementInfo policyEnforcementInfo =
                getPolicyEnforcementInfo(context, restriction.getDevicePolicyIdentifier(), userId);
        if (policyEnforcementInfo == null
                || !policyEnforcementInfo.shouldShowEnforcingAdminDetails()) {
            return null;
        }
        return policyEnforcementInfo.getMostImportantEnforcingAdmin();
    }

    /**
     * Disable this preference based on the enforce admin.
     *
     * @param admin details of the admin who enforced the restriction. If it is {@code null}, then
     *     this preference will be enabled. Otherwise, it will be disabled. Only gray out the
     *     preference which is not {@link RestrictedTopLevelPreference}.
     * @return true if the disabled state was changed.
     * @deprecated Use {@link #setDisabledByEnforcingAdmin(EnforcingAdmin)} instead.
     */
    @Deprecated
    public boolean setDisabledByAdmin(EnforcedAdmin admin) {
        if (Flags.policyTransparencyRefactorEnabled()) {
            EnforcingAdmin enforcingAdmin = getEnforcingAdminFromEnforcedAdmin(admin);
            // Ensure that mRestriction is set to the value passed in admin if it's unset.
            // If it's already set, we don't need to update the value.
            if (admin != null && mRestriction == null && admin.enforcedRestriction != null) {
                mRestriction = Restriction.ofUserRestriction(admin.enforcedRestriction);
            }
            return setDisabledByEnforcingAdmin(enforcingAdmin);
        }
        // TODO(b/414733570): Cleanup when Flags.policyTransparencyRefactorEnabled() is fully
        //  rolled out.
        boolean disabled = false;
        boolean changed = false;
        EnforcedAdmin previousAdmin = mEnforcedAdmin;
        mEnforcedAdmin = null;
        if (admin != null) {
            disabled = mDisabledBySupervisionOverridable ? false : true;
            // Copy the received instance to prevent pass be reference being overwritten.
            mEnforcedAdmin = new EnforcedAdmin(admin);
            changed = previousAdmin == null || !previousAdmin.equals(admin);
        }

        if (mDisabledByAdmin != disabled) {
            mDisabledByAdmin = disabled;
            changed = true;
        }

        if (changed) {
            updateDisabledState();
        }

        return changed;
    }

    /**
     * Disable this preference based on the enforcing admin. Note that this doesn't set the
     * restriction that this preference tracks. To set the restriction, call
     * {@link #setUserRestriction} or set it through XML attribute
     * {@link R.styleable#RestrictedPreference_userRestriction}.
     *
     * @param admin details of the admin who enforced the restriction. If it is {@code null}, then
     *              this preference will be enabled. Otherwise, it will be disabled. Only gray out
     *              the preference which is not {@link RestrictedTopLevelPreference}.
     * @return true if the disabled state was changed.
     */
    public boolean setDisabledByEnforcingAdmin(@Nullable EnforcingAdmin admin) {
        final boolean disabled = (admin != null) && !mDisabledBySupervisionOverridable;
        final boolean adminChanged = !Objects.equals(mEnforcingAdmin, admin);
        final boolean disabledStateChanged = mDisabledByAdmin != disabled;

        mEnforcingAdmin = admin;
        mDisabledByAdmin = disabled;

        final boolean changed = adminChanged || disabledStateChanged;
        if (changed) {
            updateDisabledState();
        }

        return changed;
    }

    /**
     * Disable the preference based on the passed in Intent
     * @param disabledIntent The intent which is started when the user clicks the disabled
     * preference. If it is {@code null}, then this preference will be enabled. Otherwise, it will
     * be disabled.
     * @return true if the disabled state was changed.
     */
    public boolean setDisabledByEcm(@Nullable Intent disabledIntent) {
        boolean disabled = disabledIntent != null;
        boolean changed = false;
        if (mDisabledByEcm != disabled) {
            mDisabledByEcmIntent = disabledIntent;
            mDisabledByEcm = disabled;
            changed = true;
            updateDisabledState();
        }

        return changed;
    }

    public boolean isDisabledByAdmin() {
        return mDisabledByAdmin;
    }

    public boolean isDisabledByEcm() {
        return mDisabledByEcm;
    }

    public boolean isDisabledBySupervisionOverridable() {
        return mDisabledBySupervisionOverridable;
    }

    public void updatePackageDetails(String packageName, int uid) {
        this.packageName = packageName;
        this.uid = uid;
    }

    private void updateDisabledState() {
        boolean isEnabled =
                !mDisabledByEcm && (!mDisabledByAdmin || mDisabledBySupervisionOverridable);
        if (!(mPreference instanceof RestrictedTopLevelPreference)) {
            mPreference.setEnabled(isEnabled);
        }

        if (mPreference instanceof PrimarySwitchPreference) {
            ((PrimarySwitchPreference) mPreference).setSwitchEnabled(isEnabled);
        }

        if (mDisabledByAdmin) {
            String summary = getDisabledByAdminSummaryString();
            if (summary != null) {
                mPreference.setSummary(summary);
            }
        } else if (mDisabledByEcm) {
            mPreference.setSummary(getEcmTextResId());
        }
    }

    private int getEcmTextResId() {
        if (mDisabledByEcmIntent != null && REASON_PHONE_STATE.equals(
                mDisabledByEcmIntent.getStringExtra(Intent.EXTRA_REASON))) {
            return R.string.disabled_in_phone_call_text;
        } else {
            return R.string.disabled_by_app_ops_text;
        }
    }


    /**
     * @deprecated TODO(b/308921175): This will be deleted with the
     * {@link android.security.Flags#extendEcmToAllSettings} feature flag. Do not use for any new
     * code.
     */
    @Deprecated
    public boolean setDisabledByAppOps(boolean disabled) {
        boolean changed = false;
        if (mDisabledByEcm != disabled) {
            mDisabledByEcm = disabled;
            changed = true;
            updateDisabledState();
        }

        return changed;
    }

    private EnforcingAdmin getEnforcingAdminFromEnforcedAdmin(EnforcedAdmin admin) {
        // Check the nullable fields of EnforcedAdmin and replace with appropriate values for null
        // as EnforcingAdmin has non-null fields.
        return admin == null ? null : new EnforcingAdmin(
                admin.component == null ? DEFAULT_ADMIN_PACKAGE_NAME
                        : admin.component.getPackageName(),
                UnknownAuthority.UNKNOWN_AUTHORITY,
                admin.user == null ? UserHandle.of(UserHandle.myUserId()) : admin.user,
                admin.component);
    }

    @Nullable
    private static PolicyEnforcementInfo getPolicyEnforcementInfo(
            Context context, @NonNull String policyIdentifier, int userId) {
        final DevicePolicyManager dpm = context.getSystemService(DevicePolicyManager.class);
        if (dpm == null) {
            return null;
        }
        return dpm.getEnforcingAdminsForPolicy(policyIdentifier, userId);
    }

    private void updateSupervisionState(@Nullable String userRestriction) {
        if (!enableSupervisionSettingsSessionUpdates()) {
            return;
        }
        SupervisionManager sm = mContext.getSystemService(SupervisionManager.class);
        mIsSupervisionEnabled = sm != null && sm.isSupervisionEnabled();

        // Avoid executing expensive, synchronous Binder IPC calls to getPolicyEnforcementInfo
        // on the UI thread if supervision is disabled.
        if (mIsSupervisionEnabled && userRestriction != null) {
            PolicyEnforcementInfo policyEnforcementInfo =
                    getPolicyEnforcementInfo(
                            mContext,
                            DevicePolicyIdentifiers.getIdentifierForUserRestriction(
                                    userRestriction),
                            UserHandle.myUserId());
            if (policyEnforcementInfo != null) {
                mDisabledBySupervision = policyEnforcementInfo.isOnlyEnforcedBySupervision();
                mDisabledBySupervisionOverridable =
                        mAllowSupervisionOverride
                                && policyEnforcementInfo.isOnlyEnforcedBySupervisionSystemEntity();
                return;
            }
        }
        mDisabledBySupervision = false;
        mDisabledBySupervisionOverridable = false;
    }

    /**
     * Checks whether this preference has a restriction that requires displaying
     * a special trailing icon (such as the child/supervision icon).
     */
    public boolean hasTrailingIcon() {
        return mDisabledBySupervision || (mIsSupervisionEnabled
                 && mRestriction != null
                 && getDefaultSupervisionRestrictions().contains(mRestriction.getRestriction()));
    }

    /**
     * Returns the Drawable for the trailing icon, or null if no icon is required.
     */
    @Nullable
    public Drawable getTrailingIcon() {
        if (hasTrailingIcon()) {
            return mContext.getDrawable(ic_account_child_invert);
        }
        return null;
    }

    /**
     * Returns the resource ID for the trailing icon, or 0 if none.
     */
    @DrawableRes
    public int getTrailingIconResourceId() {
        if (hasTrailingIcon()) {
            return ic_account_child_invert;
        }
        return 0;
    }

    private static class UserRestrictionsListenerRegistry {
        private static UserRestrictionsListenerRegistry sInstance;

        private final Context mAppContext;
        private final Set<RestrictedPreferenceHelper> mListeners = new ArraySet<>();
        private boolean mRegistered = false;

        private final BroadcastReceiver mReceiver = new BroadcastReceiver() {
            @Override
            public void onReceive(@NonNull Context context, @NonNull Intent intent) {
                if (UserManager.ACTION_USER_RESTRICTIONS_CHANGED.equals(
                        intent.getAction())) {
                    synchronized (mListeners) {
                        for (RestrictedPreferenceHelper helper : mListeners) {
                            helper.onUserRestrictionsChanged();
                        }
                    }
                }
            }
        };

        static synchronized UserRestrictionsListenerRegistry getInstance(
                @NonNull Context context) {
            if (sInstance == null) {
                sInstance = new UserRestrictionsListenerRegistry(context.getApplicationContext());
            }
            return sInstance;
        }

        private UserRestrictionsListenerRegistry(Context context) {
            mAppContext = context;
        }

        void registerListener(@NonNull RestrictedPreferenceHelper listener) {
            synchronized (mListeners) {
                if (mListeners.add(listener) && !mRegistered) {
                    IntentFilter filter = new IntentFilter(
                            UserManager.ACTION_USER_RESTRICTIONS_CHANGED);
                    mAppContext.registerReceiver(mReceiver, filter, Context.RECEIVER_EXPORTED);
                    mRegistered = true;
                }
            }
        }

        void unregisterListener(@NonNull RestrictedPreferenceHelper listener) {
            synchronized (mListeners) {
                if (mListeners.remove(listener) && mListeners.isEmpty() && mRegistered) {
                    try {
                        mAppContext.unregisterReceiver(mReceiver);
                    } catch (IllegalArgumentException e) {
                        Log.w(TAG, "Receiver already unregistered", e);
                    }
                    mRegistered = false;
                }
            }
        }
    }
}
