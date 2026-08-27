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

package com.android.server.appwidget;

import android.annotation.Hide;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.appwidget.AppWidgetProviderInfo;
import android.content.Context;
import android.os.Handler;
import android.service.appwidget.GeneratedPreviewsProto;
import android.util.AtomicFile;
import android.util.Pair;
import android.util.Slog;
import android.util.SparseArray;
import android.util.proto.ProtoInputStream;
import android.util.proto.ProtoOutputStream;
import android.util.proto.ProtoUtils;
import android.widget.RemoteViews;

import com.android.internal.annotations.VisibleForTesting;
import com.android.internal.infra.AndroidFuture;

import java.io.FileOutputStream;
import java.io.IOException;
import java.util.Arrays;

/**
 * Utility class for App Widget previews.
 */
@Hide
public class AppWidgetPreviewUtil {

    private static final String TAG = "AppWidgetPreviewUtil";
    private static final boolean DEBUG = false;

    @FunctionalInterface
    public interface OnSaveFinishedListener {
        void onSaveFinished(AppWidgetServiceImpl.Provider provider,
                SparseArray<PreviewHolder> previews, boolean notify);
    }

    private final AppWidgetServiceImpl.PreviewFileProvider mFileProvider;
    private final OnSaveFinishedListener mSaveFinishedListener;
    private final Context mContext;
    private final Handler mSavePreviewsHandler;

    public AppWidgetPreviewUtil(Context context, Handler savePreviewsHandler,
            AppWidgetServiceImpl.PreviewFileProvider fileProvider,
            OnSaveFinishedListener saveFinishedListener) {
        mContext = context;
        mSavePreviewsHandler = savePreviewsHandler;
        mFileProvider = fileProvider;
        mSaveFinishedListener = saveFinishedListener;
    }

    private void checkSavePreviewsThread() {
        if (DEBUG && !mSavePreviewsHandler.getLooper().isCurrentThread()) {
            throw new IllegalStateException("Only modify previews on the background thread");
        }
    }

    AndroidFuture<RemoteViews> getGeneratedPreviewsAsync(
            @NonNull AppWidgetServiceImpl.Provider provider,
            @AppWidgetProviderInfo.CategoryFlags int widgetCategory) {
        AndroidFuture<RemoteViews> result = new AndroidFuture<>();
        mSavePreviewsHandler.post(() -> {
            result.complete(getGeneratedPreview(provider, widgetCategory));
        });
        return result;
    }

    @Nullable
    private RemoteViews getGeneratedPreview(
            @NonNull AppWidgetServiceImpl.Provider provider,
            @AppWidgetProviderInfo.CategoryFlags int widgetCategory) {
        SparseArray<PreviewHolder> previews = loadGeneratedPreviews(provider);
        if (previews.size() == 0 && provider.info.generatedPreviewCategories != 0) {
            // Failed to read previews from file, clear the file and update providers.
            saveGeneratedPreviews(provider, previews, /* notify= */ true);
        }
        RemoteViews rv = null;
        for (int i = 0; i < previews.size(); i++) {
            if ((widgetCategory & previews.keyAt(i)) != 0) {
                PreviewHolder holder = previews.valueAt(i);
                if (holder.remoteViews() != null) {
                    rv = holder.remoteViews();
                } else if (holder.bytes() != null) {
                    try {
                        ProtoInputStream input = new ProtoInputStream(holder.bytes());
                        rv = RemoteViews.createPreviewFromProto(mContext, input);
                    } catch (Exception e) {
                        Slog.e(TAG, "Failed to deserialize RemoteViews from bytes", e);
                    }
                }
                break;
            }
        }
        return rv;
    }

    @VisibleForTesting
    static SparseArray<PreviewHolder> setGeneratedPreview(
            @NonNull SparseArray<PreviewHolder> previews,
            @AppWidgetProviderInfo.CategoryFlags int widgetCategories,
            @NonNull PreviewHolder newPreview) {
        SparseArray<PreviewHolder> updatedPreviews =
                removeGeneratedPreview(previews, widgetCategories).second;
        updatedPreviews.put(widgetCategories, newPreview);
        return updatedPreviews;
    }

