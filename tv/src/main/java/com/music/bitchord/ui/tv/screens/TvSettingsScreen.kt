package com.music.bitchord.ui.tv.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import android.graphics.Typeface
import android.os.Environment
import android.widget.Toast
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.TextButton
import androidx.compose.ui.platform.LocalContext
import com.music.bitchord.data.settings.PlayerQuoteMode
import com.music.bitchord.ui.player.PlayerQuoteDeck
import java.io.File
import com.music.bitchord.BuildConfig
import com.music.bitchord.data.AppUpdateChecker
import com.music.bitchord.data.settings.AppSettings
import com.music.bitchord.data.settings.TvSettings
import com.music.bitchord.ui.MainViewModel
import com.music.bitchord.ui.tv.TvAppMark
import com.music.bitchord.ui.tv.audio.TvSpatialAudioEngine
import com.music.bitchord.ui.tv.components.TvChromePinned
import com.music.bitchord.ui.tv.components.TvListHeader
import com.music.bitchord.ui.tv.components.TvListRow
import com.music.bitchord.ui.tv.dialogs.TvAboutDialog
import com.music.bitchord.ui.tv.dialogs.TvEqualizerDialog
import com.music.bitchord.ui.tv.dialogs.TvLyricsSourcesDialog
import com.music.bitchord.ui.tv.dialogs.TvRefreshRateDialog
import com.music.bitchord.ui.tv.dialogs.TvScrobbleDialog
import com.music.bitchord.data.settings.TvPlayerStyle
import com.music.bitchord.ui.tv.dialogs.TvThemeDialog
import com.music.bitchord.ui.tv.dialogs.TvUpdateDialog
import com.music.bitchord.ui.tv.display.TvRefreshRateController
import com.music.bitchord.ui.tv.personalization.AppThemeOption
import com.music.bitchord.ui.tv.theme.TvDimensions
import com.music.bitchord.ui.tv.theme.TvGlass
import com.music.bitchord.ui.tv.theme.TvType

// Discord Rich Presence is hidden on TV for now; TvDiscordDialog is kept for when it returns.
private enum class SettingsSheet { Theme, RefreshRate, Equalizer, Scrobbling, LyricsSources, Update, About, CustomFont, PlayerQuotes }

private const val DefaultBlurb = "Playback, sound and display preferences for BitChord on this TV."

/**
 * Settings, as tvOS lays it out: the app on the left with a plain description of
 * whatever row has focus, the grouped rows on the right. Values are written out
 * ("On", "6 s") and change in place on select; rows that need a choice open one.
 */
