/*
 * Copyright (C) 2015 The Android Open Source Project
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
#include "Bitmap.h"

#include <android-base/file.h>
#include <utils/Trace.h>

#undef ATRACE_TAG
#define ATRACE_TAG ATRACE_TAG_GRAPHICS

#include "FeatureFlags.h"
#include "HardwareBitmapUploader.h"
#include "Properties.h"
#include "utils/Color.h"
#ifdef __ANDROID__  // Layoutlib does not support render thread
#include <private/android/AHardwareBufferHelpers.h>
#include <ui/GraphicBuffer.h>
#include <ui/GraphicBufferMapper.h>

#include "renderthread/RenderProxy.h"
#endif

#include <com_android_graphics_hwui_flags.h>

#ifndef _WIN32
#include <fcntl.h>
#include <sys/mman.h>
#include <sys/stat.h>
#include <unistd.h>
#endif

#include <cutils/ashmem.h>
#include <log/log.h>

#ifndef _WIN32
#include <binder/IServiceManager.h>
#endif

#include <Gainmap.h>
#include <SkCanvas.h>
#include <SkColor.h>
#include <SkEncodedImageFormat.h>
#include <SkHighContrastFilter.h>
#include <SkImage.h>
#include <SkImageAndroid.h>
#include <SkJpegEncoder.h>
#include <SkJpegGainmapEncoder.h>
#include <SkPixmap.h>
#include <SkRect.h>
#include <SkStream.h>
#include <SkWebpEncoder.h>

#include <atomic>
#include <format>
#include <limits>
#include <unordered_map>

#include "utils/PngEncoder.h"

namespace android {

#ifdef __ANDROID__
static uint64_t AHardwareBuffer_getAllocationSize(AHardwareBuffer* aHardwareBuffer) {
    GraphicBuffer* buffer = AHardwareBuffer_to_GraphicBuffer(aHardwareBuffer);
    auto& mapper = GraphicBufferMapper::get();
    uint64_t size = 0;
    auto err = mapper.getAllocationSize(buffer->handle, &size);
    if (err == OK) {
        if (size > 0) {
            return size;
        } else {
            ALOGW("Mapper returned size = 0 for buffer format: 0x%x size: %d x %d", buffer->format,
                  buffer->width, buffer->height);
            // Fall-through to estimate
        }
    }

    // Estimation time!
    // Stride could be = 0 if it's ill-defined (eg, compressed buffer), in which case we use the
    // width of the buffer instead
    size = std::max(buffer->width, buffer->stride) * buffer->height;
    // Require bpp to be at least 1. This is too low for many formats, but it's better than 0
    // Also while we could make increasingly better estimates, the reality is that mapper@4
    // should be common enough at this point that we won't ever hit this anyway
    size *= std::max(1u, bytesPerPixel(buffer->format));
    return size;
}
#endif

// generate an ID for this Bitmap, id is a 64-bit integer of 3 parts:
//   0000xxxxxx - the lower 6 decimal digits is a monotonically increasing number
//   000x000000 - the 7th decimal digit is the storage type (see PixelStorageType)
//   xxx0000000 - the 8th decimal digit and above is the current pid
//
//   e.g. 43231000076 - means this bitmap is the 76th bitmap created, has the
//   storage type of 'Heap', and is created in a process with pid 4323.
//
//   NOTE:
//   1) the monotonic number could increase beyond 1000,000 and wrap around, which
//   only happens when more than 1,000,000 bitmaps have been created over time.
//   This could result in two IDs being the same despite being really rare.
//   2) the IDs are intentionally represented in decimal to make it easier to
//   reason and associate with numbers shown in heap dump (mostly in decimal)
//   and PIDs shown in different tools (mostly in decimal as well).
uint64_t Bitmap::getId(PixelStorageType type) {
    static std::atomic<uint64_t> idCounter{0};
    return (idCounter.fetch_add(1) % 1000000)
        + static_cast<uint64_t>(type) * 1000000
        + static_cast<uint64_t>(getpid()) * 10000000;
}

bool Bitmap::computeAllocationSize(size_t rowBytes, int height, size_t* size) {
    return 0 <= height && height <= std::numeric_limits<size_t>::max() &&
           !__builtin_mul_overflow(rowBytes, (size_t)height, size) &&
           *size <= std::numeric_limits<int32_t>::max();
}

void Bitmap::initOoprNode() {
#ifdef __ANDROID__
    if (auto* oopr = OoprClient::getInstance()) {
        oopr->createBitmap(mId);
    }
#endif
}

typedef sk_sp<Bitmap> (*AllocPixelRef)(size_t allocSize, const SkImageInfo& info, size_t rowBytes);

static sk_sp<Bitmap> allocateBitmap(SkBitmap* bitmap, AllocPixelRef alloc) {
    const SkImageInfo& info = bitmap->info();
    if (info.colorType() == kUnknown_SkColorType) {
        LOG_ALWAYS_FATAL("unknown bitmap configuration");
        return nullptr;
    }

    size_t size;

    // we must respect the rowBytes value already set on the bitmap instead of
    // attempting to compute our own.
    const size_t rowBytes = bitmap->rowBytes();
    if (!Bitmap::computeAllocationSize(rowBytes, bitmap->height(), &size)) {
        return nullptr;
    }

    auto wrapper = alloc(size, info, rowBytes);
    if (wrapper) {
        wrapper->getSkBitmap(bitmap);
    }
    return wrapper;
}

std::string Bitmap::getAshmemId(const char* tag, uint64_t bitmapId,
                                int width, int height, size_t size) {
    if (!uirenderer::Properties::bitmapAshmemLongName) {
        return "bitmap";
    }
    static std::string sCmdline = [] {
        std::string temp;
        android::base::ReadFileToString("/proc/self/cmdline", &temp);
        return temp;
    }();
    /* counter is to ensure the uniqueness of the ashmem filename,
     * e.g. a bitmap with same mId could be sent multiple times, an
     * ashmem region is created each time
     */
    static std::atomic<uint32_t> counter{0};
    return std::format("bitmap/{}_{}_{}x{}_size-{}_id-{}_{}",
                       tag, counter.fetch_add(1), width, height, size, bitmapId, sCmdline);
}

