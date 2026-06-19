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

package com.android.server.allowlist;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.content.pm.SignedPackage;
import android.content.pm.SignedPackageWithMetadata;
import android.os.Bundle;
import android.os.allowlist.AllowlistManager;
import android.os.allowlist.AllowlistRequest;
import android.os.allowlist.AllowlistResponse;
import android.os.allowlist.SignedPackageMultiMap;
import android.os.allowlist.SignedPackageWithMetadataMultiMap;
import android.util.ArrayMap;
import android.util.ArraySet;

import com.android.internal.util.CollectionUtils;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Shell command util methods for {@link AllowlistService}.
 */
final class AllowlistShellUtils {

    /**
     * Filter the request if there is a list of allowed packages provided through Shell.
     * @param request {@link AllowlistRequest}
     * @param shellAllowlist A list of {@link SignedPackage} provided through Shell
     * @return A list of {@link SignedPackage}
     */
    @NonNull
    public static ArrayList<SignedPackage> filterShellAllowlist(@NonNull AllowlistRequest request,
            @Nullable List<SignedPackage> shellAllowlist) {
        ArrayList<SignedPackage> allowedPackages = new ArrayList<>();
        if (shellAllowlist == null) {
            return allowedPackages;
        }

        ArrayList<SignedPackage> filterPackages = request.getData().getParcelableArrayList(
                AllowlistManager.REQUEST_KEY_FILTER_PACKAGES, SignedPackage.class);

        if (CollectionUtils.isEmpty(filterPackages)) {
            // Return allowlist without filtering
            allowedPackages = new ArrayList<>(shellAllowlist);
        } else {
            ArraySet<SignedPackage> filterPackageSet = new ArraySet<>(filterPackages);
            for (SignedPackage signedPackage : shellAllowlist) {
                if (signedPackage.isWildcardPackageName()
                        || filterPackageSet.contains(signedPackage)) {
                    allowedPackages.add(signedPackage);
                }
            }
        }
        return allowedPackages;
    }

    /**
     * Filter the request if there is an allowed package to targets mapping provided through Shell.
     * @param request {@link AllowlistRequest}
     * @param shellAllowlist A {@link SignedPackageMultiMap} provided through Shell
     * @return A {@link SignedPackageMultiMap}
     */
    @NonNull
    public static SignedPackageMultiMap filterShellAllowlist(@NonNull AllowlistRequest request,
            @Nullable SignedPackageMultiMap shellAllowlist) {
        Map<SignedPackage, List<SignedPackage>> filteredMap = new ArrayMap<>();
        if (shellAllowlist == null) {
            return new SignedPackageMultiMap(filteredMap);
        }

        ArrayList<SignedPackage> filterPackages = request.getData().getParcelableArrayList(
                AllowlistManager.REQUEST_KEY_FILTER_PACKAGES, SignedPackage.class);

        ArrayList<SignedPackage> filterTargets = request.getData().getParcelableArrayList(
                AllowlistManager.REQUEST_KEY_FILTER_TARGETS, SignedPackage.class);

        Map<SignedPackage, List<SignedPackage>> allowedAgentsAndTargets = shellAllowlist.getMap();

        for (Map.Entry<SignedPackage, List<SignedPackage>> entry :
                allowedAgentsAndTargets.entrySet()) {
            if (entry.getKey().isWildcardPackageName()
                    || CollectionUtils.isEmpty(filterPackages)
                    || filterPackages.contains(entry.getKey())) {
                ArrayList<SignedPackage> allowedTargets = new ArrayList<>();
                if (CollectionUtils.isEmpty(filterTargets)) {
                    // Return all allowed targets
                    allowedTargets.addAll(entry.getValue());
                } else {
                    for (SignedPackage signedPackage : entry.getValue()) {
                        if (signedPackage.isWildcardPackageName()
                                || filterTargets.contains(signedPackage)) {
                            allowedTargets.add(signedPackage);
                        }
                    }
                }
                filteredMap.put(entry.getKey(), allowedTargets);
            }
        }

        return new SignedPackageMultiMap(filteredMap);
    }

