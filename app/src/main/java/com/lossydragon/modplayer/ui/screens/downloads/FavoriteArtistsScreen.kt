package com.lossydragon.modplayer.ui.screens.downloads

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.lossydragon.modplayer.R
import com.lossydragon.modplayer.model.DiscoveryArtist
import com.lossydragon.modplayer.ui.components.BackButton

@Composable
internal fun FavoriteArtistsScreen(
    artists: List<DiscoveryArtist>,
    onOpen: (DiscoveryArtist) -> Unit,
    onRemove: (DiscoveryArtist) -> Unit,
    onBack: () -> Unit
) {
    Scaffold(
        topBar = {
            CenterAlignedTopAppBar(
                title = { Text(stringResource(R.string.discovery_favorite_artists)) },
                navigationIcon = { BackButton(onBack = onBack) },
            )
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(12.dp),
        ) {
            if (artists.isEmpty()) {
                item { Text(stringResource(R.string.discovery_no_artists)) }
            }
            items(artists, key = { it.key }) { artist ->
                ListItem(
                    headlineContent = {
                        TextButton(onClick = { onOpen(artist) }) { Text(artist.alias) }
                    },
                    supportingContent = { Text(artist.source) },
                    leadingContent = { Icon(Icons.Default.Person, contentDescription = null) },
                    trailingContent = {
                        IconButton(onClick = { onRemove(artist) }) {
                            Icon(Icons.Default.Delete, stringResource(R.string.delete))
                        }
                    },
                )
            }
        }
    }
}
