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
package android.agenticon

import android.R
import android.agenticon.AgentTaskEvent.ExtraContent
import android.agenticon.AgentTaskEvent.ExtraContent.getMaxAllowedLeadingIcons
import android.agenticon.AgentTaskEvent.ExtraContent.getMaxAllowedTrailingIcons
import android.content.Context
import android.graphics.Bitmap
import android.graphics.drawable.Icon
import android.os.Parcel
import android.text.TextUtils
import androidx.test.InstrumentationRegistry
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.google.common.truth.Truth
import com.google.common.truth.Truth.assertThat
import org.junit.Assert
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test
import org.junit.function.ThrowingRunnable
import org.junit.runner.RunWith

@android.platform.test.annotations.DisabledOnRavenwood
@RunWith(AndroidJUnit4::class)
@SmallTest
class AgentTaskEventExtraContentTests {
    private lateinit var context: Context
    private lateinit var icon: Icon
    private val text: CharSequence = "test event text"

    @Before
    fun setup() {
        context = InstrumentationRegistry.getTargetContext()
        icon = Icon.createWithResource(context, android.R.drawable.ic_menu_help)
    }

    @Test
    fun testLargeBitmap_scaledDown() {
        val maxSize = AgentTaskUpdate.MAX_ICON_SIZE_PX
        // MAX_ICON_SIZE_PX is a multiple of 8, so there won't be rounding
        val ratioIcon = 4
        val largeLeadingIcon = Icon.createWithBitmap(
            Bitmap.createBitmap(maxSize * ratioIcon, maxSize, Bitmap.Config.ARGB_8888)
        )
        val largeTrailingIcon = Icon.createWithBitmap(
            Bitmap.createBitmap(maxSize * ratioIcon, maxSize, Bitmap.Config.ARGB_8888)
        )

        val event = ExtraContent.Builder("test")
            .setLeadingIcons(listOf(largeLeadingIcon))
            .setTrailingIcons(listOf(largeTrailingIcon))
            .build()

        val scaledLeadingIconBitmap: Bitmap = event.leadingIcons.first().getBitmap()
        Assert.assertTrue(scaledLeadingIconBitmap.getWidth() <= maxSize)
        Assert.assertTrue(scaledLeadingIconBitmap.getHeight() <= maxSize)
        Assert.assertEquals(
            ratioIcon.toLong(),
            (scaledLeadingIconBitmap.getWidth() / scaledLeadingIconBitmap.getHeight()).toLong()
        )

        val scaledTrailingIconBitmap: Bitmap = event.leadingIcons.first().getBitmap()
        Assert.assertTrue(scaledTrailingIconBitmap.getWidth() <= maxSize)
        Assert.assertTrue(scaledTrailingIconBitmap.getHeight() <= maxSize)
        Assert.assertEquals(
            ratioIcon.toLong(),
            (scaledTrailingIconBitmap.getWidth() / scaledTrailingIconBitmap.getHeight()).toLong()
        )
    }

    @Test
    fun testAllIconsAreChecked() {
        val leadingIcon: Icon = Icon.createWithResource(context, R.drawable.alert_dark_frame)
        val trailingIcon: Icon = Icon.createWithResource(context, R.drawable.alert_light_frame)

        val event = ExtraContent.Builder("test")
            .setLeadingIcons(listOf(leadingIcon))
            .setTrailingIcons(listOf(trailingIcon))
            .build()

        val consumer = IconConsumer()
        event.checkPermissionForIcons(consumer)

        Truth.assertThat(consumer.mAccepted).containsExactly(leadingIcon, trailingIcon)
    }

    @Test
    fun testBadParcel_nullIconInList() {
        val parcel = Parcel.obtain()
        TextUtils.writeToParcel("test", parcel, 0) // text
        val leadingIcons = ArrayList<Icon?>()
        leadingIcons.add(null)
        parcel.writeTypedList<Icon?>(leadingIcons, 0) // leading icons
        val trailingIcons = ArrayList<Icon?>()
        parcel.writeTypedList<Icon?>(trailingIcons, 0) // trailing icons

        parcel.setDataPosition(0)
        assertThrows(
            java.lang.NullPointerException::class.java,
            ThrowingRunnable { ExtraContent.CREATOR.createFromParcel(parcel) }
        )

        parcel.recycle()
    }

