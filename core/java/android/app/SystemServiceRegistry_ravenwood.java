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
package android.app;

import android.annotation.NonNull;
import android.app.SystemServiceRegistry.CachedServiceFetcher;
import android.app.SystemServiceRegistry.ServiceFetcher;
import android.app.SystemServiceRegistry.StaticServiceFetcher;
import android.content.ClipboardManager;
import android.content.Context;
import android.hardware.display.DisplayManager;
import android.hardware.input.InputManager;
import android.os.IBinder;
import android.os.IUserManager;
import android.os.PermissionEnforcer;
import android.os.ServiceManager;
import android.os.ServiceManager.ServiceNotFoundException;
import android.os.UserManager;
import android.platform.test.ravenwood.RavenwoodPermissionEnforcer;
import android.platform.test.ravenwood.RavenwoodUnsupportedApiException;
import android.ravenwood.example.BlueManager;
import android.ravenwood.example.RedManager;
import android.telephony.euicc.EuiccManager;
import android.view.LayoutInflater;
import android.view.WindowManager;
import android.view.WindowManagerImpl;
import android.view.autofill.AutofillManager;
import android.view.autofill.IAutoFillManager;
import android.view.contentcapture.ContentCaptureManager;
import android.view.inputmethod.InputMethodManager;
import android.view.textclassifier.TextClassificationManager;
import android.view.textservice.TextServicesManager;

import com.android.internal.policy.PhoneLayoutInflater;
import com.android.ravenwood.common.RavenwoodInternalUtils;

import org.objenesis.Objenesis;
import org.objenesis.ObjenesisStd;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

public class SystemServiceRegistry_ravenwood {

    private static final Objenesis sObjenesis = new ObjenesisStd();

    /**
     * This list was dumped from a real device.
     */
    private static final Path RAVENWOOD_SYSTEM_SERVICES =
            Path.of(RavenwoodInternalUtils.getRavenwoodRuntimePath(),
                    "/ravenwood-data/ravenwood-system-services.txt");

    private SystemServiceRegistry_ravenwood() {
    }

    /**
     * RavenwoodEquivalent of {@link SystemServiceRegistry#onUnknownSystemServiceError}.
     */
    static void onUnknownSystemServiceError(String name) {
        throw new RavenwoodUnsupportedApiException(String.format("The system service '%s'", name))
                .setReason(String.format("Context#getSystemService(%s)", name));
    }

    /**
     * RavenwoodEquivalent of {@link SystemServiceRegistry#registerServices}.
     *
     * TODO: Extract the common part between this and the other method to reuse the
     * same code on Ravenwood. (For now, we don't want to touch the production code
     * for Ravenwood.)
     */
    static void registerServices() {
        initStubServices();

        // This is the same as the real one.
        registerService(ClipboardManager.class,
                new CachedServiceFetcher<>() {
                    @Override
                    public ClipboardManager createService(ContextImpl ctx)
                            throws ServiceNotFoundException {
                        return new ClipboardManager(ctx.getOuterContext(),
                                ctx.mMainThread.getHandler());
                    }
                });

        // For now, we use a custom version of PermissionEnforcer on Ravenwood,
        // which skips all permission checks.
        registerService(PermissionEnforcer.class,
                new StaticServiceFetcher<>() {
                    @Override
                    public PermissionEnforcer createService() {
                        return new RavenwoodPermissionEnforcer();
                    }
                });

        registerExperimentalServices();
        registerNullServices();
        registerRavenwoodSpecificServices();
    }

