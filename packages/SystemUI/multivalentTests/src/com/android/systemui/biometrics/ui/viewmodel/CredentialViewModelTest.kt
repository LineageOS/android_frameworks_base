package com.android.systemui.biometrics.ui.viewmodel

import android.content.pm.PackageManager
import android.content.res.Configuration
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.keyguard.domain.interactor.keyguardKeyboardInteractor
import com.android.systemui.SysuiTestCase
import com.android.systemui.biometrics.data.repository.FakeDisplayStateRepository
import com.android.systemui.biometrics.data.repository.FakePromptRepository
import com.android.systemui.biometrics.domain.interactor.CredentialStatus
import com.android.systemui.biometrics.domain.interactor.FakeCredentialInteractor
import com.android.systemui.biometrics.domain.interactor.PromptCredentialInteractor
import com.android.systemui.biometrics.domain.interactor.promptSelectorInteractor
import com.android.systemui.biometrics.promptInfo
import com.android.systemui.biometrics.shared.model.BiometricModalities
import com.android.systemui.biometrics.shared.model.CredentialKind
import com.android.systemui.biometrics.shared.model.PromptKind
import com.android.systemui.biometrics.ui.biometricPromptLogoProvider
import com.android.systemui.common.ui.data.repository.configurationRepository
import com.android.systemui.common.ui.data.repository.fakeConfigurationRepository
import com.android.systemui.coroutines.collectLastValue
import com.android.systemui.display.data.repository.displayStateRepository
import com.android.systemui.display.domain.interactor.displayStateInteractor
import com.android.systemui.haptics.msdl.msdlPlayer
import com.android.systemui.keyboard.data.repository.keyboardRepository
import com.android.systemui.kosmos.testScope
import com.android.systemui.res.R
import com.android.systemui.shade.domain.interactor.shadeInteractor
import com.android.systemui.testKosmos
import com.android.systemui.util.mockito.mock
import com.android.systemui.util.mockito.whenever
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

private const val USER_ID = 9
private const val REQUEST_ID = 9L
private const val OPERATION_ID = 10L
private const val OP_PACKAGE_NAME = "biometric.testapp"

@SmallTest
@RunWith(AndroidJUnit4::class)
class CredentialViewModelTest : SysuiTestCase() {

    private val dispatcher = UnconfinedTestDispatcher()
    private val promptRepository = FakePromptRepository()
    private val credentialInteractor = FakeCredentialInteractor()

    private lateinit var viewModel: CredentialViewModel
    private var maxHeight: Int = 0

    private val kosmos = testKosmos()

    @Before
    fun setup() {
        maxHeight =
            mContext.resources.getInteger(R.integer.biometric_prompt_desktop_two_pane_max_height)
        viewModel =
            CredentialViewModel(
                mContext,
                PromptCredentialInteractor(dispatcher, promptRepository, credentialInteractor),
                kosmos.shadeInteractor,
                kosmos.promptSelectorInteractor,
                kosmos.msdlPlayer,
                kosmos.displayStateInteractor,
                kosmos.biometricPromptLogoProvider,
                kosmos.configurationRepository,
                kosmos.keyguardKeyboardInteractor,
            )

        kosmos.testScope.runCurrent()
    }

    @Test fun setsPinInputFlags() = setsInputFlags(PromptKind.Pin, expectFlags = true)

    @Test fun setsPasswordInputFlags() = setsInputFlags(PromptKind.Password, expectFlags = false)

    @Test fun setsPatternInputFlags() = setsInputFlags(PromptKind.Pattern, expectFlags = false)

    private fun setsInputFlags(type: PromptKind, expectFlags: Boolean) =
        runTestWithKind(type) {
            var flags: Int? = null
            val job = launch { viewModel.inputFlags.collect { flags = it } }

            if (expectFlags) {
                assertThat(flags).isNotNull()
            } else {
                assertThat(flags).isNull()
            }
            job.cancel()
        }

    @Test fun isStealthIgnoredByPin() = isStealthMode(PromptKind.Pin, expectStealth = false)

    @Test
    fun isStealthIgnoredByPassword() = isStealthMode(PromptKind.Password, expectStealth = false)

    @Test fun isStealthUsedByPattern() = isStealthMode(PromptKind.Pattern, expectStealth = true)