    @VisibleForTesting
    static Pair<Boolean, SparseArray<PreviewHolder>> removeGeneratedPreview(
            @NonNull SparseArray<PreviewHolder> previews,
            @AppWidgetProviderInfo.CategoryFlags int widgetCategories) {
        SparseArray<PreviewHolder> updatedPreviews = new SparseArray<>();
        boolean changed = false;

        for (int i = 0; i < previews.size(); i++) {
            int existingMask = previews.keyAt(i);
            PreviewHolder existingHolder = previews.valueAt(i);

            int newMask = existingMask & ~widgetCategories;
            if (newMask != existingMask) {
                changed = true;
            }
            if (newMask != 0) {
                updatedPreviews.put(newMask, existingHolder);
            }
        }
        return Pair.create(changed, updatedPreviews);
    }

    void setGeneratedPreviewsAsync(@NonNull AppWidgetServiceImpl.Provider provider,
            @AppWidgetProviderInfo.CategoryFlags int widgetCategories,
            @NonNull RemoteViews preview) {
        mSavePreviewsHandler.post(() -> {
            SparseArray<PreviewHolder> previews = loadGeneratedPreviews(provider);
            SparseArray<PreviewHolder> updatedPreviews = setGeneratedPreview(
                    previews, widgetCategories, new PreviewHolder(preview, null));
            saveGeneratedPreviews(provider, updatedPreviews, /* notify= */ true);
        });
    }

    void removeGeneratedPreviewsAsync(@NonNull AppWidgetServiceImpl.Provider provider,
            @AppWidgetProviderInfo.CategoryFlags int widgetCategories) {
        mSavePreviewsHandler.post(() -> {
            SparseArray<PreviewHolder> previews = loadGeneratedPreviews(provider);
            Pair<Boolean, SparseArray<PreviewHolder>> result = removeGeneratedPreview(previews,
                    widgetCategories);
            if (result.first) {
                saveGeneratedPreviews(provider, result.second, /* notify= */ true);
            }
        });
    }

    @NonNull
    private SparseArray<PreviewHolder> loadGeneratedPreviews(
            @NonNull AppWidgetServiceImpl.Provider provider) {
        checkSavePreviewsThread();
        try {
            AtomicFile previewsFile = mFileProvider.getWidgetPreviewsFile(provider);
            if (!previewsFile.exists()) {
                return new SparseArray<>();
            }
            ProtoInputStream input = new ProtoInputStream(previewsFile.readFully());
            return readGeneratedPreviewsFromProto(input);
        } catch (Exception e) {
            Slog.e(TAG, "Failed to load generated previews for " + provider, e);
            return new SparseArray<>();
        }
    }

    void saveGeneratedPreviews(@NonNull AppWidgetServiceImpl.Provider provider,
            @Nullable SparseArray<PreviewHolder> previews, boolean notify) {
        checkSavePreviewsThread();
        AtomicFile file = null;
        FileOutputStream stream = null;
        try {
            file = mFileProvider.getWidgetPreviewsFile(provider);
            if (previews == null || previews.size() == 0) {
                if (file.exists()) {
                    if (DEBUG) {
                        Slog.i(TAG, "Deleting widget preview file " + file);
                    }
                    file.delete();
                }
            } else {
                if (DEBUG) {
                    Slog.i(TAG, "Writing widget preview file " + file);
                }
                ProtoOutputStream out = new ProtoOutputStream();
                writePreviewsToProto(out, previews);
                stream = file.startWrite();
                stream.write(out.getBytes());
                file.finishWrite(stream);
            }

            mSaveFinishedListener.onSaveFinished(provider, previews, notify);
        } catch (Exception e) {
            if (file != null && stream != null) {
                file.failWrite(stream);
            }
            Slog.w(TAG, "Failed to save widget previews for provider "
                    + provider.id.componentName());
        }
    }

