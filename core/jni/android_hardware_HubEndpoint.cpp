/*
 * Copyright (C) 2025 The Android Open Source Project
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

#define LOG_TAG "HubEndpointJNI"

#include <android/looper.h>
#include <linux/dma-buf.h>
#include <nativehelper/JNIHelp.h>
#include <sys/ioctl.h>
#include <unistd.h>

#include <cinttypes>
#include <cstdio>
#include <limits>
#include <map>
#include <memory>
#include <optional>
#include <set>
#include <string>
#include <type_traits>
#include <variant>
#include <vector>

#include "android_os_MessageQueue.h"
#include "core_jni_helpers.h"
#include "data_flow/data_flow_allocator.h"
#include "data_flow/host/notification_manager.h"
#include "data_flow/host/region_manager.h"
#include "data_flow/host/remote_consumer.h"
#include "data_flow/untyped_queue.h"
#include "jni.h"
#include "pw_allocator/libc_allocator.h"
#include "pw_bytes/span.h"
#include "pw_function/function.h"
#include "utils/Log.h"

using namespace android;
using ::aidl::android::hardware::contexthub::DataFlowAlertFds;
using ::aidl::android::hardware::contexthub::DataFlowId;
using ::aidl::android::hardware::contexthub::DataFlowSinkContext;
using ::aidl::android::hardware::contexthub::EndpointId;
using ::aidl::android::hardware::contexthub::SharedDataRegion;
using android::contexthub::data_flow::AllocatorRegion;
using android::contexthub::data_flow::ConsumerManager;
using android::contexthub::data_flow::ConsumerPolicyBuilder;
using android::contexthub::data_flow::createRemoteConsumer;
using android::contexthub::data_flow::DataFlowAllocator;
using android::contexthub::data_flow::DataNotifier;
using android::contexthub::data_flow::MemoryAccess;
using android::contexthub::data_flow::NotificationManager;
using android::contexthub::data_flow::NotificationPolicy;
using android::contexthub::data_flow::queueLayout;
using android::contexthub::data_flow::RegionManager;
using android::contexthub::data_flow::RemoteEndpointId;
using android::contexthub::data_flow::RemoteNotifyArgs;
using android::contexthub::data_flow::UntypedConsumer;
using android::contexthub::data_flow::UntypedProducer;
using android::contexthub::data_flow::VariableDataConsumer;
using android::contexthub::data_flow::VariableDataProducer;
using android::contexthub::data_flow::internal::BlockHeader;
using android::contexthub::data_flow::internal::VariableDataBlockHeader;

class HostMemoryAccess : public MemoryAccess {
public:
    explicit HostMemoryAccess(ndk::ScopedFileDescriptor primaryRegionFd)
          : mPrimaryRegionFd(std::move(primaryRegionFd)) {}

    void addMetadataFd(int metadataRegionId, ndk::ScopedFileDescriptor metadataFd) {
        std::lock_guard lock(mMutex);
        auto it = mMetadataFds.find(metadataRegionId);
        if (it != mMetadataFds.end()) {
            it->second.refCount++;
        } else {
            mMetadataFds.emplace(metadataRegionId,
                                 MetadataFdEntry{.fd = std::move(metadataFd), .refCount = 1});
        }
    }

    void removeMetadataFd(int metadataRegionId) {
        std::lock_guard lock(mMutex);
        auto it = mMetadataFds.find(metadataRegionId);
        if (it != mMetadataFds.end()) {
            if (--it->second.refCount == 0) {
                mMetadataFds.erase(it);
            }
        }
    }

    int getMetadataFd(int metadataRegionId) const {
        std::lock_guard lock(mMutex);
        auto it = mMetadataFds.find(metadataRegionId);
        if (it != mMetadataFds.end()) {
            return it->second.fd.get();
        }
        return -1;
    }

    void acquire() override {
        int pFd = mPrimaryRegionFd.get();
        if (pFd >= 0 && TEMP_FAILURE_RETRY(ioctl(pFd, DMA_BUF_IOCTL_SYNC, &kSyncAcquire)) < 0) {
            ALOGE("HostMemoryAccess::acquire: DMA_BUF_IOCTL_SYNC failed for primary "
                  "regionFd %d: %s",
                  pFd, strerror(errno));
        }

        std::lock_guard lock(mMutex);
        for (const auto& [id, entry] : mMetadataFds) {
            int mFd = entry.fd.get();
            if (mFd >= 0 && mFd != pFd) {
                if (TEMP_FAILURE_RETRY(ioctl(mFd, DMA_BUF_IOCTL_SYNC, &kSyncAcquire)) < 0) {
                    ALOGE("HostMemoryAccess::acquire: DMA_BUF_IOCTL_SYNC failed for metadataFd %d "
                          "(regionId=%d): %s",
                          mFd, id, strerror(errno));
                }
            }
        }
    }

    void release() override {
        int pFd = mPrimaryRegionFd.get();
        if (pFd >= 0 && TEMP_FAILURE_RETRY(ioctl(pFd, DMA_BUF_IOCTL_SYNC, &kSyncRelease)) < 0) {
            ALOGE("HostMemoryAccess::release: DMA_BUF_IOCTL_SYNC failed for primary "
                  "regionFd %d: %s",
                  pFd, strerror(errno));
        }

        std::lock_guard lock(mMutex);
        for (const auto& [id, entry] : mMetadataFds) {
            int mFd = entry.fd.get();
            if (mFd >= 0 && mFd != pFd) {
                if (TEMP_FAILURE_RETRY(ioctl(mFd, DMA_BUF_IOCTL_SYNC, &kSyncRelease)) < 0) {
                    ALOGE("HostMemoryAccess::release: DMA_BUF_IOCTL_SYNC failed for metadataFd %d "
                          "(regionId=%d): %s",
                          mFd, id, strerror(errno));
                }
            }
        }
    }

private:
    struct MetadataFdEntry {
        ndk::ScopedFileDescriptor fd;
        size_t refCount = 0;
    };

    static constexpr struct dma_buf_sync kSyncAcquire{
            .flags = DMA_BUF_SYNC_RW | DMA_BUF_SYNC_START};
    static constexpr struct dma_buf_sync kSyncRelease{
            .flags = DMA_BUF_SYNC_RW | DMA_BUF_SYNC_END};

    ndk::ScopedFileDescriptor mPrimaryRegionFd;
    mutable std::mutex mMutex;
    std::map<int, MetadataFdEntry> mMetadataFds;
};

static JavaVM* gVm = nullptr;

#define RETURN_ON_FALSE(condition, retval, errorString) \
    if (!(condition)) {                                 \
        ALOGE("%s", errorString);                       \
        return retval;                                  \
    }

/** Rounds up the given value to the nearest multiple of the given power of 2. */
template <typename T, typename U>
constexpr T roundUpToMultiple(T value, U powerOf2) {
    T kUnalignedBits = static_cast<T>(powerOf2) - 1;
    if (std::numeric_limits<T>::max() - kUnalignedBits < value) {
        return value;
    }
    return (value + kUnalignedBits) & ~kUnalignedBits;
}

/**
 * Logs error and throws exception to notify the Java layer that the sink should
 * be closed.
 */
static void handleSinkDisconnected(JNIEnv* env, DataFlowId dataFlowId, const char* method,
                                   pw::Status status) {
    ALOGE("%s: data flow (%" PRIx64 ", %" PRIx32 ") not accessible with %s", method,
          dataFlowId.hubId, dataFlowId.id, status.str());
    jclass exception = env->FindClass("java/util/concurrent/CancellationException");
    if (exception != nullptr) {
        env->ThrowNew(exception, "sink no longer valid");
    }
}

/**
 * Loops on a sink operation as long as the operation fails with an error
 * indicating overwrite.
 */
