@file:OptIn(ExperimentalFoundationApi::class, ExperimentalTvMaterial3Api::class, ExperimentalTextApi::class)

package com.nuvio.tv.fenrir.home

import android.graphics.Bitmap
import android.text.format.DateFormat
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.SettingsInputHdmi
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Icon
import androidx.tv.material3.Text
import coil3.SingletonImageLoader
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import com.nuvio.tv.R
import com.nuvio.tv.fenrir.MugiDesign
import java.util.Date
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// The approved boards are 1280 x 720, so the launcher lays itself out in exactly those units on every TV.
private const val BOARD_WIDTH = 1280f

private fun weighted(font: Int, weight: FontWeight) =
    Font(font, weight, variationSettings = FontVariation.Settings(FontVariation.weight(weight.weight)))

private val Grotesk = FontFamily(
    weighted(R.font.space_grotesk_variable, FontWeight.SemiBold),
    weighted(R.font.space_grotesk_variable, FontWeight.Bold),
)
private val Inter = FontFamily(
    weighted(R.font.inter_variable, FontWeight.Normal),
    weighted(R.font.inter_variable, FontWeight.SemiBold),
    weighted(R.font.inter_variable, FontWeight.Bold),
)
private val Soft = Color(0xFFD5D0E2)
private val LightInk = Color(0xFFF7F4FF)

/** The blurred wallpaper behind the glass, and the screen it covers. Small and softened once, so it costs old TVs nothing. */
private class Frost(val picture: ImageBitmap?, val screen: IntSize)

private val LocalFrost = staticCompositionLocalOf { Frost(null, IntSize.Zero) }

@Composable
internal fun HomeUi(home: HomeActivity) {
    val context = LocalContext.current
    val watching by remember { HomeMugi.keepWatching(context) }.collectAsState(emptyList())
    val library by remember { HomeMugi.library(context) }.collectAsState(emptyList())
    val profile by remember { HomeMugi.profileName(context) }.collectAsState(null)
    val hero = watching.firstOrNull()
    val wallpaper = hero?.art ?: library.firstOrNull { it.backdrop != null }?.backdrop

    BoxWithConstraints(Modifier.fillMaxSize().background(MugiDesign.Background)) {
        val screen = IntSize(constraints.maxWidth, constraints.maxHeight)
        val blurred by produceState<ImageBitmap?>(null, wallpaper) { value = wallpaper?.let { softPicture(context, it) } }
        CompositionLocalProvider(
            LocalDensity provides Density(screen.width / BOARD_WIDTH, 1f),
            LocalFrost provides Frost(blurred, screen),
        ) {
            when (home.page) {
                HomePage.HOME -> HomePageUi(home, hero, watching.drop(1), library, wallpaper, profile)
                HomePage.APPS -> AppsPageUi(home, profile)
            }
            HomeDialogs(home)
        }
    }
    // As the TV's home screen there is nothing behind this one; opened as a normal app, Back leaves as usual.
    BackHandler(enabled = home.page != HomePage.HOME || home.isHome || home.helperOn) {
        if (home.page != HomePage.HOME) home.page = HomePage.HOME
    }
}

// ------------------------------------------------------------------ Home

/** Moves the page only when something is cut off. The TV default keeps re-centering, which pushed the top bar away. */
private val StayPut = object : BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
        val end = offset + size
        return when {
            offset >= 0f && end <= containerSize -> 0f
            offset < 0f -> offset
            else -> end - containerSize
        }
    }
}

