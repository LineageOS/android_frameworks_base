/*
 * Copyright (C) 2017 The Android Open Source Project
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

#include "ImageDecoder.h"

#include <FrontBufferedStream.h>
#include <HardwareBitmapUploader.h>
#include <SkAlphaType.h>
#include <SkAndroidCodec.h>
#include <SkBitmap.h>
#include <SkCodec.h>
#include <SkCodecAnimation.h>
#include <SkColorSpace.h>
#include <SkColorType.h>
#include <SkEncodedImageFormat.h>
#include <SkImageInfo.h>
#include <SkRect.h>
#include <SkSize.h>
#include <SkStream.h>
#include <SkString.h>
#include <androidfw/Asset.h>
#include <com_android_graphics_hwui_flags.h>
#include <cutils/ashmem.h>
#include <fcntl.h>
#include <gui/TraceUtils.h>
#include <hwui/Bitmap.h>
#include <hwui/ImageDecoder.h>
#include <hwui/ImageDecoderCommon.h>
#include <sys/mman.h>
#include <sys/stat.h>
#include <unistd.h>
#include <utils/StatsUtils.h>

#ifdef _WIN32
#include <windows.h>
#endif

#include "Bitmap.h"
#include "BitmapFactory.h"
#include "ByteBufferStreamAdaptor.h"
#include "CreateJavaOutputStreamAdaptor.h"
#include "Gainmap.h"
#include "GraphicsJNI.h"
#include "NinePatchPeeker.h"
#include "Utils.h"

#include <mutex>

using namespace android;
namespace hwui_flags = com::android::graphics::hwui::flags;

jclass gImageDecoder_class;

static jboolean ImageDecoder_nIsP010SupportedForAV1(JNIEnv* env, jobject) {
    return isP010SupportedForAV1();
}

static jclass    gSize_class;
static jclass    gRect_class;
static jclass    gDecodeException_class;
static jclass    gCanvas_class;
static jmethodID gImageDecoder_constructorMethodID;
static jmethodID gImageDecoder_postProcessMethodID;
static jmethodID gSize_constructorMethodID;
static jmethodID gRect_constructorMethodID;
static jmethodID gDecodeException_constructorMethodID;
static jmethodID gCallback_onPartialImageMethodID;
static jmethodID gCanvas_constructorMethodID;
[[maybe_unused]] static jmethodID gCanvas_releaseMethodID;

static sk_sp<Bitmap> createHardwareBitmap(const SkBitmap& skBitmap,
                                          const sp<uirenderer::Gainmap>& srcGainmap);

// Clear and return any pending exception for handling other than throwing directly.
static jthrowable get_and_clear_exception(JNIEnv* env) {
    jthrowable jexception = env->ExceptionOccurred();
    if (jexception) {
        env->ExceptionClear();
    }
    return jexception;
}

// Throw a new ImageDecoder.DecodeException. Returns null for convenience.
static jobject throw_exception(JNIEnv* env, DecodeException error, const char* msg,
                               jthrowable cause, jobject source) {
    jstring jstr = nullptr;
    if (msg) {
        jstr = env->NewStringUTF(msg);
        if (!jstr) {
            // Out of memory.
            return nullptr;
        }
    }
    jthrowable exception =
            (jthrowable)env->NewObject(gDecodeException_class, gDecodeException_constructorMethodID,
                                       static_cast<int>(error), jstr, cause, source);
    // Only throw if not out of memory.
    if (exception) {
        env->Throw(exception);
    }
    return nullptr;
}

static jobject native_create(JNIEnv* env, std::unique_ptr<SkStream> stream,
        jobject source, jboolean preferAnimation) {
    if (!stream.get()) {
        return throw_exception(env, DecodeException::kSourceMalformedData,
                               "Failed to create a stream", nullptr, source);
    }
    sk_sp<NinePatchPeeker> peeker(new NinePatchPeeker);
    SkCodec::Result result;
    auto codec = SkCodec::MakeFromStream(
            std::move(stream), &result, peeker.get(),
            preferAnimation ? SkCodec::SelectionPolicy::kPreferAnimation
                            : SkCodec::SelectionPolicy::kPreferStillImage);
    if (jthrowable jexception = get_and_clear_exception(env)) {
        return throw_exception(env, DecodeException::kSourceException, "", jexception, source);
    }
    if (!codec) {
        switch (result) {
            case SkCodec::kIncompleteInput:
                return throw_exception(env, DecodeException::kSourceIncomplete, "", nullptr,
                                       source);
            default:
                SkString msg;
                msg.printf("Failed to create image decoder with message '%s'",
                           SkCodec::ResultToString(result));
                return throw_exception(env, DecodeException::kSourceMalformedData, msg.c_str(),
                                       nullptr, source);
        }
    }

    const bool animated = codec->getFrameCount() > 1;
    if (jthrowable jexception = get_and_clear_exception(env)) {
        return throw_exception(env, DecodeException::kSourceException, "", jexception, source);
    }

    auto androidCodec = SkAndroidCodec::MakeFromCodec(std::move(codec));
    if (!androidCodec.get()) {
        return throw_exception(env, DecodeException::kSourceMalformedData, "", nullptr, source);
    }

    const bool isNinePatch = peeker->mPatch != nullptr;
    jobject jPadding = nullptr;
    if (isNinePatch) {
        jPadding = env->NewObject(gRect_class, gRect_constructorMethodID,
                                  peeker->mPatch->paddingLeft, peeker->mPatch->paddingTop,
                                  peeker->mPatch->paddingRight, peeker->mPatch->paddingBottom);
    }

    ImageDecoder* decoder = new ImageDecoder(std::move(androidCodec), std::move(peeker),
                                             SkCodec::kYes_ZeroInitialized);

    jstring mimeType = getMimeTypeAsJavaString(env, decoder->mCodec->getEncodedFormat());
    if (env->ExceptionCheck()) {
        doThrowOOME(env, "Failed to convert mime type to java string!");
        return nullptr;
    }

    SkColorType colorType = decoder->mCodec->computeOutputColorType(kN32_SkColorType);
    sk_sp<SkColorSpace> colorSpace = decoder->mCodec->computeOutputColorSpace(colorType);
    jobject jColorSpace = GraphicsJNI::getColorSpace(env, colorSpace.get(), colorType);

    return env->NewObject(gImageDecoder_class, gImageDecoder_constructorMethodID,
                          reinterpret_cast<jlong>(decoder), decoder->width(), decoder->height(),
                          animated, isNinePatch, mimeType, jColorSpace, jPadding);
}

// Gets the 'handle' field from a FileDescriptor object. This field is only
// populated in Windows.
#ifdef _WIN32
static jlong jniGetHandleFromFileDescriptor(JNIEnv* env, jobject fileDescriptor) {
    jclass fileDescriptorClass = android::FindClassOrDie(env, "java/io/FileDescriptor");
    jfieldID handleField = android::GetFieldIDOrDie(env, fileDescriptorClass, "handle", "J");
    return env->GetLongField(fileDescriptor, handleField);
}
#endif

// When reading the entirety of a large standalone image file, we want to evict
// the file from the pagecache after the decode is finished to prevent pagecache
// thrashing due to pollution with stale entries that won't be read back.
constexpr off64_t kFadviseThresholdBytes = 1024 * 1024; // 1 MB

class FadviseFILEStream : public SkFILEStream {
public:
    FadviseFILEStream(FILE* file, int fd, off64_t offset, off64_t length)
        : SkFILEStream(file), mFd(fd), mOffset(offset), mLength(length) {}

    ~FadviseFILEStream() override {
#if defined(__linux__) || defined(__ANDROID__)
        if (mFd >= 0) {
            posix_fadvise(mFd, mOffset, mLength, POSIX_FADV_DONTNEED);
        }
#endif
    }

private:
    int mFd;
    off64_t mOffset;
    off64_t mLength;
};

static jobject ImageDecoder_nCreateFd(JNIEnv* env, jobject /*clazz*/,
        jobject fileDescriptor, jlong length, jboolean preferAnimation, jobject source) {
#ifdef _WIN32
    HANDLE fileHandle = (HANDLE)jniGetHandleFromFileDescriptor(env, fileDescriptor);

    // Duplicate the file handle
    HANDLE duplicateHandle;
    if (!DuplicateHandle(GetCurrentProcess(), fileHandle, GetCurrentProcess(), &duplicateHandle, 0,
                         FALSE, DUPLICATE_SAME_ACCESS)) {
        return nullObjectReturn("DuplicateHandle failed");
    }

    int dupDescriptor = _open_osfhandle((intptr_t)duplicateHandle, _O_RDONLY);
    FILE* file = _fdopen(dupDescriptor, "r");
#else
    int descriptor = jniGetFDFromFileDescriptor(env, fileDescriptor);

    struct stat fdStat;
    if (fstat(descriptor, &fdStat) == -1) {
        return throw_exception(env, DecodeException::kSourceMalformedData,
                               "broken file descriptor; fstat returned -1", nullptr, source);
    }

    int dupDescriptor = fcntl(descriptor, F_DUPFD_CLOEXEC, 0);
    FILE* file = fdopen(dupDescriptor, "r");
#endif
    if (file == NULL) {
        close(dupDescriptor);
        return throw_exception(env, DecodeException::kSourceMalformedData, "Could not open file",
                               nullptr, source);
    }

    std::unique_ptr<SkFILEStream> fileStream;
#ifndef _WIN32
    // Advise POSIX_FADV_DONTNEED on file descriptors when reading large standalone
    // image files (length == UNKNOWN_LENGTH and size >= 1MB) to prevent pagecache
    // thrashing, while keeping APK resources, assets, and small UI drawables cached.
    if (hwui_flags::image_decoder_fadvise_dontneed() && length == -1 &&
        fdStat.st_size >= kFadviseThresholdBytes) {
        fileStream = std::make_unique<FadviseFILEStream>(file, dupDescriptor, 0, fdStat.st_size);
    } else
#endif
    if (length == -1) {
        // -1 corresponds to AssetFileDescriptor.UNKNOWN_LENGTH. Pass no length
        // so SkFILEStream will figure out the size of the file on its own.
        fileStream.reset(new SkFILEStream(file));
    } else {
        fileStream.reset(new SkFILEStream(file, length));
    }
    return native_create(env, std::move(fileStream), source, preferAnimation);
}

