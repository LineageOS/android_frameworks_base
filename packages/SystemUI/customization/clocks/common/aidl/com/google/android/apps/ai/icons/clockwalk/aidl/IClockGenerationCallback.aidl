package com.google.android.apps.ai.icons.clockwalk.aidl;

import com.google.android.apps.ai.icons.clockwalk.aidl.AtlasResult;

oneway interface IClockGenerationCallback {
  /** Called with intermediate updates to the atlas set */
  void onUpdate(in List<AtlasResult> atlas);

  /** Called when the set of atlas images is complete */
  void onComplete(in List<AtlasResult> atlas);

  /** Called when an error occurs */
  void onError(in @nullable String errorMessage);
}