template <typename Fn>
auto executeSinkOpWithRetry(JNIEnv* env, DataFlowId dataFlowId, const char* methodName, Fn&& fn) {
    bool logged = false;
    while (true) {
        auto result = fn();
        pw::Status status;
        if constexpr (std::is_same_v<decltype(result), pw::Status>) {
            status = result;
        } else {
            status = result.status();
        }
        if (status.IsDataLoss()) {
            if (!logged) {
                ALOGW("%s: Sink overwritten for data flow (%" PRIx64 ", %" PRIx32 "), retrying",
                      methodName, dataFlowId.hubId, dataFlowId.id);
                logged = true;
            }
            continue;
        } else if (status.IsAborted() || status.IsInternal()) {
            handleSinkDisconnected(env, dataFlowId, methodName, status);
        } else if (!status.ok()) {
            ALOGE("%s: Failed sink op for data flow (%" PRIx64 ", %" PRIx32 ") with %s", methodName,
                  dataFlowId.hubId, dataFlowId.id, status.str());
        }
        return result;
    }
}

class SourceWrapper {
public:
    SourceWrapper(std::variant<UntypedProducer, VariableDataProducer>&& producer,
                  AllocatorRegion allocator,
                  NotificationManager::NotificationDataHandle notificationDataHandle,
                  std::unique_ptr<HostMemoryAccess> memAccess)
          : mProducer(std::move(producer)),
            mAllocator(allocator),
            mNotificationDataHandle(notificationDataHandle),
            mMemAccess(std::move(memAccess)) {}

    SourceWrapper(SourceWrapper&& other)
          : mProducer(std::move(other.mProducer)),
            mAllocator(other.mAllocator),
            mNotificationDataHandle(other.mNotificationDataHandle),
            mOffloadSinks(std::move(other.mOffloadSinks)),
            mMemAccess(std::move(other.mMemAccess)) {}

    std::variant<UntypedProducer, VariableDataProducer>& getProducer() {
        return *mProducer;
    }

    AllocatorRegion* getAllocator() {
        return &mAllocator;
    }

    NotificationManager::NotificationDataHandle getNotificationDataHandle() {
        return mNotificationDataHandle;
    }

    std::optional<DataFlowId> getDataFlowId() {
        return mDataFlowId;
    }
    void setDataFlowId(DataFlowId dataFlowId) {
        mDataFlowId = dataFlowId;
    }

    const std::map<EndpointId, int>& getOffloadSinks() const {
        return mOffloadSinks;
    }

    void addOffloadSink(EndpointId endpointId, int metadataRegionId = -1) {
        mOffloadSinks[endpointId] = metadataRegionId;
    }

    int removeOffloadSink(EndpointId endpointId) {
        auto it = mOffloadSinks.find(endpointId);
        if (it != mOffloadSinks.end()) {
            int metadataRegionId = it->second;
            mOffloadSinks.erase(it);
            return metadataRegionId;
        }
        return -1;
    }

    HostMemoryAccess* getMemoryAccess() {
        return mMemAccess.get();
    }

    void reset() {
        mProducer.reset();
    }

private:
    std::optional<std::variant<UntypedProducer, VariableDataProducer>> mProducer;
    AllocatorRegion mAllocator;
    NotificationManager::NotificationDataHandle mNotificationDataHandle;
    std::optional<DataFlowId> mDataFlowId;

    std::map<EndpointId, int> mOffloadSinks;
    std::unique_ptr<HostMemoryAccess> mMemAccess;
};

class SinkWrapper {
public:
    SinkWrapper(std::variant<UntypedConsumer, VariableDataConsumer>&& consumer,
                DataFlowId dataFlowId, EndpointId sourceId,
                std::unique_ptr<HostMemoryAccess> memAccess)
          : mConsumer(std::move(consumer)),
            mDataFlowId(dataFlowId),
            mSourceId(sourceId),
            mMemAccess(std::move(memAccess)) {}

    SinkWrapper(SinkWrapper&& other)
          : mConsumer(std::move(other.mConsumer)),
            mDataFlowId(other.mDataFlowId),
            mSourceId(other.mSourceId),
            mMemAccess(std::move(other.mMemAccess)) {}

    std::variant<UntypedConsumer, VariableDataConsumer>& getConsumer() {
        return mConsumer;
    }

    DataFlowId getDataFlowId() {
        return mDataFlowId;
    }

    EndpointId getSourceId() {
        return mSourceId;
    }

    HostMemoryAccess* getMemoryAccess() {
        return mMemAccess.get();
    }

    ~SinkWrapper() {
        if (mConsumer.index() == 0) {
            std::get<UntypedConsumer>(mConsumer).disable();
        } else {
            std::get<VariableDataConsumer>(mConsumer).disable();
        }
    }

private:
    std::variant<UntypedConsumer, VariableDataConsumer> mConsumer;
    DataFlowId mDataFlowId;
    EndpointId mSourceId;
    std::unique_ptr<HostMemoryAccess> mMemAccess;
};

class HubEndpointResource {
public:
    class EpollWaiter : public NotificationManager::EpollWaiter {
    public:
        EpollWaiter(HubEndpointResource* resource) : mResource(resource) {}
        void addFd(int fd) override {
            ALOGI("EpollWaiter::addFd: fd=%d", fd);
            auto fn = [](int fd, int events, void* data) -> int {
                ALOGI("Looper cb called: fd=%d events=%d data=%p", fd, events, data);
                static_cast<EpollWaiter*>(data)->handleNotification(fd, /* error= */ false);
                return 1;
            };
            mResource->mMessageQueue->getLooper()->addFd(fd, fd, ALOOPER_EVENT_INPUT, fn,
                                                         /* data= */ this);
        }

        void removeFd(int fd) override {
            ALOGI("EpollWaiter::removeFd: fd=%d", fd);
            mResource->mMessageQueue->getLooper()->removeFd(fd);
        }

    private:
        HubEndpointResource* mResource;
    };

    HubEndpointResource(sp<MessageQueue> messageQueue, jobject callbackObject, jlong hubId,
                        jlong endpointId)
          : mMessageQueue(messageQueue),
            mCallbackObject(callbackObject),
            mEndpointId({.id = endpointId, .hubId = hubId}) {
        auto waiter = std::make_unique<EpollWaiter>(this);
        auto notificationCb = [this](DataFlowId id, bool waking) {
            ALOGI("NotificationCallback: hub id=0x%" PRIx64 " id=%" PRIu32 " waking=%d", id.hubId,
                  id.id, waking);
            JNIEnv* env = GetOrAttachJNIEnvironment(gVm, JNI_VERSION_1_6);
            if (env == nullptr) {
                ALOGE("Failed to get JNIEnv");
                return;
            }

            // TODO(b/460528144): Cache the jclass/jmethodId
            jclass callbackClass = env->GetObjectClass(mCallbackObject);
            jmethodID methodId =
                    env->GetMethodID(callbackClass, "onNotificationCallback", "(JIZ)V");
            env->CallVoidMethod(mCallbackObject, methodId, id.hubId, id.id, waking);
            env->DeleteLocalRef(callbackClass);
        };
        mNotificationManager =
                NotificationManager::create(std::move(waiter), notificationCb, mEndpointId);
    }

    ~HubEndpointResource() {
        for (auto& [regionId, sourceWrapper] : mRegionIdToSource) {
            removeSourceWrapper(regionId, &sourceWrapper);
        }

        for (auto& [dataFlowId, sinkWrapper] : mDataFlowIdToSink) {
            removeSinkWrapper(dataFlowId, sinkWrapper.get());
        }
    }

    sp<MessageQueue> getMessageQueue() {
        return mMessageQueue;
    }

    jobject getCallbackObject() {
        return mCallbackObject;
    }

    EndpointId getEndpointId() {
        return mEndpointId;
    }

    long getHubId() {
        return mEndpointId.hubId;
    }

    RegionManager* getRegionManager() {
        return &mRegionManager;
    }

    NotificationManager* getNotificationManager() {
        return mNotificationManager.get();
    }

    DataNotifier& getNotifier() {
        return mNotifier;
    }

