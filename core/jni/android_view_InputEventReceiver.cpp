/*
 * Copyright (C) 2011 The Android Open Source Project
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
#undef ANDROID_UTILS_REF_BASE_DISABLE_IMPLICIT_CONSTRUCTION // TODO:remove this and fix code

#define LOG_TAG "InputEventReceiver"
#define ATRACE_TAG ATRACE_TAG_INPUT

//#define LOG_NDEBUG 0

#include <android-base/logging.h>
#include <android-base/stringprintf.h>
#include <android_runtime/AndroidRuntime.h>
#include <com_android_graphics_libgui_flags.h>
#include <com_android_input_flags.h>
#include <ftl/enum.h>
#include <gui/TraceUtils.h>
#include <input/BlockingQueue.h>
#include <input/InputConsumer.h>
#include <input/InputConsumerNoResampling.h>
#include <input/InputTransport.h>
#include <input/PrintTools.h>
#include <inttypes.h>
#include <log/log.h>
#include <nativehelper/JNIHelp.h>
#include <nativehelper/ScopedLocalRef.h>
#include <utils/Looper.h>

#include <cinttypes>
#include <expected>
#include <format>
#include <optional>
#include <sstream>
#include <variant>
#include <vector>

#include "FrameInfo.h"
#include "FrameMetricsObserver.h"
#include "android_os_MessageQueue.h"
#include "android_util_Binder.h"
#include "android_view_InputChannel.h"
#include "android_view_KeyEvent.h"
#include "android_view_MotionEvent.h"
#include "core_jni_helpers.h"

using android::base::StringPrintf;

namespace android {

namespace {
const bool kDebugDispatchCycle = false;

/**
 * Trace a bool variable, writing "1" if the value is "true" and "0" otherwise.
 * TODO(b/311142655): delete this tracing. It's only useful for debugging very specific issues.
 * @param var the name of the variable
 * @param value the value of the variable
 */
void traceBoolVariable(const char* var, bool value) {
    ATRACE_INT(var, value ? 1 : 0);
}

struct {
    jclass clazz;

    jmethodID dispatchInputEvent;
    jmethodID dispatchFocusEvent;
    jmethodID dispatchPointerCaptureEvent;
    jmethodID dispatchDragEvent;
    jmethodID dispatchBatchedInputEventPending;
    jmethodID dispatchTouchModeChanged;
} gInputEventReceiverClassInfo;

// Add prefix to the beginning of each line in 'str'
std::string addPrefix(std::string str, std::string_view prefix) {
    str.insert(0, prefix); // insert at the beginning of the first line
    const size_t prefixLength = prefix.length();
    size_t pos = prefixLength; // just inserted prefix. start at the end of it
    while (true) {             // process all newline characters in 'str'
        pos = str.find('\n', pos);
        if (pos == std::string::npos) {
            break;
        }
        str.insert(pos + 1, prefix); // insert prefix just after the '\n' character
        pos += prefixLength + 1;     // advance the position past the newly inserted prefix
    }
    return str;
}

std::string getDispatchInputEventTraceDescription(const InputEvent& inputEvent, uint32_t seq) {
    // For KEY and MOTION events, only print an abbreviated description. For other event types, fall
    // back to the standard description (useful for debugging, but shouldn't happen in practice).
    switch (inputEvent.getType()) {
        case InputEventType::KEY: {
            const KeyEvent& keyEvent = static_cast<const KeyEvent&>(inputEvent);
            return std::format("dispatchInputEvent KeyEvent {} deviceId={} id={} seq={}",
                               KeyEvent::actionToString(keyEvent.getAction()),
                               keyEvent.getDeviceId(), keyEvent.getId(), seq);
        }
        case InputEventType::MOTION: {
            const MotionEvent& motionEvent = static_cast<const MotionEvent&>(inputEvent);
            return std::format("dispatchInputEvent MotionEvent {} deviceId={} "
                               "source={:#x}, historySize={} id={} seq={}",
                               MotionEvent::actionToString(motionEvent.getAction()),
                               motionEvent.getDeviceId(), motionEvent.getSource(),
                               motionEvent.getHistorySize(), motionEvent.getId(), seq);
        }
        default: {
            std::ostringstream description;
            description << "dispatchInputEvent " << inputEvent << " seq=" << seq;
            return description.str();
        }
    }
}

class ScopedGlobalRef {
public:
    ScopedGlobalRef(JNIEnv* env, jobject object) : mObject(env->NewGlobalRef(object)) {}
    jobject get() {
        return mObject;
    }
    ~ScopedGlobalRef() {
        JNIEnv* env = AndroidRuntime::getJNIEnv();
        env->DeleteGlobalRef(mObject);
    }

private:
    jobject mObject;
};

struct ValidatedFrameMetrics {
    int32_t inputEventId;
    int64_t gpuCompletedTime;
    int64_t presentTime;
};

std::optional<ValidatedFrameMetrics> validateAndExtractMetrics(
        const uirenderer::FrameInfoBuffer& buffer) {
    const int32_t inputEventId = static_cast<int32_t>(
            buffer[static_cast<size_t>(uirenderer::FrameInfoIndex::InputEventId)]);
    if (inputEventId == android::os::IInputConstants::INVALID_INPUT_EVENT_ID) {
        return std::nullopt;
    }
    if (IdGenerator::getSource(inputEventId) != IdGenerator::Source::INPUT_READER) {
        return std::nullopt;
    }

    const int64_t presentTime =
            buffer[static_cast<size_t>(uirenderer::FrameInfoIndex::DisplayPresentTime)];
    if (presentTime <= 0) {
        return std::nullopt;
    }
    const int64_t gpuCompletedTime =
            buffer[static_cast<size_t>(uirenderer::FrameInfoIndex::GpuCompleted)];
    const int64_t vsyncId =
            buffer[static_cast<size_t>(uirenderer::FrameInfoIndex::FrameTimelineVsyncId)];
    if (com::android::graphics::libgui::flags::debug_gpu_present_times()) {
        ATRACE_FORMAT_INSTANT("450351988: %s: vsyncId=%" PRId64 " inputEventId=%" PRId32
                              " gpuCompleted=%" PRId64 " presentTime=%" PRId64,
                              __func__, vsyncId, inputEventId, gpuCompletedTime, presentTime);
    }

    if (gpuCompletedTime >= presentTime) {
        const double discrepancy = (gpuCompletedTime - presentTime) * 1E-6;
        if (com::android::graphics::libgui::flags::debug_gpu_present_times()) {
            ATRACE_FORMAT_INSTANT("%s: b/450351988 DETECTED: discrepancy=%.2f ms", __func__,
                                  discrepancy);
        }
        LOG(ERROR) << "Not reporting timeline because gpuCompletedTime is " << discrepancy
                   << "ms ahead of presentTime. FRAME_TIMELINE_VSYNC_ID=" << vsyncId
                   << ", INPUT_EVENT_ID=" << inputEventId;
        return std::nullopt;
    }
    return ValidatedFrameMetrics{inputEventId, gpuCompletedTime, presentTime};
}

} // namespace

