/*
 * Copyright (C) 2024 The Android Open Source Project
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

package com.android.server.appfunctions;

import static android.app.appfunctions.AppFunctionRuntimeMetadata.PROPERTY_APP_FUNCTION_STATIC_METADATA_QUALIFIED_ID;
import static android.app.appfunctions.AppFunctionStaticMetadataHelper.APP_FUNCTION_INDEXER_PACKAGE;
import static android.app.appfunctions.AppFunctionStaticMetadataHelper.APP_FUNCTION_STATIC_NAMESPACE;
import static android.app.appfunctions.AppFunctionStaticMetadataHelper.PROPERTY_FUNCTION_ID;

import android.Manifest;
import android.annotation.BinderThread;
import android.annotation.Nullable;
import android.annotation.NonNull;
import android.annotation.RequiresPermission;
import android.app.appfunctions.AppFunctionRuntimeMetadata;
import android.app.appfunctions.AppFunctionStaticMetadataHelper;
import android.app.appsearch.AppSearchManager;
import android.app.appsearch.GenericDocument;
import android.app.appsearch.JoinSpec;
import android.app.appsearch.SearchResult;
import android.app.appsearch.SearchSpec;
import android.content.Context;
import android.content.pm.UserInfo;
import android.os.UserManager;
import android.util.ArrayMap;
import android.util.IndentingPrintWriter;
import com.android.server.appfunctions.dynamic.MultiUserDynamicAppFunctionRegistry;

import java.io.PrintWriter;
import java.lang.reflect.Array;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutionException;

public final class AppFunctionDumpHelper {
    private static final String TAG = AppFunctionDumpHelper.class.getSimpleName();

    private AppFunctionDumpHelper() {}

    /** Dumps the state of all app functions for all users. */
    @BinderThread
    @RequiresPermission(
            anyOf = {Manifest.permission.CREATE_USERS, Manifest.permission.MANAGE_USERS})
    public static void dumpAppFunctionsState(
            @NonNull Context context, @NonNull IndentingPrintWriter pw, @NonNull String[] args) {
        UserManager userManager = context.getSystemService(UserManager.class);
        if (userManager == null) {
            pw.println("Couldn't retrieve UserManager.");
            return;
        }

        List<UserInfo> userInfos = userManager.getAliveUsers();
        for (UserInfo userInfo : userInfos) {
            if (!userManager.isUserUnlockingOrUnlocked(userInfo.getUserHandle())) {
                continue;
            }
            pw.println(
                    "AppFunction state for user " + userInfo.getUserHandle().getIdentifier() + ":");
            pw.increaseIndent();
            dumpAppFunctionsStateForUser(
                    context.createContextAsUser(userInfo.getUserHandle(), /* flags= */ 0),
                    pw,
                    isVerboseMode(args));
            pw.decreaseIndent();
        }
    }

    private static boolean isVerboseMode(String[] args) {
        for (String arg : args) {
            if (arg.equals("--verbose") || arg.equals("-v")) {
                return true;
            }
        }

        return false;
    }

    /**
     * Returns a map where the key is the package name and the value is its appfunction state.
     *
     * @param targetPackage If not null, only return the app function state for the given package.
     *     Otherwise, return the app function state for all packages.
     */
    static Map<String, List<SearchResult>> queryAppFunctionsStateForUser(
            @NonNull Context context, @Nullable String targetPackage, boolean isVerbose)
            throws ExecutionException, InterruptedException {
        AppSearchManager appSearchManager = context.getSystemService(AppSearchManager.class);
        if (appSearchManager == null) {
            throw new IllegalStateException("Couldn't retrieve AppSearchManager.");
        }

        Map<String, List<SearchResult>> packageSearchResults = new ArrayMap<>();

        try (FutureGlobalSearchSession searchSession =
                new FutureGlobalSearchSession(appSearchManager, Runnable::run)) {
            try (FutureSearchResults futureSearchResults =
                    searchSession
                            .search(
                                    getPackageNameQuery(targetPackage),
                                    buildAppFunctionMetadataSearchSpec(isVerbose))
                            .get(); ) {
                List<SearchResult> searchResultsList;
                do {
                    searchResultsList = futureSearchResults.getNextPage().get();
                    for (SearchResult searchResult : searchResultsList) {
                        String packageName =
                                searchResult
                                        .getGenericDocument()
                                        .getPropertyString(
                                                AppFunctionStaticMetadataHelper
                                                        .PROPERTY_PACKAGE_NAME);
                        packageSearchResults
                                .computeIfAbsent(packageName, (k) -> new ArrayList<>())
                                .add(searchResult);
                    }
                } while (!searchResultsList.isEmpty());
            }
        }
        return packageSearchResults;
    }

    private static void dumpAppFunctionsStateForUser(
            @NonNull Context context, @NonNull IndentingPrintWriter pw, boolean isVerbose) {
        try {
            Map<String, List<SearchResult>> packageSearchResults =
                    queryAppFunctionsStateForUser(context, /* packageName= */ null, isVerbose);
            dumpSearchResults(pw, packageSearchResults);
        } catch (Exception e) {
            pw.println("Failed to dump AppFunction state: " + e);
        }
    }

    private static void dumpSearchResults(
            IndentingPrintWriter pw, Map<String, List<SearchResult>> packageSearchResults) {
        for (Map.Entry<String, List<SearchResult>> entry : packageSearchResults.entrySet()) {
            pw.println();
            pw.println("AppFunctionDocument(s) for package: " + entry.getKey());

            pw.increaseIndent();
            for (SearchResult result : entry.getValue()) {
                pw.println();
                if (result.getGenericDocument()
                        .getSchemaType()
                        .startsWith(AppFunctionStaticMetadataHelper.STATIC_SCHEMA_TYPE)) {
                    dumpAppFunctionMetadata(pw, result);
                } else {
                    pw.println(result.getGenericDocument().getSchemaType() + ": ");
                    pw.increaseIndent();
                    writeGenericDocumentProperties(
                            pw, result.getGenericDocument(), /* hasNext= */ false);
                    pw.decreaseIndent();
                }
            }
            pw.decreaseIndent();
        }
    }

    /** Builds the search spec for app function metadata. */
    private static SearchSpec buildAppFunctionMetadataSearchSpec(boolean isVerbose) {
        SearchSpec runtimeMetadataSearchSpec =
                new SearchSpec.Builder()
                        .addFilterPackageNames(APP_FUNCTION_INDEXER_PACKAGE)
                        .addFilterSchemas(AppFunctionRuntimeMetadata.RUNTIME_SCHEMA_TYPE)
                        .build();
        JoinSpec joinSpec =
                new JoinSpec.Builder(PROPERTY_APP_FUNCTION_STATIC_METADATA_QUALIFIED_ID)
                        .setNestedSearch(/* queryExpression= */ "", runtimeMetadataSearchSpec)
                        .build();

        return new SearchSpec.Builder()
                .addFilterPackageNames(APP_FUNCTION_INDEXER_PACKAGE)
                .addFilterNamespaces(APP_FUNCTION_STATIC_NAMESPACE)
                .setVerbatimSearchEnabled(true)
                .addFilterSchemas(
                        // Retrieve all documents if isVerbose is true.
                        isVerbose
                                ? Collections.emptyList()
                                : List.of(AppFunctionStaticMetadataHelper.STATIC_SCHEMA_TYPE))
                .setJoinSpec(joinSpec)
                .build();
    }

    private static String getPackageNameQuery(@Nullable String packageName) {
        return packageName == null ? "" : String.format("packageName:\"%s\"", packageName);
    }

    private static void dumpAppFunctionMetadata(
            IndentingPrintWriter pw, SearchResult joinedSearchResult) {
        pw.println(
                "AppFunctionMetadata for: "
                        + joinedSearchResult
                                .getGenericDocument()
                                .getPropertyString(PROPERTY_FUNCTION_ID));
        pw.increaseIndent();

        pw.println("Static Metadata:");
        pw.increaseIndent();
        writeGenericDocumentProperties(
                pw, joinedSearchResult.getGenericDocument(), /* hasNext= */ false);
        pw.decreaseIndent();

        pw.println("Runtime Metadata:");
        pw.increaseIndent();
        if (!joinedSearchResult.getJoinedResults().isEmpty()) {
            writeGenericDocumentProperties(
                    pw,
                    joinedSearchResult.getJoinedResults().getFirst().getGenericDocument(),
                    /* hasNext= */ false);
        } else {
            pw.println("No runtime metadata found.");
        }
        pw.decreaseIndent();

        pw.decreaseIndent();
    }

    private static void writeGenericDocumentProperties(
            IndentingPrintWriter pw, GenericDocument genericDocument, boolean hasNext) {
        Set<String> propertyNames = genericDocument.getPropertyNames();
        pw.println("{");
        pw.increaseIndent();
        for (String propertyName : propertyNames) {
            Object propertyValue = genericDocument.getProperty(propertyName);

            if (propertyValue instanceof GenericDocument[]) {
                GenericDocument[] documentValues = (GenericDocument[]) propertyValue;
                pw.println("\"" + propertyName + "\"" + ": [");
                pw.increaseIndent();
                for (int i = 0; i < documentValues.length; i++) {
                    GenericDocument documentValue = documentValues[i];
                    writeGenericDocumentProperties(
                            pw, documentValue, /* hasNext= */ i != documentValues.length - 1);
                }
                pw.decreaseIndent();
                pw.println("]");
            } else {
                pw.print("\"" + propertyName + "\"" + ": [");
                int propertyArrLength = Array.getLength(propertyValue);
                for (int i = 0; i < propertyArrLength; i++) {
                    Object propertyElement = Array.get(propertyValue, i);
                    if (propertyElement instanceof String) {
                        pw.print("\"" + propertyElement + "\"");
                    } else if (propertyElement instanceof byte[]) {
                        pw.print(Arrays.toString((byte[]) propertyElement));
                    } else if (propertyElement != null) {
                        pw.print(propertyElement.toString());
                    }
                    if (i != propertyArrLength - 1) {
                        pw.print(", ");
                    }
                }
                pw.println("]");
            }
        }
        pw.decreaseIndent();
        if (hasNext) {
            pw.println("},");
        } else {
            pw.println("}");
        }
    }
}
