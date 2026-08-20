/*
 * Copyright (C) 2016 The Android Open Source Project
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

package android.widget;

import static com.android.internal.R.id.pending_intent_tag;
import static com.android.internal.R.layout.remote_compose_player;

import static com.google.common.truth.Truth.assertThat;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.any;
import static org.mockito.Mockito.anyBoolean;
import static org.mockito.Mockito.anyInt;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import static java.time.temporal.ChronoUnit.MINUTES;

import android.app.ActivityOptions;
import android.app.PendingIntent;
import android.appwidget.AppWidgetHostView;
import android.appwidget.AppWidgetManager.ServiceCollectionCache;
import android.appwidget.flags.Flags;
import android.content.ComponentName;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.pm.ApplicationInfo;
import android.content.Intent;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.Icon;
import android.net.Uri;
import android.os.AsyncTask;
import android.os.Binder;
import android.os.IBinder;
import android.os.Looper;
import android.os.Parcel;
import android.os.RemoteException;
import android.os.SystemClock;
import android.platform.test.annotations.DisableFlags;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.annotations.Presubmit;
import android.platform.test.flag.junit.SetFlagsRule;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.util.AttributeSet;
import android.util.Pair;
import android.util.SizeF;
import android.util.proto.ProtoInputStream;
import android.util.proto.ProtoOutputStream;
import android.view.ContextThemeWrapper;
import android.view.InflateException;
import android.view.LayoutInflater;
import android.view.RemotableViewMethod;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.test.InstrumentationRegistry;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;

import com.android.frameworks.coretests.R;
import com.android.internal.widget.IRemoteViewsFactory;
import com.android.internal.widget.remotecompose.player.RemoteComposePlayer;

import org.junit.Before;
import org.junit.Ignore;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.ExpectedException;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;

import java.io.ByteArrayOutputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.time.Duration;
import java.time.Instant;
import java.time.InstantSource;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * Tests for RemoteViews.
 */
@android.platform.test.annotations.DisabledOnRavenwood
@RunWith(AndroidJUnit4.class)
@SmallTest
@Presubmit
public class RemoteViewsTest {

    // This can point to any other package which exists on the device.
    private static final String OTHER_PACKAGE = "com.android.systemui";

    @Rule
    public final ExpectedException exception = ExpectedException.none();

    @Rule
    public SetFlagsRule setFlagsRule = new SetFlagsRule();

    private Context mContext;
    private String mPackage;
    private LinearLayout mContainer;

    @Before
    public void setup() {
        mContext = InstrumentationRegistry.getContext();
        mPackage = mContext.getPackageName();
        mContainer = new LinearLayout(mContext);
    }

    @Test
    public void clone_originalCanStillBeApplied() {
        RemoteViews original = new RemoteViews(mPackage, R.layout.remote_views_test);

        RemoteViews clone = original.clone();

        clone.apply(mContext, mContainer);
    }

    @Test
    public void clone_clones() {
        RemoteViews original = new RemoteViews(mPackage, R.layout.remote_views_test);

        RemoteViews clone = original.clone();
        original.setTextViewText(R.id.text, "test");
        View inflated = clone.apply(mContext, mContainer);

        TextView textView = (TextView) inflated.findViewById(R.id.text);
        assertEquals("", textView.getText());
    }

    @Test
    public void clone_child_fails() {
        RemoteViews original = new RemoteViews(mPackage, R.layout.remote_views_test);
        RemoteViews child = new RemoteViews(mPackage, R.layout.remote_views_test);

        original.addView(R.id.layout, child);

        exception.expect(IllegalStateException.class);
        RemoteViews clone = child.clone();
    }

    @SuppressWarnings("ReturnValueIgnored")
    @Test
    public void clone_repeatedly() {
        RemoteViews original = new RemoteViews(mPackage, R.layout.remote_views_test);

        original.clone();
        original.clone();

        original.apply(mContext, mContainer);
    }

    @Test
    public void clone_chained() {
        RemoteViews original = new RemoteViews(mPackage, R.layout.remote_views_test);

        RemoteViews clone = original.clone().clone();

        clone.apply(mContext, mContainer);
    }

    @Test
    public void parcelSize_nestedViews() {
        RemoteViews original = new RemoteViews(mPackage, R.layout.remote_views_test);
        // We don't care about the actual layout id.
        RemoteViews child = new RemoteViews(mPackage, 33);
        int expectedSize = getParcelSize(original) + getParcelSize(child);
        original.addView(R.id.layout, child);

        // The application info will get written only once.
        assertTrue(getParcelSize(original) < expectedSize);
        assertEquals(getParcelSize(original), getParcelSize(original.clone()));

        original = new RemoteViews(mPackage, R.layout.remote_views_test);
        child = new RemoteViews(OTHER_PACKAGE, 33);
        expectedSize = getParcelSize(original) + getParcelSize(child);
        original.addView(R.id.layout, child);

        // Both the views will get written completely along with an additional view operation
        assertTrue(getParcelSize(original) > expectedSize);
        assertEquals(getParcelSize(original), getParcelSize(original.clone()));
    }

    @Test
    public void parcelSize_differentOrientation() {
        RemoteViews landscape = new RemoteViews(mPackage, R.layout.remote_views_test);
        RemoteViews portrait = new RemoteViews(mPackage, 33);
        // Expected size must be calculated before combining them, as combining them
        // configures them as child views (non-root), which reduces their individual parcel size.
        int expectedSize = getParcelSize(landscape) + getParcelSize(portrait);

        // The application info will get written only once.
        RemoteViews views = new RemoteViews(landscape, portrait);
        assertTrue(getParcelSize(views) < expectedSize);
        assertEquals(getParcelSize(views), getParcelSize(views.clone()));
    }

    private int getParcelSize(RemoteViews view) {
        Parcel parcel = Parcel.obtain();
        view.writeToParcel(parcel, 0);
        int size = parcel.dataSize();
        parcel.recycle();
        return size;
    }

    @Test
    public void asyncApply_fail() throws Exception {
        RemoteViews views = new RemoteViews(mPackage, R.layout.remote_view_test_bad_1);
        ViewAppliedListener listener = new ViewAppliedListener();
        views.applyAsync(mContext, mContainer, AsyncTask.THREAD_POOL_EXECUTOR, listener);

        exception.expect(Exception.class);
        listener.waitAndGetView();
    }

    @Test
    public void asyncApply() throws Exception {
        RemoteViews views = new RemoteViews(mPackage, R.layout.remote_views_test);
        views.setTextViewText(R.id.text, "Dummy");

        View syncView = views.apply(mContext, mContainer);

        ViewAppliedListener listener = new ViewAppliedListener();
        views.applyAsync(mContext, mContainer, AsyncTask.THREAD_POOL_EXECUTOR, listener);
        View asyncView = listener.waitAndGetView();

        verifyViewTree(syncView, asyncView, "Dummy");
    }

    @Test
    public void asyncApply_viewStub() throws Exception {
        RemoteViews views = new RemoteViews(mPackage, R.layout.remote_views_viewstub);
        views.setInt(R.id.viewStub, "setLayoutResource", R.layout.remote_views_text);
        // This will cause the view to be inflated
        views.setViewVisibility(R.id.viewStub, View.INVISIBLE);
        views.setTextViewText(R.id.stub_inflated, "Dummy");

        View syncView = views.apply(mContext, mContainer);

        ViewAppliedListener listener = new ViewAppliedListener();
        views.applyAsync(mContext, mContainer, AsyncTask.THREAD_POOL_EXECUTOR, listener);
        View asyncView = listener.waitAndGetView();

        verifyViewTree(syncView, asyncView, "Dummy");
    }

    @Test
    public void asyncApply_nestedViews() throws Exception {
        RemoteViews views = new RemoteViews(mPackage, R.layout.remote_view_host);
        views.removeAllViews(R.id.container);
        views.addView(R.id.container, createViewChained(1, "row1-c1", "row1-c2", "row1-c3"));
        views.addView(R.id.container, createViewChained(5, "row2-c1", "row2-c2"));
        views.addView(R.id.container, createViewChained(2, "row3-c1", "row3-c2"));

        View syncView = views.apply(mContext, mContainer);

        ViewAppliedListener listener = new ViewAppliedListener();
        views.applyAsync(mContext, mContainer, AsyncTask.THREAD_POOL_EXECUTOR, listener);
        View asyncView = listener.waitAndGetView();

        verifyViewTree(syncView, asyncView,
                "row1-c1", "row1-c2", "row1-c3", "row2-c1", "row2-c2", "row3-c1", "row3-c2");
    }

    @Test
    public void asyncApply_viewstub_nestedViews() throws Exception {
        RemoteViews viewstub = new RemoteViews(mPackage, R.layout.remote_views_viewstub);
        viewstub.setInt(R.id.viewStub, "setLayoutResource", R.layout.remote_view_host);
        // This will cause the view to be inflated
        viewstub.setViewVisibility(R.id.viewStub, View.INVISIBLE);
        viewstub.addView(R.id.stub_inflated, createViewChained(1, "row1-c1", "row1-c2", "row1-c3"));

        RemoteViews views = new RemoteViews(mPackage, R.layout.remote_view_host);
        views.removeAllViews(R.id.container);
        views.addView(R.id.container, viewstub);
        views.addView(R.id.container, createViewChained(5, "row2-c1", "row2-c2"));

        View syncView = views.apply(mContext, mContainer);

        ViewAppliedListener listener = new ViewAppliedListener();
        views.applyAsync(mContext, mContainer, AsyncTask.THREAD_POOL_EXECUTOR, listener);
        View asyncView = listener.waitAndGetView();

        verifyViewTree(syncView, asyncView, "row1-c1", "row1-c2", "row1-c3", "row2-c1", "row2-c2");
    }

    @Test
    public void nestedViews_setRemoteAdapter_intent() {
        Looper.prepare();

        AppWidgetHostView widget = new AppWidgetHostView(mContext);
        RemoteViews top = new RemoteViews(mPackage, R.layout.remote_view_host);
        RemoteViews inner1 = new RemoteViews(mPackage, R.layout.remote_view_host);
        RemoteViews inner2 = new RemoteViews(mPackage, R.layout.remote_views_list);
        inner2.setRemoteAdapter(R.id.list, new Intent());
        inner1.addView(R.id.container, inner2);
        top.addView(R.id.container, inner1);

        View view = top.apply(mContext, widget);
        widget.addView(view);

        ListView listView = (ListView) view.findViewById(R.id.list);
        assertNotNull(listView.getAdapter());

        top.reapply(mContext, view);
        listView = (ListView) view.findViewById(R.id.list);
        assertNotNull(listView.getAdapter());
    }

    @Test
    public void nestedViews_setRemoteAdapter_remoteCollectionItems() {
        AppWidgetHostView widget = new AppWidgetHostView(mContext);
        RemoteViews top = new RemoteViews(mPackage, R.layout.remote_view_host);
        RemoteViews inner1 = new RemoteViews(mPackage, R.layout.remote_view_host);
        RemoteViews inner2 = new RemoteViews(mPackage, R.layout.remote_views_list);
        inner2.setRemoteAdapter(
                R.id.list,
                new RemoteViews.RemoteCollectionItems.Builder()
                    .addItem(0, new RemoteViews(mPackage, R.layout.remote_view_host))
                    .build());
        inner1.addView(R.id.container, inner2);
        top.addView(R.id.container, inner1);

        View view = top.apply(mContext, widget);
        widget.addView(view);

        ListView listView = (ListView) view.findViewById(R.id.list);
        assertNotNull(listView.getAdapter());

        top.reapply(mContext, view);
        listView = (ListView) view.findViewById(R.id.list);
        assertNotNull(listView.getAdapter());
    }

    @Test
    public void nestedViews_collectionChildFlag() throws Exception {
        RemoteViews nested = new RemoteViews(mPackage, R.layout.remote_views_text);
        nested.setOnClickPendingIntent(
                R.id.text,
                PendingIntent.getActivity(mContext, 0,
                        new Intent().setPackage(mContext.getPackageName()),
                        PendingIntent.FLAG_MUTABLE)
        );

        RemoteViews listItem = new RemoteViews(mPackage, R.layout.remote_view_host);
        listItem.addView(R.id.container, nested);
        listItem.addFlags(RemoteViews.FLAG_WIDGET_IS_COLLECTION_CHILD);

        View view = listItem.apply(mContext, mContainer);
        TextView text = (TextView) view.findViewById(R.id.text);
        assertNull(text.getTag(pending_intent_tag));
    }

    @Test
    public void landscapePortraitViews_collectionChildFlag() throws Exception {
        RemoteViews inner = new RemoteViews(mPackage, R.layout.remote_views_text);
        inner.setOnClickPendingIntent(
                R.id.text,
                PendingIntent.getActivity(mContext, 0,
                        new Intent().setPackage(mContext.getPackageName()),
                        PendingIntent.FLAG_MUTABLE)
        );

        RemoteViews listItem = new RemoteViews(inner, inner);
        listItem.addFlags(RemoteViews.FLAG_WIDGET_IS_COLLECTION_CHILD);

        View view = listItem.apply(mContext, mContainer);
        TextView text = (TextView) view.findViewById(R.id.text);
        assertNull(text.getTag(pending_intent_tag));
    }

    @Test
    public void sizedViews_collectionChildFlag() throws Exception {
        RemoteViews inner = new RemoteViews(mPackage, R.layout.remote_views_text);
        inner.setOnClickPendingIntent(
                R.id.text,
                PendingIntent.getActivity(mContext, 0,
                        new Intent().setPackage(mContext.getPackageName()),
                        PendingIntent.FLAG_MUTABLE)
        );

        RemoteViews listItem = new RemoteViews(
                Map.of(new SizeF(0, 0), inner, new SizeF(100, 100), inner));
        listItem.addFlags(RemoteViews.FLAG_WIDGET_IS_COLLECTION_CHILD);

        View view = listItem.apply(mContext, mContainer);
        TextView text = (TextView) view.findViewById(R.id.text);
        assertNull(text.getTag(pending_intent_tag));
    }

