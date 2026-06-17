/*
 * Copyright (C) 2015 The Android Open Source Project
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

package com.android.systemui.statusbar.notification.row;


import static android.app.Notification.COLOR_INVALID;

import android.annotation.Nullable;
import android.content.Context;
import android.graphics.Typeface;
import android.text.TextUtils;
import android.util.AttributeSet;
import android.view.View;
import android.widget.TextView;

import androidx.annotation.ColorInt;

import com.android.keyguard.AlphaOptimizedLinearLayout;
import com.android.systemui.res.R;
import com.android.systemui.statusbar.CrossFadeHelper;
import com.android.systemui.statusbar.TransformableView;
import com.android.systemui.statusbar.notification.NotificationFadeAware;
import com.android.systemui.statusbar.notification.TransformState;
import com.android.systemui.statusbar.notification.ViewTransformationHelper;
import com.android.systemui.statusbar.notification.collection.coordinator.shared.NotificationSummarizationAllowAnimation;
import com.android.systemui.statusbar.notification.row.ui.viewmodel.SingleLineViewPayload;

/**
 * A hybrid view which may contain information about one ore more notifications.
 */
public class HybridNotificationView extends AlphaOptimizedLinearLayout
        implements TransformableView, NotificationFadeAware {

    protected final ViewTransformationHelper mTransformationHelper = new ViewTransformationHelper();
    protected TextView mTitleView;
    protected TextView mTextView;
    protected int mTextColor = COLOR_INVALID;
    private static final int MAX_SUMMARIZATION_LINES = 1;

    public HybridNotificationView(Context context) {
        this(context, null);
    }

    public HybridNotificationView(Context context, @Nullable AttributeSet attrs) {
        this(context, attrs, 0);
    }

    public HybridNotificationView(Context context, @Nullable AttributeSet attrs, int defStyleAttr) {
        this(context, attrs, defStyleAttr, 0);
    }

    public HybridNotificationView(Context context, @Nullable AttributeSet attrs, int defStyleAttr,
            int defStyleRes) {
        super(context, attrs, defStyleAttr, defStyleRes);
    }

    public TextView getTitleView() {
        return mTitleView;
    }

    public TextView getTextView() {
        return mTextView;
    }

    /**
     * Get layout resource for this view based on SingleLineViewPayload.
     */
    public static int getLayoutResource(SingleLineViewPayload payload) {
        return switch (payload) {
            case SingleLineViewPayload.ConversationData ignored ->
                    R.layout.notification_hybrid_conversation;
            case SingleLineViewPayload.MetricPayload ignored ->
                    R.layout.notification_hybrid_metric;
            case SingleLineViewPayload.StandardPayload ignored ->
                    R.layout.notification_hybrid;
            case null, default -> throw new IllegalArgumentException("Unknown payload type");
        };
    }

    @Override
    protected void onFinishInflate() {
        super.onFinishInflate();
        resolveThemeTextColors();
        mTitleView = findViewById(R.id.notification_title);
        mTextView = findViewById(R.id.notification_text);
        applyTextColor(mTitleView, mTextColor);
        applyTextColor(mTextView, mTextColor);
        mTransformationHelper.setCustomTransformation(
                new FadeOutAndDownWithTitleTransformation(mTextView),
                TRANSFORMING_VIEW_TEXT);
        mTransformationHelper.addTransformedView(TRANSFORMING_VIEW_TITLE, mTitleView);
        mTransformationHelper.addTransformedView(TRANSFORMING_VIEW_TEXT, mTextView);
    }

    protected void applyTextColor(TextView textView, @ColorInt int textColor) {
        if (textColor != COLOR_INVALID) {
            textView.setTextColor(textColor);
        }
    }

    private void resolveThemeTextColors() {
        mTextColor = mContext.getColor(com.android.internal.R.color.materialColorOnSurface);
    }

    public void bind(@Nullable CharSequence title, @Nullable CharSequence text,
            @Nullable CharSequence summarization) {
        mTitleView.setText(title != null ? title.toString() : title);
        mTitleView.setVisibility(TextUtils.isEmpty(title) ? GONE : VISIBLE);
        if (TextUtils.isEmpty(summarization)) {
            if (TextUtils.isEmpty(text)) {
                mTextView.setVisibility(GONE);
                mTextView.setText(null);
            } else {
                mTextView.setVisibility(VISIBLE);
                mTextView.setText(text.toString());
            }
            mTextView.setSingleLine(true);
            mTextView.setMaxLines(1);
        } else {
            mTextView.setVisibility(VISIBLE);
            mTextView.setText(summarization);
            mTextView.setSingleLine(false);
            mTextView.setMaxLines(MAX_SUMMARIZATION_LINES);
            mTextView.setTypeface(Typeface.create("variable-body-medium", Typeface.ITALIC));
        }
        requestLayout();
    }

    @Override
    public TransformState getCurrentState(int fadingView) {
        return mTransformationHelper.getCurrentState(fadingView);
    }

    @Override
    public void transformTo(TransformableView notification, Runnable endRunnable) {
        mTransformationHelper.transformTo(notification, endRunnable);
    }

    @Override
    public void transformTo(TransformableView notification, float transformationAmount) {
        mTransformationHelper.transformTo(notification, transformationAmount);
    }

    @Override
    public void transformFrom(TransformableView notification) {
        mTransformationHelper.transformFrom(notification);
    }

    @Override
    public void transformFrom(TransformableView notification, float transformationAmount) {
        mTransformationHelper.transformFrom(notification, transformationAmount);
    }

    @Override
    public void setVisible(boolean visible) {
        setVisibility(visible ? View.VISIBLE : View.INVISIBLE);
        mTransformationHelper.setVisible(visible);
    }

    @Override
    public void setNotificationFaded(boolean faded) {}

    protected static class FadeOutAndDownWithTitleTransformation extends
            ViewTransformationHelper.CustomTransformation {

        private final View mView;

        public FadeOutAndDownWithTitleTransformation(View view) {
            mView = view;
        }

        @Override
        public boolean transformTo(TransformState ownState, TransformableView notification,
                float transformationAmount) {
            // We want to transform to the same y location as the title
            TransformState otherState = notification.getCurrentState(TRANSFORMING_VIEW_TITLE);
            CrossFadeHelper.fadeOut(mView, transformationAmount);
            if (otherState != null) {
                ownState.transformViewVerticalTo(otherState, transformationAmount);
                otherState.recycle();
            }
            return true;
        }

        @Override
        public boolean transformFrom(TransformState ownState,
                TransformableView notification, float transformationAmount) {
            // We want to transform from the same y location as the title
            TransformState otherState = notification.getCurrentState(TRANSFORMING_VIEW_TITLE);
            CrossFadeHelper.fadeIn(mView, transformationAmount, true /* remap */);
            if (otherState != null) {
                ownState.transformViewVerticalFrom(otherState, transformationAmount);
                otherState.recycle();
            }
            return true;
        }
    }

    /**
     * Binds animation callbacks for drawables in ImageSpans in the text view.
     */
    public void bindAnimationCallbacks() {
        if (mTextView != null && NotificationSummarizationAllowAnimation.isEnabled()) {
            ImageSpanHandlingDrawable.bindSpansForTextView(mTextView);
        }
    }
}
