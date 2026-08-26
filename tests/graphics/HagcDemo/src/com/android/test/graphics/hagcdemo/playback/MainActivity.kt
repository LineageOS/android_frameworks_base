/*
 * Copyright (C) 2026 The Android Open Source Project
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

package com.android.test.graphics.hagcdemo.playback

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import android.graphics.ImageDecoder
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.util.Log
import android.util.Size
import android.view.Display
import android.view.SurfaceView
import android.view.Window
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenu
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.material3.rememberDrawerState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.compose.ui.window.Popup
import com.android.test.graphics.hagcdemo.common.HdrHagcMetadataConstants
import com.android.test.graphics.hagcdemo.common.HdrHagcMetadataFromJson
import com.android.test.graphics.hagcdemo.common.HdrHagcSerializationUtil
import com.android.test.graphics.hagcdemo.common.HdrHagcSyntax
import com.android.test.graphics.hagcdemo.common.MetadataDumper
import com.google.gson.Gson
import java.util.function.Consumer
import kotlin.math.abs
import kotlin.math.max
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val TAG = "HagcPlaybackActivity"
private const val MAX_TARGET_HDR_HEADROOM_LINEAR = 9.0f

enum class AssetType {
  // The metadata is hardcoded in a JSON file placed in the assets/externalmetadata directory.
  HARDCODED,
  // The metadata is embedded in the video container.
  EMBEDDED,
}

enum class RenderOption(val label: String) {
  NO_HAGC("No HAGC"),
  HAGC_VIA_CODEC("HAGC set on MediaCodec"),
  // This option requires root access and also that hidden apis are enabled on the device.
  HAGC_DIRECTLY_VIA_HARDWARE_BUFFER("HAGC set directly on HardwareBuffer"),
  HAGC_VIA_APP_GENERATED_1D_LUT("HAGC via app 1d LUT"),
  HAGC_VIA_APP_GENERATED_1D_AND_3D_LUT("HAGC via app 1d + 3d LUT");

  fun requiresHagcMetadata(): Boolean =
    this == HAGC_DIRECTLY_VIA_HARDWARE_BUFFER ||
      this == HAGC_VIA_APP_GENERATED_1D_LUT ||
      this == HAGC_VIA_APP_GENERATED_1D_AND_3D_LUT

  fun requiresDisplayLuts(): Boolean =
    this == HAGC_VIA_APP_GENERATED_1D_LUT || this == HAGC_VIA_APP_GENERATED_1D_AND_3D_LUT
}

data class VideoSource(val name: String, val type: AssetType) {
  fun toUriString(): String =
    when (type) {
      AssetType.HARDCODED -> "file:///android_asset/externalmetadata/$name"
      AssetType.EMBEDDED -> "file:///android_asset/embedded/$name"
    }

  val relativePath: String
    get() =
      when (type) {
        AssetType.HARDCODED -> "externalmetadata/$name"
        AssetType.EMBEDDED -> "embedded/$name"
      }
}

data class VideoMetadata(val colorStandard: Int, val colorTransfer: Int, val colorRange: Int)

class MainActivity : ComponentActivity() {
  companion object {
    const val HDR_HEADROOM_CHANGE_THRESHOLD = 0.001f
  }

  @OptIn(ExperimentalMaterial3Api::class)
  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    setContent {
      var darkMode by remember { mutableStateOf(true) }
      var hdrEnabled by remember { mutableStateOf(true) }
      var selectedRenderMethod by remember { mutableStateOf(RenderOption.NO_HAGC) }
      var preferSoftwareDecoder by remember { mutableStateOf(false) }
      var enablePlatformSdrTonemap by remember { mutableStateOf(false) }
      var selectedSamplingKey by remember {
        mutableStateOf(android.hardware.LutProperties.SAMPLING_KEY_MAX_RGB)
      }
      var isPlaying by remember { mutableStateOf(true) }
      val hardcodedContentOptions =
        listOf(
          VideoSource("palm_tree_garden_av1.mp4", AssetType.HARDCODED),
        )
      val embeddedContentOptions =
        listOf(
          VideoSource("av1_2094-50T_20260616.mp4", AssetType.EMBEDDED),
          VideoSource("hevc_2094-50T_20260616.mp4", AssetType.EMBEDDED),
          VideoSource("vp9_2094-50A.webm_20260616.webm", AssetType.EMBEDDED),
          VideoSource("testpattern_hlg_tmt.mp4", AssetType.EMBEDDED),
          VideoSource("testpattern_hlg_tmt_cdsc.mp4", AssetType.EMBEDDED),
        )
      var selectedContent by remember { mutableStateOf<VideoSource>(hardcodedContentOptions[0]) }
      var isDumpingLuts by remember { mutableStateOf(false) }
      var isDumpingMetadata by remember { mutableStateOf(false) }
      var lut1dSize by remember { mutableStateOf("2048") }
      var lut3dSizeN by remember { mutableStateOf("17") }

      LaunchedEffect(selectedContent) {
        val availableOptions =
          if (selectedContent.type == AssetType.EMBEDDED) {
            listOf(RenderOption.NO_HAGC, RenderOption.HAGC_VIA_CODEC)
          } else {
            RenderOption.entries
          }
        if (selectedRenderMethod !in availableOptions) {
          selectedRenderMethod = RenderOption.HAGC_VIA_CODEC
        }
      }

      MaterialTheme(colorScheme = if (darkMode) darkColorScheme() else lightColorScheme()) {
        val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)
        val scope = rememberCoroutineScope()

        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
          ModalNavigationDrawer(
            drawerState = drawerState,
            drawerContent = {
              CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                ModalDrawerSheet(modifier = Modifier.width(300.dp)) {
                  Column(
                    modifier =
                      Modifier.padding(16.dp).weight(1f).verticalScroll(rememberScrollState())
                  ) {
                    Text("Settings", style = MaterialTheme.typography.headlineSmall)
                    HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

                    // Color mode
                    Row(
                      verticalAlignment = Alignment.CenterVertically,
                      modifier = Modifier.padding(vertical = 8.dp),
                    ) {
                      Text("Color mode", modifier = Modifier.weight(1f))
                      Text("SDR", style = MaterialTheme.typography.bodySmall)
                      Switch(
                        checked = hdrEnabled,
                        onCheckedChange = { hdrEnabled = it },
                        modifier = Modifier.padding(horizontal = 4.dp),
                      )
                      Text("HDR", style = MaterialTheme.typography.bodySmall)
                    }

                    // Dark theme
                    Row(
                      verticalAlignment = Alignment.CenterVertically,
                      modifier = Modifier.padding(vertical = 8.dp),
                    ) {
                      Text("Dark theme", modifier = Modifier.weight(1f))
                      Text("light", style = MaterialTheme.typography.bodySmall)
                      Switch(
                        checked = darkMode,
                        onCheckedChange = { darkMode = it },
                        modifier = Modifier.padding(horizontal = 4.dp),
                      )
                      Text("dark", style = MaterialTheme.typography.bodySmall)
                    }

                    // Prefer Software Decoder
                    Row(
                      verticalAlignment = Alignment.CenterVertically,
                      modifier = Modifier.padding(vertical = 8.dp),
                    ) {
                      Text("Prefer Software Decoder", modifier = Modifier.weight(1f))
                      Switch(
                        checked = preferSoftwareDecoder,
                        onCheckedChange = { preferSoftwareDecoder = it },
                      )
                    }

                    // Platform SDR Tonemap
                    Row(
                      verticalAlignment = Alignment.CenterVertically,
                      modifier = Modifier.padding(vertical = 8.dp),
                    ) {
                      Text("Platform SDR Tonemap", modifier = Modifier.weight(1f))
                      Switch(
                        checked = enablePlatformSdrTonemap,
                        onCheckedChange = { enablePlatformSdrTonemap = it },
                      )
                    }

                    OverlayPropertiesInfo()

                    Spacer(modifier = Modifier.height(16.dp))
                    androidx.compose.material3.Button(
                      onClick = {
                        isDumpingLuts = true
                        scope.launch { drawerState.close() }
                      },
                      enabled = !isDumpingLuts && !isDumpingMetadata,
                    ) {
                      Text("Dump LUTs", style = MaterialTheme.typography.labelMedium)
                    }

                    Spacer(modifier = Modifier.height(8.dp))

                    androidx.compose.material3.Button(
                      onClick = {
                        isDumpingMetadata = true
                        scope.launch { drawerState.close() }
                      },
                      enabled = !isDumpingLuts && !isDumpingMetadata,
                    ) {
                      Text("Dump metadata JSON", style = MaterialTheme.typography.labelMedium)
                    }
                  }
                }
              }
            },
          ) {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
              Scaffold(
                bottomBar = {
                  val availableOptions =
                    remember(selectedContent) {
                      if (selectedContent.type == AssetType.EMBEDDED) {
                        listOf(RenderOption.NO_HAGC, RenderOption.HAGC_VIA_CODEC)
                      } else {
                        RenderOption.values().toList()
                      }
                    }
                  ControlBottomBar(
                    renderOptions = availableOptions,
                    selectedOption = selectedRenderMethod,
                    onRenderOptionChange = { selectedRenderMethod = it },
                    selectedSamplingKey = selectedSamplingKey,
                    onSamplingKeyChange = { selectedSamplingKey = it },
                    isPlaying = isPlaying,
                    onIsPlayingChange = { isPlaying = it },
                    lut1dSize = lut1dSize,
                    onLut1dSizeChange = { lut1dSize = it },
                    lut3dSizeN = lut3dSizeN,
                    onLut3dSizeNChange = { lut3dSizeN = it },
                  )
                }
              ) { innerPadding ->
                Box(modifier = Modifier.padding(innerPadding)) {
                  HagcRenderingScreen(
                    hdrEnabled = hdrEnabled,
                    selectedContent = selectedContent,
                    onContentChange = { selectedContent = it },
                    hardcodedContentOptions = hardcodedContentOptions,
                    embeddedContentOptions = embeddedContentOptions,
                    onMenuClick = { scope.launch { drawerState.open() } },
                    renderMethod = selectedRenderMethod,
                    samplingKey = selectedSamplingKey,
                    isPlaying = isPlaying,
                    preferSoftwareDecoder = preferSoftwareDecoder,
                    enablePlatformSdrTonemap = enablePlatformSdrTonemap,
                    isDumpingLuts = isDumpingLuts,
                    onDumpingLutsChange = { isDumpingLuts = it },
                    isDumpingMetadata = isDumpingMetadata,
                    onDumpingMetadataChange = { isDumpingMetadata = it },
                    lut1dSize = lut1dSize.toIntOrNull() ?: 4096,
                    lut3dSizeN = lut3dSizeN.toIntOrNull() ?: 17,
                  )
                }
              }
            }
          }
        }
      }
    }
  }
}

@Suppress("GlobalCoroutineDispatchers")
@Composable
fun HagcRenderingScreen(
  hdrEnabled: Boolean,
  selectedContent: VideoSource,
  onContentChange: (VideoSource) -> Unit,
  hardcodedContentOptions: List<VideoSource>,
  embeddedContentOptions: List<VideoSource>,
  onMenuClick: () -> Unit,
  renderMethod: RenderOption,
  samplingKey: Int,
  isPlaying: Boolean,
  preferSoftwareDecoder: Boolean,
  enablePlatformSdrTonemap: Boolean,
  isDumpingLuts: Boolean,
  onDumpingLutsChange: (Boolean) -> Unit,
  isDumpingMetadata: Boolean,
  onDumpingMetadataChange: (Boolean) -> Unit,
  lut1dSize: Int,
  lut3dSizeN: Int,
) {
  val window = findWindow()

  var originalMetadata by remember { mutableStateOf<HdrHagcMetadataFromJson?>(null) }
  var referenceWhiteOverrideText by remember { mutableStateOf("") }
  var videoMetadata by remember {
    mutableStateOf(
      VideoMetadata(
        HdrHagcMetadataConstants.GAIN_APPLICATION_SPACE_BT2020,
        HdrHagcMetadataConstants.TRANSFER_PQ,
        0,
      )
    )
  }

  val referenceWhiteOverride = referenceWhiteOverrideText.toFloatOrNull()
  val parsedMetadata =
    remember(originalMetadata, referenceWhiteOverride) {
      val original = originalMetadata
      if (original != null && referenceWhiteOverride != null) {
        original.copy(hdrReferenceWhite = referenceWhiteOverride)
      } else {
        original
      }
    }

  val hagcMetadata = remember(parsedMetadata) { parsedMetadata?.toHdrHagcSyntax()?.serialize() }

  var displayLuts by remember { mutableStateOf<android.hardware.DisplayLuts?>(null) }
  var scale by remember { mutableFloatStateOf(1f) }
  var offset by remember { mutableStateOf(Offset.Zero) }

  val playbackSyncKey = remember(selectedContent, renderMethod, referenceWhiteOverride) { Any() }
  var interceptedReferenceWhite by remember(playbackSyncKey) { mutableStateOf<Float?>(null) }

  var isLoadingMetadata by remember { mutableStateOf(true) }
  val context = LocalContext.current
  val display = LocalView.current.display

  var hdrHeadroomLinear by remember { mutableFloatStateOf(display.hdrSdrRatio) }
  var desiredHdrHeadroomLinear by remember { mutableFloatStateOf(display.hdrSdrRatio) }
  var hasUserInteractedWithHeadroomSlider by remember { mutableStateOf(false) }

  LaunchedEffect(hdrHeadroomLinear) {
    if (!hasUserInteractedWithHeadroomSlider) {
      desiredHdrHeadroomLinear = hdrHeadroomLinear
    }
  }

  val hdrHeadroomChangeListener = remember {
    Consumer<Display> { display ->
      if (window == null) return@Consumer
      if (display.isHdrSdrRatioAvailable) {
        val newHdrHeadroom = display.hdrSdrRatio
        if (abs(hdrHeadroomLinear - newHdrHeadroom) > MainActivity.HDR_HEADROOM_CHANGE_THRESHOLD) {
          hdrHeadroomLinear = newHdrHeadroom
        }
      }
    }
  }

  LaunchedEffect(hdrEnabled) {
    window?.colorMode =
      if (hdrEnabled) ActivityInfo.COLOR_MODE_HDR else ActivityInfo.COLOR_MODE_DEFAULT
  }

  DisposableEffect(window) {
    if (display.isHdrSdrRatioAvailable) {
      display.registerHdrSdrRatioChangedListener(
        { executable -> executable.run() },
        hdrHeadroomChangeListener,
      )
    }

    onDispose { display.unregisterHdrSdrRatioChangedListener(hdrHeadroomChangeListener) }
  }

  LaunchedEffect(selectedContent) {
    isLoadingMetadata = true
    if (selectedContent.type == AssetType.HARDCODED) {
      val metadataAssetName = selectedContent.relativePath.substringBeforeLast(".") + ".json"
      val metadataTriple = loadHagcMetadata(context, metadataAssetName)
      originalMetadata = metadataTriple?.second
      referenceWhiteOverrideText = metadataTriple?.second?.hdrReferenceWhite?.toString() ?: ""
    } else {
      originalMetadata = null
      referenceWhiteOverrideText = ""
    }
    videoMetadata = extractVideoMetadata(context, selectedContent)
    isLoadingMetadata = false
  }

  // We want to update the LUTs whenever either the current or desired headroom changes (to make
  // sure the LUTs are up to date). We may end up generating a lot of LUTs, which could also be
  // redundant, but that is fine for demo app.
  // Also, note that we use the current headroom to generate the LUTs because the current
  // headroom is what the system granted us.
  LaunchedEffect(
    parsedMetadata,
    desiredHdrHeadroomLinear,
    hdrHeadroomLinear,
    renderMethod,
    samplingKey,
    selectedContent,
    lut1dSize,
    lut3dSizeN,
    videoMetadata,
  ) {
    if (parsedMetadata == null || Build.VERSION.SDK_INT < 36) return@LaunchedEffect

    displayLuts =
      when (renderMethod) {
        RenderOption.HAGC_VIA_APP_GENERATED_1D_AND_3D_LUT ->
          com.android.test.graphics.hagcdemo.common.HdrHagcLutGenerator.generate1d3dCombinationLut(
            metadata = parsedMetadata!!,
            targetHeadroomLinear = hdrHeadroomLinear, // Use current headroom
            transferFunction = videoMetadata.colorTransfer,
            contentPrimaries = videoMetadata.colorStandard,
            samplingKey1d = samplingKey,
            lut1dSize = lut1dSize,
            lut3dSize = lut3dSizeN,
          )
        RenderOption.HAGC_VIA_APP_GENERATED_1D_LUT ->
          com.android.test.graphics.hagcdemo.common.HdrHagcLutGenerator.generate1dDisplayLut(
            metadata = parsedMetadata!!,
            targetHeadroomLinear = hdrHeadroomLinear, // Use current headroom
            transferFunction = videoMetadata.colorTransfer,
            samplingKey = samplingKey,
            lutSize = lut1dSize,
          )
        else -> null
      }
  }

  LaunchedEffect(isDumpingLuts) {
    if (isDumpingLuts) {
      if (parsedMetadata != null) {
        withContext(Dispatchers.Default) {
          com.android.test.graphics.hagcdemo.common.HdrHagcLutGenerator.generate1d3dCombinationLut(
            metadata = parsedMetadata!!,
            targetHeadroomLinear = hdrHeadroomLinear,
            transferFunction = videoMetadata.colorTransfer,
            contentPrimaries = videoMetadata.colorStandard,
            samplingKey1d = samplingKey,
            lut1dSize = lut1dSize,
            lut3dSize = lut3dSizeN,
            debugLuts = true,
          )
          com.android.test.graphics.hagcdemo.common.HdrHagcLutGenerator.generate1dDisplayLut(
            metadata = parsedMetadata!!,
            targetHeadroomLinear = hdrHeadroomLinear,
            transferFunction = videoMetadata.colorTransfer,
            samplingKey = samplingKey,
            lutSize = lut1dSize,
            debugLuts = true,
          )
        }
        withContext(Dispatchers.Main) {
          Toast.makeText(context, "LUTs dumped to logcat", Toast.LENGTH_SHORT).show()
        }
      } else {
        withContext(Dispatchers.Main) {
          Toast.makeText(context, "No metadata available to dump LUTs", Toast.LENGTH_SHORT).show()
        }
      }
      onDumpingLutsChange(false)
    }
  }

  LaunchedEffect(isDumpingMetadata) {
    if (isDumpingMetadata) {
      if (parsedMetadata != null) {
        val filePath = MetadataDumper.dumpMetadata(context, parsedMetadata!!)
        withContext(Dispatchers.Main) {
          if (filePath != null) {
            Toast.makeText(context, "Metadata dumped to $filePath", Toast.LENGTH_LONG).show()
          } else {
            Toast.makeText(context, "Failed to dump metadata", Toast.LENGTH_SHORT).show()
          }
        }
      } else {
        withContext(Dispatchers.Main) {
          Toast.makeText(context, "No metadata available to dump", Toast.LENGTH_SHORT).show()
        }
      }
      onDumpingMetadataChange(false)
    }
  }

  Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
    SettingsPanel(
      modifier = Modifier.fillMaxWidth(),
      hdrEnabled = hdrEnabled,
      hdrHeadroomLinear = hdrHeadroomLinear,
      desiredHdrHeadroomLinear = desiredHdrHeadroomLinear,
      onDesiredHdrHeadroomLinearChange = {
        desiredHdrHeadroomLinear = it
        window?.desiredHdrHeadroom = it
        hasUserInteractedWithHeadroomSlider = true
      },
      onMenuClick = onMenuClick,
      hardcodedAssets = hardcodedContentOptions,
      embeddedAssets = embeddedContentOptions,
      onAssetSelected = onContentChange,
      showReferenceWhiteOverride = selectedContent.type == AssetType.HARDCODED,
      referenceWhiteOverrideText = referenceWhiteOverrideText,
      onReferenceWhiteOverrideTextChange = { referenceWhiteOverrideText = it },
      showInterceptedReferenceWhite = selectedContent.type == AssetType.EMBEDDED,
      interceptedReferenceWhite = interceptedReferenceWhite,
    )

    if (!isLoadingMetadata) {
      VideoPlaybackPanel(
        videoSource = selectedContent,
        videoMetadata = videoMetadata,
        hagcMetadata = hagcMetadata,
        renderOption = renderMethod,
        desiredHdrHeadroomLinear = if (hdrEnabled) desiredHdrHeadroomLinear else 1.0f,
        displayLuts = displayLuts,
        playbackSyncKey = playbackSyncKey,
        isPlaying = isPlaying,
        preferSoftwareDecoder = preferSoftwareDecoder,
        enablePlatformSdrTonemap = enablePlatformSdrTonemap,
        scale = scale,
        onScaleChange = { scale = it },
        offset = offset,
        onOffsetChange = { offset = it },
        onReferenceWhiteIntercepted = { interceptedReferenceWhite = it },
      )
    }
  }

  if (isLoadingMetadata || isDumpingLuts || isDumpingMetadata) {
    Dialog(
      onDismissRequest = {},
      properties = DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false),
    ) {
      Box(
        modifier =
          Modifier.size(100.dp)
            .background(MaterialTheme.colorScheme.surface, shape = RoundedCornerShape(8.dp)),
        contentAlignment = Alignment.Center,
      ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
          CircularProgressIndicator()
          if (isDumpingLuts || isDumpingMetadata) {
            Spacer(modifier = Modifier.height(8.dp))
            val text = if (isDumpingLuts) "Dumping LUTs" else "Dumping Metadata"
            Text(text, style = MaterialTheme.typography.labelSmall)
          }
        }
      }
    }
  }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsPanel(
  modifier: Modifier = Modifier,
  hdrEnabled: Boolean,
  hdrHeadroomLinear: Float,
  desiredHdrHeadroomLinear: Float,
  onDesiredHdrHeadroomLinearChange: (Float) -> Unit,
  onMenuClick: () -> Unit,
  hardcodedAssets: List<VideoSource>,
  embeddedAssets: List<VideoSource>,
  onAssetSelected: (VideoSource) -> Unit,
  showReferenceWhiteOverride: Boolean,
  referenceWhiteOverrideText: String,
  onReferenceWhiteOverrideTextChange: (String) -> Unit,
  showInterceptedReferenceWhite: Boolean = false,
  interceptedReferenceWhite: Float? = null,
) {
  var expanded by remember { mutableStateOf(true) }
  var showHardcodedPicker by remember { mutableStateOf(false) }
  var showEmbeddedPicker by remember { mutableStateOf(false) }

  if (showHardcodedPicker) {
    AssetPicker(
      assets = hardcodedAssets,
      onAssetSelected = {
        onAssetSelected(it)
        showHardcodedPicker = false
      },
      onDismiss = { showHardcodedPicker = false },
    )
  }
  if (showEmbeddedPicker) {
    AssetPicker(
      assets = embeddedAssets,
      onAssetSelected = {
        onAssetSelected(it)
        showEmbeddedPicker = false
      },
      onDismiss = { showEmbeddedPicker = false },
    )
  }

  Card(modifier = modifier.padding(8.dp)) {
    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
      Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Text("Display options", style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.weight(1f))
        IconButton(onClick = { expanded = !expanded }) {
          Icon(
            if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
            "Expand/Collapse",
          )
        }
        IconButton(onClick = onMenuClick) { Icon(Icons.Default.Menu, contentDescription = "Menu") }
      }
      AnimatedVisibility(visible = expanded) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
          // Action Buttons
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            Button(onClick = { showHardcodedPicker = true }, modifier = Modifier.weight(1f)) {
              Text("Pick Hardcoded Asset", style = MaterialTheme.typography.labelMedium)
            }
            Button(onClick = { showEmbeddedPicker = true }, modifier = Modifier.weight(1f)) {
              Text("Pick Embedded Asset", style = MaterialTheme.typography.labelMedium)
            }
          }
          HorizontalDivider()
          // Current Headroom
          Column { Text("Current headroom (linear): ${String.format("%.2f", hdrHeadroomLinear)}") }
          // Desired HDR Headroom
          if (hdrEnabled) {
            Column {
              Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
              ) {
                Text("Desired headroom: ${String.format("%.2f", desiredHdrHeadroomLinear)}")
                var showTooltip by remember { mutableStateOf(false) }
                Box {
                  IconButton(onClick = { showTooltip = true }) {
                    Icon(Icons.Default.Info, contentDescription = "Help")
                  }
                  if (showTooltip) {
                    Popup(
                      alignment = Alignment.BottomStart,
                      onDismissRequest = { showTooltip = false },
                    ) {
                      Card(modifier = Modifier.width(250.dp)) {
                        Text(
                          "Overrides the desired HDR headroom of the window, and any SurfaceView or SurfaceControl presented on the screen. Framework may not always honor this request.",
                          modifier = Modifier.padding(8.dp),
                          style = MaterialTheme.typography.bodySmall,
                        )
                      }
                    }
                  }
                }
              }
              val maxHeadroom = max(hdrHeadroomLinear, MAX_TARGET_HDR_HEADROOM_LINEAR)
              val sliderValue = desiredHdrHeadroomLinear.coerceIn(1.0f, maxHeadroom)
              Row(verticalAlignment = Alignment.CenterVertically) {
                Text("1.0")
                Slider(
                  value = sliderValue,
                  onValueChange = onDesiredHdrHeadroomLinearChange,
                  valueRange = 1.0f..maxHeadroom,
                  modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
                )
                Text(String.format("%.2f", maxHeadroom))
              }
            }
          }
          // Reference White Override TextField
          if (showReferenceWhiteOverride) {
            OutlinedTextField(
              value = referenceWhiteOverrideText,
              onValueChange = onReferenceWhiteOverrideTextChange,
              modifier = Modifier.fillMaxWidth(),
              label = {
                Text("Reference White Override", style = MaterialTheme.typography.labelSmall)
              },
              textStyle = MaterialTheme.typography.labelSmall,
              singleLine = true,
              keyboardOptions =
                androidx.compose.foundation.text.KeyboardOptions(
                  keyboardType = androidx.compose.ui.text.input.KeyboardType.Number
                ),
            )
          }
          if (showInterceptedReferenceWhite && interceptedReferenceWhite != null) {
            Row(
              modifier = Modifier.fillMaxWidth(),
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Text(
                text =
                  "Intercepted Reference White: ${"%.2f".format(interceptedReferenceWhite)} nits",
                color = Color(0xFF39FF14), // Fluorescent Green
                style = MaterialTheme.typography.bodySmall,
                fontWeight = FontWeight.Bold,
              )
            }
          }
        }
      }
    }
  }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AssetPicker(
  assets: List<VideoSource>,
  onAssetSelected: (VideoSource) -> Unit,
  onDismiss: () -> Unit,
) {
  val sheetState = rememberModalBottomSheetState()

  ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
    Column(
      modifier =
        Modifier.fillMaxWidth().padding(bottom = 32.dp).padding(horizontal = 16.dp).height(400.dp)
    ) {
      Text(
        "Select Asset",
        style = MaterialTheme.typography.headlineSmall,
        modifier = Modifier.padding(bottom = 16.dp),
      )
      androidx.compose.foundation.lazy.grid.LazyVerticalGrid(
        columns = androidx.compose.foundation.lazy.grid.GridCells.Fixed(2),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        items(assets.size) { index ->
          val asset = assets[index]
          AssetItem(asset = asset, onClick = { onAssetSelected(asset) })
        }
      }
    }
  }
}

@Suppress("GlobalCoroutineDispatchers")
@Composable
fun AssetItem(asset: VideoSource, onClick: () -> Unit) {
  val context = LocalContext.current
  var thumbnail by remember { mutableStateOf<android.graphics.Bitmap?>(null) }

  LaunchedEffect(asset) {
    withContext(Dispatchers.IO) {
      val retriever = MediaMetadataRetriever()
      try {
        val afd = context.assets.openFd(asset.relativePath)
        retriever.setDataSource(afd.fileDescriptor, afd.startOffset, afd.length)

        // Follow the guidelines from the linked guide:
        // 1. Check for embedded picture (fast)
        val thumbnailBytes = retriever.embeddedPicture
        if (thumbnailBytes != null) {
          thumbnail = ImageDecoder.decodeBitmap(ImageDecoder.createSource(thumbnailBytes))
        } else {
          // 2. Fetch a scaled frame (efficient since API 28 / Build.VERSION_CODES.P)
          // The guide recommends this for local video files.
          val targetSize = Size(640, 360) // 16:9 thumbnail target
          val width =
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toFloat()
              ?: 0f
          val height =
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toFloat()
              ?: 0f

          if (width > 0 && height > 0) {
            val widthRatio = targetSize.width.toFloat() / width
            val heightRatio = targetSize.height.toFloat() / height
            // Calculate ratio to cover the target area while preserving aspect ratio.
            val ratio = max(widthRatio, heightRatio)
            val requestedWidth = (width * ratio).toInt()
            val requestedHeight = (height * ratio).toInt()

            thumbnail =
              retriever.getScaledFrameAtTime(
                -1,
                MediaMetadataRetriever.OPTION_PREVIOUS_SYNC,
                requestedWidth,
                requestedHeight,
              )
          } else {
            // Fallback for cases where metadata extraction fails
            thumbnail = retriever.getFrameAtTime(0)
          }
        }
        afd.close()
      } catch (e: Exception) {
        Log.e(TAG, "Failed to get thumbnail for ${asset.name}", e)
      } finally {
        retriever.release()
      }
    }
  }

  Card(onClick = onClick, modifier = Modifier.fillMaxWidth()) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
      Box(
        modifier =
          Modifier.fillMaxWidth()
            .aspectRatio(16f / 9f)
            .background(MaterialTheme.colorScheme.surface)
      ) {
        if (thumbnail != null) {
          androidx.compose.foundation.Image(
            bitmap = thumbnail!!.asImageBitmap(),
            contentDescription = asset.name,
            modifier = Modifier.fillMaxWidth(),
            contentScale = androidx.compose.ui.layout.ContentScale.Crop,
          )
        } else {
          Icon(
            Icons.Default.PlayArrow,
            contentDescription = null,
            modifier = Modifier.align(Alignment.Center).size(48.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      }
      Text(
        text = asset.name,
        modifier = Modifier.padding(8.dp),
        style = MaterialTheme.typography.labelSmall,
        maxLines = 1,
        textAlign = TextAlign.Center,
      )
    }
  }
}

@Composable
fun OverlayPropertiesInfo() {
  if (Build.VERSION.SDK_INT < 35) return
  val display = LocalView.current.display ?: return
  val overlayProperties =
    try {
      display.overlaySupport
    } catch (e: Exception) {
      null
    } ?: return

  Column(modifier = Modifier.padding(vertical = 8.dp)) {
    Text(
      "Overlay Properties (Debug)",
      style = MaterialTheme.typography.labelMedium,
      color = MaterialTheme.colorScheme.secondary,
    )
    Spacer(modifier = Modifier.height(4.dp))
    Text(
      "Mixed ColorSpace supported: ${overlayProperties.isMixedColorSpacesSupported}",
      style = MaterialTheme.typography.labelSmall,
    )

    if (Build.VERSION.SDK_INT >= 36) {
      overlayProperties.lutProperties?.forEach { lut ->
        Spacer(modifier = Modifier.height(4.dp))
        val dim =
          if (lut.dimension == android.hardware.LutProperties.THREE_DIMENSION) "3D" else "1D"
        Text(
          "LUT $dim (Size ${lut.size})",
          style = MaterialTheme.typography.labelSmall,
          fontWeight = FontWeight.Bold,
        )
        val keys =
          lut.samplingKeys
            .map { key ->
              when (key) {
                android.hardware.LutProperties.SAMPLING_KEY_RGB -> "RGB"
                android.hardware.LutProperties.SAMPLING_KEY_MAX_RGB -> "MAX_RGB"
                android.hardware.LutProperties.SAMPLING_KEY_CIE_Y -> "CIE_Y"
                else -> "Unknown($key)"
              }
            }
            .joinToString(", ")
        Text("Keys: $keys", style = MaterialTheme.typography.labelSmall)
      }
    }
  }
}

@Composable
fun VideoPlaybackPanel(
  videoSource: VideoSource,
  videoMetadata: VideoMetadata,
  hagcMetadata: ByteArray?,
  renderOption: RenderOption,
  desiredHdrHeadroomLinear: Float,
  displayLuts: android.hardware.DisplayLuts?,
  playbackSyncKey: Any,
  isPlaying: Boolean,
  preferSoftwareDecoder: Boolean,
  enablePlatformSdrTonemap: Boolean,
  scale: Float,
  onScaleChange: (Float) -> Unit,
  offset: Offset,
  onOffsetChange: (Offset) -> Unit,
  onReferenceWhiteIntercepted: (Float) -> Unit,
) {
  Column(modifier = Modifier.fillMaxWidth()) {
    VideoHolder(
      "Video",
      videoSource,
      hagcMetadata,
      videoMetadata,
      renderOption,
      desiredHdrHeadroomLinear,
      displayLuts,
      playbackSyncKey,
      isPlaying,
      preferSoftwareDecoder = preferSoftwareDecoder,
      enablePlatformSdrTonemap = enablePlatformSdrTonemap,
      scale,
      onScaleChange,
      offset,
      onOffsetChange,
      onReferenceWhiteIntercepted = onReferenceWhiteIntercepted,
    )
  }
}

@Composable
fun ControlBottomBar(
  renderOptions: List<RenderOption>,
  selectedOption: RenderOption,
  onRenderOptionChange: (RenderOption) -> Unit,
  selectedSamplingKey: Int,
  onSamplingKeyChange: (Int) -> Unit,
  isPlaying: Boolean,
  onIsPlayingChange: (Boolean) -> Unit,
  lut1dSize: String,
  onLut1dSizeChange: (String) -> Unit,
  lut3dSizeN: String,
  onLut3dSizeNChange: (String) -> Unit,
) {
  Surface(
    tonalElevation = 3.dp,
    shape = RoundedCornerShape(24.dp),
    modifier =
      Modifier.padding(horizontal = 16.dp)
        .padding(bottom = 24.dp)
        .navigationBarsPadding()
        .fillMaxWidth(),
  ) {
    Row(
      modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp).fillMaxWidth(),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      IconButton(onClick = { onIsPlayingChange(!isPlaying) }, modifier = Modifier.size(32.dp)) {
        Icon(
          if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
          contentDescription = if (isPlaying) "Pause" else "Play",
          modifier = Modifier.size(20.dp),
        )
      }

      Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          Dropdown(
            options = renderOptions.map { it.label },
            selectedOption = selectedOption.label,
            onSelectedChange = { label ->
              onRenderOptionChange(renderOptions.first { it.label == label })
            },
            modifier = Modifier.weight(1f),
            textStyle = MaterialTheme.typography.labelSmall,
          )

          if (selectedOption.requiresDisplayLuts()) {
            val samplingOptions =
              listOf(
                android.hardware.LutProperties.SAMPLING_KEY_RGB to "RGB",
                android.hardware.LutProperties.SAMPLING_KEY_MAX_RGB to "MAX_RGB",
                android.hardware.LutProperties.SAMPLING_KEY_CIE_Y to "CIE_Y",
              )
            Dropdown(
              options = samplingOptions.map { it.second },
              selectedOption =
                samplingOptions.find { it.first == selectedSamplingKey }?.second ?: "Unknown",
              onSelectedChange = { label ->
                onSamplingKeyChange(samplingOptions.first { it.second == label }.first)
              },
              modifier = Modifier.width(100.dp),
              textStyle = MaterialTheme.typography.labelSmall,
            )
          }
        }

        if (selectedOption.requiresDisplayLuts()) {
          Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            OutlinedTextField(
              value = lut1dSize,
              onValueChange = onLut1dSizeChange,
              modifier = Modifier.weight(1f),
              label = { Text("1D Size", style = MaterialTheme.typography.labelSmall) },
              textStyle = MaterialTheme.typography.labelSmall,
              singleLine = true,
              keyboardOptions =
                androidx.compose.foundation.text.KeyboardOptions(
                  keyboardType = androidx.compose.ui.text.input.KeyboardType.Number
                ),
            )
            if (selectedOption == RenderOption.HAGC_VIA_APP_GENERATED_1D_AND_3D_LUT) {
              OutlinedTextField(
                value = lut3dSizeN,
                onValueChange = onLut3dSizeNChange,
                modifier = Modifier.weight(1f),
                label = { Text("3D N (size=N³)", style = MaterialTheme.typography.labelSmall) },
                textStyle = MaterialTheme.typography.labelSmall,
                singleLine = true,
                keyboardOptions =
                  androidx.compose.foundation.text.KeyboardOptions(
                    keyboardType = androidx.compose.ui.text.input.KeyboardType.Number
                  ),
              )
            }
          }
        }
      }
    }
  }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Dropdown(
  options: List<String>,
  selectedOption: String,
  onSelectedChange: (String) -> Unit,
  enabled: Boolean = true,
  modifier: Modifier = Modifier,
  textStyle: androidx.compose.ui.text.TextStyle = MaterialTheme.typography.bodyLarge,
) {
  var expanded by remember { mutableStateOf(false) }
  ExposedDropdownMenuBox(
    expanded = expanded,
    onExpandedChange = { expanded = !expanded },
    modifier = modifier,
  ) {
    OutlinedTextField(
      modifier = Modifier.menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable).fillMaxWidth(),
      readOnly = true,
      value = selectedOption,
      onValueChange = {},
      trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
      enabled = enabled,
      colors = ExposedDropdownMenuDefaults.outlinedTextFieldColors(),
      singleLine = true,
      textStyle = textStyle,
    )
    ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
      options.forEach { selectionOption ->
        val isSelected = selectionOption == selectedOption
        DropdownMenuItem(
          text = {
            Text(
              selectionOption,
              fontWeight = if (isSelected) FontWeight.Bold else null,
              style = textStyle,
            )
          },
          onClick = {
            onSelectedChange(selectionOption)
            expanded = false
          },
          contentPadding = ExposedDropdownMenuDefaults.ItemContentPadding,
          modifier =
            if (isSelected) Modifier.background(MaterialTheme.colorScheme.surfaceVariant)
            else Modifier,
        )
      }
    }
  }
}

@Composable
fun VideoHolder(
  text: String,
  videoSource: VideoSource,
  hagcMetadata: ByteArray?,
  videoMetadata: VideoMetadata,
  renderOption: RenderOption,
  desiredHdrHeadroomLinear: Float,
  displayLuts: android.hardware.DisplayLuts?,
  playbackSyncKey: Any,
  isPlaying: Boolean,
  preferSoftwareDecoder: Boolean,
  enablePlatformSdrTonemap: Boolean,
  scale: Float,
  onScaleChange: (Float) -> Unit,
  offset: Offset,
  onOffsetChange: (Offset) -> Unit,
  onReferenceWhiteIntercepted: (Float) -> Unit,
) {
  if (hagcMetadata == null && renderOption.requiresHagcMetadata()) {
    Box(
      modifier = Modifier.fillMaxWidth().height(300.dp).background(Color.Black),
      contentAlignment = Alignment.Center,
    ) {
      Text("HAGC metadata not available", color = Color.White)
    }
    return
  }
  if (renderOption.requiresDisplayLuts() && displayLuts == null) {
    Box(
      modifier = Modifier.fillMaxWidth().height(300.dp).background(Color.Black),
      contentAlignment = Alignment.Center,
    ) {
      Text("DisplayLuts not available", color = Color.White)
    }
    return
  }

  Log.d(TAG, "VideoHolder: $text, renderOption: $renderOption")
  val context = LocalContext.current
  val hagcMetadataProvider =
    remember(hagcMetadata, renderOption, enablePlatformSdrTonemap) {
      object : HagcMetadataProvider {
        override fun getHagcMetadataOverride(): ByteArray? {
          if (
            renderOption == RenderOption.HAGC_VIA_CODEC && videoSource.type == AssetType.HARDCODED
          ) {
            return hagcMetadata
          }
          return null
        }

        override fun enablePlatformSdrTonemap(): Boolean {
          return enablePlatformSdrTonemap
        }

        override fun enableHagc(): Boolean {
          return renderOption != RenderOption.NO_HAGC
        }
      }
    }
  val scope = rememberCoroutineScope()

  val rendererListener =
    remember(playbackSyncKey) {
      object : HagcMediaCodecRendererListener {
        override fun onEmbeddedHagcMetadataFound(presentationTimeUs: Long, metadata: ByteArray) {
          val syntax = HdrHagcSyntax.deserialize(metadata)
          Log.v(
            TAG,
            "onEmbeddedHagcMetadataFound: $presentationTimeUs, HdrHagcSyntax JSON:\n${syntax?.toJson()}",
          )
          if (syntax != null) {
            val referenceWhite: Float =
              if (syntax.hasCustomHdrReferenceWhiteFlag) {
                HdrHagcSerializationUtil.uint16ToFloat(syntax.hdrReferenceWhite, 1, 50000, 0, 5.0f)
              } else {
                HdrHagcMetadataConstants.DEFAULT_HDR_REFERENCE_WHITE
              }
            scope.launch { onReferenceWhiteIntercepted(referenceWhite) }
          }
        }
      }
    }
  val mediaPlayer =
    remember(renderOption, hagcMetadataProvider, rendererListener, preferSoftwareDecoder) {
      SimpleMediaPlayer(context, hagcMetadataProvider, rendererListener, preferSoftwareDecoder)
    }
  val surfaceView = remember(renderOption) { SurfaceView(context) }
  var videoAspectRatio by remember { mutableStateOf<Float?>(null) }
  val currentScale by rememberUpdatedState(scale)
  val currentOffset by rememberUpdatedState(offset)
  var viewSize by remember { mutableStateOf(IntSize.Zero) }

  // As long as any HDR (or HDR content) is presented on the screen, the headroom will always
  // be > 1.0f even if the color mode is DEFAULT. Force the desired headrrom to 1.0f if to
  // try and force SDR.
  LaunchedEffect(surfaceView, desiredHdrHeadroomLinear) {
    surfaceView.setDesiredHdrHeadroom(desiredHdrHeadroomLinear)
  }

  LaunchedEffect(mediaPlayer, isPlaying) { mediaPlayer.setIsPlaying(isPlaying) }

  val videoPlayerView =
    remember(surfaceView, renderOption, hagcMetadata) {
      when (renderOption) {
        RenderOption.HAGC_VIA_CODEC -> DefaultVideoPlayerView(surfaceView)
        RenderOption.HAGC_DIRECTLY_VIA_HARDWARE_BUFFER ->
          // hagcMetadata is checked for null above
          HardwareBufferVideoPlayerViewWithDirectHagcPassthrough(surfaceView, hagcMetadata!!)
        RenderOption.HAGC_VIA_APP_GENERATED_1D_LUT -> AppLutVideoPlayerView(surfaceView)
        RenderOption.HAGC_VIA_APP_GENERATED_1D_AND_3D_LUT -> AppLutVideoPlayerView(surfaceView)
        RenderOption.NO_HAGC -> DefaultVideoPlayerView(surfaceView)
      }
    }

  LaunchedEffect(videoPlayerView, displayLuts) {
    if (videoPlayerView is AppLutVideoPlayerView && displayLuts != null) {
      videoPlayerView.setDisplayLuts(displayLuts)
    }
  }

  key(renderOption) {
    val baseModifier =
      if (videoAspectRatio != null) {
        Modifier.fillMaxWidth().aspectRatio(videoAspectRatio!!)
      } else {
        // Default size while video is loading
        Modifier.fillMaxWidth().height(300.dp).background(Color.Black)
      }
    val zoomModifier =
      baseModifier
        .onSizeChanged { viewSize = it }
        .pointerInput(Unit) {
          detectTapGestures(
            onDoubleTap = {
              onScaleChange(1f)
              onOffsetChange(Offset.Zero)
            }
          )
        }
        .pointerInput(Unit) {
          detectTransformGestures { centroid, pan, zoom, _ ->
            val newScale = (currentScale * zoom).coerceIn(1f, 5f)
            onScaleChange(newScale)
            if (newScale > 1f) {
              val maxOffsetX = viewSize.width * (newScale - 1f) / 2f
              val maxOffsetY = viewSize.height * (newScale - 1f) / 2f
              val centroidFromCenter =
                Offset(x = centroid.x - viewSize.width / 2f, y = centroid.y - viewSize.height / 2f)
              val effectiveZoom = newScale / currentScale
              val targetOffset =
                centroidFromCenter + (currentOffset - centroidFromCenter) * effectiveZoom + pan
              onOffsetChange(
                Offset(
                  x = targetOffset.x.coerceIn(-maxOffsetX, maxOffsetX),
                  y = targetOffset.y.coerceIn(-maxOffsetY, maxOffsetY),
                )
              )
            } else {
              onOffsetChange(Offset.Zero)
            }
          }
        }
        .graphicsLayer(
          scaleX = scale,
          scaleY = scale,
          translationX = offset.x,
          translationY = offset.y,
        )
    AndroidView(factory = { surfaceView }, modifier = zoomModifier)
  }

  DisposableEffect(videoPlayerView) { onDispose { (videoPlayerView as? AutoCloseable)?.close() } }

  DisposableEffect(mediaPlayer) { onDispose { mediaPlayer.release() } }

  LaunchedEffect(videoSource, videoPlayerView, mediaPlayer, playbackSyncKey) {
    if (videoPlayerView is HardwareBufferVideoPlayerView) {
      mediaPlayer.setSurface(videoPlayerView.getSurface())
      mediaPlayer.setVideoFrameMetadataListener(videoPlayerView)
      videoPlayerView.setVideoSizeListener { width, height ->
        if (width != 0 && height != 0) {
          videoAspectRatio = width.toFloat() / height.toFloat()
        }
      }
    } else {
      mediaPlayer.clearVideoFrameMetadataListener()
      // Let MediaPlayer handle the lifecycle of Surface
      mediaPlayer.setSurfaceView(surfaceView)
      mediaPlayer.setVideoSizeListener { width, height ->
        if (width != 0 && height != 0) {
          videoAspectRatio = width.toFloat() / height.toFloat()
        }
      }
    }

    mediaPlayer.play(Uri.parse(videoSource.toUriString()))
    mediaPlayer.setIsPlaying(isPlaying)
  }
}

@Composable
private fun findWindow(): Window? =
  (LocalView.current.parent as? DialogWindowProvider)?.window ?: LocalContext.current.findWindow()

private tailrec fun Context.findWindow(): Window? =
  when (this) {
    is Activity -> window
    is ContextWrapper -> baseContext.findWindow()
    else -> null
  }

@Suppress("GlobalCoroutineDispatchers")
private suspend fun loadHagcMetadata(
  context: Context,
  metadataAssetName: String,
): Triple<com.android.test.graphics.hagcdemo.common.HdrHagcSyntax, com.android.test.graphics.hagcdemo.common.HdrHagcMetadataFromJson, ByteArray>? {
  Log.d(TAG, "Loading metadata for $metadataAssetName...")
  Toast.makeText(context, "Loading metadata for $metadataAssetName...", Toast.LENGTH_SHORT).show()
  return withContext(Dispatchers.IO) {
    try {
      val jsonString = context.assets.open(metadataAssetName).bufferedReader().use { it.readText() }

      try {
        val hdrHagcMetadataJsonVer2 =
          Gson().fromJson(jsonString, HdrHagcMetadataFromJson::class.java)
        val hdrHagcSyntax = hdrHagcMetadataJsonVer2.toHdrHagcSyntax()
        return@withContext Triple(hdrHagcSyntax, hdrHagcMetadataJsonVer2, hdrHagcSyntax.serialize())
      } catch (e: Exception) {
        Log.e(TAG, "Failed to parse metadata for $metadataAssetName as version 2", e)
        return@withContext null
      }
    } catch (e: Exception) {
      Log.e(TAG, "Failed to load metadata for $metadataAssetName", e)
      return@withContext null
    }
  }
}

@Suppress("GlobalCoroutineDispatchers")
private suspend fun extractVideoMetadata(context: Context, source: VideoSource): VideoMetadata {
  return withContext(Dispatchers.IO) {
    val retriever = MediaMetadataRetriever()
    try {
      val afd = context.assets.openFd(source.relativePath)
      retriever.setDataSource(afd.fileDescriptor, afd.startOffset, afd.length)
      afd.close()
      val standard =
        retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_COLOR_STANDARD)?.toInt() ?: 0
      val transfer =
        retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_COLOR_TRANSFER)?.toInt() ?: 0
      val range =
        retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_COLOR_RANGE)?.toInt() ?: 0

      Log.d(
        TAG,
        "Extracted metadata: standard=$standard, transfer=$transfer, range=$range for $source",
      )

      val mappedStandard =
        when (standard) {
          MediaFormat.COLOR_STANDARD_BT709 -> HdrHagcMetadataConstants.GAIN_APPLICATION_SPACE_SRGB
          MediaFormat.COLOR_STANDARD_BT2020 ->
            HdrHagcMetadataConstants.GAIN_APPLICATION_SPACE_BT2020
          else -> HdrHagcMetadataConstants.GAIN_APPLICATION_SPACE_BT2020
        }

      val mappedTransfer =
        when (transfer) {
          MediaFormat.COLOR_TRANSFER_ST2084 -> HdrHagcMetadataConstants.TRANSFER_PQ
          MediaFormat.COLOR_TRANSFER_HLG -> HdrHagcMetadataConstants.TRANSFER_HLG
          else -> HdrHagcMetadataConstants.TRANSFER_PQ
        }

      VideoMetadata(mappedStandard, mappedTransfer, range)
    } catch (e: Exception) {
      Log.e(TAG, "Failed to extract video metadata", e)
      VideoMetadata(
        HdrHagcMetadataConstants.GAIN_APPLICATION_SPACE_BT2020,
        HdrHagcMetadataConstants.TRANSFER_PQ,
        0,
      )
    } finally {
      retriever.release()
    }
  }
}