    @Test
    public void nestedViews_lightBackgroundLayoutFlag() {
        RemoteViews nested = new RemoteViews(mPackage, R.layout.remote_views_text);
        nested.setLightBackgroundLayoutId(R.layout.remote_views_light_background_text);

        RemoteViews parent = new RemoteViews(mPackage, R.layout.remote_view_host);
        parent.addView(R.id.container, nested);
        parent.setLightBackgroundLayoutId(R.layout.remote_view_host);
        parent.addFlags(RemoteViews.FLAG_USE_LIGHT_BACKGROUND_LAYOUT);

        View view = parent.apply(mContext, mContainer);
        assertNull(view.findViewById(R.id.text));
        assertNotNull(view.findViewById(R.id.light_background_text));
    }


    @Test
    public void landscapePortraitViews_lightBackgroundLayoutFlag() {
        RemoteViews inner = new RemoteViews(mPackage, R.layout.remote_views_text);
        inner.setLightBackgroundLayoutId(R.layout.remote_views_light_background_text);

        RemoteViews parent = new RemoteViews(inner, inner);
        parent.addFlags(RemoteViews.FLAG_USE_LIGHT_BACKGROUND_LAYOUT);

        View view = parent.apply(mContext, mContainer);
        assertNull(view.findViewById(R.id.text));
        assertNotNull(view.findViewById(R.id.light_background_text));
    }

    @Test
    public void sizedViews_lightBackgroundLayoutFlag() {
        RemoteViews inner = new RemoteViews(mPackage, R.layout.remote_views_text);
        inner.setLightBackgroundLayoutId(R.layout.remote_views_light_background_text);

        RemoteViews parent = new RemoteViews(
                Map.of(new SizeF(0, 0), inner, new SizeF(100, 100), inner));
        parent.addFlags(RemoteViews.FLAG_USE_LIGHT_BACKGROUND_LAYOUT);

        View view = parent.apply(mContext, mContainer);
        assertNull(view.findViewById(R.id.text));
        assertNotNull(view.findViewById(R.id.light_background_text));
    }

    @Test
    public void remoteCollectionItemsAdapter_lightBackgroundLayoutFlagSet() {
        AppWidgetHostView widget = new AppWidgetHostView(mContext);
        RemoteViews container = new RemoteViews(mPackage, R.layout.remote_view_host);
        RemoteViews listRemoteViews = new RemoteViews(mPackage, R.layout.remote_views_list);
        RemoteViews item = new RemoteViews(mPackage, R.layout.remote_views_text);
        item.setLightBackgroundLayoutId(R.layout.remote_views_light_background_text);
        listRemoteViews.setRemoteAdapter(
                R.id.list,
                new RemoteViews.RemoteCollectionItems.Builder().addItem(0, item).build());
        container.addView(R.id.container, listRemoteViews);

        widget.setOnLightBackground(true);
        widget.updateAppWidget(container);

        // Populate the list view
        ListView listView = (ListView) widget.findViewById(R.id.list);
        int measureSpec = View.MeasureSpec.makeMeasureSpec(100, View.MeasureSpec.EXACTLY);
        listView.measure(measureSpec, measureSpec);
        listView.layout(0, 0, 100, 100);

        // Picks the light background layout id for the item
        assertNotNull(listView.getChildAt(0).findViewById(R.id.light_background_text));
        assertNull(listView.getChildAt(0).findViewById(R.id.text));
    }

    @Test
    public void remoteCollectionItemsAdapter_lightBackgroundLayoutFlagNotSet() {
        AppWidgetHostView widget = new AppWidgetHostView(mContext);
        RemoteViews container = new RemoteViews(mPackage, R.layout.remote_view_host);
        RemoteViews listRemoteViews = new RemoteViews(mPackage, R.layout.remote_views_list);
        RemoteViews item = new RemoteViews(mPackage, R.layout.remote_views_text);
        item.setLightBackgroundLayoutId(R.layout.remote_views_light_background_text);
        listRemoteViews.setRemoteAdapter(
                R.id.list,
                new RemoteViews.RemoteCollectionItems.Builder().addItem(0, item).build());
        container.addView(R.id.container, listRemoteViews);

        widget.setOnLightBackground(false);
        widget.updateAppWidget(container);

        // Populate the list view
        ListView listView = (ListView) widget.findViewById(R.id.list);
        int measureSpec = View.MeasureSpec.makeMeasureSpec(100, View.MeasureSpec.EXACTLY);
        listView.measure(measureSpec, measureSpec);
        listView.layout(0, 0, 100, 100);

        // Does not pick the light background layout id for the item
        assertNotNull(listView.getChildAt(0).findViewById(R.id.text));
        assertNull(listView.getChildAt(0).findViewById(R.id.light_background_text));
    }

    private RemoteViews createViewChained(int depth, String... texts) {
        RemoteViews result = new RemoteViews(mPackage, R.layout.remote_view_host);

        // Create depth
        RemoteViews parent = result;
        while(depth > 0) {
            depth--;
            RemoteViews child = new RemoteViews(mPackage, R.layout.remote_view_host);
            parent.addView(R.id.container, child);
            parent = child;
        }

        // Add texts
        for (String text : texts) {
            RemoteViews child = new RemoteViews(mPackage, R.layout.remote_views_text);
            child.setTextViewText(R.id.text, text);
            parent.addView(R.id.container, child);
        }
        return result;
    }

    private void verifyViewTree(View v1, View v2, String... texts) {
        ArrayList<String> expectedTexts = new ArrayList<>(Arrays.asList(texts));
        verifyViewTreeRecur(v1, v2, expectedTexts);
        // Verify that all expected texts were found
        assertEquals(0, expectedTexts.size());
    }

    private void verifyViewTreeRecur(View v1, View v2, ArrayList<String> expectedTexts) {
        assertEquals(v1.getClass(), v2.getClass());

        if (v1 instanceof TextView) {
            String text = ((TextView) v1).getText().toString();
            assertEquals(text, ((TextView) v2).getText().toString());
            // Verify that the text was one of the expected texts and remove it from the list
            assertTrue(expectedTexts.remove(text));
        } else if (v1 instanceof ViewGroup) {
            ViewGroup vg1 = (ViewGroup) v1;
            ViewGroup vg2 = (ViewGroup) v2;
            assertEquals(vg1.getChildCount(), vg2.getChildCount());
            for (int i = vg1.getChildCount() - 1; i >= 0; i--) {
                verifyViewTreeRecur(vg1.getChildAt(i), vg2.getChildAt(i), expectedTexts);
            }
        }
    }

    private class ViewAppliedListener implements RemoteViews.OnViewAppliedListener {

        private final CountDownLatch mLatch = new CountDownLatch(1);
        private View mView;
        private Exception mError;

        @Override
        public void onViewApplied(View v) {
            mView = v;
            mLatch.countDown();
        }

        @Override
        public void onError(Exception e) {
            mError = e;
            mLatch.countDown();
        }

        public View waitAndGetView() throws Exception {
            mLatch.await();

            if (mError != null) {
                throw new Exception(mError);
            }
            return mView;
        }
    }

    @SuppressWarnings("ReturnValueIgnored")
    @Test
    public void nestedAddViews() {
        RemoteViews views = new RemoteViews(mPackage, R.layout.remote_views_test);
        for (int i = 0; i < 10; i++) {
            RemoteViews parent = new RemoteViews(mPackage, R.layout.remote_views_test);
            parent.addView(R.id.layout, views);
            views = parent;
        }
        // Both clone and parcel/unparcel work,
        views.clone();
        parcelAndRecreate(views);

        views = new RemoteViews(mPackage, R.layout.remote_views_test);
        for (int i = 0; i < 11; i++) {
            RemoteViews parent = new RemoteViews(mPackage, R.layout.remote_views_test);
            parent.addView(R.id.layout, views);
            views = parent;
        }
        // Clone works but parcel/unparcel fails
        views.clone();
        exception.expect(IllegalArgumentException.class);
        parcelAndRecreate(views);
    }

    @SuppressWarnings("ReturnValueIgnored")
    @Test
    public void nestedLandscapeViews() {
        RemoteViews views = new RemoteViews(mPackage, R.layout.remote_views_test);
        for (int i = 0; i < 10; i++) {
            views = new RemoteViews(views,
                    new RemoteViews(mPackage, R.layout.remote_views_test));
        }
        // Both clone and parcel/unparcel work,
        views.clone();
        parcelAndRecreate(views);

        views = new RemoteViews(mPackage, R.layout.remote_views_test);
        for (int i = 0; i < 11; i++) {
            views = new RemoteViews(views,
                    new RemoteViews(mPackage, R.layout.remote_views_test));
        }
        // Clone works but parcel/unparcel fails
        views.clone();
        exception.expect(IllegalArgumentException.class);
        parcelAndRecreate(views);
    }

    private RemoteViews parcelAndRecreate(RemoteViews views) {
        return parcelAndRecreateWithPendingIntentCookie(views, null);
    }

    private RemoteViews parcelAndRecreateWithPendingIntentCookie(RemoteViews views, Object cookie) {
        Parcel p = Parcel.obtain();
        try {
            views.writeToParcel(p, 0);
            p.setDataPosition(0);

            if (cookie != null) {
                p.setClassCookie(PendingIntent.class, cookie);
            }

            return RemoteViews.CREATOR.createFromParcel(p);
        } finally {
            p.recycle();
        }
    }

    private RemoteViews serializeAndRecreate(RemoteViews views) throws Exception {
        ProtoOutputStream protoOutputStream = new ProtoOutputStream();
        views.writePreviewToProto(mContext, protoOutputStream);
        ProtoInputStream protoInputStream = new ProtoInputStream(protoOutputStream.getBytes());
        return RemoteViews.createPreviewFromProto(mContext, protoInputStream);
    }

    @Test
    public void copyWithBinders() throws Exception {
        RemoteViews views = new RemoteViews(mPackage, R.layout.remote_views_test);
        for (int i = 1; i < 10; i++) {
            PendingIntent pi = PendingIntent.getBroadcast(mContext, 0,
                    new Intent("android.widget.RemoteViewsTest_" + i)
                            .setPackage(mContext.getPackageName()),
                    PendingIntent.FLAG_ONE_SHOT | PendingIntent.FLAG_MUTABLE);
            views.setOnClickPendingIntent(i, pi);
        }
        try {
            new RemoteViews(views);
        } catch (Throwable t) {
            throw new Exception(t);
        }
    }

    @Test
    public void copy_keepsPendingIntentWhitelistToken() throws Exception {
        Binder whitelistToken = new Binder();

        RemoteViews views = new RemoteViews(mPackage, R.layout.remote_views_test);
        PendingIntent pi = PendingIntent.getBroadcast(mContext, 0,
                new Intent("test").setPackage(mContext.getPackageName()),
                PendingIntent.FLAG_ONE_SHOT | PendingIntent.FLAG_MUTABLE);
        views.setOnClickPendingIntent(1, pi);
        RemoteViews withCookie = parcelAndRecreateWithPendingIntentCookie(views, whitelistToken);

        RemoteViews cloned = new RemoteViews(withCookie);

        PendingIntent found = extractAnyPendingIntent(cloned);
        assertEquals(whitelistToken, found.getWhitelistToken());
    }

    private PendingIntent extractAnyPendingIntent(RemoteViews cloned) {
        PendingIntent[] found = new PendingIntent[1];
        Parcel p = Parcel.obtain();
        try {
            PendingIntent.setOnMarshaledListener((intent, parcel, flags) -> {
                if (parcel == p) {
                    found[0] = intent;
                }
            });
            cloned.writeToParcel(p, 0);
        } finally {
            p.recycle();
            PendingIntent.setOnMarshaledListener(null);
        }
        return found[0];
    }

    @Test
    public void sharedElement_pendingIntent_notifyParent() throws Exception {
        RemoteViews views = new RemoteViews(mPackage, R.layout.remote_views_test);
        PendingIntent pi = PendingIntent.getBroadcast(mContext, 0,
                new Intent("android.widget.RemoteViewsTest_shared_element")
                        .setPackage(mContext.getPackageName()),
                PendingIntent.FLAG_ONE_SHOT | PendingIntent.FLAG_MUTABLE);
        views.setOnClickResponse(R.id.image, RemoteViews.RemoteResponse.fromPendingIntent(pi)
                .addSharedElement(0, "e0")
                .addSharedElement(1, "e1")
                .addSharedElement(2, "e2"));

        WidgetContainer container = new WidgetContainer(mContext);
        container.addView(new RemoteViews(views).apply(mContext, container));
        container.findViewById(R.id.image).performClick();

        assertArrayEquals(container.mSharedViewIds, new int[] {0, 1, 2});
        assertArrayEquals(container.mSharedViewNames, new String[] {"e0", "e1", "e2"});
    }

    @Test
    public void setIntTag() {
        RemoteViews views = new RemoteViews(mPackage, R.layout.remote_views_test);
        int index = 10;
        views.setIntTag(
                R.id.layout, com.android.internal.R.id.notification_action_index_tag, index);

        RemoteViews recovered = parcelAndRecreate(views);
        RemoteViews cloned = new RemoteViews(recovered);
        View inflated = cloned.apply(mContext, mContainer);

        assertEquals(
                index, inflated.getTag(com.android.internal.R.id.notification_action_index_tag));
    }

    private RemoteViews createRemoteViewsWithClobberedCheckedListener(int layoutId) {
        RemoteViews views = new RemoteViews(mPackage, layoutId);
        PendingIntent pi = PendingIntent.getBroadcast(mContext, 0,
                new Intent("dummy_action").setPackage(mContext.getPackageName()),
                PendingIntent.FLAG_ONE_SHOT | PendingIntent.FLAG_MUTABLE);
        views.setOnCheckedChangeResponse(R.id.value_two,
                RemoteViews.RemoteResponse.fromPendingIntent(pi));

        int tagKey = com.android.internal.R.id.remote_checked_change_listener_tag;
        views.setIntTag(R.id.value_two, tagKey, 0);
        return views;
    }

    private RemoteViews createRemoteViewsWithClobberedCheckedListener() {
        return createRemoteViewsWithClobberedCheckedListener(R.layout.radiogroup_checkedchild);
    }

    @Ignore("b/529138788")
    @Test
    public void setCompoundButtonChecked_doesNotFireListenerWhenClobbered() throws Exception {
        RemoteViews views = createRemoteViewsWithClobberedCheckedListener();
        views.setCompoundButtonChecked(R.id.value_two, true);

        boolean[] interactionFired = new boolean[1];
        RemoteViews.InteractionHandler handler = (view, pendingIntent, response) -> {
            interactionFired[0] = true;
            return true;
        };

        views.apply(mContext, mContainer, handler);

        assertFalse("Interaction should not have been fired!", interactionFired[0]);
    }

