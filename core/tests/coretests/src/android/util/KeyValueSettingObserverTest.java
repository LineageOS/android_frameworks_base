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

package android.util;

import static org.junit.Assert.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import android.content.ContentResolver;
import android.database.ContentObserver;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;

import androidx.test.filters.SmallTest;
import androidx.test.runner.AndroidJUnit4;

import org.junit.Test;
import org.junit.runner.RunWith;

@SmallTest
@RunWith(AndroidJUnit4.class)
public class KeyValueSettingObserverTest {

    private static class TestObserver extends KeyValueSettingObserver {
        private String mSettingValue;
        int mUpdateCount = 0;
        int mParsedInt = -1;

        TestObserver(Handler handler, ContentResolver resolver, Uri uri, String initialValue) {
            super(handler, resolver, uri);
            mSettingValue = initialValue;
        }

        @Override
        public String getSettingValue(ContentResolver resolver) {
            return mSettingValue;
        }

        @Override
        public void update(KeyValueListParser parser) {
            mUpdateCount++;
            mParsedInt = parser.getInt("key_int", -1);
        }
    }

    @Test
    public void testObserverStartAndStop() {
        ContentResolver resolver = mock(ContentResolver.class);
        Handler handler = new Handler(Looper.getMainLooper());
        Uri uri = Uri.parse("content://settings/global/test_setting");

        TestObserver observer = new TestObserver(handler, resolver, uri, "key_int=42");
        observer.start();

        assertEquals(1, observer.mUpdateCount);
        assertEquals(42, observer.mParsedInt);
        verify(resolver).registerContentObserver(
                any(Uri.class), anyBoolean(), any(ContentObserver.class));

        observer.stop();
        verify(resolver).unregisterContentObserver(any(ContentObserver.class));
    }
}