sk_sp<Bitmap> Bitmap::allocateAshmemBitmap(SkBitmap* bitmap, bool readOnly) {
    const SkImageInfo& info = bitmap->info();
    if (info.colorType() == kUnknown_SkColorType) {
        LOG_ALWAYS_FATAL("unknown bitmap configuration");
        return nullptr;
    }

    size_t size;

    // we must respect the rowBytes value already set on the bitmap instead of
    // attempting to compute our own.
    const size_t rowBytes = bitmap->rowBytes();
    if (!Bitmap::computeAllocationSize(rowBytes, bitmap->height(), &size)) {
        return nullptr;
    }

    auto wrapper = allocateAshmemBitmap(size, info, rowBytes, readOnly);
    if (wrapper) {
        wrapper->getSkBitmap(bitmap);
    }
    return wrapper;
}

sk_sp<Bitmap> Bitmap::allocateAshmemBitmap(size_t size, const SkImageInfo& info, size_t rowBytes,
                                           bool readOnly, uint64_t sourceId) {
#ifdef __ANDROID__
    // Create new ashmem region with read/write priv
    uint64_t id = getId(PixelStorageType::Ashmem);
    auto ashmemId = getAshmemId("allocate", id, info.width(), info.height(), size);
    int fd = ashmem_create_region(ashmemId.c_str(), size);
    if (fd < 0) {
        ALOGE("ashmem_create_region failed for %s, size: %zu, error: %s", ashmemId.c_str(), size,
              strerror(errno));
        return nullptr;
    }

    void* addr = mmap(NULL, size, PROT_READ | PROT_WRITE, MAP_SHARED, fd, 0);
    if (addr == MAP_FAILED) {
        ALOGE("mmap failed for %s, size: %zu, error: %s", ashmemId.c_str(), size, strerror(errno));
        close(fd);
        return nullptr;
    }

    int prot = readOnly ? PROT_READ : (PROT_READ | PROT_WRITE);
    if (ashmem_set_prot_region(fd, prot) < 0) {
        ALOGE("ashmem_set_prot_region failed for %s, size: %zu, error: %s", ashmemId.c_str(), size,
              strerror(errno));
        munmap(addr, size);
        close(fd);
        return nullptr;
    }
    return sk_sp<Bitmap>(new Bitmap(addr, fd, size, info, rowBytes, id, sourceId));
#else
    return Bitmap::allocateHeapBitmap(size, info, rowBytes);
#endif
}