    private fun isStealthMode(type: PromptKind, expectStealth: Boolean) =
        runTestWithKind(type, init = { credentialInteractor.stealthMode = true }) {
            var stealth: Boolean? = null
            val job = launch { viewModel.stealthMode.collect { stealth = it } }

            assertThat(stealth).isEqualTo(expectStealth)

            job.cancel()
        }

    @Test
    fun animatesContents() = runTestWithKind {
        val expected = arrayOf(true, false, true)
        val animate = mutableListOf<Boolean>()
        val job = launch { viewModel.animateContents.toList(animate) }

        for (value in expected) {
            viewModel.setAnimateContents(value)
            viewModel.setAnimateContents(value)
        }
        assertThat(animate).containsExactly(*expected).inOrder()

        job.cancel()
    }

    @Test
    fun showAndClearErrors() = runTestWithKind {
        var error = ""
        val job = launch { viewModel.errorMessage.collect { error = it } }
        assertThat(error).isEmpty()

        viewModel.showPatternTooShortError()
        assertThat(error).isNotEmpty()

        viewModel.resetErrorMessage()
        assertThat(error).isEmpty()

        job.cancel()
    }

    @Test
    fun checkCredential() = runTestWithKind {
        val hat = ByteArray(2)
        credentialInteractor.verifyCredentialResponse = { _ ->
            flowOf(CredentialStatus.Success.Verified(hat))
        }

        val attestations = mutableListOf<ByteArray?>()
        val remainingAttempts = mutableListOf<RemainingAttempts?>()
        var header: CredentialHeaderViewModel? = null
        val job = launch {
            launch { viewModel.validatedAttestation.toList(attestations) }
            launch { viewModel.remainingAttempts.toList(remainingAttempts) }
            launch { viewModel.header.collect { header = it } }
        }
        assertThat(header).isNotNull()

        viewModel.checkCredential("p", header!!)

        val attestation = attestations.removeLastOrNull()
        assertThat(attestation).isSameInstanceAs(hat)
        assertThat(attestations).isEmpty()
        assertThat(remainingAttempts).containsExactly(RemainingAttempts())

        job.cancel()
    }

    @Test
    fun checkCredentialWhenBad() = runTestWithKind {
        val remaining = 2
        val urgentError = "wow"
        credentialInteractor.verifyCredentialResponse = { _ ->
            flowOf(CredentialStatus.Fail.Error("error", remaining, urgentError))
        }

        val attestations = mutableListOf<ByteArray?>()
        val remainingAttempts = mutableListOf<RemainingAttempts?>()
        var header: CredentialHeaderViewModel? = null
        val job = launch {
            launch { viewModel.validatedAttestation.toList(attestations) }
            launch { viewModel.remainingAttempts.toList(remainingAttempts) }
            launch { viewModel.header.collect { header = it } }
        }
        assertThat(header).isNotNull()

        viewModel.checkCredential("1111", header!!)

        assertThat(attestations).containsExactly(null)

        val attemptInfo = remainingAttempts.removeLastOrNull()
        assertThat(attemptInfo).isNotNull()
        assertThat(attemptInfo!!.remaining).isEqualTo(remaining)
        assertThat(attemptInfo.message).isEqualTo(urgentError)
        assertThat(remainingAttempts).containsExactly(RemainingAttempts()) // initial value

        job.cancel()
    }

    private fun runTestWithKind(
        kind: PromptKind = PromptKind.Pin,
        init: () -> Unit = {},
        block: suspend TestScope.() -> Unit,
    ) =
        runTest(dispatcher) {
            credentialInteractor.credentialKind =
                when (kind) {
                    PromptKind.Pin -> CredentialKind.Pin
                    PromptKind.Pattern -> CredentialKind.Pattern
                    PromptKind.Password -> CredentialKind.Password
                    else -> CredentialKind.None
                }
            init()
            promptRepository.setPrompt(
                promptInfo(),
                USER_ID,
                BiometricModalities(),
                REQUEST_ID,
                OPERATION_ID,
                kind,
                OP_PACKAGE_NAME,
            )
            block()
        }

    @Test
    fun isTwoPane_onDesktop_landscape_constrainedHeight_isTrue() =
        runTest(dispatcher) {
            val localViewModel = createViewModel(isDesktop = true)
            val displayStateRepository = kosmos.displayStateRepository as FakeDisplayStateRepository
            displayStateRepository.setIsLargeScreen(true)
            val config =
                Configuration().apply {
                    orientation = Configuration.ORIENTATION_LANDSCAPE
                    screenHeightDp = maxHeight - 100
                }
            kosmos.fakeConfigurationRepository.onConfigurationChange(config)

            val isTwoPane by collectLastValue(localViewModel.isTwoPane)

            assertThat(isTwoPane).isTrue()
        }

