package com.liquidcrystal.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import androidx.compose.ui.graphics.luminance
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.State
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.core.content.ContextCompat
import com.liquidcrystal.app.data.AppLanguage
import com.liquidcrystal.app.data.Prefs
import com.liquidcrystal.app.exclusion.GameVideoExclusion
import com.liquidcrystal.app.island.IslandService
import com.liquidcrystal.app.library.LibraryRepository
import com.liquidcrystal.app.library.AudioTrack
import com.liquidcrystal.app.library.ArtworkCache
import com.liquidcrystal.app.library.favoritesToggle
import com.liquidcrystal.app.media.MediaSessionListener
import com.liquidcrystal.app.media.MediaTransport
import com.liquidcrystal.app.media.SessionStore
import com.liquidcrystal.app.media.selectPlayer
import com.liquidcrystal.app.player.LocalPlaybackService
import com.liquidcrystal.app.rust.RustBridge
import com.liquidcrystal.app.ui.CrystalCyan
import com.liquidcrystal.app.ui.CrystalMagenta
import com.liquidcrystal.app.ui.CrystalPink
import com.liquidcrystal.app.ui.CrystalViolet
import com.liquidcrystal.app.ui.LiquidTheme
import com.liquidcrystal.app.ui.NextGlyph
import com.liquidcrystal.app.ui.SeekBar
import com.liquidcrystal.app.ui.rememberNowMs
import com.liquidcrystal.app.ui.PauseGlyph
import com.liquidcrystal.app.ui.PlayGlyph
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import android.graphics.Bitmap
import androidx.compose.animation.core.InfiniteTransition
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.foundation.Image
import androidx.compose.foundation.horizontalScroll
import androidx.compose.runtime.rememberCoroutineScope
import androidx.activity.result.PickVisualMediaRequest
import com.liquidcrystal.app.data.BackgroundMode
import com.liquidcrystal.app.data.ColorSource
import com.liquidcrystal.app.data.TypographySource
import com.liquidcrystal.app.ui.AppBackgroundImage
import com.liquidcrystal.app.ui.Appearance
import com.liquidcrystal.app.ui.decodeSampled
import com.liquidcrystal.app.ui.deleteImageCopy
import com.liquidcrystal.app.ui.extractSeeds
import com.liquidcrystal.app.ui.rememberAppearance
import com.liquidcrystal.app.ui.saveImageCopy
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun attachBaseContext(newBase: android.content.Context) {
        super.attachBaseContext(AppLanguage.wrap(newBase))
    }

    override fun onResume() {
        super.onResume()
        // Permissions may have changed in Android settings while we were away:
        // reconcile the island with the real OS state instead of trusting the
        // state from when the activity was created.
        val prefs = Prefs.get(this)
        val canOverlay = Settings.canDrawOverlays(this)
        if (prefs.islandEnabled && canOverlay && !IslandService.isRunning) IslandService.start(this)
        if ((!prefs.islandEnabled || !canOverlay) && IslandService.isRunning) IslandService.stop(this)
    }

    @OptIn(ExperimentalMaterial3Api::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val prefs = Prefs.get(this)
        if (prefs.islandEnabled && Settings.canDrawOverlays(this)) {
            IslandService.start(this)
        }
        if (prefs.detectGameVideo || prefs.hiddenPackages.isNotEmpty()) GameVideoExclusion.start(this)
        setContent {
            var settingsVersion by remember { mutableIntStateOf(0) }
            // Saveable: a locale change recreates the Activity and must land on
            // the same tab instead of falling back to Home.
            var tab by rememberSaveable { mutableStateOf(0) }
            val refresh: () -> Unit = { settingsVersion += 1; prefs.changeTick.value++ }
            val appearance = rememberAppearance(prefs)
            LiquidTheme(appearance) {
                // settingsVersion read here so setting changes recompose the tree.
                settingsVersion.hashCode()
                val view = LocalView.current
                SideEffect {
                    val darkBg = appearance.colorScheme.background.luminance() < 0.5f
                    val controller = WindowCompat.getInsetsController(window, view)
                    controller.isAppearanceLightStatusBars = !darkBg
                    controller.isAppearanceLightNavigationBars = !darkBg
                }
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.background),
                ) {
                    AppBackgroundImage(appearance)
                    Scaffold(
                        containerColor = if (appearance.imageAsBackground) Color.Transparent else MaterialTheme.colorScheme.background,
                        topBar = { TopAppBar(title = { Text(stringResource(R.string.app_name)) }) },
                        bottomBar = {
                            NavigationBar {
                                listOf(R.string.tab_island, R.string.tab_library, R.string.tab_settings).forEachIndexed { i, labelRes ->
                                    NavigationBarItem(
                                        selected = tab == i,
                                        onClick = { tab = i },
                                        icon = { Text(if (i == 0) "◈" else if (i == 1) "♪" else "⚙", fontSize = 18.sp) },
                                        label = { Text(stringResource(labelRes)) },
                                    )
                                }
                            }
                        },
                    ) { inner ->
                        when (tab) {
                            0 -> HomeScreen(prefs, inner, refresh)
                            1 -> LibraryScreen(prefs, inner, refresh)
                            else -> SettingsScreen(prefs, appearance, inner, refresh)
                        }
                    }
                }
            }
        }
    }
}

private fun hasMediaAudioPermission(context: android.content.Context): Boolean =
    Build.VERSION.SDK_INT < 33 ||
        ContextCompat.checkSelfPermission(context, Manifest.permission.READ_MEDIA_AUDIO) == PackageManager.PERMISSION_GRANTED