sk_sp<Bitmap> Bitmap::allocateHardwareBitmap(const SkBitmap& bitmap) {
#ifdef __ANDROID__  // Layoutlib does not support hardware acceleration
    return uirenderer::HardwareBitmapUploader::allocateHardwareBitmap(bitmap);
#else
    sk_sp<Bitmap> dest = Bitmap::allocateHeapBitmap(bitmap.info());

    // HardwareBitmapUploader::allocateHardwareBitmap(SkBitmap&) copies Bitmap contents
    // to a GL texture. To simulate this with an heap bitmap, we use memcpy.
    auto destPM = dest->getSkBitmap().pixmap();
    LOG_ALWAYS_FATAL_IF(!bitmap.pixmap().readPixels(destPM), "failed to copy pixels");

    return dest;
#endif
}

sk_sp<Bitmap> Bitmap::allocateHeapBitmap(SkBitmap* bitmap) {
    return allocateBitmap(bitmap, &Bitmap::allocateHeapBitmap);
}

sk_sp<Bitmap> Bitmap::allocateHeapBitmap(const SkImageInfo& info) {
    size_t size;
    if (!computeAllocationSize(info.minRowBytes(), info.height(), &size)) {
        LOG_ALWAYS_FATAL("trying to allocate too large bitmap");
        return nullptr;
    }
    return allocateHeapBitmap(size, info, info.minRowBytes());
}

sk_sp<Bitmap> Bitmap::allocateHeapBitmap(size_t size, const SkImageInfo& info, size_t rowBytes) {
    void* addr = calloc(size, 1);
    if (!addr) {
        return nullptr;
    }
    return sk_sp<Bitmap>(new Bitmap(addr, size, info, rowBytes));
}

sk_sp<Bitmap> Bitmap::createFrom(const SkImageInfo& info, SkPixelRef& pixelRef) {
    return sk_sp<Bitmap>(new Bitmap(pixelRef, info));
}


#ifdef __ANDROID__ // Layoutlib does not support hardware acceleration
sk_sp<Bitmap> Bitmap::createFrom(AHardwareBuffer* hardwareBuffer, sk_sp<SkColorSpace> colorSpace,
                                 BitmapPalette palette) {
    AHardwareBuffer_Desc bufferDesc;
    AHardwareBuffer_describe(hardwareBuffer, &bufferDesc);
    SkImageInfo info = uirenderer::BufferDescriptionToImageInfo(bufferDesc, colorSpace);
    return createFrom(hardwareBuffer, info, bufferDesc, palette);
}

sk_sp<Bitmap> Bitmap::createFrom(AHardwareBuffer* hardwareBuffer, SkColorType colorType,
                                 sk_sp<SkColorSpace> colorSpace, SkAlphaType alphaType,
                                 BitmapPalette palette) {
    AHardwareBuffer_Desc bufferDesc;
    AHardwareBuffer_describe(hardwareBuffer, &bufferDesc);
    SkImageInfo info = SkImageInfo::Make(bufferDesc.width, bufferDesc.height,
                                         colorType, alphaType, colorSpace);
    return createFrom(hardwareBuffer, info, bufferDesc, palette);
}

sk_sp<Bitmap> Bitmap::createFrom(AHardwareBuffer* hardwareBuffer, const SkImageInfo& info,
                                 const AHardwareBuffer_Desc& bufferDesc, BitmapPalette palette) {
    // If the stride is 0 we have to use the width as an approximation (eg, compressed buffer)
    const auto bufferStride = bufferDesc.stride > 0 ? bufferDesc.stride : bufferDesc.width;
    const size_t rowBytes = info.bytesPerPixel() * bufferStride;
    return sk_sp<Bitmap>(new Bitmap(hardwareBuffer, info, rowBytes, palette));
}
#endif

sk_sp<Bitmap> Bitmap::createFrom(const SkImageInfo& info, size_t rowBytes, int fd, void* addr,
                                 size_t size, bool readOnly, uint64_t id, uint64_t sourceId) {
#ifdef _WIN32 // ashmem not implemented on Windows
     return nullptr;
#else
    if (info.colorType() == kUnknown_SkColorType) {
        LOG_ALWAYS_FATAL("unknown bitmap configuration");
        return nullptr;
    }

    if (!addr) {
        // Map existing ashmem region if not already mapped.
        int flags = readOnly ? (PROT_READ) : (PROT_READ | PROT_WRITE);
        size = ashmem_get_size_region(fd);
        addr = mmap(NULL, size, flags, MAP_SHARED, fd, 0);
        if (addr == MAP_FAILED) {
            return nullptr;
        }
    }

    sk_sp<Bitmap> bitmap(new Bitmap(addr, fd, size, info, rowBytes, id, sourceId));
    if (readOnly) {
        bitmap->setImmutable();
    }
    return bitmap;
#endif
}

