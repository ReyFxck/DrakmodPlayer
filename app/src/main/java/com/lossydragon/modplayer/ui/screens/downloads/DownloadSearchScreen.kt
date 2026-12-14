package com.lossydragon.modplayer.ui.screens.downloads

import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.foundation.text.*
import androidx.compose.material.icons.*
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.*
import androidx.compose.ui.*
import androidx.compose.ui.focus.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.vector.*
import androidx.compose.ui.platform.*
import androidx.compose.ui.res.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.input.*
import androidx.compose.ui.text.style.*
import androidx.compose.ui.tooling.preview.*
import androidx.compose.ui.unit.*
import com.lossydragon.modplayer.R
import com.lossydragon.modplayer.core.Constants
import com.lossydragon.modplayer.data.publicModArchiveLink
import com.lossydragon.modplayer.model.Module
import com.lossydragon.modplayer.ui.components.BackButton
import com.lossydragon.modplayer.ui.components.SurfaceMessageBox
import com.lossydragon.modplayer.ui.theme.AppTheme
import com.lossydragon.modplayer.util.annotatedLinkString
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val MIN_QUERY = 3

@Composable
fun DownloadSearchScreen(
    hasApiKey: Boolean,
    snackbarHostState: SnackbarHostState,
    onBack: () -> Unit,
    onSearch: (String, SearchType) -> Unit,
    onRandom: (SearchType) -> Unit,
    modifier: Modifier = Modifier,
    onHistory: () -> Unit,
    onPublicModule: (Module) -> Unit = {}
) {
    val resource = LocalResources.current
    val focusRequester = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    val scope = rememberCoroutineScope()
    val uriHandler = LocalUriHandler.current
    var showPublicLink by rememberSaveable { mutableStateOf(false) }

    var query by rememberSaveable { mutableStateOf("") }
    var selectedType by rememberSaveable { mutableStateOf<SearchType?>(null) }
    val type = selectedType ?: if (hasApiKey) SearchType.TITLE else SearchType.MODLAND
    val canSearch = hasApiKey || type == SearchType.MODLAND || type == SearchType.SCENE
    val minQuery = if (type == SearchType.ARTIST) 1 else MIN_QUERY
    var hasInteracted by rememberSaveable { mutableStateOf(false) }
    var hasAutoFocused by rememberSaveable { mutableStateOf(false) }

    if (showPublicLink) {
        PublicModuleLinkDialog(
            onDismiss = { showPublicLink = false },
            onOpen = { module ->
                showPublicLink = false
                onPublicModule(module)
            },
        )
    }

    val submit: () -> Unit = {
        val error = when {
            !canSearch -> R.string.snack_no_api
            query.trim().length < minQuery -> R.string.snack_query_too_short
            else -> null
        }
        if (error == null) {
            onSearch(query.trim(), type)
            focusManager.clearFocus()
        } else {
            scope.launch { snackbarHostState.showSnackbar(resource.getString(error)) }
        }
    }

    // Open the keyboard on the first visit only, not every time the user comes back.
    LaunchedEffect(Unit) {
        if (hasAutoFocused) return@LaunchedEffect
        hasAutoFocused = true
        delay(500L.milliseconds)
        if (canSearch) focusRequester.requestFocus()
    }

    Scaffold(
        modifier = modifier,
        topBar = {
            CenterAlignedTopAppBar(
                title = { Text(text = stringResource(R.string.title_download)) },
                navigationIcon = { BackButton(onBack = onBack) }
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = submit,
                text = { Text(text = stringResource(R.string.search)) },
                icon = {
                    Icon(
                        imageVector = Icons.Default.Search,
                        contentDescription = stringResource(R.string.desc_search_button)
                    )
                }
            )
        },
        bottomBar = {
            Surface(
                modifier = Modifier.imePadding(),
                color = MaterialTheme.colorScheme.surfaceContainer,
                content = {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 12.dp),
                        horizontalArrangement = Arrangement.Center,
                        content = {
                            Text(
                                text = annotatedLinkString(
                                    text = when (type) {
                                        SearchType.MODLAND ->
                                            stringResource(R.string.search_source_modland)

                                        SearchType.SCENE ->
                                            stringResource(R.string.search_source_scene)

                                        else -> stringResource(R.string.search_api_credits)
                                    },
                                    url = when (type) {
                                        SearchType.MODLAND -> "https://modland.com"
                                        SearchType.SCENE -> "https://files.scene.org"
                                        else -> Constants.TMA_BASE_URL
                                    },
                                ),
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    )
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .padding(padding)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Top,
            content = {
                Column(
                    modifier = Modifier
                        .widthIn(max = 600.dp)
                        .padding(top = 8.dp, bottom = 16.dp),
                    content = {
                        if (!hasApiKey) {
                            SurfaceMessageBox(
                                icon = Icons.Default.Key,
                                title = stringResource(R.string.search_no_api_title),
                                message = stringResource(R.string.search_no_api_message),
                            )
                            OutlinedButton(
                                modifier = Modifier.fillMaxWidth(),
                                onClick = {
                                    focusManager.clearFocus()
                                    uriHandler.openUri(Constants.TMA_BASE_URL)
                                },
                            ) {
                                Text(stringResource(R.string.search_open_public_archive))
                            }
                            OutlinedButton(
                                modifier = Modifier.fillMaxWidth(),
                                onClick = {
                                    focusManager.clearFocus()
                                    showPublicLink = true
                                },
                            ) {
                                Text(stringResource(R.string.search_paste_archive_link))
                            }
                        }

                        SearchField(
                            modifier = Modifier.focusRequester(focusRequester),
                            query = query,
                            enabled = canSearch,
                            isError = hasInteracted && query.trim().length < minQuery,
                            onQueryChange = {
                                query = it
                                hasInteracted = true
                            },
                            onSubmit = submit,
                        )

                        SectionLabel(text = stringResource(R.string.search_by))
                        OutlinedButton(
                            modifier = Modifier.fillMaxWidth(),
                            onClick = { selectedType = SearchType.TITLE },
                            colors = if (type == SearchType.TITLE || type == SearchType.ARTIST) {
                                ButtonDefaults.outlinedButtonColors(
                                    containerColor = MaterialTheme.colorScheme.secondaryContainer,
                                )
                            } else {
                                ButtonDefaults.outlinedButtonColors()
                            },
                        ) {
                            Text(stringResource(R.string.search_source_modarchive))
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(
                                ButtonGroupDefaults.ConnectedSpaceBetween
                            ),
                            content = {
                                SearchTypeButton(
                                    modifier = Modifier.weight(1f),
                                    label = stringResource(R.string.search_selection_title),
                                    checked = type == SearchType.TITLE,
                                    enabled = true,
                                    shapes = ButtonGroupDefaults.connectedLeadingButtonShapes(),
                                    onClick = { selectedType = SearchType.TITLE },
                                )
                                SearchTypeButton(
                                    modifier = Modifier.weight(1f),
                                    label = stringResource(R.string.search_selection_artist),
                                    checked = type == SearchType.ARTIST,
                                    enabled = true,
                                    shapes = ButtonGroupDefaults.connectedTrailingButtonShapes(),
                                    onClick = { selectedType = SearchType.ARTIST },
                                )
                            }
                        )

                        SectionLabel(text = stringResource(R.string.search_other_sources))
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(
                                ButtonGroupDefaults.ConnectedSpaceBetween
                            ),
                        ) {
                            SearchTypeButton(
                                modifier = Modifier.weight(1f),
                                label = stringResource(R.string.search_source_modland),
                                checked = type == SearchType.MODLAND,
                                enabled = true,
                                shapes = ButtonGroupDefaults.connectedLeadingButtonShapes(),
                                onClick = { selectedType = SearchType.MODLAND },
                            )
                            SearchTypeButton(
                                modifier = Modifier.weight(1f),
                                label = stringResource(R.string.search_source_scene),
                                checked = type == SearchType.SCENE,
                                enabled = true,
                                shapes = ButtonGroupDefaults.connectedTrailingButtonShapes(),
                                onClick = { selectedType = SearchType.SCENE },
                            )
                        }

                        SectionLabel(text = stringResource(R.string.search_discover))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            content = {
                                DiscoverButton(
                                    modifier = Modifier.weight(1f),
                                    icon = Icons.Default.Shuffle,
                                    label = stringResource(R.string.random),
                                    enabled = true,
                                    onClick = {
                                        if (canSearch) {
                                            onRandom(type)
                                        } else {
                                            scope.launch {
                                                snackbarHostState.showSnackbar(
                                                    resource.getString(R.string.snack_no_api)
                                                )
                                            }
                                        }
                                    },
                                )
                                DiscoverButton(
                                    modifier = Modifier.weight(1f),
                                    icon = Icons.Default.History,
                                    label = stringResource(R.string.history),
                                    enabled = true,
                                    onClick = onHistory,
                                )
                            }
                        )
                    }
                )
            }
        )
    }
}

