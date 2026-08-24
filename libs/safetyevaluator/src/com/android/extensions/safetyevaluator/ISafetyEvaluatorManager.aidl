package com.android.extensions.safetyevaluator;

import com.android.extensions.safetyevaluator.ISafetyEvaluationScope;

/**
 * System server interface for opening active safety evaluation scopes.
 *
 * @hide
 */
interface ISafetyEvaluatorManager {
    /** Opens a new evaluation scope associated with the given client token. */
    ISafetyEvaluationScope openEvaluationScope(in IBinder clientToken);
}