    @Ignore("b/529138788")
    @Test
    public void setRadioGroupChecked_doesNotFireListenerWhenClobbered() throws Exception {
        RemoteViews views = createRemoteViewsWithClobberedCheckedListener();
        views.setRadioGroupChecked(R.id.group, R.id.value_two);

        boolean[] interactionFired = new boolean[1];
        RemoteViews.InteractionHandler handler = (view, pendingIntent, response) -> {
            interactionFired[0] = true;
            return true;
        };

        views.apply(mContext, mContainer, handler);

        assertFalse("Interaction should not have been fired on RadioGroup check!",
                interactionFired[0]);
    }

    @Test
    public void setRadioGroupChecked_doesNotFireListenerOnNestedChildWhenClobbered()
            throws Exception {
        RemoteViews views = new RemoteViews(mPackage, R.layout.radiogroup_checkedchild);
        RemoteViews nestedContainer = new RemoteViews(mPackage, R.layout.remote_view_host);
        RemoteViews nestedRadio = createRemoteViewsWithClobberedCheckedListener(
                R.layout.radiogroup_checkedchild);
        nestedContainer.addView(R.id.container, nestedRadio);
        views.addView(R.id.group, nestedContainer);
        views.setRadioGroupChecked(R.id.group, R.id.value_two);

        boolean[] interactionFired = new boolean[1];
        RemoteViews.InteractionHandler handler = (view, pendingIntent, response) -> {
            interactionFired[0] = true;
            return true;
        };

        views.apply(mContext, mContainer, handler);

        assertFalse("Interaction should not have been fired on nested RadioGroup check!",
                interactionFired[0]);
    }

    @Test
    public void nestedViews_themesPropagateCorrectly() {
        Context themedContext =
                new ContextThemeWrapper(mContext, R.style.RelativeLayoutAlignBottom50Alpha);
        RelativeLayout rootParent = new RelativeLayout(themedContext);

        RemoteViews top = new RemoteViews(mPackage, R.layout.remote_view_relative_layout);
        RemoteViews inner1 =
                new RemoteViews(mPackage, R.layout.remote_view_relative_layout_with_theme);
        RemoteViews inner2 =
                new RemoteViews(mPackage, R.layout.remote_view_relative_layout);

        inner1.addView(R.id.themed_layout, inner2);
        top.addView(R.id.container, inner1);

        RelativeLayout root = (RelativeLayout) top.apply(themedContext, rootParent);
        assertEquals(0.5, root.getAlpha(), 0.);
        RelativeLayout.LayoutParams rootParams =
                (RelativeLayout.LayoutParams) root.getLayoutParams();
        assertEquals(RelativeLayout.TRUE,
                rootParams.getRule(RelativeLayout.ALIGN_PARENT_BOTTOM));

        // The theme is set on inner1View and its descendants. However, inner1View does
        // not get its layout params from its theme (though its descendants do), but other
        // attributes such as alpha are set.
        RelativeLayout inner1View = (RelativeLayout) root.getChildAt(0);
        assertEquals(R.id.themed_layout, inner1View.getId());
        assertEquals(0.25, inner1View.getAlpha(), 0.);
        RelativeLayout.LayoutParams inner1Params =
                (RelativeLayout.LayoutParams) inner1View.getLayoutParams();
        assertEquals(RelativeLayout.TRUE,
                inner1Params.getRule(RelativeLayout.ALIGN_PARENT_BOTTOM));

        RelativeLayout inner2View = (RelativeLayout) inner1View.getChildAt(0);
        assertEquals(0.25, inner2View.getAlpha(), 0.);
        RelativeLayout.LayoutParams inner2Params =
                (RelativeLayout.LayoutParams) inner2View.getLayoutParams();
        assertEquals(RelativeLayout.TRUE,
                inner2Params.getRule(RelativeLayout.ALIGN_PARENT_TOP));
    }

    private class WidgetContainer extends AppWidgetHostView {
        int[] mSharedViewIds;
        String[] mSharedViewNames;

        WidgetContainer(Context context) {
            super(context);
        }

        @Override
        public ActivityOptions createSharedElementActivityOptions(
                int[] sharedViewIds, String[] sharedViewNames, Intent fillInIntent) {
            mSharedViewIds = sharedViewIds;
            mSharedViewNames = sharedViewNames;
            return null;
        }
    }

    @Test
    public void visitUris() {
        RemoteViews views = new RemoteViews(mPackage, R.layout.remote_views_test);

        final Uri imageUri = Uri.parse("content://media/image");
        final Icon icon1 = Icon.createWithContentUri("content://media/icon1");
        final Icon icon2 = Icon.createWithContentUri("content://media/icon2");
        final Icon icon3 = Icon.createWithContentUri("content://media/icon3");
        final Icon icon4 = Icon.createWithContentUri("content://media/icon4");
        views.setImageViewUri(R.id.image, imageUri);
        views.setTextViewCompoundDrawables(R.id.text, icon1, icon2, icon3, icon4);

        Consumer<Uri> visitor = (Consumer<Uri>) spy(Consumer.class);
        views.visitUris(visitor);
        verify(visitor, times(1)).accept(eq(imageUri));
        verify(visitor, times(1)).accept(eq(icon1.getUri()));
        verify(visitor, times(1)).accept(eq(icon2.getUri()));
        verify(visitor, times(1)).accept(eq(icon3.getUri()));
        verify(visitor, times(1)).accept(eq(icon4.getUri()));
    }

    @Test
    public void visitUris_themedIcons() {
        RemoteViews views = new RemoteViews(mPackage, R.layout.remote_views_test);
        final Icon iconLight = Icon.createWithContentUri("content://light/icon");
        final Icon iconDark = Icon.createWithContentUri("content://dark/icon");
        views.setIcon(R.id.layout, "setLargeIcon", iconLight, iconDark);

        Consumer<Uri> visitor = (Consumer<Uri>) spy(Consumer.class);
        views.visitUris(visitor);
        verify(visitor, times(1)).accept(eq(iconLight.getUri()));
        verify(visitor, times(1)).accept(eq(iconDark.getUri()));
    }

    @Test
    public void visitUris_nestedViews() {
        final RemoteViews outer = new RemoteViews(mPackage, R.layout.remote_views_test);

        final RemoteViews inner = new RemoteViews(mPackage, 33);
        final Uri imageUriI = Uri.parse("content://inner/image");
        final Icon icon1 = Icon.createWithContentUri("content://inner/icon1");
        final Icon icon2 = Icon.createWithContentUri("content://inner/icon2");
        final Icon icon3 = Icon.createWithContentUri("content://inner/icon3");
        final Icon icon4 = Icon.createWithContentUri("content://inner/icon4");
        inner.setImageViewUri(R.id.image, imageUriI);
        inner.setTextViewCompoundDrawables(R.id.text, icon1, icon2, icon3, icon4);

        outer.addView(R.id.layout, inner);

        Consumer<Uri> visitor = (Consumer<Uri>) spy(Consumer.class);
        outer.visitUris(visitor);
        verify(visitor, times(1)).accept(eq(imageUriI));
        verify(visitor, times(1)).accept(eq(icon1.getUri()));
        verify(visitor, times(1)).accept(eq(icon2.getUri()));
        verify(visitor, times(1)).accept(eq(icon3.getUri()));
        verify(visitor, times(1)).accept(eq(icon4.getUri()));
    }

    @Test
    public void visitUris_separateOrientation() {
        final RemoteViews landscape = new RemoteViews(mPackage, R.layout.remote_views_test);
        final Uri imageUriL = Uri.parse("content://landscape/image");
        final Icon icon1L = Icon.createWithContentUri("content://landscape/icon1");
        final Icon icon2L = Icon.createWithContentUri("content://landscape/icon2");
        final Icon icon3L = Icon.createWithContentUri("content://landscape/icon3");
        final Icon icon4L = Icon.createWithContentUri("content://landscape/icon4");
        landscape.setImageViewUri(R.id.image, imageUriL);
        landscape.setTextViewCompoundDrawables(R.id.text, icon1L, icon2L, icon3L, icon4L);

        final RemoteViews portrait = new RemoteViews(mPackage, 33);
        final Uri imageUriP = Uri.parse("content://portrait/image");
        final Icon icon1P = Icon.createWithContentUri("content://portrait/icon1");
        final Icon icon2P = Icon.createWithContentUri("content://portrait/icon2");
        final Icon icon3P = Icon.createWithContentUri("content://portrait/icon3");
        final Icon icon4P = Icon.createWithContentUri("content://portrait/icon4");
        portrait.setImageViewUri(R.id.image, imageUriP);
        portrait.setTextViewCompoundDrawables(R.id.text, icon1P, icon2P, icon3P, icon4P);

        RemoteViews views = new RemoteViews(landscape, portrait);

        Consumer<Uri> visitor = (Consumer<Uri>) spy(Consumer.class);
        views.visitUris(visitor);
        verify(visitor, times(1)).accept(eq(imageUriL));
        verify(visitor, times(1)).accept(eq(icon1L.getUri()));
        verify(visitor, times(1)).accept(eq(icon2L.getUri()));
        verify(visitor, times(1)).accept(eq(icon3L.getUri()));
        verify(visitor, times(1)).accept(eq(icon4L.getUri()));
        verify(visitor, times(1)).accept(eq(imageUriP));
        verify(visitor, times(1)).accept(eq(icon1P.getUri()));
        verify(visitor, times(1)).accept(eq(icon2P.getUri()));
        verify(visitor, times(1)).accept(eq(icon3P.getUri()));
        verify(visitor, times(1)).accept(eq(icon4P.getUri()));
    }

    @Test
    public void visitUris_sizedViews() {
        final RemoteViews large = new RemoteViews(mPackage, R.layout.remote_views_test);
        final Uri imageUriL = Uri.parse("content://large/image");
        final Icon icon1L = Icon.createWithContentUri("content://large/icon1");
        final Icon icon2L = Icon.createWithContentUri("content://large/icon2");
        final Icon icon3L = Icon.createWithContentUri("content://large/icon3");
        final Icon icon4L = Icon.createWithContentUri("content://large/icon4");
        large.setImageViewUri(R.id.image, imageUriL);
        large.setTextViewCompoundDrawables(R.id.text, icon1L, icon2L, icon3L, icon4L);

        final RemoteViews small = new RemoteViews(mPackage, 33);
        final Uri imageUriS = Uri.parse("content://small/image");
        final Icon icon1S = Icon.createWithContentUri("content://small/icon1");
        final Icon icon2S = Icon.createWithContentUri("content://small/icon2");
        final Icon icon3S = Icon.createWithContentUri("content://small/icon3");
        final Icon icon4S = Icon.createWithContentUri("content://small/icon4");
        small.setImageViewUri(R.id.image, imageUriS);
        small.setTextViewCompoundDrawables(R.id.text, icon1S, icon2S, icon3S, icon4S);

        HashMap<SizeF, RemoteViews> sizedViews = new HashMap<>();
        sizedViews.put(new SizeF(300, 300), large);
        sizedViews.put(new SizeF(100, 100), small);
        RemoteViews views = new RemoteViews(sizedViews);

        Consumer<Uri> visitor = (Consumer<Uri>) spy(Consumer.class);
        views.visitUris(visitor);
        verify(visitor, times(1)).accept(eq(imageUriL));
        verify(visitor, times(1)).accept(eq(icon1L.getUri()));
        verify(visitor, times(1)).accept(eq(icon2L.getUri()));
        verify(visitor, times(1)).accept(eq(icon3L.getUri()));
        verify(visitor, times(1)).accept(eq(icon4L.getUri()));
        verify(visitor, times(1)).accept(eq(imageUriS));
        verify(visitor, times(1)).accept(eq(icon1S.getUri()));
        verify(visitor, times(1)).accept(eq(icon2S.getUri()));
        verify(visitor, times(1)).accept(eq(icon3S.getUri()));
        verify(visitor, times(1)).accept(eq(icon4S.getUri()));
    }

    @Test
    public void layoutInflaterFactory_nothingSet_returnsNull() {
        final RemoteViews rv = new RemoteViews(mPackage, R.layout.remote_views_test);
        assertNull(rv.getLayoutInflaterFactory());
    }

    @Test
    public void layoutInflaterFactory_replacesImageView_viewReplaced() {
        final RemoteViews rv = new RemoteViews(mPackage, R.layout.remote_views_test);
        final View replacement = new FrameLayout(mContext);
        replacement.setId(1337);

        LayoutInflater.Factory2 factory = createLayoutInflaterFactory("ImageView", replacement);
        rv.setLayoutInflaterFactory(factory);

        // Now inflate the views.
        View inflated = rv.apply(mContext, mContainer);

        assertEquals(factory, rv.getLayoutInflaterFactory());
        View replacedFrameLayout = inflated.findViewById(1337);
        assertNotNull(replacedFrameLayout);
        assertEquals(replacement, replacedFrameLayout);
        // ImageView should be fully replaced.
        assertNull(inflated.findViewById(R.id.image));
    }

    @Test
    public void layoutInflaterFactory_replacesImageView_settersStillFunctional() {
        final RemoteViews rv = new RemoteViews(mPackage, R.layout.remote_views_test);
        final TextView replacement = new TextView(mContext);
        replacement.setId(R.id.text);
        final String testText = "testText";
        rv.setLayoutInflaterFactory(createLayoutInflaterFactory("TextView", replacement));
        rv.setTextViewText(R.id.text, testText);


        // Now inflate the views.
        View inflated = rv.apply(mContext, mContainer);

        TextView replacedTextView = inflated.findViewById(R.id.text);
        assertSame(replacement, replacedTextView);
        assertEquals(testText, replacedTextView.getText());
    }

    @Test
    public void inflate_withFragment_throwsInflateException() {
        final RemoteViews rv = new RemoteViews(mPackage, R.layout.remote_views_fragment_test);
        assertThrows(InflateException.class, () -> rv.apply(mContext, mContainer));
    }

