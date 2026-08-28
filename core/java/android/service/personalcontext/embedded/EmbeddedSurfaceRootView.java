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

package android.service.personalcontext.embedded;

import static android.service.personalcontext.embedded.InsightSurfaceSessionException.ERROR_FAILED_TO_CREATE_SESSION;

import android.annotation.Hide;
import android.content.Context;
import android.view.SurfaceControlViewHost;
import android.view.View;
import android.widget.FrameLayout;

import androidx.annotation.NonNull;

import com.android.internal.annotations.VisibleForTesting;

/**
 * Root view for the embedded surface.
 */
@Hide
public class EmbeddedSurfaceRootView extends FrameLayout {
    private InsightSurfaceClientInfo mClientInfo;
    private final SurfaceControlViewHost mHost;

    private Runnable mOnRequestLayoutAction = null;
    private final Runnable mOnRequestLayoutRunnable = () -> {
        if (mOnRequestLayoutAction != null) {
            mOnRequestLayoutAction.run();
        }
    };

    public EmbeddedSurfaceRootView(
            @NonNull Context context,
            @NonNull InsightSurfaceClientInfo clientInfo,
            @NonNull SurfaceControlViewHost host) {
        super(context);
        mClientInfo = clientInfo;
        mHost = host;
    }

    @Override
    public void requestLayout() {
        removeCallbacks(mOnRequestLayoutRunnable);
        if (mOnRequestLayoutAction != null) {
            post(mOnRequestLayoutRunnable);
        }

        super.requestLayout();
    }

    /**
     * Return the root view's {@link InsightSurfaceClientInfo} reference.
     */
    @NonNull
    public InsightSurfaceClientInfo getClientInfo() {
        return mClientInfo;
    }

    /**
     * Update the root view's {@link InsightSurfaceClientInfo} reference.
     *
     * @param clientInfo the new {@link InsightSurfaceClientInfo}
     */
    public void updateClientInfo(@NonNull InsightSurfaceClientInfo clientInfo) {
        mClientInfo = clientInfo;
        requestLayout();
    }

    /**
     * Set the root view's content view.
     *
     * @param view the {@link View} to be set as the content view
     */
    public void setContentView(View view) {
        mOnRequestLayoutAction = null;

        removeAllViews();
        addView(view);

        mOnRequestLayoutAction = this::remeasure;
        requestLayout();
    }

    /**
     * Called when the root view is being destroyed.
     */
    public void onDestroy() {
        mOnRequestLayoutAction = null;
        removeCallbacks(mOnRequestLayoutRunnable);
    }

    /**
     * Execute the on request layout action, if there is one. The is only intended to be called
     * by tests.
     */
    @VisibleForTesting
    public void executeOnRequestLayoutAction() {
        if (mOnRequestLayoutAction != null) {
            mOnRequestLayoutAction.run();
        }
    }

    private void remeasure() {
        final int prevMeasuredWidth = getMeasuredWidth();
        final int prevMeasuredHeight = getMeasuredHeight();

        try {
            measure(mClientInfo.getMeasureSpecWidth(), mClientInfo.getMeasureSpecHeight());
        } catch (Exception e) {
            // TODO(b/485873401): Create and use a better error code.
            mClientInfo.onVisualizationError(ERROR_FAILED_TO_CREATE_SESSION);
            throw e;
        }

        final int newMeasuredWidth = getMeasuredWidth();
        final int newMeasuredHeight = getMeasuredHeight();

        if (newMeasuredWidth != prevMeasuredWidth || newMeasuredHeight != prevMeasuredHeight) {
            mHost.relayout(new SurfaceControlViewHost.LayoutParams(
                            newMeasuredWidth,
                            newMeasuredHeight,
                            /* focusable= */ false));
            mClientInfo.onSizeChanged(newMeasuredWidth, newMeasuredHeight);
        }
    }
}