    @Test
    fun isTwoPane_onDesktop_landscape_unconstrainedHeight_isFalse() =
        runTest(dispatcher) {
            val localViewModel = createViewModel(isDesktop = true)
            val displayStateRepository = kosmos.displayStateRepository as FakeDisplayStateRepository
            displayStateRepository.setIsLargeScreen(true)
            val config =
                Configuration().apply {
                    orientation = Configuration.ORIENTATION_LANDSCAPE
                    screenHeightDp = maxHeight + 100
                }
            kosmos.fakeConfigurationRepository.onConfigurationChange(config)

            val isTwoPane by collectLastValue(localViewModel.isTwoPane)

            assertThat(isTwoPane).isFalse()
        }

    @Test
    fun isTwoPane_onTablet_landscape_isFalse() =
        runTest(dispatcher) {
            val localViewModel = createViewModel(isDesktop = false)
            val displayStateRepository = kosmos.displayStateRepository as FakeDisplayStateRepository
            displayStateRepository.setIsLargeScreen(true)
            val config =
                Configuration().apply {
                    orientation = Configuration.ORIENTATION_LANDSCAPE
                    screenHeightDp = maxHeight - 100
                }
            kosmos.fakeConfigurationRepository.onConfigurationChange(config)

            val isTwoPane by collectLastValue(localViewModel.isTwoPane)

            assertThat(isTwoPane).isFalse()
        }

    @Test
    fun isTwoPane_onMobile_landscape_isTrue() =
        runTest(dispatcher) {
            val localViewModel = createViewModel(isDesktop = false)
            val displayStateRepository = kosmos.displayStateRepository as FakeDisplayStateRepository
            displayStateRepository.setIsLargeScreen(false)
            val config =
                Configuration().apply {
                    orientation = Configuration.ORIENTATION_LANDSCAPE
                    screenHeightDp = maxHeight - 100
                }
            kosmos.fakeConfigurationRepository.onConfigurationChange(config)

            val isTwoPane by collectLastValue(localViewModel.isTwoPane)

            assertThat(isTwoPane).isTrue()
        }

    @Test
    fun isTwoPane_portrait_isFalse() =
        runTest(dispatcher) {
            val localViewModel = createViewModel(isDesktop = true)
            val displayStateRepository = kosmos.displayStateRepository as FakeDisplayStateRepository
            displayStateRepository.setIsLargeScreen(true)
            val config =
                Configuration().apply {
                    orientation = Configuration.ORIENTATION_PORTRAIT
                    screenHeightDp = maxHeight + 100
                }
            kosmos.fakeConfigurationRepository.onConfigurationChange(config)

            val isTwoPane by collectLastValue(localViewModel.isTwoPane)

            assertThat(isTwoPane).isFalse()
        }

    @Test
    fun isAnyKeyboardConnected_delegatesToInteractor() =
        runTest(dispatcher) {
            val keyboardRepository = kosmos.keyboardRepository
            val isAnyKeyboardConnected by collectLastValue(viewModel.isAnyKeyboardConnected)

            keyboardRepository.setIsAnyKeyboardConnected(true)
            assertThat(isAnyKeyboardConnected).isTrue()

            keyboardRepository.setIsAnyKeyboardConnected(false)
            assertThat(isAnyKeyboardConnected).isFalse()
        }

    private fun createViewModel(isDesktop: Boolean): CredentialViewModel {
        val packageManager = mock<PackageManager>()
        whenever(packageManager.hasSystemFeature(PackageManager.FEATURE_PC)).thenReturn(isDesktop)
        mContext.setMockPackageManager(packageManager)

        return CredentialViewModel(
            mContext,
            PromptCredentialInteractor(dispatcher, promptRepository, credentialInteractor),
            kosmos.shadeInteractor,
            kosmos.promptSelectorInteractor,
            kosmos.msdlPlayer,
            kosmos.displayStateInteractor,
            kosmos.biometricPromptLogoProvider,
            kosmos.configurationRepository,
            kosmos.keyguardKeyboardInteractor,
        )
    }
}