static jobject ImageDecoder_nCreateInputStream(JNIEnv* env, jobject /*clazz*/,
        jobject is, jbyteArray storage, jboolean preferAnimation, jobject source) {
    std::unique_ptr<SkStream> stream(CreateJavaInputStreamAdaptor(env, is, storage, false));

    if (!stream.get()) {
        return throw_exception(env, DecodeException::kSourceMalformedData,
                               "Failed to create a stream", nullptr, source);
    }

    std::unique_ptr<SkStream> bufferedStream(
            skia::FrontBufferedStream::Make(std::move(stream), SkCodec::MinBufferedBytesNeeded()));
    return native_create(env, std::move(bufferedStream), source, preferAnimation);
}

static jobject ImageDecoder_nCreateAsset(JNIEnv* env, jobject /*clazz*/,
        jlong assetPtr, jboolean preferAnimation, jobject source) {
    Asset* asset = reinterpret_cast<Asset*>(assetPtr);
    std::unique_ptr<SkStream> stream(new AssetStreamAdaptor(asset));
    return native_create(env, std::move(stream), source, preferAnimation);
}

static jobject ImageDecoder_nCreateByteBuffer(JNIEnv* env, jobject /*clazz*/,
        jobject jbyteBuffer, jint initialPosition, jint limit,
        jboolean preferAnimation, jobject source) {
    std::unique_ptr<SkStream> stream = CreateByteBufferStreamAdaptor(env, jbyteBuffer,
                                                                     initialPosition, limit);
    if (!stream) {
        return throw_exception(env, DecodeException::kSourceMalformedData,
                               "Failed to read ByteBuffer", nullptr, source);
    }
    return native_create(env, std::move(stream), source, preferAnimation);
}