sk_sp<Bitmap> Bitmap::createFromAshmem(const SkImageInfo& info, int fd, bool readOnly) {
#ifdef _WIN32
    return nullptr;
#else
    if (fd < 0) {
        ALOGE("%s: invalid ashmem FD %d", __func__, fd);
        return nullptr;
    }

    size_t size = info.computeMinByteSize();
    if (size == SIZE_MAX || size == 0) {
        ALOGE("%s: invalid byte size %zu for %dx%d bitmap", __func__, size, info.width(),
              info.height());
        return nullptr;
    }

    int ashmemSize = ashmem_get_size_region(fd);
    if (ashmemSize < 0 || static_cast<size_t>(ashmemSize) < size) {
        ALOGE("%s: ashmem size %d is smaller than required size %zu for %dx%d bitmap",
              __func__, ashmemSize, size, info.width(), info.height());
        return nullptr;
    }

    int prot = PROT_READ;
    if (!readOnly) {
        prot |= PROT_WRITE;
    }
    void* addr = mmap(NULL, size, prot, MAP_SHARED, fd, 0);
    if (addr == MAP_FAILED) {
        ALOGE("%s: mmap failed for size %zu, fd %d: %s", __func__, size, fd, strerror(errno));
        return nullptr;
    }

    // Bitmap::createFrom takes ownership of the FD and will close it.
    int dupFd = fcntl(fd, F_DUPFD_CLOEXEC, 0);
    if (dupFd < 0) {
        ALOGE("%s: fcntl dup failed for fd %d: %s", __func__, fd, strerror(errno));
        munmap(addr, size);
        return nullptr;
    }

    sk_sp<Bitmap> nativeBitmap =
            Bitmap::createFrom(info, info.minRowBytes(), dupFd, addr, size, readOnly);
    if (!nativeBitmap) {
        ALOGE("%s: Bitmap::createFrom failed for %dx%d bitmap", __func__, info.width(),
              info.height());
        close(dupFd);
        munmap(addr, size);
        return nullptr;
    }

    return nativeBitmap;
#endif
}

void Bitmap::setColorSpace(sk_sp<SkColorSpace> colorSpace) {
    mInfo = mInfo.makeColorSpace(std::move(colorSpace));
}

static SkImageInfo validateAlpha(const SkImageInfo& info) {
    // Need to validate the alpha type to filter against the color type
    // to prevent things like a non-opaque RGB565 bitmap
    SkAlphaType alphaType;
    LOG_ALWAYS_FATAL_IF(
            !SkColorTypeValidateAlphaType(info.colorType(), info.alphaType(), &alphaType),
            "Failed to validate alpha type!");
    return info.makeAlphaType(alphaType);
}

void Bitmap::reconfigure(const SkImageInfo& newInfo, size_t rowBytes) {
    mInfo = validateAlpha(newInfo);

    // TODO: Skia intends for SkPixelRef to be immutable, but this method
    // modifies it. Find another way to support reusing the same pixel memory.
    this->android_only_reset(mInfo.width(), mInfo.height(), rowBytes);
}

Bitmap::Bitmap(void* address, size_t size, const SkImageInfo& info, size_t rowBytes)
        : SkPixelRef(info.width(), info.height(), address, rowBytes)
        , mInfo(validateAlpha(info))
        , mPixelStorageType(PixelStorageType::Heap)
        , mId(getId(mPixelStorageType))
        , mSourceId(UNDEFINED_SOURCE_ID) {
    mPixelStorage.heap.address = address;
    mPixelStorage.heap.size = size;
    traceBitmapCreate();
    initOoprNode();
}

Bitmap::Bitmap(SkPixelRef& pixelRef, const SkImageInfo& info)
        : SkPixelRef(info.width(), info.height(), pixelRef.pixels(), pixelRef.rowBytes())
        , mInfo(validateAlpha(info))
        , mPixelStorageType(PixelStorageType::WrappedPixelRef)
        , mId(getId(mPixelStorageType))
        , mSourceId(UNDEFINED_SOURCE_ID) {
    pixelRef.ref();
    mPixelStorage.wrapped.pixelRef = &pixelRef;
    traceBitmapCreate();
    initOoprNode();
}