class NativeInputEventReceiver;

/**
 * This observer is allowed to outlive the NativeInputEventReceiver, so we must store the receiver
 * inside a wp.
 */
class InputFrameMetricsObserver : public uirenderer::FrameMetricsObserver {
public:
    InputFrameMetricsObserver(wp<NativeInputEventReceiver> receiver)
          : FrameMetricsObserver(/*waitForPresentTime=*/true), mReceiver(receiver) {};
    void notify(const uirenderer::FrameInfoBuffer& buffer) override;

private:
    wp<NativeInputEventReceiver> mReceiver;
};

enum class ReceiverMessageType : decltype(Message::what) {
    OUTBOUND_EVENTS_AVAILABLE,
};

/**
 * The interaction with NativeInputEventReceiver should be done on the main (looper from the
 * provided 'messageQueue') thread. However, there is one exception - the "enqueueTimeline"
 * function, which may be called on any thread.
 *
 * In practice, that means that main/ui thread will interact with NativeInputEventReceiver, and will
 * not obtain any locks, except for when handling outbound events. To receive the timeline
 * information, NativeInputEventReceiver uses FrameMetricsObserver, which notifies on the render
 * thread. To avoid blocking the render thread, the processing of timeline information inside
 * "enqueueTimeline" should be fast.
 *
 * To avoid using explicit locks in this class, thread-safe BlockingQueue is used for storing the
 * outbound events. All of the other processing should happen on the main thread and does not need
 * locking.
 */
class NativeInputEventReceiver final : public LooperCallback, public MessageHandler {
public:
    NativeInputEventReceiver(JNIEnv* env, jobject receiverWeak,
                             std::unique_ptr<InputChannel> inputChannel,
                             const sp<MessageQueue>& messageQueue);

    /**
     * Dispose the receiver. This is roughly equivalent to destroying the receiver. The reason we
     * can't just destroy the receiver is that there are other entities owning refs to this
     * receiver, including the looper (for fd callbacks), and other java callers.
     */
    void dispose();
    status_t finishInputEvent(uint32_t seq, bool handled);
    bool probablyHasInput() const;
    bool consumeBatchedInputEvents(std::optional<nsecs_t> frameTime);
    /**
     * Add a timeline message to the outbound queue to be sent out on the looper thread at some
     * point later. This function may be called on any thread.
     *
     * This function is guaranteed to return fast, thus making it safe for use in time-critical
     * paths.
     *
     * @param inputEventId the id of the input event
     * @param gpuCompletedTime the time at which renderthread finished rendering the frame
     * @param presentTime the time at which the frame was presented on the display
     */
    void enqueueTimeline(int32_t inputEventId, nsecs_t gpuCompletedTime, nsecs_t presentTime);
    status_t consumeEvents(JNIEnv* env, bool consumeBatches, nsecs_t frameTime,
            bool* outConsumedBatch);
    sp<IBinder> getInputChannelToken() const;
    uirenderer::FrameMetricsObserver* getFrameMetricsObserver();
    std::string dump(const char* prefix) const;

protected:
    void onFirstRef() override;

private:
    struct Finish {
        uint32_t seq;
        bool handled;
    };

    struct Timeline {
        int32_t inputEventId;
        std::array<nsecs_t, GraphicsTimeline::SIZE> timeline;
    };
    typedef std::variant<Finish, Timeline> OutboundEvent;

    ScopedGlobalRef mReceiverWeakGlobal;

    // The consumer is created in the constructor, and set to null when the receiver is disposed.
    // This provides the guarantee to the users of receiver that when the receiver is disposed,
    // there will no longer be any input events consumed by the receiver.
    std::unique_ptr<InputConsumer> mInputConsumer;
    sp<MessageQueue> mMessageQueue;
    PreallocatedInputEventFactory mInputEventFactory;
    bool mBatchedInputEventPending;
    const std::string mName;
    int mFdEvents;
    BlockingQueue<OutboundEvent> mOutboundQueue;

    sp<uirenderer::FrameMetricsObserver> mFrameMetricsObserver;
    void setFdEvents(int events);

    status_t processOutboundEvents();
    // From 'LooperCallback'
    int handleEvent(int receiveFd, int events, void* data) override;
    // From 'MessageHandler'
    void handleMessage(const Message& message) override;

    template <typename... Args>
    bool CallStaticMethodWithWeakReceiver(jmethodID methodID, Args... args);
};

template <typename... Args>
bool NativeInputEventReceiver::CallStaticMethodWithWeakReceiver(jmethodID methodID, Args... args) {
    JNIEnv* env = AndroidRuntime::getJNIEnv();
    const bool success = env->CallStaticBooleanMethod(gInputEventReceiverClassInfo.clazz, methodID,
                                                      mReceiverWeakGlobal.get(), args...);
    if (env->ExceptionCheck()) {
        return false;
    }
    if (!success) {
        LOG(WARNING) << "Weak receiver is null for " << mName;
        return false;
    }
    return true;
}

NativeInputEventReceiver::NativeInputEventReceiver(JNIEnv* env, jobject receiverWeak,
                                                   std::unique_ptr<InputChannel> inputChannel,
                                                   const sp<MessageQueue>& messageQueue)
      : mReceiverWeakGlobal(env, receiverWeak),
        mInputConsumer(std::make_unique<InputConsumer>(std::move(inputChannel))),
        mMessageQueue(messageQueue),
        mBatchedInputEventPending(false),
        mName(mInputConsumer->getName()),
        mFdEvents(0) {
    traceBoolVariable("mBatchedInputEventPending", mBatchedInputEventPending);
    if (kDebugDispatchCycle) {
        ALOGD("channel '%s' ~ Initializing input event receiver.", mName.c_str());
    }
}

void NativeInputEventReceiver::onFirstRef() {
    setFdEvents(ALOOPER_EVENT_INPUT);
}

void NativeInputEventReceiver::dispose() {
    if (kDebugDispatchCycle) {
        ALOGD("channel '%s' ~ Disposing input event receiver.", mName.c_str());
    }
    const status_t result = processOutboundEvents();
    if (result != OK) {
        LOG(WARNING) << "channel '" << mName << "' ~ Could not send " << mOutboundQueue.size()
                     << " outbound event(s), status:" << statusToString(result);
    }
    setFdEvents(0);
    // Do not process any more events after the receiver has been disposed.
    mInputConsumer.reset();

    mMessageQueue->getLooper()->removeMessages(this);

    // At this point, the consumer has been destroyed, so no further input processing can be done
    // by this NativeInputEventReceiver object.
}

status_t NativeInputEventReceiver::finishInputEvent(uint32_t seq, bool handled) {
    if (kDebugDispatchCycle) {
        LOG(INFO) << "channel '" << mName << "' ~ Finished input event, seq=" << seq;
    }

    Finish finish{
            .seq = seq,
            .handled = handled,
    };
    mOutboundQueue.emplace(finish);
    return processOutboundEvents();
}