static jobject ImageDecoder_nCreateByteArray(JNIEnv* env, jobject /*clazz*/,
        jbyteArray byteArray, jint offset, jint length,
        jboolean preferAnimation, jobject source) {
    std::unique_ptr<SkStream> stream(CreateByteArrayStreamAdaptor(env, byteArray, offset, length));
    return native_create(env, std::move(stream), source, preferAnimation);
}

jint postProcessAndRelease(JNIEnv* env, jobject jimageDecoder, std::unique_ptr<Canvas> canvas) {
    jobject jcanvas = env->NewObject(gCanvas_class, gCanvas_constructorMethodID,
                                     reinterpret_cast<jlong>(canvas.get()));
    if (!jcanvas) {
        doThrowOOME(env, "Failed to create Java Canvas for PostProcess!");
        return static_cast<jint>(ImageDecoderPixelFormat::kUnknown);
    }

    // jcanvas now owns canvas.
    canvas.release();

    return env->CallIntMethod(jimageDecoder, gImageDecoder_postProcessMethodID, jcanvas);
}

static jobject ImageDecoder_nDecodeBitmap(JNIEnv* env, jobject /*clazz*/, jlong nativePtr,
                                          jobject jdecoder, jint targetWidth, jint targetHeight,
                                          jobject jsubset, jint allocator, jint flags,
                                          jlong colorSpaceHandle, jlong allocationLimit) {
    if (nativePtr == 0) {
        doThrowISE(env, "Cannot call native method nDecodeBitmap on a sandboxed ImageDecoder");
        return nullptr;
    }

    ATRACE_CALL();
    auto* decoder = reinterpret_cast<ImageDecoder*>(nativePtr);

    ftl::Flags<DecodeOptions> opts(static_cast<DecodeOptions>(flags));

    const bool requireMutable = opts.test(DecodeOptions::MutableRequired);
    const bool hasPostProcess = opts.test(DecodeOptions::HasPostProcess);
    const bool preferRamOverQuality = opts.test(DecodeOptions::PreferRamOverQuality);
    const bool requireUnpremul = opts.test(DecodeOptions::UnpremultipliedRequired);

    SkIRect subset;
    if (jsubset) {
        GraphicsJNI::jrect_to_irect(env, jsubset, &subset);
    }

    auto preppedBitmap = decoder->prepareForDecode(
                                        targetWidth, targetHeight,
                                        static_cast<ImageDecoderAllocator>(allocator),
                                        opts, allocationLimit,
                                        GraphicsJNI::getNativeColorSpace(colorSpaceHandle),
                                        jsubset ? &subset : nullptr);

    if (preppedBitmap.error.has_value()) {
        switch (*preppedBitmap.error) {
            case SandboxError::kIllegalState:
                doThrowISE(env, preppedBitmap.errorMessage.c_str());
                break;
            case SandboxError::kInputOutput:
                doThrowIOE(env, preppedBitmap.errorMessage.c_str());
                break;
            default:
                doThrowIOE(env, preppedBitmap.errorMessage.c_str());
                break;
        }
        return nullptr;
    }

    SkBitmap bm = preppedBitmap.bitmap;

    const bool isHardware =
            isHardwareConfigAllowed(decoder->getOutputInfo().colorType(),
                                    static_cast<ImageDecoderAllocator>(allocator), requireMutable);

    sk_sp<Bitmap> nativeBitmap;
    if (allocator == static_cast<jint>(ImageDecoderAllocator::kSharedMemory)) {
        nativeBitmap = Bitmap::allocateAshmemBitmap(&bm, true);
    } else {
        nativeBitmap = Bitmap::allocateHeapBitmap(&bm);
    }
    if (!nativeBitmap) {
        SkString msg;
        msg.printf("OOM allocating Bitmap with dimensions %i x %i", bm.width(), bm.height());
        doThrowOOME(env, msg.c_str());
        return nullptr;
    }

    ATRACE_FORMAT("Decoding %dx%d bitmap", bm.width(), bm.height());
    SkCodec::Result result = decoder->decode(bm.getPixels(), bm.rowBytes());
    jthrowable jexception = get_and_clear_exception(env);
    int onPartialImageError = jexception ? static_cast<int>(DecodeException::kSourceException) : 0;

    switch (result) {
        case SkCodec::kSuccess:
            // Ignore the exception, since the decode was successful anyway.
            jexception = nullptr;
            onPartialImageError = 0;
            break;
        case SkCodec::kIncompleteInput:
            if (!jexception) {
                onPartialImageError = static_cast<int>(DecodeException::kSourceIncomplete);
            }
            break;
        case SkCodec::kErrorInInput:
            if (!jexception) {
                onPartialImageError = static_cast<int>(DecodeException::kSourceMalformedData);
            }
            break;
        default:
            SkString msg;
            msg.printf("getPixels failed with error %s", SkCodec::ResultToString(result));
            doThrowIOE(env, msg.c_str());
            return nullptr;
    }

    // Only attempt to extract the gainmap if we're not post-processing, as we can't automatically
    // mimic that to the gainmap and expect it to be meaningful. And also don't extract the gainmap
    // if we're prioritizing RAM over quality, since the gainmap improves quality at the
    // cost of RAM
    if (result == SkCodec::kSuccess && !hasPostProcess && !preferRamOverQuality) {
        // The gainmap costs RAM to improve quality, so skip this if we're prioritizing RAM instead
        result = decoder->extractGainmap(
                nativeBitmap.get(),
                allocator == static_cast<jint>(ImageDecoderAllocator::kSharedMemory) ? true
                                                                                     : false);
        jexception = get_and_clear_exception(env);

        if (result != SkCodec::kSuccess) {
            if (!jexception) {
                onPartialImageError = static_cast<int>(DecodeException::kGainmapExtractionFailed);
            }
        }
    }

    if (onPartialImageError) {
        env->CallVoidMethod(jdecoder, gCallback_onPartialImageMethodID, onPartialImageError,
                jexception);
        if (env->ExceptionCheck()) {
            return nullptr;
        }
    }

    jbyteArray ninePatchChunk = nullptr;
    jobject ninePatchInsets = nullptr;

    // Ignore ninepatch when post-processing.
    if (!hasPostProcess) {
        // FIXME: Share more code with BitmapFactory.cpp.
        auto* peeker = reinterpret_cast<NinePatchPeeker*>(decoder->mPeeker.get());
        if (peeker->mPatch != nullptr) {
            size_t ninePatchArraySize = peeker->mPatch->serializedSize();
            ninePatchChunk = env->NewByteArray(ninePatchArraySize);
            if (ninePatchChunk == nullptr) {
                doThrowOOME(env, "Failed to allocate nine patch chunk.");
                return nullptr;
            }

            env->SetByteArrayRegion(ninePatchChunk, 0, peeker->mPatchSize,
                                    reinterpret_cast<jbyte*>(peeker->mPatch));
        }

        if (peeker->mHasInsets) {
            ninePatchInsets = NinePatchPeeker_createNinePatchInsets(env, *peeker, 1.0f);
            if (ninePatchInsets == nullptr) {
                doThrowOOME(env, "Failed to allocate nine patch insets.");
                return nullptr;
            }
        }
    }

    if (hasPostProcess) {
        std::unique_ptr<Canvas> canvas(Canvas::create_canvas(bm));

        jint pixelFormat = postProcessAndRelease(env, jdecoder, std::move(canvas));
        if (env->ExceptionCheck()) {
            return nullptr;
        }

        SkAlphaType newAlphaType = bm.alphaType();
        switch (static_cast<ImageDecoderPixelFormat>(pixelFormat)) {
            case ImageDecoderPixelFormat::kUnknown:
                break;
            case ImageDecoderPixelFormat::kTranslucent:
                newAlphaType = kPremul_SkAlphaType;
                break;
            case ImageDecoderPixelFormat::kOpaque:
                newAlphaType = kOpaque_SkAlphaType;
                break;
            default:
                SkString msg;
                msg.printf("invalid return from postProcess: %i", pixelFormat);
                doThrowIAE(env, msg.c_str());
                return nullptr;
        }

        if (newAlphaType != bm.alphaType()) {
            if (!bm.setAlphaType(newAlphaType)) {
                SkString msg;
                msg.printf("incompatible return from postProcess: %i", pixelFormat);
                doThrowIAE(env, msg.c_str());
                return nullptr;
            }
            nativeBitmap->setAlphaType(newAlphaType);
        }
    }

    int bitmapCreateFlags = 0x0;
    if (!requireUnpremul) {
        // Even if the image is opaque, setting this flag means that
        // if alpha is added (e.g. by PostProcess), it will be marked as
        // premultiplied.
        bitmapCreateFlags |= bitmap::kBitmapCreateFlag_Premultiplied;
    }

    if (requireMutable) {
        bitmapCreateFlags |= bitmap::kBitmapCreateFlag_Mutable;
    } else {
        if (isHardware) {
            auto srcGainmap = nativeBitmap->hasGainmap() ? nativeBitmap->gainmap() : nullptr;
            sk_sp<Bitmap> hwBitmap = createHardwareBitmap(bm, srcGainmap);
            if (hwBitmap) {
                uirenderer::logBitmapDecode(*hwBitmap);
                return bitmap::createBitmap(env, hwBitmap.release(), bitmapCreateFlags,
                                            ninePatchChunk, ninePatchInsets);
            }
            if (allocator == static_cast<jint>(ImageDecoderAllocator::kHardware)) {
                doThrowOOME(env, "failed to allocate hardware Bitmap!");
                return nullptr;
            }
            // If we failed to create a hardware bitmap, go ahead and create a
            // software one.
        }

        nativeBitmap->setImmutable();
    }

    uirenderer::logBitmapDecode(*nativeBitmap);
    return bitmap::createBitmap(env, nativeBitmap.release(), bitmapCreateFlags, ninePatchChunk,
                                ninePatchInsets);
}