@Composable
private fun PublicModuleLinkDialog(onDismiss: () -> Unit, onOpen: (Module) -> Unit) {
    var input by rememberSaveable { mutableStateOf("") }
    val module = remember(input) { publicModArchiveLink(input) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.search_paste_archive_link)) },
        text = {
            Column {
                Text(stringResource(R.string.search_public_link_help))
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it },
                    label = { Text(stringResource(R.string.search_public_link_label)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    singleLine = true,
                    isError = input.isNotBlank() && module == null,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { module?.let(onOpen) }, enabled = module != null) {
                Text(stringResource(R.string.search_public_link_open))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        },
    )
}

/** Pill-shaped filled search input, matching the M3 Expressive search bar look. */
@Composable
private fun SearchField(
    query: String,
    enabled: Boolean,
    isError: Boolean,
    onQueryChange: (String) -> Unit,
    onSubmit: () -> Unit,
    modifier: Modifier = Modifier
) {
    val container = MaterialTheme.colorScheme.surfaceContainerHigh
    TextField(
        modifier = modifier.fillMaxWidth(),
        shape = CircleShape,
        colors = TextFieldDefaults.colors(
            focusedContainerColor = container,
            unfocusedContainerColor = container,
            errorContainerColor = container,
            disabledContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            focusedIndicatorColor = Color.Transparent,
            unfocusedIndicatorColor = Color.Transparent,
            errorIndicatorColor = Color.Transparent,
            disabledIndicatorColor = Color.Transparent,
        ),
        enabled = enabled,
        value = query,
        onValueChange = onQueryChange,
        isError = isError,
        singleLine = true,
        placeholder = { Text(text = stringResource(R.string.search_placeholder)) },
        leadingIcon = {
            Icon(
                imageVector = Icons.Default.Search,
                contentDescription = null,
            )
        },
        trailingIcon = if (query.isNotEmpty()) {
            {
                IconButton(
                    onClick = { onQueryChange("") },
                    content = {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = stringResource(R.string.desc_search_clear),
                        )
                    }
                )
            }
        } else {
            null
        },
        supportingText = if (isError) {
            { Text(text = stringResource(R.string.snack_query_too_short)) }
        } else {
            null
        },
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { onSubmit() }),
    )
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        modifier = Modifier.padding(start = 16.dp, top = 24.dp, bottom = 8.dp),
        text = text,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
    )
}

