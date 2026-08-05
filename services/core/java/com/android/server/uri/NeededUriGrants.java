/*
 * Copyright (C) 2018 The Android Open Source Project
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

package com.android.server.uri;

import android.util.ArraySet;
import android.util.Slog;
import android.util.proto.ProtoOutputStream;

import com.android.server.am.NeededUriGrantsProto;

import java.util.Collections;
import java.util.Objects;

/** List of {@link GrantUri} a process needs. */
public class NeededUriGrants {
    final String targetPkg;
    final int targetUid;
    final int flags;
    final ArraySet<GrantUri> uris;

    public NeededUriGrants(String targetPkg, int targetUid, int flags) {
        this.targetPkg = targetPkg;
        this.targetUid = targetUid;
        this.flags = flags;
        this.uris = new ArraySet<>();
    }

    /**
     * Retain only the URIs that are also contained in the other grants.
     * Returns true if this NeededUriGrants changed as a result of the call.
     */
    public boolean retainAll(NeededUriGrants other) {
        if (other == null) {
            return uris.retainAll(Collections.emptySet());
        }
        return uris.retainAll(other.uris);
    }

    /** Return true if this grant contains no URIs. */
    public boolean isEmpty() {
        return uris.isEmpty();
    }

    /**
     * Log a WTF when URI grants are stripped.
     * TODO(b/527036444): Remove this logging once we are confident in the enforcement.
     */
    public static void logStrippedUriGrants(String targetPkg, int targetUid,
            int creatorUid, String creatorPkg, int senderUid, String senderPkg) {
        if (android.os.Build.IS_DEBUGGABLE) {
            Slog.wtf("NeededUriGrants", "Stripped URI grants for target "
                    + targetPkg + "/" + targetUid
                    + " because they were not authorized by the creator. "
                    + "Creator: " + creatorPkg + "/" + creatorUid
                    + ", Sender: " + senderPkg + "/" + senderUid);
        }
    }

    public void dumpDebug(ProtoOutputStream proto, long fieldId) {
        long token = proto.start(fieldId);
        proto.write(NeededUriGrantsProto.TARGET_PACKAGE, targetPkg);
        proto.write(NeededUriGrantsProto.TARGET_UID, targetUid);
        proto.write(NeededUriGrantsProto.FLAGS, flags);

        final int N = uris.size();
        for (int i = 0; i < N; i++) {
            uris.valueAt(i).dumpDebug(proto, NeededUriGrantsProto.GRANTS);
        }
        proto.end(token);
    }

    public String toStringWithoutUri() {
        return "NeededUriGrants{" +
                "targetPkg='" + targetPkg + '\'' +
                ", targetUid=" + targetUid +
                ", flags=" + flags +
                '}';
    }
}