static jobject ImageDecoder_nGetSampledSize(JNIEnv* env, jobject /*clazz*/, jlong nativePtr,
                                            jint sampleSize) {
    if (nativePtr == 0) {
        doThrowISE(env, "Cannot call native method nGetSampledSize on a sandboxed ImageDecoder");
        return nullptr;
    }

    auto* decoder = reinterpret_cast<ImageDecoder*>(nativePtr);
    SkISize size = decoder->getSampledDimensions(sampleSize);
    return env->NewObject(gSize_class, gSize_constructorMethodID, size.width(), size.height());
}

static void ImageDecoder_nClose(JNIEnv* env, jobject /*clazz*/, jlong nativePtr) {
    if (nativePtr == 0) {
        doThrowISE(env, "Cannot call native method nClose on a sandboxed ImageDecoder");
        return;
    }

    delete reinterpret_cast<ImageDecoder*>(nativePtr);
}

static void ImageDecoder_nSeal(JNIEnv* env, jobject /*clazz*/, jint fd) {
#ifdef __ANDROID__
    if (ashmem_set_prot_region(fd, PROT_READ) < 0) {
        ALOGE("Failed to seal ashmem: %s", strerror(errno));
    }
#endif
}

static sk_sp<Bitmap> createHardwareBitmap(const SkBitmap& skBitmap,
                                          const sp<uirenderer::Gainmap>& srcGainmap) {
    sk_sp<Bitmap> hwBitmap = Bitmap::allocateHardwareBitmap(skBitmap);
    if (!hwBitmap) {
        return nullptr;
    }

    hwBitmap->setImmutable();

    if (srcGainmap) {
        auto gm = uirenderer::Gainmap::allocateHardwareGainmap(srcGainmap);
        if (gm) {
            hwBitmap->setGainmap(std::move(gm));
        }
    }
    return hwBitmap;
}