@Composable
private fun SearchTypeButton(
    label: String,
    checked: Boolean,
    enabled: Boolean,
    shapes: ToggleButtonShapes,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    ToggleButton(
        modifier = modifier.semantics { role = Role.RadioButton },
        checked = checked,
        onCheckedChange = { onClick() },
        enabled = enabled,
        buttonSize = ToggleButtonSize.Medium,
        shapes = ToggleButtonShapes(shapes.shape, shapes.shape, shapes.shape),
        content = {
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    )
}

/** Medium tonal button. */
@Composable
private fun DiscoverButton(
    icon: ImageVector,
    label: String,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val height = ButtonDefaults.MediumContainerHeight
    FilledTonalButton(
        modifier = modifier.heightIn(min = height),
        onClick = onClick,
        shape = ButtonDefaults.shapesFor(height).shape,
        enabled = enabled,
        contentPadding = ButtonDefaults.contentPaddingFor(height, hasStartIcon = true),
        content = {
            Icon(
                modifier = Modifier.size(ButtonDefaults.iconSizeFor(height)),
                imageVector = icon,
                contentDescription = null,
            )
            Spacer(modifier = Modifier.width(ButtonDefaults.iconSpacingFor(height)))
            Text(
                text = label,
                style = ButtonDefaults.textStyleFor(height),
                maxLines = 1,
            )
        }
    )
}

@Preview
@Composable
private fun Preview_NoApiKey() {
    AppTheme {
        DownloadSearchScreen(
            hasApiKey = false,
            snackbarHostState = remember { SnackbarHostState() },
            onBack = {},
            onSearch = { _, _ -> },
            onRandom = {},
            onHistory = {},
        )
    }
}

@Preview
@Composable
private fun Preview() {
    AppTheme {
        DownloadSearchScreen(
            hasApiKey = true,
            snackbarHostState = remember { SnackbarHostState() },
            onBack = {},
            onSearch = { _, _ -> },
            onRandom = {},
            onHistory = {},
        )
    }
}
