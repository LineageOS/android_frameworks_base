package com.android.extensions.safetyevaluator;

import com.android.extensions.safetyevaluator.SafetyEvaluationResult;

/**
 * Internal callback interface invoked by system server upon completing an event evaluation
 * or encountering an error.
 */
oneway interface ISafetyEvaluatorCallback {
    /** Delivers the evaluation decision result back to caller. */
    void onEvaluationResult(in SafetyEvaluationResult result);

    /** Delivers a pipeline evaluation error code back to caller. */
    void onEvaluationError(int errorCode);
}