static jobject ImageDecoder_nCreateHardwareBitmap(JNIEnv* env, jobject /*clazz*/, jobject jbitmap,
                                                  jbyteArray ninePatchChunk,
                                                  jobject ninePatchInsets) {
    android::Bitmap* bitmap = GraphicsJNI::getNativeBitmap(env, jbitmap);
    if (!bitmap) {
        return nullptr;
    }

    SkBitmap skBitmap;
    bitmap->getSkBitmap(&skBitmap);

    auto srcGainmap = bitmap->hasGainmap() ? bitmap->gainmap() : nullptr;
    sk_sp<Bitmap> hwBitmap = createHardwareBitmap(skBitmap, srcGainmap);
    if (!hwBitmap) {
        return nullptr;
    }

    return bitmap::createBitmap(env, hwBitmap.release(), bitmap::kBitmapCreateFlag_None,
                                ninePatchChunk, ninePatchInsets);
}

static jobject ImageDecoder_nCreateColorSpace(JNIEnv* env, jobject /*clazz*/, jbyteArray jdata,
                                              jint colorType) {
    jbyte* data = env->GetByteArrayElements(jdata, nullptr);
    size_t size = env->GetArrayLength(jdata);
    sk_sp<SkColorSpace> colorSpace = SkColorSpace::Deserialize(data, size);
    env->ReleaseByteArrayElements(jdata, data, JNI_ABORT);

    if (!colorSpace) {
        return nullptr;
    }

    return GraphicsJNI::getColorSpace(env, colorSpace.get(), static_cast<SkColorType>(colorType));
}