    SourceWrapper* getSourceWrapper(int regionId) {
        auto it = mRegionIdToSource.find(regionId);
        if (it == mRegionIdToSource.end()) {
            return nullptr;
        }
        return &it->second;
    }

    void addOffloadSinkRef(EndpointId sinkId) {
        mOffloadSinkRefCounts[sinkId]++;
    }

    // Decrements the reference count and returns true if this was the last reference.
    bool removeOffloadSinkRef(EndpointId sinkId) {
        auto it = mOffloadSinkRefCounts.find(sinkId);
        if (it != mOffloadSinkRefCounts.end()) {
            if (--it->second == 0) {
                mOffloadSinkRefCounts.erase(it);
                return true;
            }
        }
        return false;
    }

    void removeSourceWrapper(int regionId, SourceWrapper* sourceWrapper = nullptr,
                             bool doErase = false) {
        if (sourceWrapper == nullptr) {
            sourceWrapper = getSourceWrapper(regionId);
            if (sourceWrapper == nullptr) {
                ALOGE("removeSourceWrapper: sourceWrapper is null, regionId=%d", regionId);
                return;
            }
        }

        // Clean up any offload sinks registered to this source wrapper.
        for (const auto& [sinkId, metadataRegionId] : sourceWrapper->getOffloadSinks()) {
            if (metadataRegionId != -1) {
                sourceWrapper->getMemoryAccess()->removeMetadataFd(metadataRegionId);
            }
            if (removeOffloadSinkRef(sinkId)) {
                mRegionManager.pruneOffloadConsumer(sinkId);
                mNotificationManager->removeOffloadConsumer(sinkId);
            }
        }

        auto dataFlowId = sourceWrapper->getDataFlowId();
        size_t regionRefCnt = 0;
        if (dataFlowId.has_value()) {
            pw::Status status =
                    mNotificationManager->removeHostProducerDataFlow(dataFlowId.value().id);
            if (!status.ok()) {
                ALOGE("removeHostProducerDataFlow: status=%s", status.str());
            }
            // Destroy the producer to ensure that any resources are released (including sink
            // descriptors) before any shared memory region allocators are destroyed and the regions
            // are unmapped.
            // NOTE: We could ideally call stop() on the producer, then wait for the consumers to
            // gracefully exist, however that is not strictly necessary.
            sourceWrapper->reset();
            auto result = mRegionManager.unlinkHostProducerDataFlow(dataFlowId.value().id);
            if (!result.ok()) {
                ALOGE("unlinkHostProducerDataFlow: status=%s", status.str());
            }
            regionRefCnt = result.value();
        }

        if (doErase) {
            mRegionIdToSource.erase(regionId);
        }

        if (regionRefCnt == 0) {
            pw::Status status = mRegionManager.unmapHostProducerRegion(regionId);
            if (!status.ok()) {
                ALOGE("unmapHostProducerRegion: regionId=%d, status=%s", regionId, status.str());
            }
        }
    }

    void addSourceWrapper(int regionId, SourceWrapper&& sourceWrapper) {
        mRegionIdToSource.emplace(regionId, std::move(sourceWrapper));
    }

    SinkWrapper* getSinkWrapperFromDataFlowId(DataFlowId dataFlowId) {
        auto it = mDataFlowIdToSink.find(dataFlowId);
        if (it == mDataFlowIdToSink.end()) {
            return nullptr;
        }
        return it->second.get();
    }

    SinkWrapper* getSinkWrapperFromSourceId(EndpointId sourceId) {
        auto it = mSourceIdToSink.find(sourceId);
        if (it == mSourceIdToSink.end()) {
            return nullptr;
        }
        return it->second;
    }

    void removeSinkWrapper(DataFlowId dataFlowId, SinkWrapper* sinkWrapper = nullptr,
                           bool doErase = false) {
        if (sinkWrapper == nullptr) {
            sinkWrapper = getSinkWrapperFromDataFlowId(dataFlowId);
            if (sinkWrapper == nullptr) {
                ALOGE("removeSinkWrapper: sinkWrapper is null, dataFlowHubId=%" PRId64
                      ", dataFlowId=%d",
                      dataFlowId.hubId, dataFlowId.id);
                return;
            }
        }

        pw::Status status = mNotificationManager->disableHostConsumer(dataFlowId);
        if (!status.ok()) {
            ALOGE("disableHostConsumer: dataFlowId.hubId=%" PRId64 ", dataFlowId.id=%d, status=%s",
                  dataFlowId.hubId, dataFlowId.id, status.str());
        }

        // Disable the consumer instance to ensure that it doesn't access shared memory after it
        // is unmapped.
        std::visit([](auto& consumer) { consumer.disable(); }, sinkWrapper->getConsumer());

        if (doErase) {
            // NOTE: This points into mDataFlowIdToSink, so erase it first.
            mSourceIdToSink.erase(sinkWrapper->getSourceId());
            mDataFlowIdToSink.erase(dataFlowId);
        }

        status = mRegionManager.unlinkHostConsumerDataFlow(dataFlowId);
        if (!status.ok()) {
            ALOGE("unlinkHostConsumerDataFlow: dataFlowId.hubId=%" PRId64
                  ", dataFlowId.id=%d, status=%s",
                  dataFlowId.hubId, dataFlowId.id, status.str());
        }
    }

    void addSinkWrapper(DataFlowId dataFlowId, EndpointId sourceId,
                        std::unique_ptr<SinkWrapper> sinkWrapper) {
        auto sinkPtr = sinkWrapper.get();
        mDataFlowIdToSink.emplace(dataFlowId, std::move(sinkWrapper));
        mSourceIdToSink.emplace(sourceId, sinkPtr);
    }

    void notifyOffloadConsumer(const RemoteEndpointId& id, bool waking) {
        EndpointId endpointId{.id = id.aidlId.endpointId, .hubId = id.aidlId.hubId};
        auto status = mNotificationManager->notifyOffloadConsumer(endpointId, waking);
        if (!status.ok()) {
            ALOGE("notifyOffloadConsumer: status=%d", status.code());
        }
    }

    void notifyOffloadProducer(const RemoteEndpointId& id, bool waking) {
        EndpointId endpointId{.id = id.aidlId.endpointId, .hubId = id.aidlId.hubId};
        auto* sinkWrapper = getSinkWrapperFromSourceId(endpointId);
        if (sinkWrapper == nullptr) {
            ALOGW("notifyOffloadProducer: couldn't find sink wrapper");
            return;
        }
        auto status = mNotificationManager->notifyOffloadProducer(sinkWrapper->getDataFlowId(),
                                                                  waking);
        if (!status.ok()) {
            ALOGE("notifyOffloadProducer: status=%d", status.code());
        }
    }

private:
    sp<MessageQueue> mMessageQueue;
    jobject mCallbackObject;
    EndpointId mEndpointId;
    RegionManager mRegionManager;
    std::shared_ptr<NotificationManager> mNotificationManager;
    DataNotifier mNotifier;

    std::map<int, SourceWrapper> mRegionIdToSource;
    std::map<DataFlowId, std::unique_ptr<SinkWrapper>> mDataFlowIdToSink;
    // NOTE: This points into mDataFlowIdToSink.
    std::map<EndpointId, SinkWrapper*> mSourceIdToSink;
    std::map<EndpointId, size_t> mOffloadSinkRefCounts;
};

static jlong android_hardware_HubEndpoint_init(JNIEnv* env, jobject /* thiz */, jobject queueObject,
                                               jobject callbackObject, jlong hubId,
                                               jlong endpointId) {
    HubEndpointResource* resource =
            new HubEndpointResource(android_os_MessageQueue_getMessageQueue(env, queueObject),
                                    env->NewGlobalRef(callbackObject), hubId, endpointId);
    return reinterpret_cast<jlong>(resource);
}