Bitmap::Bitmap(void* address, int fd, size_t mappedSize, const SkImageInfo& info, size_t rowBytes,
               uint64_t id, uint64_t sourceId)
        : SkPixelRef(info.width(), info.height(), address, rowBytes)
        , mInfo(validateAlpha(info))
        , mPixelStorageType(PixelStorageType::Ashmem)
        , mId(id != UNDEFINED_BITMAP_ID ? id : getId(mPixelStorageType))
        , mSourceId(sourceId) {
    mPixelStorage.ashmem.address = address;
    mPixelStorage.ashmem.fd = fd;
    mPixelStorage.ashmem.size = mappedSize;
    traceBitmapCreate();
    initOoprNode();
}

#ifdef __ANDROID__ // Layoutlib does not support hardware acceleration
Bitmap::Bitmap(AHardwareBuffer* buffer, const SkImageInfo& info, size_t rowBytes,
               BitmapPalette palette)
        : SkPixelRef(info.width(), info.height(), nullptr, rowBytes)
        , mInfo(validateAlpha(info))
        , mPixelStorageType(PixelStorageType::Hardware)
        , mPalette(palette)
        , mPaletteGenerationId(getGenerationID())
        , mId(getId(mPixelStorageType)) {
    mPixelStorage.hardware.buffer = buffer;
    mPixelStorage.hardware.size = AHardwareBuffer_getAllocationSize(buffer);
    AHardwareBuffer_acquire(buffer);

    uint64_t bufferId = 0;
    if (AHardwareBuffer_getId(buffer, &bufferId) == 0) {
        mSourceId = bufferId;
    } else {
        mSourceId = UNDEFINED_SOURCE_ID;
    }

    setImmutable();  // HW bitmaps are always immutable
    mImage = SkImages::DeferredFromAHardwareBuffer(buffer, mInfo.alphaType(),
                                                   mInfo.refColorSpace());

    traceBitmapCreate();
    initOoprNode();

    if (auto* oopr = OoprClient::getInstance()) {
        oopr->registerHardwareBitmap(mId, mImage, GraphicBuffer::fromAHardwareBuffer(buffer));
    }
}
#endif

Bitmap::~Bitmap() {
#ifdef __ANDROID__
    if (auto* oopr = OoprClient::getInstance()) {
        oopr->destroyBitmap(mId);
    }
#endif

    traceBitmapDelete();
    switch (mPixelStorageType) {
        case PixelStorageType::WrappedPixelRef:
            mPixelStorage.wrapped.pixelRef->unref();
            break;
        case PixelStorageType::Ashmem:
#ifndef _WIN32 // ashmem not implemented on Windows
            munmap(mPixelStorage.ashmem.address, mPixelStorage.ashmem.size);
#endif
            close(mPixelStorage.ashmem.fd);
            break;
        case PixelStorageType::Heap:
            free(mPixelStorage.heap.address);
#ifdef __ANDROID__
            // Use a purge that will not block for a long time.
            mallopt(M_PURGE_FAST, 0);
#endif
            break;
        case PixelStorageType::Hardware:
#ifdef __ANDROID__  // Layoutlib does not support hardware acceleration
            auto buffer = mPixelStorage.hardware.buffer;
            AHardwareBuffer_release(buffer);
            mPixelStorage.hardware.buffer = nullptr;
#endif
            break;
    }
}

bool Bitmap::hasHardwareMipMap() const {
    return mHasHardwareMipMap;
}

void Bitmap::setHasHardwareMipMap(bool hasMipMap) {
    mHasHardwareMipMap = hasMipMap;
}

int Bitmap::getAshmemFd() const {
    switch (mPixelStorageType) {
        case PixelStorageType::Ashmem:
            return mPixelStorage.ashmem.fd;
        default:
            return -1;
    }
}

size_t Bitmap::getAllocationByteCount() const {
    switch (mPixelStorageType) {
        case PixelStorageType::Heap:
            return mPixelStorage.heap.size;
        case PixelStorageType::Ashmem:
            return mPixelStorage.ashmem.size;
#ifdef __ANDROID__
        case PixelStorageType::Hardware:
            return mPixelStorage.hardware.size;
#endif
        default:
            return rowBytes() * height();
    }
}