bool NativeInputEventReceiver::probablyHasInput() const {
    if (mInputConsumer == nullptr) {
        return false;
    }
    return mInputConsumer->probablyHasInput();
}

/**
 * Consumes pending batched input events up to the specified frame time.
 *
 * This forces the consumption of batched events (like ACTION_MOVE) that have been
 * accumulated. If a frame time is specified, only events up to that time are consumed.
 * If it is std::nullopt, all available events in the batch are consumed.
 *
 * @param frameTime The presentation time of the frame.
 * @return true if any events were actually consumed and delivered.
 */
bool NativeInputEventReceiver::consumeBatchedInputEvents(std::optional<nsecs_t> frameTime) {
    bool consumedBatch;
    nsecs_t ft = frameTime.value_or(-1);
    JNIEnv* env = AndroidRuntime::getJNIEnv();
    status_t status = consumeEvents(env, /*consumeBatches=*/true, ft, &consumedBatch);
    if (status && status != DEAD_OBJECT && !env->ExceptionCheck()) {
        jniThrowRuntimeException(env,
                                 std::format("Failed to consume batched input event. "
                                             "status={}({})",
                                             statusToString(status), status)
                                         .c_str());
        return false;
    }
    return consumedBatch;
}

void NativeInputEventReceiver::enqueueTimeline(int32_t inputEventId, nsecs_t gpuCompletedTime,
                                               nsecs_t presentTime) {
    if (kDebugDispatchCycle) {
        ALOGD("channel '%s' ~ %s", mName.c_str(), __func__);
    }
    std::array<nsecs_t, GraphicsTimeline::SIZE> graphicsTimeline;
    graphicsTimeline[GraphicsTimeline::GPU_COMPLETED_TIME] = gpuCompletedTime;
    graphicsTimeline[GraphicsTimeline::PRESENT_TIME] = presentTime;
    Timeline timeline{
            .inputEventId = inputEventId,
            .timeline = graphicsTimeline,
    };
    mOutboundQueue.emplace(timeline);
    // We shouldn't be processing the incoming event directly here, since the call may come in on
    // any thread (normally, it would arrive on the render thread).
    // Instead, we notify the looper that there's pending data, and let the events be processed
    // as a Message on the looper thread.
    mMessageQueue->getLooper()
            ->sendMessage(this,
                          Message(ftl::to_underlying(
                                  ReceiverMessageType::OUTBOUND_EVENTS_AVAILABLE)));
}

void NativeInputEventReceiver::setFdEvents(int events) {
    if (mInputConsumer == nullptr) {
        // If disposed, we should stop processing input events, even if there are more input
        // events available for reading in the fd.
        // At the same time, we should stop processing outbound events. It's up to the caller to
        // ensure that dispose happens after 'finishInputEvent' for all input events that have been
        // read has been called (to avoid ANR).
        return;
    }
    if (events == mFdEvents) {
        return;
    }
    const int fd = mInputConsumer->getInputChannelFd();
    int res = 0;
    if (events) {
        res = mMessageQueue->getLooper()->addFd(fd, 0, events, this, nullptr);
    } else {
        res = mMessageQueue->getLooper()->removeFd(fd);
    }
    if (res != -1) {
        mFdEvents = events;
    } else {
        ALOGE("channel '%s' ~ Failed to %s fd for channel", mName.c_str(),
              events ? "add" : "remove");
    }
}

/**
 * Receiver's primary role is to receive input events, but it has an additional duty of sending
 * 'ack' for events (using the call 'finishInputEvent') and reporting input event timeline.
 *
 * If we are looking at the communication between InputPublisher and InputConsumer, we can say that
 * from the InputConsumer's perspective, InputMessage's that are sent from publisher to consumer are
 * called 'inbound / incoming' events, and the InputMessage's sent from InputConsumer to
 * InputPublisher are 'outbound / outgoing' events.
 *
 * NativeInputEventReceiver owns (and acts like) an InputConsumer. So the finish events are outbound
 * from InputEventReceiver (and will be sent to the InputPublisher). Likewise, timeline events are
 * outbound events.
 *
 * In this function, send as many events from 'mOutboundQueue' as possible across the socket to the
 * InputPublisher. If no events are remaining, let the looper know so that it doesn't wake up
 * unnecessarily.
 */
status_t NativeInputEventReceiver::processOutboundEvents() {
    if (mInputConsumer == nullptr) {
        return DEAD_OBJECT;
    }

    while (true) {
        std::optional<OutboundEvent> outbound = mOutboundQueue.popWithTimeout(0ms);
        if (!outbound.has_value()) {
            break;
        }

        status_t status;
        if (std::holds_alternative<Finish>(*outbound)) {
            const Finish& finish = std::get<Finish>(*outbound);
            status = mInputConsumer->sendFinishedSignal(finish.seq, finish.handled);
        } else if (std::holds_alternative<Timeline>(*outbound)) {
            const Timeline& timeline = std::get<Timeline>(*outbound);
            status = mInputConsumer->sendTimeline(timeline.inputEventId, timeline.timeline);
        } else {
            LOG_ALWAYS_FATAL("Unexpected event type in std::variant");
            status = BAD_VALUE;
        }
        if (status == OK) {
            // Successful send. Keep trying to send more
            continue;
        }

        // Publisher is busy, try again later. Put the popped entry back into the queue.
        if (status == WOULD_BLOCK) {
            if (kDebugDispatchCycle) {
                ALOGD("channel '%s' ~ Remaining outbound events: %zu.", mName.c_str(),
                      mOutboundQueue.size());
            }
            mOutboundQueue.emplace(*outbound);
            setFdEvents(ALOOPER_EVENT_INPUT | ALOOPER_EVENT_OUTPUT);
            return WOULD_BLOCK; // try again later
        }

        // Some other error. Give up
        ALOGW("Failed to send outbound event on channel '%s'.  status=%s(%d)", mName.c_str(),
              statusToString(status).c_str(), status);
        if (status != DEAD_OBJECT) {
            JNIEnv* env = AndroidRuntime::getJNIEnv();
            std::string message = StringPrintf("Failed to send outbound event.  status=%s(%d)",
                                               statusToString(status).c_str(), status);
            jniThrowRuntimeException(env, message.c_str());
            mMessageQueue->raiseAndClearException(env, "finishInputEvent");
        }
        return status;
    }

    // The queue is now empty. Tell looper there's no more output to expect.
    setFdEvents(ALOOPER_EVENT_INPUT);
    return OK;
}