static jintArray android_hardware_HubEndpoint_createDataFlowInfo(
        JNIEnv* env, jobject /* thiz */, jlong handle, jint regionId, jlong regionSize,
        jint regionFd, jint elementSize, jint alignment, jint blockCapacity, jint minBlockCount,
        jint maxBlockCount) {
    // Take ownership of the region fd. It will be automatically closed on error.
    ndk::ScopedFileDescriptor scopedRegionFd(regionFd);

    RETURN_ON_FALSE(minBlockCount > 0, nullptr, "minBlockCount <= 0");
    RETURN_ON_FALSE(maxBlockCount >= minBlockCount, nullptr,
                    "maxBlockCount < minBlockCount");

    HubEndpointResource* resource = reinterpret_cast<HubEndpointResource*>(handle);
    RETURN_ON_FALSE(resource != nullptr, nullptr, "Invalid handle");

    bool isFixedSize = elementSize > 0;

    // Create output array
    jintArray javaArray = env->NewIntArray(4);
    RETURN_ON_FALSE(javaArray != nullptr, nullptr, "Failed to create int array");

    auto memAccess = std::make_unique<HostMemoryAccess>(scopedRegionFd.dup());

    // Map the shared data region.
    SharedDataRegion region = {};
    region.id = regionId;
    // Since allocations will likely use full pages, round up to the nearest page size.
    region.sizeBytes = roundUpToMultiple(regionSize, getpagesize());
    region.sharedMemory = std::move(scopedRegionFd);
    auto alloc = resource->getRegionManager()->mapHostProducerRegion(std::move(region));
    RETURN_ON_FALSE(alloc.ok(), nullptr,
                    (std::string("Failed to map producer region: ") + alloc.status().str())
                            .c_str());

    EndpointId endpointId = resource->getEndpointId();
    RemoteNotifyArgs args = {.fn = pw::bind_member<&HubEndpointResource::notifyOffloadConsumer>(
                                     resource),
                             .id = {.aidlId = {.hubId = endpointId.hubId,
                                                .endpointId = endpointId.id}}};

    // Create the producer using pre-calculated config.
    std::optional<std::variant<UntypedProducer, VariableDataProducer>> producer = std::nullopt;
    size_t queueOffset;
    if (isFixedSize) {
        pw::Result<UntypedProducer> producerRes =
                UntypedProducer::createRemote(alloc.value(), static_cast<size_t>(blockCapacity),
                                              static_cast<size_t>(elementSize),
                                              static_cast<size_t>(alignment),
                                              static_cast<size_t>(maxBlockCount),
                                              static_cast<size_t>(minBlockCount),
                                              resource->getNotifier(), std::move(args),
                                              memAccess.get(), &pw::allocator::GetLibCAllocator());
        if (!producerRes.ok()) {
            resource->getRegionManager()->unmapHostProducerRegion(regionId);
            ALOGE("createDataFlowInfo: Failed to create fixed size producer: %s",
                  producerRes.status().str());
            return nullptr;
        }
        producer = std::move(*producerRes);
    } else {
        pw::Result<VariableDataProducer> producerRes =
                VariableDataProducer::createRemote(alloc.value(),
                                                   static_cast<size_t>(blockCapacity),
                                                   static_cast<size_t>(maxBlockCount),
                                                   static_cast<size_t>(minBlockCount),
                                                   resource->getNotifier(), std::move(args),
                                                   memAccess.get(),
                                                   &pw::allocator::GetLibCAllocator());
        if (!producerRes.ok()) {
            resource->getRegionManager()->unmapHostProducerRegion(regionId);
            ALOGE("createDataFlowInfo: Failed to create variable size producer: %s",
                  producerRes.status().str());
            return nullptr;
        }
        producer = std::move(*producerRes);
    }

    if (producer->index() == 0) {
        queueOffset = std::get<UntypedProducer>(*producer).getQueueOffset();
    } else {
        queueOffset = std::get<VariableDataProducer>(*producer).getQueueOffset();
    }

    auto flow = resource->getNotificationManager()->prepareHostProducerDataFlowInfo();
    if (!flow.ok()) {
        resource->getRegionManager()->unmapHostProducerRegion(regionId);
        ALOGE("createDataFlowInfo: Failed to prepare host producer data flow: %s",
              flow.status().str());
        return nullptr;
    }
    auto [dataFlowInfo, notificationDataHandle] = std::move(flow.value());
    dataFlowInfo.region.id = regionId;
    dataFlowInfo.metadataOffsetBytes = queueOffset;

    jint out[4];
    out[0] = dataFlowInfo.metadataOffsetBytes;
    out[1] = dataFlowInfo.alertFds.waking.release();
    out[2] = dataFlowInfo.alertFds.nonWaking.release();
    out[3] = dataFlowInfo.alertFds.halAck.release();
    env->SetIntArrayRegion(javaArray, 0, 4, out);

    resource->addSourceWrapper(regionId,
                               SourceWrapper(std::move(*producer), alloc.value(),
                                             notificationDataHandle, std::move(memAccess)));

    return javaArray;
}

static jboolean android_hardware_HubEndpoint_activateDataFlow(JNIEnv* env, jobject thiz,
                                                              jlong handle, jint dataFlowId,
                                                              jint regionId) {
    HubEndpointResource* resource = reinterpret_cast<HubEndpointResource*>(handle);
    RETURN_ON_FALSE(resource != nullptr, JNI_FALSE, "Invalid handle");

    SourceWrapper* sourceWrapper = resource->getSourceWrapper(regionId);
    RETURN_ON_FALSE(sourceWrapper != nullptr, JNI_FALSE, "Source not found for regionId");

    auto status =
            resource->getNotificationManager()
                    ->activateHostProducerDataFlow(dataFlowId,
                                                   sourceWrapper->getNotificationDataHandle());
    RETURN_ON_FALSE(status.ok(), JNI_FALSE,
                    (std::string("Failed to activate host producer data flow: ") + status.str())
                            .c_str());
    status = resource->getRegionManager()->linkHostProducerDataFlowToRegion(regionId, dataFlowId);
    if (!status.ok()) {
        resource->getNotificationManager()->removeHostProducerDataFlow(dataFlowId);
        ALOGE("activateDataFlow: Failed to link host producer data flow to region: %s",
              status.str());
        return JNI_FALSE;
    }

    sourceWrapper->setDataFlowId({
            .hubId = resource->getHubId(),
            .id = static_cast<int32_t>(dataFlowId),
    });

    return JNI_TRUE; // Success
}

