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

import android.os.Handler;
import android.os.Message;
import android.os.SystemClock;

import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * Redirection target class from {@link Choreographer}.
 */
public class Choreographer_ravenwood {
    private static final ScheduledExecutorService sScheduler =
            Executors.newSingleThreadScheduledExecutor(r -> {
                Thread t = new Thread(r, "Choreographer-scheduler");
                t.setDaemon(true);
                return t;
            });

    private Choreographer_ravenwood() {
    }

    /**
     * Redirect target method.
     */
    static void postFrameMessage(Handler handler, long nextFrameTime) {
        long now = SystemClock.uptimeMillis();
        long delayMillis = Math.max(0, nextFrameTime - now);

        if (delayMillis == 0) {
            sendFrameMessage(handler);
        } else {
            sScheduler.schedule(() -> sendFrameMessage(handler), delayMillis,
                    TimeUnit.MILLISECONDS);
        }
    }

    private static void sendFrameMessage(Handler handler) {
        Message msg = handler.obtainMessage(Choreographer.MSG_DO_FRAME);
        msg.setAsynchronous(true);
        handler.sendMessage(msg);
    }
}
