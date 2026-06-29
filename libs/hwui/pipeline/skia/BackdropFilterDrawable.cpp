/*
 * Copyright (C) 2022 The Android Open Source Project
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

#include "BackdropFilterDrawable.h"

#include <SkRRect.h>

#include "RenderNode.h"
#include "RenderNodeDrawable.h"
#include "ReorderBarrierDrawables.h"
#ifdef __ANDROID__
#include "include/gpu/ganesh/SkImageGanesh.h"
#endif

namespace android {
namespace uirenderer {
namespace skiapipeline {

void BackdropFilterDrawable::forceDraw(SkCanvas* canvas) const {
    const RenderProperties& properties = mTargetRenderNode->properties();
    auto* backdropFilter = properties.layerProperties().getBackdropImageFilter();
    if (!backdropFilter) {
        return;
    }

    SkAutoCanvasRestore acr(canvas, true);

    SkRect srcBounds = SkRect::MakeWH(properties.getWidth(), properties.getHeight());

    float alphaMultiplier = 1.0f;
    RenderNodeDrawable::setViewProperties(mTargetRenderNode, canvas, &alphaMultiplier, true, false);

    // Draw shadow and apply clips
    if (mInReorderingSection && properties.getZ() > MathUtils::NON_ZERO_EPSILON) {
        EndReorderBarrierDrawable::ShadowInfo shadowInfo;
        if (EndReorderBarrierDrawable::computeShadowInfo(mTargetRenderNode, shadowInfo)) {
            bool outerShadowOnly = properties.getOutline().getOuterShadowOnly();
            SkAutoCanvasRestore acr(canvas, outerShadowOnly);
            EndReorderBarrierDrawable::drawShadow(canvas, mTargetRenderNode, shadowInfo);
        }
    }

    RenderNodeDrawable::applyViewClips(properties, canvas, properties.getClippingFlags());

    // Force clip the canvas to the view's bounds. This ensures that even if the view
    // has clipToOutline=false, the backdrop render effect does not spill out.
    Rect clipBounds;
    const auto clipFlags = properties.getClippingFlags();
    properties.getClippingRectForFlags(clipFlags | CLIP_TO_BOUNDS, &clipBounds);
    canvas->clipRect(clipBounds.toSkRect());

    // Skip BackdropFilterDrawable if signaled by TransformCanvas (e.g., during a hole punch pass).
    if (RenderNodeDrawable::isInHolePunchPass()) {
        return;
    }
    float accumulatedAlpha = RenderNodeDrawable::getAccumulatedAlpha();

    SkPaint paint;
    paint.setAlpha(properties.layerProperties().alpha() * alphaMultiplier * accumulatedAlpha);

    SkCanvas::SaveLayerRec rec(&srcBounds, &paint, backdropFilter, 0);
    canvas->saveLayer(rec);
    canvas->restore();
}

void BackdropFilterDrawable::onDraw(SkCanvas* canvas) {
    if ((!mInReorderingSection) || MathUtils::isZero(mTargetRenderNode->properties().getZ())) {
        this->forceDraw(canvas);
    }
}

}  // namespace skiapipeline
}  // namespace uirenderer
}  // namespace android