static jbyteArray ImageDecoder_nSerializeColorSpace(JNIEnv* env, jobject /*clazz*/,
                                                    jlong nativeColorSpacePtr) {
    SkColorSpace* colorSpace = reinterpret_cast<SkColorSpace*>(nativeColorSpacePtr);
    if (!colorSpace) {
        return nullptr;
    }

    auto data = colorSpace->serialize();
    if (!data) {
        return nullptr;
    }

    jbyteArray jdata = env->NewByteArray(data->size());
    if (jdata) {
        env->SetByteArrayRegion(jdata, 0, data->size(), static_cast<const jbyte*>(data->data()));
    }
    return jdata;
}

static jobject ImageDecoder_nCreateBitmapFromAshmem(JNIEnv* env, jobject /*clazz*/, jint fd,
                                                    jint width, jint height, jint colorType,
                                                    jint alphaType, jlong colorSpacePtr,
                                                    jboolean isMutable, jboolean isPremultiplied,
                                                    jbyteArray ninePatchChunk,
                                                    jobject ninePatchInsets) {
    sk_sp<SkColorSpace> colorSpace = GraphicsJNI::getNativeColorSpace(colorSpacePtr);
    SkImageInfo info = SkImageInfo::Make(width, height, static_cast<SkColorType>(colorType),
                                         static_cast<SkAlphaType>(alphaType), colorSpace);

    size_t size = info.computeMinByteSize();
    if (size == SIZE_MAX) {
        return nullptr;
    }

    int ashmemSize = ashmem_get_size_region(fd);
    if (ashmemSize < 0 || static_cast<size_t>(ashmemSize) < size) {
        ALOGE("%s: ashmem size %d is smaller than required size %zu for %dx%d bitmap",
              __func__, ashmemSize, size, info.width(), info.height());
        return nullptr;
    }

    int prot = PROT_READ;
    if (isMutable) {
        prot |= PROT_WRITE;
    }
    void* addr = mmap(NULL, size, prot, MAP_SHARED, fd, 0);
    if (addr == MAP_FAILED) {
        return nullptr;
    }

    // Bitmap::createFrom takes ownership of the FD and will close it.
    // We must dup it because the caller (Java ParcelFileDescriptor) also owns it.
    int dupFd = fcntl(fd, F_DUPFD_CLOEXEC, 0);
    if (dupFd < 0) {
        munmap(addr, size);
        return nullptr;
    }

    sk_sp<Bitmap> nativeBitmap =
            Bitmap::createFrom(info, info.minRowBytes(), dupFd, addr, size, !isMutable);
    if (!nativeBitmap) {
        close(dupFd);
        munmap(addr, size);
        return nullptr;
    }

    int flags = bitmap::kBitmapCreateFlag_None;
    if (isMutable) {
        flags |= bitmap::kBitmapCreateFlag_Mutable;
    }
    if (isPremultiplied) {
        flags |= bitmap::kBitmapCreateFlag_Premultiplied;
    }
    return bitmap::createBitmap(env, nativeBitmap.release(), flags, ninePatchChunk, ninePatchInsets,
                                -1);
}