@Composable
fun TvSettingsScreen(
    viewModel: MainViewModel,
    onOpenAccount: () -> Unit,
    onRunSetupAgain: () -> Unit,
    modifier: Modifier = Modifier,
) {
    TvChromePinned()
    val signedIn by viewModel.signedIn.collectAsState()
    val account by viewModel.account.collectAsState()

    val automix by AppSettings.smartFadeEnabled.collectAsState()
    val automixModels by com.music.bitchord.playback.smart.AutomixModels.state.collectAsState()
    val crossfade by AppSettings.crossfadeSeconds.collectAsState()
    val autoplay by AppSettings.autoplay.collectAsState()
    val skipSilence by AppSettings.skipSilence.collectAsState()
    val eqEnabled by AppSettings.equalizerEnabled.collectAsState()
    val spatial by TvSettings.spatialAudioEnabled.collectAsState()
    val loudness by AppSettings.loudnessNormalization.collectAsState()
    val usbDac by AppSettings.preferUsbDac.collectAsState()
    val syncedLyrics by AppSettings.syncedLyrics.collectAsState()
    val lyricsSources by AppSettings.lyricsSources.collectAsState()
    val canvas by AppSettings.animatedCanvas.collectAsState()
    val lyricsCanvas by TvSettings.tvLyricsCanvasEnabled.collectAsState()
    val nerdStats by AppSettings.showNerdStats.collectAsState()
    val themeId by TvSettings.tvTheme.collectAsState()
    val playerStyle by TvSettings.tvPlayerStyle.collectAsState()
    val uiScale by TvSettings.tvUiScale.collectAsState()
    val refreshRate by TvRefreshRateController.preference.collectAsState()
    val reduceMotion by AppSettings.reduceAnimation.collectAsState()
    val reduceTransparency by AppSettings.reduceDynamicBlur.collectAsState()
    val customFontName by AppSettings.customFontName.collectAsState()
    val playerQuotesRaw by AppSettings.playerCustomQuotes.collectAsState()
    val playerQuoteMode by AppSettings.playerQuoteMode.collectAsState()
    val playerReactions by AppSettings.playerReactionsEnabled.collectAsState()
    val scToken by AppSettings.soundcloudOauthToken.collectAsState()
    val context = LocalContext.current

    var blurb by remember { mutableStateOf(DefaultBlurb) }
    var sheet by remember { mutableStateOf<SettingsSheet?>(null) }
    val update by AppUpdateChecker.available.collectAsState()

    Row(
        modifier = modifier
            .fillMaxSize()
            .padding(top = TvDimensions.ContentTop),
    ) {
        Column(
            modifier = Modifier
                .weight(0.42f)
                .fillMaxHeight()
                .padding(horizontal = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            TvAppMark(size = 120.dp)
            Spacer(modifier = Modifier.height(22.dp))
            AnimatedContent(
                targetState = blurb,
                transitionSpec = { fadeIn().togetherWith(fadeOut()) },
                label = "settingsBlurb",
            ) { text ->
                Text(
                    text = text,
                    style = TvType.Callout,
                    color = TvGlass.TextSecondary,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.widthIn(max = 272.dp),
                )
            }
        }

        LazyColumn(
            modifier = Modifier
                .weight(0.58f)
                .fillMaxHeight(),
            contentPadding = PaddingValues(end = TvDimensions.SafeMarginHorizontal, bottom = 38.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            item { TvListHeader("Account") }
            item {
                TvListRow(
                    title = "YouTube Music",
                    value = if (signedIn) account?.name ?: "Signed In" else "Sign In",
                    onFocused = { blurb = "Your library, playlists and recommendations come from this account." },
                    onClick = onOpenAccount,
                )
            }

            item { TvListHeader("Playback") }
            item {
                TvListRow(
                    title = "Automix",
                    // Its models are fetched on first use; until then songs crossfade normally.
                    value = when (val models = automixModels) {
                        is com.music.bitchord.playback.smart.AutomixModels.State.Downloading ->
                            if (automix) "Downloading ${(models.fraction * 100).toInt()}%" else onOff(false)
                        com.music.bitchord.playback.smart.AutomixModels.State.Failed ->
                            if (automix) "Download failed" else onOff(false)
                        else -> onOff(automix)
                    },
                    onFocused = { blurb = "Blends one song into the next, matched to their tempo." },
                    onClick = { AppSettings.setSmartFadeEnabled(!automix) },
                )
            }
            item {
                TvListRow(
                    title = "Crossfade",
                    value = if (crossfade > 0) "$crossfade s" else "Off",
                    onFocused = { blurb = "Fades each song out as the next one fades in. Select to change the length." },
                    onClick = {
                        AppSettings.setCrossfadeSeconds(
                            when (crossfade) {
                                0 -> 3
                                3 -> 6
                                6 -> 10
                                else -> 0
                            },
                        )
                    },
                )
            }
            item {
                TvListRow(
                    title = "Autoplay",
                    value = onOff(autoplay),
                    onFocused = { blurb = "When the queue ends, keeps playing music similar to what you were listening to." },
                    onClick = { AppSettings.setAutoplay(!autoplay) },
                )
            }
            item {
                TvListRow(
                    title = "Skip Silence",
                    value = onOff(skipSilence),
                    onFocused = { blurb = "Skips over silent stretches at the start and end of songs." },
                    onClick = { AppSettings.setSkipSilence(!skipSilence) },
                )
            }

            item { TvListHeader("Sound") }
            item {
                TvListRow(
                    title = "Equalizer",
                    value = onOff(eqEnabled),
                    onFocused = { blurb = "Shape the sound with presets or seven bands of your own." },
                    onClick = { sheet = SettingsSheet.Equalizer },
                )
            }
            item {
                TvListRow(
                    title = "Spatial Audio",
                    value = onOff(spatial),
                    onFocused = { blurb = "Widens stereo music using the TV's audio virtualizer, where it has one." },
                    onClick = {
                        TvSettings.setSpatialAudioEnabled(!spatial)
                        TvSpatialAudioEngine.setEnabled(!spatial)
                    },
                )
            }
            item {
                TvListRow(
                    title = "Sound Check",
                    value = onOff(loudness),
                    onFocused = { blurb = "Plays every song at the same perceived loudness." },
                    onClick = { AppSettings.setLoudnessNormalization(!loudness) },
                )
            }
            item {
                TvListRow(
                    title = "USB DAC",
                    value = onOff(usbDac),
                    onFocused = { blurb = "Sends audio straight to a connected USB DAC, unchanged, when one is attached." },
                    onClick = { AppSettings.setPreferUsbDac(!usbDac) },
                )
            }

            item { TvListHeader("Now Playing") }
            item {
                TvListRow(
                    title = "Synced Lyrics",
                    value = onOff(syncedLyrics),
                    onFocused = { blurb = "Lyrics that follow along with the song, line by line." },
                    onClick = { AppSettings.setSyncedLyrics(!syncedLyrics) },
                )
            }
            item {
                TvListRow(
                    title = "Lyrics Sources",
                    value = "${lyricsSources.size} On",
                    onFocused = { blurb = "Choose which lyric databases to ask, and in what order." },
                    onClick = { sheet = SettingsSheet.LyricsSources },
                )
            }
            item {
                TvListRow(
                    title = "Motion Artwork",
                    value = onOff(canvas),
                    onFocused = { blurb = "Plays a song's looping video artwork behind the player, when it has one." },
                    onClick = { AppSettings.setAnimatedCanvas(!canvas) },
                )
            }
            item {
                TvListRow(
                    title = "Motion Artwork in Lyrics",
                    value = onOff(lyricsCanvas),
                    onFocused = { blurb = "Keeps the video artwork playing behind full-screen lyrics." },
                    onClick = { TvSettings.setTvLyricsCanvasEnabled(!lyricsCanvas) },
                )
            }
            item {
                TvListRow(
                    title = "Stats for Nerds",
                    value = onOff(nerdStats),
                    onFocused = { blurb = "Shows the codec, bitrate and sample rate of what's playing." },
                    onClick = { AppSettings.setShowNerdStats(!nerdStats) },
                )
            }

            item { TvListHeader("Display") }
            item {
                TvListRow(
                    title = "Appearance",
                    value = AppThemeOption.fromId(themeId).title,
                    onFocused = { blurb = "The background behind BitChord's pages." },
                    onClick = { sheet = SettingsSheet.Theme },
                )
            }
            item {
                TvListRow(
                    title = "Player Background",
                    value = playerStyle.label,
                    onFocused = { blurb = "What Now Playing shows behind the song: the artwork's colours, or AMOLED's pure black." },
                    onClick = {
                        val styles = TvPlayerStyle.entries
                        TvSettings.setTvPlayerStyle(styles[(playerStyle.ordinal + 1) % styles.size])
                    },
                )
            }
            item {
                TvListRow(
                    title = "Interface Size",
                    value = "${(uiScale * 100).toInt()}%",
                    onFocused = { blurb = "Makes everything larger or smaller. Select to step through sizes." },
                    onClick = {
                        val steps = listOf(0.8f, 0.9f, 1f, 1.1f, 1.2f, 1.3f)
                        val next = steps.firstOrNull { it > uiScale + 0.01f } ?: steps.first()
                        TvSettings.setTvUiScale(next)
                    },
                )
            }
            item {
                TvListRow(
                    title = "Refresh Rate",
                    value = refreshRate.label.substringBefore(" ("),
                    onFocused = { blurb = "How often the screen redraws while you browse." },
                    onClick = { sheet = SettingsSheet.RefreshRate },
                )
            }
            item {
                TvListRow(
                    title = "Reduce Motion",
                    value = onOff(reduceMotion),
                    onFocused = { blurb = "Calms the moving background and other decorative animation." },
                    onClick = { AppSettings.setReduceAnimation(!reduceMotion) },
                )
            }
            item {
                TvListRow(
                    title = "Reduce Transparency",
                    value = onOff(reduceTransparency),
                    onFocused = { blurb = "Replaces blurred backgrounds with solid ones. Helps on slower TVs." },
                    onClick = { AppSettings.setReduceDynamicBlur(!reduceTransparency) },
                )
            }

            item { TvListHeader("Personalization & SoundCloud") }
            item {
                TvListRow(
                    title = "Custom Font (.ttf / .otf)",
                    value = if (customFontName.isNotBlank()) customFontName else "Default",
                    onFocused = { blurb = "اختر أي ملف خط .ttf أو .otf من مجلد Download أو الفلاشة لتطبيقه على كامل التطبيق." },
                    onClick = { sheet = SettingsSheet.CustomFont },
                )
            }
            item {
                val count = remember(playerQuotesRaw) { PlayerQuoteDeck.parseQuotes(playerQuotesRaw).size }
                val modeLabel = when (playerQuoteMode) {
                    PlayerQuoteMode.OFF -> "إيقاف"
                    PlayerQuoteMode.EVERY_SONG -> "كل أغنية"
                    PlayerQuoteMode.ON_INTERACTION -> "عند التفاعل"
                    PlayerQuoteMode.PERIODIC -> "تبديل تلقائي"
                }
                TvListRow(
                    title = "عبارات المشغّل والتفاعلات",
                    value = if (count > 0) "$modeLabel ($count)" else modeLabel,
                    onFocused = { blurb = "أضف أبيات شعر أو استوردها من ملف نصي .txt في Download لتظهر بهدوء مع الأغاني." },
                    onClick = { sheet = SettingsSheet.PlayerQuotes },
                )
            }
            if (scToken.isNotBlank()) {
                item {
                    TvListRow(
                        title = "SoundCloud",
                        value = "تسجيل خروج",
                        destructive = true,
                        onFocused = { blurb = "حساب SoundCloud مربوط حالياً. اضغط لتسجيل الخروج." },
                        onClick = {
                            AppSettings.setSoundcloudOauthToken("")
                            Toast.makeText(context, "تم تسجيل الخروج من SoundCloud", Toast.LENGTH_SHORT).show()
                        },
                    )
                }
            }

            item { TvListHeader("Connections") }
            item {
                TvListRow(
                    title = "Scrobbling",
                    onFocused = { blurb = "Last.fm and ListenBrainz." },
                    onClick = { sheet = SettingsSheet.Scrobbling },
                )
            }

            item { TvListHeader("General") }
            if (update != null) {
                item {
                    TvListRow(
                        title = "Software Update",
                        value = "${update?.version.orEmpty()} Available",
                        onFocused = { blurb = "Download and install the new version of BitChord for TV." },
                        onClick = { sheet = SettingsSheet.Update },
                    )
                }
            }
            item {
                TvListRow(
                    title = "Set Up Again",
                    onFocused = { blurb = "Go through the first-time setup again." },
                    onClick = onRunSetupAgain,
                )
            }
            item {
                TvListRow(
                    title = "About",
                    value = BuildConfig.VERSION_NAME,
                    onFocused = { blurb = DefaultBlurb },
                    onClick = { sheet = SettingsSheet.About },
                )
            }
        }
    }

    when (sheet) {
        SettingsSheet.Theme -> TvThemeDialog(onDismiss = { sheet = null })
        SettingsSheet.RefreshRate -> TvRefreshRateDialog(onDismiss = { sheet = null })
        SettingsSheet.Equalizer -> TvEqualizerDialog(onDismiss = { sheet = null })
        SettingsSheet.Scrobbling -> TvScrobbleDialog(onDismiss = { sheet = null })
        SettingsSheet.LyricsSources -> TvLyricsSourcesDialog(onDismiss = { sheet = null })
        SettingsSheet.Update -> update?.let { TvUpdateDialog(update = it, onDismiss = { sheet = null }) }
        SettingsSheet.About -> TvAboutDialog(onDismiss = { sheet = null })
        SettingsSheet.CustomFont -> TvCustomFontDialog(onDismiss = { sheet = null })
        SettingsSheet.PlayerQuotes -> TvPlayerQuotesDialog(
            initialText = playerQuotesRaw,
            initialMode = playerQuoteMode,
            initialReactions = playerReactions,
            onDismiss = { sheet = null },
        )
        null -> Unit
    }
}

private fun onOff(value: Boolean) = if (value) "On" else "Off"


private fun scanTvFiles(extensions: Set<String>): List<File> {
    val roots = mutableListOf<File>()
    runCatching {
        Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)?.let(roots::add)
        Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS)?.let(roots::add)
        File(Environment.getExternalStorageDirectory(), "Fonts").let(roots::add)
    }
    runCatching {
        File("/storage").listFiles()?.forEach { vol ->
            if (vol.isDirectory && vol.name != "self" && vol.name != "emulated") {
                roots += vol
                roots += File(vol, "Download")
                roots += File(vol, "Fonts")
            }
        }
    }
    val found = linkedMapOf<String, File>()
    for (dir in roots) {
        if (!dir.exists() || !dir.isDirectory) continue
        runCatching {
            dir.listFiles()?.forEach { f ->
                if (f.isFile && f.extension.lowercase() in extensions) {
                    found[f.absolutePath] = f
                }
            }
        }
    }
    return found.values.sortedBy { it.name.lowercase() }
}