static jintArray android_hardware_HubEndpoint_enableHostSink(
        JNIEnv* env, jobject /* thiz */, jlong handle, jint regionId, jlong regionSize,
        jint regionFd, jint metadataRegionId, jlong metadataRegionSize, jint metadataRegionFd,
        jlong dataFlowHubId, jint dataFlowId, jlong sourceId, jint notifyHostFdsWaking,
        jint notifyHostFdsNonWaking, jint notifyHostFdsHalAck, jint notifyOffloadFdsWaking,
        jint notifyOffloadFdsNonWaking, jlong queueOffset, jlong metadataOffset) {
    // Take ownership of all fds. They will be closed automatically on error.
    ndk::ScopedFileDescriptor scopedRegionFd(regionFd);
    ndk::ScopedFileDescriptor scopedMetadataRegionFd(metadataRegionFd);
    DataFlowAlertFds notifyHostFds = {.waking = ndk::ScopedFileDescriptor(notifyHostFdsWaking),
                                      .nonWaking =
                                              ndk::ScopedFileDescriptor(notifyHostFdsNonWaking),
                                      .halAck = ndk::ScopedFileDescriptor(notifyHostFdsHalAck)};
    DataFlowAlertFds notifyOffloadFds = {.waking =
                                                 ndk::ScopedFileDescriptor(notifyOffloadFdsWaking),
                                         .nonWaking = ndk::ScopedFileDescriptor(
                                                 notifyOffloadFdsNonWaking)};

    HubEndpointResource* resource = reinterpret_cast<HubEndpointResource*>(handle);
    RETURN_ON_FALSE(resource != nullptr, nullptr, "Invalid handle");

    jintArray javaArray = env->NewIntArray(2);
    RETURN_ON_FALSE(javaArray != nullptr, nullptr, "Failed to create int array");

    auto memAccess = std::make_unique<HostMemoryAccess>(scopedRegionFd.dup());
    if (metadataRegionId != -1) {
        memAccess->addMetadataFd(metadataRegionId, scopedMetadataRegionFd.dup());
    }

    RegionManager::RegionToMap regionToMap = {
            .id = regionId,
            .fd = std::move(scopedRegionFd),
            .size = static_cast<size_t>(regionSize),
    };

    std::optional<RegionManager::RegionToMap> metadataRegionToMap = std::nullopt;
    if (metadataRegionId != -1) {
        metadataRegionToMap = {
                .id = metadataRegionId,
                .fd = std::move(scopedMetadataRegionFd),
                .size = static_cast<size_t>(metadataRegionSize),
        };
    }

    DataFlowId id = {};
    id.hubId = dataFlowHubId;
    id.id = dataFlowId;
    auto result =
            resource->getRegionManager()->mapHostConsumerRegions(std::move(regionToMap),
                                                                 std::move(metadataRegionToMap),
                                                                 id);
    RETURN_ON_FALSE(result.ok(), nullptr,
                    (std::string("Failed to map sink region: ") + result.status().str()).c_str());
    auto [region, descRegion] = std::move(result.value());

    auto status = resource->getNotificationManager()
                          ->enableHostConsumerFromEventFds(id, std::move(notifyHostFds),
                                                           std::move(notifyOffloadFds));
    if (!status.ok()) {
        resource->getRegionManager()->unlinkHostConsumerDataFlow(id);
        ALOGE("enableHostSink: Failed to enable host sink: %s", status.str());
        return nullptr;
    }

    EndpointId endpointId = resource->getEndpointId();
    RemoteNotifyArgs args = {.fn = pw::bind_member<&HubEndpointResource::notifyOffloadProducer>(
                                     resource),
                             .id = {.aidlId = {.hubId = endpointId.hubId,
                                                .endpointId = endpointId.id}}};

    std::optional<std::variant<UntypedConsumer, VariableDataConsumer>> consumer = std::nullopt;
    pw::Result<std::variant<UntypedConsumer, VariableDataConsumer>> consumerRes =
            createRemoteConsumer(region, descRegion, queueOffset, metadataOffset, std::move(args),
                                 memAccess.get());
    if (!consumerRes.ok()) {
        resource->getNotificationManager()->disableHostConsumer(id);
        resource->getRegionManager()->unlinkHostConsumerDataFlow(id);
        ALOGE("enableHostSink: Failed to create sink: %s", consumerRes.status().str());
        return nullptr;
    }
    consumer = std::move(consumerRes.value());

    jint out[2];
    if (consumer->index() == 0) {
        out[0] = std::get<UntypedConsumer>(*consumer).getElementSize();
        out[1] = std::get<UntypedConsumer>(*consumer).getElementAlignment();
    } else {
        out[0] = -1; // element size
        out[1] = 1;  // element alignment
    }
    env->SetIntArrayRegion(javaArray, 0, 2, out);

    EndpointId sourceEndpointId{.id = sourceId, .hubId = dataFlowHubId};
    resource->addSinkWrapper(id, sourceEndpointId,
                             std::make_unique<SinkWrapper>(std::move(*consumer), id,
                                                           sourceEndpointId, std::move(memAccess)));

    return javaArray;
}

static jint android_hardware_HubEndpoint_sourcePush(JNIEnv* env, jobject /*thiz*/, jlong handle,
                                                    jint regionId, jbyteArray data, jint offset,
                                                    jint length, jboolean allOrNothing) {
    HubEndpointResource* resource = reinterpret_cast<HubEndpointResource*>(handle);
    RETURN_ON_FALSE(resource != nullptr, 0, "Invalid handle");

    SourceWrapper* sourceWrapper = resource->getSourceWrapper(regionId);
    RETURN_ON_FALSE(sourceWrapper != nullptr, JNI_FALSE, "Source not found for regionId");

    std::variant<UntypedProducer, VariableDataProducer>& producer = sourceWrapper->getProducer();

    jbyte* dataPtr = env->GetByteArrayElements(data, nullptr);
    RETURN_ON_FALSE(dataPtr != nullptr, 0, "Failed to get byte array elements");

    pw::ConstByteSpan byteSpan(reinterpret_cast<const std::byte*>(dataPtr) + offset,
                               static_cast<size_t>(length));
    size_t numElementsPushed = 0;
    if (producer.index() == 0) {
        pw::Result<size_t> pushResult =
                std::get<UntypedProducer>(producer).push(byteSpan, allOrNothing);
        env->ReleaseByteArrayElements(data, dataPtr, JNI_ABORT);
        if (!pushResult.ok()) {
            if (!pushResult.status().IsUnavailable()) {
                ALOGE("Failed to push data to queue: %s", pushResult.status().str());
            }
            return 0;
        }
        numElementsPushed = pushResult.value();
    } else {
        pw::Status status = std::get<VariableDataProducer>(producer).push(byteSpan);
        env->ReleaseByteArrayElements(data, dataPtr, JNI_ABORT);
        if (!status.ok()) {
            if (status != pw::Status::Unavailable()) {
                ALOGE("Failed to push variable data to queue: %s", status.str());
            }
            return 0;
        }
        numElementsPushed = 1;
    }

    return static_cast<jint>(numElementsPushed);
}

static jboolean android_hardware_HubEndpoint_sourceFull(JNIEnv* env, jobject /*thiz*/, jlong handle,
                                                        jint regionId) {
    HubEndpointResource* resource = reinterpret_cast<HubEndpointResource*>(handle);
    RETURN_ON_FALSE(resource != nullptr, JNI_FALSE, "Invalid handle");

    SourceWrapper* sourceWrapper = resource->getSourceWrapper(regionId);
    RETURN_ON_FALSE(sourceWrapper != nullptr, JNI_FALSE, "Source not found for regionId");

    std::variant<UntypedProducer, VariableDataProducer>& producer = sourceWrapper->getProducer();
    return std::visit([](auto& p) { return static_cast<jboolean>(p.full()); }, producer);
}

static jint android_hardware_HubEndpoint_sourceSize(JNIEnv* env, jobject /*thiz*/, jlong handle,
                                                    jint regionId, jboolean includeReserved) {
    HubEndpointResource* resource = reinterpret_cast<HubEndpointResource*>(handle);
    RETURN_ON_FALSE(resource != nullptr, 0, "Invalid handle");

    SourceWrapper* sourceWrapper = resource->getSourceWrapper(regionId);
    RETURN_ON_FALSE(sourceWrapper != nullptr, 0, "Source not found for regionId");

    std::variant<UntypedProducer, VariableDataProducer>& producer = sourceWrapper->getProducer();
    return std::visit([&](auto& p) { return static_cast<jint>(p.size(includeReserved)); },
                      producer);
}