static jboolean ImageDecoder_nIsHardwareConfigAllowed(JNIEnv* env, jobject clazz, jint colorType,
                                                      jint allocator, jboolean mutableRequired) {
    return isHardwareConfigAllowed(static_cast<SkColorType>(colorType),
                                   static_cast<ImageDecoderAllocator>(allocator), mutableRequired);
}

static jboolean ImageDecoder_nHasFP16Support(JNIEnv* env, jobject clazz) {
    return uirenderer::HardwareBitmapUploader::hasFP16Support();
}

// clang-format off
static const JNINativeMethod gImageDecoderMethods[] = {
    { "nCreate",        "(JZLandroid/graphics/ImageDecoder$Source;)Landroid/graphics/ImageDecoder;",    (void*) ImageDecoder_nCreateAsset },
    { "nCreate",        "(Ljava/nio/ByteBuffer;IIZLandroid/graphics/ImageDecoder$Source;)Landroid/graphics/ImageDecoder;", (void*) ImageDecoder_nCreateByteBuffer },
    { "nCreate",        "([BIIZLandroid/graphics/ImageDecoder$Source;)Landroid/graphics/ImageDecoder;", (void*) ImageDecoder_nCreateByteArray },
    { "nCreate",        "(Ljava/io/InputStream;[BZLandroid/graphics/ImageDecoder$Source;)Landroid/graphics/ImageDecoder;", (void*) ImageDecoder_nCreateInputStream },
    { "nCreate",        "(Ljava/io/FileDescriptor;JZLandroid/graphics/ImageDecoder$Source;)Landroid/graphics/ImageDecoder;", (void*) ImageDecoder_nCreateFd },
    { "nDecodeBitmap",  "(JLandroid/graphics/ImageDecoder;IILandroid/graphics/Rect;IIJJ)Landroid/graphics/Bitmap;",
                                                                 (void*) ImageDecoder_nDecodeBitmap },
    { "nCreateBitmapFromAshmem", "(IIIIIJZZ[BLandroid/graphics/NinePatch$InsetStruct;)Landroid/graphics/Bitmap;", (void*) ImageDecoder_nCreateBitmapFromAshmem },
    { "nCreateColorSpace", "([BI)Landroid/graphics/ColorSpace;",     (void*) ImageDecoder_nCreateColorSpace },
    { "nSerializeColorSpace", "(J)[B",                               (void*) ImageDecoder_nSerializeColorSpace },
    { "nGetSampledSize","(JI)Landroid/util/Size;",               (void*) ImageDecoder_nGetSampledSize },
    { "nClose",         "(J)V",                                  (void*) ImageDecoder_nClose},
    { "nIsP010SupportedForAV1", "()Z",                           (void*) ImageDecoder_nIsP010SupportedForAV1 },
    { "nSeal",          "(I)V",                                  (void*) ImageDecoder_nSeal},
    { "nIsHardwareConfigAllowed", "(IIZ)Z",                      (void*) ImageDecoder_nIsHardwareConfigAllowed },
    { "nHasFP16Support", "()Z",                                  (void*) ImageDecoder_nHasFP16Support },
    { "nCreateHardwareBitmap", "(Landroid/graphics/Bitmap;[BLandroid/graphics/NinePatch$InsetStruct;)Landroid/graphics/Bitmap;",
                                                                 (void*) ImageDecoder_nCreateHardwareBitmap },
};