    private void writePreviewsToProto(@NonNull ProtoOutputStream out,
            @NonNull SparseArray<PreviewHolder> generatedPreviews) {
        for (int i = 0; i < generatedPreviews.size(); i++) {
            final long token = out.start(GeneratedPreviewsProto.PREVIEWS);
            out.write(GeneratedPreviewsProto.Preview.WIDGET_CATEGORIES, generatedPreviews.keyAt(i));
            PreviewHolder holder = generatedPreviews.valueAt(i);
            if (holder.remoteViews() != null) {
                final long viewsToken = out.start(GeneratedPreviewsProto.Preview.VIEWS);
                holder.remoteViews().writePreviewToProto(mContext, out);
                out.end(viewsToken);
            } else if (holder.bytes() != null) {
                out.write(GeneratedPreviewsProto.Preview.VIEWS, holder.bytes());
            }

            out.end(token);
        }
    }

    @NonNull
    private static SparseArray<PreviewHolder> readGeneratedPreviewsFromProto(
            @NonNull ProtoInputStream input) throws IOException {
        SparseArray<PreviewHolder> entries = new SparseArray<>();
        while (input.nextField() != ProtoInputStream.NO_MORE_FIELDS) {
            switch (input.getFieldNumber()) {
                case (int) GeneratedPreviewsProto.PREVIEWS -> {
                    final long token = input.start(GeneratedPreviewsProto.PREVIEWS);
                    Pair<Integer, byte[]> entry = readSinglePreviewFromProto(input,
                            /* skipViews= */ false);
                    entries.put(entry.first, new PreviewHolder(null, entry.second));
                    input.end(token);
                }
                default -> Slog.w(TAG, "Unknown field while reading GeneratedPreviewsProto! "
                        + ProtoUtils.currentFieldToString(input));
            }
        }
        return entries;
    }

    @AppWidgetProviderInfo.CategoryFlags
    int readGeneratedPreviewCategoriesFromProto(@NonNull ProtoInputStream input)
            throws IOException {
        int widgetCategories = 0;
        while (input.nextField() != ProtoInputStream.NO_MORE_FIELDS) {
            switch (input.getFieldNumber()) {
                case (int) GeneratedPreviewsProto.PREVIEWS -> {
                    final long token = input.start(GeneratedPreviewsProto.PREVIEWS);
                    Pair<Integer, byte[]> entry = readSinglePreviewFromProto(input,
                                    /* skipViews= */ true);
                    widgetCategories |= entry.first;
                    input.end(token);
                }
                default -> Slog.w(TAG, "Unknown field while reading GeneratedPreviewsProto! "
                        + ProtoUtils.currentFieldToString(input));
            }
        }
        return widgetCategories;
    }

    @NonNull
    private static Pair<Integer, byte[]> readSinglePreviewFromProto(
            @NonNull ProtoInputStream input,
            boolean skipViews) throws IOException {
        int widgetCategories = 0;
        byte[] serializedViews = null;
        while (input.nextField() != ProtoInputStream.NO_MORE_FIELDS) {
            switch (input.getFieldNumber()) {
                case (int) GeneratedPreviewsProto.Preview.VIEWS -> {
                    if (skipViews) {
                        continue;
                    }
                    serializedViews = input.readBytes(GeneratedPreviewsProto.Preview.VIEWS);
                }
                case (int) GeneratedPreviewsProto.Preview.WIDGET_CATEGORIES ->
                    widgetCategories = input.readInt(
                            GeneratedPreviewsProto.Preview.WIDGET_CATEGORIES);
                default -> Slog.w(TAG, "Unknown field while reading GeneratedPreviewsProto! "
                        + ProtoUtils.currentFieldToString(input));
            }
        }
        return Pair.create(widgetCategories, serializedViews);
    }

    /**
     * A wrapper class to hold either inflated {@link RemoteViews} or raw serialized
     * bytes representing the preview layout.
     *
     * This enables lazy deserialization of widget previews during the
     * read-modify-write cycle.
     * Previews for unmodified categories are kept in their raw {@code byte[]} form
     * and written
     * directly back to disk. This completely avoids the overhead of instantiating
     * complex nested
     * view hierarchies and decoding associated bitmaps.
     */
    @SuppressWarnings("ArrayRecordComponent")
    record PreviewHolder(@Nullable RemoteViews remoteViews, @Nullable byte[] bytes) {
    }
}