    private static void initStubServices() {
        try (var lines = Files.lines(RAVENWOOD_SYSTEM_SERVICES)) {
            lines
                    .filter(line -> !line.startsWith("#"))
                    .map(line -> line.split(","))
                    .filter(s -> s.length >= 3)
                    .forEach(s -> registerStubService(s[0], s[1], s[2]));
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
    }

    private static void registerStubService(String serviceName, String className,
            String implClassName) {
        try {
            var serviceClass = (Class<Object>) Class.forName(className);
            // Often times, the registered class is an abstract class, and the real instance
            // is a separate class providing implementation. We can only instantiate the real one.
            final ServiceFetcher<Object> fetcher;
            if ("null".equals(implClassName)) {
                fetcher = ctx -> null;
            } else {
                var implClass = Class.forName(implClassName);
                fetcher = new StaticServiceFetcher<>() {
                    @Override
                    public Object createService() {
                        return sObjenesis.newInstance(implClass);
                    }
                };
            }
            SystemServiceRegistry.registerServiceForRavenwood(serviceName, serviceClass, fetcher);
        } catch (ClassNotFoundException e) {
            // If the service class cannot be found at runtime, ignore it
        }
    }

    /**
     * Ravenwood replacement of {@link SystemServiceRegistry#registerService}.
     */
    private static <T> void registerService(@NonNull String serviceName,
            @NonNull Class<T> serviceClass, @NonNull ServiceFetcher<T> serviceFetcher) {
        if (serviceName == null) {
            serviceName = SystemServiceRegistry.getSystemServiceName(serviceClass);
        }
        SystemServiceRegistry.registerServiceForRavenwood(serviceName,
                serviceClass, serviceFetcher);
    }

    private static <T> void registerService(@NonNull Class<T> serviceClass,
            @NonNull ServiceFetcher<T> serviceFetcher) {
        registerService(null, serviceClass, serviceFetcher);
    }

    private static void registerRavenwoodSpecificServices() {
        // Additional services we provide for testing purposes
        registerService(BlueManager.SERVICE_NAME, BlueManager.class,
                new CachedServiceFetcher<>() {
                    @Override
                    public BlueManager createService(ContextImpl ctx) {
                        return new BlueManager();
                    }
                });
        registerService(RedManager.SERVICE_NAME, RedManager.class,
                new CachedServiceFetcher<>() {
                    @Override
                    public RedManager createService(ContextImpl ctx) {
                        return new RedManager();
                    }
                });
    }

    /**
     * Register "experimental" system services, which are _not_ supported. They're used only for
     * Ravenwood internal development.
     */
    private static void registerExperimentalServices() {
        registerService(InputManager.class,
                new CachedServiceFetcher<>() {
                    @Override
                    public InputManager createService(ContextImpl ctx) {
                        return new InputManager(ctx.getOuterContext());
                    }
                });

        registerService(InputMethodManager.class,
                new CachedServiceFetcher<>() {
                    @Override
                    public InputMethodManager createService(ContextImpl ctx) {
                        return InputMethodManager.forContext(ctx.getOuterContext());
                    }
                });

        registerService(WindowManager.class,
                new CachedServiceFetcher<>() {
                    @Override
                    public WindowManager createService(ContextImpl ctx) {
                        return new WindowManagerImpl(ctx);
                    }
                });

        registerService(LayoutInflater.class,
                new CachedServiceFetcher<>() {
                    @Override
                    public LayoutInflater createService(ContextImpl ctx) {
                        return new PhoneLayoutInflater(ctx.getOuterContext());
                    }
                });

        registerService(UserManager.class,
                new CachedServiceFetcher<>() {
                    @Override
                    public UserManager createService(ContextImpl ctx)
                            throws ServiceNotFoundException {
                        IBinder b = ServiceManager.getServiceOrThrow(Context.USER_SERVICE);
                        IUserManager service = IUserManager.Stub.asInterface(b);
                        return new UserManager(ctx, service);
                    }
                });

        registerService(AutofillManager.class,
                new CachedServiceFetcher<>() {
                    @Override
                    public AutofillManager createService(ContextImpl ctx) {
                        // Get the services without throwing as this is an optional feature
                        IBinder b = ServiceManager.getService(Context.AUTOFILL_SERVICE);
                        IAutoFillManager service = IAutoFillManager.Stub.asInterface(b);
                        return new AutofillManager(ctx.getOuterContext(), service);
                    }
                });

        registerService(DisplayManager.class,
                new CachedServiceFetcher<>() {
                    @Override
                    public DisplayManager createService(ContextImpl ctx) {
                        return new DisplayManager(ctx.getOuterContext());
                    }
                });
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    private static void registerNullServices() {
        var nullFetcher = new StaticServiceFetcher() {
            @Override
            public Object createService() {
                return null;
            }
        };
        registerService(ContentCaptureManager.class, nullFetcher);
        registerService(EuiccManager.class, nullFetcher);
        registerService(UiModeManager.class, nullFetcher);
        registerService(TextClassificationManager.class, nullFetcher);
        registerService(TextServicesManager.class, nullFetcher);
        registerService(WallpaperManager.class,
                new StaticServiceFetcher<>() {
                    @Override
                    public WallpaperManager createService() {
                        return DisabledWallpaperManager.getInstance();
                    }
                });
    }
}