    // The following tests should be moved to CTS when the API is made public

    @Test
    fun testEventBuilder_text_validArgs_succeeds() {
        val event = AgentTaskEvent.Builder("test")
            .build()

        assertThat(event).isNotNull()
        assertThat(event.extraContent).isNull()
    }

    @Test
    fun testEventBuilder_leadingIcons_validArgs_succeeds() {
        val event = AgentTaskEvent.Builder(
            /*leadingIcons =*/ listOf(icon),
            /*trailingIcons =*/ emptyList()
        ).build()

        assertThat(event).isNotNull()
        assertThat(event.extraContent).isNull()
    }

    @Test
    fun testEventBuilder_setters_work() {
        val extraContent = AgentTaskEvent.ExtraContent.Builder("extraContent").build()
        val event = AgentTaskEvent.Builder(text)
            .setExtraContent(extraContent)
            .build()

        assertThat(event.extraContent).isEqualTo(extraContent)
    }

    @Test
    fun testEventBuilder_settersNullOrEmpty_work() {
        val extraContent = AgentTaskEvent.ExtraContent.Builder("extraContent").build()
        val event = AgentTaskEvent.Builder(text)
            .setExtraContent(extraContent)
            .setExtraContent(null)
            .build()

        assertThat(event.extraContent).isNull()
    }

    @Test
    fun testEventBuilder_copyConstructor_works() {
        val extraContent = AgentTaskEvent.ExtraContent.Builder("extraContent").build()
        val originalBuilder = AgentTaskEvent.Builder(text)
            .setExtraContent(extraContent)

        val copiedBuilder = AgentTaskEvent.Builder(originalBuilder)
        val event = copiedBuilder.build()

        assertThat(event.extraContent).isEqualTo(extraContent)
    }

    @Test
    fun testEventParcelable_works() {
        val extraContent = AgentTaskEvent.ExtraContent.Builder("extraContent").build()
        val event = AgentTaskEvent.Builder(text)
            .setExtraContent(extraContent)
            .build()

        val parcel = Parcel.obtain()
        event.writeToParcel(parcel, 0)
        parcel.setDataPosition(0)

        val createdEvent = AgentTaskEvent.CREATOR.createFromParcel(parcel)
        parcel.recycle()

        assertThat(createdEvent).isNotNull()
        assertThat(createdEvent.extraContent!!.text).isEqualTo(extraContent.text)
    }

    @Test
    fun testBuilder_text_validArgs_succeeds() {
        val event = AgentTaskEvent.ExtraContent.Builder(text)
            .build()

        assertThat(event).isNotNull()
        assertThat(event.text).isEqualTo(text)
        assertThat(event.leadingIcons).isEmpty()
        assertThat(event.trailingIcons).isEmpty()
    }

    @Test
    fun testBuilder_leadingIcons_validArgs_succeeds() {
        val event = AgentTaskEvent.ExtraContent.Builder(
            /*leadingIcons =*/
            listOf(icon),
            /*trailingIcons =*/
            emptyList(),
        ).build()

        assertThat(event).isNotNull()
        assertThat(event.text).isNull()
        assertThat(event.leadingIcons).containsExactly(icon)
        assertThat(event.trailingIcons).isEmpty()
    }

    @Test
    fun testBuilder_trailingIcons_validArgs_succeeds() {
        val event = AgentTaskEvent.ExtraContent.Builder(
            /*leadingIcons =*/
            emptyList(),
            /*trailingIcons =*/
            listOf(icon),
        ).build()

        assertThat(event).isNotNull()
        assertThat(event.text).isNull()
        assertThat(event.leadingIcons).isEmpty()
        assertThat(event.trailingIcons).containsExactly(icon)
    }

    @Test
    fun testMaxLeadingIcons_atLeastOne() {
        assertThat(getMaxAllowedLeadingIcons()).isAtLeast(1)
    }

    @Test
    fun testMaxLeadingIcons_correctValue() {
        assertThat(getMaxAllowedLeadingIcons()).isEqualTo(3)
    }

    @Test
    fun testMaxTrailingIcons_atLeastOne() {
        assertThat(getMaxAllowedTrailingIcons()).isAtLeast(1)
    }

