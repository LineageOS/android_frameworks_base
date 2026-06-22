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

package com.android.companiondevicemanager;

import static com.android.companiondevicemanager.CompanionDeviceResources.TRUST_TYPE_SUMMARIES;
import static com.android.companiondevicemanager.CompanionDeviceResources.TRUST_TYPE_TITLES;

import android.content.Context;
import android.util.SparseBooleanArray;
import android.view.KeyEvent;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.ImageButton;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import java.util.List;

class TrustTypeListAdapter extends RecyclerView.Adapter<TrustTypeListAdapter.ViewHolder> {
    private final Context mContext;
    private List<Integer> mTrustTypes;
    private final SparseBooleanArray mExpandedPositions = new SparseBooleanArray();

    TrustTypeListAdapter(Context context) {
        mContext = context;
    }

    @NonNull
    @Override
    public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View view = LayoutInflater.from(parent.getContext()).inflate(
                R.layout.list_item_trust_type, parent, false);
        return new ViewHolder(view);
    }

    @Override
    public void onBindViewHolder(@NonNull ViewHolder holder, int position) {
        int trustType = mTrustTypes.get(position);

        Integer titleRes = TRUST_TYPE_TITLES.get(trustType);
        Integer summaryRes = TRUST_TYPE_SUMMARIES.get(trustType);

        if (titleRes != null) {
            holder.mTrustTypeName.setText(titleRes);
        } else {
            holder.mTrustTypeName.setText("Unknown trust type");
        }

        if (summaryRes != null) {
            holder.mTrustTypeSummary.setText(summaryRes);
        } else {
            holder.mTrustTypeSummary.setText("Unknown trust type summary");
        }

        holder.itemView.setClickable(true);
        holder.itemView.setFocusable(true);
        holder.mExpandButton.setFocusable(false);
        holder.mExpandButton.setClickable(false);

        boolean isExpanded = mExpandedPositions.get(position);
        // Handle Enter/Center DPAD keys
        holder.itemView.setOnKeyListener((v, keyCode, event) -> {
            if (event.getAction() == KeyEvent.ACTION_DOWN
                    && (keyCode == KeyEvent.KEYCODE_ENTER
                    || keyCode == KeyEvent.KEYCODE_DPAD_CENTER)) {
                v.callOnClick();
                return true;
            }
            return false;
        });

        holder.mTrustTypeSummary.setVisibility(isExpanded ? View.VISIBLE : View.GONE);
        holder.mExpandButton.setVisibility(View.VISIBLE);
        holder.mExpandButton.setImageResource(isExpanded
                ? R.drawable.btn_expand_less
                : R.drawable.btn_expand_more);

        int statusRes = isExpanded ? R.string.permission_collapse : R.string.permission_expand;
        setAccessibility(holder.itemView, trustType, AccessibilityNodeInfo.ACTION_CLICK, statusRes);

        holder.itemView.setOnClickListener(v -> {
            boolean willExpand = !isExpanded;
            mExpandedPositions.put(position, willExpand);

            boolean hadHardwareFocus = v.isFocused();

            if (hadHardwareFocus) {
                v.clearFocus();
            }
            notifyItemChanged(position);

            v.postDelayed(() -> {
                RecyclerView recyclerView = (RecyclerView) v.getParent();
                if (recyclerView == null) return;

                RecyclerView.ViewHolder currentHolder =
                        recyclerView.findViewHolderForAdapterPosition(position);
                if (currentHolder != null) {
                    if (willExpand) {
                        View summaryView = currentHolder.itemView.findViewById(
                                R.id.trust_type_summary);
                        if (summaryView != null && summaryView.getVisibility()
                                == View.VISIBLE) {
                            summaryView.performAccessibilityAction(
                                    AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS, null);
                        }
                    }
                    if (hadHardwareFocus) {
                        currentHolder.itemView.requestFocus();
                    }
                }
            }, 200);
        });
    }

    @Override
    public int getItemCount() {
        return mTrustTypes != null ? mTrustTypes.size() : 0;
    }

    static class ViewHolder extends RecyclerView.ViewHolder {
        private final TextView mTrustTypeName;
        private final TextView mTrustTypeSummary;
        private final ImageButton mExpandButton;

        ViewHolder(View itemView) {
            super(itemView);
            mTrustTypeName = itemView.findViewById(R.id.trust_type_name);
            mTrustTypeSummary = itemView.findViewById(R.id.trust_type_summary);
            mExpandButton = itemView.findViewById(R.id.trust_type_expand_button);
        }
    }

    private void setAccessibility(View view, int trustType, int action, int statusResourceId) {
        Integer titleRes = TRUST_TYPE_TITLES.get(trustType);
        if (titleRes == null) {
            return;
        }
        final String featureTitle = mContext.getString(titleRes);
        view.setAccessibilityDelegate(new View.AccessibilityDelegate() {
            @Override
            public void onInitializeAccessibilityNodeInfo(View host, AccessibilityNodeInfo info) {
                super.onInitializeAccessibilityNodeInfo(host, info);
                info.addAction(new AccessibilityNodeInfo.AccessibilityAction(action,
                        Utils.getHtmlFromResources(mContext, statusResourceId, featureTitle)));
            }
        });
    }

    void setTrustTypes(List<Integer> trustTypes) {
        mTrustTypes = trustTypes;
        notifyDataSetChanged();
    }
}
