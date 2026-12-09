package io.github.trevarj.motd

import android.content.Context
import androidx.activity.ComponentDialog
import androidx.activity.OnBackPressedDispatcher
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.test.core.app.ApplicationProvider
import io.github.trevarj.motd.data.prefs.AccountEnrollmentProvider
import io.github.trevarj.motd.invite.JoinInviteCodec
import io.github.trevarj.motd.invite.JoinInviteV1
import io.github.trevarj.motd.invite.JoinInviteV2
import io.github.trevarj.motd.irc.event.IrcClientState
import io.github.trevarj.motd.ui.invite.AccountSetupContent
import io.github.trevarj.motd.ui.invite.AccountSetupPhase
import io.github.trevarj.motd.ui.invite.AccountSetupUiState
import io.github.trevarj.motd.ui.invite.ContactInviteNetwork
import io.github.trevarj.motd.ui.invite.CreateContactInviteContent
import io.github.trevarj.motd.ui.invite.CreateContactInviteUiState
import io.github.trevarj.motd.ui.invite.CreateInviteContent
import io.github.trevarj.motd.ui.invite.CreateInviteUiState
import io.github.trevarj.motd.ui.invite.JoinInviteContent
import io.github.trevarj.motd.ui.invite.JoinInvitePhase
import io.github.trevarj.motd.ui.invite.JoinInviteUiState
import io.github.trevarj.motd.ui.invite.QrInviteScannerScreen
import io.github.trevarj.motd.ui.onboarding.ConnectionChoice
import io.github.trevarj.motd.ui.onboarding.OnboardingContent
import io.github.trevarj.motd.ui.onboarding.OnboardingState
import io.github.trevarj.motd.ui.onboarding.OnboardingStep
import io.github.trevarj.motd.ui.theme.MotdTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp")
class InviteUiTest {
    @get:Rule(order = 1)
    val uiDispatcher = UiDispatcherResetRule()

    @get:Rule val compose = createComposeRule()

    @Test
    fun onboardingBottomBarScansInvite() {
        var scanned = false
        onboardingContent(state = { OnboardingState() }, onScanInvite = { scanned = true })

        compose.onNodeWithTag("onboarding_scan_invite").assertExists().performClick()
        assertTrue(scanned)
    }

    @Test
    fun wizardTrackTravelsWithNextAndReturnsWithoutMovingTheActions() {
        var state by mutableStateOf(OnboardingState())
        onboardingContent(
            state = { state },
            onNext = { state = state.copy(step = OnboardingStep.CHOICE) },
            onBack = { state = state.copy(step = OnboardingStep.WELCOME) },
        )
        val forward = compose.onNodeWithTag("onboarding_forward_button")
        val actionTop = forward.getUnclippedBoundsInRoot().top

        fun track() = compose.onNodeWithTag("onboarding_step_track").captureToImage().asAndroidBitmap()

        val welcome = track()
        compose.mainClock.autoAdvance = false
        forward.performClick()
        compose.mainClock.advanceTimeBy(80)
        val moving = track()
        assertEquals(actionTop, forward.getUnclippedBoundsInRoot().top)
        compose.mainClock.advanceTimeBy(300)
        compose.onNodeWithTag("onboarding_choice_network").assertIsDisplayed()
        assertFalse(welcome.sameAs(moving))
        assertFalse(moving.sameAs(track()))
        compose.onNodeWithTag("onboarding_back_button").performClick()
        compose.mainClock.advanceTimeBy(300)
        compose.onNodeWithTag("onboarding_scan_invite").assertIsDisplayed()
        assertTrue(welcome.sameAs(track()))
    }

    @Test
    fun onboardingCreateAccountOpensOnlyForEligibleDirectFailure() {
        val accountRequired = IrcClientState.Failed("Account required", fatal = true, canRegisterAccount = true)
        var state by mutableStateOf(
            OnboardingState(
                step = OnboardingStep.CONNECT,
                choice = ConnectionChoice.NETWORK,
                networkId = 12L,
                connState = accountRequired,
            ),
        )
        var openedNetwork: Long? = null
        onboardingContent(state = { state }, onOpenAccountSetup = { openedNetwork = it })

        compose.onNodeWithTag("onboarding_create_account").performScrollTo().performClick()
        compose.runOnIdle {
            assertEquals(12L, openedNetwork)
            state = state.copy(choice = ConnectionChoice.BOUNCER)
        }
        compose.onNodeWithTag("onboarding_create_account").assertDoesNotExist()

        compose.runOnIdle {
            state = state.copy(choice = ConnectionChoice.NETWORK, connState = IrcClientState.Failed("Server unavailable", fatal = false))
        }
        compose.onNodeWithTag("onboarding_create_account").assertDoesNotExist()

        compose.runOnIdle {
            state = state.copy(networkId = null, connState = null, networkAlreadyExists = true)
        }
        compose.onNodeWithText("This connection already exists. Change its account or network details.").assertIsDisplayed()
        compose.onNodeWithTag("onboarding_create_account").assertDoesNotExist()
    }

