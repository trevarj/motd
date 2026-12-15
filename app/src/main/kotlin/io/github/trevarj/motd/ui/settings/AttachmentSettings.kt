package io.github.trevarj.motd.ui.settings

import android.net.Uri
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.CloudUpload
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.trevarj.motd.R
import io.github.trevarj.motd.attachment.AVAILABLE_ATTACHMENT_BACKENDS
import io.github.trevarj.motd.attachment.AttachmentBackend
import io.github.trevarj.motd.attachment.AttachmentPrefs
import io.github.trevarj.motd.attachment.PasteBackendConfig
import io.github.trevarj.motd.attachment.backendMaxBytes
import io.github.trevarj.motd.attachment.forBackend
import io.github.trevarj.motd.attachment.validateEndpoint
import io.github.trevarj.motd.ui.nav.SettingsTarget
import io.github.trevarj.motd.ui.theme.readableOutlinedTextFieldColors
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject
import io.github.trevarj.motd.ui.components.EmojiOutlinedTextField as OutlinedTextField
import io.github.trevarj.motd.ui.components.EmojiText as Text
import io.github.trevarj.motd.ui.theme.UiIcon as Icon

@HiltViewModel
class AttachmentSettingsViewModel
    @Inject
    constructor(
        private val prefs: AttachmentPrefs,
    ) : ViewModel() {
        val config = prefs.config.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), PasteBackendConfig())

        fun update(transform: (PasteBackendConfig) -> PasteBackendConfig) = viewModelScope.launch { prefs.updateConfig(transform) }
    }

@Composable
fun UploadsSettingsScreen(
    onBack: () -> Unit,
    target: SettingsTarget? = null,
    viewModel: AttachmentSettingsViewModel = hiltViewModel(),
) {
    SettingsScaffold(
        title = stringResource(R.string.settings_uploads),
        onBack = onBack,
        modifier = Modifier.testTag("screen_uploads_settings"),
    ) {
        UploadsSettingsContent(target = target, viewModel = viewModel)
    }
}

@Composable
fun UploadsSettingsContent(
    target: SettingsTarget? = null,
    viewModel: AttachmentSettingsViewModel = hiltViewModel(),
) {
    val config by viewModel.config.collectAsStateWithLifecycle()
    UploadsSettingsContent(config = config, onUpdate = { viewModel.update(it) }, target = target)
}