int NativeInputEventReceiver::handleEvent(int receiveFd, int events, void* data) {
    // Allowed return values of this function as documented in LooperCallback::handleEvent
    constexpr int REMOVE_CALLBACK = 0;
    constexpr int KEEP_CALLBACK = 1;

    if (events & (ALOOPER_EVENT_ERROR | ALOOPER_EVENT_HANGUP)) {
        // This error typically occurs when the publisher has closed the input channel
        // as part of removing a window or finishing an IME session, in which case
        // the consumer will soon be disposed as well.
        if (kDebugDispatchCycle) {
            ALOGD("channel '%s' ~ Publisher closed input channel or an error occurred. events=0x%x",
                  mName.c_str(), events);
        }
        return REMOVE_CALLBACK;
    }

    if (events & ALOOPER_EVENT_INPUT) {
        JNIEnv* env = AndroidRuntime::getJNIEnv();
        status_t status = consumeEvents(env, /*consumeBatches=*/false, -1, nullptr);
        mMessageQueue->raiseAndClearException(env, "handleReceiveCallback");
        return status == OK || status == NO_MEMORY ? KEEP_CALLBACK : REMOVE_CALLBACK;
    }

    if (events & ALOOPER_EVENT_OUTPUT) {
        const status_t status = processOutboundEvents();
        if (status == OK || status == WOULD_BLOCK) {
            return KEEP_CALLBACK;
        } else {
            return REMOVE_CALLBACK;
        }
    }

    ALOGW("channel '%s' ~ Received spurious callback for unhandled poll event.  events=0x%x",
          mName.c_str(), events);
    return KEEP_CALLBACK;
}

status_t NativeInputEventReceiver::consumeEvents(JNIEnv* env,
        bool consumeBatches, nsecs_t frameTime, bool* outConsumedBatch) {
    if (kDebugDispatchCycle) {
        ALOGD("channel '%s' ~ Consuming input events, consumeBatches=%s, frameTime=%" PRId64,
              mName.c_str(), toString(consumeBatches), frameTime);
    }

    if (consumeBatches) {
        mBatchedInputEventPending = false;
        traceBoolVariable("mBatchedInputEventPending", mBatchedInputEventPending);
    }
    if (outConsumedBatch) {
        *outConsumedBatch = false;
    }

    bool skipCallbacks = false;
    for (;;) {
        // Invoking callbacks may cause the consumer to become null (the user may call "dispose"
        // while processing a callback), so we need to check for nullness on each iteration.
        if (mInputConsumer == nullptr) {
            return DEAD_OBJECT;
        }
        uint32_t seq;
        InputEvent* inputEvent;

        const auto& [result, unfinishedInputMessages] =
                mInputConsumer->consume(&mInputEventFactory, consumeBatches, frameTime, &seq,
                                        &inputEvent);
        status_t status;
        if (result.has_value()) {
            status = OK;
        } else {
            status = result.error();
        }

        for (const InputMessage& msg : unfinishedInputMessages) {
            // We ignore the result here as we are concerned with the status of the
            // socket read in our function, whereas this result is related to the
            // socket write status. On failure, processOutboundEvents will keep retrying
            // until the finish is sent from the outbound queue.
            finishInputEvent(msg.header.seq, /*handled=*/false);
        }

        if (status != OK && status != WOULD_BLOCK) {
            ALOGE("channel '%s' ~ Failed to consume input event.  status=%s(%d)", mName.c_str(),
                  statusToString(status).c_str(), status);
            return status;
        }

        if (status == WOULD_BLOCK) {
            if (!skipCallbacks && !mBatchedInputEventPending && mInputConsumer->hasPendingBatch()) {
                // There is a pending batch.  Come back later.
                mBatchedInputEventPending = true;
                traceBoolVariable("mBatchedInputEventPending", mBatchedInputEventPending);
                if (kDebugDispatchCycle) {
                    ALOGD("channel '%s' ~ Dispatching batched input event pending notification.",
                          mName.c_str());
                }

                if (!CallStaticMethodWithWeakReceiver(gInputEventReceiverClassInfo
                                                              .dispatchBatchedInputEventPending,
                                                      mInputConsumer->getPendingBatchSource())) {
                    LOG(ERROR) << "Exception dispatching batched input events for " << mName;
                    mBatchedInputEventPending = false; // try again later
                    traceBoolVariable("mBatchedInputEventPending", mBatchedInputEventPending);
                }
            }
            return OK;
        }
        assert(inputEvent);

        if (!skipCallbacks) {
            ScopedLocalRef<jobject> inputEventObj(env);
            switch (inputEvent->getType()) {
                case InputEventType::KEY:
                    if (kDebugDispatchCycle) {
                        ALOGD("channel '%s' ~ Received key event.", mName.c_str());
                    }
                    inputEventObj =
                            android_view_KeyEvent_obtainAsCopy(env,
                                                               static_cast<KeyEvent&>(*inputEvent));
                    break;

                case InputEventType::MOTION: {
                    if (kDebugDispatchCycle) {
                        ALOGD("channel '%s' ~ Received motion event.", mName.c_str());
                    }
                    const MotionEvent& motionEvent = static_cast<const MotionEvent&>(*inputEvent);
                    if ((motionEvent.getAction() & AMOTION_EVENT_ACTION_MOVE) && outConsumedBatch) {
                        *outConsumedBatch = true;
                    }
                    inputEventObj = android_view_MotionEvent_obtainAsCopy(env, motionEvent);
                    break;
                }
                case InputEventType::FOCUS: {
                    FocusEvent* focusEvent = static_cast<FocusEvent*>(inputEvent);
                    LOG_IF(DEBUG, kDebugDispatchCycle)
                            << "channel '" << mName << "' ~ Received focus event: hasFocus="
                            << toString(focusEvent->getHasFocus())
                            << ", direction=" << android::os::toString(focusEvent->getDirection())
                            << ".";
                    CallStaticMethodWithWeakReceiver(gInputEventReceiverClassInfo
                                                             .dispatchFocusEvent,
                                                     seq,
                                                     static_cast<jboolean>(
                                                             focusEvent->getHasFocus()),
                                                     static_cast<jint>(focusEvent->getDirection()));
                    continue;
                }
                case InputEventType::CAPTURE: {
                    const CaptureEvent* captureEvent = static_cast<CaptureEvent*>(inputEvent);
                    if (kDebugDispatchCycle) {
                        ALOGD("channel '%s' ~ Received capture event: pointerCaptureEnabled=%s",
                              mName.c_str(), toString(captureEvent->getPointerCaptureEnabled()));
                    }
                    CallStaticMethodWithWeakReceiver(gInputEventReceiverClassInfo
                                                             .dispatchPointerCaptureEvent,
                                                     seq,
                                                     jboolean(
                                                             captureEvent
                                                                     ->getPointerCaptureEnabled()));
                    continue;
                }
                case InputEventType::DRAG: {
                    const DragEvent* dragEvent = static_cast<DragEvent*>(inputEvent);
                    if (kDebugDispatchCycle) {
                        ALOGD("channel '%s' ~ Received drag event: isExiting=%s", mName.c_str(),
                              toString(dragEvent->isExiting()));
                    }
                    CallStaticMethodWithWeakReceiver(gInputEventReceiverClassInfo.dispatchDragEvent,
                                                     seq, jboolean(dragEvent->isExiting()),
                                                     dragEvent->getX(), dragEvent->getY(),
                                                     static_cast<jint>(
                                                             dragEvent->getDisplayId().val()),
                                                     static_cast<jint>(dragEvent->getSource()),
                                                     static_cast<jint>(dragEvent->getMetaState()));
                    continue;
                }
                case InputEventType::TOUCH_MODE: {
                    const TouchModeEvent* touchModeEvent = static_cast<TouchModeEvent*>(inputEvent);
                    if (kDebugDispatchCycle) {
                        ALOGD("channel '%s' ~ Received touch mode event: isInTouchMode=%s",
                              mName.c_str(), toString(touchModeEvent->isInTouchMode()));
                    }
                    CallStaticMethodWithWeakReceiver(gInputEventReceiverClassInfo
                                                             .dispatchTouchModeChanged,
                                                     seq,
                                                     jboolean(touchModeEvent->isInTouchMode()));
                    continue;
                }

            default:
                assert(false); // InputConsumer should prevent this from ever happening
            }

            if (inputEventObj.get()) {
                if (kDebugDispatchCycle) {
                    ALOGD("channel '%s' ~ Dispatching input event.", mName.c_str());
                }
                if (ATRACE_ENABLED()) {
                    std::string description =
                            getDispatchInputEventTraceDescription(*inputEvent, seq);
                    ATRACE_BEGIN(description.c_str());
                }
                if (!CallStaticMethodWithWeakReceiver(gInputEventReceiverClassInfo
                                                              .dispatchInputEvent,
                                                      seq, inputEventObj.get())) {
                    skipCallbacks = true;
                }
                ATRACE_END();
            } else {
                ALOGW("channel '%s' ~ Failed to obtain event object.", mName.c_str());
                skipCallbacks = true;
            }
        }
    }
}

