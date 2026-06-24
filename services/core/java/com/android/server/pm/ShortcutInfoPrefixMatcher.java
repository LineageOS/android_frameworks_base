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

package com.android.server.pm;

import android.annotation.NonNull;
import android.annotation.Nullable;

import android.icu.text.BreakIterator;
import android.icu.text.Collator;
import java.util.Locale;

/**
 * Helper class to match if a shortcut's label starts with a given prefix,
 * using locale-aware word boundary rules and case/accent insensitivity.
 */
class ShortcutInfoPrefixMatcher {
    private final String mPrefix;
    private final Collator mCollator;
    private final BreakIterator mWordIterator;
    private final BreakIterator mCharIterator;
    private final int mPrefixCharCount;

    ShortcutInfoPrefixMatcher(@NonNull String prefix, @NonNull Locale locale) {
        mPrefix = prefix;
        mCollator = Collator.getInstance(locale);
        mCollator.setStrength(Collator.PRIMARY);
        mCollator.setDecomposition(Collator.CANONICAL_DECOMPOSITION);

        mWordIterator = BreakIterator.getWordInstance(locale);
        mCharIterator = BreakIterator.getCharacterInstance(locale);

        BreakIterator prefixCharIter = BreakIterator.getCharacterInstance(locale);
        prefixCharIter.setText(prefix);
        int count = 0;
        while (prefixCharIter.next() != BreakIterator.DONE) {
            count++;
        }
        mPrefixCharCount = count;
    }

    boolean matches(@Nullable CharSequence label) {
        if (label == null) {
            return false;
        }
        String target = label.toString();
        mWordIterator.setText(target);

        int start = mWordIterator.first();
        while (start != BreakIterator.DONE) {
            int end = mWordIterator.next();
            if (end == BreakIterator.DONE) {
                break;
            }

            if (mWordIterator.getRuleStatus() != BreakIterator.WORD_NONE) {
                mCharIterator.setText(target);
                mCharIterator.isBoundary(start);

                int targetEnd = start;
                for (int i = 0; i < mPrefixCharCount && targetEnd != BreakIterator.DONE; i++) {
                    targetEnd = mCharIterator.next();
                }

                if (targetEnd != BreakIterator.DONE) {
                    String candidate = target.substring(start, targetEnd);
                    int comp = mCollator.compare(mPrefix, candidate);
                    if (comp == 0) {
                        return true;
                    } else if (comp == -1) {
                        if (mCollator.compare(mPrefix + "\uFFFF", candidate) >= 0) {
                            return true;
                        }
                    }
                }
            }
            start = end;
        }
        return false;
    }
}