    @Test
    fun testMaxTrailingIcons_correctValue() {
        assertThat(getMaxAllowedTrailingIcons()).isEqualTo(1)
    }

    @Test
    fun testBuilder_nullText_throwsNPE() {
        assertThrows(NullPointerException::class.java) {
            AgentTaskEvent.ExtraContent.Builder(nullValue<CharSequence>())
        }
    }

    @Test
    fun testBuilder_emptyText_throwsIllegalArgumentException() {
        assertThrows(IllegalArgumentException::class.java) {
            AgentTaskEvent.ExtraContent.Builder("")
        }
    }

    @Test
    fun testBuilder_nullIconLeadingIconsList_throwsNPE() {
        assertThrows(NullPointerException::class.java) {
            AgentTaskEvent.ExtraContent.Builder(
                /*leadingIcons=*/
                nullValue(),
                /*trailingIcons=*/
                listOf(icon),
            )
        }
    }

    @Test
    fun testBuilder_nullIconTrailingIconsList_throwsNPE() {
        assertThrows(NullPointerException::class.java) {
            AgentTaskEvent.ExtraContent.Builder(
                /*leadingIcons=*/
                listOf(icon),
                /*trailingIcons=*/
                nullValue(),
            )
        }
    }

    @Test
    fun testBuilder_emptyIconLists_throwsIllegalArgumentException() {
        assertThrows(IllegalArgumentException::class.java) {
            AgentTaskEvent.ExtraContent.Builder(emptyList(), emptyList())
        }
    }

    @Test
    fun testBuilder_leadingIconListWithNull_throwsNPE() {
        assertThrows(NullPointerException::class.java) {
            AgentTaskEvent.ExtraContent.Builder(listOf(null), listOf(icon))
        }
    }

    @Test
    fun testBuilder_trailingIconListWithNull_throwsNPE() {
        assertThrows(NullPointerException::class.java) {
            AgentTaskEvent.ExtraContent.Builder(listOf(icon), listOf(null))
        }
    }

    @Test
    fun testBuilder_setters_work() {
        val leadingIcon = Icon.createWithResource(context, android.R.drawable.ic_menu_help)
        val trailingIcon = Icon.createWithResource(context, android.R.drawable.ic_menu_help)
        val event = AgentTaskEvent.ExtraContent.Builder(text)
            .setLeadingIcons(listOf(leadingIcon))
            .setTrailingIcons(listOf(trailingIcon))
            .build()

        assertThat(event.text).isEqualTo(text)
        assertThat(event.leadingIcons).containsExactly(leadingIcon)
        assertThat(event.trailingIcons).containsExactly(trailingIcon)
    }

    @Test
    fun testBuilder_setText_work() {
        val event = AgentTaskEvent.ExtraContent.Builder(listOf(icon), emptyList())
            .setText(text)
            .build()

        assertThat(event.text).isEqualTo(text)
    }

    @Test
    fun testBuilder_settersEmpty_work() {
        val leadingIcon = Icon.createWithResource(context, android.R.drawable.ic_menu_help)
        val trailingIcon = Icon.createWithResource(context, android.R.drawable.ic_menu_help)
        val event = AgentTaskEvent.ExtraContent.Builder(text)
            .setLeadingIcons(listOf(leadingIcon))
            .setTrailingIcons(listOf(trailingIcon))
            .setLeadingIcons(emptyList())
            .setTrailingIcons(emptyList())
            .build()

        assertThat(event.leadingIcons).isEmpty()
        assertThat(event.trailingIcons).isEmpty()
    }

    @Test
    fun testBuilder_copyConstructor_works() {
        val leadingIcon = Icon.createWithResource(context, android.R.drawable.ic_menu_help)
        val trailingIcon = Icon.createWithResource(context, android.R.drawable.ic_menu_help)
        val originalBuilder = AgentTaskEvent.ExtraContent.Builder(text)
            .setLeadingIcons(listOf(leadingIcon))
            .setTrailingIcons(listOf(trailingIcon))

        val copiedBuilder = AgentTaskEvent.ExtraContent.Builder(originalBuilder)
        val event = copiedBuilder.build()

        assertThat(event.text).isEqualTo(text)
        assertThat(event.leadingIcons).containsExactly(leadingIcon)
        assertThat(event.trailingIcons).containsExactly(trailingIcon)
    }