    @Test
    public void estimateMemoryUsage() {
        Bitmap b1 = Bitmap.createBitmap(1024, 768, Bitmap.Config.ARGB_8888);
        int b1Memory = b1.getAllocationByteCount();
        Bitmap b2 = Bitmap.createBitmap(640, 480, Bitmap.Config.ARGB_8888);
        int b2Memory = b2.getAllocationByteCount();
        Bitmap b3 = Bitmap.createBitmap(800, 600, Bitmap.Config.ARGB_8888);
        int b3Memory = b3.getAllocationByteCount();

        final RemoteViews rv = new RemoteViews(mPackage, R.layout.remote_views_test);
        assertEquals(0, rv.estimateMemoryUsage());
        assertEquals(0, rv.estimateIconMemoryUsage());
        assertEquals(0, rv.estimateTotalBitmapMemoryUsage());

        rv.setBitmap(R.id.view, "setImageBitmap", b1);
        rv.setImageViewBitmap(R.id.view, b1); // second instance of b1 is cached
        rv.setBitmap(R.id.view, "setImageBitmap", b2);
        assertEquals(b1Memory + b2Memory, rv.estimateMemoryUsage());
        assertEquals(0, rv.estimateIconMemoryUsage());
        assertEquals(b1Memory + b2Memory, rv.estimateTotalBitmapMemoryUsage());

        rv.setIcon(R.id.view, "", Icon.createWithBitmap(b2));
        rv.setIcon(R.id.view, "", Icon.createWithBitmap(b3));
        rv.setImageViewIcon(R.id.view, Icon.createWithBitmap(b3));
        assertEquals(b1Memory + b2Memory, rv.estimateMemoryUsage());
        assertEquals(b2Memory + (2 * b3Memory), rv.estimateIconMemoryUsage());
        assertEquals(b1Memory + (2 * b2Memory) + (2 * b3Memory),
                rv.estimateTotalBitmapMemoryUsage());
    }

    @Test
    public void offloadBitmaps() {
        Bitmap bitmap1 = Bitmap.createBitmap(10, 10, Bitmap.Config.ARGB_8888)
                .copy(Bitmap.Config.ARGB_8888, false);
        Icon icon1 = Icon.createWithBitmap(bitmap1);

        RemoteViews views = new RemoteViews(mPackage, R.layout.remote_views_test);
        views.setImageViewIcon(R.id.image, icon1);

        // Verify no URIs initially visited
        Consumer<Uri> visitor = (Consumer<Uri>) spy(Consumer.class);
        views.visitUris(visitor);
        verify(visitor, never()).accept(any());

        // Offload bitmaps
        Uri expectedUri = Uri.parse("content://offload/bitmap1");
        Function<Bitmap, Uri> offloader = mock(Function.class);
        doReturn(expectedUri).when(offloader).apply(any());

        views.offloadBitmaps(offloader);

        // Verify offloader was called with the bitmap
        verify(offloader, times(1)).apply(eq(bitmap1));

        // Verify the URI is now visited
        views.visitUris(visitor);
        verify(visitor, times(1)).accept(eq(expectedUri));
    }

    @Test
    public void offloadBitmaps_deduplicated() {
        Bitmap bitmap1 = Bitmap.createBitmap(10, 10, Bitmap.Config.ARGB_8888)
                .copy(Bitmap.Config.ARGB_8888, false);
        Icon icon1 = Icon.createWithBitmap(bitmap1);
        Icon icon2 = Icon.createWithBitmap(bitmap1); // Same bitmap

        RemoteViews views = new RemoteViews(mPackage, R.layout.remote_views_test);
        views.setImageViewIcon(R.id.image, icon1);
        views.setImageViewIcon(R.id.text, icon2);

        Uri expectedUri = Uri.parse("content://offload/bitmap1");
        Function<Bitmap, Uri> offloader = mock(Function.class);
        doReturn(expectedUri).when(offloader).apply(any());

        views.offloadBitmaps(offloader);

        // Verify offloader was called only once for the same bitmap
        verify(offloader, times(1)).apply(eq(bitmap1));

        // Verify the URI is visited
        Consumer<Uri> visitor = (Consumer<Uri>) spy(Consumer.class);
        views.visitUris(visitor);
        verify(visitor, atLeastOnce()).accept(eq(expectedUri));
    }

    @Test
    public void estimateMemoryUsage_landscapePortrait() {
        Bitmap b1 = Bitmap.createBitmap(1024, 768, Bitmap.Config.ARGB_8888);
        int b1Memory = b1.getAllocationByteCount();
        Bitmap b2 = Bitmap.createBitmap(640, 480, Bitmap.Config.ARGB_8888);
        int b2Memory = b2.getAllocationByteCount();
        Bitmap b3 = Bitmap.createBitmap(800, 600, Bitmap.Config.ARGB_8888);
        int b3Memory = b3.getAllocationByteCount();
        Bitmap b4 = Bitmap.createBitmap(320, 240, Bitmap.Config.ARGB_8888);
        int b4Memory = b4.getAllocationByteCount();

        // Landscape and portrait using same bitmaps get deduplicated.
        final RemoteViews rv = new RemoteViews(mPackage, R.layout.remote_views_test);
        rv.setBitmap(R.id.view, "setImageBitmap", b1);
        rv.setIcon(R.id.view, "", Icon.createWithBitmap(b2));
        RemoteViews landscapePortraitViews = new RemoteViews(rv, rv);
        assertEquals(b1Memory, landscapePortraitViews.estimateMemoryUsage());
        assertEquals(b2Memory, landscapePortraitViews.estimateIconMemoryUsage());
        assertEquals(b1Memory + b2Memory,
                landscapePortraitViews.estimateTotalBitmapMemoryUsage());

        final RemoteViews rv2 = new RemoteViews(mPackage, R.layout.remote_views_test);
        rv.setBitmap(R.id.view, "setImageBitmap", b3);
        rv.setIcon(R.id.view, "", Icon.createWithBitmap(b4));
        landscapePortraitViews = new RemoteViews(rv, rv2);
        assertEquals(b1Memory + b3Memory, landscapePortraitViews.estimateMemoryUsage());
        assertEquals(b2Memory + b4Memory, landscapePortraitViews.estimateIconMemoryUsage());
        assertEquals(b1Memory + b2Memory + b3Memory + b4Memory,
                landscapePortraitViews.estimateTotalBitmapMemoryUsage());
    }

    @Test
    public void estimateMemoryUsage_sizedViews() {
        Bitmap b1 = Bitmap.createBitmap(1024, 768, Bitmap.Config.ARGB_8888);
        int b1Memory = b1.getAllocationByteCount();
        Bitmap b2 = Bitmap.createBitmap(640, 480, Bitmap.Config.ARGB_8888);
        int b2Memory = b2.getAllocationByteCount();
        Bitmap b3 = Bitmap.createBitmap(800, 600, Bitmap.Config.ARGB_8888);
        int b3Memory = b3.getAllocationByteCount();
        Bitmap b4 = Bitmap.createBitmap(320, 240, Bitmap.Config.ARGB_8888);
        int b4Memory = b4.getAllocationByteCount();

        // Sized views using same bitmaps get deduplicated.
        final RemoteViews rv = new RemoteViews(mPackage, R.layout.remote_views_test);
        rv.setBitmap(R.id.view, "setImageBitmap", b1);
        rv.setIcon(R.id.view, "", Icon.createWithBitmap(b2));
        RemoteViews sizedViews = new RemoteViews(
                Map.of(new SizeF(0f, 0f), rv, new SizeF(1f, 1f), rv));
        assertEquals(b1Memory, sizedViews.estimateMemoryUsage());
        assertEquals(b2Memory, sizedViews.estimateIconMemoryUsage());
        assertEquals(b1Memory + b2Memory, sizedViews.estimateTotalBitmapMemoryUsage());

        final RemoteViews rv2 = new RemoteViews(mPackage, R.layout.remote_views_test);
        rv.setBitmap(R.id.view, "setImageBitmap", b3);
        rv.setIcon(R.id.view, "", Icon.createWithBitmap(b4));
        sizedViews = new RemoteViews(Map.of(new SizeF(0f, 0f), rv, new SizeF(1f, 1f), rv2));
        assertEquals(b1Memory + b3Memory, sizedViews.estimateMemoryUsage());
        assertEquals(b2Memory + b4Memory, sizedViews.estimateIconMemoryUsage());
        assertEquals(b1Memory + b2Memory + b3Memory + b4Memory,
                sizedViews.estimateTotalBitmapMemoryUsage());
    }

    @Test
    public void estimateMemoryUsage_nestedViews() {
        Bitmap b1 = Bitmap.createBitmap(1024, 768, Bitmap.Config.ARGB_8888);
        int b1Memory = b1.getAllocationByteCount();
        Bitmap b2 = Bitmap.createBitmap(640, 480, Bitmap.Config.ARGB_8888);
        int b2Memory = b2.getAllocationByteCount();

        final RemoteViews rv1 = new RemoteViews(mPackage, R.layout.remote_views_test);
        rv1.setBitmap(R.id.view, "setImageBitmap", b1);
        final RemoteViews rv2 = new RemoteViews(mPackage, R.layout.remote_views_test);
        rv2.setIcon(R.id.view, "", Icon.createWithBitmap(b2));
        final RemoteViews rv = new RemoteViews(mPackage, R.layout.remote_views_test);
        rv.addView(R.id.view, rv1);
        rv.addView(R.id.view, rv2);
        assertEquals(b1Memory, rv.estimateMemoryUsage());
        assertEquals(b2Memory, rv.estimateIconMemoryUsage());
        assertEquals(b1Memory + b2Memory, rv.estimateTotalBitmapMemoryUsage());
    }

    @Test
    public void estimateMemoryUsage_remoteCollectionItems() {
        Bitmap b1 = Bitmap.createBitmap(1024, 768, Bitmap.Config.ARGB_8888);
        int b1Memory = b1.getAllocationByteCount();
        Bitmap b2 = Bitmap.createBitmap(640, 480, Bitmap.Config.ARGB_8888);
        int b2Memory = b2.getAllocationByteCount();

        final RemoteViews rv1 = new RemoteViews(mPackage, R.layout.remote_views_test);
        rv1.setBitmap(R.id.view, "setImageBitmap", b1);
        final RemoteViews rv2 = new RemoteViews(mPackage, R.layout.remote_views_test);
        rv2.setIcon(R.id.view, "", Icon.createWithBitmap(b2));
        final RemoteViews rv = new RemoteViews(mPackage, R.layout.remote_views_test);
        rv.setRemoteAdapter(R.id.view, new RemoteViews.RemoteCollectionItems.Builder().addItem(0L,
                rv1).addItem(1L, rv2).build());
        assertEquals(b1Memory, rv.estimateMemoryUsage());
        assertEquals(b2Memory, rv.estimateIconMemoryUsage());
        assertEquals(b1Memory + b2Memory, rv.estimateTotalBitmapMemoryUsage());
    }

    @Test
    public void remoteResponse_FillInIntentNestedIntentKeysCollected() {
        Intent fillInIntent = new Intent();
        fillInIntent.putExtra("extraIntent", new Intent());
        RemoteViews.RemoteResponse.fromFillInIntent(fillInIntent);
        assertNotEquals(0, fillInIntent.getExtendedFlags()
                & Intent.EXTENDED_FLAG_NESTED_INTENT_KEYS_COLLECTED);

        fillInIntent = new Intent();
        fillInIntent.putExtra("extraIntent", new Intent());
        RemoteViews rv = new RemoteViews(mPackage, R.layout.remote_views_test);
        rv.setOnClickFillInIntent(R.id.view, fillInIntent);
        assertNotEquals(0, fillInIntent.getExtendedFlags()
                & Intent.EXTENDED_FLAG_NESTED_INTENT_KEYS_COLLECTED);

        RemoteViews.RemoteResponse rr = RemoteViews.RemoteResponse.fromFillInIntent(null);
        assertNotNull(rr);
    }

    @Test
    public void collectAllIntents_collects_results_from_binder() throws Exception {
        Intent testIntent = new Intent("action_1")
                .setComponent(new ComponentName(mPackage, "dummy"));
        RemoteViews views = new RemoteViews(mPackage, R.layout.remote_views_list);
        views.setRemoteAdapter(R.id.list, testIntent);

        ServiceCollectionCache cache = mock(ServiceCollectionCache.class);
        CompletableFuture<Void> result = views.collectAllIntents(10, true, cache);

        ArgumentCaptor<Consumer<IBinder>> taskCaptor = ArgumentCaptor.forClass(Consumer.class);
        verify(cache).connectAndConsume(eq(testIntent), taskCaptor.capture());

        assertFalse(result.isDone());
        ViewsFactory factory = spy(new ViewsFactory());
        doReturn(factory).when(factory).queryLocalInterface(any());
        taskCaptor.getValue().accept(factory);

        verify(factory).getRemoteCollectionItems(anyInt(), eq(10), eq(true));
        assertTrue(result.isDone());
        assertFalse(result.isCompletedExceptionally());
    }

    @Test
    public void collectAllIntents_captures_errors_from_binder() throws Exception {
        Intent testIntent = new Intent("action_1")
                .setComponent(new ComponentName(mPackage, "dummy"));
        RemoteViews views = new RemoteViews(mPackage, R.layout.remote_views_list);
        views.setRemoteAdapter(R.id.list, testIntent);

        ServiceCollectionCache cache = mock(ServiceCollectionCache.class);
        CompletableFuture<Void> result = views.collectAllIntents(10, true, cache);

        ArgumentCaptor<Consumer<IBinder>> taskCaptor = ArgumentCaptor.forClass(Consumer.class);
        verify(cache).connectAndConsume(eq(testIntent), taskCaptor.capture());

        assertFalse(result.isDone());
        ViewsFactory factory = spy(new ViewsFactory());
        doReturn(factory).when(factory).queryLocalInterface(any());

        doThrow(new RemoteException("test_error")).when(factory)
                .getRemoteCollectionItems(anyInt(), anyInt(), anyBoolean());
        taskCaptor.getValue().accept(factory);
        assertTrue(result.isDone());
        assertTrue(result.isCompletedExceptionally());
    }

    @Test
    public void setChronometer_withElapsedRealtime() {
        long elapsedRealtime = SystemClock.elapsedRealtime();
        RemoteViews remoteViews = new RemoteViews(mPackage, R.layout.chronometer_layout);
        remoteViews.setChronometer(R.id.chronometer, elapsedRealtime, null, false);

        View inflated = remoteViews.apply(mContext, mContainer);
        Chronometer chronometer = inflated.findViewById(R.id.chronometer);

        assertThat(chronometer).isNotNull();
        assertThat(chronometer.getBase()).isEqualTo(elapsedRealtime);
    }

