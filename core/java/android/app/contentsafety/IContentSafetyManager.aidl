package android.app.contentsafety;

import java.util.List;
import android.content.LocusId;
import android.os.Bundle;
import com.android.internal.infra.AndroidFuture;
import android.app.contentsafety.ClassifiableContent;
import android.app.contentsafety.ICheckContentCallback;
import android.app.contentsafety.IIsFeatureEnabledCallback;

/**
* Interface for ContentSafetyManager for managing ContentSafetyService.
*
* @hide
*/
interface IContentSafetyManager {

    /**
    * @deprecated This method is deprecated. Use {@link #requestClassification(List<ClassifiableContent> , ICheckContentCallback)} instead.
    */
    @JavaPassthrough(annotation="@android.annotation.RequiresPermission(android.Manifest.permission.CHECK_CONTENT_SAFETY)")
    @JavaPassthrough(annotation="@android.annotation.FlaggedApi(android.app.contentsafety.flags.Flags.FLAG_CONTENT_SAFETY_API_V2)")
    void requestCheckContent(in int featureType, in Bundle input, in  AndroidFuture cancellationSignalFuture, in ICheckContentCallback callback) = 1;

    @JavaPassthrough(annotation="@android.annotation.RequiresPermission(android.Manifest.permission.CHECK_CONTENT_SAFETY)")
    String getRemoteServicePackageName() = 2;

    @JavaPassthrough(annotation="@android.annotation.RequiresPermission(android.Manifest.permission.CHECK_CONTENT_SAFETY)")
    void requestIsFeatureEnabled(in int featureType, in  AndroidFuture cancellationSignalFuture, in IIsFeatureEnabledCallback callback) = 3;

    @JavaPassthrough(annotation="@android.annotation.RequiresPermission(android.Manifest.permission.CHECK_CONTENT_SAFETY)")
    String getRemoteSandboxedServicePackageName() = 4;

    @JavaPassthrough(annotation="@android.annotation.RequiresPermission(android.Manifest.permission.CHECK_CONTENT_SAFETY)")
    String getRemoteSettingsServicePackageName() = 5;

    @JavaPassthrough(annotation="@android.annotation.RequiresPermission(android.Manifest.permission.CHECK_CONTENT_SAFETY)")
    List<String> getSupportedMimeTypes() = 6;

    @JavaPassthrough(annotation="@android.annotation.RequiresPermission(android.Manifest.permission.CHECK_CONTENT_SAFETY)")
    void cancelClassification(in List<LocusId> locusIds) = 7;

    @JavaPassthrough(annotation="@android.annotation.RequiresPermission(android.Manifest.permission.CHECK_CONTENT_SAFETY)")
    @JavaPassthrough(annotation="@android.annotation.FlaggedApi(android.app.contentsafety.flags.Flags.FLAG_CONTENT_SAFETY_API_V2)")
    void requestClassification(in List<ClassifiableContent> input, ICheckContentCallback callback) = 8;

}