@Composable
private fun HomePageUi(
    home: HomeActivity,
    hero: MugiItem?,
    watching: List<MugiItem>,
    library: List<MugiItem>,
    wallpaper: String?,
    profile: String?,
) {
    val scroll = rememberScrollState()
    val scope = rememberCoroutineScope()
    val firstApp = remember { FocusRequester() }
    val mine = remember(home.pinned, home.hidden, home.apps) {
        val known = home.apps.associateBy { it.pkg }
        home.pinned.filter { it !in home.hidden }.mapNotNull { known[it] }
    }
    val strip = rememberLazyListState()
    val loaded = home.apps.isNotEmpty()
    LaunchedEffect(loaded, home.homePresses) {
        if (!loaded) return@LaunchedEffect
        scroll.scrollTo(0)
        strip.scrollToItem(0)
        delay(50)
        runCatching { firstApp.requestFocus() }
    }
    // Everything on the first screen belongs together: coming back to any of it shows all of it.
    val toTop = Modifier.onFocusChanged { if (it.hasFocus) scope.launch { delay(60); scroll.animateScrollTo(0) } }

    Box(Modifier.fillMaxSize()) {
        Wallpaper(wallpaper)
        CompositionLocalProvider(LocalBringIntoViewSpec provides StayPut) {
            Column(Modifier.fillMaxSize().verticalScroll(scroll).padding(bottom = 24.dp)) {
                TopBar(home, profile, toTop)
                Column(toTop.padding(start = 56.dp, top = 34.dp).height(176.dp).width(640.dp)) {
                    Title(hero?.name ?: "Welcome to MugiVerse", 44)
                    Spacer(Modifier.height(8.dp))
                    Body(hero?.line ?: "Open it to sign in or start watching.", 17, Soft)
                    Spacer(Modifier.height(20.dp))
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        if (hero != null) {
                            Pill(if (hero.progress != null) "Resume" else "Play", Icons.Rounded.PlayArrow) { HomeMugi.open(home, hero) }
                        }
                        Pill("Open MugiVerse", if (hero == null) Icons.Rounded.PlayArrow else null) { HomeMugi.openApp(home) }
                        hero?.minutesLeft?.let { Body("$it min left", 16, Soft) }
                    }
                }
                Column(
                    toTop.padding(horizontal = 32.dp).fillMaxWidth().glass(30.dp).padding(top = 15.dp, bottom = 6.dp),
                ) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 24.dp).height(44.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Title("My apps", 22, Modifier.weight(1f), FontWeight.SemiBold)
                        home.ports.forEach { port -> Chip(port.name, Icons.Rounded.SettingsInputHdmi) { home.openPort(port) } }
                        Chip(sleepLabel(home.sleepAt), Icons.Rounded.Bedtime) { home.dialog = HomeDialog.Sleep }
                    }
                    LazyRow(
                        state = strip,
                        contentPadding = PaddingValues(horizontal = 24.dp, vertical = 14.dp),
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        itemsIndexed(mine, key = { _, app -> app.pkg }) { i, app ->
                            AppTile(
                                app, home.lastWatched[app.pkg], 181.dp, 125.dp,
                                if (i == 0) Modifier.focusRequester(firstApp) else Modifier,
                                onLong = { home.dialog = HomeDialog.App(app) },
                            ) { home.openApp(app) }
                        }
                        item(key = "all apps") {
                            AllAppsTile(home.apps, if (mine.isEmpty()) Modifier.focusRequester(firstApp) else Modifier) { home.page = HomePage.APPS }
                        }
                    }
                }
                if (hero == null && library.isEmpty()) GetStarted(home)
                MugiRow("Keep watching", watching, home)
                MugiRow("My library", library, home)
            }
        }
    }
}

/** Before there is anything to watch: the few things worth doing first. Gone as soon as MugiVerse has shows to offer. */
@Composable
private fun GetStarted(home: HomeActivity) {
    Title("Get started", 22, Modifier.padding(start = 56.dp, top = 24.dp, bottom = 14.dp), FontWeight.SemiBold)
    Row(Modifier.padding(horizontal = 56.dp), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
        StartCard("Sign in to MugiVerse", "Your shows then appear right here.") { HomeMugi.openApp(home) }
        if (!home.isHome && !home.helperOn) StartCard("Make this my home screen", "Start here every time.") { home.becomeHome() }
        if (!home.seesLastWatched) StartCard("Show what I last watched", "On the tiles of apps that share it.") { home.askForLastWatched() }
    }
}

@Composable
private fun StartCard(title: String, text: String, onClick: () -> Unit) {
    Focusable(onClick, Modifier.size(330.dp, 104.dp), 20.dp, label = title) { focused ->
        Column(
            Modifier.fillMaxSize().background(if (focused) LightInk else Color(0x24FFFFFF)).padding(horizontal = 22.dp),
            verticalArrangement = Arrangement.Center,
        ) {
            Body(title, 18, if (focused) MugiDesign.Ink else MugiDesign.Text, weight = FontWeight.SemiBold)
            Body(text, 14, if (focused) Color(0xFF4A3A66) else Soft)
        }
    }
}