    private fun onboardingContent(
        state: () -> OnboardingState,
        onNext: () -> Unit = {},
        onBack: () -> Unit = {},
        onScanInvite: () -> Unit = {},
        onOpenAccountSetup: (Long) -> Unit = {},
    ) {
        compose.setContent {
            MotdTheme {
                OnboardingContent(
                    state = state(),
                    onNext = onNext,
                    onBack = onBack,
                    onSkip = {},
                    onChoose = {},
                    onChooseBouncerKind = {},
                    onSelectPreset = {},
                    onServerChange = {},
                    onAuthChange = {},
                    onSojuLoginChange = {},
                    onZncLoginChange = {},
                    onRetry = {},
                    onRetryBouncerDiscovery = {},
                    onToggleBouncer = {},
                    onBouncerAddDraftChange = {},
                    onAddBouncer = {},
                    onSelectHistoryDepth = {},
                    onFinish = {},
                    onConfirmPlaintext = {},
                    onDismissPlaintext = {},
                    onScanInvite = onScanInvite,
                    onOpenAccountSetup = onOpenAccountSetup,
                )
            }
        }
    }

    @Test
    fun scannerOffersPermissionAndPasteFallback() {
        compose.setContent { MotdTheme { QrInviteScannerScreen({}, {}, cameraAvailable = true) } }

        compose.onNodeWithTag("invite_camera_permission").assertExists()
        compose.onNodeWithTag("invite_paste").assertDoesNotExist()
        compose.onNodeWithTag("invite_paste_toggle").performClick()
        compose.onNodeWithTag("invite_paste").assertExists()
    }

    @Test
    fun cameraLessScannerKeepsPasteFallback() {
        compose.setContent { MotdTheme { QrInviteScannerScreen({}, {}, cameraAvailable = false) } }

        compose.onNodeWithTag("invite_paste").assertExists()
        compose.onNodeWithText("No camera is available. Paste a motd invite link below.").assertExists()
    }

    @Test
    fun recipientReviewsBeforeIdentity() {
        val invite = JoinInviteV1(networkName = "Ergo", host = "irc.example", port = 6697, channel = "#friends", channelKey = "secret")
        compose.setContent {
            MotdTheme {
                JoinInviteContent(
                    state = JoinInviteUiState(invite = invite, phase = JoinInvitePhase.REVIEW),
                    onBack = {},
                    onContinue = {},
                    onNickChange = {},
                    onConnect = {},
                    onRetry = {},
                    onSetupAccount = {},
                    onConfirmPlaintext = {},
                    onDismissPlaintext = {},
                )
            }
        }

        compose.onNodeWithText("#friends").assertExists()
        compose.onNodeWithText("Private-channel access is included in this invitation.").assertExists()
        compose.onNodeWithText("irc.example").assertDoesNotExist()
        compose.onNodeWithTag("invite_details_toggle").performClick()
        compose.onNodeWithText("irc.example").assertExists()
        compose.onNodeWithTag("invite_review_continue").assertExists()
    }

    @Test
    fun recipientBackUsesSameActionAndDismissesPlaintextDialogFirst() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val invite = JoinInviteV1(networkName = "Ergo", host = "irc.example", port = 6667, tls = false, channel = "#friends")
        var state by mutableStateOf(JoinInviteUiState(invite = invite, phase = JoinInvitePhase.IDENTITY))
        var backCalls = 0
        lateinit var dispatcher: OnBackPressedDispatcher
        compose.setContent {
            dispatcher = requireNotNull(LocalOnBackPressedDispatcherOwner.current).onBackPressedDispatcher
            MotdTheme {
                JoinInviteContent(
                    state = state,
                    onBack = { backCalls++ },
                    onContinue = {},
                    onNickChange = {},
                    onConnect = { state = state.copy(showPlaintextWarning = true) },
                    onRetry = {},
                    onSetupAccount = {},
                    onConfirmPlaintext = {},
                    onDismissPlaintext = { state = state.copy(showPlaintextWarning = false) },
                )
            }
        }

