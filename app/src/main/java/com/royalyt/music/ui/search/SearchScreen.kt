package com.royalyt.music.ui.search

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.speech.RecognizerIntent
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.NorthWest
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Verified
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import coil.size.Precision
import com.royalyt.music.R
import com.royalyt.music.data.local.SearchHistoryEntity
import com.royalyt.music.data.local.TrackEntity
import com.royalyt.music.data.repository.ChannelSearchResult
import com.royalyt.music.data.repository.SearchDurationFilter
import com.royalyt.music.data.repository.SearchFilterType
import com.royalyt.music.service.playback.PlaybackServiceState
import com.royalyt.music.ui.components.InlineRetryLoadMoreRow
import com.royalyt.music.ui.components.NoInternetRetryCard
import com.royalyt.music.ui.components.NoNetworkConnectedBanner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.royalyt.music.ui.components.SearchResultShimmerRow
import com.royalyt.music.ui.components.StartIoBannerAd
import com.royalyt.music.ui.components.StartIoNativeAdCard
import com.royalyt.music.ui.components.YouTubeFeedVideoCard
import com.royalyt.music.ui.state.MusicUiState
import com.royalyt.music.util.ads.AdManager
import com.royalyt.music.util.permissions.PermissionGateHelper
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter

/**
 * SN6–SN10: Modular Search screen.
 * - SN6: Clears search bar cleanly on exit or refresh; keeps one-tap X clear button.
 * - SN7: Uses TextFieldValue with selection always pinned to TextRange(text.length).
 * - SN8: Debounced 250ms live suggestions (handled in MusicViewModel.updateSearchQuery).
 * - SN9: History list and 3-dots filter sheet extracted into dedicated files in ui/search/.
 * - SN10: Triggers search & dismisses keyboard on onSearch, onGo, onDone, onSend, and Key.Enter.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SearchScreen(
    uiState: MusicUiState,
    playbackState: PlaybackServiceState,
    onBack: () -> Unit,
    onQueryChange: (String) -> Unit,
    onSearchSubmit: (String) -> Unit,
    onSelectFilter: (SearchFilterType) -> Unit,
    onSelectDurationFilter: (SearchDurationFilter) -> Unit,
    onLoadMoreResults: () -> Unit,
    onDeleteHistoryEntry: (SearchHistoryEntity) -> Unit,
    onPlayTrack: (TrackEntity) -> Unit,
    onDownloadTrack: (TrackEntity) -> Unit,
    onMoreClick: (TrackEntity) -> Unit,
    onOpenChannel: (ChannelSearchResult) -> Unit,
    onArtistClick: (TrackEntity) -> Unit,
    onOpenDownloads: () -> Unit = {},
    onShowHint: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val focusRequester = remember { FocusRequester() }
    val listState = rememberLazyListState()
    var pendingDeleteSearchEntry by remember { mutableStateOf<SearchHistoryEntity?>(null) }
    var showFilterSheet by remember { mutableStateOf(false) }
    val sdkReady by AdManager.sdkReady.collectAsStateWithLifecycle()
    val searchNativeAds by AdManager.searchNativeAds.collectAsStateWithLifecycle()
    LaunchedEffect(sdkReady, uiState.searchQuery, uiState.searchResults.size, uiState.networkStatus.isOnline) {
        if (sdkReady && uiState.networkStatus.isOnline && uiState.searchResults.isNotEmpty() && uiState.searchQuery.isNotBlank()) {
            AdManager.ensureSearchNativeAds(context, uiState.searchQuery)
        }
    }
    LaunchedEffect(listState, sdkReady, uiState.searchQuery, uiState.searchResults.size, uiState.networkStatus.isOnline, searchNativeAds.isEmpty()) {
        if (!sdkReady || !uiState.networkStatus.isOnline || searchNativeAds.isNotEmpty()) return@LaunchedEffect
        snapshotFlow { listState.firstVisibleItemIndex }
            .distinctUntilChanged()
            .filter { it >= 2 && uiState.searchResults.isNotEmpty() && uiState.searchQuery.isNotBlank() }
            .collect {
                AdManager.ensureSearchNativeAds(context, uiState.searchQuery)
            }
    }
    var micPermanentlyDenied by remember {
        mutableStateOf(PermissionGateHelper.isPermanentlyDenied(context, Manifest.permission.RECORD_AUDIO))
    }

    // SN7: Pin cursor to the end whenever text is updated externally or edited
    var queryField by remember {
        mutableStateOf(
            TextFieldValue(
                text = uiState.searchQuery,
                selection = TextRange(uiState.searchQuery.length)
            )
        )
    }

    LaunchedEffect(uiState.searchQuery) {
        if (uiState.searchQuery != queryField.text) {
            queryField = TextFieldValue(
                text = uiState.searchQuery,
                selection = TextRange(uiState.searchQuery.length)
            )
        }
    }

    val setQueryAtEnd: (String) -> Unit = { next ->
        queryField = TextFieldValue(text = next, selection = TextRange(next.length))
        onQueryChange(next)
    }

    val clearSearchBar: () -> Unit = {
        queryField = TextFieldValue(text = "", selection = TextRange.Zero)
        onQueryChange("")
    }

    val submitCurrentSearch: (String) -> Unit = { raw ->
        keyboardController?.hide()
        val trimmed = raw.trim()
        if (trimmed.isNotEmpty()) {
            queryField = TextFieldValue(text = trimmed, selection = TextRange(trimmed.length))
            onSearchSubmit(trimmed)
        }
    }

    // SN6: Clear search text cleanly when leaving Search screen
    val exitAndClear: () -> Unit = {
        keyboardController?.hide()
        clearSearchBar()
        onBack()
    }
    BackHandler(onBack = exitAndClear)
    DisposableEffect(Unit) {
        onDispose {
            onQueryChange("")
        }
    }

    // SN1 & SN4: Permanent infinite auto-scroll in Search results (triggers 5 items from bottom)
    LaunchedEffect(
        listState,
        uiState.searchResults.size,
        uiState.isLoadingMoreSearch,
        uiState.searchLoadMoreFailed,
        uiState.networkStatus.isOnline
    ) {
        snapshotFlow {
            val total = listState.layoutInfo.totalItemsCount
            val lastVisible = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            total > 0 && lastVisible >= total - 5
        }
            .distinctUntilChanged()
            .filter { it }
            .collect {
                if (uiState.searchResults.isNotEmpty() &&
                    uiState.searchQuery.isNotBlank() &&
                    uiState.networkStatus.isOnline &&
                    !uiState.isSearching &&
                    !uiState.isLoadingMoreSearch &&
                    !uiState.searchLoadMoreFailed
                ) {
                    onLoadMoreResults()
                }
            }
    }

    val hasActiveFilter = uiState.searchFilter != SearchFilterType.ALL ||
        uiState.searchDurationFilter != SearchDurationFilter.ANY

    val voiceResultLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val spoken = result.data
                ?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
                ?.firstOrNull()
                ?.trim()
            if (!spoken.isNullOrBlank()) {
                setQueryAtEnd(spoken)
                submitCurrentSearch(spoken)
            }
        }
    }

    fun launchSpeechRecognizer() {
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_PROMPT, "Speak a song, artist, or movie")
        }
        runCatching { voiceResultLauncher.launch(intent) }.onFailure {
            onShowHint("Voice recognition service unavailable on this device")
        }
    }

    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        micPermanentlyDenied = PermissionGateHelper.recordPermissionResult(
            context,
            Manifest.permission.RECORD_AUDIO,
            granted
        )
        if (granted) {
            launchSpeechRecognizer()
        } else {
            onShowHint("Microphone permission denied. Enable it to use voice search.")
        }
    }

    LaunchedEffect(Unit) {
        runCatching { focusRequester.requestFocus() }
    }

    Surface(
        modifier = modifier
            .fillMaxSize()
            .statusBarsPadding(),
        color = MaterialTheme.colorScheme.background
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Slim single-line pill top bar (Back | Input+X | Mic | 3-Dots ONLY)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = exitAndClear,
                    modifier = Modifier.testTag("search_back_button")
                ) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                }

                Surface(
                    modifier = Modifier
                        .weight(1f)
                        .height(42.dp),
                    shape = RoundedCornerShape(999.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(start = 16.dp, end = if (queryField.text.isNotEmpty()) 2.dp else 14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier.weight(1f),
                            contentAlignment = Alignment.CenterStart
                        ) {
                            if (queryField.text.isEmpty()) {
                                Text(
                                    text = "Search songs, videos, URLs...",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            BasicTextField(
                                value = queryField,
                                onValueChange = { incoming ->
                                    val cleanText = incoming.text.replace("\n", "")
                                    if (incoming.text.contains('\n')) {
                                        setQueryAtEnd(cleanText)
                                        submitCurrentSearch(cleanText)
                                    } else {
                                        // SN7: Keep cursor strictly at the end character
                                        queryField = TextFieldValue(
                                            text = cleanText,
                                            selection = TextRange(cleanText.length)
                                        )
                                        onQueryChange(cleanText)
                                    }
                                },
                                singleLine = true,
                                textStyle = MaterialTheme.typography.bodyMedium.copy(
                                    color = MaterialTheme.colorScheme.onSurface
                                ),
                                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                                // SN10: Every keyboard action triggers search & hides keyboard
                                keyboardActions = KeyboardActions(
                                    onSearch = { submitCurrentSearch(queryField.text) },
                                    onGo = { submitCurrentSearch(queryField.text) },
                                    onDone = { submitCurrentSearch(queryField.text) },
                                    onSend = { submitCurrentSearch(queryField.text) }
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .focusRequester(focusRequester)
                                    .onPreviewKeyEvent { keyEvent ->
                                        if ((keyEvent.key == Key.Enter || keyEvent.key == Key.NumPadEnter) &&
                                            keyEvent.type == KeyEventType.KeyDown
                                        ) {
                                            submitCurrentSearch(queryField.text)
                                            true
                                        } else {
                                            false
                                        }
                                    }
                                    .testTag("search_input_field")
                            )
                        }

                        if (queryField.text.isNotEmpty()) {
                            Box(
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .size(36.dp)
                                    .clip(CircleShape)
                                    .clickable { clearSearchBar() }
                                    .testTag("search_clear_input_button"),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = "Clear search text",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }

                IconButton(
                    onClick = {
                        if (PermissionGateHelper.hasRecordAudioPermission(context)) {
                            launchSpeechRecognizer()
                        } else {
                            micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                        }
                    },
                    modifier = Modifier.testTag("voice_search_mic_button")
                ) {
                    Icon(Icons.Rounded.Mic, contentDescription = "Voice search")
                }

                IconButton(
                    onClick = { showFilterSheet = true },
                    modifier = Modifier.testTag("search_filters_more_button")
                ) {
                    Box {
                        Icon(Icons.Rounded.MoreVert, contentDescription = "Search filters")
                        if (hasActiveFilter) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.primary)
                            )
                        }
                    }
                }
            }

            if (micPermanentlyDenied) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "Mic permission disabled for voice search",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    TextButton(
                        onClick = { PermissionGateHelper.openAppSettings(context) },
                        modifier = Modifier.height(48.dp)
                    ) {
                        Text("Open App Settings")
                    }
                }
            }

            // SN15: Lightweight quick-filter chips (All / Channels / Videos / Shorts / Live)
            val quickFilters = remember {
                listOf(
                    SearchFilterType.ALL,
                    SearchFilterType.CHANNELS,
                    SearchFilterType.VIDEOS,
                    SearchFilterType.SHORTS,
                    SearchFilterType.LIVE
                )
            }
            LazyRow(
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(quickFilters, key = { "sf_${it.name}" }) { filter ->
                    FilterChip(
                        selected = uiState.searchFilter == filter,
                        onClick = { onSelectFilter(filter) },
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("search_chip_${filter.name.lowercase()}"),
                        label = {
                            Text(
                                text = filter.label,
                                fontWeight = if (uiState.searchFilter == filter) FontWeight.Bold else FontWeight.Medium
                            )
                        }
                    )
                }
            }

            PullToRefreshBox(
                isRefreshing = uiState.isSearching && uiState.searchResults.isNotEmpty(),
                onRefresh = {
                    // SN6: Reset search bar cleanly on refresh
                    keyboardController?.hide()
                    clearSearchBar()
                },
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(
                        start = 12.dp,
                        end = 12.dp,
                        top = 6.dp,
                        bottom = if (playbackState.currentTrack != null) 144.dp else 16.dp
                    ),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (!uiState.networkStatus.isOnline) {
                        item(key = "search_offline_banner") {
                            NoNetworkConnectedBanner(
                                downloadedCount = uiState.downloadedTracks.size,
                                onRetry = { if (queryField.text.isNotBlank()) submitCurrentSearch(queryField.text) },
                                onOpenDownloads = onOpenDownloads
                            )
                        }
                    }

                    // SN9: Extracted modular search history list
                    val trimmedQuery = queryField.text.trim()
                    val matchingHistory = if (trimmedQuery.isBlank()) {
                        uiState.searchHistory
                    } else {
                        uiState.searchHistory.filter { it.query.contains(trimmedQuery, ignoreCase = true) }
                    }
                    if (uiState.searchResults.isEmpty() && !uiState.isSearching && matchingHistory.isNotEmpty()) {
                        searchHistorySection(
                            trimmedQuery = trimmedQuery,
                            matchingHistory = matchingHistory,
                            haptics = haptics,
                            onSelectHistory = { q ->
                                setQueryAtEnd(q)
                                submitCurrentSearch(q)
                            },
                            onInsertHistory = { q -> setQueryAtEnd(q) },
                            onRequestDelete = { pendingDeleteSearchEntry = it }
                        )
                    }

                    // Live Suggestions (250ms debounced)
                    if (uiState.searchSuggestions.isNotEmpty() && uiState.searchResults.isEmpty() && !uiState.isSearching) {
                        items(uiState.searchSuggestions, key = { "sug_$it" }) { suggestion ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable {
                                        setQueryAtEnd(suggestion)
                                        submitCurrentSearch(suggestion)
                                    }
                                    .padding(horizontal = 8.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Search,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(20.dp)
                                )
                                Spacer(modifier = Modifier.width(12.dp))
                                Text(
                                    text = suggestion,
                                    style = MaterialTheme.typography.bodyLarge,
                                    modifier = Modifier.weight(1f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                IconButton(onClick = { setQueryAtEnd(suggestion) }) {
                                    Icon(
                                        imageVector = Icons.Rounded.NorthWest,
                                        contentDescription = "Fill query",
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }

                    if (uiState.isSearching) {
                        items(5, key = { "shimmer_$it" }) {
                            SearchResultShimmerRow()
                        }
                    } else if (uiState.searchTimedOut && uiState.searchResults.isEmpty()) {
                        item(key = "search_timeout_retry") {
                            NoInternetRetryCard(
                                downloadedCount = uiState.downloadedTracks.size,
                                onRetry = { submitCurrentSearch(queryField.text) },
                                onOpenDownloads = onOpenDownloads
                            )
                        }
                    }

                    if (uiState.searchChannelResults.isNotEmpty()) {
                        item(key = "search_channels_row") {
                            LazyRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                contentPadding = PaddingValues(vertical = 2.dp)
                            ) {
                                items(uiState.searchChannelResults, key = { "ch_${it.channelId}" }) { channel ->
                                    val normQ = queryField.text.trim().lowercase().removePrefix("@")
                                    val isExactHandleMatch = normQ.isNotBlank() &&
                                        channel.handle.trim().lowercase().removePrefix("@") == normQ
                                    Surface(
                                        modifier = Modifier
                                            .clickable { onOpenChannel(channel) }
                                            .testTag("search_channel_card_${channel.channelId}"),
                                        shape = RoundedCornerShape(999.dp),
                                        color = if (isExactHandleMatch) {
                                            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.72f)
                                        } else {
                                            MaterialTheme.colorScheme.surfaceVariant
                                        },
                                        border = if (isExactHandleMatch) {
                                            BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.55f))
                                        } else null
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(start = 6.dp, end = 12.dp, top = 5.dp, bottom = 5.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            val avatarReq = remember(context, channel.avatarUrl) {
                                                ImageRequest.Builder(context)
                                                    .data(channel.avatarUrl.ifBlank { R.drawable.royal_yt_logo })
                                                    .size(96, 96)
                                                    .precision(Precision.INEXACT)
                                                    .crossfade(false)
                                                    .build()
                                            }
                                            AsyncImage(
                                                model = avatarReq,
                                                contentDescription = channel.channelName,
                                                modifier = Modifier
                                                    .size(30.dp)
                                                    .clip(CircleShape),
                                                contentScale = ContentScale.Crop
                                            )
                                            Column {
                                                Row(
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                                                ) {
                                                    Text(
                                                        text = channel.channelName,
                                                        style = MaterialTheme.typography.labelMedium,
                                                        fontWeight = FontWeight.SemiBold,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                    if (channel.isVerified) {
                                                        Icon(
                                                            imageVector = Icons.Rounded.Verified,
                                                            contentDescription = "Verified",
                                                            tint = MaterialTheme.colorScheme.primary,
                                                            modifier = Modifier.size(13.dp)
                                                        )
                                                    }
                                                }
                                                if (channel.subscriberCountText.isNotBlank()) {
                                                    Text(
                                                        text = channel.subscriberCountText,
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                        maxLines = 1
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    uiState.searchResults.forEachIndexed { index, track ->
                        val stableKey = "res_${track.youtubeVideoId.removePrefix("yt_live_").removePrefix("yt_").trim().ifBlank { track.id }}"
                        item(key = stableKey, contentType = "search_video_card") {
                            YouTubeFeedVideoCard(
                                track = track,
                                isCurrentlyPlaying = playbackState.currentTrack?.id == track.id,
                                downloadProgress = uiState.activeDownloads[track.id],
                                onPlayClick = { onPlayTrack(track) },
                                onDownloadClick = { onDownloadTrack(track) },
                                onMoreClick = { onMoreClick(track) },
                                onArtistClick = { onArtistClick(track) }
                            )
                        }

                        if ((index + 1) % 5 == 0 && uiState.networkStatus.isOnline && searchNativeAds.isNotEmpty()) {
                            val slotIndex = (index + 1) / 5 - 1
                            val nativeAd = searchNativeAds[slotIndex % searchNativeAds.size]
                            item(key = "search_native_ad_slot_$slotIndex", contentType = "native_ad") {
                                StartIoNativeAdCard(
                                    nativeAd = nativeAd,
                                    slotTag = "search_native_ad_$slotIndex"
                                )
                            }
                        }
                    }

                    if (uiState.isLoadingMoreSearch && uiState.searchResults.isNotEmpty()) {
                        items(count = 3, key = { "search_more_shimmer_$it" }, contentType = { "shimmer" }) {
                            SearchResultShimmerRow()
                        }
                    } else if (uiState.searchLoadMoreFailed && uiState.searchResults.isNotEmpty()) {
                        item(key = "search_load_more_retry") {
                            InlineRetryLoadMoreRow(
                                message = if (uiState.networkStatus.isOnline) "Slow network • Tap to load more results" else "Offline • Tap to retry",
                                buttonLabel = "Retry",
                                onRetry = onLoadMoreResults,
                                testTag = "search_load_more_retry_row"
                            )
                        }
                    }
                }
            }

            if (sdkReady && uiState.networkStatus.isOnline) {
                StartIoBannerAd(
                    placement = "search_bottom",
                    modifier = Modifier.navigationBarsPadding()
                )
            }
        }
    }

    if (showFilterSheet) {
        SearchFilterSheet(
            currentQuery = queryField.text,
            selectedFilter = uiState.searchFilter,
            selectedDurationFilter = uiState.searchDurationFilter,
            hasActiveFilter = hasActiveFilter,
            onSelectFilter = onSelectFilter,
            onSelectDurationFilter = onSelectDurationFilter,
            onSearchFullMovies = { movieQuery ->
                onSelectFilter(SearchFilterType.VIDEOS)
                onSelectDurationFilter(SearchDurationFilter.LONG)
                setQueryAtEnd(movieQuery)
                submitCurrentSearch(movieQuery)
            },
            onDismiss = { showFilterSheet = false }
        )
    }

    pendingDeleteSearchEntry?.let { entry ->
        DeleteSingleSearchEntryDialog(
            entry = entry,
            onDismiss = { pendingDeleteSearchEntry = null },
            onConfirmDelete = onDeleteHistoryEntry
        )
    }
}