@Composable
private fun MugiRow(title: String, items: List<MugiItem>, home: HomeActivity) {
    if (items.isEmpty()) return
    Title(title, 22, Modifier.padding(start = 56.dp, top = 24.dp), FontWeight.SemiBold)
    LazyRow(
        contentPadding = PaddingValues(horizontal = 56.dp, vertical = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        itemsIndexed(items, key = { _, item -> item.contentType + item.contentId }) { _, item ->
            Focusable({ HomeMugi.open(home, item) }, Modifier.size(236.dp, 132.dp), 18.dp, label = item.name) {
                Art(item.art)
                Column(Modifier.align(Alignment.BottomStart).padding(horizontal = 14.dp, vertical = 11.dp)) {
                    Title(item.name, 17, weight = FontWeight.SemiBold)
                    Body(item.shortLine, 14, Soft)
                }
                Progress(item.progress)
            }
        }
    }
}

// ------------------------------------------------------------------ All apps

@Composable
private fun AppsPageUi(home: HomeActivity, profile: String?) {
    val shown = remember(home.apps, home.hidden) { home.apps.filter { it.pkg !in home.hidden } }
    val watch = shown.filter { it.group == AppGroup.WATCH }
    val first = shown.firstOrNull { it.group == AppGroup.WATCH } ?: shown.firstOrNull()
    var looking by remember { mutableStateOf<HomeApp?>(null) }
    val preview = looking?.takeIf { l -> shown.any { it.pkg == l.pkg } } ?: first
    val start = remember { FocusRequester() }
    LaunchedEffect(shown.isNotEmpty()) {
        if (shown.isNotEmpty()) { delay(50); runCatching { start.requestFocus() } }
    }
    fun entry(app: HomeApp) = (if (app.pkg == first?.pkg) Modifier.focusRequester(start) else Modifier)
        .onFocusChanged { if (it.hasFocus) looking = app }

    Box(Modifier.fillMaxSize().frostPage()) {
        Column(Modifier.fillMaxSize()) {
            TopBar(home, profile)
            Title("All apps", 30, Modifier.padding(start = 56.dp, top = 14.dp, bottom = 4.dp))
            Row(Modifier.fillMaxSize().padding(start = 56.dp, end = 36.dp)) {
                if (preview != null) Preview(preview, home.lastWatched[preview.pkg])
                Column(
                    Modifier.padding(start = 4.dp).fillMaxSize().verticalScroll(rememberScrollState())
                        .padding(start = 18.dp, end = 20.dp, top = 14.dp, bottom = 40.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    watch.chunked(3).forEach { line ->
                        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                            line.forEach { app ->
                                AppTile(app, home.lastWatched[app.pkg], 234.dp, 150.dp, entry(app), { home.dialog = HomeDialog.App(app) }) { home.openApp(app) }
                            }
                        }
                    }
                    listOf("Music" to AppGroup.MUSIC, "Games" to AppGroup.GAMES, "Tools" to AppGroup.TOOLS).forEach { (name, group) ->
                        val members = shown.filter { it.group == group }
                        if (members.isNotEmpty()) Column(
                            Modifier.fillMaxWidth().glass(24.dp).padding(horizontal = 20.dp, vertical = 14.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Title(name, 18, weight = FontWeight.SemiBold)
                            members.chunked(7).forEach { line ->
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    line.forEach { app -> SmallApp(app, entry(app), { home.dialog = HomeDialog.App(app) }) { home.openApp(app) } }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Preview(app: HomeApp, last: LastWatched?) {
    Box(
        Modifier.padding(top = 14.dp).size(340.dp, 460.dp).clip(RoundedCornerShape(28.dp)).background(tintBrush(app.tint))
            .border(1.dp, MugiDesign.Rim, RoundedCornerShape(28.dp)),
    ) {
        if (last?.art != null) Art(last.art, strong = true)
        else Image(app.icon, null, Modifier.align(Alignment.Center).offset(y = (-20).dp).size(132.dp).clip(RoundedCornerShape(30.dp)))
        if (last?.art != null) Row(Modifier.padding(24.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Image(app.icon, null, Modifier.size(52.dp).clip(RoundedCornerShape(14.dp)))
            Title(app.name, 26)
        }
        Column(Modifier.align(Alignment.BottomStart).padding(24.dp)) {
            if (last != null) {
                Body("Last watched", 15, MugiDesign.Accent, weight = FontWeight.SemiBold)
                Title(last.title, 25, lines = 2)
                last.detail?.let { Body(it, 15, Soft) }
            } else {
                Title(app.name, 28, lines = 2)
            }
            Spacer(Modifier.height(12.dp))
            Body("OK opens it. Hold OK for more.", 14, Soft)
        }
        Progress(last?.progress)
    }
}

@Composable
private fun SmallApp(app: HomeApp, modifier: Modifier, onLong: () -> Unit, onClick: () -> Unit) {
    Column(Modifier.width(91.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Focusable(onClick, modifier.size(62.dp), 17.dp, onLong, 1.1f, app.name) {
            Image(app.icon, null, Modifier.fillMaxSize())
        }
        Spacer(Modifier.height(9.dp))
        Body(app.name, 13, Soft, align = TextAlign.Center)
    }
}

// ------------------------------------------------------------------ Pieces

@Composable
private fun TopBar(home: HomeActivity, profile: String?, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val now by produceState(System.currentTimeMillis()) {
        while (true) { value = System.currentTimeMillis(); delay(60_000L - value % 60_000L + 50L) }
    }
    val clock = DateFormat.format(if (DateFormat.is24HourFormat(context)) "H:mm" else "h:mm", Date(now)).toString()
    Row(
        modifier.fillMaxWidth().padding(start = 56.dp, end = 56.dp, top = 30.dp).height(48.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Image(painterResource(R.drawable.mugi_home_wordmark), "MugiVerse", Modifier.height(46.dp).width(152.dp), contentScale = ContentScale.Fit, alignment = Alignment.CenterStart)
        Spacer(Modifier.weight(1f))
        RoundButton(Icons.Rounded.Search, "Search") { home.search() }
        RoundButton(Icons.Rounded.Wifi, "Wi-Fi") { home.network() }
        RoundButton(Icons.Rounded.Settings, "Settings") { home.dialog = HomeDialog.Options }
        Focusable({ HomeMugi.openApp(home) }, Modifier.size(46.dp), 23.dp, scaleTo = 1.1f, label = "Open MugiVerse") {
            Box(Modifier.fillMaxSize().background(Brush.linearGradient(MugiDesign.AccentGradient)), contentAlignment = Alignment.Center) {
                Body(profile?.trim()?.take(1)?.uppercase()?.ifBlank { null } ?: "M", 18, MugiDesign.Ink, weight = FontWeight.Bold)
            }
        }
        Title(clock, 31, Modifier.padding(start = 14.dp))
    }
}

@Composable
private fun AppTile(
    app: HomeApp,
    last: LastWatched?,
    width: Dp,
    height: Dp,
    modifier: Modifier,
    onLong: () -> Unit,
    onClick: () -> Unit,
) {
    Focusable(onClick, modifier.size(width, height), 20.dp, onLong, label = app.name) {
        Box(Modifier.fillMaxSize().background(tintBrush(app.tint)))
        if (last?.art != null) Art(last.art)
        // No picture from the app: its own icon, large and faint, fills the tile in its own colour.
        else Image(app.icon, null, Modifier.align(Alignment.TopEnd).offset(x = 22.dp, y = (-16).dp).size(height * 0.95f).graphicsLayer { alpha = 0.26f }.clip(RoundedCornerShape(26.dp)))
        Row(
            Modifier.align(Alignment.BottomStart).padding(horizontal = 13.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(11.dp),
        ) {
            Image(app.icon, null, Modifier.size(38.dp).clip(RoundedCornerShape(11.dp)))
            Column {
                Title(app.name, 17, weight = FontWeight.SemiBold)
                last?.title?.let { Body(it, 13, Soft) }
            }
        }
        Progress(last?.progress)
    }
}

@Composable
private fun AllAppsTile(apps: List<HomeApp>, modifier: Modifier, onClick: () -> Unit) {
    Focusable(onClick, modifier.size(181.dp, 125.dp), 20.dp, label = "All apps") {
        Box(Modifier.fillMaxSize().background(Color(0x33FFFFFF)))
        Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            apps.takeLast(6).chunked(3).forEach { line ->
                Row(Modifier.padding(bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                    line.forEach { Image(it.icon, null, Modifier.size(27.dp).clip(RoundedCornerShape(8.dp))) }
                }
            }
            Title("All apps", 17, weight = FontWeight.SemiBold)
        }
    }
}

/** White when the remote is on it, clear glass otherwise. */
@Composable
private fun Pill(text: String, icon: ImageVector?, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Focusable(onClick, modifier.height(48.dp), 24.dp, label = text) { focused ->
        val ink = if (focused) MugiDesign.Ink else MugiDesign.Text
        Row(
            Modifier.fillMaxHeight().background(if (focused) LightInk else Color(0x40FFFFFF)).padding(horizontal = 26.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(9.dp),
        ) {
            if (icon != null) Icon(icon, null, Modifier.size(22.dp), tint = ink)
            Body(text, 17, ink, weight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun Chip(text: String, icon: ImageVector, onClick: () -> Unit) {
    Focusable(onClick, Modifier.height(42.dp), 21.dp, label = text) { focused ->
        Row(
            Modifier.fillMaxHeight().background(if (focused) LightInk else Color(0x29FFFFFF)).padding(horizontal = 18.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(icon, null, Modifier.size(18.dp), tint = if (focused) MugiDesign.AccentFill else MugiDesign.Accent)
            Body(text, 15, if (focused) MugiDesign.Ink else MugiDesign.Text, weight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun RoundButton(icon: ImageVector, label: String, onClick: () -> Unit) {
    Focusable(onClick, Modifier.size(46.dp), 23.dp, scaleTo = 1.1f, label = label) { focused ->
        Box(Modifier.fillMaxSize().background(if (focused) LightInk else Color(0x4D1A1228)), contentAlignment = Alignment.Center) {
            Icon(icon, null, Modifier.size(21.dp), tint = if (focused) MugiDesign.Ink else MugiDesign.Text)
        }
    }
}

/** Anything the remote can land on: lifts a little, with the lavender ring and a soft glow. Hold OK (or Menu) for more. */
@Composable
private fun Focusable(
    onClick: () -> Unit,
    modifier: Modifier,
    corner: Dp,
    onLong: (() -> Unit)? = null,
    scaleTo: Float = 1.045f,
    label: String,
    content: @Composable BoxScope.(Boolean) -> Unit,
) {
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    val lift by animateFloatAsState(if (focused) 1f else 0f, label = "lift")
    val shape = RoundedCornerShape(corner)
    Box(
        modifier
            .graphicsLayer { val s = 1f + (scaleTo - 1f) * lift; scaleX = s; scaleY = s }
            .drawBehind {
                if (lift > 0f) for (step in 1..4) {
                    val out = (step * 3.2f).dp.toPx()
                    drawRoundRect(
                        MugiDesign.Glow.copy(alpha = 0.17f * lift / step),
                        Offset(-out, -out), Size(size.width + out * 2, size.height + out * 2),
                        CornerRadius(corner.toPx() + out), Stroke(6.dp.toPx()),
                    )
                }
            }
            .onPreviewKeyEvent { e ->
                if (onLong != null && e.key == Key.Menu) { if (e.type == KeyEventType.KeyUp) onLong(); true } else false
            }
            .semantics { contentDescription = label }
            .combinedClickable(source, null, onLongClick = onLong, onClick = onClick)
            .clip(shape)
            .border(if (focused) 3.dp else 1.dp, if (focused) Brush.linearGradient(listOf(MugiDesign.Glow, MugiDesign.Accent)) else MugiDesign.Rim, shape),
    ) { content(focused) }
}

@Composable
private fun BoxScope.Progress(part: Float?) {
    if (part == null) return
    Box(Modifier.align(Alignment.BottomStart).fillMaxWidth(part).height(4.dp).background(MugiDesign.Accent))
}

@Composable
private fun Art(url: String?, strong: Boolean = false) {
    AsyncImage(url, null, Modifier.fillMaxSize().background(MugiDesign.SurfaceHigh), contentScale = ContentScale.Crop)
    Box(
        Modifier.fillMaxSize().background(
            Brush.verticalGradient(
                (if (strong) 0f else 0.3f) to Color(if (strong) 0x660B0714 else 0x000B0714),
                0.5f to Color(0x4D0B0714),
                1f to Color(0xE60B0714),
            ),
        ),
    )
}

@Composable
private fun Title(text: String, size: Int, modifier: Modifier = Modifier, weight: FontWeight = FontWeight.Bold, lines: Int = 1) =
    Text(text, modifier, MugiDesign.Text, size.sp, fontFamily = Grotesk, fontWeight = weight, letterSpacing = 0.sp, lineHeight = (size * 1.2f).sp, maxLines = lines, overflow = TextOverflow.Ellipsis)

@Composable
private fun Body(
    text: String,
    size: Int,
    color: Color = MugiDesign.Text,
    modifier: Modifier = Modifier,
    weight: FontWeight = FontWeight.Normal,
    align: TextAlign? = null,
    lines: Int = 1,
) = Text(
    text, modifier, color, size.sp, fontFamily = Inter, fontWeight = weight, letterSpacing = 0.sp, lineHeight = (size * 1.35f).sp, textAlign = align, maxLines = lines,
    overflow = TextOverflow.Ellipsis,
)

private fun tintBrush(c: Color) = Brush.linearGradient(
    listOf(c, Color(c.red * 0.42f, c.green * 0.42f, c.blue * 0.46f)),
)

// ------------------------------------------------------------------ Glass

@Composable
private fun Wallpaper(url: String?) {
    Box(Modifier.fillMaxSize().drawBehind { with(MugiDesign) { drawAmethyst() } })
    if (url != null) AsyncImage(url, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, alignment = Alignment.TopCenter)
    val bg = MugiDesign.Background
    if (url != null) Box(
        Modifier.fillMaxSize()
            .background(Brush.horizontalGradient(0f to bg.copy(alpha = 0.94f), 0.28f to bg.copy(alpha = 0.72f), 0.62f to Color.Transparent))
            .background(Brush.verticalGradient(0.35f to Color.Transparent, 0.72f to bg.copy(alpha = 0.86f), 1f to bg)),
    )
}

/** The blurred wallpaper as a whole page, for All apps. */
@Composable
private fun Modifier.frostPage(): Modifier {
    val frost = LocalFrost.current
    return drawBehind {
        with(MugiDesign) { drawAmethyst() }
        frost.picture?.let { drawImage(it, dstSize = IntSize(size.width.toInt(), size.height.toInt()), alpha = 0.6f, filterQuality = FilterQuality.Low) }
        drawRect(Color(0x660F0A1A))
    }
}

/** Clear glass: the wallpaper behind it, softened, with a smoke tint, a darker inner edge and a light rim. */
@Composable
private fun Modifier.glass(corner: Dp, smoke: Float = 0.42f): Modifier {
    val frost = LocalFrost.current
    var at by remember { mutableStateOf(Offset.Zero) }
    val shape = RoundedCornerShape(corner)
    return onGloballyPositioned { at = it.positionInRoot() }
        .clip(shape)
        .drawBehind {
            val picture = frost.picture
            if (picture != null && frost.screen.width > 0) {
                drawImage(picture, dstOffset = IntOffset(-at.x.toInt(), -at.y.toInt()), dstSize = frost.screen, filterQuality = FilterQuality.Low)
                drawRect(Color(0xFF191126).copy(alpha = smoke))
            } else {
                drawRect(Color(0xB32A2040))
            }
            drawRect(Brush.verticalGradient(0f to Color(0x24FFFFFF), 0.35f to Color(0x08FFFFFF), 1f to Color(0x26000000)))
            drawRoundRect(Color(0x33000000), cornerRadius = CornerRadius(corner.toPx()), style = Stroke(7.dp.toPx()))
        }
        .border(1.2.dp, Brush.verticalGradient(0f to Color(0x8CFFFFFF), 0.4f to Color(0x33FFFFFF), 1f to Color(0x24FFFFFF)), shape)
}

/** A 160 x 90 copy of the wallpaper, softened. Stretched to the screen it reads as frosted glass on any Android version. */
private suspend fun softPicture(context: android.content.Context, url: String): ImageBitmap? = withContext(Dispatchers.Default) {
    runCatching {
        val request = ImageRequest.Builder(context).data(url).size(480, 270).allowHardware(false).build()
        val full = (SingletonImageLoader.get(context).execute(request) as? SuccessResult)?.image?.toBitmap() ?: return@runCatching null
        // The same cut the wallpaper uses: fill the screen, keep the top.
        val w: Int
        val h: Int
        if (full.width * 9 > full.height * 16) { h = full.height; w = h * 16 / 9 } else { w = full.width; h = w * 9 / 16 }
        val cut = Bitmap.createBitmap(full, (full.width - w) / 2, 0, w.coerceAtLeast(1), h.coerceAtLeast(1))
        val small = Bitmap.createScaledBitmap(cut, 160, 90, true).copy(Bitmap.Config.ARGB_8888, true)
        val px = IntArray(160 * 90)
        small.getPixels(px, 0, 160, 0, 0, 160, 90)
        repeat(3) { soften(px, 160, 90, 3) }
        small.setPixels(px, 0, 160, 0, 0, 160, 90)
        small.asImageBitmap()
    }.getOrNull()
}

private fun soften(px: IntArray, w: Int, h: Int, r: Int) {
    val out = IntArray(px.size)
    fun pass(from: IntArray, to: IntArray, dx: Int, dy: Int) {
        for (y in 0 until h) for (x in 0 until w) {
            var red = 0; var green = 0; var blue = 0
            for (k in -r..r) {
                val p = from[(y + k * dy).coerceIn(0, h - 1) * w + (x + k * dx).coerceIn(0, w - 1)]
                red += p shr 16 and 255; green += p shr 8 and 255; blue += p and 255
            }
            val n = r * 2 + 1
            to[y * w + x] = (255 shl 24) or (red / n shl 16) or (green / n shl 8) or (blue / n)
        }
    }
    pass(px, out, 1, 0)
    pass(out, px, 0, 1)
}

// ------------------------------------------------------------------ Panels

private fun sleepLabel(at: Long): String =
    if (at > System.currentTimeMillis()) "Sleeps in ${((at - System.currentTimeMillis()) / 60_000L).coerceAtLeast(1)} min" else "Sleep timer"

@Composable
private fun HomeDialogs(home: HomeActivity) {
    when (val d = home.dialog) {
        null -> Unit
        HomeDialog.Welcome -> Panel(
            home, "Make MugiVerse your home screen?",
            "Your TV will start here, and the Home button will bring you here. You can switch back any time in Settings.",
            onClose = { home.prefs.welcomed = true },
        ) { first ->
            Choice("Yes, make it my home screen", modifier = first) { home.becomeHome() }
            Choice("Not now", "You can do this later in Settings.") { home.prefs.welcomed = true; home.dialog = null }
        }
        HomeDialog.Helper -> Panel(
            home, "One switch to turn on",
            "On this TV, the Home button and the sleep timer need a switch in the TV's Accessibility settings called " +
                "\"MugiVerse Home button\". It only sees which screen opened, never what is on it.",
        ) { first ->
            Choice("Open Accessibility settings", "Find \"MugiVerse Home button\" and turn it on.", first) {
                home.prefs.takeHome = true
                home.dialog = null
                if (!HomeSwitch.openHelperSettings(home)) home.toast("Open your TV's settings and look for Accessibility.")
            }
            Choice("Not now") { home.dialog = null }
        }
        HomeDialog.Options -> Panel(home, "Settings") { first ->
            val active = home.isHome || (home.helperOn && home.prefs.takeHome)
            if (active) Choice("Switch to another home screen", "MugiVerse is your home screen now.", first) { home.dialog = HomeDialog.SwitchBack }
            else Choice("Make MugiVerse my home screen", "Start here, and come back here with the Home button.", first) { home.becomeHome() }
            if (!home.helperOn) Choice("Home button and sleep timer", "Needs one switch in the TV's settings.") { home.dialog = HomeDialog.Helper }
            if (!home.seesLastWatched) Choice("Show what I last watched", "On the tiles of apps that share it. Your TV asks first.") {
                home.dialog = null
                home.askForLastWatched()
            }
            if (home.hidden.isNotEmpty()) Choice("Show hidden apps", "${home.hidden.size} hidden") { home.saveHidden(emptySet()); home.dialog = null }
            Choice("TV settings", "Picture, sound, Wi-Fi, accounts") { home.dialog = null; home.tvSettings() }
            Choice("Open MugiVerse", "Its own settings are inside the app.") { home.dialog = null; HomeMugi.openApp(home) }
        }
        HomeDialog.SwitchBack -> {
            val others = remember { HomeSwitch.others(home) }
            Panel(
                home, "Switch to another home screen",
                if (others.isEmpty()) "No other home screen was found. Removing MugiVerse Home also brings back your TV's own." else "MugiVerse Home stays installed, so you can come back.",
            ) { first ->
                others.forEachIndexed { i, other ->
                    Choice(other.name, modifier = if (i == 0) first else Modifier) { home.dialog = null; HomeSwitch.backTo(home, other) }
                }
                Choice("Cancel", modifier = if (others.isEmpty()) first else Modifier) { home.dialog = null }
            }
        }
        HomeDialog.Sleep -> Panel(home, "Sleep timer", "Pauses what's playing and turns the screen off.") { first ->
            listOf(30, 60, 90, 120).forEachIndexed { i, m -> Choice("$m minutes", modifier = if (i == 0) first else Modifier) { home.setSleep(m) } }
            if (home.sleepAt > System.currentTimeMillis()) Choice("Turn off the timer") { home.setSleep(null) }
        }
        is HomeDialog.App -> Panel(home, d.app.name) { first ->
            val app = d.app
            val last = home.lastWatched[app.pkg]
            val place = home.pinned.filter { it !in home.hidden }.indexOf(app.pkg)
            if (last != null) Choice("Continue ${last.title}", last.detail, first) { home.dialog = null; HomeApps.resume(home, app.pkg, last) }
            Choice("Open", modifier = if (last == null) first else Modifier) { home.dialog = null; home.openApp(app) }
            if (place >= 0) {
                if (place > 0) Choice("Move left") { home.move(app.pkg, -1) }
                if (place < home.pinned.count { it !in home.hidden } - 1) Choice("Move right") { home.move(app.pkg, 1) }
                Choice("Remove from My apps") { home.savePinned(home.pinned - app.pkg); home.dialog = null }
            } else {
                Choice("Add to My apps") { home.savePinned(home.pinned + app.pkg); home.dialog = null }
            }
            Choice("Hide", "Bring it back any time in Settings.") { home.saveHidden(home.hidden + app.pkg); home.dialog = null }
            Choice("App info") { home.dialog = null; home.appInfo(app) }
            if (!app.system) Choice("Uninstall", "Your TV asks first.") { home.dialog = null; home.uninstall(app) }
        }
    }
}

@Composable
private fun Panel(
    home: HomeActivity,
    title: String,
    text: String? = null,
    onClose: () -> Unit = {},
    content: @Composable ColumnScope.(Modifier) -> Unit,
) {
    val density = LocalDensity.current
    val first = remember(title) { FocusRequester() }
    Dialog({ onClose(); home.dialog = null }, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        // A dialog is its own window and starts with the TV's own sizes; keep the board's.
        CompositionLocalProvider(LocalDensity provides density) {
            LaunchedEffect(title) { delay(60); runCatching { first.requestFocus() } }
            Box(Modifier.fillMaxSize().background(Color(0x730B0714)), contentAlignment = Alignment.CenterEnd) {
                Column(
                    Modifier.padding(32.dp).width(460.dp).fillMaxHeight().glass(30.dp, 0.62f)
                        .verticalScroll(rememberScrollState()).padding(28.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Title(title, 27, lines = 2)
                    if (text != null) Body(text, 16, Soft, lines = 7)
                    Spacer(Modifier.height(4.dp))
                    content(Modifier.focusRequester(first))
                }
            }
        }
    }
}

@Composable
private fun Choice(text: String, detail: String? = null, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Focusable(onClick, modifier.fillMaxWidth(), 20.dp, scaleTo = 1.02f, label = text) { focused ->
        Column(Modifier.fillMaxWidth().background(if (focused) LightInk else Color(0x1FFFFFFF)).padding(horizontal = 20.dp, vertical = 14.dp)) {
            Body(text, 18, if (focused) MugiDesign.Ink else MugiDesign.Text, weight = FontWeight.SemiBold, lines = 2)
            if (detail != null) Body(detail, 14, if (focused) Color(0xFF4A3A66) else Soft, lines = 2)
        }
    }
}