static jbyteArray android_hardware_HubEndpoint_sinkRequestData(JNIEnv* env, jobject /*thiz*/,
                                                               jlong handle, jlong dataFlowHubId,
                                                               jint dataFlowId, jint elementCount) {
    HubEndpointResource* resource = reinterpret_cast<HubEndpointResource*>(handle);
    RETURN_ON_FALSE(resource != nullptr, nullptr, "Invalid handle");

    DataFlowId id{.hubId = dataFlowHubId, .id = dataFlowId};
    SinkWrapper* sinkWrapper = resource->getSinkWrapperFromDataFlowId(id);
    RETURN_ON_FALSE(sinkWrapper != nullptr, nullptr, "Sink not found for dataFlowId");

    std::variant<UntypedConsumer, VariableDataConsumer>& consumer = sinkWrapper->getConsumer();
    size_t popSizeBytes = 0;
    if (consumer.index() == 0) {
        popSizeBytes = elementCount * std::get<UntypedConsumer>(consumer).getElementSize();
        RETURN_ON_FALSE(popSizeBytes <= INT32_MAX, nullptr, "Requested read size > INT32_MAX");
    } else {
        auto sizeResult = executeSinkOpWithRetry(env, id, "sinkRequestData", [&] {
            return std::get<VariableDataConsumer>(consumer).getHeadSize();
        });
        if (!sizeResult.ok()) {
            return nullptr;
        }
        popSizeBytes = sizeResult.value();
        RETURN_ON_FALSE(popSizeBytes <= INT32_MAX, nullptr, "Head element size > INT32_MAX");
    }

    jbyteArray javaArray = env->NewByteArray(popSizeBytes);
    RETURN_ON_FALSE(javaArray != nullptr, nullptr, "sinkRequestData: Failed to create byte array");

    jbyte* bufferPtr = env->GetByteArrayElements(javaArray, nullptr);
    RETURN_ON_FALSE(bufferPtr != nullptr, nullptr,
                    "sinkRequestData: Failed to get byte array elements");

    pw::ByteSpan outputSpan(reinterpret_cast<std::byte*>(bufferPtr), popSizeBytes);
    auto status =
            std::visit([&outputSpan](auto& c) mutable { return c.pop(outputSpan); }, consumer);

    env->ReleaseByteArrayElements(javaArray, bufferPtr, status.ok() ? 0 : JNI_ABORT);

    if (status.ok()) {
        return javaArray;
    } else if (status.IsDataLoss()) {
        ALOGE("sinkRequestData: sink overwritten for data flow (%" PRIx64 ", %" PRIx32 ")",
              dataFlowHubId, dataFlowId);
    } else if (status.IsAborted() || status.IsInternal()) {
        handleSinkDisconnected(env, id, "sinkRequestData", status);
    } else {
        ALOGE("sinkRequestData: failed to read on data flow (%" PRIx64 ", %" PRIx32 ") with %s",
              dataFlowHubId, dataFlowId, status.str());
    }
    return nullptr;
}

static jint android_hardware_HubEndpoint_variableDataSinkGetCount(JNIEnv* env, jobject /*thiz*/,
                                                                  jlong handle, jlong dataFlowHubId,
                                                                  jint dataFlowId, jint ceiling) {
    HubEndpointResource* resource = reinterpret_cast<HubEndpointResource*>(handle);
    RETURN_ON_FALSE(resource != nullptr, 0, "Invalid handle");

    DataFlowId id{.hubId = dataFlowHubId, .id = dataFlowId};
    SinkWrapper* sinkWrapper = resource->getSinkWrapperFromDataFlowId(id);
    RETURN_ON_FALSE(sinkWrapper != nullptr, 0, "Sink not found for dataFlowId");

    std::variant<UntypedConsumer, VariableDataConsumer>& consumer = sinkWrapper->getConsumer();
    if (consumer.index() != 1) {
        ALOGE("variableDataSinkGetCount called on non-variable data consumer");
        return 0;
    }
    auto countResult = executeSinkOpWithRetry(env, id, "variableDataSinkGetCount", [&] {
        return std::get<VariableDataConsumer>(consumer).getReadableCount(ceiling);
    });
    if (!countResult.ok()) {
        return 0;
    }
    return static_cast<jint>(countResult.value());
}

static jboolean android_hardware_HubEndpoint_sinkSyncToSource(JNIEnv* env, jobject /*thiz*/,
                                                              jlong handle, jlong dataFlowHubId,
                                                              jint dataFlowId, jint offset) {
    HubEndpointResource* resource = reinterpret_cast<HubEndpointResource*>(handle);
    RETURN_ON_FALSE(resource != nullptr, JNI_FALSE, "Invalid handle");

    DataFlowId id{.hubId = dataFlowHubId, .id = dataFlowId};
    SinkWrapper* sinkWrapper = resource->getSinkWrapperFromDataFlowId(id);
    RETURN_ON_FALSE(sinkWrapper != nullptr, JNI_FALSE, "Sink not found for dataFlowId");

    std::variant<UntypedConsumer, VariableDataConsumer>& consumer = sinkWrapper->getConsumer();
    auto status = executeSinkOpWithRetry(env, id, "sinkSyncToSource", [&] {
        return std::visit([offset](auto& c) { return c.resync(offset); }, consumer);
    });
    if (!status.ok()) {
        return JNI_FALSE;
    }
    return JNI_TRUE;
}

static jboolean android_hardware_HubEndpoint_sinkSourceCanOverwriteReadPosition(
        JNIEnv* env, jobject /*thiz*/, jlong handle, jlong dataFlowHubId, jint dataFlowId) {
    HubEndpointResource* resource = reinterpret_cast<HubEndpointResource*>(handle);
    RETURN_ON_FALSE(resource != nullptr, JNI_FALSE, "Invalid handle");

    DataFlowId id{.hubId = dataFlowHubId, .id = dataFlowId};
    SinkWrapper* sinkWrapper = resource->getSinkWrapperFromDataFlowId(id);
    RETURN_ON_FALSE(sinkWrapper != nullptr, JNI_FALSE, "Sink not found for dataFlowId");

    std::variant<UntypedConsumer, VariableDataConsumer>& consumer = sinkWrapper->getConsumer();
    auto overwritableResult =
            executeSinkOpWithRetry(env, id, "sinkSourceCanOverwriteReadPosition", [&] {
                return std::visit([](auto& c) { return c.isOverwritable(); }, consumer);
            });
    if (!overwritableResult.ok()) {
        return JNI_FALSE;
    }
    return static_cast<jboolean>(overwritableResult.value());
}

static jint android_hardware_HubEndpoint_sinkSize(JNIEnv* env, jobject /*thiz*/, jlong handle,
                                                  jlong dataFlowHubId, jint dataFlowId) {
    HubEndpointResource* resource = reinterpret_cast<HubEndpointResource*>(handle);
    RETURN_ON_FALSE(resource != nullptr, 0, "Invalid handle");

    DataFlowId id{.hubId = dataFlowHubId, .id = dataFlowId};
    SinkWrapper* sinkWrapper = resource->getSinkWrapperFromDataFlowId(id);
    RETURN_ON_FALSE(sinkWrapper != nullptr, 0, "Sink not found for dataFlowId");

    std::variant<UntypedConsumer, VariableDataConsumer>& consumer = sinkWrapper->getConsumer();
    auto sizeResult = executeSinkOpWithRetry(env, id, "sinkSize", [&] {
        return std::visit([](auto& c) { return c.size(); }, consumer);
    });
    if (!sizeResult.ok()) {
        return 0;
    }
    return static_cast<jint>(sizeResult.value());
}

static jintArray android_hardware_HubEndpoint_addOffloadSink(JNIEnv* env, jobject /*thiz*/,
                                                             jlong handle, jint regionId,
                                                             jlong hubId, jlong endpointId) {
    HubEndpointResource* resource = reinterpret_cast<HubEndpointResource*>(handle);
    RETURN_ON_FALSE(resource != nullptr, nullptr, "Invalid handle");

    jintArray javaArray = env->NewIntArray(2);
    RETURN_ON_FALSE(javaArray != nullptr, nullptr, "Failed to create int array");

    SourceWrapper* sourceWrapper = resource->getSourceWrapper(regionId);
    RETURN_ON_FALSE(sourceWrapper != nullptr, nullptr, "Source not found for regionId");
    auto dataFlowId = sourceWrapper->getDataFlowId();
    RETURN_ON_FALSE(dataFlowId.has_value(), nullptr, "Data flow ID not set for source");

    EndpointId sinkEndpointId;
    sinkEndpointId.hubId = hubId;
    sinkEndpointId.id = endpointId;
    auto result = resource->getNotificationManager()
                          ->addOffloadConsumerAndGetEventFds(dataFlowId.value().id, sinkEndpointId);
    RETURN_ON_FALSE(result.ok(), nullptr,
                    (std::string("Failed to add offload sink: ") + result.status().str()).c_str());

    jint out[2];
    out[0] = result->waking.release();
    out[1] = result->nonWaking.release();
    env->SetIntArrayRegion(javaArray, 0, 2, out);

    sourceWrapper->addOffloadSink(sinkEndpointId, /* metadataRegionId= */ -1);

    return javaArray;
}

