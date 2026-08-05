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

package com.android.printspooler.renderer

import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import android.platform.test.annotations.DisableFlags
import android.platform.test.annotations.EnableFlags
import android.platform.test.flag.junit.SetFlagsRule
import android.print.PrintAttributes
import android.print.PrintAttributes.Margins
import android.print.PrintAttributes.MediaSize
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.android.printspooler.flags.Flags
import com.google.common.truth.Truth.assertThat
import java.io.File
import java.io.FileOutputStream
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PdfManipulationServiceTest {

    @get:Rule val setFlagsRule = SetFlagsRule()

    private lateinit var context: Context
    private lateinit var service: PdfManipulationService

    @Before
    fun setUp() {
        context = InstrumentationRegistry.getInstrumentation().targetContext
        service = PdfManipulationService()

        // Attach base context to the Service so getResources() works:
        val attachMethod =
            ContextWrapper::class.java.getDeclaredMethod("attachBaseContext", Context::class.java)
        attachMethod.isAccessible = true
        attachMethod.invoke(service, context)
    }

    private fun createSamplePdfFile(width: Int = 612, height: Int = 792): File {
        val pdfDocument = PdfDocument()
        val pageInfo = PdfDocument.PageInfo.Builder(width, height, 1).create()
        val page = pdfDocument.startPage(pageInfo)
        val canvas = page.canvas
        val paint = Paint().apply { color = Color.BLUE }
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
        pdfDocument.finishPage(page)

        val file = File.createTempFile("test_sample_${width}_$height", ".pdf", context.cacheDir)
        FileOutputStream(file).use { os -> pdfDocument.writeTo(os) }
        pdfDocument.close()
        return file
    }

    // --- IPdfEditor Lifecycle Tests ---

    @Test
    fun testPdfEditor_applyPrintAttributesBeforeOpen_throwsIllegalStateException() {
        val binder = service.onBind(Intent(PdfManipulationService.ACTION_GET_EDITOR))
        val editor = IPdfEditor.Stub.asInterface(binder)
        val attributes = PrintAttributes.Builder().build()

        val exception =
            assertThrows(IllegalStateException::class.java) {
                editor.applyPrintAttributes(attributes)
            }
        assertThat(exception).hasMessageThat().contains("Not opened")
    }

    // --- IPdfEditor applyPrintAttributes & Output Manipulation Tests ---

    @Test
    @DisableFlags(Flags.FLAG_FIX_PRINTING_TO_PDF)
    fun applyPrintAttributes_flagDisabled_portraitToLandscape() {
        val binder = service.onBind(Intent(PdfManipulationService.ACTION_GET_EDITOR))
        val editor = IPdfEditor.Stub.asInterface(binder)

        val inputFile = createSamplePdfFile()
        val outputFile = File.createTempFile("out_portraitToLandscape2", ".pdf", context.cacheDir)

        val inputPfd = ParcelFileDescriptor.open(inputFile, ParcelFileDescriptor.MODE_READ_WRITE)
        val outputPfd = ParcelFileDescriptor.open(outputFile, ParcelFileDescriptor.MODE_READ_WRITE)

        try {
            editor.openDocument(inputPfd)

            val attributes =
                PrintAttributes.Builder()
                    .setMediaSize(MediaSize.NA_LETTER.asLandscape())
                    .setMinMargins(Margins(100, 100, 100, 100))
                    .setColorMode(PrintAttributes.COLOR_MODE_COLOR)
                    .build()

            editor.applyPrintAttributes(attributes)
            editor.write(outputPfd)
            editor.closeDocument()

            assertThat(outputFile.length()).isGreaterThan(0L)

            ParcelFileDescriptor.open(outputFile, ParcelFileDescriptor.MODE_READ_ONLY).use { readPfd
                ->
                val pdfRenderer = PdfRenderer(readPfd)
                assertThat(pdfRenderer.pageCount).isEqualTo(1)

                pdfRenderer.openPage(0).use { page ->
                    assertThat(page.width).isEqualTo(792)
                    assertThat(page.height).isEqualTo(612)
                }
                pdfRenderer.close()
            }
        } finally {
            inputFile.delete()
            outputFile.delete()
        }
    }

    @Test
    @EnableFlags(Flags.FLAG_FIX_PRINTING_TO_PDF)
    fun applyPrintAttributes_portraitToLandscape() {
        val binder = service.onBind(Intent(PdfManipulationService.ACTION_GET_EDITOR))
        val editor = IPdfEditor.Stub.asInterface(binder)

        val inputFile = createSamplePdfFile()
        val outputFile = File.createTempFile("out_portraitToLandscape", ".pdf", context.cacheDir)

        val inputPfd = ParcelFileDescriptor.open(inputFile, ParcelFileDescriptor.MODE_READ_WRITE)
        val outputPfd = ParcelFileDescriptor.open(outputFile, ParcelFileDescriptor.MODE_READ_WRITE)

        try {
            editor.openDocument(inputPfd)

            val attributes =
                PrintAttributes.Builder()
                    .setMediaSize(MediaSize.NA_LETTER.asLandscape())
                    .setMinMargins(Margins(100, 100, 100, 100))
                    .setColorMode(PrintAttributes.COLOR_MODE_COLOR)
                    .build()

            editor.applyPrintAttributes(attributes)
            editor.write(outputPfd)
            editor.closeDocument()

            assertThat(outputFile.length()).isGreaterThan(0L)

            ParcelFileDescriptor.open(outputFile, ParcelFileDescriptor.MODE_READ_ONLY).use { readPfd
                ->
                val pdfRenderer = PdfRenderer(readPfd)
                assertThat(pdfRenderer.pageCount).isEqualTo(1)

                pdfRenderer.openPage(0).use { page ->
                    assertThat(page.width).isEqualTo(792)
                    assertThat(page.height).isEqualTo(612)
                }
                pdfRenderer.close()
            }
        } finally {
            inputFile.delete()
            outputFile.delete()
        }
    }

    @Test
    @EnableFlags(Flags.FLAG_FIX_PRINTING_TO_PDF)
    fun applyPrintAttributes_landscapeToPortrait() {
        val binder = service.onBind(Intent(PdfManipulationService.ACTION_GET_EDITOR))
        val editor = IPdfEditor.Stub.asInterface(binder)

        val inputFile = createSamplePdfFile(800, 600)
        val outputFile = File.createTempFile("out_landscapeToPortrait", ".pdf", context.cacheDir)

        val inputPfd = ParcelFileDescriptor.open(inputFile, ParcelFileDescriptor.MODE_READ_WRITE)
        val outputPfd = ParcelFileDescriptor.open(outputFile, ParcelFileDescriptor.MODE_READ_WRITE)

        try {
            editor.openDocument(inputPfd)

            val attributes =
                PrintAttributes.Builder()
                    .setMediaSize(MediaSize.ISO_A4.asPortrait())
                    .setMinMargins(Margins(50, 50, 50, 50))
                    .build()

            editor.applyPrintAttributes(attributes)
            editor.write(outputPfd)
            editor.closeDocument()

            assertThat(outputFile.length()).isGreaterThan(0L)

            ParcelFileDescriptor.open(outputFile, ParcelFileDescriptor.MODE_READ_ONLY).use { readPfd
                ->
                val pdfRenderer = PdfRenderer(readPfd)
                assertThat(pdfRenderer.pageCount).isEqualTo(1)

                pdfRenderer.openPage(0).use { page ->
                    assertThat(page.width).isEqualTo(595)
                    assertThat(page.height).isEqualTo(841)
                }
                pdfRenderer.close()
            }
        } finally {
            inputFile.delete()
            outputFile.delete()
        }
    }

    @Test
    @EnableFlags(Flags.FLAG_FIX_PRINTING_TO_PDF)
    fun applyPrintAttributes_landscapePdfCoversTopPartOfPortraitOutput() {
        val binder = service.onBind(Intent(PdfManipulationService.ACTION_GET_EDITOR))
        val editor = IPdfEditor.Stub.asInterface(binder)

        val inputFile = createSamplePdfFile(600, 400)
        val outputFile = File.createTempFile("out_landscapeCoversTop", ".pdf", context.cacheDir)

        val inputPfd = ParcelFileDescriptor.open(inputFile, ParcelFileDescriptor.MODE_READ_WRITE)
        val outputPfd = ParcelFileDescriptor.open(outputFile, ParcelFileDescriptor.MODE_READ_WRITE)

        try {
            editor.openDocument(inputPfd)

            val attributes =
                PrintAttributes.Builder()
                    .setMediaSize(MediaSize.ISO_A4.asPortrait())
                    .setMinMargins(Margins.NO_MARGINS)
                    .build()

            editor.applyPrintAttributes(attributes)
            editor.write(outputPfd)
            editor.closeDocument()

            assertThat(outputFile.length()).isGreaterThan(0L)

            ParcelFileDescriptor.open(outputFile, ParcelFileDescriptor.MODE_READ_ONLY).use { readPfd
                ->
                val pdfRenderer = PdfRenderer(readPfd)
                assertThat(pdfRenderer.pageCount).isEqualTo(1)

                pdfRenderer.openPage(0).use { page ->
                    val bitmap =
                        Bitmap.createBitmap(page.width, page.height, Bitmap.Config.ARGB_8888)
                    page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    val heightAtOutputPage = 400 * page.width / 600

                    // Top part of the resultant page should be covered by the input PDF that is
                    // filled with blue color, the lower part should stay transparent.
                    assertThat(bitmap.getPixel(0, 0)).isEqualTo(Color.BLUE)
                    assertThat(bitmap.getPixel(page.width - 1, 0)).isEqualTo(Color.BLUE)
                    assertThat(bitmap.getPixel(0, heightAtOutputPage - 1)).isEqualTo(Color.BLUE)
                    assertThat(bitmap.getPixel(0, heightAtOutputPage + 1))
                        .isEqualTo(Color.TRANSPARENT)
                }
                pdfRenderer.close()
            }
        } finally {
            inputFile.delete()
            outputFile.delete()
        }
    }
}