sp<IBinder> NativeInputEventReceiver::getInputChannelToken() const {
    return mInputConsumer->getInputChannelToken();
}

void NativeInputEventReceiver::handleMessage(const Message& message) {
    switch (ReceiverMessageType(message.what)) {
        case ReceiverMessageType::OUTBOUND_EVENTS_AVAILABLE: {
            processOutboundEvents();
        }
    }
}

uirenderer::FrameMetricsObserver* NativeInputEventReceiver::getFrameMetricsObserver() {
    // Lazy initialization, in case the user does not want to register the observer
    if (mFrameMetricsObserver == nullptr) {
        mFrameMetricsObserver = sp<InputFrameMetricsObserver>::make(this);
    }
    return mFrameMetricsObserver.get();
}

std::string NativeInputEventReceiver::dump(const char* prefix) const {
    std::string out;
    std::string consumerDump =
            mInputConsumer != nullptr ? "\n" + addPrefix(mInputConsumer->dump(), "  ") : " <null>";
    out += "mInputConsumer:" + consumerDump + "\n";

    out += "mBatchedInputEventPending: " + constToString(mBatchedInputEventPending) + "\n";
    out = out + "mOutboundQueue:\n";
    out += mOutboundQueue.dump([](const OutboundEvent& outbound) {
        if (std::holds_alternative<Finish>(outbound)) {
            const Finish& finish = std::get<Finish>(outbound);
            return StringPrintf("  Finish: seq=%" PRIu32 " handled=%s\n", finish.seq,
                                toString(finish.handled));
        } else if (std::holds_alternative<Timeline>(outbound)) {
            const Timeline& timeline = std::get<Timeline>(outbound);
            return StringPrintf("  Timeline: inputEventId=%" PRId32 " gpuCompletedTime=%" PRId64
                                ", presentTime=%" PRId64 "\n",
                                timeline.inputEventId,
                                timeline.timeline[GraphicsTimeline::GPU_COMPLETED_TIME],
                                timeline.timeline[GraphicsTimeline::PRESENT_TIME]);
        }
        return std::string("Invalid type found in OutboundEvent");
    });
    if (mOutboundQueue.empty()) {
        out = out + "  <empty>\n";
    }
    return addPrefix(out, prefix);
}

void InputFrameMetricsObserver::notify(const uirenderer::FrameInfoBuffer& buffer) {
    auto metrics = validateAndExtractMetrics(buffer);
    if (!metrics.has_value()) {
        return;
    }
    sp<NativeInputEventReceiver> receiver = mReceiver.promote();
    if (receiver == nullptr) {
        return;
    }
    receiver->enqueueTimeline(metrics->inputEventId, metrics->gpuCompletedTime,
                              metrics->presentTime);
}

class NativeInputEventReceiver2;

class InputFrameMetricsObserver2 : public uirenderer::FrameMetricsObserver {
public:
    InputFrameMetricsObserver2(wp<InputConsumerNoResampling::TimelinePublisher> publisher)
          : FrameMetricsObserver(/*waitForPresentTime=*/true), mPublisher(std::move(publisher)) {}
    void notify(const uirenderer::FrameInfoBuffer& buffer) override;

private:
    wp<InputConsumerNoResampling::TimelinePublisher> mPublisher;
};

/**
 * The interaction with NativeInputEventReceiver2 should be done on the main (looper from the
 * provided 'messageQueue') thread. However, there is one exception - the "enqueueTimeline"
 * function, which may be called on any thread.
 */
class NativeInputEventReceiver2 final : public InputConsumerCallbacks {
public:
    NativeInputEventReceiver2(JNIEnv* env, jobject receiverWeak,
                              std::unique_ptr<InputChannel> inputChannel,
                              const sp<MessageQueue>& messageQueue);
    void dispose();
    void finishInputEvent(uint32_t seq, bool handled);
    bool probablyHasInput() const;
    bool consumeBatchedInputEvents(std::optional<nsecs_t> frameTime);
    sp<IBinder> getInputChannelToken() const;
    uirenderer::FrameMetricsObserver* getFrameMetricsObserver();
    std::string dump(const char* prefix) const;

protected:
    ~NativeInputEventReceiver2() override;
    void onFirstRef() override;

private:
    ScopedGlobalRef mReceiverWeakGlobal;
    std::unique_ptr<InputConsumerNoResampling> mInputConsumer;
    // Temporary variables used to pass the constructor arguments to onFirstRef().
    // They are moved and nullified immediately after mInputConsumer is constructed.
    std::unique_ptr<InputChannel> mInputChannel;
    sp<Looper> mLooper;

    sp<uirenderer::FrameMetricsObserver> mFrameMetricsObserver;

    std::string getInputChannelName() const {
        return mInputConsumer != nullptr ? mInputConsumer->getName() : "<null>";
    }

    template <typename... Args>
    bool CallStaticMethodWithWeakReceiver(jmethodID methodID, Args... args);

    // InputConsumerCallbacks interface
    std::expected<void, status_t> onKeyEvent(std::unique_ptr<KeyEvent> event,
                                             uint32_t seq) override;
    std::expected<void, status_t> onMotionEvent(std::unique_ptr<MotionEvent> event,
                                                uint32_t seq) override;
    std::expected<void, status_t> onBatchedInputEventPending(int32_t pendingBatchSource) override;
    std::expected<void, status_t> onFocusEvent(std::unique_ptr<FocusEvent> event,
                                               uint32_t seq) override;
    std::expected<void, status_t> onCaptureEvent(std::unique_ptr<CaptureEvent> event,
                                                 uint32_t seq) override;
    std::expected<void, status_t> onDragEvent(std::unique_ptr<DragEvent> event,
                                              uint32_t seq) override;
    std::expected<void, status_t> onTouchModeEvent(std::unique_ptr<TouchModeEvent> event,
                                                   uint32_t seq) override;
};

