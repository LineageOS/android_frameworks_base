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

#include <SkBitmap.h>
#include <SkCanvas.h>
#include <SkPaint.h>
#include <SkRect.h>
#include <benchmark/benchmark.h>
#include <utils/Timers.h>

#include <memory>
#include <vector>

#include "Interpolator.h"
#include "PropertyValuesAnimatorSet.h"
#include "PropertyValuesHolder.h"
#include "RenderNode.h"
#include "RootRenderNode.h"
#include "VectorDrawable.h"
#include "hwui/Canvas.h"
#include "hwui/Paint.h"

using namespace android;
using namespace android::uirenderer;

namespace {

class BenchPropertyValuesAnimatorSet : public PropertyValuesAnimatorSet {
public:
    void stepPlayTime(nsecs_t playTime) { onPlayTimeChanged(playTime); }
};

struct BenchmarkAVD {
    sp<VectorDrawable::Tree> tree;
    sp<BenchPropertyValuesAnimatorSet> animatorSet;
};

static BenchmarkAVD createBenchmarkAVD(int dotCount) {
    auto* rootGroup = new VectorDrawable::Group();
    rootGroup->setName("rootGroup");

    // Add background rect
    auto* bgPath = new VectorDrawable::FullPath("M0 0h1000v40H0z", 17);
    bgPath->setName("background");
    bgPath->mutateStagingProperties()->setFillColor(0xFF1E1E2E);
    rootGroup->addChild(bgPath);

    // Add dots global container
    auto* dotsContainer = new VectorDrawable::Group();
    dotsContainer->setName("dots_global_container");
    rootGroup->addChild(dotsContainer);

    // Create the Tree
    sp<VectorDrawable::Tree> tree = new VectorDrawable::Tree(rootGroup);
    tree->mutateStagingProperties()->setViewportSize(1000.0f, 40.0f);
    tree->mutateStagingProperties()->setBounds(SkRect::MakeWH(1000.0f, 40.0f));
    tree->syncProperties();

    // Create the AnimatorSet
    sp<BenchPropertyValuesAnimatorSet> animSet = new BenchPropertyValuesAnimatorSet();
    animSet->setVectorDrawable(tree.get());

    // Diamond path data
    const char* diamondPathStr = "M0 -2 L2 0 L0 2 L-2 0 Z";
    size_t diamondPathLen = strlen(diamondPathStr);

    for (int i = 0; i < dotCount; i++) {
        auto* dotGroup = new VectorDrawable::Group();
        char nameBuf[32];
        snprintf(nameBuf, sizeof(nameBuf), "d_%d", i);
        dotGroup->setName(nameBuf);

        // Grid placement across 1000 x 40
        float tx = (float)(i % 50) * 20.0f + 5.0f;
        float ty = (float)(i / 50) * 4.0f + 5.0f;
        dotGroup->mutateStagingProperties()->setTranslateX(tx);
        dotGroup->mutateStagingProperties()->setTranslateY(ty);
        dotGroup->mutateStagingProperties()->setScaleX(0.2f);
        dotGroup->mutateStagingProperties()->setScaleY(0.2f);

        auto* dotPath = new VectorDrawable::FullPath(diamondPathStr, diamondPathLen);
        dotPath->setName("dot_path");
        dotPath->mutateStagingProperties()->setFillColor(0xFF89B4FA);
        dotGroup->addChild(dotPath);
        dotsContainer->addChild(dotGroup);

        // Property animators for scaleX (property index 3) and scaleY (property index 4)
        nsecs_t startDelay = ms2ns((i * 15) % 2000);
        nsecs_t duration = ms2ns(1000);

        auto* holderX = new GroupPropertyValuesHolder(dotGroup, 3 /* scaleX */, 0.2f, 1.0f);
        animSet->addPropertyAnimator(holderX, new AccelerateDecelerateInterpolator(), startDelay,
                                     duration, 4, RepeatMode::Reverse);

        auto* holderY = new GroupPropertyValuesHolder(dotGroup, 4 /* scaleY */, 0.2f, 1.0f);
        animSet->addPropertyAnimator(holderY, new AccelerateDecelerateInterpolator(), startDelay,
                                     duration, 4, RepeatMode::Reverse);
    }

    tree->syncProperties();

    return {tree, animSet};
}

}  // namespace

static void BM_AVD_Animate(benchmark::State& state) {
    const int dotCount = state.range(0);
    BenchmarkAVD avd = createBenchmarkAVD(dotCount);

    nsecs_t playTime = 0;
    const nsecs_t frameStep = ms2ns(16);

    while (state.KeepRunning()) {
        playTime += frameStep;
        if (playTime > ms2ns(5000)) {
            playTime = 0;
        }
        avd.animatorSet->stepPlayTime(playTime);
        benchmark::DoNotOptimize(avd.tree.get());
    }
}
BENCHMARK(BM_AVD_Animate)->Arg(1)->Arg(10)->Arg(100)->Arg(1000);

static void BM_AVD_Draw(benchmark::State& state) {
    const int dotCount = state.range(0);
    BenchmarkAVD avd = createBenchmarkAVD(dotCount);

    SkBitmap bitmap;
    bitmap.allocN32Pixels(1000, 40, false);
    SkCanvas canvas(bitmap);
    SkPaint paint;
    SkRect bounds = SkRect::MakeWH(1000.0f, 40.0f);

    nsecs_t playTime = 0;
    const nsecs_t frameStep = ms2ns(16);

    while (state.KeepRunning()) {
        playTime += frameStep;
        if (playTime > ms2ns(5000)) {
            playTime = 0;
        }
        avd.animatorSet->stepPlayTime(playTime);
        avd.tree->draw(&canvas, bounds, paint);
        benchmark::DoNotOptimize(bitmap.getPixels());
    }
}
BENCHMARK(BM_AVD_Draw)->Arg(1)->Arg(10)->Arg(100)->Arg(1000);

static void BM_RootRenderNode_attachAnimators(benchmark::State& state) {
    const int count = state.range(0);
    std::vector<sp<PropertyValuesAnimatorSet>> animators;
    animators.reserve(count);
    for (int i = 0; i < count; i++) {
        animators.push_back(new PropertyValuesAnimatorSet());
    }

    auto rootNode = std::make_unique<RootRenderNode>(nullptr);

    while (state.KeepRunning()) {
        for (int i = 0; i < count; i++) {
            rootNode->addVectorDrawableAnimator(animators[i].get());
        }
        rootNode->attachPendingVectorDrawableAnimators();
        benchmark::DoNotOptimize(rootNode.get());
        rootNode->detachAnimators();
    }
}
BENCHMARK(BM_RootRenderNode_attachAnimators)->Arg(1)->Arg(10)->Arg(100)->Arg(1000);

static void BM_RootRenderNode_attachNodes(benchmark::State& state) {
    const int count = state.range(0);
    std::vector<sp<RenderNode>> nodes;
    nodes.reserve(count);
    for (int i = 0; i < count; i++) {
        nodes.push_back(new RenderNode());
    }

    auto rootNode = std::make_unique<RootRenderNode>(nullptr);

    while (state.KeepRunning()) {
        for (int i = 0; i < count; i++) {
            rootNode->attachAnimatingNode(nodes[i].get());
        }
        benchmark::DoNotOptimize(rootNode.get());
        rootNode->destroy();
    }
}
BENCHMARK(BM_RootRenderNode_attachNodes)->Arg(1)->Arg(10)->Arg(100)->Arg(1000);
