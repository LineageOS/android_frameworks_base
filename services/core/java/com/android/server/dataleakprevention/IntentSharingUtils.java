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

package com.android.server.dataleakprevention;

import static com.android.server.dataleakprevention.DataLeakPreventionUtils.isContentUri;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.content.ClipData;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.util.ArraySet;
import android.util.SparseArray;

import com.android.internal.annotations.VisibleForTesting;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Set;

/**
 * Utility methods for inspecting and collecting payloads from {@link Intent}, {@link ClipData}, and
 * {@link Bundle} objects for Data Leak Prevention.
 */
final class IntentSharingUtils {

    /**
     * Recursively collects content URIs from the Intent's data and ClipData items.
     *
     * <p>Any content URI that an app can be granted permission to access via an Intent represents a
     * potential data transfer channel. To ensure comprehensive Data Leak Prevention (DLP) coverage,
     * this traversal mirrors the URI collection logic in {@link
     * com.android.server.uri.UriGrantsManagerService#checkGrantUriPermissionFromIntentUnlocked}.
     * This guarantees that DLP inspects the exact same set of URIs that the system would grant
     * permissions for during Intent delivery.
     */
    static Set<Uri> collectContentUris(@NonNull Intent intent) {
        Set<Uri> uris = new ArraySet<>();
        collectContentUris(intent, uris);
        return uris;
    }

    private static void collectContentUris(@NonNull Intent intent, @NonNull Set<Uri> uris) {
        if (isContentUri(intent.getData())) {
            uris.add(intent.getData());
        }

        ClipData clipData = intent.getClipData();

        if (clipData == null) {
            return;
        }

        for (int i = 0; i < clipData.getItemCount(); i++) {
            ClipData.Item item = clipData.getItemAt(i);
            if (isContentUri(item.getUri())) {
                uris.add(item.getUri());
            }
            if (item.getIntent() != null) {
                collectContentUris(item.getIntent(), uris);
            }
        }
    }

    /**
     * Recursively calculates plain text size across ClipData, Intent extras, and nested Intents.
     */
    static long calculateIntentTextSize(@NonNull Intent intent) {
        List<CharSequence> texts = collectIntentText(intent);
        long totalTextSize = 0;
        for (int i = 0; i < texts.size(); i++) {
            CharSequence text = texts.get(i);
            if (text != null) {
                totalTextSize += text.length();
            }
        }
        return totalTextSize;
    }

    // TODO: b/519363785 - Add recursion depth limit or cycle detection to prevent DoS
    // when traversing deeply nested or cyclic Bundles/Intents.
    /**
     * Recursively collects plain text CharSequence elements across ClipData, Intent extras, nested
     * Bundles, and nested Intents.
     */
    @VisibleForTesting
    static List<CharSequence> collectIntentText(@NonNull Intent intent) {
        List<CharSequence> texts = new ArrayList<>();
        collectIntentText(intent, texts);
        return texts;
    }

    private static void collectIntentText(
            @NonNull Intent intent, @NonNull List<CharSequence> texts) {
        collectClipDataText(intent.getClipData(), texts);

        try {
            Bundle extras = intent.getExtras();
            if (extras != null) {
                collectBundleText(extras, texts);
            }
        } catch (Exception e) {
            // Safe fallback for BadParcelableException or unparceling errors when getting extras
        }
    }

    private static void collectBundleText(
            @NonNull Bundle bundle, @NonNull List<CharSequence> texts) {
        try {
            for (String key : bundle.keySet()) {
                try {
                    Object value = bundle.get(key);
                    if (value != null) {
                        collectValueText(value, texts);
                    }
                } catch (Exception e) {
                    // Skip keys that fail unparceling or value processing
                }
            }
        } catch (Exception e) {
            // Safe fallback for BadParcelableException during keySet() unparceling
        }
    }

    /** Collects description labels, plain text, HTML text, and nested intents from ClipData. */
    private static void collectClipDataText(
            @Nullable ClipData clipData, @NonNull List<CharSequence> texts) {
        if (clipData == null) {
            return;
        }
        if (clipData.getDescription() != null && clipData.getDescription().getLabel() != null) {
            texts.add(clipData.getDescription().getLabel());
        }
        for (int i = 0; i < clipData.getItemCount(); i++) {
            ClipData.Item item = clipData.getItemAt(i);
            if (item == null) {
                continue;
            }
            if (item.getText() != null) {
                texts.add(item.getText());
            }
            if (item.getHtmlText() != null) {
                texts.add(item.getHtmlText());
            }
            if (item.getIntent() != null) {
                collectIntentText(item.getIntent(), texts);
            }
        }
    }

    private static void collectValueText(@NonNull Object value, @NonNull List<CharSequence> texts) {
        if (value instanceof CharSequence cs) {
            texts.add(cs);
        } else if (value instanceof ClipData cd) {
            collectClipDataText(cd, texts);
        } else if (value instanceof Intent intent) {
            collectIntentText(intent, texts);
        } else if (value instanceof Bundle bundle) {
            collectBundleText(bundle, texts);
        } else if (value instanceof Object[] array) {
            for (Object item : array) {
                if (item != null) {
                    collectValueText(item, texts);
                }
            }
        } else if (value instanceof Collection<?> collection) {
            for (Object item : collection) {
                if (item != null) {
                    collectValueText(item, texts);
                }
            }
        } else if (value instanceof SparseArray<?> array) {
            for (int i = 0; i < array.size(); i++) {
                Object item = array.valueAt(i);
                if (item != null) {
                    collectValueText(item, texts);
                }
            }
        }
    }

    private IntentSharingUtils() {}
}
