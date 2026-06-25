/*
 * Copyright (C) 2025 The Android Open Source Project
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

import static android.annotation.SystemApi.Client.PRIVILEGED_APPS;

import android.Manifest;
import android.annotation.FlaggedApi;
import android.annotation.Hide;
import android.annotation.SdkConstant;
import android.annotation.SystemApi;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.hardware.display.DisplayManager;
import android.os.Handler;
import android.os.HandlerExecutor;
import android.os.IBinder;
import android.os.Looper;
import android.os.OutcomeReceiver;
import android.service.personalcontext.Flags;
import android.service.personalcontext.RenderToken;
import android.service.personalcontext.hint.ContextHint;
import android.service.personalcontext.insight.ContextInsight;
import android.service.personalcontext.insight.PublishedContextInsight;
import android.util.Log;
import android.view.Display;
import android.view.SurfaceControlViewHost;
import android.view.View;
import android.view.WindowManager;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.android.internal.annotations.VisibleForTesting;

import java.util.concurrent.Executor;

/**
 * An InsightSurfaceVisualizerService is a personal context system component that is responsible
 * for generating embeddable {@link View}s from {@link ContextInsight}s produced by the
 * personal context engine. Implementations should subclass this class and override the
 * {@link #onCreateEmbeddedView} method to return a {@link View} to be installed in a connected
 * client surface. Subclasses will be notified that a client has connected or disconnected via the
 * {@link #onClientConnected} and {@link #onClientDisconnected} methods. The
 * {@link #onClientConnected} callback will be called after {@link #onCreateEmbeddedView} returns a
 * non-null {@link View}. A connected client will remain connected until it explicitly disconnects,
 * at which point the {@link #onClientDisconnected} callback will be called.
 *
 * <p>Visualizer subclasses are expected to create a {@link View} that will be embedded in a
 * connected client surface based on the {@link ContextInsight} they receive in
 * {@link #onCreateEmbeddedView}. Client apps publish {@link ContextHint}s to the personal context
 * engine, which can then produce insights that will arrive at a visualizer to be turned into
 * a {@link View}. For example, a messaging application might publish hints about the current
 * conversation that turn into an insight to display a time to meet or a phone number to call. A
 * visualizer can then use that insight to create a suitable {@link View} that would be embedded in
 * the client application.
 *
 * <p>Client properties (such as configuration and dimensions) are passed to visualizers in
 * an {@link InsightSurfaceClientInfo} object, which visualizers receive in
 * {@link #onClientConnected}. Updates to client properties will be reported to visualizer
 * subclasses by calls to {@link #onClientUpdated}, which will receive both old and updated
 * {@link InsightSurfaceClientInfo} objects. See {@link InsightSurfaceClientInfo} for more
 * information about the properties that a client can report to a visualizer.
 *
 * <p>You must declare the service in the AndroidManifest of the app hosting the service with the
 * {@link Manifest.permission#BIND_INSIGHT_SURFACE_VISUALIZER_SERVICE} permission, and include an
 * intent filter with the necessary action indicating that it is an {@link
 * InsightSurfaceVisualizerService} ({@link #SERVICE_INTERFACE}). The application must have the
 * {@link Manifest.permission#PERSONAL_CONTEXT_RECEIVE_INSIGHTS} permission.
 *
 * <p>For example:
 * <pre>
 *     &lt;uses-permission
 *         android:name="android.permission.PERSONAL_CONTEXT_RECEIVE_INSIGHTS"/&gt;
 *
 *     &lt;service android:name=".ExampleInsightSurfaceVisualizerService"
 *         android:exported="true"
 *         android:permission="android.permission.BIND_INSIGHT_SURFACE_VISUALIZER_SERVICE"&gt;
 *         &lt;intent-filter&gt;
 *             &lt;action
 *           android:name="android.service.personalcontext.embedded.InsightSurfaceVisualizerService"
 *             /&gt;
 *         &lt;/intent-filter&gt;
 *     &lt;/service&gt;
 * </pre>
 */
@SystemApi(client = PRIVILEGED_APPS)
@FlaggedApi(Flags.FLAG_ENABLE_PERSONAL_CONTEXT_SERVICE)
public abstract class InsightSurfaceVisualizerService extends Service {
    private static final String TAG = "InsightSurfaceVisualizr";

    /** The {@link Intent} that must be declared as handled by the service. */
    @SdkConstant(SdkConstant.SdkConstantType.SERVICE_ACTION)
    public static final String SERVICE_INTERFACE =
            "android.service.personalcontext.embedded.InsightSurfaceVisualizerService";

    private final Injector mInjector;

    private Executor mBinderExecutor;
    private InsightSurfaceVisualizerBinder mBinder;

    private final InsightSurfaceVisualizerHost mHost = new InsightSurfaceVisualizerHost() {
        @Override
        public View onCreateEmbeddedView(
                @NonNull Context context,
                @NonNull PublishedContextInsight publishedContextInsight,
                @Nullable RenderToken renderToken,
                @NonNull InsightSurfaceClientInfo info) {
            return InsightSurfaceVisualizerService.this.onCreateEmbeddedView(
                    context, publishedContextInsight, renderToken, info);
        }

        @Override
        public void onClientConnected(@NonNull InsightSurfaceClientInfo client) {
            InsightSurfaceVisualizerService.this.onClientConnected(client);
        }

        @Override
        public void onClientDisconnected(@NonNull InsightSurfaceClientInfo client) {
            InsightSurfaceVisualizerService.this.onClientDisconnected(client);
        }

        @Override
        public boolean onClientUpdated(
                @NonNull InsightSurfaceClientInfo oldClientInfo,
                @NonNull InsightSurfaceClientInfo newClientInfo) {
            return InsightSurfaceVisualizerService.this.onClientUpdated(
                    oldClientInfo, newClientInfo);
        }
    };