    @Test
    public void setChronometer_withSystemClockInstant() {
        Instant instant = InstantSource.system().instant();
        long elapsedRealtime = SystemClock.elapsedRealtime();
        RemoteViews remoteViews = new RemoteViews(mPackage, R.layout.chronometer_layout);
        remoteViews.setChronometer(R.id.chronometer, instant, null, false);

        View inflated = remoteViews.apply(mContext, mContainer);
        Chronometer chronometer = inflated.findViewById(R.id.chronometer);

        assertThat(chronometer).isNotNull();
        assertThat(chronometer.getBase()).isWithin(500).of(elapsedRealtime);
    }

    @Ignore("b/529138788")
    @Test
    public void setPausedChronometer_showsDuration() {
        long elapsedRealtime = SystemClock.elapsedRealtime();
        Duration pausedDuration = Duration.ofMinutes(3);
        RemoteViews remoteViews = new RemoteViews(mPackage, R.layout.chronometer_layout);
        remoteViews.setChronometerPaused(R.id.chronometer, pausedDuration);

        View inflated = remoteViews.apply(mContext, mContainer);
        Chronometer chronometer = inflated.findViewById(R.id.chronometer);

        assertThat(chronometer).isNotNull();
        assertThat(chronometer.getText()).isEqualTo("03:00");
        assertThat(chronometer.getBase()).isWithin(500)
                .of(elapsedRealtime - pausedDuration.toMillis());
    }

    @Test
    public void createPreviewFromProto_afterWritePreviewToProto_restoresActionWithInstant()
            throws Exception {
        RemoteViews original = new RemoteViews(mPackage, R.layout.chronometer_layout);
        Instant instant = InstantSource.system().instant().minus(30, MINUTES);
        original.setChronometer(R.id.chronometer, instant, null, false);

        RemoteViews restored = serializeAndRecreate(original);

        // Verify by applying.
        View inflated = restored.apply(mContext, mContainer);
        Chronometer chronometer = inflated.findViewById(R.id.chronometer);
        assertThat(chronometer.getText()).isEqualTo("30:00");
    }

    @Test
    public void createPreviewFromProto_afterWritePreviewToProto_restoresActionWithDuration()
            throws Exception {
        RemoteViews original = new RemoteViews(mPackage, R.layout.chronometer_layout);
        Duration pausedDuration = Duration.ofMinutes(5);
        original.setChronometerPaused(R.id.chronometer, pausedDuration);

        RemoteViews restored = serializeAndRecreate(original);

        // Verify by applying.
        View inflated = restored.apply(mContext, mContainer);
        Chronometer chronometer = inflated.findViewById(R.id.chronometer);
        assertThat(chronometer.getText()).isEqualTo("05:00");
    }

    /** Sample view with a remotable method receiving {@code List<CharSequence> }. */
    public static class MultiTextView extends TextView {

        private List<CharSequence> mTextList;

        public MultiTextView(Context context) {
            super(context);
        }

        public List<CharSequence> getTextList() {
            return mTextList;
        }

        /** Test method receiving {@code List<CharSequence>}. */
        @RemotableViewMethod(asyncImpl = "setTextListAsync")
        public void setTextList(List<CharSequence> textList) {
            mTextList = textList;
        }

        /** Test async method receiving {@code List<CharSequence>}. */
        @NonNull
        public Runnable setTextListAsync(List<CharSequence> texts) {
            return () -> setTextList(texts);
        }
    }

    @Test
    public void setCharSequenceList_sets() {
        List<CharSequence> charSequenceList = List.of(
                new SpannableStringBuilder().append("Hello", new ForegroundColorSpan(Color.BLUE),
                        0),
                "plain string world");

        // Platform views don't have suitable remotable methods for this, so plonk a custom one.
        MultiTextView testView = new MultiTextView(mContext);
        testView.setId(R.id.text);
        RemoteViews remoteViews = new RemoteViews(mPackage, R.layout.remote_views_text);
        LayoutInflater.Factory2 factory = createLayoutInflaterFactory("TextView", testView);
        remoteViews.setLayoutInflaterFactory(factory);

        remoteViews.setCharSequenceList(R.id.text, "setTextList", charSequenceList);
        View inflated = remoteViews.apply(mContext, mContainer);
        assertThat(inflated).isSameInstanceAs(testView);

        List<CharSequence> arrived = testView.getTextList();
        assertThat(arrived).hasSize(2);
        assertThat(arrived.get(0).toString()).isEqualTo("Hello");
        assertThat(arrived.get(0)).isInstanceOf(Spanned.class);
        assertThat(arrived.get(1).toString()).isEqualTo("plain string world");
    }

    /** Sample view with a remotable method receiving {@code List<Integer> }. */
    public static class MultiSomethingElseView extends TextView {

        public MultiSomethingElseView(Context context) {
            super(context);
        }

        /** Test method receiving {@code List<Integer>}. */
        @RemotableViewMethod(asyncImpl = "setNumberListAsync")
        public void setNumberList(List<Integer> numberList) {
            // Don't care; we'll never call this.
        }

        /** Test async method receiving {@code List<Integer>}. */
        @NonNull
        public Runnable setNumberListAsync(List<Integer> numberList) {
            return () -> setNumberList(numberList);
        }
    }

    @Test
    public void setCharSequenceList_failsOnMethodWithWrongListArgument() {
        List<CharSequence> charSequenceList = List.of("one", "two");

        // Platform views don't have suitable remotable methods for this, so plonk a custom one.
        MultiSomethingElseView testView = new MultiSomethingElseView(mContext);
        testView.setId(R.id.text);
        RemoteViews remoteViews = new RemoteViews(mPackage, R.layout.remote_views_text);
        LayoutInflater.Factory2 factory = createLayoutInflaterFactory("TextView", testView);
        remoteViews.setLayoutInflaterFactory(factory);

        remoteViews.setCharSequenceList(R.id.text, "setNumberList", charSequenceList);
        RemoteViews.ActionException ex = assertThrows(RemoteViews.ActionException.class,
                () -> remoteViews.apply(mContext, mContainer));

        assertThat(ex.getMessage()).contains(
                "MultiSomethingElseView doesn't have method: setNumberList(interface java.util"
                        + ".List<interface java.lang.CharSequence>)");
    }

    public static class CustomImageView extends ImageView {
        public CustomImageView(Context context) {
            super(context);
        }

        @RemotableViewMethod
        public void setCustomBitmap(Icon icon) {
            setImageIcon(icon);
        }
    }

    @Test
    public void createPreviewFromProto_withLegacyBitmapCache_restoresIcon() throws Exception {
        Bitmap bitmap1 = Bitmap.createBitmap(10, 10, Bitmap.Config.ARGB_8888);
        bitmap1.eraseColor(Color.RED);
        Bitmap bitmap2 = Bitmap.createBitmap(10, 10, Bitmap.Config.ARGB_8888);
        bitmap2.eraseColor(Color.BLUE);

        ByteArrayOutputStream os1 = new ByteArrayOutputStream();
        bitmap1.compress(Bitmap.CompressFormat.PNG, 100, os1);
        byte[] bitmapBytes1 = os1.toByteArray();

        ByteArrayOutputStream os2 = new ByteArrayOutputStream();
        bitmap2.compress(Bitmap.CompressFormat.PNG, 100, os2);
        byte[] bitmapBytes2 = os2.toByteArray();

        ProtoOutputStream out = new ProtoOutputStream();
        out.write(RemoteViewsProto.PACKAGE_NAME, mPackage);
        out.write(RemoteViewsProto.LAYOUT_ID,
                mContext.getResources().getResourceName(R.layout.remote_views_test));
        out.write(RemoteViewsProto.MODE, 0); // MODE_NORMAL
        out.write(RemoteViewsProto.IS_ROOT, true);
        out.write(RemoteViewsProto.BITMAP_CACHE, bitmapBytes1);
        out.write(RemoteViewsProto.BITMAP_CACHE, bitmapBytes2);

        // Action 1: setImageBitmap (standard, translated to setImageIcon)
        long actionToken1 = out.start(RemoteViewsProto.ACTIONS);
        long bitmapReflectionToken1 = out.start(RemoteViewsProto.Action.BITMAP_REFLECTION_ACTION);
        out.write(RemoteViewsProto.BitmapReflectionAction.VIEW_ID,
                mContext.getResources().getResourceName(R.id.image));
        out.write(RemoteViewsProto.BitmapReflectionAction.METHOD_NAME, "setImageBitmap");
        out.write(RemoteViewsProto.BitmapReflectionAction.BITMAP_ID, 0);
        out.end(bitmapReflectionToken1);
        out.end(actionToken1);

        // Action 2: setCustomBitmap (custom, kept as ReflectionAction with Bitmap param)
        long actionToken2 = out.start(RemoteViewsProto.ACTIONS);
        long bitmapReflectionToken2 = out.start(RemoteViewsProto.Action.BITMAP_REFLECTION_ACTION);
        out.write(RemoteViewsProto.BitmapReflectionAction.VIEW_ID,
                mContext.getResources().getResourceName(R.id.image));
        out.write(RemoteViewsProto.BitmapReflectionAction.METHOD_NAME, "setCustomBitmap");
        out.write(RemoteViewsProto.BitmapReflectionAction.BITMAP_ID, 1);
        out.end(bitmapReflectionToken2);
        out.end(actionToken2);

        out.write(RemoteViewsProto.UID, 1000);

        ProtoInputStream in = new ProtoInputStream(out.getBytes());
        RemoteViews restored = RemoteViews.createPreviewFromProto(mContext, in);

        // We verify by applying it to a view.
        // Since we are using a custom method, we need a view that has it.
        CustomImageView customView = new CustomImageView(mContext);
        customView.setId(R.id.image);

        LayoutInflater.Factory2 factory = createLayoutInflaterFactory("ImageView", customView);
        restored.setLayoutInflaterFactory(factory);
        View inflated = restored.apply(mContext, mContainer);

        // Verify standard conversion (to Icon)
        ImageView imageView = inflated.findViewById(R.id.image);
        assertThat(imageView.getDrawable()).isInstanceOf(BitmapDrawable.class);
        Bitmap restoredBitmap1 = ((BitmapDrawable) imageView.getDrawable()).getBitmap();
        assertThat(restoredBitmap1.getPixel(5, 5)).isEqualTo(Color.BLUE);

        // Verify custom method (still uses Bitmap directly)
        // Since we can't easily verify the method call on a standard view, we'll check the actions.
        // We use reflection because the actions and the getActions() method are not public.
        java.lang.reflect.Field mActionsField = RemoteViews.class.getDeclaredField("mActions");
        mActionsField.setAccessible(true);
        java.util.List<?> actions = (java.util.List<?>) mActionsField.get(restored);
        Object action2 = actions.get(1);
        assertThat(action2.getClass().getSimpleName()).isEqualTo("ImageReflectionAction");

        java.lang.reflect.Field mMethodNameField =
                action2.getClass().getSuperclass().getDeclaredField("mMethodName");
        mMethodNameField.setAccessible(true);
        assertThat(mMethodNameField.get(action2)).isEqualTo("setCustomBitmap");
        java.lang.reflect.Field mValueField = action2.getClass().getDeclaredField("mLocalImage");
        mValueField.setAccessible(true);
        Object value2 = mValueField.get(action2);
        assertThat(value2.getClass().getSimpleName()).isEqualTo("LocalImage");
        java.lang.reflect.Method getIconMethod = value2.getClass().getDeclaredMethod("getIcon");
        getIconMethod.setAccessible(true);
        Icon icon2 = (Icon) getIconMethod.invoke(value2);
        assertThat(((Bitmap) icon2.getBitmap()).getPixel(5, 5)).isEqualTo(Color.BLUE);
    }

    @Test
    @EnableFlags(Flags.FLAG_REPLACEABLE_REMOTE_COMPOSE_PLAYER)
    public void getLayoutId_withDrawInstructions_returnsPlayerLayout() {
        RemoteViews.DrawInstructions drawInstructions = new RemoteViews.DrawInstructions.Builder(
                List.of(new byte[0])).build();
        RemoteViews rv = new RemoteViews(drawInstructions);

        assertThat(rv.getLayoutId()).isEqualTo(remote_compose_player);
    }

    @Test
    @DisableFlags(Flags.FLAG_REPLACEABLE_REMOTE_COMPOSE_PLAYER)
    public void getLayoutId_withDrawInstructions_flagDisabled_returnsZero() {
        RemoteViews.DrawInstructions drawInstructions = new RemoteViews.DrawInstructions.Builder(
                List.of(new byte[0])).build();
        RemoteViews rv = new RemoteViews(drawInstructions);

        assertThat(rv.getLayoutId()).isEqualTo(0);
    }

    @Test
    @EnableFlags(Flags.FLAG_REPLACEABLE_REMOTE_COMPOSE_PLAYER)
    public void apply_withDrawInstructions_inflatesPlayerLayout() {
        RemoteViews.DrawInstructions drawInstructions = new RemoteViews.DrawInstructions.Builder(
                List.of(new byte[0])).build();
        RemoteViews rv = new RemoteViews(drawInstructions);

        View result = rv.apply(mContext, null);

        assertThat(result).isInstanceOf(RemoteComposePlayer.class);
    }

    @Test
    @DisableFlags(Flags.FLAG_REPLACEABLE_REMOTE_COMPOSE_PLAYER)
    public void apply_withDrawInstructions_flagDisabled_inflatesPlayerManually() {
        RemoteViews.DrawInstructions drawInstructions = new RemoteViews.DrawInstructions.Builder(
                List.of(new byte[0])).build();
        RemoteViews rv = new RemoteViews(drawInstructions);

        View result = rv.apply(mContext, null);

        assertThat(result).isInstanceOf(RemoteComposePlayer.class);
    }

    @Test
    @EnableFlags(Flags.FLAG_REPLACEABLE_REMOTE_COMPOSE_PLAYER)
    public void apply_withDrawInstructions_withFactory_replacesPlayer() {
        RemoteViews.DrawInstructions drawInstructions = new RemoteViews.DrawInstructions.Builder(
                List.of(new byte[0])).build();
        RemoteViews rv = new RemoteViews(drawInstructions);
        View replacementView = new View(mContext);
        rv.setLayoutInflaterFactory(createLayoutInflaterFactory(RemoteComposePlayer.class.getName(),
                replacementView));

        View result = rv.apply(mContext, null);

        assertThat(result).isSameInstanceAs(replacementView);
    }