    /**
     * Filter the request if there is a list of allowed packages with metadata provided
     * through Shell.
     * @param request {@link AllowlistRequest}
     * @param shellAllowlist A list of {@link SignedPackageWithMetadata} provided through Shell
     * @return A list of {@link SignedPackageWithMetadata}
     */
    @NonNull
    public static ArrayList<SignedPackageWithMetadata> filterShellAllowlistMetadata(
            @NonNull AllowlistRequest request,
            @Nullable List<SignedPackageWithMetadata> shellAllowlist) {
        ArrayList<SignedPackageWithMetadata> allowedPackages = new ArrayList<>();
        if (shellAllowlist == null) {
            return allowedPackages;
        }

        ArrayList<SignedPackage> filterPackages = request.getData().getParcelableArrayList(
                AllowlistManager.REQUEST_KEY_FILTER_PACKAGES, SignedPackage.class);

        if (CollectionUtils.isEmpty(filterPackages)) {
            // Return allowlist without filtering
            allowedPackages = new ArrayList<>(shellAllowlist);
        } else {
            ArraySet<SignedPackage> filterPackageSet = new ArraySet<>(filterPackages);
            for (SignedPackageWithMetadata packageWithMetadata : shellAllowlist) {
                SignedPackage signedPackage = packageWithMetadata.getSignedPackage();
                if (signedPackage.isWildcardPackageName()
                        || filterPackageSet.contains(signedPackage)) {
                    allowedPackages.add(packageWithMetadata);
                }
            }
        }
        return allowedPackages;
    }

    /**
     * Filter the request if there is an allowed package to targets mapping with metadata provided
     * through Shell.
     * @param request {@link AllowlistRequest}
     * @param shellAllowlist A {@link SignedPackageWithMetadataMultiMap} provided through Shell
     * @return A {@link SignedPackageWithMetadataMultiMap}
     */
    @NonNull
    public static SignedPackageWithMetadataMultiMap filterShellAllowlist(
            @NonNull AllowlistRequest request,
            @Nullable SignedPackageWithMetadataMultiMap shellAllowlist) {
        Map<SignedPackageWithMetadata, List<SignedPackageWithMetadata>> filteredMap =
                new ArrayMap<>();
        if (shellAllowlist == null) {
            return new SignedPackageWithMetadataMultiMap(filteredMap);
        }

        ArrayList<SignedPackage> filterPackages = request.getData().getParcelableArrayList(
                AllowlistManager.REQUEST_KEY_FILTER_PACKAGES, SignedPackage.class);

        ArrayList<SignedPackage> filterTargets = request.getData().getParcelableArrayList(
                AllowlistManager.REQUEST_KEY_FILTER_TARGETS, SignedPackage.class);

        Map<SignedPackageWithMetadata, List<SignedPackageWithMetadata>> allowedAgentsAndTargets =
                shellAllowlist.getMap();

        for (Map.Entry<SignedPackageWithMetadata, List<SignedPackageWithMetadata>> entry :
                allowedAgentsAndTargets.entrySet()) {
            if (entry.getKey().getSignedPackage().isWildcardPackageName()
                    || CollectionUtils.isEmpty(filterPackages)
                    || filterPackages.contains(entry.getKey().getSignedPackage())) {
                ArrayList<SignedPackageWithMetadata> allowedTargets = new ArrayList<>();
                if (CollectionUtils.isEmpty(filterTargets)) {
                    // Return all allowed targets
                    allowedTargets.addAll(entry.getValue());
                } else {
                    for (SignedPackageWithMetadata target : entry.getValue()) {
                        if (target.getSignedPackage().isWildcardPackageName()
                                || filterTargets.contains(target.getSignedPackage())) {
                            allowedTargets.add(target);
                        }
                    }
                }
                filteredMap.put(entry.getKey(), allowedTargets);
            }
        }

        return new SignedPackageWithMetadataMultiMap(filteredMap);
    }