void Bitmap::reconfigure(const SkImageInfo& info) {
    reconfigure(info, info.minRowBytes());
}

void Bitmap::setAlphaType(SkAlphaType alphaType) {
    if (!SkColorTypeValidateAlphaType(info().colorType(), alphaType, &alphaType)) {
        return;
    }

    mInfo = mInfo.makeAlphaType(alphaType);
}

void Bitmap::getSkBitmap(SkBitmap* outBitmap) {
#ifdef __ANDROID__ // Layoutlib does not support hardware acceleration
    if (isHardware()) {
        outBitmap->allocPixels(mInfo);
        uirenderer::renderthread::RenderProxy::copyHWBitmapInto(this, outBitmap);
        return;
    }
#endif
    outBitmap->setInfo(mInfo, rowBytes());
    outBitmap->setPixelRef(sk_ref_sp(this), 0, 0);
}

void Bitmap::getBounds(SkRect* bounds) const {
    SkASSERT(bounds);
    bounds->setIWH(width(), height());
}

#ifdef __ANDROID__ // Layoutlib does not support hardware acceleration
AHardwareBuffer* Bitmap::hardwareBuffer() {
    if (isHardware()) {
        return mPixelStorage.hardware.buffer;
    }
    return nullptr;
}
#endif

sk_sp<SkImage> Bitmap::makeImage() {
    sk_sp<SkImage> image = mImage;
    if (!image) {
        SkASSERT(!isHardware());
        SkBitmap skiaBitmap;
        skiaBitmap.setInfo(info(), rowBytes());
        skiaBitmap.setPixelRef(sk_ref_sp(this), 0, 0);
        // Note we don't cache in this case, because the raster image holds a pointer to this Bitmap
        // internally and ~Bitmap won't be invoked.
        // TODO: refactor Bitmap to not derive from SkPixelRef, which would allow caching here.
#ifdef __ANDROID__

        if (auto* oopr = OoprClient::getInstance()) {
            image = oopr->registerHeapBitmap(mId, skiaBitmap);
        } else {
            // pinnable images are only supported with the Ganesh GPU backend compiled in.
            image = SkImages::PinnableRasterFromBitmap(skiaBitmap);
        }
#else
        image = SkImages::RasterFromBitmapNoCopy(skiaBitmap);
#endif
    }
    return image;
}

class MinMaxAverage {
public:
    void add(float sample) {
        if (mCount == 0) {
            mMin = sample;
            mMax = sample;
        } else {
            mMin = std::min(mMin, sample);
            mMax = std::max(mMax, sample);
        }
        mTotal += sample;
        mCount++;
    }

    float average() { return mTotal / mCount; }

    float min() { return mMin; }

    float max() { return mMax; }

    float delta() { return mMax - mMin; }

private:
    float mMin = 0.0f;
    float mMax = 0.0f;
    float mTotal = 0.0f;
    int mCount = 0;
};

template <int N>
class Histogram {
public:
    // Expects values between 0f and 1f
    void add(float sample) {
        if (sample >= 0.f && sample <= 1.f) {
            buckets[std::min(N - 1, static_cast<int>(sample * N))]++;
        }
    }

    int size() { return N; }

    int operator[](int i) const { return buckets[i]; }

private:
    std::array<int, N> buckets;
};