@Composable
private fun TvCustomFontDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val customFontPath by AppSettings.customFontPath.collectAsState()
    val fontFiles = remember { scanTvFiles(setOf("ttf", "otf")) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("اختيار خط مخصص (.ttf / .otf)") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 320.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (customFontPath.isNotBlank()) {
                    TvListRow(
                        title = "استعادة الخط الافتراضي",
                        destructive = true,
                        onClick = {
                            runCatching { File(customFontPath).delete() }
                            AppSettings.clearCustomFont()
                            Toast.makeText(context, "تمت استعادة الخط الافتراضي", Toast.LENGTH_SHORT).show()
                            onDismiss()
                        },
                    )
                }
                if (fontFiles.isEmpty()) {
                    Text(
                        text = "لم يتم العثور على ملفات .ttf أو .otf في مجلد Download أو Fonts أو الفلاشة. ضع ملف الخط داخل مجلد Download في التلفزيون وأعد فتح هذه القائمة.",
                        style = TvType.Body,
                        color = TvGlass.TextSecondary,
                    )
                } else {
                    fontFiles.forEach { file ->
                        TvListRow(
                            title = file.name,
                            subtitle = file.parentFile?.name,
                            onClick = {
                                runCatching {
                                    val dest = File(context.filesDir, "custom_app_font.ttf")
                                    file.copyTo(dest, overwrite = true)
                                    Typeface.createFromFile(dest)
                                    AppSettings.setCustomFont(dest.absolutePath, file.name)
                                    Toast.makeText(context, "تم تفعيل الخط: ${file.name}", Toast.LENGTH_SHORT).show()
                                    onDismiss()
                                }.onFailure {
                                    Toast.makeText(context, "ملف الخط غير صالح", Toast.LENGTH_SHORT).show()
                                }
                            },
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("إغلاق") }
        },
    )
}