private fun hasNotificationsPermission(context: android.content.Context): Boolean =
    Build.VERSION.SDK_INT < 33 ||
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

private fun hasUsageAccessPermission(context: android.content.Context): Boolean {
    val appOps = context.getSystemService(android.content.Context.APP_OPS_SERVICE) as? android.app.AppOpsManager
        ?: return false
    val mode = runCatching {
        if (Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
            appOps.unsafeCheckOpNoThrow(
                android.app.AppOpsManager.OPSTR_GET_USAGE_STATS,
                android.os.Process.myUid(),
                context.packageName,
            )
        } else {
            @Suppress("DEPRECATION")
            appOps.checkOpNoThrow(
                android.app.AppOpsManager.OPSTR_GET_USAGE_STATS,
                android.os.Process.myUid(),
                context.packageName,
            )
        }
    }.getOrDefault(android.app.AppOpsManager.MODE_DEFAULT)
    // MODE_ALLOWED = granted. MODE_DEFAULT/IGNORED/ERRORED = not granted for this special access.
    return mode == android.app.AppOpsManager.MODE_ALLOWED
}


@Composable
private fun HomeScreen(prefs: Prefs, inner: PaddingValues, refresh: () -> Unit) {
    // Direct read: screens are strongly skipped, so a parent-only refresh
    // would leave switches showing stale values after a pref write.
    prefs.changeTick.value
    val context = LocalContext.current
    val ui by SessionStore.state.collectAsState()
    val current = ui.current
    var permissionTick by remember { mutableIntStateOf(0) }
    // Re-read the real OS permission state every time we come back to the
    // foreground (e.g. after toggling a permission in Android settings).
    LifecycleResumeEffect(Unit) {
        permissionTick++
        onPauseOrDispose { }
    }
    val listenerEnabled = remember(permissionTick) {
        NotificationManagerCompat.getEnabledListenerPackages(context).contains(context.packageName)
    }
    val overlayEnabled = remember(permissionTick) { Settings.canDrawOverlays(context) }
    val mediaAudio = remember(permissionTick) { hasMediaAudioPermission(context) }
    val notifPerm = remember(permissionTick) { hasNotificationsPermission(context) }

    val mediaAudioLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        permissionTick++
    }
    val notifLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        permissionTick++
    }

    Column(
        Modifier
            .fillMaxSize()
            .padding(inner)
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        LanguageCapsule()
        // Current session card
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
            shape = RoundedCornerShape(24.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(Modifier.padding(16.dp)) {
                AmbientActivityIndicator(playing = current?.isPlaying == true)
                if (current == null) {
                    Text(stringResource(R.string.home_no_session_title), fontWeight = FontWeight.Bold, fontSize = 18.sp)
                    Spacer(Modifier.height(6.dp))
                    if (prefs.pinnedPackage.isNotBlank()) {
                        val label = ui.players.firstOrNull { it.packageName == prefs.pinnedPackage }?.label
                            ?: prefs.pinnedPackage
                        Text(stringResource(R.string.player_selected_no_session, label), fontSize = 13.sp)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            stringResource(R.string.player_waiting_hint),
                            fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        Text(
                            stringResource(R.string.home_no_session_desc),
                            fontSize = 13.sp,
                        )
                    }
                } else {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        ArtworkThumb(current.artwork, 64.dp)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(current.title.ifBlank { stringResource(R.string.unknown_title) }, fontWeight = FontWeight.Bold, fontSize = 17.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            if (current.artist.isNotBlank()) Text(current.artist, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                listOf(current.album, current.appLabel.ifBlank { current.packageName }).filter { it.isNotBlank() }.joinToString(" · "),
                                fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    PlayerControls(current)
                }
                if (prefs.pinnedPackage.isNotBlank()) {
                    val label = ui.players.firstOrNull { it.packageName == prefs.pinnedPackage }?.label
                        ?: prefs.pinnedPackage
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            stringResource(R.string.player_pinned_line, label),
                            fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                        OutlinedButton(onClick = {
                            selectPlayer(context, prefs, null, false)
                            refresh()
                        }) { Text(stringResource(R.string.player_auto)) }
                    }
                }
            }
        }

        if (ui.players.isNotEmpty()) {
            Text(stringResource(R.string.players_title), fontWeight = FontWeight.SemiBold)
            ui.players.forEach { player ->
                Row(
                    Modifier.fillMaxWidth().clickable {
                        selectPlayer(context, prefs, player.packageName, player.hasSession)
                        refresh()
                    }.padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (player.icon != null) {
                        Image(
                            player.icon.asImageBitmap(), null, contentScale = ContentScale.Crop,
                            modifier = Modifier.size(32.dp).clip(RoundedCornerShape(9.dp)),
                        )
                    } else {
                        Box(
                            Modifier.size(32.dp).clip(RoundedCornerShape(9.dp)).background(MaterialTheme.colorScheme.surfaceVariant),
                            contentAlignment = Alignment.Center,
                        ) { Text("♪", fontSize = 14.sp) }
                    }
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(player.label, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            stringResource(if (player.hasSession) R.string.player_active else R.string.player_inactive),
                            fontSize = 11.sp,
                            color = if (player.hasSession) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (player.packageName == prefs.pinnedPackage) Text("✓", fontSize = 16.sp)
                }
            }
        }
        var manualPkg by rememberSaveable { mutableStateOf("") }
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = manualPkg,
                onValueChange = { manualPkg = it },
                label = { Text(stringResource(R.string.add_player_package)) },
                modifier = Modifier.weight(1f),
                singleLine = true,
            )
            Spacer(Modifier.width(8.dp))
            OutlinedButton(onClick = {
                val p = manualPkg.trim()
                if (p.isNotEmpty()) {
                    selectPlayer(context, prefs, p, ui.players.any { it.packageName == p && it.hasSession })
                    manualPkg = ""
                    refresh()
                }
            }) { Text(stringResource(R.string.add)) }
        }

        if (ui.alternatives.isNotEmpty()) {
            Text(stringResource(R.string.other_sessions), fontWeight = FontWeight.SemiBold)
            ui.alternatives.forEach { alt ->
                Card(shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
                    Row(
                        Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(alt.title.ifBlank { stringResource(R.string.unknown_title) }, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(alt.appLabel.ifBlank { alt.packageName }, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        OutlinedButton(onClick = {
                            prefs.pinnedPackage = alt.packageName
                            MediaSessionListener.instance?.refreshNow()
                            refresh()
                        }) { Text(stringResource(R.string.use)) }
                    }
                }
            }
        }

        Text(stringResource(R.string.permissions), fontWeight = FontWeight.Bold, fontSize = 17.sp)

        PermissionRow(
            title = stringResource(R.string.perm_listener_title),
            desc = stringResource(R.string.perm_listener_desc),
            granted = listenerEnabled,
            buttonText = stringResource(R.string.open_settings),
            onClick = {
                runCatching {
                    context.startActivity(
                        Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                    )
                }
            },
        )
        PermissionRow(
            title = stringResource(R.string.perm_overlay_title),
            desc = stringResource(R.string.perm_overlay_desc),
            granted = overlayEnabled,
            buttonText = stringResource(R.string.allow),
            onClick = {
                runCatching {
                    context.startActivity(
                        Intent(
                            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                            Uri.parse("package:" + context.packageName),
                        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                    )
                }
            },
        )
        PermissionRow(
            title = stringResource(R.string.perm_notif_title),
            desc = stringResource(R.string.perm_notif_desc),
            granted = notifPerm,
            buttonText = stringResource(R.string.request),
            onClick = { if (Build.VERSION.SDK_INT >= 33) notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) },
        )
        PermissionRow(
            title = stringResource(R.string.perm_media_title),
            desc = stringResource(R.string.perm_media_desc),
            granted = mediaAudio,
            buttonText = stringResource(R.string.request),
            onClick = { if (Build.VERSION.SDK_INT >= 33) mediaAudioLauncher.launch(Manifest.permission.READ_MEDIA_AUDIO) },
        )

        PermissionRow(
            title = stringResource(R.string.perm_usage_title),
            desc = stringResource(R.string.perm_usage_desc),
            granted = hasUsageAccessPermission(context),
            buttonText = stringResource(R.string.open_settings),
            onClick = {
                runCatching {
                    context.startActivity(
                        Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                    )
                }
            },
        )
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.floating_island), fontWeight = FontWeight.SemiBold)
                Text(stringResource(R.string.floating_island_desc), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Switch(
                checked = prefs.islandEnabled,
                onCheckedChange = { enabled ->
                    prefs.islandEnabled = enabled
                    if (enabled) IslandService.start(context) else IslandService.stop(context)
                    refresh()
                },
            )
        }
        Text(
            stringResource(R.string.privacy_note),
            fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        ComingSoonCard()
    }
}

