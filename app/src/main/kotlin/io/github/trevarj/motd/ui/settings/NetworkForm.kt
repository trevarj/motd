package io.github.trevarj.motd.ui.settings

import android.app.Activity
import android.content.ActivityNotFoundException
import android.security.KeyChain
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import io.github.trevarj.motd.R
import io.github.trevarj.motd.bouncer.BouncerKind
import io.github.trevarj.motd.bouncer.SojuLoginForm
import io.github.trevarj.motd.bouncer.ZncLoginForm
import io.github.trevarj.motd.data.db.NetworkEntity
import io.github.trevarj.motd.data.db.NetworkRole
import io.github.trevarj.motd.data.db.ObfsMode
import io.github.trevarj.motd.irc.client.NickServIdentifySyntax
import io.github.trevarj.motd.irc.client.SaslMechanism
import io.github.trevarj.motd.ui.onboarding.AuthForm
import io.github.trevarj.motd.ui.onboarding.AuthMode
import io.github.trevarj.motd.ui.onboarding.ServerForm
import io.github.trevarj.motd.ui.settings.addnetwork.NetworkGuidanceKind
import io.github.trevarj.motd.ui.settings.addnetwork.NetworkPreset
import io.github.trevarj.motd.ui.settings.addnetwork.NetworkPresetId
import io.github.trevarj.motd.ui.theme.MotdMotion
import io.github.trevarj.motd.ui.theme.readableForeground
import io.github.trevarj.motd.ui.theme.readableOutlinedTextFieldColors
import io.github.trevarj.motd.ui.theme.readableTextButtonColors
import kotlinx.coroutines.launch
import io.github.trevarj.motd.ui.components.EmojiOutlinedTextField as OutlinedTextField
import io.github.trevarj.motd.ui.components.EmojiText as Text
import io.github.trevarj.motd.ui.theme.UiIcon as Icon

/**
 * Reusable server + auth edit form, shared by onboarding steps 3-4 and NetworkSettings. Stateless:
 * the caller owns the [ServerForm]/[AuthForm] state and receives edits via callbacks.
 *
 * [showServer]/[showAuth] let onboarding render server-only (step 3) or auth-only (step 4);
 * NetworkSettings leaves both on to show the full combined form.
 *
 * [soju] collapses everything into the bouncer-login form: host/port/TLS/nick + a single
 * Username/Password pair (the soju SASL login, always PLAIN). No mechanism picker, no separate
 * USER-ident username / real name — those are derived internally by [buildNetworkEntity].
 */