@Composable
fun UploadsSettingsContent(
    config: PasteBackendConfig,
    onUpdate: ((PasteBackendConfig) -> PasteBackendConfig) -> Unit,
    target: SettingsTarget? = null,
) {
    var customEndpoint by rememberSaveable { mutableStateOf(config.customEndpoint) }
    var providerSheet by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(config.customEndpoint) {
        customEndpoint = config.customEndpoint
    }

    val isCustom = config.backend == AttachmentBackend.CUSTOM_0X0
    val savedEndpoint =
        remember(isCustom, config.endpoint) {
            if (isCustom) validateEndpoint(config.endpoint) else null
        }
    val draftEndpoint =
        remember(isCustom, customEndpoint) {
            if (isCustom) validateEndpoint(customEndpoint) else null
        }
    val authority = remember(savedEndpoint) { savedEndpoint?.let { Uri.parse(it).encodedAuthority } }
    val connectionFallsBackToProvider = target == SettingsTarget.UPLOAD_CONNECTION && !isCustom
    val providerTarget =
        if (target == SettingsTarget.UPLOADS || connectionFallsBackToProvider) {
            SettingsTarget.UPLOAD_PROVIDER.name
        } else {
            target?.name
        }
    SettingsGroup(title = stringResource(R.string.settings_upload_destination)) {
        SettingsTarget(
            providerTarget,
            SettingsTarget.UPLOAD_PROVIDER.name,
        ) { targetModifier ->
            Box(targetModifier) {
                SettingsNavigationRow(
                    icon = Icons.Outlined.CloudUpload,
                    title = stringResource(R.string.settings_upload_provider),
                    summary = if (isCustom) authority ?: stringResource(R.string.upload_custom_unavailable) else null,
                    value = attachmentBackendLabel(config.backend),
                    modifier = Modifier.testTag("settings_upload_provider"),
                    onClick = { providerSheet = true },
                )
            }
        }
        SettingsDivider(afterLeadingIcon = true)
        UploadProviderGuidance(config.backend)
        val website =
            if (isCustom) {
                savedEndpoint?.takeIf { it == draftEndpoint }
            } else {
                uploadProviderWebsite(config.backend)
            }
        if (website != null) {
            val uriHandler = LocalUriHandler.current
            AssistChip(
                onClick = { uriHandler.openUri(website) },
                label = {
                    Text(
                        when (config.backend) {
                            AttachmentBackend.SOJU_FILEHOST -> stringResource(R.string.settings_upload_about_soju)
                            AttachmentBackend.CUSTOM_0X0 -> stringResource(R.string.settings_upload_open_endpoint)
                            else -> attachmentBackendLabel(config.backend)
                        },
                    )
                },
                trailingIcon = {
                    Icon(
                        Icons.AutoMirrored.Outlined.OpenInNew,
                        contentDescription = null,
                        modifier = Modifier.size(AssistChipDefaults.IconSize),
                    )
                },
                modifier = Modifier.padding(horizontal = 16.dp).testTag("settings_upload_website"),
            )
        }
    }

    if (isCustom) {
        CustomUploadConnection(
            config = config,
            endpointDraft = customEndpoint,
            endpointError = customEndpoint.isNotBlank() && draftEndpoint == null,
            onEndpointDraftChange = { customEndpoint = it },
            onUpdate = onUpdate,
            target = target,
        )
    }

    SettingsGroup(title = stringResource(R.string.settings_upload_metadata_section)) {
        val stripImages = config.stripHostedImageMetadata == true
        SwitchRow(
            title = stringResource(R.string.upload_strip_image_metadata),
            subtitle = stringResource(if (stripImages) R.string.upload_strip_image_metadata_description else R.string.upload_strip_image_metadata_off_warning),
            checked = stripImages,
            onCheckedChange = { enabled -> onUpdate { it.copy(stripHostedImageMetadata = enabled) } },
            switchTag = "settings_upload_strip_image_metadata",
            icon = Icons.Outlined.Image,
        )
        SettingsDivider(afterLeadingIcon = true)
        SwitchRow(
            title = stringResource(R.string.upload_strip_metadata),
            subtitle = stringResource(if (config.stripMetadata) R.string.upload_strip_metadata_description else R.string.upload_strip_metadata_off_warning),
            checked = config.stripMetadata,
            onCheckedChange = { enabled -> onUpdate { it.copy(stripMetadata = enabled) } },
            switchTag = "settings_upload_strip_metadata",
            requestedTarget = target?.name,
            targetName = SettingsTarget.UPLOAD_METADATA.name,
            icon = Icons.Outlined.Security,
        )
    }

    SettingsTarget(target?.name, SettingsTarget.UPLOAD_LIMIT.name) { targetModifier ->
        SettingsGroup(title = stringResource(R.string.settings_upload_limits), modifier = targetModifier) {
            val maximumMiB = uploadLimitMaximumMiB(config.backend)
            var sizeDraft by remember(config.backend, config.sizeLimitBytes) {
                mutableStateOf((config.sizeLimitBytes / MIB).toString())
            }
            val validSize = sizeDraft.toLongOrNull()?.takeIf { it in 1..maximumMiB }
            OutlinedTextField(
                colors = readableOutlinedTextFieldColors(),
                value = sizeDraft,
                onValueChange = { value ->
                    sizeDraft = value
                    value.toLongOrNull()?.takeIf { it in 1..maximumMiB }?.let { mib ->
                        onUpdate { it.copy(sizeLimitBytes = mib * MIB) }
                    }
                },
                label = { Text(stringResource(R.string.settings_upload_limit)) },
                isError = validSize == null,
                supportingText = {
                    Text(
                        stringResource(
                            if (validSize == null) R.string.settings_upload_limit_error else R.string.settings_upload_limit_desc,
                            maximumMiB,
                        ),
                    )
                },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                singleLine = true,
                modifier = Modifier.fillMaxWidth().padding(16.dp).testTag("settings_upload_size_limit"),
            )
        }
    }
    if (providerSheet) {
        SingleChoiceSheet(
            title = stringResource(R.string.settings_upload_provider),
            selected = config.backend,
            options =
                AVAILABLE_ATTACHMENT_BACKENDS.map { backend ->
                    ChoiceOption(
                        value = backend,
                        label = attachmentBackendLabel(backend),
                        summary = backendDescription(backend),
                        tag = "settings_upload_backend_${backend.name.lowercase()}",
                    )
                },
            onSelect = { backend -> onUpdate { it.forBackend(backend) } },
            onDismiss = { providerSheet = false },
            tag = "settings_upload_provider_sheet",
        )
    }
}