@Composable
private fun PlayerControls(current: com.liquidcrystal.app.media.TrackSnapshot) {
    Spacer(Modifier.height(8.dp))
    SeekBar(current, nowMs = rememberNowMs(current.isPlaying))
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = { MediaTransport.previous(current) }, enabled = current.canSkipPrevious) {
            NextGlyph(28.dp, if (current.canSkipPrevious) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.35f), previous = true)
        }
        IconButton(onClick = { MediaTransport.togglePlayPause(current) }, enabled = current.canPlayPause) {
            if (current.isPlaying) PauseGlyph(30.dp, MaterialTheme.colorScheme.onSurface) else PlayGlyph(30.dp, MaterialTheme.colorScheme.onSurface)
        }
        IconButton(onClick = { MediaTransport.next(current) }, enabled = current.canSkipNext) {
            NextGlyph(28.dp, if (current.canSkipNext) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.35f))
        }
    }
}

@Composable
private fun ArtworkThumb(artwork: Bitmap?, size: androidx.compose.ui.unit.Dp) {
    val brush = Brush.linearGradient(listOf(CrystalCyan, CrystalViolet, CrystalPink))
    Box(
        Modifier.size(size).clip(CircleShape).background(brush),
        contentAlignment = Alignment.Center,
    ) {
        if (artwork != null) {
            Image(artwork.asImageBitmap(), contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.size(size))
        } else {
            Text("♪", color = Color.White, fontSize = (size.value * 0.45f).sp)
        }
    }
}

@Composable
private fun PermissionRow(title: String, desc: String, granted: Boolean, buttonText: String, onClick: () -> Unit) {
    Card(shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(title, fontWeight = FontWeight.SemiBold)
                Text(desc, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(stringResource(if (granted) R.string.granted else R.string.not_granted), fontSize = 12.sp, color = if (granted) CrystalCyan else MaterialTheme.colorScheme.error)
            }
            Spacer(Modifier.width(8.dp))
            if (!granted) OutlinedButton(onClick = onClick) { Text(buttonText) }
        }
    }
}