    /**
     * Merge the filtered Shell allowlist with the actual response from the provider in an additive
     * way. If the original AllowlistResponse status code is not
     * {@link AllowlistManager#RESPONSE_STATUS_SUCCESS}, it will be overridden to
     * {@link AllowlistManager#RESPONSE_STATUS_SUCCESS}.
     * @param baseResponse {@link AllowlistResponse}
     * @param filteredShellAllowlist A list of {@link SignedPackage}
     * @return A {@link AllowlistResponse}
     */
    @NonNull
    public static AllowlistResponse mergeFilteredAllowlistWithResponse(
            @Nullable AllowlistResponse baseResponse,
            @NonNull ArrayList<SignedPackage> filteredShellAllowlist) {
        Bundle data = baseResponse == null ? Bundle.EMPTY : baseResponse.getData();
        ArrayList<SignedPackage> allowedPackages = data.getParcelableArrayList(
                AllowlistManager.RESPONSE_KEY_ALLOWED_PACKAGES, SignedPackage.class);
        if (allowedPackages == null) {
            allowedPackages = new ArrayList<>();
        }

        ArraySet<SignedPackage> mergedSet = new ArraySet<>(allowedPackages);
        mergedSet.addAll(filteredShellAllowlist);

        Bundle newData = new Bundle(data);
        newData.putParcelableArrayList(AllowlistManager.RESPONSE_KEY_ALLOWED_PACKAGES,
                new ArrayList<>(mergedSet));
        return new AllowlistResponse(AllowlistManager.RESPONSE_STATUS_SUCCESS, newData);
    }

    /**
     * Merge the filtered Shell allowlist with the actual response from the provider in an additive
     * way. If the original AllowlistResponse status code is not
     * {@link AllowlistManager#RESPONSE_STATUS_SUCCESS}, it will be overridden to
     * {@link AllowlistManager#RESPONSE_STATUS_SUCCESS}.
     * @param baseResponse {@link AllowlistResponse}
     * @param filteredShellAllowlist A {@link SignedPackageMultiMap}
     * @return A {@link AllowlistResponse}
     */
    @NonNull
    public static AllowlistResponse mergeFilteredAllowlistWithResponse(
            @Nullable AllowlistResponse baseResponse,
            @NonNull SignedPackageMultiMap filteredShellAllowlist) {
        Bundle data = baseResponse == null ? Bundle.EMPTY : baseResponse.getData();
        SignedPackageMultiMap baseMultiMap = data.getParcelable(
                AllowlistManager.RESPONSE_KEY_ALLOWED_PACKAGE_MULTI_MAP,
                SignedPackageMultiMap.class);

        Map<SignedPackage, List<SignedPackage>> resultMap = new ArrayMap<>();
        if (baseMultiMap != null) {
            resultMap.putAll(baseMultiMap.getMap());
        }

        for (Map.Entry<SignedPackage, List<SignedPackage>> entry :
                filteredShellAllowlist.getMap().entrySet()) {
            SignedPackage signedPackage = entry.getKey();
            List<SignedPackage> targets = entry.getValue();

            resultMap.compute(signedPackage, (k, existingTargets) -> {
                if (existingTargets == null) {
                    return new ArrayList<>(targets);
                } else {
                    ArraySet<SignedPackage> mergedTargets = new ArraySet<>(existingTargets);
                    mergedTargets.addAll(targets);
                    return new ArrayList<>(mergedTargets);
                }
            });
        }

        Bundle newData = new Bundle(data);
        newData.putParcelable(AllowlistManager.RESPONSE_KEY_ALLOWED_PACKAGE_MULTI_MAP,
                new SignedPackageMultiMap(resultMap));

        return new AllowlistResponse(AllowlistManager.RESPONSE_STATUS_SUCCESS, newData);
    }

