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

#include "android_view_BlurRegion.h"

#include <Path.h>
#include <SkPath.h>
#include <nativehelper/JNIHelp.h>
#include <nativehelper/scoped_local_ref.h>

#include "core_jni_helpers.h"

namespace android {

static struct {
    jfieldID left;
    jfieldID top;
    jfieldID right;
    jfieldID bottom;
} gRectFClassInfo;

static jlong BlurRegion_nCreate(JNIEnv* env, jclass clazz, jfloat alpha, jfloat blurRadius) {
    auto* wrapper = new android::BlurRegionWrapper{};
    wrapper->alpha = alpha;
    wrapper->blurRadius = blurRadius;
    return reinterpret_cast<jlong>(wrapper);
}

static jlong BlurRegion_nCopy(JNIEnv* env, jclass clazz, jlong nativePtr) {
    auto* wrapper = reinterpret_cast<const android::BlurRegionWrapper*>(nativePtr);
    return reinterpret_cast<jlong>(new android::BlurRegionWrapper(*wrapper));
}

static void BlurRegion_finalizer(android::BlurRegionWrapper* wrapper) {
    delete wrapper;
}

static jlong BlurRegion_nGetFinalizer(JNIEnv* env, jclass clazz) {
    return static_cast<jlong>(reinterpret_cast<uintptr_t>(&BlurRegion_finalizer));
}

static jfloat BlurRegion_nGetAlpha(jlong nativePtr) {
    return reinterpret_cast<const android::BlurRegionWrapper*>(nativePtr)->alpha;
}

static void BlurRegion_nSetAlpha(jlong nativePtr, jfloat alpha) {
    reinterpret_cast<android::BlurRegionWrapper*>(nativePtr)->alpha = alpha;
}

static jfloat BlurRegion_nGetBlurRadius(jlong nativePtr) {
    return reinterpret_cast<const android::BlurRegionWrapper*>(nativePtr)->blurRadius;
}

static void BlurRegion_nSetBlurRadius(jlong nativePtr, jfloat blurRadius) {
    reinterpret_cast<android::BlurRegionWrapper*>(nativePtr)->blurRadius = blurRadius;
}

static jboolean BlurRegion_nEquals(jlong nativePtrA, jlong nativePtrB) {
    if (nativePtrA == nativePtrB) return JNI_TRUE;
    auto* a = reinterpret_cast<const android::BlurRegionWrapper*>(nativePtrA);
    auto* b = reinterpret_cast<const android::BlurRegionWrapper*>(nativePtrB);
    return (*a == *b) ? JNI_TRUE : JNI_FALSE;
}

static jint BlurRegion_nHashCode(jlong nativePtr) {
    auto* wrapper = reinterpret_cast<const android::BlurRegionWrapper*>(nativePtr);
    return static_cast<jint>(std::hash<android::BlurRegionWrapper>{}(*wrapper));
}

static void RoundedRectBlurRegion_nGetBounds(JNIEnv* env, jclass clazz, jlong nativePtr,
                                             jobject outRect) {
    auto* wrapper = reinterpret_cast<const android::BlurRegionWrapper*>(nativePtr);
    env->SetFloatField(outRect, gRectFClassInfo.left, wrapper->left);
    env->SetFloatField(outRect, gRectFClassInfo.top, wrapper->top);
    env->SetFloatField(outRect, gRectFClassInfo.right, wrapper->right);
    env->SetFloatField(outRect, gRectFClassInfo.bottom, wrapper->bottom);
}

static void RoundedRectBlurRegion_nSetBounds(jlong nativePtr, jfloat left, jfloat top, jfloat right,
                                             jfloat bottom) {
    auto* wrapper = reinterpret_cast<android::BlurRegionWrapper*>(nativePtr);
    wrapper->left = left;
    wrapper->top = top;
    wrapper->right = right;
    wrapper->bottom = bottom;
}

static void RoundedRectBlurRegion_nSetCornerRadii(JNIEnv* env, jclass clazz, jlong nativePtr,
                                                  jfloatArray cornerRadii) {
    auto* wrapper = reinterpret_cast<android::BlurRegionWrapper*>(nativePtr);
    jfloat radii[8];
    env->GetFloatArrayRegion(cornerRadii, 0, 8, radii);
    wrapper->cornerRadiusTLX = radii[0];
    wrapper->cornerRadiusTLY = radii[1];
    wrapper->cornerRadiusTRX = radii[2];
    wrapper->cornerRadiusTRY = radii[3];
    wrapper->cornerRadiusBLX = radii[4];
    wrapper->cornerRadiusBLY = radii[5];
    wrapper->cornerRadiusBRX = radii[6];
    wrapper->cornerRadiusBRY = radii[7];
}

static void RoundedRectBlurRegion_nGetCornerRadii(JNIEnv* env, jclass clazz, jlong nativePtr,
                                                  jfloatArray outRadii) {
    auto* wrapper = reinterpret_cast<const android::BlurRegionWrapper*>(nativePtr);
    jfloat radii[8] = {wrapper->cornerRadiusTLX, wrapper->cornerRadiusTLY, wrapper->cornerRadiusTRX,
                       wrapper->cornerRadiusTRY, wrapper->cornerRadiusBLX, wrapper->cornerRadiusBLY,
                       wrapper->cornerRadiusBRX, wrapper->cornerRadiusBRY};
    env->SetFloatArrayRegion(outRadii, 0, 8, radii);
}

static void RoundedRectBlurRegion_nSetUniformCornerRadius(jlong nativePtr, jfloat cornerRadius) {
    auto* wrapper = reinterpret_cast<android::BlurRegionWrapper*>(nativePtr);
    wrapper->cornerRadiusTLX = cornerRadius;
    wrapper->cornerRadiusTLY = cornerRadius;
    wrapper->cornerRadiusTRX = cornerRadius;
    wrapper->cornerRadiusTRY = cornerRadius;
    wrapper->cornerRadiusBLX = cornerRadius;
    wrapper->cornerRadiusBLY = cornerRadius;
    wrapper->cornerRadiusBRX = cornerRadius;
    wrapper->cornerRadiusBRY = cornerRadius;
}

static void OutlineBlurRegion_nUpdateOutline(JNIEnv* env, jclass clazz, jlong nativePtr,
                                             jfloat left, jfloat top, jfloat right, jfloat bottom,
                                             jfloat radius, jlong nativePathPtr) {
    auto* wrapper = reinterpret_cast<android::BlurRegionWrapper*>(nativePtr);
    if (!wrapper) return;
    wrapper->left = left;
    wrapper->top = top;
    wrapper->right = right;
    wrapper->bottom = bottom;
    wrapper->cornerRadiusTLX = radius;
    wrapper->cornerRadiusTLY = radius;
    wrapper->cornerRadiusTRX = radius;
    wrapper->cornerRadiusTRY = radius;
    wrapper->cornerRadiusBLX = radius;
    wrapper->cornerRadiusBLY = radius;
    wrapper->cornerRadiusBRX = radius;
    wrapper->cornerRadiusBRY = radius;

    SkPath* skPath = android::AsSkPath(nativePathPtr);
    if (skPath && !skPath->isEmpty()) {
        size_t bytes = skPath->writeToMemory(nullptr);
        wrapper->pathData.resize(bytes);
        skPath->writeToMemory(wrapper->pathData.data());
    } else {
        wrapper->pathData.clear();
    }
}

static const JNINativeMethod gBlurRegionMethods[] = {
        {"nCreate", "(FF)J", (void*)BlurRegion_nCreate},
        {"nCopy", "(J)J", (void*)BlurRegion_nCopy},
        {"nGetFinalizer", "()J", (void*)BlurRegion_nGetFinalizer},
        {"nGetAlpha", "(J)F", (void*)BlurRegion_nGetAlpha},
        {"nSetAlpha", "(JF)V", (void*)BlurRegion_nSetAlpha},
        {"nGetBlurRadius", "(J)F", (void*)BlurRegion_nGetBlurRadius},
        {"nSetBlurRadius", "(JF)V", (void*)BlurRegion_nSetBlurRadius},
        {"nEquals", "(JJ)Z", (void*)BlurRegion_nEquals},
        {"nHashCode", "(J)I", (void*)BlurRegion_nHashCode},
};

static const JNINativeMethod gRoundedRectBlurRegionMethods[] = {
        {"nGetBounds", "(JLandroid/graphics/RectF;)V", (void*)RoundedRectBlurRegion_nGetBounds},
        {"nSetCornerRadii", "(J[F)V", (void*)RoundedRectBlurRegion_nSetCornerRadii},
        {"nGetCornerRadii", "(J[F)V", (void*)RoundedRectBlurRegion_nGetCornerRadii},
        {"nSetBounds", "(JFFFF)V", (void*)RoundedRectBlurRegion_nSetBounds},
        {"nSetUniformCornerRadius", "(JF)V", (void*)RoundedRectBlurRegion_nSetUniformCornerRadius},
};

static const JNINativeMethod gOutlineBlurRegionMethods[] = {
        {"nUpdateOutline", "(JFFFFFJ)V", (void*)OutlineBlurRegion_nUpdateOutline},
};

int register_android_view_BlurRegion(JNIEnv* env) {
    jclass rectFClazz = FindClassOrDie(env, "android/graphics/RectF");
    gRectFClassInfo.left = GetFieldIDOrDie(env, rectFClazz, "left", "F");
    gRectFClassInfo.top = GetFieldIDOrDie(env, rectFClazz, "top", "F");
    gRectFClassInfo.right = GetFieldIDOrDie(env, rectFClazz, "right", "F");
    gRectFClassInfo.bottom = GetFieldIDOrDie(env, rectFClazz, "bottom", "F");

    int res = RegisterMethodsOrDie(env, "android/view/BlurRegion", gBlurRegionMethods,
                                   NELEM(gBlurRegionMethods));
    res |= RegisterMethodsOrDie(env, "android/view/RoundedRectBlurRegion",
                                gRoundedRectBlurRegionMethods,
                                NELEM(gRoundedRectBlurRegionMethods));
    res |= RegisterMethodsOrDie(env, "android/view/OutlineBlurRegion", gOutlineBlurRegionMethods,
                                NELEM(gOutlineBlurRegionMethods));
    return res;
}

} // namespace android