@Composable
private fun LibraryScreen(prefs: Prefs, inner: PaddingValues, refresh: () -> Unit) {
    prefs.changeTick.value
    val context = LocalContext.current
    var filter by rememberSaveable { mutableStateOf(0) } // 0 todas, 1 favoritos, 2 importados
    var tick by remember { mutableIntStateOf(0) }
    val importedUris = remember(tick, filter) { prefs.importedUris }

    val safLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) {
            uris.forEach { uri ->
                runCatching {
                    context.contentResolver.takePersistableUriPermission(
                        uri, Intent.FLAG_GRANT_READ_URI_PERMISSION,
                    )
                }
            }
            prefs.importedUris = (prefs.importedUris + uris.map { it.toString() }).distinct()
            tick++
            refresh()
        }
    }

    val tracks by produceState(initialValue = emptyList<AudioTrack>(), tick) {
        value = withContext(Dispatchers.IO) {
            val fromStore = if (hasMediaAudioPermission(context)) LibraryRepository.loadMediaStore(context) else emptyList()
            val imported = prefs.importedUris.mapNotNull { u ->
                fromStore.firstOrNull { it.uri == u } ?: LibraryRepository.trackForUri(context, u)
            }
            (fromStore + imported.filter { imp -> fromStore.none { it.uri == imp.uri } })
        }
    }

    val filtered = when (filter) {
        1 -> tracks.filter { it.uri in prefs.favoriteUris }
        2 -> tracks.filter { it.uri in importedUris }
        else -> tracks
    }
    val allUris = filtered.map { it.uri }

    Column(Modifier.fillMaxSize().padding(inner)) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            listOf(R.string.library_all, R.string.library_favorites, R.string.library_imported).forEachIndexed { i, labelRes ->
                val selected = filter == i
                Box(
                    Modifier
                        .clip(RoundedCornerShape(50))
                        .background(if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant)
                        .clickable { filter = i }
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                ) {
                    Text(stringResource(labelRes), fontSize = 13.sp, color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface)
                }
            }
            Spacer(Modifier.weight(1f))
            OutlinedButton(onClick = { safLauncher.launch(arrayOf("audio/*")) }) { Text(stringResource(R.string.add_files)) }
        }
        if (filtered.isEmpty()) {
            Text(
                stringResource(R.string.library_empty),
                Modifier.padding(16.dp), fontSize = 13.sp,
            )
        }
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = 24.dp),
        ) {
            items(filtered, key = { it.uri }) { track ->
                val index = filtered.indexOf(track)
                val fav = track.uri in prefs.favoriteUris
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clickable { LocalPlaybackService.play(context, allUris, index.coerceAtLeast(0)) }
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TrackArt(track.uri)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(track.title, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            listOf(track.artist, track.album, if (track.durationMs > 0) RustBridge.formatTime(track.durationMs) else "")
                                .filter { it.isNotBlank() }.joinToString(" · "),
                            fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                    }
                    IconButton(onClick = { prefs.favoritesToggle(track.uri); tick++; refresh() }) {
                        Text("★", color = if (fav) CrystalPink else MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 22.sp)
                    }
                }
            }
        }
    }
}

@Composable
private fun TrackArt(uri: String) {
    val context = LocalContext.current
    val art by produceState<Bitmap?>(initialValue = null, uri) {
        value = ArtworkCache.load(context, uri)
    }
    ArtworkThumb(art, 52.dp)
}