    private static LayoutInflater.Factory2 createLayoutInflaterFactory(String viewTypeToReplace,
            View replacementView) {
        return new LayoutInflater.Factory2() {
            @Nullable
            @Override
            public View onCreateView(@Nullable View parent, @NonNull String name,
                                     @NonNull Context context, @NonNull AttributeSet attrs) {
                if (viewTypeToReplace.equals(name)) {
                    return replacementView;
                }

                return null;
            }

            @Nullable
            @Override
            public View onCreateView(@NonNull String name, @NonNull Context context,
                                     @NonNull AttributeSet attrs) {
                return null;
            }
        };
    }

    @Test
    public void reduceImageSizes_nullIcon_doesNotCrash() {
        RemoteViews views = new RemoteViews(mPackage, R.layout.remote_views_test);
        views.setImageViewIcon(R.id.image, null);

        // This should not crash
        views.reduceImageSizes(100, 100);
    }

    @Test
    public void writePreviewToProto_nullIconInCache_doesNotCrash() throws Exception {
        RemoteViews views = new RemoteViews(mPackage, R.layout.remote_views_test);
        views.setImageViewIcon(R.id.image, null);

        // This should not crash
        RemoteViews restored = serializeAndRecreate(views);
        View inflated = restored.apply(mContext, mContainer);
        ImageView imageView = inflated.findViewById(R.id.image);
        assertNull(imageView.getDrawable());
    }

    private Icon createBitmapIcon(int color) {
        Bitmap bitmap = Bitmap.createBitmap(10, 10, Bitmap.Config.ARGB_8888);
        bitmap.eraseColor(color);
        return Icon.createWithBitmap(bitmap);
    }

    @Test
    public void writePreviewToProto_preserves_textViewDrawables() throws Exception {
        RemoteViews original = new RemoteViews(mPackage, R.layout.remote_views_test);
        original.setTextViewCompoundDrawables(R.id.text,
                createBitmapIcon(Color.RED),
                createBitmapIcon(Color.GREEN),
                createBitmapIcon(Color.BLUE),
                createBitmapIcon(Color.YELLOW));

        RemoteViews restored = serializeAndRecreate(original);

        // Verify by applying.
        View inflated = restored.apply(mContext, null);
        TextView textView = inflated.findViewById(R.id.text);
        assertThat(textView).isNotNull();
        Drawable[] drawables = textView.getCompoundDrawables();
        assertThat(drawables).hasLength(4);
        assertBitmapDrawableColor(drawables[0], Color.RED);
        assertBitmapDrawableColor(drawables[1], Color.GREEN);
        assertBitmapDrawableColor(drawables[2], Color.BLUE);
        assertBitmapDrawableColor(drawables[3], Color.YELLOW);
    }

    @Test
    public void writePreviewToProto_preserves_nighModeAction() throws Exception {
        RemoteViews original = new RemoteViews(mPackage, R.layout.remote_views_test);
        original.setIcon(R.id.image, "setImageIcon",
                createBitmapIcon(Color.RED),
                createBitmapIcon(Color.BLUE));

        RemoteViews restored = serializeAndRecreate(original);

        // Apply light context
        Configuration lightConfig = new Configuration(mContext.getResources().getConfiguration());
        lightConfig.uiMode = (lightConfig.uiMode & ~Configuration.UI_MODE_NIGHT_MASK)
                | Configuration.UI_MODE_NIGHT_NO;
        Context lightContext = mContext.createConfigurationContext(lightConfig);
        View inflatedLight = restored.apply(lightContext, null);
        ImageView imageViewLight = inflatedLight.findViewById(R.id.image);
        assertThat(imageViewLight).isNotNull();
        assertBitmapDrawableColor(imageViewLight.getDrawable(), Color.RED);

        // Apply dark context
        Configuration darkConfig = new Configuration(mContext.getResources().getConfiguration());
        darkConfig.uiMode = (darkConfig.uiMode & ~Configuration.UI_MODE_NIGHT_MASK)
                | Configuration.UI_MODE_NIGHT_YES;
        Context darkContext = mContext.createConfigurationContext(darkConfig);

        View inflatedDark = restored.apply(darkContext, null);
        ImageView imageViewDark = inflatedDark.findViewById(R.id.image);
        assertThat(imageViewDark).isNotNull();
        assertBitmapDrawableColor(imageViewDark.getDrawable(), Color.BLUE);
    }

    @Test
    public void writeToParcel_preserves_textViewDrawables() throws Exception {
        RemoteViews original = new RemoteViews(mPackage, R.layout.remote_views_test);
        original.setTextViewCompoundDrawables(R.id.text,
                createBitmapIcon(Color.RED),
                createBitmapIcon(Color.GREEN),
                createBitmapIcon(Color.BLUE),
                createBitmapIcon(Color.YELLOW));

        RemoteViews restored = parcelAndRecreate(original);

        // Verify by applying.
        View inflated = restored.apply(mContext, null);
        TextView textView = inflated.findViewById(R.id.text);
        assertThat(textView).isNotNull();
        Drawable[] drawables = textView.getCompoundDrawables();
        assertThat(drawables).hasLength(4);
        assertBitmapDrawableColor(drawables[0], Color.RED);
        assertBitmapDrawableColor(drawables[1], Color.GREEN);
        assertBitmapDrawableColor(drawables[2], Color.BLUE);
        assertBitmapDrawableColor(drawables[3], Color.YELLOW);
    }

    @Test
    public void writeToParcel_preserves_nightModeAction() throws Exception {
        RemoteViews original = new RemoteViews(mPackage, R.layout.remote_views_test);
        original.setIcon(R.id.image, "setImageIcon",
                createBitmapIcon(Color.RED),
                createBitmapIcon(Color.BLUE));

        RemoteViews restored = parcelAndRecreate(original);

        // Apply light context
        Configuration lightConfig = new Configuration(mContext.getResources().getConfiguration());
        lightConfig.uiMode = (lightConfig.uiMode & ~Configuration.UI_MODE_NIGHT_MASK)
                | Configuration.UI_MODE_NIGHT_NO;
        Context lightContext = mContext.createConfigurationContext(lightConfig);
        View inflatedLight = restored.apply(lightContext, null);
        ImageView imageViewLight = inflatedLight.findViewById(R.id.image);
        assertThat(imageViewLight).isNotNull();
        assertBitmapDrawableColor(imageViewLight.getDrawable(), Color.RED);

        // Apply dark context
        Configuration darkConfig = new Configuration(mContext.getResources().getConfiguration());
        darkConfig.uiMode = (darkConfig.uiMode & ~Configuration.UI_MODE_NIGHT_MASK)
                | Configuration.UI_MODE_NIGHT_YES;
        Context darkContext = mContext.createConfigurationContext(darkConfig);

        View inflatedDark = restored.apply(darkContext, null);
        ImageView imageViewDark = inflatedDark.findViewById(R.id.image);
        assertThat(imageViewDark).isNotNull();
        assertBitmapDrawableColor(imageViewDark.getDrawable(), Color.BLUE);
    }

    private void assertBitmapDrawableColor(Drawable drawable, int color) {
        assertThat(drawable).isInstanceOf(BitmapDrawable.class);
        Bitmap bitmap = ((BitmapDrawable) drawable).getBitmap();
        assertThat(bitmap.getPixel(0, 0)).isEqualTo(color);
    }

    @Test
    public void getLaunchOptions_sharedElement_withClickInteraction() {
        PendingIntent pi = PendingIntent.getActivity(mContext, 0, new Intent(),
                PendingIntent.FLAG_IMMUTABLE);
        RemoteViews.RemoteResponse response = RemoteViews.RemoteResponse.fromPendingIntent(pi)
                .addSharedElement(1, "element1");
        response.setInteractionType(RemoteViews.RemoteResponse.INTERACTION_TYPE_CLICK);

        AppWidgetHostView hostView = spy(new AppWidgetHostView(mContext));
        View view = new View(mContext);
        hostView.addView(view);

        ActivityOptions opts = mock(ActivityOptions.class);
        doReturn(opts).when(hostView).createSharedElementActivityOptions(any(), any(), any());

        Pair<Intent, ActivityOptions> result = response.getLaunchOptions(view);
        assertNotNull(result.second);
        assertEquals(opts, result.second);
    }

    @Test
    public void getLaunchOptions_sharedElement_withCheckedChangeInteraction() {
        PendingIntent pi = PendingIntent.getActivity(mContext, 0, new Intent(),
                PendingIntent.FLAG_IMMUTABLE);
        RemoteViews.RemoteResponse response = RemoteViews.RemoteResponse.fromPendingIntent(pi)
                .addSharedElement(1, "element1");
        response.setInteractionType(RemoteViews.RemoteResponse.INTERACTION_TYPE_CHECKED_CHANGE);

        AppWidgetHostView hostView = spy(new AppWidgetHostView(mContext));
        View view = new View(mContext);
        hostView.addView(view);

        ActivityOptions opts = mock(ActivityOptions.class);
        doReturn(opts).when(hostView).createSharedElementActivityOptions(any(), any(), any());

        Pair<Intent, ActivityOptions> result = response.getLaunchOptions(view);
        assertNotNull(result.second);
        assertNotEquals(opts, result.second);
        verify(hostView, never()).createSharedElementActivityOptions(any(), any(), any());
    }

    @Test
    @EnableFlags(Flags.FLAG_XR_WIDGETS_SUPPORT)
    public void getDrawInstructions_withDrawInstructions_returnsInstructions() {
        byte[] data = new byte[]{1, 2, 3};
        RemoteViews.DrawInstructions drawInstructions = new RemoteViews.DrawInstructions.Builder(
                List.of(data)).build();
        RemoteViews rv = new RemoteViews(drawInstructions);

        RemoteViews.DrawInstructions retrieved = rv.getDrawInstructions();
        assertNotNull(retrieved);
        List<byte[]> instructions = retrieved.getBytes();
        assertThat(instructions).hasSize(1);
        assertArrayEquals(data, instructions.get(0));
    }

    @Test
    @EnableFlags(Flags.FLAG_XR_WIDGETS_SUPPORT)
    public void getDrawInstructions_withXmlLayout_returnsNull() {
        RemoteViews rv = new RemoteViews(mPackage, R.layout.remote_views_test);

        assertNull(rv.getDrawInstructions());
    }

    @Test
    @EnableFlags(Flags.FLAG_XR_WIDGETS_SUPPORT)
    public void getDrawInstructions_sizedContainer_returnsSmallestInstructions() {
        byte[] smallData = new byte[]{10};
        byte[] largeData = new byte[]{20};
        RemoteViews smallRv = new RemoteViews(new RemoteViews.DrawInstructions.Builder(
                List.of(smallData)).build());
        RemoteViews largeRv = new RemoteViews(new RemoteViews.DrawInstructions.Builder(
                List.of(largeData)).build());
        RemoteViews container = new RemoteViews(Map.of(
                new SizeF(100, 100), smallRv,
                new SizeF(200, 200), largeRv));

        RemoteViews.DrawInstructions retrieved = container.getDrawInstructions();
        assertNotNull(retrieved);
        List<byte[]> instructions = retrieved.getBytes();
        assertThat(instructions).hasSize(1);
        assertArrayEquals(smallData, instructions.get(0));
    }

    @Test
    @EnableFlags(Flags.FLAG_XR_WIDGETS_SUPPORT)
    public void getDrawInstructions_landscapePortraitContainer_returnsPortraitInstructions() {
        byte[] landscapeData = new byte[]{10};
        byte[] portraitData = new byte[]{20};
        RemoteViews landscapeRv = new RemoteViews(new RemoteViews.DrawInstructions.Builder(
                List.of(landscapeData)).build());
        RemoteViews portraitRv = new RemoteViews(new RemoteViews.DrawInstructions.Builder(
                List.of(portraitData)).build());
        RemoteViews container = new RemoteViews(landscapeRv, portraitRv);

        RemoteViews.DrawInstructions retrieved = container.getDrawInstructions();
        assertNotNull(retrieved);
        List<byte[]> instructions = retrieved.getBytes();
        assertThat(instructions).hasSize(1);
        assertArrayEquals(portraitData, instructions.get(0));
    }

    public static class ViewsFactory extends IRemoteViewsFactory.Stub {

        @Override
        public RemoteViews.RemoteCollectionItems getRemoteCollectionItems(int capSize,
                int capBitmapSize, boolean invalidateData) throws RemoteException {
            RemoteViews.RemoteCollectionItems.Builder itemsBuilder =
                    new RemoteViews.RemoteCollectionItems.Builder();
            itemsBuilder.setHasStableIds(false).setViewTypeCount(1);
            return itemsBuilder.build();
        }
    }

    @Test
    @EnableFlags(Flags.FLAG_ENFORCE_REMOTE_COMPOSE_LIMITS)
    public void remoteCompose_mixingBanned_rootIsDrawInstructions_throwsException() {
        // Case: Root is DrawInstructions, cannot add child nested views
        byte[] dummyBytes = new byte[10];
        RemoteViews.DrawInstructions drawInstructions =
                new RemoteViews.DrawInstructions.Builder(java.util.List.of(dummyBytes)).build();
        RemoteViews rootRv = new RemoteViews(drawInstructions);

        RemoteViews childRv = new RemoteViews(mPackage, R.layout.remote_views_test);

        IllegalArgumentException ex1 =
                assertThrows(
                        IllegalArgumentException.class,
                        () -> {
                            rootRv.addView(R.id.layout, childRv);
                        });
        assertThat(ex1.getMessage())
                .isEqualTo("Cannot add a nested view to a RemoteViews with DrawInstructions.");
    }

    @Test
    @EnableFlags(Flags.FLAG_ENFORCE_REMOTE_COMPOSE_LIMITS)
    public void remoteCompose_mixingBanned_childIsDrawInstructions_throwsException() {
        // Case: Root is normal, cannot add child nested views with DrawInstructions
        byte[] dummyBytes = new byte[10];
        RemoteViews.DrawInstructions drawInstructions =
                new RemoteViews.DrawInstructions.Builder(java.util.List.of(dummyBytes)).build();
        RemoteViews normalRv = new RemoteViews(mPackage, R.layout.remote_views_test);
        RemoteViews childComposeRv = new RemoteViews(drawInstructions);

        IllegalArgumentException ex2 =
                assertThrows(
                        IllegalArgumentException.class,
                        () -> {
                            normalRv.addView(R.id.layout, childComposeRv);
                        });
        assertThat(ex2.getMessage())
                .isEqualTo("Cannot add a nested view that has DrawInstructions.");
    }