BitmapPalette Bitmap::computePalette(const SkImageInfo& info, const void* addr, size_t rowBytes) {
    ATRACE_CALL();

    SkPixmap pixmap{info, addr, rowBytes};

    // TODO: This calculation of converting to HSV & tracking min/max is probably overkill
    // Experiment with something simpler since we just want to figure out if it's "color-ful"
    // and then the average perceptual lightness.

    MinMaxAverage hue, saturation, value;
    int sampledCount = 0;
    Histogram<10> saturationHistogram;
    Histogram<10> valueHistogram;

    // Sample a grid of 100 pixels to get an overall estimation of the colors in play
    const int x_step = std::max(1, pixmap.width() / 10);
    const int y_step = std::max(1, pixmap.height() / 10);
    for (int x = 0; x < pixmap.width(); x += x_step) {
        for (int y = 0; y < pixmap.height(); y += y_step) {
            SkColor color = pixmap.getColor(x, y);
            if (!info.isOpaque() && SkColorGetA(color) < 75) {
                continue;
            }

            sampledCount++;
            float hsv[3];
            SkColorToHSV(color, hsv);
            hue.add(hsv[0]);
            float s = hsv[1];
            saturation.add(s);
            saturationHistogram.add(s);
            float val = hsv[2];
            value.add(val);
            valueHistogram.add(val);
        }
    }

    // TODO: Tune the coverage threshold
    if (sampledCount < 5) {
        ALOGV("Not enough samples, only found %d for image sized %dx%d, format = %d, alpha = %d",
              sampledCount, info.width(), info.height(), (int)info.colorType(),
              (int)info.alphaType());
        return BitmapPalette::Unknown;
    }

    ALOGV("samples = %d, hue [min = %f, max = %f, avg = %f]; saturation [min = %f, max = %f, avg = "
          "%f] %d x %d",
          sampledCount, hue.min(), hue.max(), hue.average(), saturation.min(), saturation.max(),
          saturation.average(), info.width(), info.height());

    // The following palettes only apply when the app is applying Force Invert and are not
    // used by classic Force Dark.
    // TODO: b/411725862 - Improve the barcode heuristic by incorporating actual barcode specs
    if (sampledCount > 80) {
        // The image should be majority pure black and white, but not entirely one color.
        int expectedBlackAndWhiteSamples = sampledCount * 0.9;
        int expectedBlackOrWhiteSamples = sampledCount * 0.25;
        int blackSamples = valueHistogram[0];
        int whiteSamples = valueHistogram[valueHistogram.size() - 1];
        if (blackSamples + whiteSamples >= expectedBlackAndWhiteSamples &&
            blackSamples >= expectedBlackOrWhiteSamples &&
            whiteSamples >= expectedBlackOrWhiteSamples) {
            return BitmapPalette::Barcode;
        }
    }

    // Identify if the image is grayscale by checking if most samples have low saturation,
    // but it is not purely black or purely white.
    int expectedGrayScaleSamples = sampledCount * 0.9;
    int graySamples = saturationHistogram[0];
    if (graySamples > expectedGrayScaleSamples && value.delta() > 0.05f) {
        return BitmapPalette::GrayScale;
    }

    if (saturation.delta() > 0.1f ||
        (hue.delta() > 20 && saturation.average() > 0.2f && value.average() < 0.9f)) {
        return BitmapPalette::Colorful;
    }

    if (hue.delta() <= 20 && saturation.delta() <= .1f) {
        if (value.average() >= .5f) {
            return BitmapPalette::Light;
        } else {
            return BitmapPalette::Dark;
        }
    }
    return BitmapPalette::Unknown;
}

bool Bitmap::compress(JavaCompressFormat format, int32_t quality, SkWStream* stream) {
    if (hasGainmap()) {
        SkBitmap baseBitmap = getSkBitmap();
        SkBitmap gainmapBitmap = gainmap()->bitmap->getSkBitmap();
        if (gainmapBitmap.colorType() == SkColorType::kAlpha_8_SkColorType) {
            SkBitmap greyGainmap;
            auto greyInfo = gainmapBitmap.info().makeColorType(SkColorType::kGray_8_SkColorType);
            greyGainmap.setInfo(greyInfo, gainmapBitmap.rowBytes());
            greyGainmap.setPixelRef(sk_ref_sp(gainmapBitmap.pixelRef()), 0, 0);
            gainmapBitmap = std::move(greyGainmap);
        }
        switch (format) {
            case JavaCompressFormat::Jpeg: {
                SkJpegEncoder::Options options{.fQuality = quality};
                return SkJpegGainmapEncoder::EncodeHDRGM(stream, baseBitmap.pixmap(), options,
                                                         gainmapBitmap.pixmap(), options,
                                                         gainmap()->info);
            }
            case JavaCompressFormat::Png: {
                SkGainmapInfo info = gainmap()->info;
                SkPngEncoder::Options options{.fGainmap = &gainmapBitmap.pixmap(),
                                              .fGainmapInfo = &info};
                return android::uirenderer::EncodePng(stream, baseBitmap.pixmap(), options);
            }
            default:
                ALOGI("Format: %d doesn't support gainmap compression!", format);
        }
    }
    SkBitmap skbitmap;
    getSkBitmap(&skbitmap);
    return compress(skbitmap, format, quality, stream);
}