@Composable
private fun CustomUploadConnection(
    config: PasteBackendConfig,
    endpointDraft: String,
    endpointError: Boolean,
    onEndpointDraftChange: (String) -> Unit,
    onUpdate: ((PasteBackendConfig) -> PasteBackendConfig) -> Unit,
    target: SettingsTarget?,
) {
    val fieldModifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)
    SettingsTarget(target?.name, SettingsTarget.UPLOAD_CONNECTION.name) { targetModifier ->
        SettingsGroup(
            title = stringResource(R.string.settings_upload_endpoint),
            modifier = targetModifier,
        ) {
            var usernameDraft by remember { mutableStateOf<String?>(null) }
            var passwordDraft by remember { mutableStateOf<String?>(null) }
            OutlinedTextField(
                colors = readableOutlinedTextFieldColors(),
                value = endpointDraft,
                onValueChange = { value ->
                    onEndpointDraftChange(value)
                    if (value.isBlank()) {
                        usernameDraft = ""
                        passwordDraft = ""
                        onUpdate { it.copy(endpoint = "", customEndpoint = "", username = "", password = "") }
                    } else {
                        validateEndpoint(value)?.let { endpoint ->
                            if (config.endpoint.isNotBlank() && !sameUploadAuthority(config.endpoint, endpoint)) {
                                usernameDraft = ""
                                passwordDraft = ""
                            }
                            onUpdate {
                                val authorityChanged = it.endpoint.isNotBlank() && !sameUploadAuthority(it.endpoint, endpoint)
                                it.copy(
                                    endpoint = endpoint,
                                    customEndpoint = endpoint,
                                    username = if (authorityChanged) "" else it.username,
                                    password = if (authorityChanged) "" else it.password,
                                )
                            }
                        }
                    }
                },
                label = { Text(stringResource(R.string.settings_upload_custom_url)) },
                isError = endpointError,
                supportingText = {
                    Text(stringResource(if (endpointError) R.string.settings_upload_custom_error else R.string.settings_upload_custom_desc))
                },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                singleLine = true,
                modifier = fieldModifier.testTag("settings_upload_custom_endpoint"),
            )
            Text(
                stringResource(R.string.settings_upload_custom_authority),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            )
            OutlinedTextField(
                colors = readableOutlinedTextFieldColors(),
                value = usernameDraft ?: config.username,
                onValueChange = { value ->
                    usernameDraft = value
                    onUpdate { it.copy(username = value) }
                },
                label = { Text(stringResource(R.string.settings_upload_custom_username)) },
                singleLine = true,
                modifier = fieldModifier.testTag("settings_upload_custom_username"),
            )
            PasswordField(
                value = passwordDraft ?: config.password,
                onValueChange = { value ->
                    passwordDraft = value
                    onUpdate { it.copy(password = value) }
                },
                label = stringResource(R.string.settings_upload_custom_password),
                modifier = fieldModifier.testTag("settings_upload_custom_password"),
            )
        }
    }
}

@Composable
private fun UploadProviderGuidance(backend: AttachmentBackend) {
    val message =
        stringResource(
            when (backend) {
                AttachmentBackend.CRAFTERBIN -> R.string.settings_upload_crafterbin_guidance
                AttachmentBackend.ZERO_X_ZERO -> R.string.settings_upload_legacy_unavailable
                AttachmentBackend.CUSTOM_0X0 -> R.string.settings_upload_custom_guidance
                AttachmentBackend.LITTERBOX -> R.string.settings_upload_litterbox_guidance
                AttachmentBackend.UGUU -> R.string.settings_upload_uguu_warning
                AttachmentBackend.X0_AT -> R.string.settings_upload_x0at_warning
                AttachmentBackend.CNET -> R.string.settings_upload_cnet_warning
                AttachmentBackend.CATBOX -> R.string.settings_upload_catbox_warning
                AttachmentBackend.SOJU_FILEHOST -> R.string.settings_upload_soju_warning
                AttachmentBackend.TERMBIN -> R.string.settings_upload_termbin_warning
            },
        )
    val modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)
    val colors = MaterialTheme.colorScheme
    if (backend == AttachmentBackend.CATBOX || backend == AttachmentBackend.TERMBIN || backend == AttachmentBackend.ZERO_X_ZERO) {
        Surface(modifier = modifier, color = colors.errorContainer, shape = MaterialTheme.shapes.small) {
            Text(
                message,
                style = MaterialTheme.typography.bodySmall,
                color = colors.onErrorContainer,
                modifier = Modifier.padding(12.dp).testTag("settings_upload_guidance"),
            )
        }
    } else {
        Text(
            message,
            style = MaterialTheme.typography.bodySmall,
            color = colors.onSurfaceVariant,
            modifier = modifier.testTag("settings_upload_guidance"),
        )
    }
}

private fun uploadProviderWebsite(backend: AttachmentBackend): String? =
    when (backend) {
        AttachmentBackend.CRAFTERBIN -> "https://crafterbin.glennstack.dev"
        AttachmentBackend.X0_AT -> "https://x0.at"
        AttachmentBackend.CNET -> "https://paste.c-net.org"
        AttachmentBackend.UGUU -> "https://uguu.se/"
        AttachmentBackend.LITTERBOX -> "https://litterbox.catbox.moe/"
        AttachmentBackend.CATBOX -> "https://catbox.moe/"
        AttachmentBackend.SOJU_FILEHOST -> "https://soju.im"
        AttachmentBackend.TERMBIN -> "https://termbin.com/"
        AttachmentBackend.CUSTOM_0X0, AttachmentBackend.ZERO_X_ZERO -> null
    }