    @Test
    @EnableFlags(Flags.FLAG_ENFORCE_REMOTE_COMPOSE_LIMITS)
    public void remoteCompose_mixingBanned_inCollection_throwsException() {
        byte[] dummyBytes = new byte[10];
        RemoteViews.DrawInstructions drawInstructions =
                new RemoteViews.DrawInstructions.Builder(java.util.List.of(dummyBytes)).build();
        RemoteViews childComposeRv = new RemoteViews(drawInstructions);

        // Builder addItem must fail fast if view contains DrawInstructions
        RemoteViews.RemoteCollectionItems.Builder builder =
                new RemoteViews.RemoteCollectionItems.Builder();
        IllegalArgumentException exception =
                assertThrows(
                        IllegalArgumentException.class,
                        () -> {
                            builder.addItem(0, childComposeRv);
                        });
        assertThat(exception.getMessage())
                .isEqualTo(
                        "RemoteViews used in a RemoteCollectionItems cannot contain"
                            + " DrawInstructions.");
    }

    @Test
    @EnableFlags(Flags.FLAG_ENFORCE_REMOTE_COMPOSE_LIMITS)
    public void remoteCompose_mixingBanned_sizedViews_throwsException() {
        byte[] dummyBytes = new byte[10];
        RemoteViews.DrawInstructions drawInstructions =
                new RemoteViews.DrawInstructions.Builder(java.util.List.of(dummyBytes)).build();
        RemoteViews childComposeRv = new RemoteViews(drawInstructions);
        RemoteViews normalRv = new RemoteViews(mPackage, R.layout.remote_views_test);

        IllegalArgumentException exception =
                assertThrows(
                        IllegalArgumentException.class,
                        () -> {
                            new RemoteViews(
                                    java.util.Map.of(
                                            new android.util.SizeF(100, 100), childComposeRv,
                                            new android.util.SizeF(200, 200), normalRv));
                        });
        assertThat(exception.getMessage())
                .isEqualTo(
                        "Cannot mix RemoteViews with DrawInstructions and classic RemoteViews in"
                            + " sized remote views.");
    }

    @Test
    @EnableFlags(Flags.FLAG_ENFORCE_REMOTE_COMPOSE_LIMITS)
    public void remoteCompose_sizedViews_allDrawInstructions_allowed() {
        byte[] dummyBytes = new byte[10];
        RemoteViews.DrawInstructions drawInstructions1 =
                new RemoteViews.DrawInstructions.Builder(java.util.List.of(dummyBytes)).build();
        RemoteViews childComposeRv1 = new RemoteViews(drawInstructions1);
        RemoteViews.DrawInstructions drawInstructions2 =
                new RemoteViews.DrawInstructions.Builder(java.util.List.of(dummyBytes)).build();
        RemoteViews childComposeRv2 = new RemoteViews(drawInstructions2);

        // This should not throw an exception as all size RVs are draw instructions.
        new RemoteViews(
                java.util.Map.of(
                        new android.util.SizeF(100, 100), childComposeRv1,
                        new android.util.SizeF(200, 200), childComposeRv2));
    }

    private static void setHasDrawInstructions(RemoteViews rv, boolean hasDrawInstructions) {
        rv.setHasDrawInstructions(hasDrawInstructions);
    }

    @Test
    @EnableFlags(Flags.FLAG_ENFORCE_REMOTE_COMPOSE_LIMITS)
    public void remoteCompose_mixingBanned_landscapePortrait_throwsException() {
        byte[] dummyBytes = new byte[10];
        RemoteViews.DrawInstructions drawInstructions =
                new RemoteViews.DrawInstructions.Builder(java.util.List.of(dummyBytes)).build();
        RemoteViews childComposeRv = new RemoteViews(drawInstructions);
        RemoteViews normalRv = new RemoteViews(mPackage, R.layout.remote_views_test);

        IllegalArgumentException exception =
                assertThrows(
                        IllegalArgumentException.class,
                        () -> {
                            new RemoteViews(childComposeRv, normalRv);
                        });
        assertThat(exception.getMessage())
                .isEqualTo(
                        "Cannot mix RemoteViews with DrawInstructions and classic RemoteViews in"
                            + " landscape and portrait views.");
    }

    @Test
    @EnableFlags(Flags.FLAG_ENFORCE_REMOTE_COMPOSE_LIMITS)
    public void remoteCompose_landscapePortrait_classicThenDrawInstructions_throwsExp() {
        byte[] dummyBytes = new byte[10];
        RemoteViews.DrawInstructions drawInstructions =
                new RemoteViews.DrawInstructions.Builder(java.util.List.of(dummyBytes)).build();
        RemoteViews childComposeRv = new RemoteViews(drawInstructions);
        RemoteViews normalRv = new RemoteViews(mPackage, R.layout.remote_views_test);

        IllegalArgumentException exception =
                assertThrows(
                        IllegalArgumentException.class,
                        () -> {
                            new RemoteViews(normalRv, childComposeRv);
                        });
        assertThat(exception.getMessage())
                .isEqualTo(
                        "Cannot mix RemoteViews with DrawInstructions and classic RemoteViews in"
                            + " landscape and portrait views.");
    }

    @Test
    @EnableFlags(Flags.FLAG_ENFORCE_REMOTE_COMPOSE_LIMITS)
    public void remoteCompose_landscapePortrait_bothDrawInstructions_allowed() {
        byte[] dummyBytes = new byte[10];
        RemoteViews.DrawInstructions drawInstructions1 =
                new RemoteViews.DrawInstructions.Builder(java.util.List.of(dummyBytes)).build();
        RemoteViews childComposeRv1 = new RemoteViews(drawInstructions1);
        RemoteViews.DrawInstructions drawInstructions2 =
                new RemoteViews.DrawInstructions.Builder(java.util.List.of(dummyBytes)).build();
        RemoteViews childComposeRv2 = new RemoteViews(drawInstructions2);
        new RemoteViews(childComposeRv1, childComposeRv2);
    }

    @Test
    @EnableFlags(Flags.FLAG_ENFORCE_REMOTE_COMPOSE_LIMITS)
    public void remoteCompose_parcelAndRecreate_mixingBanned_rootIsDrawInstructions_throwsExp()
                    throws Exception {
        RemoteViews rootRv = new RemoteViews(mPackage, R.layout.remote_views_test);
        RemoteViews childRv = new RemoteViews(mPackage, R.layout.remote_views_test);
        rootRv.addView(R.id.layout, childRv);

        setHasDrawInstructions(rootRv, true);

        IllegalArgumentException exception =
                assertThrows(IllegalArgumentException.class, () -> parcelAndRecreate(rootRv));
        assertThat(exception.getMessage())
                .isEqualTo("RemoteViews with DrawInstructions cannot contain nested RemoteViews.");
    }

    @Test
    @EnableFlags(Flags.FLAG_ENFORCE_REMOTE_COMPOSE_LIMITS)
    public void remoteCompose_parcelAndRecreate_childIsDrawInstructions_throwsExp()
                    throws Exception {
        RemoteViews rootRv = new RemoteViews(mPackage, R.layout.remote_views_test);
        RemoteViews childComposeRv = new RemoteViews(mPackage, R.layout.remote_views_test);
        rootRv.addView(R.id.layout, childComposeRv);

        setHasDrawInstructions(childComposeRv, true);

        IllegalArgumentException exception =
                assertThrows(IllegalArgumentException.class, () -> parcelAndRecreate(rootRv));
        assertThat(exception.getMessage())
                .isEqualTo("Nested RemoteViews cannot contain DrawInstructions.");
    }

    @Test
    @EnableFlags(Flags.FLAG_ENFORCE_REMOTE_COMPOSE_LIMITS)
    public void remoteCompose_parcelAndRecreate_inCollection_rootHasDrawInstructions_throwsExp()
                    throws Exception {
        RemoteViews childRv = new RemoteViews(mPackage, R.layout.remote_views_test);
        RemoteViews.RemoteCollectionItems items =
                new RemoteViews.RemoteCollectionItems.Builder().addItem(0, childRv).build();
        RemoteViews rootRv = new RemoteViews(mPackage, R.layout.remote_views_test);
        rootRv.setRemoteAdapter(R.id.layout, items);

        setHasDrawInstructions(rootRv, true);

        IllegalArgumentException exception =
                assertThrows(IllegalArgumentException.class, () -> parcelAndRecreate(rootRv));
        assertThat(exception.getMessage())
                .isEqualTo("RemoteViews with DrawInstructions cannot contain nested RemoteViews.");
    }

    @Test
    @EnableFlags(Flags.FLAG_ENFORCE_REMOTE_COMPOSE_LIMITS)
    public void remoteCompose_parcelAndRecreate_inCollection_itemHasDrawInstructions_throwsExp()
                    throws Exception {
        RemoteViews childComposeRv = new RemoteViews(mPackage, R.layout.remote_views_test);
        RemoteViews.RemoteCollectionItems items =
                new RemoteViews.RemoteCollectionItems.Builder().addItem(0, childComposeRv).build();
        RemoteViews rootRv = new RemoteViews(mPackage, R.layout.remote_views_test);
        rootRv.setRemoteAdapter(R.id.layout, items);

        setHasDrawInstructions(childComposeRv, true);

        IllegalArgumentException exception =
                assertThrows(IllegalArgumentException.class, () -> parcelAndRecreate(rootRv));
        assertThat(exception.getMessage())
                .isEqualTo("RemoteViews used in a RemoteCollectionItems cannot"
                        + " contain DrawInstructions.");
    }

    @Test
    @EnableFlags(Flags.FLAG_ENFORCE_REMOTE_COMPOSE_LIMITS)
    public void remoteCompose_parcelAndRecreate_inCollectionIntent_itemHasDrawInst_throwsExp()
                    throws Exception {
        // Create a RemoteViews that will host a list/collection
        RemoteViews rootRv = new RemoteViews(mPackage, R.layout.remote_views_list);
        Intent testIntent = new Intent("action_1")
                .setComponent(new ComponentName(mPackage, "dummy"));
        rootRv.setRemoteAdapter(R.id.list, testIntent);

        // Setup a ViewsFactory mock that returns an item which we will later
        // set to have DrawInstructions
        RemoteViews childComposeRv = new RemoteViews(mPackage, R.layout.remote_views_test);
        RemoteViews.RemoteCollectionItems items =
                new RemoteViews.RemoteCollectionItems.Builder()
                        .addItem(0, childComposeRv)
                        .build();

        ViewsFactory mockFactory = mock(ViewsFactory.class);
        doReturn(mockFactory).when(mockFactory).queryLocalInterface(any());
        doReturn(items).when(mockFactory)
                .getRemoteCollectionItems(anyInt(), anyInt(), anyBoolean());

        // Mock the ServiceCollectionCache to return our factory
        ServiceCollectionCache cache = mock(ServiceCollectionCache.class);
        CompletableFuture<Void> result = rootRv.collectAllIntents(1000, true, cache);

        ArgumentCaptor<Consumer<IBinder>> taskCaptor = ArgumentCaptor.forClass(Consumer.class);
        verify(cache).connectAndConsume(eq(testIntent), taskCaptor.capture());

        taskCaptor.getValue().accept(mockFactory);

        assertTrue(result.isDone());
        assertFalse(result.isCompletedExceptionally());

        setHasDrawInstructions(childComposeRv, true);

        IllegalArgumentException exception =
                assertThrows(IllegalArgumentException.class, () -> parcelAndRecreate(rootRv));
        assertThat(exception.getMessage())
                .isEqualTo("RemoteViews used in a RemoteCollectionItems cannot contain"
                                            + " DrawInstructions.");
    }

    @Test
    @EnableFlags(Flags.FLAG_ENFORCE_REMOTE_COMPOSE_LIMITS)
    public void remoteCompose_parcelAndRecreate_unattachedCollection_itemHasDrawInst_throwsExp() {
        RemoteViews normalRv = new RemoteViews(mPackage, R.layout.remote_views_test);
        RemoteViews childComposeRv = new RemoteViews(mPackage, R.layout.remote_views_test);

        RemoteViews.RemoteCollectionItems items = new RemoteViews.RemoteCollectionItems.Builder()
                .addItem(0, normalRv)
                .addItem(1, childComposeRv)
                .build();

        setHasDrawInstructions(childComposeRv, true);

        Parcel p = Parcel.obtain();
        try {
            items.writeToParcel(p, 0);
            p.setDataPosition(0);

            IllegalArgumentException exception =
                    assertThrows(IllegalArgumentException.class, () -> {
                        RemoteViews.RemoteCollectionItems.CREATOR.createFromParcel(p);
                    });
            assertThat(exception.getMessage())
                    .isEqualTo("RemoteViews used in a RemoteCollectionItems cannot contain"
                            + " DrawInstructions.");
        } finally {
            p.recycle();
        }
    }

    @Test
    @EnableFlags(Flags.FLAG_ENFORCE_REMOTE_COMPOSE_LIMITS)
    public void remoteCompose_parcelAndRecreate_sizedViews_rootHasDrawInstructions_throwsExp()
                    throws Exception {
        RemoteViews normalRv1 = new RemoteViews(mPackage, R.layout.remote_views_test);
        RemoteViews normalRv2 = new RemoteViews(mPackage, R.layout.remote_views_test);
        RemoteViews rootRv =
                new RemoteViews(
                        Map.of(
                                new SizeF(100, 100), normalRv1,
                                new SizeF(200, 200), normalRv2));

        setHasDrawInstructions(rootRv, true);

        IllegalArgumentException exception =
                assertThrows(IllegalArgumentException.class, () -> parcelAndRecreate(rootRv));
        assertThat(exception.getMessage())
                .isEqualTo(
                        "RemoteViews with DrawInstructions cannot contain landscape/portrait or"
                            + " sized layouts.");
    }