static ConsumerPolicyBuilder createConsumerPolicyBuilder(jint notificationPolicy,
                                                         jint notificationPolicyData,
                                                         jboolean canOverwrite) {
    ConsumerPolicyBuilder policy;
    switch (static_cast<NotificationPolicy>(notificationPolicy)) {
        case NotificationPolicy::kNever:
            policy.setNeverNotify();
            break;
        case NotificationPolicy::kOpportunistic:
            policy.setOpportunistic(notificationPolicyData);
            break;
        case NotificationPolicy::kHighWaterMark:
            policy.setHighWaterMark(notificationPolicyData);
            break;
        case NotificationPolicy::kPeriodic:
            policy.setPeriodic(notificationPolicyData);
            break;
        case NotificationPolicy::kStreaming:
            policy.setStreaming();
            break;
        default:
            ALOGE("Invalid notification policy: %d", notificationPolicy);
            break;
    }
    if (canOverwrite) {
        policy.setOverwritable();
    } else {
        policy.setNonOverwritable();
    }
    return policy;
}

static jint android_hardware_HubEndpoint_mapOffloadSinkRegion(
        JNIEnv* env, jobject /*thiz*/, jlong handle, jint sourceRegionId, jint dataFlowId,
        jlong sinkHubId, jlong sinkEndpointId, jint regionId, jlong regionSize, jint regionFd,
        jint notificationPolicy, jint notificationPolicyData, jboolean canOverwrite) {
    HubEndpointResource* resource = reinterpret_cast<HubEndpointResource*>(handle);
    RETURN_ON_FALSE(resource != nullptr, 0, "Invalid handle");

    SourceWrapper* sourceWrapper = resource->getSourceWrapper(sourceRegionId);
    RETURN_ON_FALSE(sourceWrapper != nullptr, 0, "Source not found for regionId");

    SharedDataRegion region = {.id = regionId,
                               .sharedMemory = ndk::ScopedFileDescriptor(dup(regionFd)),
                               .sizeBytes = regionSize};
    EndpointId id = {.id = sinkEndpointId, .hubId = sinkHubId};
    auto result = resource->getRegionManager()->mapOffloadConsumerRegion(std::move(region), id,
                                                                         dataFlowId);

    RETURN_ON_FALSE(result.ok(), 0,
                    (std::string("Failed to map offload sink region: ") + result.status().str())
                            .c_str());

    sourceWrapper->getMemoryAccess()->addMetadataFd(regionId,
                                                    ndk::ScopedFileDescriptor(dup(regionFd)));
    sourceWrapper->addOffloadSink(id, regionId);
    resource->addOffloadSinkRef(id);

    RemoteEndpointId sinkId = {.aidlId = {.hubId = sinkHubId, .endpointId = sinkEndpointId}};
    ConsumerPolicyBuilder policy =
            createConsumerPolicyBuilder(notificationPolicy, notificationPolicyData, canOverwrite);

    std::variant<UntypedProducer, VariableDataProducer>& producer = sourceWrapper->getProducer();
    pw::Result<uint32_t> consDescOffsetRes;
    if (producer.index() == 0) {
        ConsumerManager consumerManager = std::get<UntypedProducer>(producer).getConsumerManager();
        consDescOffsetRes = consumerManager.addConsumer(sinkId, policy, &result.value());
    } else {
        ConsumerManager consumerManager =
                std::get<VariableDataProducer>(producer).getConsumerManager();
        consDescOffsetRes = consumerManager.addConsumer(sinkId, policy, &result.value());
    }

    if (!consDescOffsetRes.ok()) {
        sourceWrapper->getMemoryAccess()->removeMetadataFd(regionId);
        sourceWrapper->removeOffloadSink(id);
        if (resource->removeOffloadSinkRef(id)) {
            resource->getRegionManager()->pruneOffloadConsumer(id);
            resource->getNotificationManager()->removeOffloadConsumer(id);
        }
        ALOGE("mapOffloadSinkRegion: Failed to add sink: %s", consDescOffsetRes.status().str());
        return 0;
    }

    return consDescOffsetRes.value();
}

static jint android_hardware_HubEndpoint_addOffloadSinkInPrimaryRegion(
        JNIEnv* env, jobject /*thiz*/, jlong handle, jint sourceRegionId, jlong sinkHubId,
        jlong sinkEndpointId, jint notificationPolicy, jint notificationPolicyData,
        jboolean canOverwrite) {
    HubEndpointResource* resource = reinterpret_cast<HubEndpointResource*>(handle);
    RETURN_ON_FALSE(resource != nullptr, 0, "Invalid handle");

    SourceWrapper* sourceWrapper = resource->getSourceWrapper(sourceRegionId);
    RETURN_ON_FALSE(sourceWrapper != nullptr, 0, "Source not found for regionId");

    EndpointId id = {.id = sinkEndpointId, .hubId = sinkHubId};
    sourceWrapper->addOffloadSink(id);
    resource->addOffloadSinkRef(id);

    RemoteEndpointId sinkId = {.aidlId = {.hubId = sinkHubId, .endpointId = sinkEndpointId}};
    ConsumerPolicyBuilder policy =
            createConsumerPolicyBuilder(notificationPolicy, notificationPolicyData, canOverwrite);

    std::variant<UntypedProducer, VariableDataProducer>& producer = sourceWrapper->getProducer();
    pw::Result<uint32_t> consDescOffsetRes;
    if (producer.index() == 0) {
        ConsumerManager consumerManager = std::get<UntypedProducer>(producer).getConsumerManager();
        consDescOffsetRes = consumerManager.addConsumer(sinkId, policy);
    } else {
        ConsumerManager consumerManager =
                std::get<VariableDataProducer>(producer).getConsumerManager();
        consDescOffsetRes = consumerManager.addConsumer(sinkId, policy);
    }

    if (!consDescOffsetRes.ok()) {
        sourceWrapper->removeOffloadSink(id);
        if (resource->removeOffloadSinkRef(id)) {
            resource->getRegionManager()->pruneOffloadConsumer(id);
            resource->getNotificationManager()->removeOffloadConsumer(id);
        }
        ALOGE("addOffloadSinkInPrimaryRegion: Failed to add sink: %s",
              consDescOffsetRes.status().str());
        return 0;
    }

    return consDescOffsetRes.value();
}

static void android_hardware_HubEndpoint_updateSinkPolicy(JNIEnv* env, jobject /*thiz*/,
                                                          jlong handle, jint regionId,
                                                          jlong sinkHubId, jlong sinkEndpointId,
                                                          jint notificationPolicy,
                                                          jint notificationPolicyData,
                                                          jboolean canOverwrite) {
    HubEndpointResource* resource = reinterpret_cast<HubEndpointResource*>(handle);
    if (resource != nullptr) {
        SourceWrapper* sourceWrapper = resource->getSourceWrapper(regionId);
        if (sourceWrapper != nullptr) {
            RemoteEndpointId sinkId = {
                    .aidlId = {.hubId = sinkHubId, .endpointId = sinkEndpointId}};
            ConsumerPolicyBuilder policy =
                    createConsumerPolicyBuilder(notificationPolicy, notificationPolicyData,
                                                canOverwrite);
            std::variant<UntypedProducer, VariableDataProducer>& producer =
                    sourceWrapper->getProducer();
            if (producer.index() == 0) {
                ConsumerManager consumerManager =
                        std::get<UntypedProducer>(producer).getConsumerManager();
                consumerManager.updateConsumerPolicy(sinkId, policy);
            } else {
                ConsumerManager consumerManager =
                        std::get<VariableDataProducer>(producer).getConsumerManager();
                consumerManager.updateConsumerPolicy(sinkId, policy);
            }
        }
    }
}