class InputEventReceiverWrapper : public RefBase {
public:
    InputEventReceiverWrapper(JNIEnv* env, jobject receiverWeak,
                              std::unique_ptr<InputChannel> inputChannel,
                              const sp<MessageQueue>& messageQueue);
    void dispose();
    void finishInputEvent(uint32_t seq, bool handled);
    bool probablyHasInput() const;
    bool consumeBatchedInputEvents(std::optional<nsecs_t> frameTime);
    uirenderer::FrameMetricsObserver* getFrameMetricsObserver();
    sp<IBinder> getInputChannelToken() const;
    std::string dump(const char* prefix) const;

private:
    std::variant<sp<NativeInputEventReceiver>, sp<NativeInputEventReceiver2>> mReceiver;
};

template <typename... Args>
bool NativeInputEventReceiver2::CallStaticMethodWithWeakReceiver(jmethodID methodID, Args... args) {
    JNIEnv* env = AndroidRuntime::getJNIEnv();
    const bool success = env->CallStaticBooleanMethod(gInputEventReceiverClassInfo.clazz, methodID,
                                                      mReceiverWeakGlobal.get(), args...);
    if (env->ExceptionCheck()) {
        LOG(ERROR) << "Exception in NativeInputEventReceiver callbacks";
        return false;
    }
    if (!success) {
        LOG(WARNING) << "Weak receiver is null for " << getInputChannelName();
        return false;
    }
    return true;
}

NativeInputEventReceiver2::NativeInputEventReceiver2(JNIEnv* env, jobject receiverWeak,
                                                     std::unique_ptr<InputChannel> inputChannel,
                                                     const sp<MessageQueue>& messageQueue)
      : mReceiverWeakGlobal(env, receiverWeak),
        mInputChannel(std::move(inputChannel)),
        mLooper(messageQueue->getLooper()) {
    if (kDebugDispatchCycle) {
        LOG(DEBUG) << "channel '" << mInputChannel->getName()
                   << "' ~ Initializing input event receiver.";
    }
}

NativeInputEventReceiver2::~NativeInputEventReceiver2() {}

void NativeInputEventReceiver2::onFirstRef() {
    // The consumer immediately registers the input channel FD with the looper.
    // If there is already data in the channel, the looper thread can invoke
    // our callbacks immediately. To prevent this race condition where callbacks
    // fire before NativeInputEventReceiver2 is fully constructed and ready,
    // we delay construction of the consumer until onFirstRef().
    mInputConsumer = std::make_unique<
            InputConsumerNoResampling>(std::move(mInputChannel), std::move(mLooper),
                                       /*callbacks=*/this, [](const InputMessage& initialMsg) {
                                           return std::make_unique<LegacyResampler>(initialMsg);
                                       });
}

void NativeInputEventReceiver2::dispose() {
    if (mInputConsumer) {
        // We don't explicitly reset the consumer's unique_ptr here because dispose may be called
        // whilst there are pending callbacks (e.g. the application might call dispose()
        // synchronously from within the input event callback itself). If we were to delete the
        // consumer here while it is still in the middle of processing an event on the call stack,
        // it would cause a Use-After-Free when control returns to the consumer's read loop.
        // Instead, we just call stopProcessing() to remove it from the Looper, and rely on the
        // receiver's lifetime (which is protected during the callback by a strong pointer) to
        // safely keep the consumer alive until it's done.
        mInputConsumer->stopProcessing();
    }
}

std::expected<void, status_t> NativeInputEventReceiver2::onKeyEvent(std::unique_ptr<KeyEvent> event,
                                                                    uint32_t seq) {
    JNIEnv* env = AndroidRuntime::getJNIEnv();
    ScopedLocalRef<jobject> inputEventObj = android_view_KeyEvent_obtainAsCopy(env, *event);
    if (inputEventObj.get()) {
        if (ATRACE_ENABLED()) {
            std::string description = getDispatchInputEventTraceDescription(*event, seq);
            ATRACE_BEGIN(description.c_str());
        }
        const bool success =
                CallStaticMethodWithWeakReceiver(gInputEventReceiverClassInfo.dispatchInputEvent,
                                                 seq, inputEventObj.get());
        ATRACE_END();
        if (!success) {
            LOG(ERROR) << "Failed to dispatch key event to Java";
            return std::unexpected(UNKNOWN_ERROR);
        }
    } else {
        LOG(WARNING) << "channel '" << getInputChannelName()
                     << "' ~ Failed to obtain event object.";
        return {/* OK */};
    }
    return {/* OK */};
}

std::expected<void, status_t> NativeInputEventReceiver2::onMotionEvent(
        std::unique_ptr<MotionEvent> event, uint32_t seq) {
    JNIEnv* env = AndroidRuntime::getJNIEnv();

    const std::string traceDescription =
            ATRACE_ENABLED() ? getDispatchInputEventTraceDescription(*event, seq) : "";

    ScopedLocalRef<jobject> inputEventObj =
            android_view_MotionEvent_obtainFromNative(env, std::move(event));
    if (inputEventObj.get()) {
        if (ATRACE_ENABLED()) {
            ATRACE_BEGIN(traceDescription.c_str());
        }
        const bool success =
                CallStaticMethodWithWeakReceiver(gInputEventReceiverClassInfo.dispatchInputEvent,
                                                 seq, inputEventObj.get());
        ATRACE_END();
        if (!success) {
            LOG(ERROR) << "Failed to dispatch motion event to Java";
            return std::unexpected(UNKNOWN_ERROR);
        }
    } else {
        LOG(WARNING) << "channel '" << getInputChannelName()
                     << "' ~ Failed to obtain event object.";
        return {/* OK */};
    }
    return {/* OK */};
}

std::expected<void, status_t> NativeInputEventReceiver2::onBatchedInputEventPending(
        int32_t pendingBatchSource) {
    if (!CallStaticMethodWithWeakReceiver(gInputEventReceiverClassInfo
                                                  .dispatchBatchedInputEventPending,
                                          pendingBatchSource)) {
        LOG(ERROR) << "Failed to dispatch batched input event pending to Java";
        return std::unexpected(UNKNOWN_ERROR);
    }
    return {/* OK */};
}

std::expected<void, status_t> NativeInputEventReceiver2::onFocusEvent(
        std::unique_ptr<FocusEvent> event, uint32_t seq) {
    if (!CallStaticMethodWithWeakReceiver(gInputEventReceiverClassInfo.dispatchFocusEvent, seq,
                                          static_cast<jboolean>(event->getHasFocus()),
                                          static_cast<jint>(event->getDirection()))) {
        LOG(ERROR) << "Failed to dispatch focus event to Java";
        return std::unexpected(UNKNOWN_ERROR);
    }
    return {/* OK */};
}

