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

package android.graphics.pdf;

import android.annotation.Hide;
import android.graphics.Rect;

/**
 * A simple class that represents a rectangle in a Cartesian coordinate system
 * where the vertical axis has opposite direction to standard Android graphics Rect.
 * It increases when moving up, so top > bottom.
 */
@Hide
public final class RectCart {
    public int left;
    public int top;
    public int right;
    public int bottom;

    public RectCart() {
        this(0, 0, 0, 0);
    }

    public RectCart(int left, int top, int right, int bottom) {
        this.left = left;
        this.top = top;
        this.right = right;
        this.bottom = bottom;
    }

    public RectCart(RectCart r) {
        this(r.left, r.top, r.right, r.bottom);
    }

    /**
     * Convert Android Rect to RectCart. Android coordinate system has origin at top-left corner,
     * while PDF coordinate system has origin at bottom-left corner, so you need to know the height
     * of the canvas to convert from one to the other.
     */
    public RectCart(Rect rect, int canvasHeight) {
        this(rect.left, canvasHeight - rect.top, rect.right, canvasHeight - rect.bottom);
    }

    /**
     * Convert to Android Rect. Android coordinate system has origin at top-left corner, while
     * PDF coordinate system has origin at bottom-left corner, so you need to know the height
     * of the canvas to convert from one to the other.
     */
    public Rect convertToRect(int canvasHeight) {
        return new Rect(left, canvasHeight - top, right, canvasHeight - bottom);
    }

    /**
     * Return right - left.
     */
    public int width() {
        return right - left;
    }

    /**
     * Return top - bottom.
     */
    public int height() {
        return top - bottom;
    }

    @Override
    public String toString() {
        return "RectCart(" + left + ", " + top + ", " + right + ", " + bottom + ")";
    }
}
