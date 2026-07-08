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

#pragma once

#include <SkImage.h>
#include <SkPicture.h>
#include <SkRect.h>
#include <SkRefCnt.h>
#include <utils/Macros.h>

class SkPaint;

namespace android {

/**
 * Represents a single decoded frame in an animation.
 * It encapsulates either an SkPicture (for standard local rendering)
 * or an SkImage (for sandboxed rendering where drawing is deferred),
 * along with the duration in milliseconds this frame should be displayed.
 */
struct Snapshot {
    sk_sp<SkPicture> mPic;
    int mDurationMS;

    Snapshot() = default;
    Snapshot(Snapshot&&) = default;
    Snapshot& operator=(Snapshot&&) = default;

    PREVENT_COPY_AND_ASSIGN(Snapshot);
};

/**
 * Abstract interface class for providing animation frames to a canvas.
 * Implementation classes (such as LocalFrameProvider and RemoteFrameProvider)
 * manage the lifetime and decoding states of animated image sources (e.g., animated WebP or GIF).
 */
class FrameProvider {
public:
    virtual ~FrameProvider() = default;

    /**
     * Decodes and retrieves the next frame of the animation.
     *
     * @return A Snapshot struct containing the decoded picture/image and frame duration.
     */
    virtual Snapshot decodeNextFrame() = 0;

    /**
     * Draws a previously decoded snapshot onto the provided canvas.
     *
     * @param canvas The canvas to render the snapshot onto.
     * @param snapshot The frame snapshot containing the picture or image to draw.
     * @param paint Optional paint styling to apply during rendering (may be null).
     */
    virtual void drawSnapshot(SkCanvas* canvas, const Snapshot& snapshot, const SkPaint* paint) = 0;

    /**
     * Draws the current frame directly onto the canvas.
     *
     * @param canvas The canvas to render the current frame onto.
     */
    virtual void drawCurrentFrame(SkCanvas* canvas) = 0;

    /**
     * Advances the animation state to the next frame.
     *
     * @return The duration in milliseconds that the newly advanced frame should be displayed.
     */
    virtual int advanceFrame() = 0;

    /**
     * Resets the animation back to the first frame.
     *
     * @return A Snapshot of the first frame.
     */
    virtual Snapshot reset() = 0;

    /**
     * Gets the repeating loop count of the animation.
     *
     * @return The repetition count (e.g. INFINITE or a specific count).
     */
    virtual int getRepetitionCount() const = 0;

    /**
     * Sets the repeating loop count of the animation.
     *
     * @param count The loop repetition count to set.
     */
    virtual void setRepetitionCount(int count) = 0;

    /**
     * Gets the display duration of the current active frame.
     *
     * @return The duration of the current frame in milliseconds.
     */
    virtual int currentFrameDuration() = 0;

    /**
     * Checks if linear filtering is enabled for bitmap rendering.
     */
    virtual bool getFilterBitmap() const = 0;

    /**
     * Enables or disables linear filtering for bitmap rendering.
     *
     * @param filterBitmap True to enable filtering, false to disable.
     * @return The previous filtering state.
     */
    virtual bool setFilterBitmap(bool filterBitmap) = 0;

    /**
     * Gets the bounding rectangle (width and height) of the animation source.
     */
    virtual SkRect getBounds() const = 0;
};

}  // namespace android
