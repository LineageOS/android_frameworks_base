/*
 * Copyright (C) 2022 The Android Open Source Project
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
 * limitations under the License
 */

package com.android.systemui.statusbar.notification.stack

import android.animation.AnimatorTestRule
import android.animation.ValueAnimator
import android.view.View
import androidx.test.annotation.UiThreadTest
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.log.assertDoesNotLogWtf
import com.android.systemui.log.assertLogsWtf
import com.android.systemui.statusbar.notification.PhysicsPropertyAnimator
import com.android.systemui.statusbar.notification.PhysicsPropertyAnimator.Companion.TAG_ANIMATOR_TRANSLATION_Y
import com.android.systemui.statusbar.notification.PhysicsPropertyAnimator.Companion.Y_TRANSLATION
import com.android.systemui.statusbar.notification.PropertyData
import kotlin.math.log2
import kotlin.math.sqrt
import org.junit.Assert
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
@SmallTest
@UiThreadTest
class ViewStateTest : SysuiTestCase() {
    private val viewState = ViewState(true /* usePhysicsForMovement */)
    @get:Rule val animatorTestRule = AnimatorTestRule(this)

    @Suppress("DIVISION_BY_ZERO")
    @Test
    fun testWtfs() {
        // Setting valid values doesn't cause any wtfs.
        assertDoesNotLogWtf {
            viewState.setAlpha(0.1f, "test")
            viewState.xTranslation = 0f
            viewState.setYTranslation(10f, "test")
            viewState.zTranslation = 20f
            viewState.scaleX = 0.5f
            viewState.scaleY = 0.25f
        }

        // Setting NaN values leads to wtfs being logged, and the value not being changed.
        assertLogsWtf { viewState.setAlpha(0.0f / 0.0f, "test NaN") }
        Assert.assertEquals(viewState.alpha, 0.1f)

        assertLogsWtf { viewState.xTranslation = Float.NaN }
        Assert.assertEquals(viewState.xTranslation, 0f)

        assertLogsWtf { viewState.setYTranslation(log2(-10.0).toFloat(), "test NaN") }
        Assert.assertEquals(viewState.yTranslation, 10f)

        assertLogsWtf { viewState.zTranslation = sqrt(-1.0).toFloat() }
        Assert.assertEquals(viewState.zTranslation, 20f)

        assertLogsWtf { viewState.scaleX = Float.POSITIVE_INFINITY + Float.NEGATIVE_INFINITY }
        Assert.assertEquals(viewState.scaleX, 0.5f)

        assertLogsWtf { viewState.scaleY = Float.POSITIVE_INFINITY * 0 }
        Assert.assertEquals(viewState.scaleY, 0.25f)
    }

    @Test
    fun testUsingPhysics() {
        val animatedView = View(context)
        viewState.setUsePhysicsForMovement(true)
        viewState.applyToView(animatedView)
        viewState.setYTranslation(100f, "test")
        val animationFilter = AnimationFilter().animateY()
        val animationProperties =
            object : AnimationProperties() {
                override fun getAnimationFilter(): AnimationFilter {
                    return animationFilter
                }
            }
        viewState.animateTo(animatedView, animationProperties)
        Assert.assertTrue(PhysicsPropertyAnimator.isAnimating(animatedView, Y_TRANSLATION))
    }

    @Test
    fun testCancellationCallsHandlers() {
        val animatedView = View(context)
        viewState.setUsePhysicsForMovement(true)
        viewState.applyToView(animatedView)
        viewState.setYTranslation(100f, "test")
        val animationFilter = AnimationFilter().animateY()
        val animationProperties =
            object : AnimationProperties() {
                override fun getAnimationFilter(): AnimationFilter {
                    return animationFilter
                }
            }
        animationProperties.delay = 100
        viewState.animateTo(animatedView, animationProperties)
        Assert.assertFalse(PhysicsPropertyAnimator.isAnimating(animatedView, Y_TRANSLATION))
        val propertyData =
            ViewState.getChildTag(animatedView, TAG_ANIMATOR_TRANSLATION_Y) as PropertyData
        Assert.assertTrue(
            "no handler set to cancel delayed animation",
            propertyData.endedBeforeStartingCleanupHandler != null,
        )
        viewState.cancelAnimations(animatedView)
        Assert.assertTrue(
            "Handler is still set after canceling early",
            propertyData.endedBeforeStartingCleanupHandler == null,
        )
        Assert.assertTrue("offset not reset after cancelling", propertyData.offset == 0f)
    }

    @Test
    fun testSkipToEndCallsHandlers() {
        val animatedView = View(context)
        viewState.setUsePhysicsForMovement(true)
        viewState.applyToView(animatedView)
        viewState.setYTranslation(100f, "test")
        val animationFilter = AnimationFilter().animateY()
        val animationProperties =
            object : AnimationProperties() {
                override fun getAnimationFilter(): AnimationFilter {
                    return animationFilter
                }
            }
        animationProperties.delay = 100
        viewState.animateTo(animatedView, animationProperties)
        Assert.assertFalse(PhysicsPropertyAnimator.isAnimating(animatedView, Y_TRANSLATION))
        val propertyData =
            ViewState.getChildTag(animatedView, TAG_ANIMATOR_TRANSLATION_Y) as PropertyData
        Assert.assertTrue(
            "no handler set to cancel delayed animation",
            propertyData.endedBeforeStartingCleanupHandler != null,
        )
        viewState.finishAnimations(animatedView)
        Assert.assertTrue(
            "Handler is still set after canceling early",
            propertyData.endedBeforeStartingCleanupHandler == null,
        )
        Assert.assertTrue("offset not reset after cancelling", propertyData.offset == 0f)
    }

    @Test
    fun testNotUsingPhysics() {
        val animatedView = View(context)
        viewState.setUsePhysicsForMovement(false)
        viewState.applyToView(animatedView)
        viewState.setYTranslation(100f, "test")
        val animationFilter = AnimationFilter().animateY()
        val animationProperties =
            object : AnimationProperties() {
                override fun getAnimationFilter(): AnimationFilter {
                    return animationFilter
                }
            }
        viewState.animateTo(animatedView, animationProperties)
        val tag = animatedView.getTag(TAG_ANIMATOR_TRANSLATION_Y)
        Assert.assertTrue(tag is ValueAnimator)
    }
}