    /**
     * Merge the filtered Shell allowlist with the actual response from the provider in an additive
     * way. If the original AllowlistResponse status code is not
     * {@link AllowlistManager#RESPONSE_STATUS_SUCCESS}, it will be overridden to
     * {@link AllowlistManager#RESPONSE_STATUS_SUCCESS}.
     * @param baseResponse {@link AllowlistResponse}
     * @param filteredShellAllowlist A list of {@link SignedPackageWithMetadata}
     * @return A {@link AllowlistResponse}
     */
    @NonNull
    public static AllowlistResponse mergeFilteredAllowlistWithResponse(
            @Nullable AllowlistResponse baseResponse,
            @NonNull List<SignedPackageWithMetadata> filteredShellAllowlist) {
        Bundle data = baseResponse == null ? Bundle.EMPTY : baseResponse.getData();
        ArrayList<SignedPackageWithMetadata> allowedMetadataPackages =
                data.getParcelableArrayList(
                        AllowlistManager.RESPONSE_KEY_ALLOWED_PACKAGES_WITH_METADATA,
                        SignedPackageWithMetadata.class);
        if (allowedMetadataPackages == null) {
            allowedMetadataPackages = new ArrayList<>();
        }

        ArraySet<SignedPackageWithMetadata> mergedSet = new ArraySet<>(allowedMetadataPackages);
        mergedSet.addAll(filteredShellAllowlist);

        Bundle newData = new Bundle(data);
        newData.putParcelableArrayList(
                AllowlistManager.RESPONSE_KEY_ALLOWED_PACKAGES_WITH_METADATA,
                new ArrayList<>(mergedSet));

        return new AllowlistResponse(AllowlistManager.RESPONSE_STATUS_SUCCESS, newData);
    }

    /**
     * Merge the filtered Shell allowlist with the actual response from the provider in an additive
     * way. If the original AllowlistResponse status code is not
     * {@link AllowlistManager#RESPONSE_STATUS_SUCCESS}, it will be overridden to
     * {@link AllowlistManager#RESPONSE_STATUS_SUCCESS}.
     * @param baseResponse {@link AllowlistResponse}
     * @param filteredShellAllowlist A {@link SignedPackageWithMetadataMultiMap}
     * @return A {@link AllowlistResponse}
     */
    @NonNull
    public static AllowlistResponse mergeFilteredAllowlistWithResponse(
            @Nullable AllowlistResponse baseResponse,
            @NonNull SignedPackageWithMetadataMultiMap filteredShellAllowlist) {
        Bundle data = baseResponse == null ? Bundle.EMPTY : baseResponse.getData();
        SignedPackageWithMetadataMultiMap baseMetadataMultiMap =
                data.getParcelable(
                        AllowlistManager.RESPONSE_KEY_ALLOWED_PACKAGE_WITH_METADATA_MULTI_MAP,
                        SignedPackageWithMetadataMultiMap.class);

        Map<SignedPackageWithMetadata, List<SignedPackageWithMetadata>>
                resultMetadataMap = new ArrayMap<>();
        if (baseMetadataMultiMap != null) {
            resultMetadataMap.putAll(baseMetadataMultiMap.getMap());
        }

        for (Map.Entry<SignedPackageWithMetadata, List<SignedPackageWithMetadata>> entry :
                filteredShellAllowlist.getMap().entrySet()) {
            SignedPackageWithMetadata signedPackage = entry.getKey();
            List<SignedPackageWithMetadata> targets = entry.getValue();

            resultMetadataMap.compute(signedPackage, (k, existingTargets) -> {
                if (existingTargets == null) {
                    return new ArrayList<>(targets);
                } else {
                    ArraySet<SignedPackageWithMetadata> mergedTargets =
                            new ArraySet<>(existingTargets);
                    mergedTargets.addAll(targets);
                    return new ArrayList<>(mergedTargets);
                }
            });
        }

        Bundle newData = new Bundle(data);
        newData.putParcelable(
                AllowlistManager.RESPONSE_KEY_ALLOWED_PACKAGE_WITH_METADATA_MULTI_MAP,
                new SignedPackageWithMetadataMultiMap(resultMetadataMap));

        return new AllowlistResponse(AllowlistManager.RESPONSE_STATUS_SUCCESS, newData);
    }
}