    @Test
    @EnableFlags(Flags.FLAG_ENFORCE_REMOTE_COMPOSE_LIMITS)
    public void remoteCompose_parcelAndRecreate_sizedViews_sizeViewHasDrawInstruction_throwsExp()
                    throws Exception {
        RemoteViews normalRv1 = new RemoteViews(mPackage, R.layout.remote_views_test);
        RemoteViews normalRv2 = new RemoteViews(mPackage, R.layout.remote_views_test);
        RemoteViews rootRv =
                new RemoteViews(
                        Map.of(
                                new SizeF(100, 100), normalRv1,
                                new SizeF(200, 200), normalRv2));

        setHasDrawInstructions(normalRv1, true);

        IllegalArgumentException exception =
                assertThrows(IllegalArgumentException.class, () -> parcelAndRecreate(rootRv));
        assertThat(exception.getMessage())
                .isEqualTo(
                        "Cannot mix RemoteViews with DrawInstructions and classic RemoteViews in"
                            + " sized remote views.");
    }

    @Test
    @EnableFlags(Flags.FLAG_ENFORCE_REMOTE_COMPOSE_LIMITS)
    public void remoteCompose_parcelAndRecreate_sizedViews_allDrawInstructions_allowed()
            throws Exception {
        byte[] dummyBytes = new byte[10];
        RemoteViews.DrawInstructions drawInstructions1 =
                new RemoteViews.DrawInstructions.Builder(java.util.List.of(dummyBytes)).build();
        RemoteViews childComposeRv1 = new RemoteViews(drawInstructions1);
        RemoteViews.DrawInstructions drawInstructions2 =
                new RemoteViews.DrawInstructions.Builder(java.util.List.of(dummyBytes)).build();
        RemoteViews childComposeRv2 = new RemoteViews(drawInstructions2);

        RemoteViews rootRv =
                new RemoteViews(
                        java.util.Map.of(
                                new android.util.SizeF(100, 100), childComposeRv1,
                                new android.util.SizeF(200, 200), childComposeRv2));

        // This should not throw an exception.
        parcelAndRecreate(rootRv);
    }

    @Test
    @EnableFlags(Flags.FLAG_ENFORCE_REMOTE_COMPOSE_LIMITS)
    public void remoteCompose_parcelAndRecreate_landscapePortrait_rootHasDrawInst_throwsExp()
                    throws Exception {
        RemoteViews normalRv1 = new RemoteViews(mPackage, R.layout.remote_views_test);
        RemoteViews normalRv2 = new RemoteViews(mPackage, R.layout.remote_views_test);
        RemoteViews rootRv = new RemoteViews(normalRv1, normalRv2);

        setHasDrawInstructions(rootRv, true);

        IllegalArgumentException exception =
                assertThrows(IllegalArgumentException.class, () -> parcelAndRecreate(rootRv));
        assertThat(exception.getMessage())
                .isEqualTo(
                        "RemoteViews with DrawInstructions cannot contain landscape/portrait or"
                            + " sized layouts.");
    }

    @Test
    @EnableFlags(Flags.FLAG_ENFORCE_REMOTE_COMPOSE_LIMITS)
    public void remoteCompose_parcelAndRecreate_landscapePortrait_childHasDrawInst_throwsExp()
                    throws Exception {
        RemoteViews normalRv1 = new RemoteViews(mPackage, R.layout.remote_views_test);
        RemoteViews normalRv2 = new RemoteViews(mPackage, R.layout.remote_views_test);
        RemoteViews rootRv = new RemoteViews(normalRv1, normalRv2);

        setHasDrawInstructions(normalRv1, true);

        IllegalArgumentException exception =
                assertThrows(IllegalArgumentException.class, () -> parcelAndRecreate(rootRv));
        assertThat(exception.getMessage())
                .isEqualTo(
                        "Cannot mix RemoteViews with DrawInstructions and classic RemoteViews in"
                            + " landscape and portrait views.");
    }

    @Test
    @EnableFlags(Flags.FLAG_ENFORCE_REMOTE_COMPOSE_LIMITS)
    public void remoteCompose_parcelAndRecreate_landscapePortrait_secondChildHasDrawInst_throwsExp()
                    throws Exception {
        RemoteViews normalRv1 = new RemoteViews(mPackage, R.layout.remote_views_test);
        RemoteViews normalRv2 = new RemoteViews(mPackage, R.layout.remote_views_test);
        RemoteViews rootRv = new RemoteViews(normalRv1, normalRv2);

        setHasDrawInstructions(normalRv2, true);

        IllegalArgumentException exception =
                assertThrows(IllegalArgumentException.class, () -> parcelAndRecreate(rootRv));
        assertThat(exception.getMessage())
                .isEqualTo(
                        "Cannot mix RemoteViews with DrawInstructions and classic RemoteViews in"
                            + " landscape and portrait views.");
    }

    @Test
    @EnableFlags(Flags.FLAG_ENFORCE_REMOTE_COMPOSE_LIMITS)
    public void remoteCompose_parcelAndRecreate_landscapePortrait_bothDrawInst_allowed()
                    throws Exception {
        RemoteViews normalRv1 = new RemoteViews(mPackage, R.layout.remote_views_test);
        RemoteViews normalRv2 = new RemoteViews(mPackage, R.layout.remote_views_test);
        RemoteViews rootRv = new RemoteViews(normalRv1, normalRv2);

        setHasDrawInstructions(normalRv1, true);
        setHasDrawInstructions(normalRv2, true);

        parcelAndRecreate(rootRv);
    }

    @Test
    @EnableFlags(Flags.FLAG_ENFORCE_REMOTE_COMPOSE_LIMITS)
    public void remoteCompose_estimateDrawInstructionsMemoryUsage_works() {
        byte[] dummyBytes1 = new byte[1024];
        byte[] dummyBytes2 = new byte[2048];
        RemoteViews.DrawInstructions drawInstructions =
                new RemoteViews.DrawInstructions.Builder(
                                java.util.List.of(dummyBytes1, dummyBytes2))
                        .build();
        RemoteViews composeRv = new RemoteViews(drawInstructions);

        assertEquals(3072, composeRv.estimateDrawInstructionsMemoryUsage());
    }

    @Test
    @EnableFlags(Flags.FLAG_ENFORCE_REMOTE_COMPOSE_LIMITS)
    public void remoteCompose_setRemoteAdapter_throwsException() {
        byte[] dummyBytes = new byte[10];
        RemoteViews.DrawInstructions drawInstructions =
                new RemoteViews.DrawInstructions.Builder(java.util.List.of(dummyBytes)).build();
        RemoteViews composeRv = new RemoteViews(drawInstructions);

        RemoteViews view1 = new RemoteViews(mPackage, R.layout.remote_views_test);
        RemoteViews.RemoteCollectionItems.Builder builder =
                new RemoteViews.RemoteCollectionItems.Builder();
        builder.addItem(1, view1);
        RemoteViews.RemoteCollectionItems items = builder.build();

        IllegalArgumentException ex =
                assertThrows(
                        IllegalArgumentException.class,
                        () -> {
                            composeRv.setRemoteAdapter(R.id.layout, items);
                        });
        assertThat(ex.getMessage())
                .isEqualTo("Cannot call setRemoteAdapter on a RemoteViews with DrawInstructions.");

        IllegalArgumentException ex2 =
                assertThrows(
                        IllegalArgumentException.class,
                        () -> {
                            composeRv.setRemoteAdapter(R.id.layout, new Intent());
                        });
        assertThat(ex2.getMessage())
                .isEqualTo("Cannot call setRemoteAdapter on a RemoteViews with DrawInstructions.");
    }

    private RemoteViews createViewsWithCachedAdapter(int intentId,
            RemoteViews.RemoteCollectionItems cachedItems) throws Exception {
        RemoteViews views = new RemoteViews(mPackage, R.layout.remote_views_test);
        RemoteViews.RemoteCollectionItems dummyItems =
                new RemoteViews.RemoteCollectionItems.Builder().build();
        views.setRemoteAdapter(R.id.layout, dummyItems);

        Field actionsField = RemoteViews.class.getDeclaredField("mActions");
        actionsField.setAccessible(true);
        List<?> actions = (List<?>) actionsField.get(views);
        Object action = actions.get(actions.size() - 1);

        Field intentIdField = action.getClass().getDeclaredField("mIntentId");
        intentIdField.setAccessible(true);
        intentIdField.setInt(action, intentId);

        Field cacheField = RemoteViews.class.getDeclaredField("mCollectionCache");
        cacheField.setAccessible(true);
        Object cache = cacheField.get(views);

        Method addMapping = cache.getClass().getDeclaredMethod(
                "addMapping", int.class, String.class, RemoteViews.RemoteCollectionItems.class);
        addMapping.setAccessible(true);
        addMapping.invoke(cache, intentId, "content://cached-uri", cachedItems);
        return new RemoteViews(views);
    }

    @Test
    public void setRemoteAdapter_visitUris_traverseCache() throws Throwable {
        Uri maliciousUri = Uri.parse("content://com.android.contacts/display_photo/1");
        RemoteViews maliciousView = new RemoteViews(mPackage, R.layout.remote_views_test);
        maliciousView.setImageViewUri(R.id.image, maliciousUri);
        RemoteViews.RemoteCollectionItems maliciousCacheItems =
                new RemoteViews.RemoteCollectionItems.Builder()
                        .addItem(0, maliciousView)
                        .build();

        RemoteViews views = createViewsWithCachedAdapter(42, maliciousCacheItems);

        List<Uri> visitedUris = new ArrayList<>();
        views.visitUris(visitedUris::add);

        assertTrue("Bypass occurred: visitedUris must contain all Uris including cached image URI. "
                        + "No Uri should be bypassed.",
                visitedUris.contains(maliciousUri));
    }

    @Test
    public void setRemoteAdapter_visitUris_withItems() {
        Uri targetUri = Uri.parse("content://com.android.contacts/display_photo/1");
        RemoteViews itemView = new RemoteViews(mPackage, R.layout.remote_views_test);
        itemView.setImageViewUri(R.id.image, targetUri);
        RemoteViews.RemoteCollectionItems items =
                new RemoteViews.RemoteCollectionItems.Builder()
                        .addItem(0, itemView)
                        .build();

        RemoteViews views = new RemoteViews(mPackage, R.layout.remote_views_test);
        views.setRemoteAdapter(R.id.layout, items);

        List<Uri> visitedUris = new ArrayList<>();
        views.visitUris(visitedUris::add);

        assertTrue(visitedUris.contains(targetUri));
    }

    @Test
    public void setRemoteAdapter_visitRemoteViews() throws Exception {
        RemoteViews itemView = new RemoteViews(mPackage, R.layout.remote_views_test);
        RemoteViews.RemoteCollectionItems cachedItems =
                new RemoteViews.RemoteCollectionItems.Builder()
                        .addItem(0, itemView)
                        .build();

        RemoteViews views = createViewsWithCachedAdapter(42, cachedItems);

        List<RemoteViews> visitedViews = new ArrayList<>();
        views.visitRemoteViews(visitedViews::add);

        assertTrue(visitedViews.contains(itemView));
    }

    @Test
    public void setRemoteAdapter_visitIcons() throws Exception {
        Icon targetIcon = Icon.createWithContentUri("content://media/icon1");
        RemoteViews itemView = new RemoteViews(mPackage, R.layout.remote_views_test);
        itemView.setImageViewIcon(R.id.image, targetIcon);
        RemoteViews.RemoteCollectionItems cachedItems =
                new RemoteViews.RemoteCollectionItems.Builder()
                        .addItem(0, itemView)
                        .build();

        RemoteViews views = createViewsWithCachedAdapter(42, cachedItems);

        List<Icon> visitedIcons = new ArrayList<>();
        views.visitIcons(visitedIcons::add);

        assertTrue(visitedIcons.contains(targetIcon));
    }

    @Test
    public void setRemoteAdapter_writeToProto() throws Exception {
        Uri imageUri = Uri.parse("content://com.android.contacts/display_photo/1");
        RemoteViews itemView = new RemoteViews(mPackage, R.layout.remote_views_test);
        itemView.setImageViewUri(R.id.image, imageUri);
        RemoteViews.RemoteCollectionItems cachedItems =
                new RemoteViews.RemoteCollectionItems.Builder()
                        .addItem(0, itemView)
                        .build();

        RemoteViews views = createViewsWithCachedAdapter(42, cachedItems);

        ProtoOutputStream out = new ProtoOutputStream();
        views.writePreviewToProto(mContext, out);

        ProtoInputStream in = new ProtoInputStream(out.getBytes());
        RemoteViews restored = RemoteViews.createPreviewFromProto(mContext, in);

        assertNotNull(restored);
    }

    @Test
    public void canRecycleView_differentSourceDir_returnsFalse() {
        // Construct the initial app info (Version N) using the real host APK path
        ApplicationInfo appInfo1 = new ApplicationInfo();
        appInfo1.packageName = mPackage;
        appInfo1.sourceDir = mContext.getApplicationInfo().sourceDir;

        // Create RemoteViews using public constructor and set mApplication directly to run
        // inflation
        RemoteViews rv1 = new RemoteViews(mPackage, R.layout.remote_views_test);
        rv1.mApplication = appInfo1;
        View view = rv1.apply(mContext, mContainer);

        // Same app version (same sourceDir): can recycle
        RemoteViews rvSame = new RemoteViews(mPackage, R.layout.remote_views_test);
        rvSame.mApplication = appInfo1;
        assertTrue(rvSame.canRecycleView(view));

        // Different app version (different sourceDir): cannot recycle
        ApplicationInfo appInfo2 = new ApplicationInfo();
        appInfo2.packageName = mPackage;
        appInfo2.sourceDir = mContext.getApplicationInfo().sourceDir + "_different";
        RemoteViews rvDiff = new RemoteViews(mPackage, R.layout.remote_views_test);
        rvDiff.mApplication = appInfo2;
        assertFalse(rvDiff.canRecycleView(view));
    }

    @Test
    public void canRecycleView_missingApplicationInfoTag_returnsFalse() {
        // Construct the initial app info
        ApplicationInfo appInfo = new ApplicationInfo();
        appInfo.packageName = mPackage;
        appInfo.sourceDir = "/path/to/apk_1.apk";

        // Create a plain view with only the widget_frame tag (simulating missing tag)
        View view = new View(mContext);
        view.setTagInternal(com.android.internal.R.id.widget_frame, R.layout.remote_views_test);

        RemoteViews rv = new RemoteViews(mPackage, R.layout.remote_views_test);
        rv.mApplication = appInfo;
        assertFalse(rv.canRecycleView(view));
    }
}
