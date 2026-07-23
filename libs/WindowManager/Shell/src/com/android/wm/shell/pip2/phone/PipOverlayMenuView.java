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

package com.android.wm.shell.pip2.phone;

import android.app.PendingIntent;
import android.app.RemoteAction;
import android.content.Context;
import android.os.Trace;
import android.util.AttributeSet;
import android.view.View;
import android.widget.Button;
import android.widget.FrameLayout;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.android.wm.shell.R;

import java.util.List;

/**
 * Overlay menu view that sits on top of standard or UMO menu views.
 * It is shown conditionally based on the presence of overlay actions in PictureInPictureParams.
 */
public class PipOverlayMenuView extends FrameLayout {

    private static final String TRACE_SECTION_SHOW_CTA = "PipOverlayMenu::showCta";

    private Button mPrimaryActionView;
    private Button mNonPrimaryActionView;
    private boolean mHasOverlayActions = false;

    public PipOverlayMenuView(@NonNull Context context) {
        super(context);
    }

    public PipOverlayMenuView(@NonNull Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
    }

    public PipOverlayMenuView(@NonNull Context context, @Nullable AttributeSet attrs,
            int defStyleAttr) {
        super(context, attrs, defStyleAttr);
    }

    @Override
    protected void onFinishInflate() {
        super.onFinishInflate();
        mPrimaryActionView = findViewById(R.id.primary_overlay_action);
        mNonPrimaryActionView = findViewById(R.id.non_primary_overlay_action);
    }

    /**
     * @return whether this overlay menu currently has active overlay actions.
     */
    public boolean hasOverlayActions() {
        return mHasOverlayActions;
    }

    /**
     * Sets the overlay actions to be rendered in this view.
     */
    public void setOverlayActions(@Nullable List<RemoteAction> overlayActions,
            @Nullable RemoteAction primaryOverlayAction) {
        if (!android.app.Flags.enablePipOverlayActions()
                || overlayActions == null || overlayActions.isEmpty()) {
            mHasOverlayActions = false;
            setVisibility(View.GONE);
            if (mPrimaryActionView != null) {
                mPrimaryActionView.setVisibility(View.GONE);
            }
            if (mNonPrimaryActionView != null) {
                mNonPrimaryActionView.setVisibility(View.GONE);
            }
            return;
        }

        mHasOverlayActions = true;
        setVisibility(View.VISIBLE);

        RemoteAction primary = primaryOverlayAction;
        RemoteAction nonPrimary = null;

        for (RemoteAction action : overlayActions) {
            if (primary != null && isSameAction(action, primary)) {
                continue;
            }
            if (nonPrimary == null) {
                nonPrimary = action;
            }
        }

        if (primary == null && !overlayActions.isEmpty()) {
            primary = overlayActions.get(0);
            if (overlayActions.size() > 1) {
                nonPrimary = overlayActions.get(1);
            }
        }

        Trace.beginSection(TRACE_SECTION_SHOW_CTA);
        if (mPrimaryActionView != null) {
            if (primary != null) {
                bindActionView(mPrimaryActionView, primary);
                mPrimaryActionView.setVisibility(View.VISIBLE);
            } else {
                mPrimaryActionView.setVisibility(View.GONE);
            }
        }

        if (mNonPrimaryActionView != null) {
            if (nonPrimary != null) {
                bindActionView(mNonPrimaryActionView, nonPrimary);
                mNonPrimaryActionView.setVisibility(View.VISIBLE);
            } else {
                mNonPrimaryActionView.setVisibility(View.GONE);
            }
        }
        Trace.endSection();
    }

    private boolean isSameAction(RemoteAction a, RemoteAction b) {
        return a != null && b != null && a.getActionIntent().equals(b.getActionIntent());
    }

    private void bindActionView(Button button, RemoteAction action) {
        button.setText(action.getTitle());
        button.setContentDescription(action.getContentDescription());
        button.setEnabled(action.isEnabled());
        button.setOnClickListener(v -> {
            try {
                action.getActionIntent().send();
            } catch (PendingIntent.CanceledException e) {
                // Ignore or log
            }
        });
    }
}
