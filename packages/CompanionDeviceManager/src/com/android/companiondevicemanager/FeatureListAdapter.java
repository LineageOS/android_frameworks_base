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

import android.companion.CompanionDeviceManager;
import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import java.util.List;

class FeatureListAdapter extends RecyclerView.Adapter<FeatureListAdapter.ViewHolder> {
    private final Context mContext;
    private List<Integer> mFeatures;

    FeatureListAdapter(Context context) {
        mContext = context;
    }

    @NonNull
    @Override
    public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View view = LayoutInflater.from(parent.getContext()).inflate(
                R.layout.list_item_trust_feature, parent, false);
        return new ViewHolder(view);
    }

    @Override
    public void onBindViewHolder(@NonNull ViewHolder holder, int position) {
        int feature = mFeatures.get(position);
        holder.mFeatureIcon.setImageResource(R.drawable.ic_warning);

        if (feature == CompanionDeviceManager.TRUST_TYPE_SCREEN_AUTOMATION) {
            holder.mFeatureName.setText(R.string.trust_type_screen_automation_title);
            holder.mFeatureSummary.setText(R.string.trust_type_screen_automation_summary);
        } else if (feature == CompanionDeviceManager.TRUST_TYPE_PROACTIVE_ASSISTANCE) {
            holder.mFeatureName.setText(R.string.trust_type_proactive_assistance_title);
            holder.mFeatureSummary.setText(R.string.trust_type_proactive_assistance_summary);
        } else {
            holder.mFeatureName.setText("Unknown feature");
            holder.mFeatureSummary.setText("Unknown feature summary");
        }
    }

    @Override
    public int getItemCount() {
        return mFeatures != null ? mFeatures.size() : 0;
    }

    static class ViewHolder extends RecyclerView.ViewHolder {
        private final TextView mFeatureName;
        private final TextView mFeatureSummary;
        private final ImageView mFeatureIcon;

        ViewHolder(View itemView) {
            super(itemView);
            mFeatureName = itemView.findViewById(R.id.feature_name);
            mFeatureSummary = itemView.findViewById(R.id.feature_summary);
            mFeatureIcon = itemView.findViewById(R.id.feature_icon);
        }
    }

    void setFeatureType(List<Integer> features) {
        mFeatures = features;
        notifyDataSetChanged();
    }
}
