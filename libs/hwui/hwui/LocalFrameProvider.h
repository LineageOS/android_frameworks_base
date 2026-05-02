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

#include "FrameProvider.h"
#include <SkAnimatedImage.h>
#include <mutex>

namespace android {

class LocalFrameProvider : public FrameProvider {
public:
    LocalFrameProvider(sk_sp<SkAnimatedImage> animatedImage, SkEncodedImageFormat format)
            : mSkAnimatedImage(std::move(animatedImage))
            , mFormat(format) {}

    Snapshot decodeNextFrame() override {
        std::lock_guard lock(mImageLock);
        Snapshot snap;
        snap.mDurationMS = adjustFrameDuration(mSkAnimatedImage->decodeNextFrame());
        snap.mPic = mSkAnimatedImage->makePictureSnapshot();
        return snap;
    }

    Snapshot reset() override {
        std::lock_guard lock(mImageLock);
        Snapshot snap;
        mSkAnimatedImage->reset();
        snap.mPic = mSkAnimatedImage->makePictureSnapshot();
        snap.mDurationMS = adjustFrameDuration(mSkAnimatedImage->currentFrameDuration());
        return snap;
    }

    int getRepetitionCount() const override {
        std::lock_guard lock(mImageLock);
        return mSkAnimatedImage->getRepetitionCount();
    }

    void setRepetitionCount(int count) override {
        std::lock_guard lock(mImageLock);
        mSkAnimatedImage->setRepetitionCount(count);
    }

    int currentFrameDuration() override {
        std::lock_guard lock(mImageLock);
        return adjustFrameDuration(mSkAnimatedImage->currentFrameDuration());
    }

    bool getFilterBitmap() const override {
        std::lock_guard lock(mImageLock);
        return mSkAnimatedImage->getFilterMode() == SkFilterMode::kLinear;
    }

    bool setFilterBitmap(bool filterBitmap) override {
        std::lock_guard lock(mImageLock);
        if (filterBitmap) {
            if (mSkAnimatedImage->getFilterMode() == SkFilterMode::kLinear) {
                return false;
            }
            mSkAnimatedImage->setFilterMode(SkFilterMode::kLinear);
        } else {
            if (mSkAnimatedImage->getFilterMode() == SkFilterMode::kNearest) {
                return false;
            }
            mSkAnimatedImage->setFilterMode(SkFilterMode::kNearest);
        }
        return true;
    }

    SkRect getBounds() const override {
        std::lock_guard lock(mImageLock);
        return mSkAnimatedImage->getBounds();
    }

    void drawSnapshot(SkCanvas* canvas, const Snapshot& snapshot, const SkPaint* paint) override {
        if (snapshot.mPic) {
            canvas->drawPicture(snapshot.mPic, nullptr, paint);
        } else {
            if (paint) {
                SkRect bounds = getBounds();
                std::lock_guard lock(mImageLock);
                canvas->saveLayer(&bounds, paint);
                mSkAnimatedImage->draw(canvas);
                canvas->restore();
            } else {
                std::lock_guard lock(mImageLock);
                mSkAnimatedImage->draw(canvas);
            }
        }
    }

    void drawCurrentFrame(SkCanvas* canvas) override {
        std::lock_guard lock(mImageLock);
        mSkAnimatedImage->draw(canvas);
    }

    int advanceFrame() override {
        std::lock_guard lock(mImageLock);
        return adjustFrameDuration(mSkAnimatedImage->decodeNextFrame());
    }

private:
    int adjustFrameDuration(int durationMs) {
        if (durationMs == SkAnimatedImage::kFinished) {
            return SkAnimatedImage::kFinished;
        }
        if (mFormat == SkEncodedImageFormat::kGIF) {
            return durationMs <= 10 ? 100 : durationMs;
        }
        return durationMs;
    }

    sk_sp<SkAnimatedImage> mSkAnimatedImage GUARDED_BY(mImageLock);
    const SkEncodedImageFormat mFormat;
    mutable std::mutex mImageLock;
};

} // namespace android