@Composable
private fun TvPlayerQuotesDialog(
    initialText: String,
    initialMode: PlayerQuoteMode,
    initialReactions: Boolean,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    var text by remember { mutableStateOf(initialText) }
    var mode by remember { mutableStateOf(initialMode) }
    var reactions by remember { mutableStateOf(initialReactions) }
    val txtFiles = remember { scanTvFiles(setOf("txt")) }
    val count = remember(text) { PlayerQuoteDeck.parseQuotes(text).size }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("عبارات المشغّل والتفاعلات") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 360.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                TvListRow(
                    title = "التفاعلات الراقية وإحصائيات الفنان",
                    value = if (reactions) "مُفعّل" else "مُغلق",
                    onClick = { reactions = !reactions },
                )
                TvListRow(
                    title = "توقيت ظهور العبارات",
                    value = when (mode) {
                        PlayerQuoteMode.EVERY_SONG -> "مع كل أغنية"
                        PlayerQuoteMode.ON_INTERACTION -> "عند التفاعل"
                        PlayerQuoteMode.PERIODIC -> "تبديل تلقائي"
                        PlayerQuoteMode.OFF -> "إيقاف"
                    },
                    onClick = {
                        val all = PlayerQuoteMode.entries
                        mode = all[(all.indexOf(mode) + 1) % all.size]
                    },
                )
                if (txtFiles.isNotEmpty()) {
                    Text(
                        text = "استيراد سريع من ملف .txt (في Download أو الفلاشة):",
                        style = TvType.Caption,
                        color = TvGlass.TextSecondary,
                    )
                    txtFiles.take(5).forEach { file ->
                        TvListRow(
                            title = "استيراد: ${file.name}",
                            onClick = {
                                runCatching {
                                    text = file.readText(Charsets.UTF_8)
                                    Toast.makeText(context, "تم استيراد ${file.name}", Toast.LENGTH_SHORT).show()
                                }
                            },
                        )
                    }
                }
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 100.dp, max = 180.dp),
                    label = { Text("العبارات أو الأبيات ($count عبارة)") },
                )
            }
        },
        confirmButton = {
            TextButton(onClick = {
                AppSettings.setPlayerCustomQuotes(text)
                AppSettings.setPlayerQuoteMode(mode)
                AppSettings.setPlayerReactionsEnabled(reactions)
                onDismiss()
            }) { Text("حفظ") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("إلغاء") }
        },
    )
}