    /**
     * A helper object to inject dependencies into {@link InsightSurfaceVisualizerService}.
     */
    @Hide
    @VisibleForTesting
    public interface Injector {
        /**
         * Return the display context that will be used when instantiating the {@link View}
         * hierarchy to be returned from the visualizer.
         * @return the display {@link Context}
         */
        Context getDisplayContext();

        /**
         * Get the default display that will be used when instantiating the {@link View} hierarchy
         * to be returned from the visualizer.
         * @return the default {@link Display}
         */
        Display getDisplay();

        /**
         * Get the factory for instantiating the {@link SurfaceControlViewHost}.
         *
         * @return the {@link InsightSurfaceVisualizerBinder.SurfaceControlViewHostFactory}
         */
        default InsightSurfaceVisualizerBinder.SurfaceControlViewHostFactory
                getSurfaceControlViewHostFactory() {
            return SurfaceControlViewHost::new;
        }
    }

    private static final class DefaultInjector implements Injector {
        private final Context mContext;

        DefaultInjector(Context context) {
            mContext = context;
        }

        @Override
        public Context getDisplayContext() {
            return mContext.getApplicationContext().createDisplayContext(getDisplay())
                    .createWindowContext(WindowManager.LayoutParams.TYPE_APPLICATION, null);
        }

        @Override
        public Display getDisplay() {
            // TODO(b/462739275): Needs to support displays other than DEFAULT_DISPLAY
            return mContext
                    .getApplicationContext()
                    .getSystemService((DisplayManager.class))
                    .getDisplay(Display.DEFAULT_DISPLAY);
        }
    }

    /**
     * Create an {@link InsightSurfaceVisualizerService}.
     */
    public InsightSurfaceVisualizerService() {
        mInjector = new DefaultInjector(this);
    }

    /**
     * Create an {@link InsightSurfaceVisualizerService} for test purposes.
     *
     * @param injector an {@link Injector} to be provided by tests
     */
    @Hide
    @VisibleForTesting
    public InsightSurfaceVisualizerService(Injector injector) {
        mInjector = injector;
    }

    /**
     * Sets the executor to be used when methods are invoked on this service. By default, an
     * Executor running on the main looper is used. This method should be called within
     * {@link #onCreate()}.
     *
     * @param executor The {@link Executor} to run calls on.
     */
    public final void setExecutor(@androidx.annotation.NonNull Executor executor) {
        mBinderExecutor = executor;
    }

    @Nullable
    @Override
    public final IBinder onBind(@Nullable Intent intent) {

        if (intent != null && SERVICE_INTERFACE.equals(intent.getAction())) {
            if (mBinder == null) {
                mBinder =
                        new InsightSurfaceVisualizerBinder(
                                mHost,
                                mInjector.getDisplayContext(),
                                mInjector.getDisplay(),
                                mBinderExecutor != null
                                    ? mBinderExecutor
                                    : new HandlerExecutor(new Handler(Looper.getMainLooper())),
                                mInjector.getSurfaceControlViewHostFactory());
            }
            return mBinder;
        }
        Log.w(
                TAG,
                "Tried to bind to wrong intent (should be " + SERVICE_INTERFACE + "): " + intent);
        return null;
    }

    /**
     * An insight surface client has connected to the visualizer.
     *
     * @param client the {@link InsightSurfaceClientInfo} of the connecting client
     */
    public abstract void onClientConnected(@NonNull InsightSurfaceClientInfo client);

    /**
     * An insight surface client has disconnected from the visualizer.
     *
     * @param client the {@link InsightSurfaceClientInfo} of the disconnecting client.
     */
    public abstract void onClientDisconnected(@NonNull InsightSurfaceClientInfo client);

    /**
     * Create and return a {@link View} for the given {@link InsightSurfaceClientInfo} based on the
     * list of {@link PublishedContextInsight}s.
     *
     * @param context a {@link Context} suitable for creating {@link View}s in the current display
     * @param publishedContextInsight insight the {@link PublishedContextInsight} that subclasses
     *                                can use to create the embedded {@link View}
     * @param renderToken the {@link RenderToken} associated with the insight
     * @param info        the {@link InsightSurfaceClientInfo} containing information about the
     *                    client
     * @return the {@link View} that will be passed to the client
     */
    @Nullable
    public abstract View onCreateEmbeddedView(
            @NonNull Context context,
            @NonNull PublishedContextInsight publishedContextInsight,
            @Nullable RenderToken renderToken,
            @NonNull InsightSurfaceClientInfo info);

    /**
     * An insight surface client has been updated. Subclasses that wish to handled updates should
     * override this method and return whether the update was accepted. The return value will be
     * sent back to the client via an {@link OutcomeReceiver} callback (see
     * {@link InsightSurfaceSession#update} for more details).
     *
     * @param oldClientInfo the old {@link InsightSurfaceClientInfo} for the client
     * @param newClientInfo the new {@link InsightSurfaceClientInfo} for the client
     * @return true if the update was accepted by the visualizer; the client will be informed of
     * update acceptance through its {@link InsightSurfaceSession}
     */
    public boolean onClientUpdated(
            @NonNull InsightSurfaceClientInfo oldClientInfo,
            @NonNull InsightSurfaceClientInfo newClientInfo) {
        return false;
    }

}
