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

package com.google.android.lint

import com.android.SdkConstants
import com.android.tools.lint.detector.api.Category
import com.android.tools.lint.detector.api.Context
import com.android.tools.lint.detector.api.Implementation
import com.android.tools.lint.detector.api.Issue
import com.android.tools.lint.detector.api.Location
import com.android.tools.lint.detector.api.ResourceXmlDetector
import com.android.tools.lint.detector.api.Scope
import com.android.tools.lint.detector.api.Severity
import com.android.tools.lint.detector.api.XmlContext
import org.w3c.dom.Attr
import org.w3c.dom.Element

/**
 * Lint Detector for checking if vector path strings are marked translatable.
 *
 * Any string resource that is referenced as 'android:pathData' in a VectorDrawable or
 * AnimatedVectorDrawable must have 'translatable="false"' to prevent bootloops or crashes
 * when pseudo-localized (e.g. en-XA, ar-XB) or translated.
 */
class TranslatablePathDataDetector : ResourceXmlDetector() {

    private data class PathDataRef(val stringName: String, val location: Location)

    private val translatableStrings = mutableSetOf<String>()
    private val pathDataReferences = mutableListOf<PathDataRef>()

    override fun getApplicableElements(): Collection<String>? = listOf("string")

    override fun visitElement(context: XmlContext, element: Element) {
        val name = element.getAttribute("name")
        if (name.isEmpty()) return
        val translatableAttr = element.getAttribute("translatable").trim().lowercase()
        val translatable = translatableAttr != "false" && translatableAttr != "0"
        if (translatable) {
            translatableStrings.add(name)
        }
    }

    override fun getApplicableAttributes(): Collection<String>? = listOf("pathData")

    override fun visitAttribute(context: XmlContext, attribute: Attr) {
        if (SdkConstants.ANDROID_URI != attribute.namespaceURI) return
        val value = attribute.value ?: return
        if (value.startsWith("@") && value.contains("string/")) {
            val stringName = value.substringAfter("string/")
            pathDataReferences.add(PathDataRef(stringName, context.getLocation(attribute)))
        }
    }

    @Suppress("DEPRECATION")
    override fun afterCheckProject(context: Context) {
        for (ref in pathDataReferences) {
            if (ref.stringName in translatableStrings) {
                context.report(
                    ISSUE,
                    ref.location,
                    "The string resource `${ref.stringName}` is used as `android:pathData` but is translatable (strings are translatable by default). " +
                            "Please set `translatable=\"false\"` on the string resource declaration to prevent " +
                            "pseudo-localization crashes."
                )
            }
        }
    }

    companion object {
        private val IMPLEMENTATION = Implementation(
            TranslatablePathDataDetector::class.java,
            Scope.RESOURCE_FILE_SCOPE
        )

        @JvmField
        val ISSUE = Issue.create(
            id = "TranslatablePathData",
            briefDescription = "Path data resource is translatable",
            explanation = """
                Vector drawable path strings (referenced via `android:pathData`) must not be translatable. \
                Translating or pseudolocalizing these strings (e.g. for `en-XA` or `ar-XB`) changes the path command \
                characters, leading to runtime exceptions and bootloops. \
                Please add `translatable="false"` to the `<string>` declaration in your values XML file.
            """,
            category = Category.CORRECTNESS,
            priority = 8,
            severity = Severity.ERROR,
            implementation = IMPLEMENTATION
        )
    }
}
