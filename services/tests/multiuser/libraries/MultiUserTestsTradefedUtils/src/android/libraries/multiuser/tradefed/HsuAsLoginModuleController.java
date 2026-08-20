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
package android.libraries.multiuser.tradefed;

import com.android.tradefed.device.DeviceNotAvailableException;
import com.android.tradefed.device.ITestDevice;
import com.android.tradefed.log.LogUtil.CLog;
import com.android.tradefed.util.CommandResult;
import com.android.tradefed.util.CommandStatus;

/**
 * Controller that only executes tests when the device is {@code HSUM} (Headless System User Mode)
 * and the system user is used to "host" the login screen.
 */
public final class HsuAsLoginModuleController extends BaseHsumModuleController {

    @Override
    protected RunStrategy shouldRun(ITestDevice device) throws DeviceNotAvailableException {
        String cmd = "cmd user is-headless-system-user-login-screen";
        CommandResult result = device.executeShellV2Command(cmd);
        CLog.d("shouldRun(serial=%s): running Shell command '%s'", device.getSerialNumber(), cmd);
        if (result.getStatus() != CommandStatus.SUCCESS) {
            CLog.w("Skipping module as Shell command '%s' failed (exit code=%d, stdout=%s, "
                    + "stderr='%s') - most likely its guarding flag is disabled", cmd,
                    result.getExitCode(), result.getStdout(), result.getStderr());
            return RunStrategy.SKIP_MODULE_TESTCASES;
        }
        CLog.d("Shell command returned: %s", result);

        String stdout = result.getStdout().trim();
        if (!stdout.equals("true")) {
            CLog.i("Skipping module as device %s is not Interactive Headless System User Mode",
                    device.getSerialNumber());
            return RunStrategy.SKIP_MODULE_TESTCASES;
        }

        return RunStrategy.RUN;
    }
}
