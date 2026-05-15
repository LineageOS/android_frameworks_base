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

package androidx.test.internal.platform.app;

import android.app.Activity;
import android.app.Instrumentation.ActivityResult;
import android.content.ComponentName;
import android.content.Intent;
import android.os.Bundle;
import android.platform.test.ravenwood.RavenwoodUnsupportedApiException;

import androidx.annotation.Nullable;
import androidx.test.platform.app.InstrumentationRegistry;

/**
 * Ravenwood-specific implementation of {@link ActivityInvoker}.
 */
public class RavenwoodActivityInvoker implements ActivityInvoker {

    @Override
    public Intent getIntentForActivity(Class<? extends Activity> activityClass) {
        return Intent.makeMainActivity(
                new ComponentName(InstrumentationRegistry.getInstrumentation().getTargetContext(),
                        activityClass));
    }

    @Override
    public void startActivity(Intent intent, @Nullable Bundle activityOptions) {
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        InstrumentationRegistry.getInstrumentation().getContext().startActivity(intent);
    }

    @Override
    public void startActivity(Intent intent) {
        startActivity(intent, null);
    }

    @Override
    public void startActivityForResult(Intent intent, @Nullable Bundle activityOptions) {
        notImplemented();
    }

    @Override
    public void startActivityForResult(Intent intent) {
        notImplemented();
    }

    @Override
    public ActivityResult getActivityResult() {
        throw notImplemented();
    }

    @Override
    public void resumeActivity(Activity activity) {
        notImplemented();
    }

    @Override
    public void pauseActivity(Activity activity) {
        notImplemented();
    }

    @Override
    public void stopActivity(Activity activity) {
        notImplemented();
    }

    @Override
    public void recreateActivity(Activity activity) {
        notImplemented();
    }

    @Override
    public void finishActivity(Activity activity) {
        android.app.RavenwoodActivityDriver.getInstance().finishActivity(
                activity.getActivityToken());
    }

    private RuntimeException notImplemented() {
        throw new RavenwoodUnsupportedApiException("RavenwoodActivityInvoker: Not implemented yet");
    }
}