    @Test
    fun testParcelable_works() {
        val leadingIcon = Icon.createWithResource(context, android.R.drawable.ic_menu_help)
        val trailingIcon = Icon.createWithResource(context, android.R.drawable.ic_menu_help)
        val event = AgentTaskEvent.ExtraContent.Builder(text)
            .setLeadingIcons(listOf(leadingIcon))
            .setTrailingIcons(listOf(trailingIcon))
            .build()

        val parcel = Parcel.obtain()
        event.writeToParcel(parcel, 0)
        parcel.setDataPosition(0)

        val createdEvent = AgentTaskEvent.ExtraContent.CREATOR.createFromParcel(parcel)
        parcel.recycle()

        assertThat(createdEvent).isNotNull()
        assertThat(createdEvent.text.toString()).isEqualTo(event.text.toString())

        assertThat(createdEvent.leadingIcons.size).isEqualTo(event.leadingIcons.size)
        createdEvent.leadingIcons
            .zip(event.leadingIcons)
            .forEach { (createdIcon, originalIcon) ->
                assertThat(createdIcon.resId).isEqualTo(originalIcon.resId)
            }

        createdEvent.trailingIcons
            .zip(event.trailingIcons)
            .forEach { (createdIcon, originalIcon) ->
                assertThat(createdIcon.resId).isEqualTo(originalIcon.resId)
            }
    }

    @Test
    fun testBuilder_noTextOrIcon_throwsException() {
        val builder = AgentTaskEvent.ExtraContent.Builder(text).setText(null)
        assertThrows(IllegalStateException::class.java) {
            builder.build()
        }

        builder.setText("")
        assertThrows(IllegalStateException::class.java) {
            builder.build()
        }
    }

    @Test
    fun testBuilder_tooManyLeadingIcons_truncatesList() {
        val leadingIcons = buildList {
            repeat(getMaxAllowedLeadingIcons() + 1) {
                add(Icon.createWithResource(context, android.R.drawable.ic_menu_help))
            }
        }
        val extraContent = AgentTaskEvent.ExtraContent.Builder(leadingIcons, emptyList()).build()

        assertThat(extraContent.leadingIcons)
            .containsExactlyElementsIn(
                leadingIcons.take(getMaxAllowedLeadingIcons())
            ).inOrder()
    }

    @Test
    fun testSetLeadingIcons_tooManyLeadingIcons_truncatesList() {
        val leadingIcons = buildList {
            repeat(getMaxAllowedLeadingIcons() + 1) {
                add(Icon.createWithResource(context, android.R.drawable.ic_menu_help))
            }
        }
        val extraContent = AgentTaskEvent.ExtraContent.Builder("test")
            .setLeadingIcons(leadingIcons)
            .build()

        assertThat(extraContent.leadingIcons)
            .containsExactlyElementsIn(
                leadingIcons.take(getMaxAllowedLeadingIcons())
            ).inOrder()
    }

    @Test
    fun testBuilder_tooManyTrailingIcons_truncatesList() {
        val trailingIcons = buildList {
            repeat(getMaxAllowedTrailingIcons() + 1) {
                add(Icon.createWithResource(context, android.R.drawable.ic_menu_help))
            }
        }

        val extraContent = AgentTaskEvent.ExtraContent.Builder(emptyList(), trailingIcons).build()

        assertThat(extraContent.trailingIcons)
            .containsExactlyElementsIn(
                trailingIcons.take(getMaxAllowedTrailingIcons())
            ).inOrder()
    }

    @Test
    fun testSetTrailingIcons_tooManyTrailingIcons_truncatesList() {
        val trailingIcons = buildList {
            repeat(getMaxAllowedTrailingIcons() + 1) {
                add(Icon.createWithResource(context, android.R.drawable.ic_menu_help))
            }
        }
        val extraContent = AgentTaskEvent.ExtraContent.Builder("test")
            .setTrailingIcons(trailingIcons)
            .build()

        assertThat(extraContent.trailingIcons)
            .containsExactlyElementsIn(
                trailingIcons.take(getMaxAllowedTrailingIcons())
            ).inOrder()
    }

    companion object {
        @Suppress("UNCHECKED_CAST")
        private fun <T> nullValue(): T = null as T
    }
}