std::expected<void, status_t> NativeInputEventReceiver2::onCaptureEvent(
        std::unique_ptr<CaptureEvent> event, uint32_t seq) {
    if (!CallStaticMethodWithWeakReceiver(gInputEventReceiverClassInfo.dispatchPointerCaptureEvent,
                                          seq, jboolean(event->getPointerCaptureEnabled()))) {
        LOG(ERROR) << "Failed to dispatch capture event to Java";
        return std::unexpected(UNKNOWN_ERROR);
    }
    return {/* OK */};
}

std::expected<void, status_t> NativeInputEventReceiver2::onDragEvent(
        std::unique_ptr<DragEvent> event, uint32_t seq) {
    if (!CallStaticMethodWithWeakReceiver(gInputEventReceiverClassInfo.dispatchDragEvent, seq,
                                          jboolean(event->isExiting()), event->getX(),
                                          event->getY(),
                                          static_cast<jint>(event->getDisplayId().val()),
                                          static_cast<jint>(event->getSource()),
                                          event->getMetaState())) {
        LOG(ERROR) << "Failed to dispatch drag event to Java";
        return std::unexpected(UNKNOWN_ERROR);
    }
    return {/* OK */};
}

std::expected<void, status_t> NativeInputEventReceiver2::onTouchModeEvent(
        std::unique_ptr<TouchModeEvent> event, uint32_t seq) {
    if (!CallStaticMethodWithWeakReceiver(gInputEventReceiverClassInfo.dispatchTouchModeChanged,
                                          seq, jboolean(event->isInTouchMode()))) {
        LOG(ERROR) << "Failed to dispatch touch mode event to Java";
        return std::unexpected(UNKNOWN_ERROR);
    }
    return {/* OK */};
}

void NativeInputEventReceiver2::finishInputEvent(uint32_t seq, bool handled) {
    if (mInputConsumer) mInputConsumer->finishInputEvent(seq, handled);
}

bool NativeInputEventReceiver2::probablyHasInput() const {
    if (mInputConsumer == nullptr) {
        return false;
    }
    return mInputConsumer->probablyHasInput();
}

bool NativeInputEventReceiver2::consumeBatchedInputEvents(std::optional<nsecs_t> frameTime) {
    if (mInputConsumer) {
        std::optional<nsecs_t> requestedFrameTime =
                (frameTime && *frameTime >= 0) ? frameTime : std::nullopt;
        std::expected<bool, status_t> result =
                mInputConsumer->consumeBatchedInputEvents(requestedFrameTime);
        if (result.has_value()) {
            return *result;
        } else {
            ALOGE("Failed to consume batched input events: %d", result.error());
            return false;
        }
    }
    return false;
}

sp<IBinder> NativeInputEventReceiver2::getInputChannelToken() const {
    if (mInputConsumer == nullptr) {
        return nullptr;
    }
    return mInputConsumer->getInputChannelToken();
}

uirenderer::FrameMetricsObserver* NativeInputEventReceiver2::getFrameMetricsObserver() {
    if (mInputConsumer == nullptr) {
        return nullptr;
    }
    // Lazy initialization, in case the user does not want to register the observer
    if (mFrameMetricsObserver == nullptr) {
        mFrameMetricsObserver =
                sp<InputFrameMetricsObserver2>::make(mInputConsumer->getTimelinePublisher());
    }
    return mFrameMetricsObserver.get();
}

std::string NativeInputEventReceiver2::dump(const char* prefix) const {
    std::string consumerDump =
            addPrefix(mInputConsumer != nullptr ? mInputConsumer->dump() : "<null>", "  ");
    return addPrefix(consumerDump, prefix);
}

void InputFrameMetricsObserver2::notify(const uirenderer::FrameInfoBuffer& buffer) {
    auto metrics = validateAndExtractMetrics(buffer);
    if (!metrics.has_value()) {
        return;
    }
    sp<InputConsumerNoResampling::TimelinePublisher> publisher = mPublisher.promote();
    if (publisher == nullptr) {
        return;
    }
    publisher->enqueueTimeline(metrics->inputEventId, metrics->gpuCompletedTime,
                               metrics->presentTime);
}

InputEventReceiverWrapper::InputEventReceiverWrapper(JNIEnv* env, jobject receiverWeak,
                                                     std::unique_ptr<InputChannel> inputChannel,
                                                     const sp<MessageQueue>& messageQueue) {
    const bool useLegacy = !com::android::input::flags::migrate_to_new_input_consumer();
    if (useLegacy) {
        mReceiver = sp<NativeInputEventReceiver>(
                new NativeInputEventReceiver(env, receiverWeak, std::move(inputChannel),
                                             messageQueue));
    } else {
        mReceiver = sp<NativeInputEventReceiver2>(
                new NativeInputEventReceiver2(env, receiverWeak, std::move(inputChannel),
                                              messageQueue));
    }
}

void InputEventReceiverWrapper::dispose() {
    std::visit(
            [](auto& receiver) {
                if (receiver) {
                    receiver->dispose();
                }
            },
            mReceiver);
}

void InputEventReceiverWrapper::finishInputEvent(uint32_t seq, bool handled) {
    if (std::holds_alternative<sp<NativeInputEventReceiver>>(mReceiver)) {
        sp<NativeInputEventReceiver> receiver = std::get<sp<NativeInputEventReceiver>>(mReceiver);
        status_t status = receiver->finishInputEvent(seq, handled);
        if (status != OK && status != WOULD_BLOCK && status != DEAD_OBJECT) {
            JNIEnv* env = AndroidRuntime::getJNIEnv();
            jniThrowRuntimeException(env,
                                     std::format("Failed to finish input event. status={}({})",
                                                 statusToString(status), status)
                                             .c_str());
        }
    } else { // NativeInputEventReceiver2
        sp<NativeInputEventReceiver2> receiver = std::get<sp<NativeInputEventReceiver2>>(mReceiver);
        receiver->finishInputEvent(seq, handled);
    }
}

bool InputEventReceiverWrapper::probablyHasInput() const {
    return std::visit(
            [](const auto& receiver) -> bool {
                if (receiver) {
                    return receiver->probablyHasInput();
                }
                return false;
            },
            mReceiver);
}

bool InputEventReceiverWrapper::consumeBatchedInputEvents(std::optional<nsecs_t> frameTime) {
    return std::visit(
            [frameTime](auto& receiver) -> bool {
                if (receiver) {
                    return receiver->consumeBatchedInputEvents(frameTime);
                }
                return false;
            },
            mReceiver);
}

uirenderer::FrameMetricsObserver* InputEventReceiverWrapper::getFrameMetricsObserver() {
    return std::visit(
            [](auto& receiver) -> uirenderer::FrameMetricsObserver* {
                if (receiver) {
                    return receiver->getFrameMetricsObserver();
                }
                return nullptr;
            },
            mReceiver);
}

sp<IBinder> InputEventReceiverWrapper::getInputChannelToken() const {
    return std::visit(
            [](const auto& receiver) -> sp<IBinder> {
                if (receiver) {
                    return receiver->getInputChannelToken();
                }
                return nullptr;
            },
            mReceiver);
}

