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

package com.android.server.am;

import static com.android.server.am.UserController.USER_SWITCHING_DIALOG_ANIMATION_TIMEOUT_MSG;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.annotation.UserIdInt;
import android.app.Dialog;
import android.content.Context;
import android.content.pm.UserInfo;
import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.drawable.Drawable;
import android.multiuser.Flags;
import android.os.Handler;
import android.os.SystemProperties;
import android.os.Trace;
import android.os.UserHandle;
import android.os.UserManager;
import android.util.Slog;
import android.view.Window;
import android.view.WindowManager;

import com.android.internal.R;
import com.android.internal.util.ObjectUtils;
import com.android.internal.util.UserIcons;
import com.android.server.UiThread;

import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Base class for dialogs shown when switching between users.
 */
abstract class BaseUserSwitchingDialog extends Dialog {
    private static final String TAG = "BaseUserSwitchingDialog";
    private static final long TRACE_TAG = Trace.TRACE_TAG_ACTIVITY_MANAGER;

    @SuppressWarnings("DebugTrue")
    protected static final boolean DEBUG = true;

    protected static final int ANIMATION_TIMEOUT_MS = 1000;

    protected final Context mContext;
    protected final UserInfo mOldUser;
    protected final UserInfo mNewUser;
    protected final Handler mHandler;
    protected final int mTraceCookie;
    protected volatile boolean mDisableAnimations;
    @Nullable
    private String mSwitchingFromUserMessage;
    @Nullable
    private String mSwitchingToUserMessage;

    BaseUserSwitchingDialog(Context context, UserInfo oldUser, UserInfo newUser, Handler handler,
             @Nullable String switchingFromUserMessage, @Nullable String switchingToUserMessage) {

        super(context, R.style.Theme_Material_NoActionBar_Fullscreen);
        mContext = context;
        mOldUser = oldUser;
        mNewUser = newUser;
        mHandler = handler;
        mSwitchingFromUserMessage = switchingFromUserMessage;
        mSwitchingToUserMessage = switchingToUserMessage;
        mTraceCookie = UserHandle.MAX_SECONDARY_USER_ID * oldUser.id + newUser.id;
        mDisableAnimations = SystemProperties.getBoolean(
                "debug.usercontroller.disable_user_switching_dialog_animations", false);
    }

    /** Show the dialog. */
    public abstract void show(@NonNull Runnable onShown);

    /** Dismiss the dialog. */
    public abstract void dismiss(@Nullable Runnable onDismissed);

    @Override
    public void show() {
        asyncTraceBegin("dialog", 0);
        super.show();
    }

    @Override
    public void dismiss() {
        super.dismiss();
        asyncTraceEnd("dialog", 0);
    }

    protected void asyncTraceBegin(String subTag, int subCookie) {
        if (DEBUG) Slog.d(TAG, "asyncTraceBegin-" + subTag);
        Trace.asyncTraceBegin(TRACE_TAG, TAG + subTag, mTraceCookie + subCookie);
    }

    protected void asyncTraceEnd(String subTag, int subCookie) {
        Trace.asyncTraceEnd(TRACE_TAG, TAG + subTag, mTraceCookie + subCookie);
        if (DEBUG) Slog.d(TAG, "asyncTraceEnd-" + subTag);
    }

    protected Bitmap getUserIconRaw() {
        final String iconPath = isLogout() ? mOldUser.iconPath : mNewUser.iconPath;
        return ObjectUtils.getOrElse(BitmapFactory.decodeFile(iconPath),
                defaultUserIcon(mNewUser.id));
    }

    private Bitmap defaultUserIcon(@UserIdInt int userId) {
        final Resources res = getContext().getResources();
        final Drawable icon = UserIcons.getDefaultUserIcon(res, userId, /* light= */ false);
        return UserIcons.convertToBitmapAtUserIconSize(res, icon);
    }

    protected Runnable animationWithTimeout(String name, Runnable onAnimationEnd) {
        final AtomicBoolean isFirst = new AtomicBoolean(true);
        final Runnable onAnimationEndOrTimeout = () -> {
            if (isFirst.getAndSet(false)) {
                // TODO(b/541205476) - Investigate whether we can remove the timeout logic.
                mHandler.removeMessages(USER_SWITCHING_DIALOG_ANIMATION_TIMEOUT_MSG);
                onAnimationEnd.run();
            }
        };
        mHandler.postDelayed(() -> {
            Slog.w(TAG, name + " animation not completed in " + ANIMATION_TIMEOUT_MS + " ms");
            mDisableAnimations = true;
            // Hop to the UI thread to run the callbacks since they touch views.
            UiThread.getHandler().post(onAnimationEndOrTimeout);
        }, USER_SWITCHING_DIALOG_ANIMATION_TIMEOUT_MSG, ANIMATION_TIMEOUT_MS);

        return onAnimationEndOrTimeout;
    }

    protected void configureWindow() {
        final Window window = getWindow();
        final WindowManager.LayoutParams attrs = window.getAttributes();

        attrs.privateFlags = WindowManager.LayoutParams.PRIVATE_FLAG_SYSTEM_ERROR
                | WindowManager.LayoutParams.SYSTEM_FLAG_SHOW_FOR_ALL_USERS;
        attrs.layoutInDisplayCutoutMode =
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;

        applyExtraWindowAttributes(attrs);

        window.setAttributes(attrs);
        window.setBackgroundDrawableResource(android.R.color.transparent);
        window.setType(WindowManager.LayoutParams.TYPE_SYSTEM_ERROR);
        window.setDecorFitsSystemWindows(false);
    }

    protected void applyExtraWindowAttributes(WindowManager.LayoutParams attrs) {
    }

    protected String getTextMessage() {
        final Resources res = mContext.getResources();

        if (UserManager.isDeviceInDemoMode(mContext)) {
            return res.getString(mOldUser.isDemo()
                    ? R.string.demo_restarting_message
                    : R.string.demo_starting_message);
        }

        if (mSwitchingFromUserMessage != null || mSwitchingToUserMessage != null) {
            if (mSwitchingFromUserMessage != null && mSwitchingToUserMessage != null) {
                return mSwitchingFromUserMessage + " " + mSwitchingToUserMessage;
            }
            return Objects.requireNonNullElse(mSwitchingFromUserMessage, mSwitchingToUserMessage);
        }

        if (isLogout()) {
            return res.getString(R.string.user_logging_out_message);
        }

        if (Flags.userSwitchingDialogGuestUserMessage() && mNewUser.isGuest()) {
            return res.getString(R.string.user_switching_message_guest_user);
        }

        if (Flags.userSwitchingDialogNewUserMessage() && !mNewUser.isInitialized()) {
            return res.getString(R.string.user_switching_message_new_user);
        }

        return res.getString(R.string.user_switching_message, mNewUser.name);
    }

    protected abstract boolean isLogout();

}
