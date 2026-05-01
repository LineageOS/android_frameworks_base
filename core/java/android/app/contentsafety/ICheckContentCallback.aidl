package android.app.contentsafety;

import android.os.Bundle;
import android.app.contentsafety.ContentClassificationResult;

/**
  * Callback for receiving the result of a content check.
  * Interface for a ICheckContentCallback for receiving response from ContentSafetyService when
  * CheckContent is executed against the provided feature.
  *
  * @hide
  */
oneway interface ICheckContentCallback {

    /**
     * @deprecated Use {@link onClassification(List<ContentClassificationResult>) ...)} instead

     * Called with the result of the content check.
     * @param result A bundle where keys are string representations of feature types, and values are
     *     lists of {@link android.app.contentsafety.ContentSafetyManager.CheckContentStatus} codes.
     */
    @JavaPassthrough(annotation="@android.annotation.FlaggedApi(android.app.contentsafety.flags.Flags.FLAG_CONTENT_SAFETY_API_V2)")
    void onResult(in Bundle result) = 1;

    /*
     * Called when classification results are ready.
     */
    @JavaPassthrough(annotation="@android.annotation.FlaggedApi(android.app.contentsafety.flags.Flags.FLAG_CONTENT_SAFETY_API_V2)")
    void onClassification(in List<ContentClassificationResult> result) = 2;

    /*
     * Called when classification is completed for all items in the provided input list.
     */
    @JavaPassthrough(annotation="@android.annotation.FlaggedApi(android.app.contentsafety.flags.Flags.FLAG_CONTENT_SAFETY_API_V2)")
    void onClassificationComplete() = 3;

}
