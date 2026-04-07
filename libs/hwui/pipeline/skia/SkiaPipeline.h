/*
 * Copyright (C) 2016 The Android Open Source Project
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

#include <SkColorSpace.h>
#include <SkDocument.h>
#include <SkSurface.h>

#ifdef __ANDROID__
#include <android/gui/BnTransactionReadyCallback.h>
#include <gui/BLASTBufferQueue.h>
#endif

#include "Lighting.h"
#include "LightingInfo.h"
#include "hwui/AnimatedImageDrawable.h"
#include "renderthread/CanvasContext.h"
#include "renderthread/HardwareBufferRenderParams.h"
#include "renderthread/IRenderPipeline.h"

class SkFILEWStream;
class SkPictureRecorder;
struct SkSharingSerialContext;

namespace android {
namespace uirenderer {
namespace skiapipeline {

class SkiaPipeline : public renderthread::IRenderPipeline {
public:
    explicit SkiaPipeline(renderthread::RenderThread& thread);
    virtual ~SkiaPipeline();

    void onDestroyHardwareResources() override;

    void renderLayers(const LightGeometry& lightGeometry, LayerUpdateQueue* layerUpdateQueue,
                      bool opaque, const LightInfo& lightInfo) override;

    void setSurfaceColorProperties(ColorMode colorMode) override;
    SkColorType getSurfaceColorType() const override { return mSurfaceColorType; }
    sk_sp<SkColorSpace> getSurfaceColorSpace() override { return mSurfaceColorSpace; }

    void renderFrame(const LayerUpdateQueue& layers, const SkRect& clip,
                     const std::vector<sp<RenderNode>>& nodes, bool opaque,
                     const Rect& contentDrawBounds, sk_sp<SkSurface> surface,
                     const SkMatrix& preTransform);

    bool renderLayerImpl(RenderNode* layerNode, const Rect& layerDamage);
    virtual void renderLayersImpl(const LayerUpdateQueue& layers, bool opaque) = 0;

    // Sets the recording callback to the provided function and the recording mode
    // to CallbackAPI
    void setPictureCapturedCallback(
            const std::function<void(sk_sp<SkPicture>&&)>& callback) override {
        mPictureCapturedCallback = callback;
        mCaptureMode = callback ? CaptureMode::CallbackAPI : CaptureMode::None;
    }

    void setTargetSdrHdrRatio(float ratio) override;
#ifdef __ANDROID__
    virtual void setBLASTBufferQueue(const sp<BLASTBufferQueue>& bbq) { mBLASTBufferQueue = bbq; }

    void setCornerRadiiCallback(
            std::function<void(const gui::CornerRadii&)> cornerRadiiCallback) override {
        if (mBLASTBufferQueue != nullptr) {
            mBLASTBufferQueue->setCornerRadiiCallback(std::move(cornerRadiiCallback));
        }
    }

    void setWaitForBufferReleaseCallback(std::function<void(int64_t)> callback) override {
        if (mBLASTBufferQueue != nullptr) {
            mBLASTBufferQueue->setWaitForBufferReleaseCallback(std::move(callback));
        }
    }

    bool syncNextTransaction(std::function<void(SurfaceComposerClient::Transaction*)> callback,
                             bool acquireSingleBuffer = true) override {
        if (mBLASTBufferQueue != nullptr) {
            class CallbackWrapper : public gui::BnTransactionReadyCallback {
            public:
                CallbackWrapper(std::function<void(SurfaceComposerClient::Transaction*)> callback)
                        : mCallback(callback) {}

                binder::Status onTransactionReady(
                        const SurfaceComposerClient::Transaction& transaction) override {
                    // Make a local mutable copy of the transaction to send to the client callback
                    // This is sound from a mutability point of view because BBQ only ever calls
                    // this callback with a transaction that is going to be dropped after the
                    // callback anyway.
                    //
                    // While the raw pointer looks scary, the contract for this callback is that
                    // the callee will take ownership of the native pointer and take responsibility
                    // for eventually deleting it. In practice this involves passing the pointer
                    // through JNI into a new Java SurfaceControl.Transaction, which will delete
                    // it upon finalization.
                    mCallback(new SurfaceComposerClient::Transaction(transaction));

                    return binder::Status::ok();
                }

            private:
                std::function<void(SurfaceComposerClient::Transaction*)> mCallback;
            };

            auto wrapper = sp<CallbackWrapper>::make(callback);
            return mBLASTBufferQueue->syncNextTransaction(wrapper, acquireSingleBuffer);
        } else {
            return false;
        }
    }
    void mergeWithNextTransaction(SurfaceComposerClient::Transaction* t,
                                  uint64_t frameNumber) override {
        if (mBLASTBufferQueue != nullptr) {
            mBLASTBufferQueue->mergeWithNextTransaction(t, frameNumber);
        } else {
            // It would be surprising if we got here, but leaving a dangling
            // transaction often ANRs apps waiting on a buffer release
            // callback, so lets be defensive!
            t->apply();
        }
    }
    void applyPendingTransactions(uint64_t frameNumber) override {
        if (mBLASTBufferQueue != nullptr) {
            mBLASTBufferQueue->applyPendingTransactions(frameNumber);
        }
    }

    void clearSyncTransaction() override {
        if (mBLASTBufferQueue != nullptr) {
            mBLASTBufferQueue->clearSyncTransaction();
        }
    }

    SurfaceComposerClient::Transaction* gatherPendingTransactions(uint64_t frameNumber) override {
        if (mBLASTBufferQueue != nullptr) {
            return mBLASTBufferQueue->gatherPendingTransactions(frameNumber);
        }
        return new SurfaceComposerClient::Transaction();
    }
#endif

    uint64_t getFrameNumber() override;
    int getFrameTimestamps(uint64_t frameNumber, nsecs_t* outRequestedPresentTime,
                           nsecs_t* outAcquireTime, nsecs_t* outLatchTime,
                           nsecs_t* outFirstRefreshStartTime, nsecs_t* outLastRefreshStartTime,
                           nsecs_t* outGpuCompositionDoneTime, nsecs_t* outDisplayPresentTime,
                           nsecs_t* outDequeueReadyTime, nsecs_t* outReleaseTime) override;
    void setFrameTimelineInfo(const ANativeWindowFrameTimelineInfo& info) override;
    int64_t getLastDequeueDuration() override;

    bool hasRenderTarget() override { return getSurface() != nullptr; }

protected:
    renderthread::RenderThread& mRenderThread;

    sk_sp<SkSurface> mBufferSurface = nullptr;
    sk_sp<SkColorSpace> mBufferColorSpace = nullptr;

    ColorMode mColorMode = ColorMode::Default;
    SkColorType mSurfaceColorType;
    sk_sp<SkColorSpace> mSurfaceColorSpace;
    float mTargetSdrHdrRatio = 1.f;

    bool isCapturingSkp() const { return mCaptureMode != CaptureMode::None; }

    void renderFrameImpl(const SkRect& clip,
                         const std::vector<sp<RenderNode>>& nodes, bool opaque,
                         const Rect& contentDrawBounds, SkCanvas* canvas,
                         const SkMatrix& preTransform);

    class AutoLightingInfoRestore {
    public:
        AutoLightingInfoRestore(RenderNode* node)
                : mSavedLightCenter(LightingInfo::getLightCenterRaw()) {
            // TODO: put localized light center calculation and storage to a drawable related code.
            // It does not seem right to store something localized in a global state
            // fix here and in recordLayers
            Vector3 transformedLightCenter(mSavedLightCenter);
            // map current light center into RenderNode's coordinate space
            node->getSkiaLayer()->inverseTransformInWindow.mapPoint3d(transformedLightCenter);
            LightingInfo::setLightCenterRaw(transformedLightCenter);
        }

        ~AutoLightingInfoRestore() { LightingInfo::setLightCenterRaw(mSavedLightCenter); }

    private:
        Vector3 mSavedLightCenter;
    };

private:
    /**
     *  Debugging feature.  Draws a semi-transparent overlay on each pixel, indicating
     *  how many times it has been drawn.
     */
    void renderOverdraw(const SkRect& clip,
                        const std::vector<sp<RenderNode>>& nodes, const Rect& contentDrawBounds,
                        sk_sp<SkSurface> surface, const SkMatrix& preTransform);

    // Called every frame. Normally returns early with screen canvas.
    // But when capture is enabled, returns an nwaycanvas where commands are also recorded.
    SkCanvas* tryCapture(SkSurface* surface, RenderNode* root, const LayerUpdateQueue& dirtyLayers);
    // Called at the end of every frame, closes the recording if necessary.
    void endCapture(SkSurface* surface);
    // Determine if a new file-based capture should be started.
    // If so, sets mCapturedFile and mCaptureSequence and returns true.
    // Should be called every frame when capture is enabled.
    // sets mCaptureMode.
    bool shouldStartNewFileCapture();
    // Set up a multi frame capture.
    bool setupMultiFrameCapture();

    // Block of properties used only for debugging to record a SkPicture and save it in a file.
    // There are three possible ways of recording drawing commands.
    enum class CaptureMode {
        // return to this mode when capture stops.
        None,
        // A mode where every frame is recorded into an SkPicture and sent to a provided callback,
        // until that callback is cleared
        CallbackAPI,
        // A mode where a finite number of frames are recorded to a file with
        // SkMultiPictureDocument
        MultiFrameSKP,
        // A mode which records a single frame to a normal SKP file.
        SingleFrameSKP,
    };
    CaptureMode mCaptureMode = CaptureMode::None;

    /**
     * mCapturedFile - the filename to write a recorded SKP to in either MultiFrameSKP or
     * SingleFrameSKP mode.
     */
    std::string mCapturedFile;
    /**
     * mCaptureSequence counts down how many frames are left to take in the sequence. Applicable
     * only to MultiFrameSKP or SingleFrameSKP mode.
     */
    int mCaptureSequence = 0;

    // Multi frame serialization stream and writer used when serializing more than one frame.
    std::unique_ptr<SkSharingSerialContext> mSerialContext;  // Must be declared before any other
                                                             // serializing member
    std::unique_ptr<SkFILEWStream> mOpenMultiPicStream;
    sk_sp<SkDocument> mMultiPic;

    /**
     * mRecorder holds the current picture recorder when serializing in either SingleFrameSKP or
     * CallbackAPI modes.
     */
    std::unique_ptr<SkPictureRecorder> mRecorder;
    std::unique_ptr<SkNWayCanvas> mNwayCanvas;

    // Set by setPictureCapturedCallback and when set, CallbackAPI mode recording is ongoing.
    // Not used in other recording modes.
    std::function<void(sk_sp<SkPicture>&&)> mPictureCapturedCallback;

#ifdef __ANDROID__
    sp<BLASTBufferQueue> mBLASTBufferQueue;
#endif
};

} /* namespace skiapipeline */
} /* namespace uirenderer */
} /* namespace android */