internal fun sameUploadAuthority(
    first: String,
    second: String,
): Boolean =
    runCatching {
        val a = java.net.URI(first)
        val b = java.net.URI(second)
        val aPort = if (a.port >= 0) a.port else 443
        val bPort = if (b.port >= 0) b.port else 443
        a.scheme.equals("https", ignoreCase = true) &&
            b.scheme.equals("https", ignoreCase = true) &&
            a.host.equals(b.host, ignoreCase = true) &&
            aPort == bPort
    }.getOrDefault(false)

internal fun uploadExpiryWholeDays(hours: String?): Int? =
    hours
        ?.toLongOrNull()
        ?.takeIf { it > 0L && it % 24L == 0L && it / 24L <= Int.MAX_VALUE.toLong() }
        ?.div(24L)
        ?.toInt()

internal fun uploadExpiryHours(value: String): String? {
    val trimmed = value.trim()
    if (trimmed.isEmpty()) return null
    val days =
        Regex("""(\d+)\s+days?""", RegexOption.IGNORE_CASE)
            .matchEntire(trimmed)
            ?.groupValues
            ?.get(1)
            ?.toLongOrNull()
    return days?.let { runCatching { Math.multiplyExact(it, 24L).toString() }.getOrNull() } ?: trimmed
}

internal fun uploadLimitMaximumMiB(backend: AttachmentBackend): Long = backendMaxBytes(backend) / MIB

internal fun backendHasPrivacyControls(backend: AttachmentBackend): Boolean =
    backend in
        setOf(
            AttachmentBackend.CRAFTERBIN,
            AttachmentBackend.ZERO_X_ZERO,
            AttachmentBackend.CUSTOM_0X0,
            AttachmentBackend.LITTERBOX,
        )

@Composable
internal fun attachmentBackendLabel(backend: AttachmentBackend): String =
    stringResource(
        when (backend) {
            AttachmentBackend.CRAFTERBIN -> R.string.upload_backend_crafterbin
            AttachmentBackend.ZERO_X_ZERO -> R.string.upload_backend_zero_x_zero
            AttachmentBackend.X0_AT -> R.string.upload_backend_x0_at
            AttachmentBackend.CUSTOM_0X0 -> R.string.upload_backend_custom
            AttachmentBackend.CNET -> R.string.upload_backend_cnet
            AttachmentBackend.UGUU -> R.string.upload_backend_uguu
            AttachmentBackend.LITTERBOX -> R.string.upload_backend_litterbox
            AttachmentBackend.CATBOX -> R.string.upload_backend_catbox
            AttachmentBackend.SOJU_FILEHOST -> R.string.upload_backend_soju
            AttachmentBackend.TERMBIN -> R.string.upload_backend_termbin
        },
    )

@Composable
internal fun backendDescription(backend: AttachmentBackend): String =
    stringResource(
        when (backend) {
            AttachmentBackend.CRAFTERBIN -> R.string.upload_backend_crafterbin_desc
            AttachmentBackend.ZERO_X_ZERO -> R.string.upload_backend_zero_x_zero_desc
            AttachmentBackend.X0_AT -> R.string.upload_backend_x0_at_desc
            AttachmentBackend.CUSTOM_0X0 -> R.string.upload_backend_custom_desc
            AttachmentBackend.CNET -> R.string.upload_backend_cnet_desc
            AttachmentBackend.UGUU -> R.string.upload_backend_uguu_desc
            AttachmentBackend.LITTERBOX -> R.string.upload_backend_litterbox_desc
            AttachmentBackend.CATBOX -> R.string.upload_backend_catbox_desc
            AttachmentBackend.SOJU_FILEHOST -> R.string.upload_backend_soju_desc
            AttachmentBackend.TERMBIN -> R.string.upload_backend_termbin_desc
        },
    )

@Composable
internal fun litterboxExpiryLabel(expiry: String): String =
    when (expiry) {
        "1h" -> pluralStringResource(R.plurals.settings_upload_expiry_hours, 1, 1)
        "12h" -> pluralStringResource(R.plurals.settings_upload_expiry_hours, 12, 12)
        "24h" -> pluralStringResource(R.plurals.settings_upload_expiry_hours, 24, 24)
        "72h" -> pluralStringResource(R.plurals.settings_upload_expiry_hours, 72, 72)
        else -> expiry
    }

private const val MIB = 1024L * 1024L