static void android_hardware_HubEndpoint_removeOffloadSink(JNIEnv* env, jobject /* thiz */,
                                                           jlong handle, jint regionId,
                                                           jlong sinkHubId, jlong sinkEndpointId) {
    HubEndpointResource* resource = reinterpret_cast<HubEndpointResource*>(handle);
    if (resource != nullptr) {
        SourceWrapper* sourceWrapper = resource->getSourceWrapper(regionId);
        if (sourceWrapper != nullptr) {
            EndpointId id = {.id = sinkEndpointId, .hubId = sinkHubId};
            int metadataRegionId = sourceWrapper->removeOffloadSink(id);
            if (metadataRegionId != -1) {
                sourceWrapper->getMemoryAccess()->removeMetadataFd(metadataRegionId);
            }
            if (resource->removeOffloadSinkRef(id)) {
                resource->getRegionManager()->pruneOffloadConsumer(id);
                resource->getNotificationManager()->removeOffloadConsumer(id);
            }
        }
    }
}

static void android_hardware_HubEndpoint_removeHostSource(JNIEnv* env, jobject /* thiz */,
                                                          jlong handle, jint regionId) {
    HubEndpointResource* resource = reinterpret_cast<HubEndpointResource*>(handle);
    if (resource != nullptr) {
        resource->removeSourceWrapper(regionId, /* sourceWrapper= */ nullptr, /* doErase= */ true);
    }
}

static void android_hardware_HubEndpoint_removeHostSink(JNIEnv* env, jobject /* thiz */,
                                                        jlong handle, jlong dataFlowHubId,
                                                        jint dataFlowId) {
    HubEndpointResource* resource = reinterpret_cast<HubEndpointResource*>(handle);
    if (resource != nullptr) {
        resource->removeSinkWrapper({.hubId = dataFlowHubId, .id = dataFlowId},
                                    /* sinkWrapper= */ nullptr, /* doErase= */ true);
    }
}

static jintArray android_hardware_HubEndpoint_getSharedDataSupportVersion(JNIEnv* env,
                                                                          jclass /* clazz */) {
    jintArray javaArray = env->NewIntArray(4);
    jint out[] = {-1, -1, -1, -1};
    if (javaArray != nullptr) {
        out[0] = android::contexthub::data_flow::kVersion.major;
        out[1] = android::contexthub::data_flow::kVersion.minor;
        out[2] = android::contexthub::data_flow::kVersion.patch;
        out[3] = android::contexthub::data_flow::kMinCompatibleMajorVersion;
        env->SetIntArrayRegion(javaArray, 0, 4, out);
    }
    return javaArray;
}

static void android_hardware_HubEndpoint_deinit(JNIEnv* env, jobject thiz, jlong handle) {
    HubEndpointResource* resource = reinterpret_cast<HubEndpointResource*>(handle);
    if (resource != nullptr) {
        env->DeleteGlobalRef(resource->getCallbackObject());
        delete resource;
    }
}

static jintArray android_hardware_HubEndpoint_calculateDataFlowConfig(
        JNIEnv* env, jclass clazz, jint elementSize, jint alignment, jint minElementCount,
        jint maxElementCount) {
    bool isFixedSize = elementSize > 0;
    size_t calcElementSize = isFixedSize ? static_cast<size_t>(elementSize) : 1;
    pw::allocator::Layout blockHeaderLayout = isFixedSize
            ? pw::allocator::Layout::Of<BlockHeader>()
            : pw::allocator::Layout::Of<VariableDataBlockHeader>();

    auto configResult = DataFlowAllocator::calculateConfig(
            calcElementSize, static_cast<size_t>(alignment),
            static_cast<size_t>(minElementCount), static_cast<size_t>(maxElementCount),
            blockHeaderLayout);
    if (!configResult.ok()) {
        ALOGE("calculateDataFlowConfig: DataFlowAllocator::calculateConfig failed: %s",
              configResult.status().str());
        return nullptr;
    }

    jintArray javaArray = env->NewIntArray(4);
    if (javaArray == nullptr) {
        return nullptr;
    }

    jint out[4];
    out[0] = static_cast<jint>(configResult->minRequiredBytes);
    out[1] = static_cast<jint>(configResult->blockCapacity);
    out[2] = static_cast<jint>(configResult->minBlockCount);
    out[3] = static_cast<jint>(configResult->maxBlockCount);
    env->SetIntArrayRegion(javaArray, 0, 4, out);

    return javaArray;
}

static const JNINativeMethod method_table[] = {
        {"native_getSharedDataSupportVersion", "()[I",
         (void*)android_hardware_HubEndpoint_getSharedDataSupportVersion},
        {"native_init",
         "(Landroid/os/MessageQueue;Landroid/hardware/contexthub/"
         "HubEndpoint$DataFlowJniCallback;JJ)J",
         (void*)android_hardware_HubEndpoint_init},
        {"native_calculateDataFlowConfig", "(IIII)[I",
         (void*)android_hardware_HubEndpoint_calculateDataFlowConfig},
        {"native_createDataFlowInfo", "(JIJIIIIII)[I",
         (void*)android_hardware_HubEndpoint_createDataFlowInfo},
        {"native_activateDataFlow", "(JII)Z", (void*)android_hardware_HubEndpoint_activateDataFlow},
        {"native_enableHostSink", "(JIJIIJIJIJIIIIIJJ)[I",
         (void*)android_hardware_HubEndpoint_enableHostSink},
        {"native_sourcePush", "(JI[BIIZ)I", (void*)android_hardware_HubEndpoint_sourcePush},
        {"native_sourceFull", "(JI)Z", (void*)android_hardware_HubEndpoint_sourceFull},
        {"native_sourceSize", "(JIZ)I", (void*)android_hardware_HubEndpoint_sourceSize},
        {"native_sinkRequestData", "(JJII)[B", (void*)android_hardware_HubEndpoint_sinkRequestData},
        {"native_variableDataSinkGetCount", "(JJII)I",
         (void*)android_hardware_HubEndpoint_variableDataSinkGetCount},
        {"native_sinkSyncToSource", "(JJII)Z",
         (void*)android_hardware_HubEndpoint_sinkSyncToSource},
        {"native_sinkSourceCanOverwriteReadPosition", "(JJI)Z",
         (void*)android_hardware_HubEndpoint_sinkSourceCanOverwriteReadPosition},
        {"native_sinkSize", "(JJI)I", (void*)android_hardware_HubEndpoint_sinkSize},
        {"native_addOffloadSink", "(JIJJ)[I", (void*)android_hardware_HubEndpoint_addOffloadSink},
        {"native_mapOffloadSinkRegion", "(JIIJJIJIIIZ)I",
         (void*)android_hardware_HubEndpoint_mapOffloadSinkRegion},
        {"native_addOffloadSinkInPrimaryRegion", "(JIJJIIZ)I",
         (void*)android_hardware_HubEndpoint_addOffloadSinkInPrimaryRegion},
        {"native_updateSinkPolicy", "(JIJJIIZ)V",
         (void*)android_hardware_HubEndpoint_updateSinkPolicy},
        {"native_removeOffloadSink", "(JIJJ)V",
         (void*)android_hardware_HubEndpoint_removeOffloadSink},
        {"native_removeHostSource", "(JI)V", (void*)android_hardware_HubEndpoint_removeHostSource},
        {"native_removeHostSink", "(JJI)V", (void*)android_hardware_HubEndpoint_removeHostSink},
        {"native_deinit", "(J)V", (void*)android_hardware_HubEndpoint_deinit},
};

int register_android_hardware_HubEndpoint(JNIEnv* env) {
    if (env->GetJavaVM(&gVm) != JNI_OK) {
        ALOGE("Failed to get JavaVM from JNIEnv: %p", env);
    }
    return RegisterMethodsOrDie(env, "android/hardware/contexthub/HubEndpoint", method_table,
                                NELEM(method_table));
}