bool Bitmap::compress(const SkBitmap& bitmap, JavaCompressFormat format,
                      int32_t quality, SkWStream* stream) {
    if (bitmap.colorType() == kAlpha_8_SkColorType) {
        // None of the JavaCompressFormats have a sensible way to compress an
        // ALPHA_8 Bitmap. SkPngEncoder will compress one, but it uses a non-
        // standard format that most decoders do not understand, so this is
        // likely not useful.
        return false;
    }

    switch (format) {
        case JavaCompressFormat::Jpeg: {
            SkJpegEncoder::Options options;
            options.fQuality = quality;
            return SkJpegEncoder::Encode(stream, bitmap.pixmap(), options);
        }
        case JavaCompressFormat::Png:
            return android::uirenderer::EncodePng(stream, bitmap.pixmap(), {});
        case JavaCompressFormat::Webp: {
            SkWebpEncoder::Options options;
            if (quality >= 100) {
                options.fCompression = SkWebpEncoder::Compression::kLossless;
                options.fQuality = 75; // This is effort to compress
            } else {
                options.fCompression = SkWebpEncoder::Compression::kLossy;
                options.fQuality = quality;
            }
            return SkWebpEncoder::Encode(stream, bitmap.pixmap(), options);
        }
        case JavaCompressFormat::WebpLossy:
        case JavaCompressFormat::WebpLossless: {
            SkWebpEncoder::Options options;
            options.fQuality = quality;
            options.fCompression = format == JavaCompressFormat::WebpLossy ?
                    SkWebpEncoder::Compression::kLossy : SkWebpEncoder::Compression::kLossless;
            return SkWebpEncoder::Encode(stream, bitmap.pixmap(), options);
        }
    }
}

sp<uirenderer::Gainmap> Bitmap::gainmap() const {
    LOG_ALWAYS_FATAL_IF(!hasGainmap(), "Bitmap doesn't have a gainmap");
    return mGainmap;
}

void Bitmap::setGainmap(sp<uirenderer::Gainmap>&& gainmap) {
    mGainmap = std::move(gainmap);
}

std::mutex Bitmap::mLock{};

size_t Bitmap::mTotalBitmapBytes = 0;
size_t Bitmap::mTotalBitmapCount = 0;
/**
 * Tracks the number of Bitmap instances in this process that share the same global ID.
 * This is used to deduplicate ATRACE and Perfetto counter metrics for shared ashmem
 * or hardware bitmaps.
 */
static std::unordered_map<uint64_t, int> sSharedIdCount;

static bool perfettoDedupeEnabled() {
    using namespace com::android::graphics::hwui::flags;
    static bool enabled = perfetto_tracking_dedupe_ashmem_bitmaps_v2();
    return enabled;
}

void Bitmap::traceBitmapCreate() {
    uint64_t id = getSharedId();
    size_t bytes = getAllocationByteCount();
    std::lock_guard lock{mLock};

    if (perfettoDedupeEnabled()) {
        bool isShared = mPixelStorageType == PixelStorageType::Ashmem ||
                        mPixelStorageType == PixelStorageType::Hardware;

        if (isShared) {
            if (++sSharedIdCount[id] > 1) {
                return;
            }
        }
    }

    mTotalBitmapBytes += bytes;
    mTotalBitmapCount++;
    if (ATRACE_ENABLED()) {
        ATRACE_INT64("Bitmap Memory", mTotalBitmapBytes);
        ATRACE_INT64("Bitmap Count", mTotalBitmapCount);
    }
}

void Bitmap::traceBitmapDelete() {
    uint64_t id = getSharedId();
    size_t bytes = getAllocationByteCount();
    std::lock_guard lock{mLock};

    if (perfettoDedupeEnabled()) {
        bool isShared = mPixelStorageType == PixelStorageType::Ashmem ||
                        mPixelStorageType == PixelStorageType::Hardware;

        if (isShared) {
            auto it = sSharedIdCount.find(id);
            if (it != sSharedIdCount.end()) {
                if (--it->second > 0) {
                    return;
                }
                sSharedIdCount.erase(it);
            }
        }
    }

    mTotalBitmapBytes -= bytes;
    mTotalBitmapCount--;
    if (ATRACE_ENABLED()) {
        ATRACE_INT64("Bitmap Memory", mTotalBitmapBytes);
        ATRACE_INT64("Bitmap Count", mTotalBitmapCount);
    }
}

}  // namespace android
