package android.os;

/**
 * Generic interface for querying hardware and firmware safe boot / safe mode policies.
 *
 * @hide
 */
interface ISafeBootService {
    /**
     * Returns true if booting into safe mode is disabled/blocked by hardware,
     * firmware, or developer mode policy.
     */
    boolean isSafeModeDisabled();
}
