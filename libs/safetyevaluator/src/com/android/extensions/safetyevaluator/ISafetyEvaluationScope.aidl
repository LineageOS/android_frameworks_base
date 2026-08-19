package com.android.extensions.safetyevaluator;

import com.android.extensions.safetyevaluator.ISafetyEvaluatorCallback;
import com.android.extensions.safetyevaluator.events.SafetyEvent;

/**
 * System server interface representing an active, two-hop safety evaluation scope.
 */
oneway interface ISafetyEvaluationScope {
    /** Dispatches a multi-modal SafetyEvent asynchronously for evaluation. */
    void evaluateEvent(in SafetyEvent event, in ISafetyEvaluatorCallback callback);

    /** Cancels an in-flight safety event evaluation by its unique event ID. */
    void cancelEvent(in String eventId);

    /** Terminates the evaluation scope and releases associated server resources. */
    void close();
}