        val warning = compose.onNodeWithText(context.getString(R.string.add_network_plaintext_title))
        compose.onNodeWithTag("invite_connect").performClick()
        warning.assertIsDisplayed()
        compose.runOnIdle {
            (ShadowDialog.getLatestDialog() as ComponentDialog).onBackPressedDispatcher.onBackPressed()
        }
        warning.assertDoesNotExist()
        compose.onNodeWithTag("invite_nick").assertIsDisplayed()
        compose.runOnIdle { assertEquals(0, backCalls) }

        compose.onNodeWithContentDescription(context.getString(R.string.onboarding_back)).performClick()
        compose.runOnIdle {
            assertEquals(1, backCalls)
            dispatcher.onBackPressed()
            assertEquals(2, backCalls)
        }
    }

    @Test
    fun recipientReviewsV2ContactConnectionWithoutOwnershipClaim() {
        val invite = JoinInviteV2(networkName = "Ergo", host = "irc.example", port = 6697, contactNick = "inviter")
        compose.setContent {
            MotdTheme {
                JoinInviteContent(
                    state = JoinInviteUiState(invite = invite, phase = JoinInvitePhase.REVIEW),
                    onBack = {},
                    onContinue = {},
                    onNickChange = {},
                    onConnect = {},
                    onRetry = {},
                    onSetupAccount = {},
                    onConfirmPlaintext = {},
                    onDismissPlaintext = {},
                )
            }
        }

        compose.onNodeWithTag("contact_invite_review_nick").assertExists()
        compose.onNodeWithText("inviter").assertExists()
        compose
            .onNodeWithText(
                "This will connect to the network and open a private message with inviter. This invitation does not verify who owns that nickname.",
            ).assertExists()
        compose.onNodeWithTag("invite_setup_account").assertDoesNotExist()
    }

    @Test
    fun contactCreatorShowsReadyNetworkNickAndThemedQr() {
        val invite = JoinInviteV2(networkName = "Ergo", host = "irc.example", port = 6697, contactNick = "current-nick")
        compose.setContent {
            MotdTheme {
                CreateContactInviteContent(
                    state =
                        CreateContactInviteUiState(
                            loading = false,
                            networks = listOf(ContactInviteNetwork(7, "Ergo", "current-nick")),
                            selectedNetworkId = 7,
                            invite = invite,
                            qrText = JoinInviteCodec.installUri(invite),
                        ),
                    onBack = {},
                    onSelectNetwork = {},
                )
            }
        }

        compose.onNodeWithTag("contact_invite_network").assertExists()
        compose.onNodeWithTag("contact_invite_nick").assertExists()
        compose.waitUntil(timeoutMillis = 10_000) {
            compose.onAllNodesWithTag("contact_invite_qr").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithTag("contact_invite_qr").assertIsDisplayed()
        compose.onNodeWithTag("contact_invite_scan_help").assertIsDisplayed()
        compose.onNodeWithTag("contact_invite_share").assertIsDisplayed()
        compose.onNodeWithText("Share QR").assertIsDisplayed()
        compose.onNodeWithTag("contact_invite_copy").assertIsDisplayed()
    }

    @Test
    fun contactCreatorShowsProgressWhileBouncerEndpointResolves() {
        compose.setContent {
            MotdTheme {
                CreateContactInviteContent(
                    state =
                        CreateContactInviteUiState(
                            loading = false,
                            networks = listOf(ContactInviteNetwork(7, "Ergo", "current-nick")),
                            selectedNetworkId = 7,
                        ),
                    onBack = {},
                    onSelectNetwork = {},
                )
            }
        }

        compose.onNodeWithTag("contact_invite_qr_loading").assertExists()
    }

    @Test
    fun contactCreatorExplainsThatANetworkMustBeConnected() {
        compose.setContent {
            MotdTheme {
                CreateContactInviteContent(
                    state = CreateContactInviteUiState(loading = false),
                    onBack = {},
                    onSelectNetwork = {},
                )
            }
        }

        compose.onNodeWithTag("contact_invite_no_networks").assertExists()
        compose.onNodeWithText("Connect to an IRC network before creating a contact invite.").assertExists()
    }

    @Test
    fun senderExplainsInstallAndRescan() {
        val invite = JoinInviteV1(networkName = "Ergo", host = "irc.example", port = 6697, channel = "#friends")
        compose.setContent {
            MotdTheme {
                CreateInviteContent(
                    state =
                        CreateInviteUiState(
                            loading = false,
                            invite = invite,
                            includeKeyConfirmed = true,
                            qrText = "https://github.com/trevarj/motd/releases/latest#motd-invite=x",
                        ),
                    onBack = {},
                    onKeyChange = {},
                    onConfirmKey = {},
                    onRemoveKey = {},
                )
            }
        }

        compose.onNodeWithText("1.").assertExists()
        compose.onNodeWithText("Have your friend scan this code to open the motd download page.").assertExists()
        compose.onNodeWithText("2.").assertExists()
        compose.onNodeWithText("Install or open motd, then scan the same code inside the app.").assertExists()
        compose.waitUntil(timeoutMillis = 10_000) {
            compose.onAllNodesWithTag("invite_qr").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithTag("invite_qr").assertExists()
        compose.onNodeWithTag("invite_share").assertExists()
    }

    @Test
    fun accountFormRetainsChosenPasswordAndSupportsRevealHide() {
        var state by mutableStateOf(AccountSetupUiState(provider = AccountEnrollmentProvider.LIBERA, account = "alice", email = "a@example.org"))
        var submittedPassword: String? = null
        val password = "Chosen-Secret-42!"
        compose.setContent {
            MotdTheme {
                AccountSetupContent(
                    state = state,
                    onBack = {},
                    onAccountChange = { state = state.copy(account = it) },
                    onEmailChange = { state = state.copy(email = it) },
                    onPasswordChange = { state = state.copy(password = it) },
                    onVerificationChange = {},
                    onSubmit = { submittedPassword = state.password },
                    onVerify = {},
                    onRetry = {},
                )
            }
        }

        val field = compose.onNodeWithTag("account_setup_password")

        fun assertRenderedPassword(expected: String) {
            val layouts = mutableListOf<TextLayoutResult>()
            field.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { action -> assertTrue(action(layouts)) }
            assertEquals(
                expected,
                layouts
                    .single()
                    .layoutInput.text.text,
            )
        }

        field
            .performScrollTo()
            .assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Password))
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.EditableText, AnnotatedString("")))
            .performTextInput(password)
        compose.onNodeWithTag("account_setup_email").performScrollTo().performTextReplacement("recovery@example.org")
        field
            .performScrollTo()
            .assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Password))
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.EditableText, AnnotatedString("•".repeat(password.length))))
        assertRenderedPassword("•".repeat(password.length))
        compose.runOnIdle { assertEquals(password, state.password) }

        compose.onNodeWithContentDescription("Show password").performClick()
        field
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.EditableText, AnnotatedString(password)))
        assertRenderedPassword(password)
        compose.onNodeWithContentDescription("Hide password").performClick()
        field
            .assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Password))
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.EditableText, AnnotatedString("•".repeat(password.length))))
        assertRenderedPassword("•".repeat(password.length))
        compose.onNodeWithTag("account_setup_submit").performScrollTo().performClick()
        compose.runOnIdle { assertEquals(password, submittedPassword) }
    }

    @Test
    fun oftcVerificationUsesCaptchaLinkInsteadOfCode() {
        compose.setContent {
            MotdTheme {
                AccountSetupContent(
                    state =
                        AccountSetupUiState(
                            phase = AccountSetupPhase.VERIFY,
                            provider = AccountEnrollmentProvider.OFTC,
                            account = "alice",
                            verificationUrl = "https://verify.oftc.net/account/token",
                        ),
                    onBack = {},
                    onAccountChange = {},
                    onEmailChange = {},
                    onPasswordChange = {},
                    onVerificationChange = {},
                    onSubmit = {},
                    onVerify = {},
                    onRetry = {},
                )
            }
        }

        compose.onNodeWithTag("account_setup_open_verification").assertExists()
        compose.onNodeWithTag("account_setup_new_verification").assertExists()
        compose.onNodeWithTag("account_setup_code").assertDoesNotExist()
        compose.onNodeWithTag("account_setup_password").assertDoesNotExist()
    }

    @Test
    fun accountVerificationUsesDedicatedCodeField() {
        compose.setContent {
            MotdTheme {
                AccountSetupContent(
                    state =
                        AccountSetupUiState(
                            phase = AccountSetupPhase.VERIFY,
                            provider = AccountEnrollmentProvider.LIBERA,
                            account = "alice",
                        ),
                    onBack = {},
                    onAccountChange = {},
                    onEmailChange = {},
                    onPasswordChange = {},
                    onVerificationChange = {},
                    onSubmit = {},
                    onVerify = {},
                    onRetry = {},
                )
            }
        }

        compose.onNodeWithTag("account_setup_code").assertExists()
        compose.onNodeWithTag("account_setup_verify").assertExists()
        compose.onNodeWithTag("account_setup_password").assertDoesNotExist()
    }
}
