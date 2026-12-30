package io.github.trevarj.motd.ui.settings

import android.content.ActivityNotFoundException
import android.content.Intent
import android.os.PowerManager
import android.text.format.DateUtils
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.PowerSettingsNew
import androidx.compose.material.icons.outlined.Science
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.trevarj.motd.BuildConfig
import io.github.trevarj.motd.R
import io.github.trevarj.motd.service.DeliveryMode
import io.github.trevarj.motd.service.TestAlertCategory
import io.github.trevarj.motd.service.TestAlertResult
import io.github.trevarj.motd.service.isBootReceiverEnabled
import io.github.trevarj.motd.service.setBootReceiverEnabled
import io.github.trevarj.motd.ui.nav.SettingsTarget
import io.github.trevarj.motd.ui.theme.LocalMotdSemanticColors
import io.github.trevarj.motd.ui.theme.MotdMotion
import io.github.trevarj.motd.ui.theme.MotdTheme
import io.github.trevarj.motd.ui.theme.readableTextButtonColors
import android.provider.Settings as AndroidSettings
import io.github.trevarj.motd.ui.components.EmojiText as Text

/** Notifications & delivery category: delivery mode (persistent/push) and battery optimization. */
@Composable
fun DeliverySettingsScreen(
    onBack: () -> Unit = {},
    target: SettingsTarget? = null,
    viewModel: DeliverySettingsViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var startOnBoot by remember(context) { mutableStateOf(isBootReceiverEnabled(context)) }
    val lifecycleOwner = LocalLifecycleOwner.current
    LaunchedEffect(viewModel) { viewModel.refreshNotificationPermission() }
    DisposableEffect(lifecycleOwner, viewModel) {
        val observer =
            object : DefaultLifecycleObserver {
                override fun onResume(owner: LifecycleOwner) {
                    viewModel.refreshNotificationPermission()
                }
            }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    DeliverySettingsContent(
        deliveryMode = state.deliveryMode,
        pushAvailability = state.pushAvailability,
        onBack = onBack,
        onDeliveryMode = viewModel::setDeliveryMode,
        onPostTestAlert = viewModel::postTestAlert,
        startOnBoot = startOnBoot,
        onStartOnBoot = { enabled ->
            setBootReceiverEnabled(context, enabled)
            startOnBoot = enabled
        },
        onSelectDistributor = viewModel::selectPushDistributor,
        onRetryPush = viewModel::retryPushSetup,
        target = target,
    )
}

@Composable
internal fun DeliverySettingsContent(
    deliveryMode: DeliveryMode,
    pushAvailability: PushAvailability,
    onBack: () -> Unit,
    onDeliveryMode: (DeliveryMode) -> Unit,
    onPostTestAlert: (TestAlertCategory) -> TestAlertResult,
    startOnBoot: Boolean = true,
    onStartOnBoot: (Boolean) -> Unit = {},
    onSelectDistributor: (String) -> Unit = {},
    onRetryPush: () -> Unit = {},
    target: SettingsTarget? = null,
) {
    val context = LocalContext.current
    var showDistributorChooser by remember { mutableStateOf(false) }
    var showTestAlert by rememberSaveable { mutableStateOf(false) }
    SettingsScaffold(title = stringResource(R.string.settings_delivery), onBack = onBack) {
        val distributorUrl = stringResource(R.string.settings_delivery_push_distributor_url)
        SettingsGroup(title = stringResource(R.string.settings_delivery_method)) {
            DeliveryGroup(
                current = deliveryMode,
                availability = pushAvailability,
                onSelect = onDeliveryMode,
                onInstallDistributor = { context.startActivity(Intent(Intent.ACTION_VIEW, distributorUrl.toUri())) },
                onChooseDistributor = { showDistributorChooser = true },
                onRetryPush = onRetryPush,
                target = target,
            )
        }
        SettingsGroup(title = stringResource(R.string.settings_notifications)) {
            // Permission is re-checked in onResume, so the warning flips while the user watches the
            // screen re-appear; ease the height change instead of jumping.
            AnimatedVisibility(
                visible = !pushAvailability.notificationsGranted,
                enter = fadeIn(MotdMotion.microFadeIn) + expandVertically(animationSpec = MotdMotion.contentSize),
                exit = fadeOut(MotdMotion.microFadeOut) + shrinkVertically(animationSpec = MotdMotion.contentSize),
            ) {
                NotificationPermissionWarning(
                    onFixNotifications = { context.startActivity(notificationSettingsIntent(context.packageName)) },
                )
            }
            SettingsTarget(target?.name, SettingsTarget.TEST_ALERT.name) { targetModifier ->
                SettingsNavigationRow(
                    title = stringResource(R.string.settings_test_alert),
                    icon = Icons.Outlined.Science,
                    modifier = targetModifier.testTag("settings_test_alert"),
                    onClick = { showTestAlert = true },
                )
            }
        }
        SettingsGroup(title = stringResource(R.string.settings_background_reliability)) {
            SettingsTarget(target?.name, SettingsTarget.START_ON_BOOT.name) { targetModifier ->
                SwitchRow(
                    title = stringResource(R.string.settings_start_on_boot),
                    subtitle = stringResource(R.string.settings_start_on_boot_desc),
                    checked = startOnBoot,
                    onCheckedChange = onStartOnBoot,
                    switchTag = "settings_start_on_boot",
                    modifier = targetModifier,
                    icon = Icons.Outlined.PowerSettingsNew,
                )
            }
            SettingsDivider(afterLeadingIcon = true)
            SettingsTarget(target?.name, SettingsTarget.BATTERY.name) { targetModifier ->
                SettingsNavigationRow(
                    title = stringResource(R.string.settings_battery),
                    icon = Icons.Outlined.Bolt,
                    summary =
                        stringResource(
                            when {
                                deliveryMode != DeliveryMode.UNIFIED_PUSH || pushAvailability.usesGooglePush -> R.string.settings_battery_desc
                                pushAvailability.protectedNetworks in 1 until pushAvailability.eligibleNetworks -> R.string.settings_battery_hybrid_desc
                                else -> R.string.settings_battery_push_desc
                            },
                        ),
                    modifier = targetModifier.testTag("settings_battery_optimization"),
                    onClick = batterySettings@{
                        if (BuildConfig.MOTD_PLAY) {
                            context.startActivity(Intent(AndroidSettings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
                            return@batterySettings
                        }
                        val pm = context.getSystemService(PowerManager::class.java)
                        val targetPackage =
                            if (deliveryMode == DeliveryMode.UNIFIED_PUSH) {
                                pushAvailability.selectedDistributor ?: context.packageName
                            } else {
                                context.packageName
                            }
                        if (pm?.isIgnoringBatteryOptimizations(targetPackage) == true) {
                            context.startActivity(Intent(AndroidSettings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
                        } else {
                            context.startActivity(
                                Intent(AndroidSettings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS)
                                    .setData("package:$targetPackage".toUri()),
                            )
                        }
                    },
                )
            }
        }
    }
    if (showTestAlert) {
        TestAlertDialog(onPost = onPostTestAlert, onDismiss = { showTestAlert = false })
    }
    if (showDistributorChooser) {
        AlertDialog(
            onDismissRequest = { showDistributorChooser = false },
            title = { Text(stringResource(R.string.settings_delivery_push_choose)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()).selectableGroup()) {
                    pushAvailability.distributors.forEach { distributor ->
                        RadioRow(
                            label = distributor.label,
                            selected = pushAvailability.selectedDistributor == distributor.packageName,
                            enabled = true,
                            modifier = Modifier.testTag("settings_push_distributor_${distributor.packageName}"),
                            onClick = {
                                showDistributorChooser = false
                                onSelectDistributor(distributor.packageName)
                            },
                        )
                    }
                }
            },
            confirmButton = {},
        )
    }
}

@Composable
private fun TestAlertDialog(
    onPost: (TestAlertCategory) -> TestAlertResult,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    var outcome by rememberSaveable { mutableStateOf<Pair<TestAlertCategory, TestAlertResult>?>(null) }
    var settingsUnavailable by rememberSaveable { mutableStateOf(false) }
    val posted = outcome
    val actionLabel =
        when (posted?.second) {
            TestAlertResult.APP_BLOCKED -> R.string.settings_delivery_push_fix_notifications
            TestAlertResult.CATEGORY_BLOCKED -> R.string.settings_test_alert_category_settings
            else -> null
        }
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.semantics { testTagsAsResourceId = true }.testTag("settings_test_alert_dialog"),
        title = { Text(stringResource(R.string.settings_test_alert)) },
        text = {
            if (posted == null) {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text(stringResource(R.string.settings_test_alert_explanation))
                    for (category in TestAlertCategory.entries) {
                        TextButton(
                            onClick = { outcome = category to onPost(category) },
                            colors = readableTextButtonColors(),
                            modifier = Modifier.testTag("settings_test_alert_${category.name.lowercase()}"),
                        ) {
                            Text(stringResource(category.label))
                        }
                    }
                }
            } else {
                val message =
                    if (settingsUnavailable) {
                        stringResource(R.string.settings_test_alert_settings_unavailable)
                    } else {
                        when (posted.second) {
                            TestAlertResult.SENT -> {
                                stringResource(R.string.settings_test_alert_sent)
                            }

                            TestAlertResult.APP_BLOCKED -> {
                                stringResource(R.string.settings_test_alert_app_blocked)
                            }

                            TestAlertResult.CATEGORY_BLOCKED -> {
                                stringResource(R.string.settings_test_alert_category_blocked, stringResource(posted.first.label))
                            }

                            TestAlertResult.UNAVAILABLE -> {
                                stringResource(R.string.settings_test_alert_unavailable)
                            }
                        }
                    }
                Text(
                    message,
                    modifier =
                        Modifier
                            .testTag("settings_test_alert_result")
                            .semantics { liveRegion = LiveRegionMode.Polite },
                )
            }
        },
        confirmButton = {
            if (actionLabel != null && posted != null) {
                TextButton(
                    onClick = {
                        val channelId = posted.first.channelId.takeIf { posted.second == TestAlertResult.CATEGORY_BLOCKED }
                        try {
                            context.startActivity(notificationSettingsIntent(context.packageName, channelId))
                            onDismiss()
                        } catch (_: ActivityNotFoundException) {
                            settingsUnavailable = true
                        } catch (_: SecurityException) {
                            settingsUnavailable = true
                        }
                    },
                    colors = readableTextButtonColors(),
                    modifier = Modifier.testTag("settings_test_alert_open_settings"),
                ) {
                    Text(stringResource(actionLabel))
                }
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                colors = readableTextButtonColors(),
                modifier = Modifier.testTag("settings_test_alert_dismiss"),
            ) {
                Text(stringResource(if (posted == null) R.string.action_cancel else R.string.action_dismiss))
            }
        },
    )
}

private val TestAlertCategory.label: Int
    get() =
        when (this) {
            TestAlertCategory.MESSAGES -> R.string.settings_test_alert_messages
            TestAlertCategory.MENTIONS -> R.string.mentions_title
        }

private fun notificationSettingsIntent(
    packageName: String,
    channelId: String? = null,
): Intent {
    val action =
        if (channelId == null) AndroidSettings.ACTION_APP_NOTIFICATION_SETTINGS else AndroidSettings.ACTION_CHANNEL_NOTIFICATION_SETTINGS
    return Intent(action).putExtra(AndroidSettings.EXTRA_APP_PACKAGE, packageName).apply {
        if (channelId != null) putExtra(AndroidSettings.EXTRA_CHANNEL_ID, channelId)
    }
}

@Composable
private fun DeliveryGroup(
    current: DeliveryMode,
    availability: PushAvailability,
    onSelect: (DeliveryMode) -> Unit,
    onInstallDistributor: () -> Unit,
    onChooseDistributor: () -> Unit,
    onRetryPush: () -> Unit,
    target: SettingsTarget? = null,
) {
    Column(Modifier.selectableGroup()) {
        SettingsTarget(
            if (target == SettingsTarget.DELIVERY) SettingsTarget.PERSISTENT_DELIVERY.name else target?.name,
            SettingsTarget.PERSISTENT_DELIVERY.name,
        ) { targetModifier ->
            RadioRow(
                label = stringResource(R.string.settings_delivery_socket),
                subtitle = stringResource(R.string.settings_delivery_socket_desc),
                selected = current == DeliveryMode.PERSISTENT_SOCKET,
                enabled = true,
                onClick = { onSelect(DeliveryMode.PERSISTENT_SOCKET) },
                modifier = targetModifier,
            )
        }
        // Selectable once the bouncer advertises webpush; a missing distributor is surfaced as
        // actionable guidance rather than a silently-disabled control (registration self-heals when
        // a distributor is installed). Only the missing-webpush case disables the control.
        val subtitle =
            when {
                availability.needsDistributor -> stringResource(R.string.settings_delivery_push_needs_distributor)
                availability.selectable && availability.usesGooglePush -> stringResource(R.string.settings_delivery_google_push_desc)
                availability.selectable -> stringResource(R.string.settings_delivery_push_desc)
                else -> stringResource(R.string.settings_delivery_push_unavailable)
            }
        SettingsTarget(target?.name, SettingsTarget.UNIFIED_PUSH.name) { targetModifier ->
            RadioRow(
                label = stringResource(if (availability.usesGooglePush) R.string.settings_delivery_google_push else R.string.settings_delivery_push),
                subtitle = subtitle,
                selected = current == DeliveryMode.UNIFIED_PUSH,
                enabled = availability.selectable,
                onClick = {
                    onSelect(DeliveryMode.UNIFIED_PUSH)
                    if (availability.distributors.size > 1 && availability.selectedDistributor == null) {
                        onChooseDistributor()
                    }
                },
                modifier = targetModifier.testTag("settings_unified_push_row"),
            )
        }
    }
    AnimatedVisibility(
        visible = availability.needsDistributor,
        enter = fadeIn(MotdMotion.microFadeIn) + expandVertically(animationSpec = MotdMotion.contentSize),
        exit = fadeOut(MotdMotion.microFadeOut) + shrinkVertically(animationSpec = MotdMotion.contentSize),
    ) {
        SettingsActionRow(
            title = stringResource(R.string.settings_delivery_push_install_distributor),
            modifier = Modifier.padding(start = 36.dp).testTag("settings_install_distributor"),
            onClick = onInstallDistributor,
        )
    }
    AnimatedVisibility(
        visible = current == DeliveryMode.UNIFIED_PUSH,
        enter = fadeIn(MotdMotion.microFadeIn) + expandVertically(animationSpec = MotdMotion.contentSize),
        exit = fadeOut(MotdMotion.microFadeOut) + shrinkVertically(animationSpec = MotdMotion.contentSize),
    ) {
        PushStatus(
            availability = availability,
            onChooseDistributor = onChooseDistributor,
            onRetry = onRetryPush,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PushStatus(
    availability: PushAvailability,
    onChooseDistributor: () -> Unit,
    onRetry: () -> Unit,
) {
    val title =
        stringResource(
            when (availability.setupStatus) {
                PushSetupStatus.CHOOSE_DISTRIBUTOR -> R.string.settings_delivery_push_status_choose
                PushSetupStatus.REQUESTING_ENDPOINT -> R.string.settings_delivery_push_status_endpoint
                PushSetupStatus.WAITING_FOR_SERVER -> R.string.settings_delivery_push_status_server
                PushSetupStatus.VERIFYING -> R.string.settings_delivery_push_status_verifying
                PushSetupStatus.ACTIVE -> R.string.settings_delivery_push_status_active
                PushSetupStatus.PARTIAL_FALLBACK -> R.string.settings_delivery_push_status_partial
                PushSetupStatus.NEEDS_ATTENTION -> R.string.settings_delivery_push_status_attention
            },
        )
    val scheme = MaterialTheme.colorScheme
    val detailStyle = MaterialTheme.typography.bodySmall
    Column(Modifier.fillMaxWidth().testTag("settings_push_status_card")) {
        SettingsDivider()
        Column(
            modifier = Modifier.padding(start = 16.dp, top = 12.dp, end = 16.dp, bottom = 4.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            availability.distributors
                .firstOrNull { it.packageName == availability.selectedDistributor && !it.embedded }
                ?.let { Text(it.label, style = detailStyle) }
            if (availability.eligibleNetworks > 0) {
                Text(
                    pluralStringResource(
                        R.plurals.settings_delivery_push_coverage,
                        availability.eligibleNetworks,
                        availability.protectedNetworks,
                        availability.eligibleNetworks,
                    ),
                    style = detailStyle,
                )
            }
            availability.lastSuccessAt?.let {
                Text(
                    stringResource(
                        R.string.settings_delivery_push_last_success,
                        DateUtils.getRelativeTimeSpanString(it).toString(),
                    ),
                    style = detailStyle,
                )
            }
            availability.errorCode?.let {
                Text(
                    stringResource(R.string.settings_delivery_push_error, it.replace('_', ' ').lowercase()),
                    style = detailStyle,
                    color = scheme.error,
                )
            }
            Text(stringResource(R.string.settings_delivery_push_scope), style = detailStyle, color = scheme.onSurfaceVariant)
        }
        FlowRow(
            modifier = Modifier.padding(horizontal = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            if (availability.distributors.isNotEmpty()) {
                TextButton(
                    colors = readableTextButtonColors(background = scheme.surfaceContainerLow),
                    onClick = onChooseDistributor,
                    modifier = Modifier.testTag("settings_push_choose_distributor"),
                ) {
                    Text(
                        stringResource(
                            if (availability.selectedDistributor == null) {
                                R.string.settings_delivery_push_choose
                            } else {
                                R.string.settings_delivery_push_change
                            },
                        ),
                    )
                }
            }
            TextButton(
                colors = readableTextButtonColors(background = scheme.surfaceContainerLow),
                onClick = onRetry,
                modifier = Modifier.testTag("settings_push_retry"),
            ) { Text(stringResource(R.string.settings_delivery_push_retry)) }
        }
    }
}

@Composable
private fun NotificationPermissionWarning(onFixNotifications: () -> Unit) {
    val colors = LocalMotdSemanticColors.current
    Card(
        colors = CardDefaults.cardColors(containerColor = colors.warningContainer, contentColor = colors.onWarningContainer),
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 8.dp)
                .testTag("settings_notification_permission_warning"),
    ) {
        Column(Modifier.padding(start = 12.dp, top = 12.dp, end = 12.dp)) {
            Text(
                stringResource(R.string.settings_delivery_notifications_blocked),
                style = MaterialTheme.typography.titleSmall,
            )
            Text(
                stringResource(R.string.settings_delivery_notifications_blocked_desc),
                style = MaterialTheme.typography.bodySmall,
            )
            TextButton(
                onClick = onFixNotifications,
                colors =
                    readableTextButtonColors(
                        background = colors.warningContainer,
                        colors = ButtonDefaults.textButtonColors(contentColor = colors.onWarningContainer),
                    ),
                modifier = Modifier.testTag("settings_fix_notifications"),
            ) { Text(stringResource(R.string.settings_delivery_push_fix_notifications)) }
        }
    }
}

@Preview
@Composable
private fun DeliverySettingsPreview() {
    MotdTheme {
        DeliverySettingsContent(
            deliveryMode = DeliveryMode.PERSISTENT_SOCKET,
            pushAvailability = PushAvailability(),
            onBack = {},
            onDeliveryMode = {},
            onPostTestAlert = { TestAlertResult.SENT },
        )
    }
}