@Composable
fun NetworkForm(
    server: ServerForm,
    auth: AuthForm,
    onServerChange: (ServerForm) -> Unit,
    onAuthChange: (AuthForm) -> Unit,
    modifier: Modifier = Modifier,
    showServer: Boolean = true,
    showAuth: Boolean = true,
    soju: Boolean = false,
    // Full USER-ident identity (nick + username + realname): the direct-network path shows all
    // three. The soju root shows only [showNick] (its nick), since the bouncer SASL user/password
    // live on the AUTH step and username/realname default to the nick.
    showIdentity: Boolean = true,
    showNick: Boolean = false,
    preset: NetworkPreset? = null,
) {
    Column(
        modifier = modifier.fillMaxWidth().padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // soju: single collapsed form (host/port/TLS/nick + username/password), no picker.
        if (soju) {
            SojuFields(
                server = server,
                auth = auth,
                onServerChange = onServerChange,
                onAuthChange = onAuthChange,
            )
            return@Column
        }
        if (showServer) {
            ServerFields(
                server = server,
                onServerChange = onServerChange,
                showIdentity = showIdentity,
                showNick = showNick,
                // Last server field is Done unless the auth section follows it.
                lastImeAction = if (showAuth) ImeAction.Next else ImeAction.Done,
            )
        }
        if (showAuth) {
            if (showServer) {
                Text(
                    stringResource(R.string.onboarding_auth_title),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.readableForeground(MaterialTheme.colorScheme.primary),
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
            preset?.let { NetworkGuidanceCard(it) }
            AuthSection(auth = auth, onAuthChange = onAuthChange)
        }
    }
}

/** Endpoint, nick, and credentials for a supported bouncer login. */
@Composable
fun BouncerLoginFields(
    kind: BouncerKind,
    server: ServerForm,
    sojuLogin: SojuLoginForm,
    zncLogin: ZncLoginForm,
    onServerChange: (ServerForm) -> Unit,
    onSojuLoginChange: (SojuLoginForm) -> Unit,
    onZncLoginChange: (ZncLoginForm) -> Unit,
    showEndpoint: Boolean = true,
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (showEndpoint) {
            HostField(server, onServerChange)
            PortField(server, onServerChange)
            TlsRow(server, onServerChange)
            NickField(server, onServerChange, imeAction = ImeAction.Next)
        }
        when (kind) {
            BouncerKind.SOJU -> {
                FormDisclosure(
                    title = stringResource(R.string.onboarding_login_help),
                    tag = "bouncer_login_help",
                ) {
                    Text(
                        stringResource(R.string.bouncer_soju_login_guidance),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                OutlinedTextField(
                    colors = readableOutlinedTextFieldColors(),
                    value = sojuLogin.username,
                    onValueChange = { onSojuLoginChange(sojuLogin.copy(username = it)) },
                    label = { Text(stringResource(R.string.bouncer_username)) },
                    singleLine = true,
                    keyboardOptions =
                        KeyboardOptions(
                            capitalization = KeyboardCapitalization.None,
                            autoCorrectEnabled = false,
                            imeAction = ImeAction.Next,
                        ),
                    modifier = Modifier.fillMaxWidth().testTag("bouncer_username_field"),
                )
                PasswordField(
                    value = sojuLogin.password,
                    onValueChange = { onSojuLoginChange(sojuLogin.copy(password = it)) },
                    label = stringResource(R.string.bouncer_password),
                    modifier = Modifier.testTag("bouncer_password_field"),
                )
            }

            BouncerKind.ZNC -> {
                FormDisclosure(
                    title = stringResource(R.string.onboarding_login_help),
                    tag = "bouncer_login_help",
                ) {
                    Text(
                        stringResource(R.string.bouncer_znc_login_guidance),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                OutlinedTextField(
                    colors = readableOutlinedTextFieldColors(),
                    value = zncLogin.username,
                    onValueChange = { onZncLoginChange(zncLogin.copy(username = it)) },
                    label = { Text(stringResource(R.string.bouncer_username)) },
                    supportingText =
                        if ('/' in zncLogin.username) {
                            { Text(stringResource(R.string.bouncer_znc_no_slash)) }
                        } else {
                            null
                        },
                    isError = '/' in zncLogin.username,
                    singleLine = true,
                    keyboardOptions =
                        KeyboardOptions(
                            capitalization = KeyboardCapitalization.None,
                            autoCorrectEnabled = false,
                            imeAction = ImeAction.Next,
                        ),
                    modifier = Modifier.fillMaxWidth().testTag("bouncer_username_field"),
                )
                OutlinedTextField(
                    colors = readableOutlinedTextFieldColors(),
                    value = zncLogin.network,
                    onValueChange = { onZncLoginChange(zncLogin.copy(network = it)) },
                    label = { Text(stringResource(R.string.bouncer_znc_network)) },
                    supportingText =
                        if ('/' in zncLogin.network) {
                            { Text(stringResource(R.string.bouncer_znc_no_slash)) }
                        } else {
                            null
                        },
                    isError = '/' in zncLogin.network,
                    singleLine = true,
                    keyboardOptions =
                        KeyboardOptions(
                            capitalization = KeyboardCapitalization.None,
                            autoCorrectEnabled = false,
                            imeAction = ImeAction.Next,
                        ),
                    modifier = Modifier.fillMaxWidth().testTag("bouncer_znc_network_field"),
                )
                PasswordField(
                    value = zncLogin.password,
                    onValueChange = { onZncLoginChange(zncLogin.copy(password = it)) },
                    label = stringResource(R.string.bouncer_password),
                    modifier = Modifier.testTag("bouncer_password_field"),
                )
            }
        }
    }
}

/** Endpoint-only editor used by the reorganized network settings connection card. */
@Composable
internal fun NetworkEndpointFields(
    server: ServerForm,
    onServerChange: (ServerForm) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        HostField(server, onServerChange)
        PortField(server, onServerChange)
        TlsRow(server, onServerChange)
    }
}

/** Identity and authentication editor, separated from endpoint/transport settings. */
@Composable
internal fun NetworkIdentityFields(
    server: ServerForm,
    auth: AuthForm,
    onServerChange: (ServerForm) -> Unit,
    onAuthChange: (AuthForm) -> Unit,
    soju: Boolean,
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        NickField(server, onServerChange, imeAction = ImeAction.Next)
        if (soju) {
            OutlinedTextField(
                colors = readableOutlinedTextFieldColors(),
                value = auth.saslUser,
                onValueChange = { onAuthChange(auth.copy(saslUser = it)) },
                label = { Text(stringResource(R.string.onboarding_field_username)) },
                singleLine = true,
                keyboardOptions =
                    KeyboardOptions(
                        capitalization = KeyboardCapitalization.None,
                        autoCorrectEnabled = false,
                        imeAction = ImeAction.Next,
                    ),
                modifier = Modifier.fillMaxWidth(),
            )
            PasswordField(
                value = auth.saslPassword,
                onValueChange = { onAuthChange(auth.copy(saslPassword = it)) },
                label = stringResource(R.string.onboarding_auth_sasl_password),
            )
        } else {
            OutlinedTextField(
                colors = readableOutlinedTextFieldColors(),
                value = server.username,
                onValueChange = { onServerChange(server.copy(username = it)) },
                label = { Text(stringResource(R.string.onboarding_field_username)) },
                placeholder = { Text(stringResource(R.string.onboarding_field_username_hint)) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false),
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                colors = readableOutlinedTextFieldColors(),
                value = server.realname,
                onValueChange = { onServerChange(server.copy(realname = it)) },
                label = { Text(stringResource(R.string.onboarding_field_realname)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Text(
                stringResource(R.string.onboarding_auth_title),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.readableForeground(MaterialTheme.colorScheme.primary),
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(top = 4.dp),
            )
            AuthSection(auth, onAuthChange)
        }
    }
}

/**
 * soju bouncer form: host/port/TLS/nick + one Username + one Password. The Username/Password map
 * to the SASL login ([AuthForm.saslUser]/[AuthForm.saslPassword]); mechanism is always PLAIN.
 */
@Composable
private fun SojuFields(
    server: ServerForm,
    auth: AuthForm,
    onServerChange: (ServerForm) -> Unit,
    onAuthChange: (AuthForm) -> Unit,
) {
    HostField(server, onServerChange)
    PortField(server, onServerChange)
    TlsRow(server, onServerChange)
    NickField(server, onServerChange, imeAction = ImeAction.Next)
    // Bouncer login username — case-sensitive, no auto-capitalise/correct.
    OutlinedTextField(
        colors = readableOutlinedTextFieldColors(),
        value = auth.saslUser,
        onValueChange = { onAuthChange(auth.copy(saslUser = it)) },
        label = { Text(stringResource(R.string.onboarding_field_username)) },
        singleLine = true,
        keyboardOptions =
            KeyboardOptions(
                capitalization = KeyboardCapitalization.None,
                autoCorrectEnabled = false,
                imeAction = ImeAction.Next,
            ),
        modifier = Modifier.fillMaxWidth(),
    )
    PasswordField(
        value = auth.saslPassword,
        onValueChange = { onAuthChange(auth.copy(saslPassword = it)) },
        label = stringResource(R.string.onboarding_auth_sasl_password),
        imeAction = ImeAction.Done,
    )
}

/**
 * Server fields. [showIdentity] gates the full nick/username/realname block (direct networks);
 * [showNick] surfaces just the nick (soju root), whose username/realname default to the nick and
 * whose SASL login lives on the AUTH step.
 */
@Composable
private fun ServerFields(
    server: ServerForm,
    onServerChange: (ServerForm) -> Unit,
    showIdentity: Boolean = true,
    showNick: Boolean = false,
    lastImeAction: ImeAction = ImeAction.Done,
) {
    val hasIdentity = showIdentity || showNick
    HostField(server, onServerChange)
    PortField(server, onServerChange)
    TlsRow(server, onServerChange)
    // Nick is shown for the full-identity direct path and for the nick-only soju root.
    if (hasIdentity) {
        NickField(
            server,
            onServerChange,
            imeAction = if (showIdentity) ImeAction.Next else lastImeAction,
        )
    }
    if (showIdentity) {
        FormDisclosure(
            title = stringResource(R.string.onboarding_identity_options),
            tag = "network_identity_options",
            initiallyExpanded = server.username.isNotEmpty() || server.realname.isNotEmpty(),
        ) {
            OutlinedTextField(
                colors = readableOutlinedTextFieldColors(),
                value = server.username,
                onValueChange = { onServerChange(server.copy(username = it)) },
                label = { Text(stringResource(R.string.onboarding_field_username)) },
                placeholder = { Text(stringResource(R.string.onboarding_field_username_hint)) },
                singleLine = true,
                keyboardOptions =
                    KeyboardOptions(
                        capitalization = KeyboardCapitalization.None,
                        autoCorrectEnabled = false,
                        imeAction = ImeAction.Next,
                    ),
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                colors = readableOutlinedTextFieldColors(),
                value = server.realname,
                onValueChange = { onServerChange(server.copy(realname = it)) },
                label = { Text(stringResource(R.string.onboarding_field_realname)) },
                placeholder = { Text(stringResource(R.string.onboarding_field_realname_hint)) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = lastImeAction),
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

// ---- Shared field composables ----------------------------------------------------------------

@Composable
private fun HostField(
    server: ServerForm,
    onServerChange: (ServerForm) -> Unit,
) {
    OutlinedTextField(
        colors = readableOutlinedTextFieldColors(),
        value = server.host,
        onValueChange = { onServerChange(server.copy(host = it)) },
        label = { Text(stringResource(R.string.onboarding_field_host)) },
        singleLine = true,
        keyboardOptions =
            KeyboardOptions(
                keyboardType = KeyboardType.Uri,
                autoCorrectEnabled = false,
                imeAction = ImeAction.Next,
            ),
        modifier = Modifier.fillMaxWidth().testTag("network_host_field"),
    )
}

@Composable
private fun PortField(
    server: ServerForm,
    onServerChange: (ServerForm) -> Unit,
) {
    OutlinedTextField(
        colors = readableOutlinedTextFieldColors(),
        value = server.port,
        onValueChange = { onServerChange(server.copy(port = it.filter(Char::isDigit))) },
        label = { Text(stringResource(R.string.onboarding_field_port)) },
        singleLine = true,
        keyboardOptions =
            KeyboardOptions(
                keyboardType = KeyboardType.Number,
                imeAction = ImeAction.Next,
            ),
        modifier = Modifier.fillMaxWidth().testTag("network_port_field"),
    )
}

@Composable
private fun TlsRow(
    server: ServerForm,
    onServerChange: (ServerForm) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(stringResource(R.string.onboarding_field_tls), modifier = Modifier.weight(1f))
        Spacer(Modifier.width(16.dp))
        // withTls re-defaults the port (6697<->6667) unless the user typed a custom one.
        Switch(checked = server.tls, onCheckedChange = { onServerChange(server.withTls(it)) })
    }
}

@Composable
private fun NickField(
    server: ServerForm,
    onServerChange: (ServerForm) -> Unit,
    imeAction: ImeAction,
) {
    // IRC nicks are case-sensitive: no auto-capitalise/correct.
    OutlinedTextField(
        colors = readableOutlinedTextFieldColors(),
        value = server.nick,
        onValueChange = { onServerChange(server.copy(nick = it)) },
        label = { Text(stringResource(R.string.onboarding_field_nick)) },
        singleLine = true,
        keyboardOptions =
            KeyboardOptions(
                capitalization = KeyboardCapitalization.None,
                autoCorrectEnabled = false,
                imeAction = imeAction,
            ),
        modifier = Modifier.fillMaxWidth().testTag("network_nick_field"),
    )
}

/** Password field with a trailing show/hide eye that toggles the visual transformation. */
@Composable
fun PasswordField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    imeAction: ImeAction = ImeAction.Done,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    supportingText: String? = null,
    isError: Boolean = false,
    enabled: Boolean = true,
) {
    var visible by remember { mutableStateOf(false) }
    OutlinedTextField(
        colors = readableOutlinedTextFieldColors(),
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        supportingText = supportingText?.let { text -> ({ Text(text) }) },
        isError = isError,
        enabled = enabled,
        singleLine = true,
        visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = imeAction),
        keyboardActions = keyboardActions,
        trailingIcon = {
            IconButton(onClick = { visible = !visible }, enabled = enabled) {
                Icon(
                    imageVector = if (visible) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                    contentDescription =
                        stringResource(
                            if (visible) R.string.password_hide else R.string.password_show,
                        ),
                )
            }
        },
        modifier = modifier.fillMaxWidth(),
    )
}

@Composable
private fun AuthSection(
    auth: AuthForm,
    onAuthChange: (AuthForm) -> Unit,
) {
    val activity = LocalActivity.current
    val scope = rememberCoroutineScope()
    val latestAuth by rememberUpdatedState(auth)
    val latestOnAuthChange by rememberUpdatedState(onAuthChange)
    val certificateOwner = remember(auth.mode) { Any() }
    val latestCertificateOwner by rememberUpdatedState(certificateOwner)
    var installingCertificate by remember { mutableStateOf<Any?>(null) }
    var choosingCertificate by remember { mutableStateOf(false) }
    var certificateError by remember(auth.mode) { mutableStateOf(false) }

    fun certificateUnavailable() {
        installingCertificate = null
        choosingCertificate = false
        certificateError = true
    }

    fun chooseCertificate() {
        if (installingCertificate != null || choosingCertificate || latestAuth.mode != AuthMode.EXTERNAL) return
        if (activity == null || activity.isFinishing || activity.isDestroyed) {
            certificateUnavailable()
            return
        }
        val owner = certificateOwner
        choosingCertificate = true
        certificateError = false
        try {
            KeyChain.choosePrivateKeyAlias(
                activity,
                { alias ->
                    // KeyChain may call back off-main; the entry's scope rejects callbacks after disposal.
                    scope.launch {
                        choosingCertificate = false
                        if (owner === latestCertificateOwner && latestAuth.mode == AuthMode.EXTERNAL && alias != null) {
                            latestOnAuthChange(latestAuth.copy(certAlias = alias))
                        }
                    }
                },
                null,
                null,
                null,
                -1,
                latestAuth.certAlias,
            )
        } catch (_: ActivityNotFoundException) {
            certificateUnavailable()
        } catch (_: SecurityException) {
            certificateUnavailable()
        }
    }

    val certificateInstaller =
        rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            val owner = installingCertificate
            installingCertificate = null
            if (owner != null && owner === latestCertificateOwner && result.resultCode == Activity.RESULT_OK) {
                chooseCertificate()
            }
        }
    val certificateBusy = installingCertificate != null || choosingCertificate
    // Keep the selected mechanism's required fields visible; only optional sign-in paths collapse.
    Column {
        Column(Modifier.selectableGroup()) {
            AuthOption(AuthMode.NONE, auth.mode, stringResource(R.string.onboarding_auth_none)) {
                onAuthChange(auth.copy(mode = AuthMode.NONE))
            }
            AuthOption(AuthMode.PLAIN, auth.mode, stringResource(R.string.onboarding_auth_plain)) {
                onAuthChange(auth.copy(mode = AuthMode.PLAIN))
            }
            AuthOption(AuthMode.EXTERNAL, auth.mode, stringResource(R.string.onboarding_auth_external)) {
                onAuthChange(auth.copy(mode = AuthMode.EXTERNAL))
            }
        }

        AnimatedContent(
            targetState = auth.mode,
            transitionSpec = {
                (fadeIn(MotdMotion.microFadeIn) togetherWith fadeOut(MotdMotion.microFadeOut))
                    .using(SizeTransform(clip = true, sizeAnimationSpec = { _, _ -> MotdMotion.contentSize }))
            },
            label = "auth_mode_fields",
        ) { mode ->
            when (mode) {
                AuthMode.PLAIN -> {
                    Column(
                        modifier = Modifier.padding(top = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        OutlinedTextField(
                            colors = readableOutlinedTextFieldColors(),
                            value = auth.saslUser,
                            onValueChange = { onAuthChange(auth.copy(saslUser = it)) },
                            label = { Text(stringResource(R.string.onboarding_auth_sasl_user)) },
                            singleLine = true,
                            keyboardOptions =
                                KeyboardOptions(
                                    capitalization = KeyboardCapitalization.None,
                                    autoCorrectEnabled = false,
                                    imeAction = ImeAction.Next,
                                ),
                            modifier = Modifier.fillMaxWidth(),
                        )
                        PasswordField(
                            value = auth.saslPassword,
                            onValueChange = { onAuthChange(auth.copy(saslPassword = it)) },
                            label = stringResource(R.string.onboarding_auth_sasl_password),
                            imeAction = ImeAction.Done,
                        )
                    }
                }

                AuthMode.EXTERNAL -> {
                    Column(
                        modifier = Modifier.padding(top = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        FormDisclosure(
                            title = stringResource(R.string.onboarding_certificate_help),
                            tag = "auth_certificate_help",
                        ) {
                            Text(
                                stringResource(R.string.onboarding_auth_cert_import_guidance),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Button(
                            onClick = {
                                if (installingCertificate != null || choosingCertificate || latestAuth.mode != AuthMode.EXTERNAL) return@Button
                                installingCertificate = certificateOwner
                                certificateError = false
                                try {
                                    // ponytail: Android owns the file picker, password prompt, and private-key import.
                                    certificateInstaller.launch(KeyChain.createInstallIntent())
                                } catch (_: ActivityNotFoundException) {
                                    certificateUnavailable()
                                } catch (_: SecurityException) {
                                    certificateUnavailable()
                                }
                            },
                            enabled = !certificateBusy,
                            modifier = Modifier.testTag("auth_import_certificate"),
                        ) { Text(stringResource(R.string.onboarding_auth_import_cert)) }
                        TextButton(
                            colors = readableTextButtonColors(),
                            onClick = ::chooseCertificate,
                            enabled = !certificateBusy,
                            modifier = Modifier.testTag("auth_use_installed_certificate"),
                        ) { Text(stringResource(R.string.onboarding_auth_use_installed_cert)) }
                        if (certificateError) {
                            PersistentStatusNotice(
                                text = stringResource(R.string.onboarding_auth_cert_unavailable),
                                error = true,
                                onDismiss = { certificateError = false },
                                modifier = Modifier.testTag("auth_certificate_error"),
                            )
                        }
                        auth.certAlias?.let {
                            Text(stringResource(R.string.onboarding_auth_cert_selected, it))
                        }
                    }
                }

                AuthMode.NONE -> {
                    FormDisclosure(
                        title = stringResource(R.string.onboarding_nickserv_options),
                        tag = "nickserv_options",
                        initiallyExpanded =
                            auth.nickServPassword.isNotEmpty() || !auth.nickServValid ||
                                auth.nickServIdentifySyntax != NickServIdentifySyntax.NICK_PASSWORD ||
                                auth.nickServRecoveryEnabled || auth.nickServRecoverySequence != "REGAIN",
                    ) {
                        Text(
                            stringResource(R.string.onboarding_auth_nickserv_desc),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        PasswordField(
                            value = auth.nickServPassword,
                            onValueChange = { onAuthChange(auth.copy(nickServPassword = it)) },
                            label = stringResource(R.string.onboarding_auth_nickserv_password),
                            supportingText =
                                if (auth.nickServValid) {
                                    null
                                } else {
                                    stringResource(R.string.onboarding_auth_nickserv_invalid)
                                },
                            isError = !auth.nickServValid,
                        )
                        if (auth.nickServPassword.isNotBlank()) {
                            Text(
                                stringResource(R.string.onboarding_auth_nickserv_syntax),
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.readableForeground(MaterialTheme.colorScheme.primary),
                            )
                            Column(Modifier.selectableGroup()) {
                                NickServSyntaxOption(
                                    NickServIdentifySyntax.NICK_PASSWORD,
                                    auth,
                                    stringResource(R.string.onboarding_auth_nickserv_nick_password),
                                    onAuthChange,
                                )
                                NickServSyntaxOption(
                                    NickServIdentifySyntax.PASSWORD_NICK,
                                    auth,
                                    stringResource(R.string.onboarding_auth_nickserv_password_nick),
                                    onAuthChange,
                                )
                                NickServSyntaxOption(
                                    NickServIdentifySyntax.PASSWORD_ONLY,
                                    auth,
                                    stringResource(R.string.onboarding_auth_nickserv_password_only),
                                    onAuthChange,
                                )
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    stringResource(R.string.onboarding_auth_nickserv_recovery),
                                    modifier = Modifier.weight(1f),
                                )
                                Spacer(Modifier.width(16.dp))
                                Switch(
                                    checked = auth.nickServRecoveryEnabled,
                                    onCheckedChange = {
                                        onAuthChange(auth.copy(nickServRecoveryEnabled = it))
                                    },
                                )
                            }
                            if (auth.nickServRecoveryEnabled) {
                                OutlinedTextField(
                                    colors = readableOutlinedTextFieldColors(),
                                    value = auth.nickServRecoverySequence,
                                    onValueChange = {
                                        onAuthChange(auth.copy(nickServRecoverySequence = it))
                                    },
                                    label = { Text(stringResource(R.string.onboarding_auth_nickserv_sequence)) },
                                    supportingText = {
                                        Text(stringResource(R.string.onboarding_auth_nickserv_sequence_desc))
                                    },
                                    isError = !auth.nickServValid,
                                    singleLine = true,
                                    keyboardOptions =
                                        KeyboardOptions(
                                            capitalization = KeyboardCapitalization.Characters,
                                            autoCorrectEnabled = false,
                                            imeAction = ImeAction.Done,
                                        ),
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
    FormDisclosure(
        title = stringResource(R.string.onboarding_auth_server_password),
        tag = "server_password_options",
        initiallyExpanded = auth.serverPassword.isNotEmpty() || !auth.serverPasswordValid,
    ) {
        PasswordField(
            value = auth.serverPassword,
            onValueChange = { onAuthChange(auth.copy(serverPassword = it)) },
            label = stringResource(R.string.onboarding_auth_server_password),
            modifier = Modifier.testTag("server_password_field"),
            supportingText = stringResource(R.string.onboarding_auth_server_password_desc),
            isError = !auth.serverPasswordValid,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun NetworkGuidanceCard(preset: NetworkPreset) {
    val uriHandler = LocalUriHandler.current
    Column(
        modifier = Modifier.fillMaxWidth().testTag("network_guidance_card"),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        FormDisclosure(
            title = stringResource(R.string.network_guidance_title, preset.displayName),
            tag = "network_guidance_help",
        ) {
            Text(
                stringResource(preset.guidanceTextRes()),
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.testTag("network_guidance_text"),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            TextButton(
                colors = readableTextButtonColors(),
                onClick = { uriHandler.openUri(preset.registrationUrl) },
                modifier = Modifier.heightIn(min = 48.dp).testTag("network_registration_guide_link"),
            ) {
                Text(
                    stringResource(
                        if (preset.guidance == NetworkGuidanceKind.NO_REGISTRATION) {
                            R.string.network_guidance_network_link
                        } else {
                            R.string.network_guidance_registration_link
                        },
                    ),
                )
            }
            preset.loginUrl?.let { url ->
                TextButton(
                    colors = readableTextButtonColors(),
                    onClick = { uriHandler.openUri(url) },
                    modifier = Modifier.heightIn(min = 48.dp).testTag("network_login_guide_link"),
                ) { Text(stringResource(R.string.network_guidance_login_link)) }
            }
        }
    }
}

@StringRes
private fun NetworkPreset.guidanceTextRes(): Int =
    when (id) {
        NetworkPresetId.LIBERA -> R.string.network_guidance_libera
        NetworkPresetId.OFTC -> R.string.network_guidance_oftc
        NetworkPresetId.EFNET -> R.string.network_guidance_efnet
        NetworkPresetId.IRCNET -> R.string.network_guidance_ircnet
        NetworkPresetId.DALNET -> R.string.network_guidance_dalnet
        NetworkPresetId.RIZON -> R.string.network_guidance_rizon
        NetworkPresetId.SNOONET -> R.string.network_guidance_snoonet
        NetworkPresetId.IRCHIGHWAY -> R.string.network_guidance_irchighway
        NetworkPresetId.QUAKENET -> R.string.network_guidance_quakenet
        NetworkPresetId.UNDERNET -> R.string.network_guidance_undernet
        NetworkPresetId.CUSTOM -> error("Custom networks do not have guidance")
    }

@Composable
private fun FormDisclosure(
    title: String,
    tag: String,
    initiallyExpanded: Boolean = false,
    content: @Composable () -> Unit,
) {
    var expanded by rememberSaveable { mutableStateOf(initiallyExpanded) }
    LaunchedEffect(initiallyExpanded) {
        if (initiallyExpanded) expanded = true
    }
    val description = stringResource(if (expanded) R.string.onboarding_disclosure_expanded else R.string.onboarding_disclosure_collapsed)
    val reveal = Modifier.disclosureClip(expanded)
    Column(Modifier.fillMaxWidth()) {
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .clickable(role = Role.Button) { expanded = !expanded }
                    .semantics { stateDescription = description }
                    .testTag(tag)
                    .padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(title, modifier = Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.readableForeground(MaterialTheme.colorScheme.primary))
            Icon(if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore, contentDescription = null)
        }
        if (expanded) {
            Column(modifier = reveal, verticalArrangement = Arrangement.spacedBy(12.dp)) { content() }
        }
    }
}

@Composable
private fun NickServSyntaxOption(
    syntax: NickServIdentifySyntax,
    auth: AuthForm,
    label: String,
    onAuthChange: (AuthForm) -> Unit,
) {
    RadioRow(label, syntax == auth.nickServIdentifySyntax, true, { onAuthChange(auth.copy(nickServIdentifySyntax = syntax)) })
}

@Composable
private fun AuthOption(
    mode: AuthMode,
    selected: AuthMode,
    label: String,
    onSelect: () -> Unit,
) {
    RadioRow(label, mode == selected, true, onSelect)
}

// ---- Mapping helpers between form types and NetworkEntity ------------------------------------

fun AuthMode.toSaslMechanism(): SaslMechanism =
    when (this) {
        AuthMode.NONE -> SaslMechanism.NONE
        AuthMode.PLAIN -> SaslMechanism.PLAIN
        AuthMode.EXTERNAL -> SaslMechanism.EXTERNAL
    }

fun saslToAuthMode(name: String): AuthMode =
    when (name) {
        SaslMechanism.PLAIN.name -> AuthMode.PLAIN
        SaslMechanism.EXTERNAL.name -> AuthMode.EXTERNAL
        else -> AuthMode.NONE
    }

/** Build a NetworkEntity from the shared forms. [role] distinguishes soju root vs. direct. */
fun buildNetworkEntity(
    server: ServerForm,
    auth: AuthForm,
    role: NetworkRole,
    id: Long = 0,
    name: String = server.host,
    parentId: Long? = null,
    bouncerNetId: String? = null,
    // Opt-in IRC-over-WebSocket endpoint; null keeps the TCP/TLS transport.
    wsUrl: String? = null,
    // Opt-in obfuscation/proxy. NONE persists null (direct); SOCKS5/TOR/REALITY
    // persist the mode + proxy host/port.
    obfsMode: ObfsMode = ObfsMode.NONE,
    proxyHost: String? = null,
    proxyPort: Int? = null,
    obfsLink: String? = null,
): NetworkEntity {
    val isSoju = role == NetworkRole.BOUNCER_ROOT || role == NetworkRole.BOUNCER_CHILD
    // Trim leading/trailing whitespace: paste artefacts break host resolution and NICK/USER.
    val host = server.host.trim()
    val nick = server.nick.trim()
    val saslUser = auth.saslUser.trim()
    // :irc sends NICK/USER on every socket (incl. the soju root). Prefer the collected nick; fall
    // back to the SASL login user, then a placeholder, only as a last resort so the registration
    // lines stay well-formed.
    val identitySeed = nick.ifBlank { saslUser.ifBlank { DEFAULT_IDENTITY } }
    // soju is always SASL PLAIN (the bouncer login); the direct path uses the picked mechanism.
    val mechanism = if (isSoju) SaslMechanism.PLAIN else auth.mode.toSaslMechanism()
    return NetworkEntity(
        id = id,
        name = name,
        role = role,
        parentId = parentId,
        bouncerNetId = bouncerNetId,
        host = host,
        port = server.port.toIntOrNull() ?: 6697,
        tls = server.tls,
        nick = identitySeed,
        // soju: USER ident = nick; there is no separate ident field. Direct: explicit ident or nick.
        username = if (isSoju) identitySeed else server.username.trim().ifBlank { identitySeed },
        // soju: assume the login username is the real name (fallback nick). Direct: explicit or nick.
        realname = if (isSoju) saslUser.ifBlank { identitySeed } else server.realname.trim().ifBlank { identitySeed },
        saslMechanism = mechanism.name,
        saslUser = auth.saslUser.trim().ifBlank { null },
        saslPassword = auth.saslPassword.ifBlank { null },
        serverPassword = auth.serverPassword.ifEmpty { null },
        nickServPassword =
            auth.nickServPassword.takeIf {
                !isSoju && auth.mode == AuthMode.NONE && it.isNotBlank()
            },
        nickServIdentifySyntax =
            auth.nickServIdentifySyntax.name.takeUnless {
                it == NickServIdentifySyntax.NICK_PASSWORD.name
            },
        nickServRecoveryEnabled =
            !isSoju && auth.mode == AuthMode.NONE &&
                auth.nickServPassword.isNotBlank() && auth.nickServRecoveryEnabled,
        nickServRecoverySequence =
            auth.nickServRecoveryCommands
                .joinToString(",")
                .takeUnless { it == "REGAIN" },
        clientCertAlias = if (isSoju) null else auth.certAlias,
        wsUrl = wsUrl?.trim()?.ifBlank { null },
        // NONE stores null so a direct row stays clean; other modes store the mode + trimmed proxy.
        obfsMode = if (obfsMode == ObfsMode.NONE) null else obfsMode,
        proxyHost = if (obfsMode == ObfsMode.SOCKS5) proxyHost?.trim()?.ifBlank { null } else null,
        proxyPort = if (obfsMode == ObfsMode.SOCKS5) proxyPort else null,
        obfsLink = if (obfsMode == ObfsMode.EMBEDDED_REALITY) obfsLink?.trim()?.ifBlank { null } else null,
    )
}

/** Placeholder identity for the soju root socket when no nick/SASL user is available. */
private const val DEFAULT_IDENTITY = "motd"

/** Inverse: seed the forms from an existing entity for editing. */
fun NetworkEntity.toServerForm(): ServerForm =
    ServerForm(
        host = host,
        port = port.toString(),
        tls = tls,
        nick = nick,
        username = username,
        realname = realname,
    )

fun NetworkEntity.toAuthForm(): AuthForm =
    AuthForm(
        mode = saslToAuthMode(saslMechanism),
        saslUser = saslUser.orEmpty(),
        saslPassword = saslPassword.orEmpty(),
        certAlias = clientCertAlias,
        serverPassword = serverPassword.orEmpty(),
        nickServPassword = nickServPassword.orEmpty(),
        nickServIdentifySyntax =
            nickServIdentifySyntax?.let {
                runCatching { NickServIdentifySyntax.valueOf(it) }.getOrNull()
            } ?: NickServIdentifySyntax.NICK_PASSWORD,
        nickServRecoveryEnabled = nickServRecoveryEnabled,
        nickServRecoverySequence = nickServRecoverySequence ?: "REGAIN",
    )