int register_android_graphics_ImageDecoder(JNIEnv* env) {
    gImageDecoder_class = MakeGlobalRefOrDie(env, FindClassOrDie(env, "android/graphics/ImageDecoder"));
    gImageDecoder_constructorMethodID = GetMethodIDOrDie(env, gImageDecoder_class, "<init>", "(JIIZZLjava/lang/String;Landroid/graphics/ColorSpace;Landroid/graphics/Rect;)V");
    gImageDecoder_postProcessMethodID = GetMethodIDOrDie(env, gImageDecoder_class, "postProcessAndRelease", "(Landroid/graphics/Canvas;)I");

    gSize_class = MakeGlobalRefOrDie(env, FindClassOrDie(env, "android/util/Size"));
    gSize_constructorMethodID = GetMethodIDOrDie(env, gSize_class, "<init>", "(II)V");

    gRect_class = MakeGlobalRefOrDie(env, FindClassOrDie(env, "android/graphics/Rect"));
    gRect_constructorMethodID = GetMethodIDOrDie(env, gRect_class, "<init>", "(IIII)V");

    gDecodeException_class = MakeGlobalRefOrDie(env, FindClassOrDie(env, "android/graphics/ImageDecoder$DecodeException"));
    gDecodeException_constructorMethodID = GetMethodIDOrDie(env, gDecodeException_class, "<init>", "(ILjava/lang/String;Ljava/lang/Throwable;Landroid/graphics/ImageDecoder$Source;)V");

    gCallback_onPartialImageMethodID = GetMethodIDOrDie(env, gImageDecoder_class, "onPartialImage", "(ILjava/lang/Throwable;)V");

    gCanvas_class = MakeGlobalRefOrDie(env, FindClassOrDie(env, "android/graphics/Canvas"));
    gCanvas_constructorMethodID = GetMethodIDOrDie(env, gCanvas_class, "<init>", "(J)V");
    gCanvas_releaseMethodID = GetMethodIDOrDie(env, gCanvas_class, "release", "()V");

    return android::RegisterMethodsOrDie(env, "android/graphics/ImageDecoder", gImageDecoderMethods,
                                         NELEM(gImageDecoderMethods));
}
// clang-format on
