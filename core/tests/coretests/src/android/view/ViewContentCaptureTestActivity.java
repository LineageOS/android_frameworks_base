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

package android.view;

import android.app.Activity;
import android.content.ContentCaptureOptions;
import android.content.Context;
import android.os.Bundle;

public class ViewContentCaptureTestActivity extends Activity {
    public ContentCaptureOptions contentCaptureOptions;
    public static ContentCaptureOptions sContentCaptureOptions;
    public static Object sCustomContentCaptureManager;
    public static boolean sThrowOnContentCaptureManagerLookup = false;

    @Override
    public Object getSystemService(String name) {
        if (Context.CONTENT_CAPTURE_MANAGER_SERVICE.equals(name)) {
            if (sThrowOnContentCaptureManagerLookup) {
                throw new RuntimeException(
                        "getSystemService should not be called when options are null");
            }
            if (sCustomContentCaptureManager != null) {
                return sCustomContentCaptureManager;
            }
        }
        return super.getSystemService(name);
    }

    @Override
    public ContentCaptureOptions getContentCaptureOptions() {
        if (contentCaptureOptions != null) {
            return contentCaptureOptions;
        }
        if (sContentCaptureOptions != null) {
            return sContentCaptureOptions;
        }
        return super.getContentCaptureOptions();
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
    }
}
