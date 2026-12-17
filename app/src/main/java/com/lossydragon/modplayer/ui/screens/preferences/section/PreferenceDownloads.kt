package com.lossydragon.modplayer.ui.screens.preferences.section

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.*
import androidx.compose.material.icons.filled.Key
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.*
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.tooling.preview.*
import androidx.compose.ui.unit.*
import com.alorma.compose.settings.ui.expressive.SettingsMenuLink
import com.lossydragon.modplayer.BuildConfig
import com.lossydragon.modplayer.R
import com.lossydragon.modplayer.ui.components.collectPref
import com.lossydragon.modplayer.ui.components.rememberAppPreferences
import com.lossydragon.modplayer.ui.components.segmentedRowColors
import com.lossydragon.modplayer.ui.screens.preferences.components.PreferenceSection
import com.lossydragon.modplayer.ui.theme.AppTheme
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
fun PreferenceDownloads(colors: ListItemColors) {
    val prefs = rememberAppPreferences()
    val userKey by prefs.collectPref("") { getUserApiKeyFlow() }

    val demozooKey by prefs.collectPref("") { getUserDemozooKeyFlow() }
    var showDemozoo by remember { mutableStateOf(false) }
    if (showDemozoo) {
        DemozooKeyDialog(onDismiss = { showDemozoo = false })
    }

    var isShowingDialog by remember { mutableStateOf(false) }
    if (isShowingDialog) {
        ModArchiveKeyDialog(onDismiss = { isShowingDialog = false })
    }

    PreferenceSection(
        title = R.string.pref_title_downloads,
        content = {
            SettingsMenuLink(
                title = { Text(text = stringResource(R.string.pref_api_key)) },
                subtitle = {
                    Text(
                        text = stringResource(
                            when {
                                userKey.isNotBlank() -> R.string.pref_api_key_custom
                                BuildConfig.API_KEY.isNotBlank() -> R.string.pref_api_key_builtin
                                else -> R.string.not_set
                            }
                        )
                    )
                },
                shapes = ListItemDefaults.segmentedShapes(0, 2),
                colors = colors,
                onClick = { isShowingDialog = true },
            )
            SettingsMenuLink(
                title = { Text(stringResource(R.string.discovery_demozoo_key)) },
                subtitle = {
                    Text(
                        stringResource(
                            when {
                                demozooKey.isNotBlank() -> R.string.pref_api_key_custom

                                BuildConfig.DEMOZOO_API_KEY.isNotBlank() -> {
                                    R.string.pref_api_key_builtin
                                }

                                else -> R.string.not_set
                            },
                        ),
                    )
                },
                shapes = ListItemDefaults.segmentedShapes(1, 2),
                colors = colors,
                onClick = { showDemozoo = true },
            )
        }
    )
}

/** The user's ModArchive token stays on the device, outside the published APK. */
@Composable
internal fun ModArchiveKeyDialog(onDismiss: () -> Unit) {
    val prefs = rememberAppPreferences()
    val scope = rememberCoroutineScope()
    val currentKey by prefs.collectPref("") { getUserApiKeyFlow() }
    var enteredKey by remember { mutableStateOf<String?>(null) }
    val key = enteredKey ?: currentKey
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf(false) }
    val uriHandler = LocalUriHandler.current

    AlertDialog(
        onDismissRequest = { if (!saving) onDismiss() },
        icon = { Icon(imageVector = Icons.Default.Key, contentDescription = null) },
        title = { Text(text = stringResource(R.string.pref_api_key)) },
        text = {
            Column {
                Text(text = stringResource(R.string.pref_api_key_desc))
                TextButton(
                    onClick = {
                        uriHandler.openUri("https://modarchive.org/forums/index.php?topic=1950.0")
                    },
                ) { Text(stringResource(R.string.pref_request_api_key)) }
                Spacer(modifier = Modifier.height(12.dp))
                OutlinedTextField(
                    value = key,
                    onValueChange = {
                        enteredKey = it
                        error = false
                    },
                    enabled = !saving,
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    label = { Text(text = stringResource(R.string.pref_api_key_label)) },
                    keyboardOptions = KeyboardOptions(
                        capitalization = KeyboardCapitalization.None,
                        autoCorrectEnabled = false,
                        keyboardType = KeyboardType.Password,
                    ),
                    isError = error,
                    supportingText = if (error) {
                        { Text(stringResource(R.string.discovery_key_error)) }
                    } else {
                        null
                    },
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = !saving,
                onClick = {
                    saving = true
                    scope.launch {
                        try {
                            prefs.setUserApiKey(key)
                            enteredKey = ""
                            onDismiss()
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            error = true
                        } finally {
                            saving = false
                        }
                    }
                },
            ) { Text(stringResource(R.string.save)) }
        },
        dismissButton = {
            TextButton(enabled = !saving, onClick = onDismiss) {
                Text(text = stringResource(R.string.cancel))
            }
        },
    )
}

/** A device-local, masked key; the Android Keystore encrypts it before saving. */
@Composable
internal fun DemozooKeyDialog(onDismiss: () -> Unit) {
    val prefs = rememberAppPreferences()
    val scope = rememberCoroutineScope()
    val resource = androidx.compose.ui.platform.LocalResources.current
    val uriHandler = LocalUriHandler.current
    var key by remember { mutableStateOf("") }
    var error by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.discovery_demozoo_key)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.discovery_demozoo_key_help))
                TextButton(
                    onClick = { uriHandler.openUri("https://demozoo.org/account/api_keys/") },
                ) { Text(stringResource(R.string.pref_request_api_key)) }
                OutlinedTextField(
                    value = key,
                    onValueChange = { key = it },
                    label = { Text(stringResource(R.string.pref_api_key_label)) },
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(
                        capitalization = KeyboardCapitalization.None,
                        autoCorrectEnabled = false,
                        keyboardType = KeyboardType.Password,
                    ),
                    singleLine = true,
                    isError = error,
                    supportingText = if (error) {
                        { Text(resource.getString(R.string.discovery_key_error)) }
                    } else {
                        null
                    },
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = key.isNotBlank() && !saving,
                onClick = {
                    saving = true
                    scope.launch {
                        try {
                            prefs.setDemozooKey(key.trim())
                            key = ""
                            onDismiss()
                        } catch (e: kotlinx.coroutines.CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            error = true
                        } finally {
                            saving = false
                        }
                    }
                },
            ) { Text(stringResource(R.string.save)) }
        },
        dismissButton = {
            TextButton(
                enabled = !saving,
                onClick = {
                    scope.launch {
                        prefs.setDemozooKey("")
                        onDismiss()
                    }
                },
            ) { Text(stringResource(R.string.discovery_remove_key)) }
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        },
    )
}

@Preview
@Composable
private fun Preview() {
    AppTheme {
        Surface {
            val colors = segmentedRowColors()
            PreferenceDownloads(colors)
        }
    }
}

@Preview
@Composable
private fun Preview_Dialog() {
    AppTheme {
        Surface(modifier = Modifier.fillMaxSize()) {
            ModArchiveKeyDialog(onDismiss = {})
        }
    }
}