private data class AppEntry(val pkg: String, val label: String)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SettingsScreen(prefs: Prefs, appearance: Appearance, inner: PaddingValues, refresh: () -> Unit) {
    prefs.changeTick.value
    val context = LocalContext.current
    var hiddenTick by remember { mutableIntStateOf(0) }
    val apps by produceState(initialValue = emptyList<AppEntry>(), Unit) {
        value = withContext(Dispatchers.IO) {
            val pm = context.packageManager
            val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            pm.queryIntentActivities(intent, 0)
                .map { AppEntry(it.activityInfo.packageName, it.loadLabel(pm).toString()) }
                .distinctBy { it.pkg }
                .sortedBy { it.label.lowercase() }
        }
    }
    val version = remember {
        runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull() ?: "?"
    }
    val scope = rememberCoroutineScope()
    val secondsFormat = stringResource(R.string.seconds_format)
    val seconds: (Float) -> String = { v ->
        String.format(secondsFormat, if (v % 1f == 0f) v.toInt().toString() else "%.1f".format(v))
    }
    // The picked image is held as a saveable URI and re-decoded: a locale
    // change recreates the Activity and must not discard the unsaved preview.
    var pendingUri by rememberSaveable { mutableStateOf<String?>(null) }
    var applying by remember { mutableStateOf(false) }
    var applyFailed by remember { mutableStateOf(false) }
    val pending by produceState<PendingImage?>(initialValue = null, pendingUri) {
        val uriStr = pendingUri
        if (uriStr == null) {
            value = null
            return@produceState
        }
        value = withContext(Dispatchers.IO) {
            val uri = Uri.parse(uriStr)
            val bmp = decodeSampled({ context.contentResolver.openInputStream(uri) }, 512)
            val seeds = bmp?.let { extractSeeds(it) }
            if (bmp == null || seeds == null) null else PendingImage(uri, seeds, bmp)
        }
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            applyFailed = false
            pendingUri = uri.toString()
        }
    }

    Column(
        Modifier.fillMaxSize().padding(inner).verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(stringResource(R.string.language_title), fontWeight = FontWeight.Bold, fontSize = 17.sp)
        LanguageCapsule()
        Text(stringResource(R.string.settings_appearance), fontWeight = FontWeight.Bold, fontSize = 17.sp)
        Text(stringResource(R.string.background), fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
        ChoiceRow(
            options = listOf(
                stringResource(R.string.bg_dark),
                stringResource(R.string.bg_light),
                stringResource(R.string.bg_pure_black),
                stringResource(R.string.bg_system),
            ),
            selected = when (prefs.backgroundMode) {
                BackgroundMode.DARK -> 0
                BackgroundMode.LIGHT -> 1
                BackgroundMode.PURE_BLACK -> 2
                BackgroundMode.SYSTEM -> 3
            },
        ) { i ->
            prefs.backgroundMode = when (i) {
                0 -> BackgroundMode.DARK
                1 -> BackgroundMode.LIGHT
                2 -> BackgroundMode.PURE_BLACK
                else -> BackgroundMode.SYSTEM
            }
            refresh()
        }
        Text(
            stringResource(R.string.pure_black_hint),
            fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(stringResource(R.string.color_source), fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
        ChoiceRow(
            options = listOf(stringResource(R.string.choice_app), stringResource(R.string.choice_system), stringResource(R.string.color_wallpaper), stringResource(R.string.color_image)),
            selected = when (prefs.colorSource) {
                ColorSource.APP -> 0
                ColorSource.SYSTEM -> 1
                ColorSource.WALLPAPER -> 2
                ColorSource.IMAGE -> 3
            },
            enabled = { i ->
                when (i) {
                    1 -> appearance.systemColorsAvailable
                    3 -> prefs.customImage.isNotBlank()
                    else -> true
                }
            },
        ) { i ->
            prefs.colorSource = ColorSource.entries[i]
            refresh()
        }
        Text(
            when {
                !appearance.systemColorsAvailable -> stringResource(R.string.color_system_unavailable)
                prefs.colorSource == ColorSource.WALLPAPER ->
                    if (appearance.wallpaperSeeds != null) stringResource(R.string.color_wallpaper_ok)
                    else stringResource(R.string.color_wallpaper_unavailable)
                prefs.colorSource == ColorSource.IMAGE -> stringResource(R.string.color_image_ok)
                else -> stringResource(R.string.color_app_hint)
            },
            fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(stringResource(R.string.typography), fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
        ChoiceRow(
            options = listOf(stringResource(R.string.choice_app), stringResource(R.string.choice_system)),
            selected = if (prefs.typographySource == TypographySource.SYSTEM) 1 else 0,
        ) { i ->
            prefs.typographySource = if (i == 1) TypographySource.SYSTEM else TypographySource.APP
            refresh()
        }
        Text(
            stringResource(R.string.typography_hint),
            fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        SettingSwitch(stringResource(R.string.adapt_artwork), stringResource(R.string.adapt_artwork_desc), prefs.adaptToArtwork) {
            prefs.adaptToArtwork = it; refresh()
        }
        Text(stringResource(R.string.accent_color), fontWeight = FontWeight.SemiBold)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            listOf(CrystalCyan, CrystalBlueLocal(), CrystalViolet, CrystalMagenta, CrystalPink).forEach { c ->
                Box(
                    Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(c)
                        .border(if (Color(prefs.accentColor) == c) 3.dp else 0.dp, Color.White, CircleShape)
                        .clickable { prefs.accentColor = argb(c); refresh() },
                )
            }
        }
        PreviewSlider(
            label = stringResource(R.string.crystal_intensity, (prefs.crystalIntensity * 100).toInt()),
            value = prefs.crystalIntensity, min = 0f, max = 1f,
            onPreview = { prefs.preview("crystal", it) },
            onPersist = { prefs.persistLive("crystal"); IslandService.reposition(context) },
        )
        Text(
            stringResource(R.string.blur_unavailable_hint),
            fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        SettingRowSlider(stringResource(R.string.specular_highlights), prefs.reflectionIntensity, 0f, 1f, onValueChange = { prefs.preview("reflection", it) }, onValueChangeFinished = { prefs.persistLive("reflection") })
        SettingRowSlider(stringResource(R.string.edge_brightness), prefs.edgeBrightness, 0f, 1f, onValueChange = { prefs.preview("edge_brightness", it) }, onValueChangeFinished = { prefs.persistLive("edge_brightness") })
        PreviewSlider(
            label = stringResource(R.string.corner_radius, prefs.cornerRadiusDp.toInt()),
            value = prefs.cornerRadiusDp, min = 20f, max = 44f,
            onPreview = { prefs.preview("corner_radius_dp", it) },
            onPersist = { prefs.persistLive("corner_radius_dp") },
        )
        PreviewSlider(
            label = stringResource(R.string.island_size, (prefs.islandScale * 100).toInt()),
            value = prefs.islandScale, min = 0.8f, max = 1.3f,
            onPreview = { prefs.preview("island_scale", it) },
            onPersist = { prefs.persistLive("island_scale") },
        )
        PreviewSlider(
            label = stringResource(R.string.top_margin, (prefs.topMarginDp * 100).toInt()),
            value = prefs.topMarginDp, min = 0f, max = 3f,
            onPreview = { prefs.preview("top_margin_dp", it) },
            onPersist = { prefs.persistLive("top_margin_dp"); IslandService.reposition(context) },
        )
        Text(stringResource(R.string.animations), fontWeight = FontWeight.SemiBold)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(0f to stringResource(R.string.anim_none), 0.5f to stringResource(R.string.anim_reduced), 1f to stringResource(R.string.anim_full)).forEach { (v, label) ->
                val selected = prefs.animationScale == v
                Box(
                    Modifier.clip(RoundedCornerShape(50))
                        .background(if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant)
                        .clickable { prefs.animationScale = v; refresh() }
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                ) { Text(label, fontSize = 12.sp, color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface) }
            }
        }

        PreviewSlider(
            label = stringResource(R.string.morph_speed, (prefs.effectiveMotionSpeed * 100).toInt()),
            value = prefs.effectiveMotionSpeed, min = 0.5f, max = 1.5f,
            onPreview = { prefs.preview("motion_speed", it) },
            onPersist = { prefs.persistLive("motion_speed") },
        )
        SettingSwitch(
            stringResource(R.string.spring_engine),
            stringResource(R.string.spring_engine_desc),
            prefs.experimentalSpring,
        ) {
            prefs.experimentalSpring = it
            refresh()
        }
        if (prefs.experimentalSpring) {
            PreviewSlider(
                label = stringResource(R.string.spring_damping, (prefs.effectiveMotionDamping * 100).toInt()),
                value = prefs.effectiveMotionDamping, min = 0.80f, max = 1.0f,
                onPreview = { prefs.preview("motion_damping", it) },
                onPersist = { prefs.persistLive("motion_damping") },
            )
        }

        Spacer(Modifier.height(8.dp))
        Text(stringResource(R.string.behavior), fontWeight = FontWeight.Bold, fontSize = 17.sp)
        SettingSwitch(stringResource(R.string.floating_island), stringResource(R.string.floating_island_desc), prefs.islandEnabled) { enabled ->
            prefs.islandEnabled = enabled
            if (enabled) IslandService.start(context) else IslandService.stop(context)
            refresh()
        }
        Text(stringResource(R.string.island_style), fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
        ChoiceRow(
            options = listOf(stringResource(R.string.island_style_classic), stringResource(R.string.island_style_camera)),
            selected = if (prefs.cameraIslandMode) 1 else 0,
        ) { i ->
            prefs.cameraIslandMode = i == 1
            IslandService.reposition(context)
            refresh()
        }
        Text(
            stringResource(R.string.island_style_camera_hint),
            fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        SettingSwitch(stringResource(R.string.start_with_system), stringResource(R.string.start_with_system_desc), prefs.startAtBoot) {
            prefs.startAtBoot = it; refresh()
        }
        SettingSwitch(stringResource(R.string.haptics), stringResource(R.string.haptics_desc), prefs.vibrations) {
            prefs.vibrations = it; refresh()
        }

        SettingSwitch(stringResource(R.string.auto_expand), stringResource(R.string.auto_expand_desc), prefs.autoExpandOnPlayback) {
            prefs.autoExpandOnPlayback = it; refresh()
        }
        SettingSwitch(stringResource(R.string.detect_game_video), stringResource(R.string.detect_game_video_desc), prefs.detectGameVideo) {
            prefs.detectGameVideo = it
            val need = it || prefs.hiddenPackages.isNotEmpty()
            if (need) GameVideoExclusion.start(context) else GameVideoExclusion.stop()
            refresh()
        }
        Text(stringResource(R.string.grace_times), fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
        SettingRowSlider(stringResource(R.string.grace_hide_on_stop), prefs.closeTimeoutSec, 0.5f, 5f, format = seconds, onValueChange = { prefs.preview("close_timeout_sec", it) }, onValueChangeFinished = { prefs.persistLive("close_timeout_sec") })
        SettingRowSlider(stringResource(R.string.grace_pause), prefs.pausedGraceSec, 5f, 20f, format = seconds, onValueChange = { prefs.preview("paused_grace_sec", it) }, onValueChangeFinished = { prefs.persistLive("paused_grace_sec") })
        SettingRowSlider(stringResource(R.string.grace_buffer), prefs.bufferingGraceSec, 1f, 5f, format = seconds, onValueChange = { prefs.preview("buffering_grace_sec", it) }, onValueChangeFinished = { prefs.persistLive("buffering_grace_sec") })
        SettingRowSlider(stringResource(R.string.grace_auto_close), prefs.autoCollapseSec, 1f, 10f, format = seconds, onValueChange = { prefs.preview("auto_collapse_sec", it) }, onValueChangeFinished = { prefs.persistLive("auto_collapse_sec") })
        SettingRowSlider(stringResource(R.string.crystal_transparency), prefs.crystalTransparency, 0.2f, 1f, onValueChange = { prefs.preview("crystal_transparency", it) }, onValueChangeFinished = { prefs.persistLive("crystal_transparency") })

        Spacer(Modifier.height(8.dp))
        Text(stringResource(R.string.custom_appearance), fontWeight = FontWeight.Bold, fontSize = 17.sp)
        Text(
            stringResource(R.string.custom_appearance_desc),
            fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Button(onClick = {
                runCatching { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
            }) { Text(stringResource(R.string.choose_image)) }
            if (prefs.customImage.isNotBlank()) {
                OutlinedButton(onClick = {
                    deleteImageCopy(prefs.customImage)
                    prefs.customImage = ""
                    prefs.imagePalette = null
                    prefs.customImageAsBackground = false
                    if (prefs.colorSource == ColorSource.IMAGE) prefs.colorSource = ColorSource.APP
                    refresh()
                }) { Text(stringResource(R.string.remove_image)) }
            }
        }
        pending?.let { p ->
            Card(shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Image(
                            p.bitmap.asImageBitmap(), null, contentScale = ContentScale.Crop,
                            modifier = Modifier.size(56.dp).clip(RoundedCornerShape(12.dp)),
                        )
                        Spacer(Modifier.width(12.dp))
                        SwatchRow(p.seeds)
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = {
                                if (!applying) {
                                    applying = true
                                    applyFailed = false
                                    val uri = p.uri
                                    val seeds = p.seeds
                                    scope.launch {
                                        val path = withContext(Dispatchers.IO) { saveImageCopy(context, uri) }
                                        if (path != null) {
                                            prefs.imagePalette = seeds
                                            prefs.customImage = path
                                            // Same file path every time: bump so the
                                            // decoded background refreshes immediately.
                                            prefs.customImageStamp = System.currentTimeMillis()
                                            prefs.colorSource = ColorSource.IMAGE
                                            pendingUri = null
                                        } else {
                                            applyFailed = true
                                        }
                                        applying = false
                                        refresh()
                                    }
                                }
                            },
                            enabled = !applying,
                        ) { Text(if (applying) "…" else stringResource(R.string.apply)) }
                        OutlinedButton(onClick = { pendingUri = null }, enabled = !applying) {
                            Text(stringResource(R.string.cancel))
                        }
                    }
                    if (applyFailed) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            stringResource(R.string.image_apply_failed),
                            fontSize = 12.sp, color = MaterialTheme.colorScheme.error,
                        )
                    }
                }
            }
        }
        if (prefs.customImage.isNotBlank()) {
            prefs.imagePalette?.let { SwatchRow(it) }
            SettingSwitch(
                stringResource(R.string.use_as_background),
                stringResource(R.string.use_as_background_desc),
                prefs.customImageAsBackground,
            ) { prefs.customImageAsBackground = it; refresh() }
            if (prefs.customImageAsBackground) {
                SettingRowSlider(stringResource(R.string.image_opacity), prefs.customBgOpacity, 0.05f, 1f, onValueChange = { prefs.preview("custom_bg_opacity", it) }, onValueChangeFinished = { prefs.persistLive("custom_bg_opacity") })
                SettingRowSlider(stringResource(R.string.image_darken), prefs.customBgDarken, 0f, 0.85f, onValueChange = { prefs.preview("custom_bg_darken", it) }, onValueChangeFinished = { prefs.persistLive("custom_bg_darken") })
                SettingRowSlider(
                    stringResource(R.string.image_blur), prefs.customBgBlur, 0f, 24f,
                    format = { "${it.toInt()} dp" },
                    onValueChange = { prefs.preview("custom_bg_blur", it) },
                    onValueChangeFinished = { prefs.persistLive("custom_bg_blur") },
                )
                ChoiceRow(
                    options = listOf(stringResource(R.string.fit_crop), stringResource(R.string.fit_adjust)),
                    selected = if (prefs.customBgFit) 1 else 0,
                ) { i -> prefs.customBgFit = i == 1; refresh() }
            }
        }

        Spacer(Modifier.height(8.dp))
        Text(stringResource(R.string.apps_detected), fontWeight = FontWeight.Bold, fontSize = 17.sp)
        Text(
            stringResource(R.string.apps_detected_desc, prefs.pinnedPackage.ifBlank { stringResource(R.string.none_app) }),
            fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (prefs.pinnedPackage.isNotBlank()) {
            OutlinedButton(onClick = { prefs.pinnedPackage = ""; MediaSessionListener.instance?.refreshNow(); refresh() }) {
                Text(stringResource(R.string.unpin_app))
            }
        }
        // Non-lazy list inside scroll column: launchable apps are typically < 200.
        apps.forEach { app ->
            val hidden = app.pkg in prefs.hiddenPackages
            Row(
                Modifier.fillMaxWidth().clickable {
                    val next = prefs.hiddenPackages.toMutableSet()
                    if (!next.add(app.pkg)) next.remove(app.pkg)
                    prefs.hiddenPackages = next
                    hiddenTick++
                    MediaSessionListener.instance?.refreshNow()
                }.padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Checkbox(checked = hidden, onCheckedChange = {
                    val next = prefs.hiddenPackages.toMutableSet()
                    if (!next.add(app.pkg)) next.remove(app.pkg)
                    prefs.hiddenPackages = next
                    hiddenTick++
                    MediaSessionListener.instance?.refreshNow()
                })
                Column {
                    Text(app.label, fontSize = 14.sp)
                    Text(app.pkg, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        hiddenTick.hashCode()

        Spacer(Modifier.height(8.dp))
        Text(stringResource(R.string.data), fontWeight = FontWeight.Bold, fontSize = 17.sp)
        var cacheCleared by remember { mutableStateOf(false) }
        LaunchedEffect(cacheCleared) {
            if (cacheCleared) {
                delay(2000)
                cacheCleared = false
            }
        }
        OutlinedButton(
            onClick = { ArtworkCache.clear(); prefs.clearArtworkCacheMarker(); cacheCleared = true },
            enabled = !cacheCleared,
        ) {
            Text(stringResource(R.string.clear_artwork_cache) + if (cacheCleared) " ✓" else "")
        }
        Text(stringResource(R.string.version_line, version), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(
            stringResource(R.string.about_permissions),
            fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun CrystalBlueLocal() = androidx.compose.ui.graphics.Color(0xFF3B82F6)

private fun argb(c: Color): Int = (c.alpha * 255).toInt() shl 24 or
    ((c.red * 255).toInt() shl 16) or ((c.green * 255).toInt() shl 8) or (c.blue * 255).toInt()

@Composable
private fun SettingSwitch(title: String, desc: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.weight(1f)) {
            Text(title, fontWeight = FontWeight.SemiBold)
            Text(desc, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

/**
 * Slider bound to the effective preference value. During a drag it only writes
 * a transient preview ([com.liquidcrystal.app.data.Prefs.preview]), so the
 * label, the island and the theme update live without touching the disk; the
 * value is persisted once on release.
 */
@Composable
private fun SettingRowSlider(
    label: String,
    value: Float,
    min: Float,
    max: Float,
    format: (Float) -> String = { "${(it * 100).toInt()}%" },
    onValueChange: (Float) -> Unit,
    onValueChangeFinished: () -> Unit,
) {
    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        // A drag abandoned by navigation/rotation still persists its last value.
        DisposableEffect(Unit) { onDispose { onValueChangeFinished() } }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) {
                Text(label, fontSize = 13.sp)
            }
            Text(format(value), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Slider(
            value = value.coerceIn(min, max),
            onValueChange = { v -> onValueChange(v.coerceIn(min, max)) },
            onValueChangeFinished = onValueChangeFinished,
            valueRange = min..max,
        )
    }
}

/**
 * Plain slider with the same persist-on-dispose contract as [SettingRowSlider]:
 * a drag abandoned by navigation or Activity recreation still persists its
 * last previewed value instead of leaving the UI showing an unsaved state.
 */
@Composable
private fun PreviewSlider(
    label: String,
    value: Float,
    min: Float,
    max: Float,
    onPreview: (Float) -> Unit,
    onPersist: () -> Unit,
) {
    Text(label, fontWeight = FontWeight.SemiBold)
    DisposableEffect(Unit) { onDispose { onPersist() } }
    Slider(
        value = value,
        onValueChange = onPreview,
        onValueChangeFinished = onPersist,
        valueRange = min..max,
    )
}

/** Selected-but-not-yet-applied image: palette preview without persisting anything. */
private data class PendingImage(val uri: Uri, val seeds: IntArray, val bitmap: Bitmap)

@Composable
private fun SwatchRow(colors: IntArray) {
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        colors.forEach { c ->
            Box(Modifier.size(24.dp).clip(CircleShape).background(Color(c)))
        }
    }
}

/** Segmented chips; disabled options stay visible with a dimmed label. */
@Composable
private fun ChoiceRow(
    options: List<String>,
    selected: Int,
    enabled: (Int) -> Boolean = { true },
    onSelect: (Int) -> Unit,
) {
    Row(
        Modifier.horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        options.forEachIndexed { i, label ->
            val on = enabled(i)
            val sel = i == selected
            Box(
                Modifier
                    .clip(RoundedCornerShape(50))
                    .background(
                        if (sel) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
                    )
                    .clickable(enabled = on) { onSelect(i) }
                    .padding(horizontal = 12.dp, vertical = 8.dp),
            ) {
                Text(
                    label,
                    fontSize = 12.sp,
                    color = when {
                        sel -> MaterialTheme.colorScheme.onPrimary
                        on -> MaterialTheme.colorScheme.onSurface
                        else -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
                    },
                )
            }
        }
    }
}

@Composable
private fun LanguageCapsule() {
    val context = LocalContext.current
    val current = AppLanguage.current(context)
    // Requested-but-unconfirmed language: applying the locale recreates the
    // Activity, so show the choice immediately while that happens. If no
    // recreation arrives, the highlight reverts instead of lying.
    var requested by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(requested) {
        if (requested != null) {
            delay(1500)
            requested = null
        }
    }
    val shown = requested ?: current
    Row(
        Modifier
            .clip(RoundedCornerShape(50))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .padding(3.dp),
    ) {
        listOf(AppLanguage.SPANISH to R.string.language_spanish, AppLanguage.ENGLISH to R.string.language_english)
            .forEach { (tag, labelRes) ->
                val selected = shown == tag
                val bg by animateColorAsState(
                    if (selected) MaterialTheme.colorScheme.primary else Color.Transparent,
                    tween(220), label = "lang-bg",
                )
                val fg by animateColorAsState(
                    if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                    tween(220), label = "lang-fg",
                )
                Box(
                    Modifier
                        .clip(RoundedCornerShape(50))
                        .background(bg)
                        .clickable(enabled = requested == null && !selected) {
                            requested = tag
                            AppLanguage.set(context, tag)
                        }
                        .padding(horizontal = 14.dp, vertical = 6.dp),
                ) {
                    Text(
                        stringResource(labelRes), fontSize = 12.sp, color = fg,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                    )
                }
            }
    }
}

@Composable
private fun ComingSoonCard() {
    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("✦", color = MaterialTheme.colorScheme.primary, fontSize = 20.sp)
            Spacer(Modifier.width(10.dp))
            Column {
                Text(stringResource(R.string.coming_soon_title), fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                Spacer(Modifier.height(2.dp))
                Text(stringResource(R.string.coming_soon_desc), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun AmbientActivityIndicator(playing: Boolean) {    // 3 dots that pulse only while a track is playing; static otherwise.
    val transition = rememberInfiniteTransition(label = "ambient")
    val heights: List<State<Float>> = if (playing) {
        (0 until 3).map { i ->
            transition.animateFloat(
                initialValue = 0.3f,
                targetValue = 1f,
                animationSpec = infiniteRepeatable(
                    animation = tween(durationMillis = (500 + i * 150).toInt(), easing = LinearEasing),
                    repeatMode = RepeatMode.Reverse,
                ),
                label = "ambient$i",
            )
        }
    } else List(3) { mutableStateOf(0.3f) }
    Row(Modifier.height(6.dp)) {
        heights.forEach { f ->
            val h = f.value
            Box(
                Modifier
                    .width(3.dp)
                    .height((4 + 6 * h.coerceAtMost(1f)).dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primary),
            )
        }
    }
}