std::string InputEventReceiverWrapper::dump(const char* prefix) const {
    return std::visit(
            [prefix](const auto& receiver) -> std::string {
                if (receiver) {
                    return receiver->dump(prefix);
                }
                return "<null>";
            },
            mReceiver);
}

static jlong nativeInit(JNIEnv* env, jclass clazz, jobject receiverWeak, jobject inputChannelObj,
                        jobject messageQueueObj) {
    std::unique_ptr<InputChannel> inputChannel =
            android_view_InputChannel_extractInputChannel(env, inputChannelObj);
    if (inputChannel == nullptr) {
        jniThrowRuntimeException(env, "InputChannel is not initialized.");
        return 0;
    }

    sp<MessageQueue> messageQueue = android_os_MessageQueue_getMessageQueue(env, messageQueueObj);
    if (messageQueue == nullptr) {
        jniThrowRuntimeException(env, "MessageQueue is not initialized.");
        return 0;
    }

    sp<InputEventReceiverWrapper> receiver =
            sp<InputEventReceiverWrapper>::make(env, receiverWeak, std::move(inputChannel),
                                                messageQueue);

    receiver->incStrong(gInputEventReceiverClassInfo.clazz); // retain a reference for the object
    return reinterpret_cast<jlong>(receiver.get());
}

static void nativeDispose(JNIEnv* env, jclass clazz, jlong receiverPtr, jboolean finalized) {
    LOG_ALWAYS_FATAL_IF(finalized && com::android::input::flags::enforce_dispose_before_finalize(),
                        "InputEventReceiver was finalized without being disposed");
    sp<InputEventReceiverWrapper> receiver =
            reinterpret_cast<InputEventReceiverWrapper*>(receiverPtr);
    receiver->dispose();
    receiver->decStrong(gInputEventReceiverClassInfo.clazz); // drop reference held by the object
}

static void nativeFinishInputEvent(JNIEnv* env, jclass clazz, jlong receiverPtr, jint seq,
                                   jboolean handled) {
    sp<InputEventReceiverWrapper> receiver =
            reinterpret_cast<InputEventReceiverWrapper*>(receiverPtr);
    receiver->finishInputEvent(seq, handled);
}

static bool nativeProbablyHasInput(JNIEnv* env, jclass clazz, jlong receiverPtr) {
    sp<InputEventReceiverWrapper> receiver =
            reinterpret_cast<InputEventReceiverWrapper*>(receiverPtr);
    return receiver->probablyHasInput();
}

static jboolean nativeConsumeBatchedInputEvents(JNIEnv* env, jclass clazz, jlong receiverPtr,
                                                jlong frameTimeNanos) {
    sp<InputEventReceiverWrapper> receiver =
            reinterpret_cast<InputEventReceiverWrapper*>(receiverPtr);
    return receiver->consumeBatchedInputEvents(frameTimeNanos);
}

static jobject nativeGetToken(JNIEnv* env, jclass clazz, jlong receiverPtr) {
    sp<InputEventReceiverWrapper> receiver =
            reinterpret_cast<InputEventReceiverWrapper*>(receiverPtr);
    return javaObjectForIBinder(env, receiver->getInputChannelToken());
}

static jlong nativeGetFrameMetricsObserver(JNIEnv* env, jclass clazz, jlong receiverPtr) {
    sp<InputEventReceiverWrapper> receiver =
            reinterpret_cast<InputEventReceiverWrapper*>(receiverPtr);
    return reinterpret_cast<jlong>(receiver->getFrameMetricsObserver());
}

static jstring nativeDump(JNIEnv* env, jclass clazz, jlong receiverPtr, jstring prefix) {
    sp<InputEventReceiverWrapper> receiver =
            reinterpret_cast<InputEventReceiverWrapper*>(receiverPtr);
    ScopedUtfChars prefixChars(env, prefix);
    return env->NewStringUTF(receiver->dump(prefixChars.c_str()).c_str());
}

static const JNINativeMethod gMethods[] = {
        /* name, signature, funcPtr */
        {"nativeInit",
         "(Ljava/lang/ref/WeakReference;Landroid/view/InputChannel;Landroid/os/MessageQueue;)J",
         (void*)nativeInit},
        {"nativeDispose", "(JZ)V", (void*)nativeDispose},
        {"nativeFinishInputEvent", "(JIZ)V", (void*)nativeFinishInputEvent},
        {"nativeProbablyHasInput", "(J)Z", (void*)nativeProbablyHasInput},
        {"nativeConsumeBatchedInputEvents", "(JJ)Z", (void*)nativeConsumeBatchedInputEvents},
        {"nativeGetToken", "(J)Landroid/os/IBinder;", (void*)nativeGetToken},
        {"nativeGetFrameMetricsObserver", "(J)J", (void*)nativeGetFrameMetricsObserver},
        {"nativeDump", "(JLjava/lang/String;)Ljava/lang/String;", (void*)nativeDump},
};

int register_android_view_InputEventReceiver(JNIEnv* env) {
    int res = RegisterMethodsOrDie(env, "android/view/InputEventReceiver",
            gMethods, NELEM(gMethods));

    jclass clazz = FindClassOrDie(env, "android/view/InputEventReceiver");
    gInputEventReceiverClassInfo.clazz = MakeGlobalRefOrDie(env, clazz);

    gInputEventReceiverClassInfo.dispatchInputEvent =
            GetStaticMethodIDOrDie(env, gInputEventReceiverClassInfo.clazz, "dispatchInputEvent",
                                   "(Ljava/lang/ref/WeakReference;ILandroid/view/InputEvent;)Z");
    gInputEventReceiverClassInfo.dispatchFocusEvent =
            GetStaticMethodIDOrDie(env, gInputEventReceiverClassInfo.clazz, "dispatchFocusEvent",
                                   "(Ljava/lang/ref/WeakReference;IZI)Z");
    gInputEventReceiverClassInfo.dispatchPointerCaptureEvent =
            GetStaticMethodIDOrDie(env, gInputEventReceiverClassInfo.clazz,
                                   "dispatchPointerCaptureEvent",
                                   "(Ljava/lang/ref/WeakReference;IZ)Z");
    gInputEventReceiverClassInfo.dispatchDragEvent =
            GetStaticMethodIDOrDie(env, gInputEventReceiverClassInfo.clazz, "dispatchDragEvent",
                                   "(Ljava/lang/ref/WeakReference;IZFFIII)Z");
    gInputEventReceiverClassInfo.dispatchTouchModeChanged =
            GetStaticMethodIDOrDie(env, gInputEventReceiverClassInfo.clazz,
                                   "dispatchTouchModeChanged",
                                   "(Ljava/lang/ref/WeakReference;IZ)Z");
    gInputEventReceiverClassInfo.dispatchBatchedInputEventPending =
            GetStaticMethodIDOrDie(env, gInputEventReceiverClassInfo.clazz,
                                   "dispatchBatchedInputEventPending",
                                   "(Ljava/lang/ref/WeakReference;I)Z");

    return res;
}

} // namespace android
