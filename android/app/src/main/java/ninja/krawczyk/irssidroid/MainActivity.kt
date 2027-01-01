package ninja.krawczyk.irssidroid

import android.content.Intent
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Bundle
import android.util.LruCache
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ExitToApp
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.regex.Pattern
import kotlin.math.abs

private data class AppPalette(
    val isDark: Boolean,
    val bg: Color,
    val surface: Color,
    val elevated: Color,
    val accent: Color,
    val green: Color,
    val red: Color,
    val highlightBg: Color,
    val highlightBar: Color,
    val textPrimary: Color,
    val textMuted: Color,
    val ownNick: Color,
    val opColor: Color,
    val halfopColor: Color,
    val voiceColor: Color,
    val nickRegular: Color
)

private fun paletteFor(id: AppThemeId): AppPalette = when (id) {
    AppThemeId.DARK -> AppPalette(
        isDark = true,
        bg = Color(0xFF0F1115),
        surface = Color(0xFF161920),
        elevated = Color(0xFF212630),
        accent = Color(0xFF58A6FF),
        green = Color(0xFF56D364),
        red = Color(0xFFFF6B6B),
        highlightBg = Color(0x33D29922),
        highlightBar = Color(0xFFF4BF4F),
        textPrimary = Color(0xFFE6EDF3),
        textMuted = Color(0xFF8B949E),
        ownNick = Color(0xFF58A6FF),
        opColor = Color(0xFFFF6B6B),
        halfopColor = Color(0xFFF4BF4F),
        voiceColor = Color(0xFF56D364),
        nickRegular = Color(0xFFC9D1D9)
    )
    AppThemeId.AMOLED -> AppPalette(
        isDark = true,
        bg = Color(0xFF000000),
        surface = Color(0xFF07050A),
        elevated = Color(0xFF171222),
        accent = Color(0xFFBB86FC),
        green = Color(0xFF4ADE80),
        red = Color(0xFFFF5370),
        highlightBg = Color(0x33BB86FC),
        highlightBar = Color(0xFFBB86FC),
        textPrimary = Color(0xFFF3EFFF),
        textMuted = Color(0xFF9387AA),
        ownNick = Color(0xFFBB86FC),
        opColor = Color(0xFFFF5370),
        halfopColor = Color(0xFFFFCB6B),
        voiceColor = Color(0xFF4ADE80),
        nickRegular = Color(0xFFE0D9F5)
    )
    AppThemeId.AMBER -> AppPalette(
        isDark = true,
        bg = Color(0xFF000000),
        surface = Color(0xFF0B0700),
        elevated = Color(0xFF1F1400),
        accent = Color(0xFFFFB000),
        green = Color(0xFF99E265),
        red = Color(0xFFFF5E5B),
        highlightBg = Color(0x33FFB000),
        highlightBar = Color(0xFFFFB000),
        textPrimary = Color(0xFFFFDF99),
        textMuted = Color(0xFF9E6E00),
        ownNick = Color(0xFF4FC3F7),
        opColor = Color(0xFFFF5E5B),
        halfopColor = Color(0xFFFFB000),
        voiceColor = Color(0xFF99E265),
        nickRegular = Color(0xFFFFC952)
    )
    AppThemeId.TERMINAL -> AppPalette(
        isDark = true,
        bg = Color(0xFF000000),
        surface = Color(0xFF000800),
        elevated = Color(0xFF001C00),
        accent = Color(0xFF33FF33),
        green = Color(0xFF33FF33),
        red = Color(0xFFFF6B6B),
        highlightBg = Color(0x3333FF33),
        highlightBar = Color(0xFFFACC15),
        textPrimary = Color(0xFFCAFFCA),
        textMuted = Color(0xFF2EA82E),
        ownNick = Color(0xFF38BDF8),
        opColor = Color(0xFFFF6B6B),
        halfopColor = Color(0xFFFACC15),
        voiceColor = Color(0xFF33FF33),
        nickRegular = Color(0xFFA7F3D0)
    )
    AppThemeId.NORD -> AppPalette(
        isDark = true,
        bg = Color(0xFF2E3440),
        surface = Color(0xFF3B4252),
        elevated = Color(0xFF434C5E),
        accent = Color(0xFF88C0D0),
        green = Color(0xFFA3BE8C),
        red = Color(0xFFE06C75),
        highlightBg = Color(0x33EBCB8B),
        highlightBar = Color(0xFFEBCB8B),
        textPrimary = Color(0xFFECEFF4),
        textMuted = Color(0xFF9AA5B8),
        ownNick = Color(0xFF88C0D0),
        opColor = Color(0xFFE06C75),
        halfopColor = Color(0xFFEBCB8B),
        voiceColor = Color(0xFFA3BE8C),
        nickRegular = Color(0xFFD8DEE9)
    )
    AppThemeId.LIGHT -> AppPalette(
        isDark = false,
        bg = Color(0xFFF6F8FA),
        surface = Color(0xFFFFFFFF),
        elevated = Color(0xFFEAECEF),
        accent = Color(0xFF0969DA),
        green = Color(0xFF1A7F37),
        red = Color(0xFFCF222E),
        highlightBg = Color(0x28D29922),
        highlightBar = Color(0xFF9A6700),
        textPrimary = Color(0xFF1F2328),
        textMuted = Color(0xFF59636E),
        ownNick = Color(0xFF0969DA),
        opColor = Color(0xFFCF222E),
        halfopColor = Color(0xFF9A6700),
        voiceColor = Color(0xFF1A7F37),
        nickRegular = Color(0xFF24292F)
    )
}

private var BgDark = Color(0xFF0F1115)
private var SurfaceDark = Color(0xFF161920)
private var SurfaceElevated = Color(0xFF212630)
private var AccentBlue = Color(0xFF58A6FF)
private var AccentGreen = Color(0xFF56D364)
private var AccentRed = Color(0xFFFF6B6B)
private var HighlightBg = Color(0x33D29922)
private var HighlightBar = Color(0xFFF4BF4F)
private var TextPrimary = Color(0xFFE6EDF3)
private var TextMuted = Color(0xFF8B949E)
private var OwnNickColor = Color(0xFF58A6FF)
private var OpColor = Color(0xFFFF6B6B)
private var HalfopColor = Color(0xFFF4BF4F)
private var VoiceColor = Color(0xFF56D364)
private var NickRegular = Color(0xFFC9D1D9)
private var IsDarkTheme = true
private var ForceMonospace = false
private var DialogMaxHeight = 460.dp

private fun applyPalette(p: AppPalette) {
    val tintAmount = if (p.isDark) 0.11f else 0.05f
    BgDark = p.bg
    SurfaceDark = lerp(p.surface, p.accent, tintAmount)
    SurfaceElevated = lerp(p.elevated, p.accent, tintAmount * 1.15f)
    AccentBlue = p.accent
    AccentGreen = p.green
    AccentRed = p.red
    HighlightBg = p.highlightBg
    HighlightBar = p.highlightBar
    TextPrimary = p.textPrimary
    TextMuted = p.textMuted
    OwnNickColor = p.ownNick
    OpColor = p.opColor
    HalfopColor = p.halfopColor
    VoiceColor = p.voiceColor
    NickRegular = p.nickRegular
    IsDarkTheme = p.isDark
}

private val MarkSwatches = listOf(
    "#FF6B6B", "#FF922B", "#FFD43B", "#A9E34B",
    "#51CF66", "#20C997", "#3BC9DB", "#4DABF7",
    "#748FFC", "#9775FA", "#DA77F2", "#F783AC",
    "#E64980", "#FFFFFF", "#CED4DA", "#FFA8A8"
)

private fun parseHexColor(hex: String): Color? {
    val clean = hex.trim().removePrefix("#")
    if (clean.length != 6) return null
    return runCatching {
        Color(("FF$clean").toLong(16))
    }.getOrNull()
}

private fun ensureReadable(color: Color): Color {
    val lum = color.luminance()
    return if (IsDarkTheme && lum < 0.25f) {
        lerp(color, Color.White, 0.45f)
    } else if (!IsDarkTheme && lum > 0.65f) {
        lerp(color, Color.Black, 0.45f)
    } else {
        color
    }
}

private fun findMarkFor(marks: List<NickMark>, network: String, target: String, nick: String): NickMark? {
    val specific = marks.find {
        it.nick.equals(nick, ignoreCase = true) &&
            (it.network.isBlank() || it.network.equals(network, ignoreCase = true)) &&
            it.scopeTarget.equals(target, ignoreCase = true)
    }
    if (specific != null) return specific
    return marks.find {
        it.nick.equals(nick, ignoreCase = true) &&
            (it.network.isBlank() || it.network.equals(network, ignoreCase = true)) &&
            it.scopeTarget == "*"
    }
}

private val NickPalette = listOf(
    Color(0xFF79C0FF),
    Color(0xFF7EE787),
    Color(0xFFFFA657),
    Color(0xFFD2A8FF),
    Color(0xFFFF7B72),
    Color(0xFF56D4DD),
    Color(0xFFE3B341),
    Color(0xFFFF9BCE)
)

private val UrlPattern = Pattern.compile(
    """((?:https?://|www\.)[^\s<>"'\)\]]+)""",
    Pattern.CASE_INSENSITIVE
)


private val ChannelCommands = listOf(
    "/me" to "Akcja (* nick robi...)",
    "/whois" to "Informacje o użytkowniku",
    "/nick" to "Zmień swój nick",
    "/topic" to "Ustaw lub pokaż temat kanału",
    "/kick" to "Wyrzuć użytkownika",
    "/ban" to "Zbanuj maskę/nick",
    "/mode" to "Ustaw tryby kanału/nicka",
    "/join" to "Dołącz do kanału",
    "/part" to "Opuść kanał",
    "/query" to "Otwórz rozmowę prywatną",
    "/msg" to "Wyślij wiadomość prywatną",
    "/dcc send" to "Wyślij plik przez DCC",
    "/invite" to "Zaproś nick na kanał",
    "/op" to "Nadaj opa (+o)",
    "/deop" to "Zabierz opa (-o)",
    "/voice" to "Nadaj voice (+v)",
    "/devoice" to "Zabierz voice (-v)",
    "/ignore" to "Ignoruj użytkownika",
    "/unignore" to "Przestań ignorować",
    "/away" to "Ustaw/zdejmij status away",
    "/clear" to "Wyczyść okno",
    "/quit" to "Rozłącz z serwerem IRC"
)

private val PmCommands = listOf(
    "/me" to "Akcja (* nick robi...)",
    "/whois" to "Informacje o użytkowniku",
    "/otr" to "Szyfrowanie OTR (start/finish/auth/trust)",
    "/dcc send" to "Wyślij plik przez DCC",
    "/ignore" to "Ignoruj użytkownika",
    "/unignore" to "Przestań ignorować",
    "/nick" to "Zmień swój nick",
    "/query" to "Otwórz nową rozmowę",
    "/msg" to "Wyślij wiadomość",
    "/join" to "Dołącz do kanału",
    "/away" to "Ustaw/zdejmij status away",
    "/clear" to "Wyczyść okno",
    "/close" to "Zamknij rozmowę"
)

private fun roleColor(n: NickItem): Color = when {
    n.op -> OpColor
    n.halfop -> HalfopColor
    n.voice -> VoiceColor
    else -> NickRegular
}

private fun shouldShowMessage(msg: ChatMessage, f: EventFilters): Boolean {
    if (msg.kind != "event") return true
    if (f.chatOnly) return false
    val t = msg.text.lowercase()
    return when {
        "dołączył" in t || "has joined" in t -> f.showJoin
        "opuścił" in t || "has left" in t -> f.showPart
        "rozłączył" in t || "has quit" in t -> f.showQuit
        "zmienił(a) nick" in t || "is now known as" in t -> f.showNick
        "wyrzucony" in t || "was kicked" in t || "+b " in t || "-b " in t -> f.showKickBan
        "nadał(a)" in t || "odebrał(a)" in t || "ustawił(a) tryb" in t || "mode/" in t -> f.showMode
        "zmienił(a) temat" in t || "changed the topic" in t -> f.showTopic
        else -> true
    }
}

private fun nickColor(nick: String): Color =
    NickPalette[abs(nick.lowercase().hashCode()) % NickPalette.size]

private fun formatTime(ts: Long): String {
    val sdf = SimpleDateFormat("HH:mm", Locale.getDefault())
    return sdf.format(Date(ts))
}

private fun buildBanMasks(nick: String, host: String): List<Pair<String, String>> {
    val parts = host.split("@", limit = 2)
    val user = parts.getOrNull(0)?.takeIf { it.isNotBlank() }?.trimStart('~')
    val domain = parts.getOrNull(1)?.takeIf { it.isNotBlank() }
    val masks = mutableListOf<Pair<String, String>>()
    if (user != null && domain != null) {
        masks.add("*!*$user@$domain" to "User na tym hoście (*!*$user@$domain)")
        masks.add("*!*@$domain" to "Cały host / IP (*!*@$domain)")
        val dotParts = domain.split(".")
        if (dotParts.size >= 3 && domain.any { it.isLetter() }) {
            val wildcardDomain = "*." + dotParts.takeLast(2).joinToString(".")
            masks.add("*!*@$wildcardDomain" to "Cała domena (*!*@$wildcardDomain)")
        }
        masks.add("$nick!*$user@$domain" to "Dokładny nick+host ($nick!*$user@$domain)")
    }
    masks.add("$nick!*@*" to "Tylko nick ($nick!*@*)")
    return masks
}

class MainActivity : ComponentActivity() {

    private lateinit var client: BridgeClient

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        client = BridgeClient(applicationContext)

        handleDeepLink(intent)

        if (client.hasCredentials()) {
            client.connect()
        }

        setContent {
            val themeId by client.themeId.collectAsState()
            val appLang by client.appLang.collectAsState()
            val resolvedLang = remember(appLang) { resolveAppLang(appLang) }
            val appStrings = if (resolvedLang == AppLang.EN) EnglishStrings else PolishStrings
            val palette = remember(themeId) { paletteFor(themeId) }
            applyPalette(palette)
            ForceMonospace = (themeId == AppThemeId.TERMINAL || themeId == AppThemeId.AMBER)
            val scheme = if (palette.isDark) {
                darkColorScheme(
                    primary = palette.accent,
                    background = palette.bg,
                    surface = palette.surface,
                    surfaceVariant = palette.elevated,
                    onBackground = palette.textPrimary,
                    onSurface = palette.textPrimary,
                    onSurfaceVariant = palette.textMuted
                )
            } else {
                lightColorScheme(
                    primary = palette.accent,
                    background = palette.bg,
                    surface = palette.surface,
                    surfaceVariant = palette.elevated,
                    onBackground = palette.textPrimary,
                    onSurface = palette.textPrimary,
                    onSurfaceVariant = palette.textMuted
                )
            }
            CompositionLocalProvider(LocalStrings provides appStrings) {
            MaterialTheme(colorScheme = scheme) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = BgDark
                ) {
                    IrssiDroidApp(
                        client = client,
                        onExitApp = {
                            client.disconnect()
                            finishAffinity()
                        }
                    )
                }
            }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleDeepLink(intent)
    }

    private fun handleDeepLink(intent: Intent?) {
        val data = intent?.data ?: return
        if (data.scheme == "irssidroid" && data.host == "chat") {
            val net = data.getQueryParameter("network").orEmpty()
            val tgt = data.getQueryParameter("target").orEmpty()
            if (tgt.isNotBlank()) {
                client.openFromDeepLink(net, tgt)
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        client.disconnect()
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
private fun IrssiDroidApp(
    client: BridgeClient,
    onExitApp: () -> Unit
) {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val isLandscape = configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
    DialogMaxHeight = if (isLandscape) {
        (configuration.screenHeightDp - 205).coerceIn(120, 260).dp
    } else {
        (configuration.screenHeightDp - 260).coerceIn(300, 520).dp
    }
    val serverUrl by client.serverUrl.collectAsState()
    val token by client.token.collectAsState()
    val wsState by client.wsState.collectAsState()
    val irssiConnected by client.irssiConnected.collectAsState()
    val lastError by client.lastError.collectAsState()
    val channels by client.channels.collectAsState()
    val servers by client.servers.collectAsState()
    val activeChannel by client.activeChannel.collectAsState()
    val allMessages by client.messages.collectAsState()
    val nicklist by client.nicklist.collectAsState()
    val channelModeInfo by client.channelModeInfo.collectAsState()
    val whoisInfo by client.whoisInfo.collectAsState()
    val toastMsg by client.toastMessage.collectAsState()
    val isLoadingOlder by client.isLoadingOlder.collectAsState()
    val notifySettings by client.notifySettings.collectAsState()
    val notifyStatus by client.notifyStatus.collectAsState()
    val themeId by client.themeId.collectAsState()
    val appLang by client.appLang.collectAsState()
    val channelSortMode by client.channelSortMode.collectAsState()
    val channelCustomOrder by client.channelCustomOrder.collectAsState()
    val S = LocalStrings.current
    val fontScale by client.fontScale.collectAsState()
    val globalFilters by client.globalFilters.collectAsState()
    val channelFilters by client.channelFilters.collectAsState()
    val autoopEntries by client.autoopEntries.collectAsState()
    val scripts by client.scripts.collectAsState()
    val catalogScripts by client.catalogScripts.collectAsState()
    val catalogLoading by client.catalogLoading.collectAsState()
    val pendingInstalledScript by client.pendingInstalledScript.collectAsState()
    val logFiles by client.logFiles.collectAsState()
    val logArchives by client.logArchives.collectAsState()
    val logsTotalBytes by client.logsTotalBytes.collectAsState()
    val logSearchHits by client.logSearchHits.collectAsState()
    val nickMarks by client.nickMarks.collectAsState()
    val otrStates by client.otrStates.collectAsState()
    val otrInfoText by client.otrInfoText.collectAsState()
    val globalPreviewsEnabled by client.globalPreviewsEnabled.collectAsState()
    val channelPreviewsOverride by client.channelPreviewsOverride.collectAsState()
    val dccOffers by client.dccOffers.collectAsState()
    val dccFiles by client.dccFiles.collectAsState()
    val hapticSettings by client.hapticSettings.collectAsState()
    val pmHapticOverride by client.pmHapticOverride.collectAsState()
    val incomingAlert by client.incomingAlert.collectAsState()
    val haptics = LocalHapticFeedback.current
    LaunchedEffect(incomingAlert?.first) {
        val alertMsg = incomingAlert?.second ?: return@LaunchedEffect
        if (!hapticSettings.enabled) return@LaunchedEffect
        val key = "${alertMsg.network}|${alertMsg.target}".lowercase()
        val shouldBuzz = if (alertMsg.isPm) {
            pmHapticOverride[key] ?: hapticSettings.onPmMessage
        } else {
            alertMsg.isHighlight && hapticSettings.onHighlight
        }
        if (shouldBuzz) {
            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
        }
    }
    fun buzzLongPress() {
        if (hapticSettings.enabled && hapticSettings.onLongPress) {
            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
        }
    }
    fun buzzSend() {
        if (hapticSettings.enabled && hapticSettings.onSend) {
            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        }
    }
    fun buzzAction() {
        if (hapticSettings.enabled && hapticSettings.onAction) {
            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        }
    }
    fun buzzSwitch() {
        if (hapticSettings.enabled && hapticSettings.onSwitchChannel) {
            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        }
    }

    var showSettings by remember { mutableStateOf(!client.hasCredentials()) }
    var showAppMenu by remember { mutableStateOf(false) }
    var returnToAppMenu by remember { mutableStateOf(false) }
    var showNewDialog by remember { mutableStateOf(false) }
    var showNickSheet by remember { mutableStateOf(false) }
    var showNotifyDialog by remember { mutableStateOf(false) }
    var showChannelNotifyDialog by remember { mutableStateOf(false) }
    var showChannelSettingsDialog by remember { mutableStateOf(false) }
    var showAutoopDialog by remember { mutableStateOf(false) }
    var prefillAutoop by remember { mutableStateOf<Pair<String, String>?>(null) }
    var showScriptsDialog by remember { mutableStateOf(false) }
    var showLogsDialog by remember { mutableStateOf(false) }
    var showDccDialog by remember { mutableStateOf(false) }
    var showAboutDialog by remember { mutableStateOf(false) }
    var showHapticsDialog by remember { mutableStateOf(false) }
    var showLanguageDialog by remember { mutableStateOf(false) }
    var showSortDialog by remember { mutableStateOf(false) }
    var showMentionsDialog by remember { mutableStateOf(false) }
    var showMarksListDialog by remember { mutableStateOf(false) }
    val readMentionIds = remember { mutableStateMapOf<String, Set<Long>>() }
    var showFiltersDialog by remember { mutableStateOf(false) }
    var filterDialogChannel by remember { mutableStateOf<ChannelInfo?>(null) }
    var showThemeDialog by remember { mutableStateOf(false) }
    var showOtrDialog by remember { mutableStateOf(false) }
    var showCloseDialog by remember { mutableStateOf<ChannelInfo?>(null) }
    var drawerActionChannel by remember { mutableStateOf<ChannelInfo?>(null) }
    var selectedNickForMod by remember { mutableStateOf<NickItem?>(null) }
    var banDialogNick by remember { mutableStateOf<Pair<NickItem, Boolean>?>(null) }
    var kickDialogNick by remember { mutableStateOf<NickItem?>(null) }
    var ctcpDialogNick by remember { mutableStateOf<NickItem?>(null) }
    var markDialogTarget by remember { mutableStateOf<Triple<String, String, String>?>(null) } // network, channel, nick
    var whoisChannelAction by remember { mutableStateOf<Pair<String, String>?>(null) }
    var pendingDccTarget by remember { mutableStateOf<Pair<String, String>?>(null) }
    var inputField by remember { mutableStateOf(TextFieldValue("")) }
    val clipboardManager = LocalClipboardManager.current

    val drawerState = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()

    val dccFileLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        val tgt = pendingDccTarget
        pendingDccTarget = null
        if (uri != null && tgt != null) {
            client.uploadDccFile(tgt.first, tgt.second, uri)
        }
    }

    LaunchedEffect(toastMsg) {
        val m = toastMsg
        if (!m.isNullOrBlank()) {
            Toast.makeText(context, m, Toast.LENGTH_SHORT).show()
            client.clearToast()
        }
    }

    if (showSettings) {
        SettingsScreen(
            initialUrl = serverUrl,
            initialToken = token,
            lastError = lastError,
            onSave = { url, tok ->
                client.saveAndConnect(url, tok)
                showSettings = false
                if (returnToAppMenu) { returnToAppMenu = false; showAppMenu = true }
            },
            onCancel = if (client.hasCredentials()) ({
                showSettings = false
                if (returnToAppMenu) { returnToAppMenu = false; showAppMenu = true }
            }) else null
        )
        return
    }

    val sortedChannels = remember(channels, channelSortMode, channelCustomOrder) {
        sortChannelsList(channels, channelSortMode, channelCustomOrder)
    }
    val rawMessages = activeChannel?.let { allMessages[it.key].orEmpty() }.orEmpty()
    val activeEffectiveFilters = activeChannel?.let {
        channelFilters[it.key.lowercase()] ?: globalFilters
    } ?: globalFilters
    val currentMessages = remember(rawMessages, activeEffectiveFilters) {
        rawMessages.filter { shouldShowMessage(it, activeEffectiveFilters) }
    }
    val activeReadMentions = activeChannel?.key?.let { readMentionIds[it] }.orEmpty()
    val unreadMentions = remember(currentMessages, activeReadMentions, activeChannel?.isPm) {
        if (activeChannel?.isPm == true) emptyList()
        else currentMessages.filter {
            it.isHighlight && it.kind != "own" && it.kind != "own_action" && it.kind != "event" && !activeReadMentions.contains(it.id)
        }
    }
    val listState = rememberLazyListState()
    var olderBoundaryId by remember(activeChannel?.key) { mutableStateOf<Long?>(null) }
    var pendingOlderRestore by remember(activeChannel?.key) { mutableStateOf<Triple<Long, Int, Int>?>(null) }
    var prevChannelKey by remember { mutableStateOf<String?>(null) }
    var prevLastId by remember(activeChannel?.key) { mutableStateOf<Long?>(null) }
    var unseenWhileScrolledUp by remember(activeChannel?.key) { mutableStateOf(0) }

    val isAtBottom by remember {
        derivedStateOf {
            val info = listState.layoutInfo
            val total = info.totalItemsCount
            val lastVisible = info.visibleItemsInfo.lastOrNull()?.index ?: 0
            total == 0 || lastVisible >= total - 3
        }
    }

    LaunchedEffect(isAtBottom) {
        if (isAtBottom) unseenWhileScrolledUp = 0
    }

    LaunchedEffect(activeChannel?.key, currentMessages.firstOrNull()?.id, currentMessages.lastOrNull()?.id, currentMessages.size) {
        val curKey = activeChannel?.key
        val curLastId = currentMessages.lastOrNull()?.id
        val restore = pendingOlderRestore

        if (curKey != prevChannelKey) {
            prevChannelKey = curKey
            prevLastId = curLastId
            unseenWhileScrolledUp = 0
            if (currentMessages.isNotEmpty()) {
                listState.scrollToItem(currentMessages.size)
            }
            return@LaunchedEffect
        }

        if (restore != null && currentMessages.isNotEmpty()) {
            val (prevOldestId, prevIdx, prevOffset) = restore
            val newOldestPos = currentMessages.indexOfFirst { it.id == prevOldestId }
            if (newOldestPos > 0) {
                val targetIndex = (newOldestPos + 1 + (prevIdx - 1).coerceAtLeast(0))
                    .coerceIn(0, currentMessages.size)
                listState.scrollToItem(targetIndex, prevOffset)
                pendingOlderRestore = null
                prevLastId = curLastId
                return@LaunchedEffect
            }
        }

        if (prevLastId == null && curLastId != null && currentMessages.isNotEmpty()) {
            prevLastId = curLastId
            listState.scrollToItem(currentMessages.size)
            return@LaunchedEffect
        }

        if (curLastId != null && curLastId != prevLastId) {
            val lastMsg = currentMessages.last()
            val isOwn = lastMsg.kind == "own" || lastMsg.kind == "own_action"
            prevLastId = curLastId
            if (isAtBottom || isOwn) {
                listState.animateScrollToItem(currentMessages.size)
                unseenWhileScrolledUp = 0
            } else {
                unseenWhileScrolledUp += 1
            }
        }
    }

    fun handleSendInput() {
        val trimmed = inputField.text.trim()
        if (trimmed.isEmpty()) return
        buzzSend()
        val ch = activeChannel
        val dccMatch = Regex("""^/dcc\s+send(?:\s+(\S+))?$""", RegexOption.IGNORE_CASE).find(trimmed)
        if (dccMatch != null && ch != null) {
            val targetNick = dccMatch.groupValues[1].ifBlank { if (ch.isPm) ch.target else "" }
            if (targetNick.isNotBlank()) {
                pendingDccTarget = ch.network to targetNick
                dccFileLauncher.launch(arrayOf("*/*"))
                inputField = TextFieldValue("")
                return
            } else {
                Toast.makeText(context, "Podaj nick: /dcc send <nick>", Toast.LENGTH_SHORT).show()
                return
            }
        }
        client.sendMessage(inputField.text)
        inputField = TextFieldValue("")
    }

    @Composable
    fun MainChatScaffold(showMenuButton: Boolean) {
        Scaffold(
            containerColor = BgDark,
            topBar = {
                Surface(
                    color = SurfaceDark,
                    modifier = Modifier.fillMaxWidth().statusBarsPadding()
                ) {
                    if (isLandscape) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(44.dp)
                                    .padding(horizontal = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                if (showMenuButton) {
                                    IconButton(
                                        onClick = { scope.launch { drawerState.open() } },
                                        modifier = Modifier.size(36.dp)
                                    ) {
                                        Icon(Icons.Default.Menu, contentDescription = "Kanały", tint = TextPrimary, modifier = Modifier.size(18.dp))
                                    }
                                }
                                Box(
                                    modifier = Modifier
                                        .size(8.dp)
                                        .clip(CircleShape)
                                        .background(
                                            when {
                                                wsState == ConnectionState.CONNECTED && irssiConnected -> AccentGreen
                                                wsState == ConnectionState.CONNECTING -> HighlightBar
                                                else -> AccentRed
                                            }
                                        )
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = activeChannel?.target ?: "IrssiDroid",
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = TextPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                val landscapeTopic = when {
                                    wsState != ConnectionState.CONNECTED -> "Łączenie..."
                                    !irssiConnected -> "irssi offline"
                                    activeChannel?.topic?.isNotBlank() == true -> activeChannel!!.topic
                                    activeChannel?.isPm == true -> "PM"
                                    else -> ""
                                }
                                if (landscapeTopic.isNotBlank()) {
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        text = landscapeTopic,
                                        fontSize = 11.sp,
                                        color = TextMuted,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                } else {
                                    Spacer(Modifier.weight(1f))
                                }
                                if (activeChannel != null) {
                                    IconButton(onClick = { showChannelNotifyDialog = true }, modifier = Modifier.size(34.dp)) {
                                        Icon(
                                            Icons.Default.Notifications,
                                            contentDescription = "Powiadomienia kanału",
                                            tint = when (activeChannel!!.notifyMode) {
                                                "mute" -> AccentRed
                                                "all" -> AccentGreen
                                                "mentions" -> HighlightBar
                                                else -> TextMuted
                                            },
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                                if (activeChannel != null && activeChannel!!.isPm) {
                                    val otrKey = "${activeChannel!!.network.lowercase()}|${activeChannel!!.target.lowercase()}"
                                    val otrState = otrStates[otrKey] ?: "off"
                                    IconButton(onClick = { showOtrDialog = true }, modifier = Modifier.size(34.dp)) {
                                        if (otrState == "off") {
                                            Icon(painter = painterResource(R.drawable.ic_lock_open), contentDescription = "OTR", tint = TextMuted, modifier = Modifier.size(18.dp))
                                        } else {
                                            Icon(Icons.Default.Lock, contentDescription = "OTR", tint = if (otrState == "encrypted") AccentGreen else HighlightBar, modifier = Modifier.size(18.dp))
                                        }
                                    }
                                }
                                if (activeChannel != null && !activeChannel!!.isPm) {
                                    IconButton(onClick = { client.requestNames(); showNickSheet = true }, modifier = Modifier.size(34.dp)) {
                                        Icon(Icons.Default.Person, contentDescription = "Użytkownicy", tint = TextPrimary, modifier = Modifier.size(18.dp))
                                    }
                                    IconButton(onClick = { client.requestChannelInfo(); showChannelSettingsDialog = true }, modifier = Modifier.size(34.dp)) {
                                        Icon(Icons.Default.Settings, contentDescription = "Ustawienia kanału", tint = TextMuted, modifier = Modifier.size(18.dp))
                                    }
                                }
                                if (activeChannel != null) {
                                    IconButton(onClick = { showCloseDialog = activeChannel }, modifier = Modifier.size(34.dp)) {
                                        Icon(Icons.Default.Close, contentDescription = "Zamknij okno", tint = TextMuted, modifier = Modifier.size(18.dp))
                                    }
                                }
                                IconButton(onClick = { client.connect() }, modifier = Modifier.size(34.dp)) {
                                    Icon(Icons.Default.Refresh, contentDescription = "Odśwież", tint = TextMuted, modifier = Modifier.size(18.dp))
                                }
                            }
                            HorizontalDivider(color = SurfaceElevated)
                        }
                    } else {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            // Row 1: menu + full-width channel/PM name and topic
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 4.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                IconButton(onClick = { scope.launch { drawerState.open() } }) {
                                    Icon(Icons.Default.Menu, contentDescription = "Kanały", tint = TextPrimary)
                                }
                                Column(
                                    modifier = Modifier
                                        .weight(1f)
                                        .padding(end = 12.dp)
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Box(
                                            modifier = Modifier
                                                .size(8.dp)
                                                .clip(CircleShape)
                                                .background(
                                                    when {
                                                        wsState == ConnectionState.CONNECTED && irssiConnected -> AccentGreen
                                                        wsState == ConnectionState.CONNECTING -> HighlightBar
                                                        else -> AccentRed
                                                    }
                                                )
                                        )
                                        Spacer(Modifier.width(8.dp))
                                        Text(
                                            text = activeChannel?.target ?: "IrssiDroid",
                                            fontSize = 18.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = TextPrimary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f, fill = false)
                                        )
                                        if (activeChannel?.network?.isNotBlank() == true) {
                                            Spacer(Modifier.width(8.dp))
                                            Text(
                                                text = activeChannel!!.network,
                                                fontSize = 11.sp,
                                                color = TextMuted
                                            )
                                        }
                                    }
                                    val subtitle = when {
                                        wsState != ConnectionState.CONNECTED -> "Łączenie z serwerem..."
                                        !irssiConnected -> "Brak połączenia z irssi"
                                        activeChannel?.topic?.isNotBlank() == true -> activeChannel!!.topic
                                        activeChannel?.isPm == true -> "Wiadomość prywatna"
                                        activeChannel != null -> ""
                                        else -> "Wybierz kanał z menu"
                                    }
                                    if (subtitle.isNotBlank()) {
                                        Text(
                                            text = subtitle,
                                            fontSize = 12.sp,
                                            lineHeight = 16.sp,
                                            color = TextMuted,
                                            maxLines = 3,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }

                            // Row 2: compact full-width action toolbar
                            HorizontalDivider(color = SurfaceElevated)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(42.dp)
                                    .padding(horizontal = 8.dp),
                                horizontalArrangement = Arrangement.SpaceEvenly,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                if (activeChannel != null) {
                                    IconButton(
                                        onClick = { showChannelNotifyDialog = true },
                                        modifier = Modifier.size(40.dp)
                                    ) {
                                        Icon(
                                            Icons.Default.Notifications,
                                            contentDescription = "Powiadomienia kanału",
                                            tint = when (activeChannel!!.notifyMode) {
                                                "mute" -> AccentRed
                                                "all" -> AccentGreen
                                                "mentions" -> HighlightBar
                                                else -> TextMuted
                                            },
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                }
                                if (activeChannel != null && activeChannel!!.isPm) {
                                    val otrKey = "${activeChannel!!.network.lowercase()}|${activeChannel!!.target.lowercase()}"
                                    val otrState = otrStates[otrKey] ?: "off"
                                    IconButton(
                                        onClick = { showOtrDialog = true },
                                        modifier = Modifier.size(40.dp)
                                    ) {
                                        if (otrState == "off") {
                                            Icon(
                                                painter = painterResource(R.drawable.ic_lock_open),
                                                contentDescription = "OTR wyłączone (otwarta kłódka)",
                                                tint = TextMuted,
                                                modifier = Modifier.size(20.dp)
                                            )
                                        } else {
                                            Icon(
                                                Icons.Default.Lock,
                                                contentDescription = "OTR aktywne (zamknięta kłódka)",
                                                tint = if (otrState == "encrypted") AccentGreen else HighlightBar,
                                                modifier = Modifier.size(20.dp)
                                            )
                                        }
                                    }
                                }
                                if (activeChannel != null && !activeChannel!!.isPm) {
                                    IconButton(
                                        onClick = {
                                            client.requestNames()
                                            showNickSheet = true
                                        },
                                        modifier = Modifier.size(40.dp)
                                    ) {
                                        Icon(
                                            Icons.Default.Person,
                                            contentDescription = "Użytkownicy",
                                            tint = TextPrimary,
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                    IconButton(
                                        onClick = {
                                            client.requestChannelInfo()
                                            showChannelSettingsDialog = true
                                        },
                                        modifier = Modifier.size(40.dp)
                                    ) {
                                        Icon(
                                            Icons.Default.Settings,
                                            contentDescription = "Ustawienia kanału",
                                            tint = TextMuted,
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                }
                                if (activeChannel != null) {
                                    IconButton(
                                        onClick = { showCloseDialog = activeChannel },
                                        modifier = Modifier.size(40.dp)
                                    ) {
                                        Icon(
                                            Icons.Default.Close,
                                            contentDescription = "Zamknij okno",
                                            tint = TextMuted,
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                }
                                IconButton(
                                    onClick = { client.connect() },
                                    modifier = Modifier.size(40.dp)
                                ) {
                                    Icon(
                                        Icons.Default.Refresh,
                                        contentDescription = "Odśwież",
                                        tint = TextMuted,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                            HorizontalDivider(color = SurfaceElevated)
                        }
                    }
                }
            },
            bottomBar = {
                Surface(
                    color = SurfaceDark,
                    modifier = Modifier.imePadding().navigationBarsPadding()
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        // Dynamic /command suggestions above input
                        val ch = activeChannel
                        val curText = inputField.text
                        val cmdSuggestions = remember(curText, ch?.isPm, scripts) {
                            if (ch != null && curText.startsWith("/") && !curText.contains(" ")) {
                                val basePool = if (ch.isPm) PmCommands else ChannelCommands
                                val seen = basePool.map { it.first.lowercase() }.toMutableSet()
                                val scriptPool = buildList {
                                    scripts.filter { it.loaded }.forEach { s ->
                                        s.commands.forEach { rawCmd ->
                                            val cmd = if (rawCmd.startsWith("/")) rawCmd else "/$rawCmd"
                                            val key = cmd.lowercase()
                                            if (seen.add(key)) {
                                                add(cmd to "skrypt: ${s.name}")
                                            }
                                        }
                                    }
                                }.sortedBy { it.first.lowercase() }
                                val pool = basePool + scriptPool
                                val q = curText.lowercase()
                                pool.filter { it.first.lowercase().startsWith(q) }
                            } else {
                                emptyList()
                            }
                        }

                        // Dynamic first-word nick autocomplete on channels
                        val nickSuggestions = remember(curText, ch?.isPm, nicklist) {
                            if (ch != null && !ch.isPm && curText.isNotEmpty() && !curText.startsWith("/") && !curText.contains(" ")) {
                                val q = curText.lowercase()
                                nicklist
                                    .filter { it.nick.lowercase().startsWith(q) && !it.nick.equals(ch.ownNick, ignoreCase = true) }
                                    .sortedBy { it.nick.lowercase() }
                            } else {
                                emptyList()
                            }
                        }

                        if (cmdSuggestions.isNotEmpty()) {
                            HorizontalDivider(color = SurfaceElevated)
                            LazyColumn(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(max = 260.dp)
                                    .background(SurfaceDark)
                            ) {
                                items(cmdSuggestions, key = { it.first }) { (cmd, desc) ->
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable {
                                                val newText = "$cmd "
                                                inputField = TextFieldValue(
                                                    text = newText,
                                                    selection = TextRange(newText.length)
                                                )
                                            }
                                            .padding(horizontal = 14.dp, vertical = 9.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            cmd,
                                            color = AccentBlue,
                                            fontFamily = FontFamily.Monospace,
                                            fontWeight = FontWeight.SemiBold,
                                            fontSize = 13.sp,
                                            modifier = Modifier.width(110.dp)
                                        )
                                        Text(
                                            desc,
                                            color = TextMuted,
                                            fontSize = 12.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                        } else if (nickSuggestions.isNotEmpty()) {
                            HorizontalDivider(color = SurfaceElevated)
                            LazyColumn(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(max = 220.dp)
                                    .background(SurfaceDark)
                            ) {
                                items(nickSuggestions, key = { it.nick }) { item ->
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable {
                                                val newText = "${item.nick}: "
                                                inputField = TextFieldValue(
                                                    text = newText,
                                                    selection = TextRange(newText.length)
                                                )
                                            }
                                            .padding(horizontal = 14.dp, vertical = 9.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = item.prefix.ifEmpty { " " },
                                            color = roleColor(item),
                                            fontFamily = FontFamily.Monospace,
                                            fontWeight = FontWeight.Bold,
                                            modifier = Modifier.width(16.dp)
                                        )
                                        Text(
                                            text = item.nick,
                                            color = roleColor(item),
                                            fontSize = 14.sp,
                                            fontWeight = FontWeight.Medium
                                        )
                                    }
                                }
                            }
                        }

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 10.dp, vertical = if (isLandscape) 4.dp else 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            OutlinedTextField(
                                value = inputField,
                                onValueChange = { inputField = it },
                                placeholder = {
                                    Text(
                                        if (activeChannel != null) "Napisz na ${activeChannel!!.target} lub /komenda"
                                        else "Wybierz kanał...",
                                        fontSize = 14.sp,
                                        color = TextMuted
                                    )
                                },
                                enabled = activeChannel != null,
                                modifier = Modifier.weight(1f),
                                maxLines = if (isLandscape) 2 else 4,
                                shape = RoundedCornerShape(14.dp),
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedBorderColor = AccentBlue,
                                    unfocusedBorderColor = SurfaceElevated,
                                    focusedContainerColor = BgDark,
                                    unfocusedContainerColor = BgDark,
                                    focusedTextColor = TextPrimary,
                                    unfocusedTextColor = TextPrimary
                                ),
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                                keyboardActions = KeyboardActions(onSend = { handleSendInput() })
                            )
                            Spacer(Modifier.width(8.dp))
                            FilledIconButton(
                                onClick = { handleSendInput() },
                                enabled = activeChannel != null && inputField.text.isNotBlank(),
                                colors = IconButtonDefaults.filledIconButtonColors(
                                    containerColor = AccentBlue,
                                    contentColor = BgDark
                                )
                            ) {
                                Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Wyślij")
                            }
                        }
                    }
                }
            }
        ) { padding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .background(BgDark)
            ) {
                val curCh = activeChannel
                AnimatedVisibility(
                    visible = curCh != null && !curCh.isPm && !curCh.joined && irssiConnected,
                    enter = fadeIn(tween(150)) + slideInVertically(tween(150)) { -it / 2 },
                    exit = fadeOut(tween(120)) + slideOutVertically(tween(120)) { -it / 2 }
                ) {
                    if (curCh != null) {
                        Column {
                            Surface(
                                color = HighlightBar.copy(alpha = 0.16f),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = S.notOnChannel(curCh.target),
                                        color = HighlightBar,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Medium,
                                        modifier = Modifier.weight(1f)
                                    )
                                    TextButton(
                                        onClick = {
                                            buzzAction()
                                            client.joinChannel(curCh.network, curCh.target)
                                        },
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp)
                                    ) {
                                        Text(S.join, color = AccentGreen, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                    }
                                }
                            }
                            HorizontalDivider(color = HighlightBar.copy(alpha = 0.35f))
                        }
                    }
                }
                AnimatedVisibility(
                    visible = dccOffers.isNotEmpty(),
                    enter = fadeIn(tween(150)) + slideInVertically(tween(150)) { -it / 2 },
                    exit = fadeOut(tween(120)) + slideOutVertically(tween(120)) { -it / 2 }
                ) {
                    dccOffers.firstOrNull()?.let { offer ->
                        Column {
                            Surface(
                                color = AccentBlue.copy(alpha = 0.14f),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(
                                        text = S.dccFrom(offer.nick, truncateMiddle(offer.file, 32), formatBytes(offer.size)),
                                        color = TextPrimary,
                                        fontSize = 11.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    TextButton(
                                        onClick = {
                                            buzzAction()
                                            client.acceptDccOffer(offer)
                                        },
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                                    ) {
                                        Text(S.accept, color = AccentGreen, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                    }
                                    TextButton(
                                        onClick = {
                                            buzzAction()
                                            client.rejectDccOffer(offer)
                                        },
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                                    ) {
                                        Text(S.reject, color = AccentRed, fontSize = 11.sp)
                                    }
                                }
                            }
                            HorizontalDivider(color = AccentBlue.copy(alpha = 0.35f))
                        }
                    }
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .pointerInput(Unit) {
                        detectTapGestures(
                            onDoubleTap = {
                                if (client.fontScale.value != 1.0f) {
                                    client.setFontScale(1.0f)
                                    Toast.makeText(context, "Rozmiar czcionki: domyślny (100%)", Toast.LENGTH_SHORT).show()
                                }
                            }
                        )
                    }
                    .pointerInput(Unit) {
                        awaitEachGesture {
                            awaitFirstDown(requireUnconsumed = false)
                            do {
                                val event = awaitPointerEvent()
                                val pressedCount = event.changes.count { it.pressed }
                                if (pressedCount >= 2) {
                                    val zoom = event.calculateZoom()
                                    if (zoom != 1.0f) {
                                        client.setFontScale(client.fontScale.value * zoom)
                                        event.changes.forEach { it.consume() }
                                    }
                                }
                            } while (event.changes.any { it.pressed })
                        }
                    }
            ) {
                if (activeChannel == null) {
                    Column(
                        modifier = Modifier.align(Alignment.Center).padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(S.noActiveChannel, color = TextPrimary, fontSize = 18.sp, fontWeight = FontWeight.Medium)
                        Spacer(Modifier.height(8.dp))
                        Text(
                            S.noActiveChannelDesc,
                            color = TextMuted,
                            fontSize = 13.sp
                        )
                        Spacer(Modifier.height(16.dp))
                        Button(onClick = { scope.launch { drawerState.open() } }) {
                            Text(S.showChannels)
                        }
                    }
                } else {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(vertical = 8.dp)
                    ) {
                        if (currentMessages.isNotEmpty()) {
                            item(key = "load_older") {
                                Box(
                                    modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    TextButton(
                                        enabled = !isLoadingOlder,
                                        onClick = {
                                            val oldestId = currentMessages.first().id
                                            olderBoundaryId = oldestId
                                            pendingOlderRestore = Triple(
                                                oldestId,
                                                listState.firstVisibleItemIndex,
                                                listState.firstVisibleItemScrollOffset
                                            )
                                            client.loadMessages(activeChannel!!, beforeId = oldestId, limit = 100)
                                        }
                                    ) {
                                        Text(
                                            if (isLoadingOlder) S.loading else S.loadOlder,
                                            color = AccentBlue,
                                            fontSize = 12.sp
                                        )
                                    }
                                }
                            }
                        }

                        items(currentMessages, key = { it.id }) { msg ->
                            if (olderBoundaryId != null && msg.id == olderBoundaryId) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    HorizontalDivider(
                                        color = AccentBlue.copy(alpha = 0.45f),
                                        modifier = Modifier.weight(1f)
                                    )
                                    Text(
                                        text = S.olderDivider,
                                        color = AccentBlue.copy(alpha = 0.8f),
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Medium
                                    )
                                    HorizontalDivider(
                                        color = AccentBlue.copy(alpha = 0.45f),
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                            }
                            val nickItem = nicklist.find { it.nick.equals(msg.nick, ignoreCase = true) }
                            val mark = findMarkFor(nickMarks, msg.network, msg.target, msg.nick)
                            val showPreviews = activeChannel?.let {
                                channelPreviewsOverride[it.key.lowercase()] ?: globalPreviewsEnabled
                            } ?: globalPreviewsEnabled
                            MessageRow(
                                msg = msg,
                                nickItem = nickItem,
                                mark = mark,
                                fontScale = fontScale,
                                previewsEnabled = showPreviews && msg.kind != "event",
                                previewUrlProvider = { raw -> client.previewUrlFor(raw) },
                                onNickClick = { clickedNick ->
                                    val ch = activeChannel
                                    if (ch != null && !ch.isPm && !clickedNick.equals(ch.ownNick, ignoreCase = true) && clickedNick != "*") {
                                        val found = nicklist.find { it.nick.equals(clickedNick, ignoreCase = true) }
                                        selectedNickForMod = found ?: NickItem(
                                            nick = clickedNick,
                                            host = "",
                                            prefix = "",
                                            op = false,
                                            halfop = false,
                                            voice = false
                                        )
                                    }
                                }
                            )
                        }
                    }
                    androidx.compose.animation.AnimatedVisibility(
                        visible = activeChannel != null && !activeChannel!!.isPm && unreadMentions.isNotEmpty(),
                        enter = fadeIn(tween(150)) + slideInVertically(tween(150)) { it / 2 },
                        exit = fadeOut(tween(120)) + slideOutVertically(tween(120)) { it / 2 },
                        modifier = Modifier.align(Alignment.BottomStart).padding(12.dp)
                    ) {
                        Surface(
                            color = SurfaceElevated,
                            shape = RoundedCornerShape(16.dp),
                            tonalElevation = 2.dp,
                            shadowElevation = 4.dp,
                            modifier = Modifier.combinedClickable(
                                onClick = {
                                    buzzAction()
                                    val ch = activeChannel ?: return@combinedClickable
                                    val next = unreadMentions.firstOrNull() ?: return@combinedClickable
                                    val idx = currentMessages.indexOfFirst { it.id == next.id }
                                    if (idx >= 0) {
                                        scope.launch { listState.animateScrollToItem(idx + 1) }
                                    }
                                    readMentionIds[ch.key] = (readMentionIds[ch.key].orEmpty()) + next.id
                                },
                                onLongClick = {
                                    buzzLongPress()
                                    showMentionsDialog = true
                                }
                            )
                        ) {
                            Text(
                                text = S.mentionPill(unreadMentions.size),
                                color = HighlightBar,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                            )
                        }
                    }
                    androidx.compose.animation.AnimatedVisibility(
                        visible = !isAtBottom && currentMessages.size > 15,
                        enter = fadeIn(tween(150)) + slideInVertically(tween(150)) { it / 2 },
                        exit = fadeOut(tween(120)) + slideOutVertically(tween(120)) { it / 2 },
                        modifier = Modifier.align(Alignment.BottomEnd).padding(12.dp)
                    ) {
                        Surface(
                            color = SurfaceElevated,
                            shape = RoundedCornerShape(16.dp),
                            tonalElevation = 2.dp,
                            shadowElevation = 4.dp,
                            modifier = Modifier.clickable {
                                buzzAction()
                                unseenWhileScrolledUp = 0
                                scope.launch {
                                    if (currentMessages.isNotEmpty()) {
                                        listState.animateScrollToItem(currentMessages.size)
                                    }
                                }
                            }
                        ) {
                            Text(
                                text = if (unseenWhileScrolledUp > 0) S.jumpNew(unseenWhileScrolledUp) else S.jumpBottom,
                                color = if (unseenWhileScrolledUp > 0) AccentGreen else AccentBlue,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                            )
                        }
                    }
                }
                }
            }
        }
    }

    if (isLandscape) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .background(SurfaceDark)
                .statusBarsPadding()
                .navigationBarsPadding()
                .displayCutoutPadding()
        ) {
            Surface(
                color = SurfaceDark,
                modifier = Modifier.width(210.dp).fillMaxHeight()
            ) {
                ChannelDrawerContent(
                    wsState = wsState,
                    irssiConnected = irssiConnected,
                    channels = sortedChannels,
                    activeChannel = activeChannel,
                    compact = true,
                    onSelect = { ch ->
                        buzzSwitch()
                        client.selectChannel(ch)
                    },
                    onLongPress = { ch ->
                        buzzLongPress()
                        drawerActionChannel = ch
                    },
                    onNew = { showNewDialog = true },
                    onSort = {
                        returnToAppMenu = false
                        showSortDialog = true
                    },
                    onOpenMenu = { showAppMenu = true },
                    onReconnect = { client.connect() }
                )
            }
            Box(modifier = Modifier.width(1.dp).fillMaxHeight().background(SurfaceElevated))
            Box(modifier = Modifier.weight(1f).fillMaxHeight().background(BgDark)) {
                MainChatScaffold(showMenuButton = false)
            }
        }
    } else {
        ModalNavigationDrawer(
            drawerState = drawerState,
            drawerContent = {
                ModalDrawerSheet(
                    drawerContainerColor = SurfaceDark,
                    modifier = Modifier.width(300.dp)
                ) {
                    ChannelDrawerContent(
                        wsState = wsState,
                        irssiConnected = irssiConnected,
                        channels = sortedChannels,
                        activeChannel = activeChannel,
                        compact = false,
                        onSelect = { ch ->
                            buzzSwitch()
                            client.selectChannel(ch)
                            scope.launch { drawerState.close() }
                        },
                        onLongPress = { ch ->
                            buzzLongPress()
                            drawerActionChannel = ch
                        },
                        onNew = { showNewDialog = true },
                        onSort = {
                            scope.launch { drawerState.close() }
                            returnToAppMenu = false
                            showSortDialog = true
                        },
                        onOpenMenu = {
                            scope.launch { drawerState.close() }
                            showAppMenu = true
                        },
                        onReconnect = { client.connect() }
                    )
                }
            }
        ) {
            MainChatScaffold(showMenuButton = true)
        }
    }

    // --- Dialogs & Sheets ---

    if (showAppMenu) {
        Dialog(
            onDismissRequest = { showAppMenu = false },
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            val menuMaxH = (LocalConfiguration.current.screenHeightDp - (if (isLandscape) 100 else 130)).coerceAtLeast(220).dp
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = SurfaceDark,
                tonalElevation = 0.dp,
                modifier = Modifier
                    .fillMaxWidth(0.9f)
                    .navigationBarsPadding()
                    .padding(vertical = 8.dp)
            ) {
                Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
                    Text(
                        S.settingsTitle,
                        color = AccentBlue,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)
                    )
                    HorizontalDivider(color = SurfaceElevated, modifier = Modifier.padding(top = 6.dp, bottom = 4.dp))
                    Column(
                        modifier = Modifier
                            .heightIn(max = menuMaxH)
                            .verticalScroll(rememberScrollState())
                    ) {
                        Text(
                            S.secNotifyAndLook,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            color = TextMuted,
                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                        )
                        MenuActionRow(S.menuNotifications, color = HighlightBar, compact = true) {
                            showAppMenu = false
                            returnToAppMenu = true
                            client.fetchNotifySettings()
                            showNotifyDialog = true
                        }
                        MenuActionRow(S.menuColorsAlerts, color = AccentGreen, compact = true) {
                            showAppMenu = false
                            returnToAppMenu = true
                            client.fetchMarks()
                            showMarksListDialog = true
                        }
                        MenuActionRow(S.menuFilters, compact = true) {
                            showAppMenu = false
                            returnToAppMenu = true
                            filterDialogChannel = null
                            showFiltersDialog = true
                        }
                        MenuActionRow(S.menuTheme, compact = true) {
                            showAppMenu = false
                            returnToAppMenu = true
                            showThemeDialog = true
                        }
                        MenuActionRow(S.menuLanguage, compact = true) {
                            showAppMenu = false
                            returnToAppMenu = true
                            showLanguageDialog = true
                        }
                        MenuActionRow(S.menuHaptics, compact = true) {
                            showAppMenu = false
                            returnToAppMenu = true
                            showHapticsDialog = true
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { client.setGlobalPreviewsEnabled(!globalPreviewsEnabled) }
                                .padding(horizontal = 4.dp, vertical = 1.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                S.menuPreviews,
                                color = TextPrimary,
                                fontSize = 14.sp,
                                modifier = Modifier.weight(1f).padding(end = 8.dp)
                            )
                            Switch(
                                checked = globalPreviewsEnabled,
                                onCheckedChange = { client.setGlobalPreviewsEnabled(it) }
                            )
                        }
                        HorizontalDivider(color = SurfaceElevated, modifier = Modifier.padding(vertical = 4.dp))
                        Text(
                            S.secIrssi,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            color = TextMuted,
                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                        )
                        MenuActionRow(S.menuAutoop, compact = true) {
                            showAppMenu = false
                            returnToAppMenu = true
                            client.fetchAutoop()
                            showAutoopDialog = true
                        }
                        MenuActionRow(S.menuScripts, compact = true) {
                            showAppMenu = false
                            returnToAppMenu = true
                            client.fetchScripts()
                            showScriptsDialog = true
                        }
                        MenuActionRow(S.menuLogs, compact = true) {
                            showAppMenu = false
                            returnToAppMenu = true
                            client.fetchLogs()
                            showLogsDialog = true
                        }
                        MenuActionRow("${S.menuDccFiles}${if (dccOffers.isNotEmpty()) " (${dccOffers.size})" else ""}", color = if (dccOffers.isNotEmpty()) AccentGreen else TextPrimary, compact = true) {
                            showAppMenu = false
                            returnToAppMenu = true
                            client.fetchDccFiles()
                            showDccDialog = true
                        }
                        HorizontalDivider(color = SurfaceElevated, modifier = Modifier.padding(vertical = 4.dp))
                        Text(
                            S.secConnection,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            color = TextMuted,
                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                        )
                        MenuActionRow(S.menuServerToken, compact = true) {
                            showAppMenu = false
                            returnToAppMenu = true
                            showSettings = true
                        }
                        MenuActionRow(S.menuAbout, compact = true) {
                            showAppMenu = false
                            returnToAppMenu = true
                            showAboutDialog = true
                        }
                        MenuActionRow(S.menuExit, color = AccentRed, compact = true) {
                            showAppMenu = false
                            onExitApp()
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
                        horizontalArrangement = Arrangement.End
                    ) {
                        TextButton(
                            onClick = { showAppMenu = false },
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 2.dp)
                        ) { Text(S.close) }
                    }
                }
            }
        }
    }

    drawerActionChannel?.let { ch ->
        DrawerContextDialog(
            channel = ch,
            onDismiss = { drawerActionChannel = null },
            onWhois = {
                drawerActionChannel = null
                client.requestWhois(ch.network, ch.target)
            },
            onNickMarks = {
                drawerActionChannel = null
                markDialogTarget = Triple(ch.network, "", ch.target)
            },
            onMarkRead = {
                drawerActionChannel = null
                client.markRead(ch)
            },
            onToggleMute = {
                drawerActionChannel = null
                val nextMode = if (ch.notifyMode == "mute") "default" else "mute"
                client.setChannelNotifyMode(ch, nextMode)
            },
            onFilters = {
                drawerActionChannel = null
                filterDialogChannel = ch
                showFiltersDialog = true
            },
            onToggleIgnore = {
                drawerActionChannel = null
                client.setIgnore(ch.target, !ch.ignored)
            },
            onDccSend = {
                drawerActionChannel = null
                scope.launch { drawerState.close() }
                pendingDccTarget = ch.network to ch.target
                dccFileLauncher.launch(arrayOf("*/*"))
            },
            onChannelSettings = {
                drawerActionChannel = null
                client.selectChannel(ch)
                client.requestChannelInfo(ch)
                scope.launch { drawerState.close() }
                showChannelSettingsDialog = true
            },
            onShowUsers = {
                drawerActionChannel = null
                client.selectChannel(ch)
                client.requestNames(ch)
                scope.launch { drawerState.close() }
                showNickSheet = true
            },
            onTogglePin = {
                drawerActionChannel = null
                client.setPinned(ch, !ch.pinned)
            },
            onMoveUp = {
                val grp = when {
                    ch.pinned -> sortedChannels.filter { it.pinned }
                    ch.isPm -> sortedChannels.filter { !it.pinned && it.isPm }
                    else -> sortedChannels.filter { !it.pinned && !it.isPm }
                }
                client.moveChannelInGroup(ch, -1, grp)
                drawerActionChannel = null
            },
            onMoveDown = {
                val grp = when {
                    ch.pinned -> sortedChannels.filter { it.pinned }
                    ch.isPm -> sortedChannels.filter { !it.pinned && it.isPm }
                    else -> sortedChannels.filter { !it.pinned && !it.isPm }
                }
                client.moveChannelInGroup(ch, 1, grp)
                drawerActionChannel = null
            },
            onClearHistory = {
                drawerActionChannel = null
                client.clearHistory(ch)
            },
            onClose = {
                drawerActionChannel = null
                showCloseDialog = ch
            }
        )
    }

    if (showNotifyDialog) {
        NotificationSettingsDialog(
            initial = notifySettings,
            statusMessage = notifyStatus,
            onDismiss = {
                showNotifyDialog = false
                if (returnToAppMenu) { returnToAppMenu = false; showAppMenu = true }
            },
            onSave = { client.saveNotifySettings(it) },
            onTest = { client.sendTestNotification() }
        )
    }

    if (showChannelNotifyDialog && activeChannel != null) {
        ChannelNotifyDialog(
            channel = activeChannel!!,
            previewOverride = channelPreviewsOverride[activeChannel!!.key.lowercase()],
            globalPreviewsEnabled = globalPreviewsEnabled,
            pmHapticOverride = pmHapticOverride[activeChannel!!.key.lowercase()],
            globalPmHapticEnabled = hapticSettings.enabled && hapticSettings.onPmMessage,
            onDismiss = { showChannelNotifyDialog = false },
            onSelectMode = { mode ->
                client.setChannelNotifyMode(activeChannel!!, mode)
                showChannelNotifyDialog = false
            },
            onSelectPreview = { v ->
                client.setChannelPreviewsOverride(activeChannel!!.key, v)
            },
            onSelectPmHaptic = { v ->
                client.setPmHapticOverride(activeChannel!!.key, v)
            }
        )
    }

    if (showChannelSettingsDialog && activeChannel != null && !activeChannel!!.isPm) {
        val ch = activeChannel!!
        val hasOverride = channelFilters.containsKey(ch.key.lowercase())
        val initialFilters = channelFilters[ch.key.lowercase()] ?: globalFilters
        ChannelSettingsDialog(
            channel = ch,
            info = channelModeInfo,
            initialFilters = initialFilters,
            hasCustomFilterOverride = hasOverride,
            onDismiss = { showChannelSettingsDialog = false },
            onToggleMode = { flag, enable ->
                client.setChannelMode(ch.network, ch.target, (if (enable) "+" else "-") + flag)
            },
            onSetParamMode = { mode ->
                client.setChannelMode(ch.network, ch.target, mode)
            },
            onSetTopic = { topic ->
                client.setChannelTopic(ch.network, ch.target, topic)
            },
            onSaveFilters = { f ->
                client.setChannelFilters(ch.key, f)
                Toast.makeText(context, "Zapisano filtry dla ${ch.target}", Toast.LENGTH_SHORT).show()
            },
            onResetFilters = {
                client.clearChannelFilters(ch.key)
                Toast.makeText(context, "Przywrócono filtry globalne", Toast.LENGTH_SHORT).show()
            },
            onRefresh = { client.requestChannelInfo(ch) }
        )
    }

    showCloseDialog?.let { target ->
        AlertDialog(
            onDismissRequest = { showCloseDialog = null },
            containerColor = SurfaceDark,
            title = {
                Text(
                    if (target.isPm) S.closePmTitle(target.target)
                    else S.closeChanTitle(target.target),
                    color = TextPrimary,
                    fontSize = 18.sp
                )
            },
            text = {
                Text(
                    if (target.isPm) S.closePmBody
                    else S.closeChanBody,
                    color = TextMuted,
                    fontSize = 13.sp
                )
            },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = AccentRed, contentColor = Color.White),
                    onClick = {
                        client.closeWindow(target)
                        showCloseDialog = null
                    }
                ) {
                    Text(if (target.isPm) S.closePmBtn else S.closeChanBtn)
                }
            },
            dismissButton = {
                TextButton(onClick = { showCloseDialog = null }) {
                    Text(S.cancel)
                }
            }
        )
    }

    if (showNewDialog) {
        NewTargetDialog(
            defaultNetwork = activeChannel?.network ?: servers.firstOrNull()?.tag ?: "",
            onDismiss = { showNewDialog = false },
            onJoin = { net, ch ->
                client.joinChannel(net, ch)
                showNewDialog = false
            },
            onQuery = { net, nick ->
                client.openQuery(net, nick, switchImmediately = true)
                showNewDialog = false
            }
        )
    }

    if (showNickSheet && activeChannel != null) {
        val ch = activeChannel!!
        var nickSearch by remember(ch.key) { mutableStateOf("") }
        val filteredNicks = remember(nicklist, nickSearch) {
            val q = nickSearch.trim().lowercase()
            if (q.isEmpty()) nicklist else nicklist.filter { it.nick.lowercase().contains(q) }
        }
        ModalBottomSheet(
            onDismissRequest = { showNickSheet = false },
            containerColor = SurfaceDark
        ) {
            Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
                Text(
                    S.usersOn(ch.target, filteredNicks.size, nicklist.size),
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 16.sp,
                    color = TextPrimary
                )
                Text(
                    S.usersHint,
                    fontSize = 11.sp,
                    color = TextMuted
                )
                if (nicklist.size > 12) {
                    Spacer(Modifier.height(6.dp))
                    OutlinedTextField(
                        value = nickSearch,
                        onValueChange = { nickSearch = it },
                        placeholder = { Text(S.searchNick, fontSize = 13.sp) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                Spacer(Modifier.height(8.dp))
                LazyColumn(modifier = Modifier.heightIn(max = DialogMaxHeight)) {
                    items(filteredNicks, key = { it.nick }) { n ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .combinedClickable(
                                    onClick = {
                                        showNickSheet = false
                                        client.openQuery(ch.network, n.nick, switchImmediately = true)
                                    },
                                    onLongClick = {
                                        buzzLongPress()
                                        selectedNickForMod = n
                                    }
                                )
                                .padding(vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = n.prefix.ifEmpty { " " },
                                color = roleColor(n),
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.width(18.dp)
                            )
                            Text(
                                text = n.nick,
                                color = roleColor(n),
                                fontSize = 15.sp,
                                modifier = Modifier.weight(1f)
                            )
                            if (n.ignored) {
                                Text("ignorowany", fontSize = 10.sp, color = AccentRed)
                            }
                        }
                    }
                }
                Spacer(Modifier.height(16.dp))
            }
        }
    }

    selectedNickForMod?.let { n ->
        val ch = activeChannel
        if (ch != null) {
            AlertDialog(
                onDismissRequest = { selectedNickForMod = null },
                containerColor = SurfaceDark,
                title = {
                    Column {
                        Text(n.nick, color = nickColor(n.nick))
                        if (n.host.isNotBlank()) {
                            Text(n.host, color = TextMuted, fontSize = 11.sp, fontFamily = FontFamily.Monospace)
                        }
                    }
                },
                text = {
                    Column(
                        modifier = Modifier
                            .heightIn(max = DialogMaxHeight)
                            .verticalScroll(rememberScrollState())
                    ) {
                        Text("ROZMOWA I INFO", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = TextMuted, modifier = Modifier.padding(bottom = 2.dp))
                        MenuActionRow("Otwórz rozmowę (PM)") {
                            selectedNickForMod = null
                            showNickSheet = false
                            client.openQuery(ch.network, n.nick, switchImmediately = true)
                        }
                        MenuActionRow("Whois") {
                            selectedNickForMod = null
                            client.requestWhois(ch.network, n.nick)
                        }
                        MenuActionRow("CTCP PING") {
                            selectedNickForMod = null
                            client.sendCtcp(ch.network, n.nick, "PING")
                        }
                        MenuActionRow("Wyślij CTCP...") {
                            selectedNickForMod = null
                            ctcpDialogNick = n
                        }
                        HorizontalDivider(color = SurfaceElevated, modifier = Modifier.padding(vertical = 6.dp))
                        Text("PERSONALIZACJA", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = TextMuted, modifier = Modifier.padding(bottom = 2.dp))
                        MenuActionRow("Kolory i alerty", color = AccentGreen) {
                            selectedNickForMod = null
                            markDialogTarget = Triple(ch.network, ch.target, n.nick)
                        }
                        MenuActionRow("Dodaj do autoop") {
                            selectedNickForMod = null
                            val mask = if (n.host.isNotBlank()) "*!${n.host.trimStart('~')}" else "${n.nick}!*@*"
                            prefillAutoop = mask to ch.target
                            client.fetchAutoop()
                            showAutoopDialog = true
                        }
                        MenuActionRow(if (n.ignored) "Przestań ignorować" else "Ignoruj") {
                            selectedNickForMod = null
                            client.setIgnore(n.nick, !n.ignored)
                            client.requestNames(ch)
                        }
                        HorizontalDivider(color = SurfaceElevated, modifier = Modifier.padding(vertical = 6.dp))
                        Text("UPRAWNIENIA", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = TextMuted, modifier = Modifier.padding(bottom = 2.dp))
                        MenuActionRow(if (n.voice) "Zabierz voice (-v)" else "Daj voice (+v)") {
                            selectedNickForMod = null
                            client.setChannelMode(ch.network, ch.target, (if (n.voice) "-v " else "+v ") + n.nick)
                        }
                        MenuActionRow(if (n.halfop) "Zabierz halfop (-h)" else "Daj halfop (+h)") {
                            selectedNickForMod = null
                            client.setChannelMode(ch.network, ch.target, (if (n.halfop) "-h " else "+h ") + n.nick)
                        }
                        MenuActionRow(if (n.op) "Zabierz op (-o)" else "Daj op (+o)") {
                            selectedNickForMod = null
                            client.setChannelMode(ch.network, ch.target, (if (n.op) "-o " else "+o ") + n.nick)
                        }
                        HorizontalDivider(color = SurfaceElevated, modifier = Modifier.padding(vertical = 6.dp))
                        Text("MODERACJA", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = TextMuted, modifier = Modifier.padding(bottom = 2.dp))
                        MenuActionRow("Wyrzuć (Kick)", color = HighlightBar) {
                            selectedNickForMod = null
                            kickDialogNick = n
                        }
                        MenuActionRow("Zbanuj (Ban)...", color = AccentRed) {
                            selectedNickForMod = null
                            banDialogNick = n to false
                        }
                        MenuActionRow("Wyrzuć i zbanuj (Kick + Ban)...", color = AccentRed) {
                            selectedNickForMod = null
                            banDialogNick = n to true
                        }
                    }
                },
                confirmButton = {},
                dismissButton = {
                    TextButton(onClick = { selectedNickForMod = null }) {
                        Text("Zamknij")
                    }
                }
            )
        }
    }

    kickDialogNick?.let { n ->
        val ch = activeChannel
        if (ch != null) {
            var reason by remember { mutableStateOf("") }
            AlertDialog(
                onDismissRequest = { kickDialogNick = null },
                containerColor = SurfaceDark,
                title = { Text("Wyrzuć: ${n.nick}", color = TextPrimary) },
                text = {
                    Column {
                        OutlinedTextField(
                            value = reason,
                            onValueChange = { reason = it },
                            label = { Text("Powód (opcjonalnie)") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(Modifier.height(4.dp))
                        Text("Zostaw puste, aby wyrzucić bez powodu.", fontSize = 11.sp, color = TextMuted)
                    }
                },
                confirmButton = {
                    Button(
                        colors = ButtonDefaults.buttonColors(containerColor = AccentRed, contentColor = Color.White),
                        onClick = {
                            client.kickUser(ch.network, ch.target, n.nick, reason.trim())
                            kickDialogNick = null
                        }
                    ) { Text("Wyrzuć") }
                },
                dismissButton = {
                    TextButton(onClick = { kickDialogNick = null }) { Text("Anuluj") }
                }
            )
        }
    }

    banDialogNick?.let { (n, alsoKick) ->
        val ch = activeChannel
        if (ch != null) {
            val masks = remember(n) { buildBanMasks(n.nick, n.host) }
            var selectedMask by remember(n) { mutableStateOf(masks.first().first) }
            var reason by remember { mutableStateOf("") }
            AlertDialog(
                onDismissRequest = { banDialogNick = null },
                containerColor = SurfaceDark,
                title = {
                    Text(if (alsoKick) "Kick + Ban: ${n.nick}" else "Ban: ${n.nick}", color = TextPrimary)
                },
                text = {
                    Column {
                        Text("Wybierz maskę bana:", fontSize = 12.sp, color = TextMuted)
                        Spacer(Modifier.height(6.dp))
                        masks.forEach { (mask, label) ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { selectedMask = mask }
                                    .padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                RadioButton(selected = selectedMask == mask, onClick = { selectedMask = mask })
                                Text(label, fontSize = 12.sp, color = TextPrimary)
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        OutlinedTextField(
                            value = selectedMask,
                            onValueChange = { selectedMask = it },
                            label = { Text("Maska (możesz edytować)") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        if (alsoKick) {
                            Spacer(Modifier.height(8.dp))
                            OutlinedTextField(
                                value = reason,
                                onValueChange = { reason = it },
                                label = { Text("Powód kicka (opcjonalnie)") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                },
                confirmButton = {
                    Button(
                        colors = ButtonDefaults.buttonColors(containerColor = AccentRed, contentColor = Color.White),
                        onClick = {
                            client.banUser(
                                ch.network,
                                ch.target,
                                selectedMask.trim(),
                                kickNick = if (alsoKick) n.nick else "",
                                reason = reason.trim()
                            )
                            banDialogNick = null
                        }
                    ) { Text(if (alsoKick) "Kick + Ban" else "Zbanuj") }
                },
                dismissButton = {
                    TextButton(onClick = { banDialogNick = null }) { Text("Anuluj") }
                }
            )
        }
    }

    ctcpDialogNick?.let { n ->
        val ch = activeChannel
        if (ch != null) {
            var cmd by remember { mutableStateOf("VERSION") }
            var text by remember { mutableStateOf("") }
            val presets = listOf("PING", "VERSION", "TIME", "USERINFO", "FINGER", "CLIENTINFO")
            AlertDialog(
                onDismissRequest = { ctcpDialogNick = null },
                containerColor = SurfaceDark,
                title = { Text("CTCP do ${n.nick}", color = AccentBlue) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                            presets.take(3).forEach { p ->
                                TextButton(onClick = { cmd = p }) {
                                    Text(p, color = if (cmd == p) AccentGreen else TextMuted, fontSize = 11.sp)
                                }
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                            presets.drop(3).forEach { p ->
                                TextButton(onClick = { cmd = p }) {
                                    Text(p, color = if (cmd == p) AccentGreen else TextMuted, fontSize = 11.sp)
                                }
                            }
                        }
                        OutlinedTextField(
                            value = cmd,
                            onValueChange = { cmd = it.uppercase() },
                            label = { Text("Komenda CTCP") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = text,
                            onValueChange = { text = it },
                            label = { Text("Dodatkowy tekst (opcjonalnie)") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                },
                confirmButton = {
                    Button(
                        enabled = cmd.isNotBlank(),
                        onClick = {
                            client.sendCtcp(ch.network, n.nick, cmd.trim(), text.trim())
                            ctcpDialogNick = null
                        }
                    ) { Text("Wyślij") }
                },
                dismissButton = {
                    TextButton(onClick = { ctcpDialogNick = null }) { Text("Anuluj") }
                }
            )
        }
    }

    markDialogTarget?.let { (net, chan, targetNick) ->
        val existing = findMarkFor(nickMarks, net, chan, targetNick)
        NickMarkDialog(
            network = net,
            channel = chan,
            nick = targetNick,
            existing = existing,
            onDismiss = { markDialogTarget = null },
            onSave = { m ->
                client.saveNickMark(m)
                markDialogTarget = null
            },
            onDelete = if (existing != null) ({
                client.deleteNickMark(existing.network, existing.scopeTarget, existing.nick)
                markDialogTarget = null
            }) else null
        )
    }

    if (showAutoopDialog) {
        AutoopDialog(
            entries = autoopEntries,
            defaultChannel = activeChannel?.takeIf { !it.isPm }?.target ?: "",
            prefillMask = prefillAutoop?.first,
            prefillChannel = prefillAutoop?.second,
            onDismiss = {
                showAutoopDialog = false
                prefillAutoop = null
                if (returnToAppMenu) { returnToAppMenu = false; showAppMenu = true }
            },
            onAdd = { mask, chans, dyn -> client.addAutoop(mask, chans, dyn) },
            onUpdate = { idx, mask, chans, dyn -> client.updateAutoop(idx, mask, chans, dyn) },
            onDelete = { idx -> client.deleteAutoop(idx) }
        )
    }

    if (showOtrDialog && activeChannel != null && activeChannel!!.isPm) {
        val ch = activeChannel!!
        val otrKey = "${ch.network.lowercase()}|${ch.target.lowercase()}"
        val otrState = otrStates[otrKey] ?: "off"
        var secret by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showOtrDialog = false },
            containerColor = SurfaceDark,
            title = {
                Column {
                    Text("OTR: ${ch.target}", color = AccentBlue)
                    Text(
                        when (otrState) {
                            "encrypted" -> "Status: zaszyfrowane i zaufane"
                            "unverified" -> "Status: zaszyfrowane (niezweryfikowane)"
                            else -> "Status: nieszyfrowane"
                        },
                        color = when (otrState) {
                            "encrypted" -> AccentGreen
                            "unverified" -> HighlightBar
                            else -> TextMuted
                        },
                        fontSize = 12.sp
                    )
                }
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    MenuActionRow("Włącz szyfrowanie (/otr start)", color = AccentGreen) {
                        client.sendOtrAction(ch.network, ch.target, "start")
                    }
                    MenuActionRow("Zakończ szyfrowanie (/otr finish)", color = AccentRed) {
                        client.sendOtrAction(ch.network, ch.target, "finish")
                    }
                    MenuActionRow("Zaufaj fingerprintowi (/otr trust)", color = AccentGreen) {
                        client.sendOtrAction(ch.network, ch.target, "trust")
                    }
                    MenuActionRow("Cofnij zaufanie (/otr distrust)", color = HighlightBar) {
                        client.sendOtrAction(ch.network, ch.target, "distrust")
                    }
                    MenuActionRow("Pokaż fingerprinty (/otr contexts)", color = AccentBlue) {
                        client.sendOtrAction(ch.network, ch.target, "contexts")
                    }
                    Spacer(Modifier.height(6.dp))
                    OutlinedTextField(
                        value = secret,
                        onValueChange = { secret = it },
                        label = { Text("Hasło / sekret SMP (/otr auth)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Button(
                        enabled = secret.isNotBlank(),
                        onClick = {
                            client.sendOtrAction(ch.network, ch.target, "auth", secret.trim())
                            secret = ""
                        }
                    ) { Text("Zweryfikuj") }
                    if (!otrInfoText.isNullOrBlank()) {
                        Spacer(Modifier.height(6.dp))
                        Text(otrInfoText!!, color = TextMuted, fontSize = 11.sp, fontFamily = FontFamily.Monospace)
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = {
                    client.clearOtrInfo()
                    showOtrDialog = false
                }) { Text("Zamknij") }
            }
        )
    }

    if (showScriptsDialog) {
        ScriptsDialog(
            scripts = scripts,
            catalog = catalogScripts,
            catalogLoading = catalogLoading,
            onDismiss = {
                showScriptsDialog = false
                if (returnToAppMenu) { returnToAppMenu = false; showAppMenu = true }
            },
            onRefresh = { client.fetchScripts() },
            onAction = { name, action -> client.runScriptAction(name, action) },
            onToggleAutorun = { name, enabled -> client.setScriptAutorun(name, enabled) },
            onDelete = { name -> client.deleteScript(name) },
            onSearchCatalog = { q -> client.fetchCatalog(q) },
            onInstall = { filename -> client.installScript(filename) }
        )
    }

    pendingInstalledScript?.let { fname ->
        var loadNow by remember(fname) { mutableStateOf(false) }
        var enableAutorun by remember(fname) { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { client.clearPendingInstalledScript() },
            containerColor = SurfaceDark,
            title = { Text("Skrypt pobrany!", color = AccentGreen) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Plik $fname został zapisany w ~/.irssi/scripts/.\nCzy chcesz go teraz aktywować?",
                        color = TextPrimary,
                        fontSize = 13.sp
                    )
                    SwitchRow("Uruchomić teraz (/script load)", loadNow) { loadNow = it }
                    SwitchRow("Dodać do autostartu (autorun)", enableAutorun) { enableAutorun = it }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (enableAutorun) client.setScriptAutorun(fname, true)
                        if (loadNow) client.runScriptAction(fname, "load")
                        client.clearPendingInstalledScript()
                    }
                ) { Text(if (loadNow || enableAutorun) "Zastosuj" else "Zostaw nieaktywny") }
            },
            dismissButton = {
                TextButton(onClick = { client.clearPendingInstalledScript() }) {
                    Text("Później")
                }
            }
        )
    }

    if (showMentionsDialog && activeChannel != null) {
        val ch = activeChannel!!
        MentionsListDialog(
            channelTarget = ch.target,
            mentions = unreadMentions,
            onDismiss = { showMentionsDialog = false },
            onJump = { msg ->
                showMentionsDialog = false
                val idx = currentMessages.indexOfFirst { it.id == msg.id }
                if (idx >= 0) {
                    scope.launch { listState.animateScrollToItem(idx + 1) }
                }
                readMentionIds[ch.key] = (readMentionIds[ch.key].orEmpty()) + msg.id
            },
            onClearAll = {
                readMentionIds[ch.key] = (readMentionIds[ch.key].orEmpty()) + unreadMentions.map { it.id }
                showMentionsDialog = false
            }
        )
    }

    if (showSortDialog) {
        AlertDialog(
            onDismissRequest = {
                showSortDialog = false
                if (returnToAppMenu) { returnToAppMenu = false; showAppMenu = true }
            },
            properties = DialogProperties(usePlatformDefaultWidth = false),
            modifier = Modifier.fillMaxWidth(0.9f),
            containerColor = SurfaceDark,
            title = { Text(S.sortTitle, color = AccentBlue, fontSize = 17.sp) },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    val sortOpts = listOf(
                        ChannelSortMode.ACTIVITY to S.sortActivity,
                        ChannelSortMode.ALPHA to S.sortAlpha,
                        ChannelSortMode.CUSTOM to S.sortCustom
                    )
                    sortOpts.forEach { (mode, label) ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    client.setChannelSortMode(mode)
                                    showSortDialog = false
                                    if (returnToAppMenu) { returnToAppMenu = false; showAppMenu = true }
                                }
                                .padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = channelSortMode == mode,
                                onClick = {
                                    client.setChannelSortMode(mode)
                                    showSortDialog = false
                                    if (returnToAppMenu) { returnToAppMenu = false; showAppMenu = true }
                                }
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(label, color = TextPrimary, fontSize = 14.sp)
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = {
                    showSortDialog = false
                    if (returnToAppMenu) { returnToAppMenu = false; showAppMenu = true }
                }) { Text(S.close) }
            }
        )
    }

    if (showLanguageDialog) {
        AlertDialog(
            onDismissRequest = {
                showLanguageDialog = false
                if (returnToAppMenu) { returnToAppMenu = false; showAppMenu = true }
            },
            properties = DialogProperties(usePlatformDefaultWidth = false),
            modifier = Modifier.fillMaxWidth(0.9f),
            containerColor = SurfaceDark,
            title = { Text(S.languageTitle, color = AccentBlue, fontSize = 17.sp) },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    AppLang.entries.forEach { lang ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    client.setAppLang(lang)
                                    showLanguageDialog = false
                                    if (returnToAppMenu) { returnToAppMenu = false; showAppMenu = true }
                                }
                                .padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = appLang == lang,
                                onClick = {
                                    client.setAppLang(lang)
                                    showLanguageDialog = false
                                    if (returnToAppMenu) { returnToAppMenu = false; showAppMenu = true }
                                }
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(lang.label, color = TextPrimary, fontSize = 14.sp)
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = {
                    showLanguageDialog = false
                    if (returnToAppMenu) { returnToAppMenu = false; showAppMenu = true }
                }) { Text(S.close) }
            }
        )
    }

    if (showHapticsDialog) {
        HapticsSettingsDialog(
            initial = hapticSettings,
            onDismiss = {
                showHapticsDialog = false
                if (returnToAppMenu) { returnToAppMenu = false; showAppMenu = true }
            },
            onSave = { next ->
                client.setHapticSettings(next)
                showHapticsDialog = false
                if (returnToAppMenu) { returnToAppMenu = false; showAppMenu = true }
                Toast.makeText(context, "Zapisano ustawienia haptyki", Toast.LENGTH_SHORT).show()
            }
        )
    }

    if (showAboutDialog) {
        AboutDialog(
            onDismiss = {
                showAboutDialog = false
                if (returnToAppMenu) { returnToAppMenu = false; showAppMenu = true }
            }
        )
    }

    if (showDccDialog) {
        DccFilesDialog(
            offers = dccOffers,
            files = dccFiles,
            onDismiss = {
                showDccDialog = false
                if (returnToAppMenu) { returnToAppMenu = false; showAppMenu = true }
            },
            onRefresh = { client.fetchDccFiles() },
            onAccept = { client.acceptDccOffer(it) },
            onReject = { client.rejectDccOffer(it) },
            onDownload = { name ->
                try {
                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(client.dccDownloadUrl(name))))
                } catch (_: Exception) {
                    Toast.makeText(context, "Nie można otworzyć pobierania", Toast.LENGTH_SHORT).show()
                }
            },
            onDelete = { client.deleteDccFile(it) }
        )
    }

    if (showLogsDialog) {
        LogsDialog(
            activeLogs = logFiles,
            archives = logArchives,
            totalBytes = logsTotalBytes,
            searchHits = logSearchHits,
            onDismiss = {
                showLogsDialog = false
                if (returnToAppMenu) { returnToAppMenu = false; showAppMenu = true }
            },
            onRefresh = { client.fetchLogs() },
            onToggle = { net, tgt, enabled -> client.toggleLog(net, tgt, enabled) },
            onArchive = { net, tgt -> client.archiveLog(net, tgt) },
            onDelete = { net, tgt, clearDb -> client.deleteLogFile(net, tgt, clearDb) },
            onDeleteArchive = { rel -> client.deleteLogArchive(rel) },
            onDownload = { rel ->
                val url = client.logDownloadUrl(rel)
                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
            },
            onSearch = { q -> client.searchLogs(q) }
        )
    }

    if (showMarksListDialog) {
        MarksListDialog(
            marks = nickMarks,
            onDismiss = {
                showMarksListDialog = false
                if (returnToAppMenu) { returnToAppMenu = false; showAppMenu = true }
            },
            onEdit = { m ->
                showMarksListDialog = false
                markDialogTarget = Triple(m.network, m.scopeTarget, m.nick)
            },
            onDelete = { m ->
                client.deleteNickMark(m.network, m.scopeTarget, m.nick)
            },
            onDeleteAll = {
                client.deleteAllNickMarks()
            }
        )
    }

    if (showFiltersDialog) {
        val targetCh = filterDialogChannel
        val hasOverride = targetCh != null && channelFilters.containsKey(targetCh.key.lowercase())
        val initialFilters = if (targetCh != null) {
            channelFilters[targetCh.key.lowercase()] ?: globalFilters
        } else {
            globalFilters
        }
        EventFiltersDialog(
            channel = targetCh,
            initial = initialFilters,
            hasCustomOverride = hasOverride,
            onDismiss = {
                showFiltersDialog = false
                filterDialogChannel = null
                if (returnToAppMenu) { returnToAppMenu = false; showAppMenu = true }
            },
            onSaveGlobal = { f ->
                client.setGlobalFilters(f)
                showFiltersDialog = false
                filterDialogChannel = null
                if (returnToAppMenu) { returnToAppMenu = false; showAppMenu = true }
                Toast.makeText(context, "Zapisano globalne filtry wyświetlania", Toast.LENGTH_SHORT).show()
            },
            onSaveChannel = { key, f ->
                client.setChannelFilters(key, f)
                showFiltersDialog = false
                filterDialogChannel = null
                Toast.makeText(context, "Zapisano filtry dla ${targetCh?.target}", Toast.LENGTH_SHORT).show()
            },
            onResetChannel = { key ->
                client.clearChannelFilters(key)
                showFiltersDialog = false
                filterDialogChannel = null
                Toast.makeText(context, "Przywrócono filtry globalne", Toast.LENGTH_SHORT).show()
            }
        )
    }

    if (showThemeDialog) {
        ThemePickerDialog(
            current = themeId,
            onDismiss = {
                showThemeDialog = false
                if (returnToAppMenu) { returnToAppMenu = false; showAppMenu = true }
            },
            onSelect = { id ->
                client.setTheme(id)
                showThemeDialog = false
                if (returnToAppMenu) { returnToAppMenu = false; showAppMenu = true }
            }
        )
    }

    whoisInfo?.let { w ->
        val chanEntries = w.channels
            .split(Regex("""\s+"""))
            .map { it.trim() }
            .filter { token ->
                val clean = token.trimStart('@', '%', '+', '~', '&')
                clean.startsWith("#") || clean.startsWith("&")
            }
            .map { token ->
                val clean = token.trimStart('@', '%', '+', '~', '&')
                val prefix = token.substring(0, token.length - clean.length)
                prefix to clean
            }
            .distinctBy { it.second.lowercase() }
        AlertDialog(
            onDismissRequest = { client.clearWhois() },
            containerColor = SurfaceDark,
            title = { Text("Whois: ${w.nick}", color = AccentBlue) },
            text = {
                Column(
                    modifier = Modifier
                        .heightIn(max = DialogMaxHeight)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    if (w.userhost.isNotBlank()) WhoisRow("Host", w.userhost)
                    if (w.actual.isNotBlank()) WhoisRow("Rzeczywisty/Cloaked", w.actual)
                    if (w.realname.isNotBlank()) WhoisRow("Realname", w.realname)
                    if (w.account.isNotBlank()) WhoisRow("Konto", w.account)
                    if (w.server.isNotBlank()) WhoisRow("Serwer", w.server)
                    if (w.ircop.isNotBlank()) WhoisRow("IRCop", w.ircop)
                    if (w.secure.isNotBlank()) WhoisRow("Bezpieczeństwo", w.secure)
                    if (w.modes.isNotBlank()) WhoisRow("Tryby", w.modes)
                    if (w.away.isNotBlank()) WhoisRow("Away", w.away)
                    if (w.idle.isNotBlank()) WhoisRow("Bezczynność", w.idle)
                    if (w.signon.isNotBlank()) WhoisRow("Zalogowany od", w.signon)
                    if (chanEntries.isNotEmpty()) {
                        Spacer(Modifier.height(4.dp))
                        Text("Kanały (kliknij, aby otworzyć menu):", color = TextMuted, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            chanEntries.forEach { (prefix, chName) ->
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier
                                        .clickable { whoisChannelAction = w.network to chName }
                                        .padding(vertical = 3.dp)
                                ) {
                                    if (prefix.isNotEmpty()) {
                                        val prefixColor = when {
                                            prefix.contains('@') -> OpColor
                                            prefix.contains('%') -> HalfopColor
                                            prefix.contains('+') -> VoiceColor
                                            else -> AccentBlue
                                        }
                                        Text(
                                            text = prefix,
                                            color = prefixColor,
                                            fontFamily = FontFamily.Monospace,
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 13.sp
                                        )
                                    }
                                    Text(
                                        text = chName,
                                        color = AccentBlue,
                                        fontSize = 13.sp,
                                        textDecoration = TextDecoration.Underline
                                    )
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { client.clearWhois() }) { Text("Zamknij") }
            }
        )
    }

    whoisChannelAction?.let { (net, chName) ->
        val alreadyOn = channels.find { !it.isPm && it.target.equals(chName, ignoreCase = true) }
        AlertDialog(
            onDismissRequest = { whoisChannelAction = null },
            containerColor = SurfaceDark,
            title = { Text(chName, color = AccentBlue) },
            text = {
                Column {
                    if (alreadyOn != null) {
                        MenuActionRow("Przełącz na kanał") {
                            whoisChannelAction = null
                            client.clearWhois()
                            client.selectChannel(alreadyOn)
                        }
                    } else {
                        MenuActionRow("Dołącz do kanału (JOIN)") {
                            whoisChannelAction = null
                            client.clearWhois()
                            client.joinChannel(net, chName)
                        }
                    }
                    MenuActionRow("Pokaż listę nicków") {
                        whoisChannelAction = null
                        val tgt = alreadyOn ?: ChannelInfo(net, chName, false, "", "", 0L, "", 0, 0)
                        client.requestNames(tgt)
                        showNickSheet = true
                    }
                    MenuActionRow("Skopiuj nazwę kanału") {
                        clipboardManager.setText(AnnotatedString(chName))
                        Toast.makeText(context, "Skopiowano: $chName", Toast.LENGTH_SHORT).show()
                        whoisChannelAction = null
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { whoisChannelAction = null }) { Text("Zamknij") }
            }
        )
    }
}

@Composable
private fun WhoisRow(label: String, value: String) {
    Row {
        Text("$label: ", color = TextMuted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        Text(value, color = TextPrimary, fontSize = 12.sp)
    }
}

@Composable
private fun MenuActionRow(label: String, color: Color = TextPrimary, compact: Boolean = false, onClick: () -> Unit) {
    Text(
        text = label,
        color = color,
        fontSize = 14.sp,
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onClick() }
            .padding(vertical = if (compact) 6.dp else 10.dp, horizontal = 4.dp)
    )
}

@Composable
private fun DrawerContextDialog(
    channel: ChannelInfo,
    onDismiss: () -> Unit,
    onWhois: () -> Unit,
    onNickMarks: () -> Unit,
    onMarkRead: () -> Unit,
    onToggleMute: () -> Unit,
    onFilters: () -> Unit,
    onToggleIgnore: () -> Unit,
    onDccSend: () -> Unit,
    onChannelSettings: () -> Unit,
    onShowUsers: () -> Unit,
    onTogglePin: () -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onClearHistory: () -> Unit,
    onClose: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
        modifier = Modifier.fillMaxWidth(0.9f),
        containerColor = SurfaceDark,
        title = { Text(channel.target, color = TextPrimary, fontSize = 17.sp) },
        text = {
            Column(
                modifier = Modifier
                    .heightIn(max = DialogMaxHeight)
                    .verticalScroll(rememberScrollState())
            ) {
                val DS = LocalStrings.current
                if (channel.isPm) {
                    MenuActionRow("Whois", onClick = onWhois)
                    MenuActionRow(DS.menuColorsAlerts, color = AccentGreen, onClick = onNickMarks)
                    MenuActionRow(DS.ctxDccSend, color = AccentBlue, onClick = onDccSend)
                    MenuActionRow(
                        if (channel.ignored) DS.ctxUnignore else DS.ctxIgnore,
                        color = if (channel.ignored) AccentGreen else HighlightBar,
                        onClick = onToggleIgnore
                    )
                } else {
                    MenuActionRow(DS.ctxChannelSettings, onClick = onChannelSettings)
                    MenuActionRow(DS.ctxUserList, onClick = onShowUsers)
                }
                MenuActionRow(DS.ctxMarkRead, onClick = onMarkRead)
                MenuActionRow(
                    if (channel.notifyMode == "mute") DS.ctxUnmute else DS.ctxMute,
                    onClick = onToggleMute
                )
                if (!channel.isPm) {
                    MenuActionRow(DS.ctxChannelFilters, color = AccentBlue, onClick = onFilters)
                }
                MenuActionRow(
                    if (channel.pinned) DS.ctxUnpin else DS.ctxPin,
                    onClick = onTogglePin
                )
                MenuActionRow(DS.ctxMoveUp, onClick = onMoveUp)
                MenuActionRow(DS.ctxMoveDown, onClick = onMoveDown)
                MenuActionRow(DS.ctxClearHistory, onClick = onClearHistory)
                HorizontalDivider(color = SurfaceElevated, modifier = Modifier.padding(vertical = 6.dp))
                MenuActionRow(
                    if (channel.isPm) DS.ctxCloseChat else DS.ctxLeaveChannel,
                    color = AccentRed,
                    onClick = onClose
                )
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Anuluj") }
        }
    )
}

@Composable
private fun ChannelSettingsDialog(
    channel: ChannelInfo,
    info: ChannelModeInfo?,
    initialFilters: EventFilters,
    hasCustomFilterOverride: Boolean,
    onDismiss: () -> Unit,
    onToggleMode: (Char, Boolean) -> Unit,
    onSetParamMode: (String) -> Unit,
    onSetTopic: (String) -> Unit,
    onSaveFilters: (EventFilters) -> Unit,
    onResetFilters: () -> Unit,
    onRefresh: () -> Unit
) {
    var tab by remember { mutableStateOf(0) }
    val activeModes = info?.mode?.substringBefore(" ").orEmpty()
    var topicInput by remember(info?.topic) { mutableStateOf(info?.topic ?: channel.topic) }
    var keyInput by remember(info?.key) { mutableStateOf(info?.key.orEmpty()) }
    var limitInput by remember(info?.limit) { mutableStateOf(if ((info?.limit ?: 0) > 0) info!!.limit.toString() else "") }
    var customMode by remember { mutableStateOf("") }
    var listMask by remember { mutableStateOf("") }

    var useCustom by remember(channel.key, hasCustomFilterOverride) { mutableStateOf(hasCustomFilterOverride) }
    var chatOnly by remember(initialFilters) { mutableStateOf(initialFilters.chatOnly) }
    var showJoin by remember(initialFilters) { mutableStateOf(initialFilters.showJoin) }
    var showPart by remember(initialFilters) { mutableStateOf(initialFilters.showPart) }
    var showQuit by remember(initialFilters) { mutableStateOf(initialFilters.showQuit) }
    var showNick by remember(initialFilters) { mutableStateOf(initialFilters.showNick) }
    var showMode by remember(initialFilters) { mutableStateOf(initialFilters.showMode) }
    var showTopic by remember(initialFilters) { mutableStateOf(initialFilters.showTopic) }
    var showKickBan by remember(initialFilters) { mutableStateOf(initialFilters.showKickBan) }
    val filterDetailsEnabled = !chatOnly && useCustom

    val rfcFlags = listOf(
        'n' to "Bez wiadomości z zewnątrz (+n)",
        't' to "Temat tylko dla opów (+t)",
        'm' to "Moderowany — piszą tylko @/%/+ (+m)",
        'i' to "Tylko na zaproszenie (+i)",
        's' to "Ukryty / sekretny (+s)",
        'p' to "Prywatny (+p)",
        'c' to "Bez kolorów IRC (+c)",
        'M' to "Piszą tylko zarejestrowani (+M)",
        'R' to "Wchodzą tylko zarejestrowani (+R)",
        'z' to "Tylko SSL/TLS (+z)"
    )

    AlertDialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
        modifier = Modifier.fillMaxWidth(0.9f),
        containerColor = SurfaceDark,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                Text("Ustawienia ${channel.target}", color = TextPrimary, fontSize = 17.sp)
                if (tab == 0) {
                    IconButton(onClick = onRefresh) {
                        Icon(Icons.Default.Refresh, contentDescription = "Odśwież", tint = AccentBlue)
                    }
                }
            }
        },
        text = {
            Column(
                modifier = Modifier.heightIn(max = DialogMaxHeight),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                TabRow(selectedTabIndex = tab, containerColor = SurfaceDark, contentColor = AccentBlue) {
                    Tab(selected = tab == 0, onClick = { tab = 0 }, text = { Text(LocalStrings.current.tabModesTopic, fontSize = 12.sp) })
                    Tab(selected = tab == 1, onClick = { tab = 1 }, text = { Text(LocalStrings.current.tabFilters, fontSize = 12.sp) })
                }
                if (tab == 0) {
                    Column(
                        modifier = Modifier.verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text("Aktualne tryby: ${info?.mode?.ifBlank { "brak" } ?: "ładowanie..."}", fontSize = 11.sp, color = AccentBlue, fontFamily = FontFamily.Monospace)

                // Topic
                OutlinedTextField(
                    value = topicInput,
                    onValueChange = { topicInput = it },
                    label = { Text("Temat kanału") },
                    modifier = Modifier.fillMaxWidth(),
                    maxLines = 3
                )
                TextButton(onClick = { onSetTopic(topicInput) }) {
                    Text("Zapisz temat", color = AccentBlue)
                }

                HorizontalDivider(color = SurfaceElevated)
                Text("Flagi kanału (RFC + rozszerzenia)", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = TextMuted)
                rfcFlags.forEach { (flag, label) ->
                    val enabled = activeModes.contains(flag)
                    SwitchRow(label, enabled) { newState ->
                        onToggleMode(flag, newState)
                    }
                }

                HorizontalDivider(color = SurfaceElevated)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedTextField(
                        value = keyInput,
                        onValueChange = { keyInput = it },
                        label = { Text("Hasło (+k)") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    Button(onClick = {
                        if (keyInput.isNotBlank()) onSetParamMode("+k $keyInput")
                        else onSetParamMode("-k *")
                    }, modifier = Modifier.align(Alignment.CenterVertically)) {
                        Text(if (keyInput.isNotBlank()) "Ustaw" else "Usuń", fontSize = 11.sp)
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedTextField(
                        value = limitInput,
                        onValueChange = { limitInput = it.filter { c -> c.isDigit() } },
                        label = { Text("Limit (+l)") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    Button(onClick = {
                        if (limitInput.isNotBlank()) onSetParamMode("+l $limitInput")
                        else onSetParamMode("-l")
                    }, modifier = Modifier.align(Alignment.CenterVertically)) {
                        Text(if (limitInput.isNotBlank()) "Ustaw" else "Usuń", fontSize = 11.sp)
                    }
                }

                HorizontalDivider(color = SurfaceElevated)
                Text("Listy (+b Bany, +e Wyjątki, +I Invite)", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = TextMuted)
                OutlinedTextField(
                    value = listMask,
                    onValueChange = { listMask = it },
                    label = { Text("Maska (np. *!*@host.com)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    TextButton(enabled = listMask.isNotBlank(), onClick = {
                        onSetParamMode("+b ${listMask.trim()}"); listMask = ""
                    }) { Text("+b", color = AccentRed) }
                    TextButton(enabled = listMask.isNotBlank(), onClick = {
                        onSetParamMode("+e ${listMask.trim()}"); listMask = ""
                    }) { Text("+e", color = AccentGreen) }
                    TextButton(enabled = listMask.isNotBlank(), onClick = {
                        onSetParamMode("+I ${listMask.trim()}"); listMask = ""
                    }) { Text("+I", color = AccentBlue) }
                }

                ModeListSection("Bany (+b)", info?.bans.orEmpty()) { mask -> onSetParamMode("-b $mask") }
                ModeListSection("Wyjątki banów (+e)", info?.excepts.orEmpty()) { mask -> onSetParamMode("-e $mask") }
                ModeListSection("Wyjątki invite (+I)", info?.invex.orEmpty()) { mask -> onSetParamMode("-I $mask") }

                HorizontalDivider(color = SurfaceElevated)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedTextField(
                        value = customMode,
                        onValueChange = { customMode = it },
                        label = { Text("Własny /mode (np. +C)") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    Button(
                        enabled = customMode.isNotBlank(),
                        onClick = { onSetParamMode(customMode.trim()); customMode = "" },
                        modifier = Modifier.align(Alignment.CenterVertically)
                    ) { Text("OK", fontSize = 11.sp) }
                }
                    }
                } else {
                    Column(
                        modifier = Modifier.verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            "Włączony = pokazuj na czacie • Wyłączony = ukryj (nic nie ginie z historii SQLite ani logów).",
                            color = TextMuted,
                            fontSize = 11.sp
                        )
                        SwitchRow("Własne filtry dla tego kanału", useCustom) { useCustom = it }
                        HorizontalDivider(color = SurfaceElevated, modifier = Modifier.padding(vertical = 4.dp))
                        SwitchRow("Tylko rozmowy (ukryj wszystkie statusy)", chatOnly, useCustom) { chatOnly = it }
                        HorizontalDivider(color = SurfaceElevated, modifier = Modifier.padding(vertical = 4.dp))
                        SwitchRow("Pokaż JOIN (dołączenia)", showJoin, filterDetailsEnabled) { showJoin = it }
                        SwitchRow("Pokaż PART (wyjścia z kanału)", showPart, filterDetailsEnabled) { showPart = it }
                        SwitchRow("Pokaż QUIT (rozłączenia z sieci)", showQuit, filterDetailsEnabled) { showQuit = it }
                        SwitchRow("Pokaż NICK (zmiany nicków)", showNick, filterDetailsEnabled) { showNick = it }
                        SwitchRow("Pokaż MODE (+o / +v / +h / tryby)", showMode, filterDetailsEnabled) { showMode = it }
                        SwitchRow("Pokaż TOPIC (zmiany tematu)", showTopic, filterDetailsEnabled) { showTopic = it }
                        SwitchRow("Pokaż KICK / BAN", showKickBan, filterDetailsEnabled) { showKickBan = it }
                        Spacer(Modifier.height(6.dp))
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            if (hasCustomFilterOverride) {
                                TextButton(onClick = {
                                    useCustom = false
                                    onResetFilters()
                                }) {
                                    Text("Przywróć globalne", color = HighlightBar, fontSize = 12.sp)
                                }
                            }
                            Spacer(Modifier.weight(1f))
                            Button(onClick = {
                                if (!useCustom) {
                                    onResetFilters()
                                } else {
                                    onSaveFilters(
                                        EventFilters(
                                            chatOnly = chatOnly,
                                            showJoin = showJoin,
                                            showPart = showPart,
                                            showQuit = showQuit,
                                            showNick = showNick,
                                            showMode = showMode,
                                            showTopic = showTopic,
                                            showKickBan = showKickBan
                                        )
                                    )
                                }
                            }) { Text("Zapisz", fontSize = 12.sp) }
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Zamknij") }
        }
    )
}

@Composable
private fun ModeListSection(title: String, items: List<String>, onRemove: (String) -> Unit) {
    if (items.isEmpty()) return
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(title, fontSize = 11.sp, color = TextMuted, fontWeight = FontWeight.SemiBold)
        items.forEach { mask ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(mask, fontSize = 11.sp, color = TextPrimary, fontFamily = FontFamily.Monospace, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                TextButton(onClick = { onRemove(mask) }) {
                    Text("Usuń", fontSize = 10.sp, color = AccentRed)
                }
            }
        }
    }
}

@Composable
private fun ChannelDrawerContent(
    wsState: ConnectionState,
    irssiConnected: Boolean,
    channels: List<ChannelInfo>,
    activeChannel: ChannelInfo?,
    compact: Boolean = false,
    onSelect: (ChannelInfo) -> Unit,
    onLongPress: (ChannelInfo) -> Unit,
    onNew: () -> Unit,
    onSort: () -> Unit,
    onOpenMenu: () -> Unit,
    onReconnect: () -> Unit
) {
    val pinned = channels.filter { it.pinned }
    val pms = channels.filter { !it.pinned && it.isPm }
    val chans = channels.filter { !it.pinned && !it.isPm }

    Column(modifier = Modifier.fillMaxSize().then(if (compact) Modifier else Modifier.statusBarsPadding().navigationBarsPadding())) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = if (compact) 10.dp else 14.dp, vertical = if (compact) 6.dp else 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f).clickable { onReconnect() }) {
                Text(
                    "IrssiDroid",
                    fontSize = if (compact) 15.sp else 19.sp,
                    fontWeight = FontWeight.Bold,
                    color = TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = when {
                        wsState == ConnectionState.CONNECTED && irssiConnected -> "Połączony"
                        wsState == ConnectionState.CONNECTED -> "irssi offline"
                        wsState == ConnectionState.CONNECTING -> "Łączenie..."
                        else -> "Rozłączony"
                    },
                    fontSize = 10.sp,
                    color = if (wsState == ConnectionState.CONNECTED && irssiConnected) AccentGreen else HighlightBar,
                    maxLines = 1
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onSort, modifier = Modifier.size(if (compact) 30.dp else 36.dp)) {
                    Icon(
                        painter = painterResource(id = R.drawable.ic_swap_vert),
                        contentDescription = LocalStrings.current.menuSort,
                        tint = TextPrimary,
                        modifier = Modifier.size(if (compact) 18.dp else 21.dp)
                    )
                }
                IconButton(onClick = onNew, modifier = Modifier.size(if (compact) 30.dp else 36.dp)) {
                    Icon(Icons.Default.Add, contentDescription = "Nowy kanał / PM", tint = AccentBlue, modifier = Modifier.size(if (compact) 18.dp else 22.dp))
                }
                IconButton(onClick = onOpenMenu, modifier = Modifier.size(if (compact) 30.dp else 36.dp)) {
                    Icon(Icons.Default.Settings, contentDescription = "Ustawienia i narzędzia", tint = TextPrimary, modifier = Modifier.size(if (compact) 18.dp else 22.dp))
                }
            }
        }
        HorizontalDivider(color = SurfaceElevated)

        LazyColumn(modifier = Modifier.weight(1f)) {
            if (pinned.isNotEmpty()) {
                item {
                    SectionLabel(LocalStrings.current.sectionPinned)
                }
                items(pinned, key = { "pin_" + it.key }) { ch ->
                    ChannelRow(
                        ch,
                        isSelected = ch.key == activeChannel?.key,
                        compact = compact,
                        onClick = { onSelect(ch) },
                        onLongClick = { onLongPress(ch) }
                    )
                }
                if (pms.isNotEmpty() || chans.isNotEmpty()) {
                    item {
                        HorizontalDivider(
                            color = SurfaceElevated,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                }
            }
            if (pms.isNotEmpty()) {
                item {
                    SectionLabel(LocalStrings.current.sectionPms)
                }
                items(pms, key = { it.key }) { ch ->
                    ChannelRow(
                        ch,
                        isSelected = ch.key == activeChannel?.key,
                        compact = compact,
                        onClick = { onSelect(ch) },
                        onLongClick = { onLongPress(ch) }
                    )
                }
                if (chans.isNotEmpty()) {
                    item {
                        HorizontalDivider(
                            color = SurfaceElevated,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                }
            }
            if (chans.isNotEmpty()) {
                item {
                    SectionLabel(LocalStrings.current.sectionChannels)
                }
                items(chans, key = { it.key }) { ch ->
                    ChannelRow(
                        ch,
                        isSelected = ch.key == activeChannel?.key,
                        compact = compact,
                        onClick = { onSelect(ch) },
                        onLongClick = { onLongPress(ch) }
                    )
                }
            }
        }
    }
}

private fun sortChannelsList(
    channels: List<ChannelInfo>,
    mode: ChannelSortMode,
    customOrder: List<String>
): List<ChannelInfo> {
    val orderMap = customOrder.withIndex().associate { (i, k) -> k.lowercase() to i }
    val cmp = when (mode) {
        ChannelSortMode.ALPHA -> compareBy<ChannelInfo> { it.target.lowercase() }
        ChannelSortMode.ACTIVITY -> compareByDescending<ChannelInfo> { it.lastMsgTs }.thenBy { it.target.lowercase() }
        ChannelSortMode.CUSTOM -> compareBy<ChannelInfo> { orderMap[it.key.lowercase()] ?: Int.MAX_VALUE }.thenBy { it.target.lowercase() }
    }
    val pinned = channels.filter { it.pinned }.sortedWith(cmp)
    val pms = channels.filter { !it.pinned && it.isPm }.sortedWith(cmp)
    val chans = channels.filter { !it.pinned && !it.isPm }.sortedWith(cmp)
    return pinned + pms + chans
}

@Composable
private fun SectionLabel(title: String) {
    Text(
        text = title,
        fontSize = 10.sp,
        fontWeight = FontWeight.Bold,
        color = TextMuted,
        modifier = Modifier.padding(start = 12.dp, top = 6.dp, bottom = 2.dp)
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ChannelRow(
    ch: ChannelInfo,
    isSelected: Boolean,
    compact: Boolean = false,
    onClick: () -> Unit,
    onLongClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(if (isSelected) SurfaceElevated else Color.Transparent)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(horizontal = if (compact) 10.dp else 14.dp, vertical = if (compact) 4.dp else 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (ch.pinned) {
                    Text("📌 ", fontSize = 10.sp)
                }
                val isOffline = !ch.isPm && !ch.joined
                val hasHighlight = !isOffline && ch.highlightCount > 0
                Text(
                    text = ch.target,
                    color = when {
                        isOffline -> TextMuted.copy(alpha = 0.55f)
                        hasHighlight -> HighlightBar
                        ch.unreadCount > 0 || isSelected -> TextPrimary
                        else -> TextMuted
                    },
                    fontWeight = when {
                        hasHighlight -> FontWeight.Bold
                        !isOffline && (ch.unreadCount > 0 || isSelected) -> FontWeight.SemiBold
                        else -> FontWeight.Normal
                    },
                    fontSize = 14.sp,
                    lineHeight = 17.sp,
                    maxLines = 1,
                    overflow = if (isSelected) TextOverflow.Clip else TextOverflow.Ellipsis,
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .then(if (isSelected) Modifier.basicMarquee(initialDelayMillis = 1200) else Modifier)
                )
                if (isOffline) {
                    Spacer(Modifier.width(6.dp))
                    Text(LocalStrings.current.offlineTag, fontSize = 9.sp, color = AccentRed.copy(alpha = 0.85f))
                }
                if (ch.ignored) {
                    Spacer(Modifier.width(6.dp))
                    Text(LocalStrings.current.ignoredTag, fontSize = 9.sp, color = AccentRed)
                }
                if (ch.network.isNotBlank()) {
                    Spacer(Modifier.width(6.dp))
                    Text(ch.network, fontSize = 10.sp, color = TextMuted)
                }
            }
            if (ch.lastMsgPreview.isNotBlank()) {
                Text(
                    text = ch.lastMsgPreview,
                    color = TextMuted,
                    fontSize = 11.sp,
                    lineHeight = 14.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        if (ch.notifyMode == "mute") {
            Text("🔇", fontSize = 11.sp, modifier = Modifier.padding(end = 6.dp))
        } else if (ch.notifyMode == "all") {
            Text("🔔", fontSize = 11.sp, modifier = Modifier.padding(end = 6.dp))
        }
        if (ch.highlightCount > 0) {
            BadgeBox(ch.highlightCount.toString(), AccentRed, Color.White)
        } else if (ch.unreadCount > 0) {
            BadgeBox(ch.unreadCount.toString(), AccentBlue, BgDark)
        }
    }
}

@Composable
private fun BadgeBox(label: String, bg: Color, fg: Color) {
    val display = label.toIntOrNull()?.let { if (it > 999) "999+" else it.toString() } ?: label
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .background(bg)
            .padding(horizontal = 7.dp, vertical = 2.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            display,
            color = fg,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum")
        )
    }
}

private fun truncateMiddle(text: String, maxLen: Int): String {
    if (text.length <= maxLen || maxLen < 10) return text
    val head = (maxLen - 1) / 2
    val tail = maxLen - 1 - head
    return text.take(head) + "…" + text.takeLast(tail)
}

private fun androidx.compose.ui.text.AnnotatedString.Builder.appendWithLinks(
    text: String,
    baseColor: Color,
    italic: Boolean = false
) {
    val matcher = UrlPattern.matcher(text)
    var lastEnd = 0
    while (matcher.find()) {
        if (matcher.start() > lastEnd) {
            withStyle(SpanStyle(color = baseColor, fontStyle = if (italic) FontStyle.Italic else FontStyle.Normal)) {
                append(text.substring(lastEnd, matcher.start()))
            }
        }
        val rawUrl = matcher.group(1) ?: ""
        val href = if (rawUrl.startsWith("http://", ignoreCase = true) || rawUrl.startsWith("https://", ignoreCase = true)) {
            rawUrl
        } else {
            "https://$rawUrl"
        }
        withLink(
            LinkAnnotation.Url(
                url = href,
                styles = TextLinkStyles(
                    style = SpanStyle(
                        color = AccentBlue,
                        textDecoration = TextDecoration.Underline,
                        fontStyle = if (italic) FontStyle.Italic else FontStyle.Normal
                    )
                )
            )
        ) {
            append(rawUrl)
        }
        lastEnd = matcher.end()
    }
    if (lastEnd < text.length) {
        withStyle(SpanStyle(color = baseColor, fontStyle = if (italic) FontStyle.Italic else FontStyle.Normal)) {
            append(text.substring(lastEnd))
        }
    }
}

private val previewBitmapCache = object : LruCache<String, Bitmap>(24 * 1024 * 1024) {
    override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
}
private val failedPreviewUrls = LruCache<String, Boolean>(200)
private val previewUrlRegex = Regex("""https?://[^\s<>"')\]]+""", RegexOption.IGNORE_CASE)

@Composable
private fun LinkImagePreview(rawUrl: String, proxyUrl: String) {
    val context = LocalContext.current
    var bitmap by remember(proxyUrl) { mutableStateOf(previewBitmapCache.get(proxyUrl)) }
    var failed by remember(proxyUrl) { mutableStateOf(failedPreviewUrls.get(proxyUrl) == true) }

    LaunchedEffect(proxyUrl) {
        if (bitmap != null || failed) return@LaunchedEffect
        val loaded = withContext(Dispatchers.IO) {
            try {
                val conn = (URL(proxyUrl).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 6000
                    readTimeout = 8000
                    instanceFollowRedirects = true
                }
                if (conn.responseCode != 200) {
                    conn.disconnect()
                    return@withContext null
                }
                val bytes = conn.inputStream.use { it.readBytes() }
                conn.disconnect()
                if (bytes.isEmpty()) return@withContext null
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
                var sample = 1
                while (bounds.outWidth / sample > 960 || bounds.outHeight / sample > 960) {
                    sample *= 2
                }
                val opts = BitmapFactory.Options().apply { inSampleSize = sample }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
            } catch (_: Exception) {
                null
            }
        }
        if (loaded != null) {
            previewBitmapCache.put(proxyUrl, loaded)
            bitmap = loaded
        } else {
            failedPreviewUrls.put(proxyUrl, true)
            failed = true
        }
    }

    bitmap?.let { bmp ->
        Spacer(Modifier.height(4.dp))
        Image(
            bitmap = bmp.asImageBitmap(),
            contentDescription = "Podgląd obrazka",
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .fillMaxWidth(0.75f)
                .heightIn(min = 60.dp, max = 180.dp)
                .clip(RoundedCornerShape(8.dp))
                .clickable {
                    try {
                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(rawUrl)))
                    } catch (_: Exception) {}
                }
        )
    }
}

@Composable
private fun MentionsListDialog(
    channelTarget: String,
    mentions: List<ChatMessage>,
    onDismiss: () -> Unit,
    onJump: (ChatMessage) -> Unit,
    onClearAll: () -> Unit
) {
        val DS = LocalStrings.current
        AlertDialog(
            onDismissRequest = onDismiss,
            properties = DialogProperties(usePlatformDefaultWidth = false),
            modifier = Modifier.fillMaxWidth(0.9f),
            containerColor = SurfaceDark,
            title = {
                Text(
                    DS.mentionsTitle(channelTarget, mentions.size),
                    color = HighlightBar,
                    fontSize = 17.sp
                )
            },
            text = {
                Column(
                    modifier = Modifier
                        .heightIn(max = DialogMaxHeight)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (mentions.isEmpty()) {
                        Text(DS.noUnreadMentions, color = TextMuted, fontSize = 13.sp)
                    } else {
                    mentions.forEach { m ->
                        Surface(
                            color = BgDark,
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onJump(m) }
                        ) {
                            Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)) {
                                Row(
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        "<${m.nick}>",
                                        color = HighlightBar,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Text(
                                        formatTime(m.ts),
                                        color = TextMuted,
                                        fontSize = 11.sp,
                                        fontFamily = FontFamily.Monospace
                                    )
                                }
                                Text(
                                    m.text,
                                    color = TextPrimary,
                                    fontSize = 12.sp,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            if (mentions.isNotEmpty()) {
                TextButton(onClick = onClearAll) {
                    Text("Wyczyść", color = AccentRed)
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Zamknij") }
        }
    )
}

@Composable
private fun HapticsSettingsDialog(
    initial: HapticSettings,
    onDismiss: () -> Unit,
    onSave: (HapticSettings) -> Unit
) {
    val DS = LocalStrings.current
    var enabled by remember(initial) { mutableStateOf(initial.enabled) }
    var onLongPress by remember(initial) { mutableStateOf(initial.onLongPress) }
    var onSend by remember(initial) { mutableStateOf(initial.onSend) }
    var onAction by remember(initial) { mutableStateOf(initial.onAction) }
    var onSwitchChannel by remember(initial) { mutableStateOf(initial.onSwitchChannel) }
    var onHighlight by remember(initial) { mutableStateOf(initial.onHighlight) }
    var onPmMessage by remember(initial) { mutableStateOf(initial.onPmMessage) }

    AlertDialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
        modifier = Modifier.fillMaxWidth(0.9f),
        containerColor = SurfaceDark,
        title = { Text(DS.hapticsTitle, color = AccentBlue, fontSize = 17.sp) },
        text = {
            Column(
                modifier = Modifier
                    .heightIn(max = DialogMaxHeight)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                SwitchRow(DS.hapticsMaster, enabled) { enabled = it }
                HorizontalDivider(color = SurfaceElevated, modifier = Modifier.padding(vertical = 4.dp))
                Text(DS.hapticsSecIncoming, fontSize = 10.sp, fontWeight = FontWeight.Bold, color = TextMuted)
                SwitchRow(DS.hapticsHighlight, onHighlight, enabled) { onHighlight = it }
                SwitchRow(DS.hapticsPm, onPmMessage, enabled) { onPmMessage = it }
                HorizontalDivider(color = SurfaceElevated, modifier = Modifier.padding(vertical = 4.dp))
                Text(DS.hapticsSecTouch, fontSize = 10.sp, fontWeight = FontWeight.Bold, color = TextMuted)
                SwitchRow(DS.hapticsLongPress, onLongPress, enabled) { onLongPress = it }
                SwitchRow(DS.hapticsSend, onSend, enabled) { onSend = it }
                SwitchRow(DS.hapticsActions, onAction, enabled) { onAction = it }
                SwitchRow(DS.hapticsSwitch, onSwitchChannel, enabled) { onSwitchChannel = it }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onSave(
                        HapticSettings(
                            enabled = enabled,
                            onLongPress = onLongPress,
                            onSend = onSend,
                            onAction = onAction,
                            onSwitchChannel = onSwitchChannel,
                            onHighlight = onHighlight,
                            onPmMessage = onPmMessage
                        )
                    )
                }
            ) { Text(DS.save) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(DS.cancel) }
        }
    )
}

@Composable
private fun AboutDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val versionName = remember {
        try {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "1.22"
        } catch (_: Exception) {
            "1.22"
        }
    }
    var checking by remember { mutableStateOf(false) }
    var updateStatus by remember { mutableStateOf<String?>(null) }
    var updateUrl by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val repoUrl = "https://github.com/pajretX/IrssiDroid"

    fun parseVersionParts(v: String): List<Int> =
        v.trim().removePrefix("v").removePrefix("V")
            .split(".", "-", "_")
            .mapNotNull { it.toIntOrNull() }

    fun isNewerVersion(remote: String, local: String): Boolean {
        val r = parseVersionParts(remote)
        val l = parseVersionParts(local)
        val n = maxOf(r.size, l.size)
        for (i in 0 until n) {
            val rv = r.getOrElse(i) { 0 }
            val lv = l.getOrElse(i) { 0 }
            if (rv != lv) return rv > lv
        }
        return false
    }

        val DS = LocalStrings.current
        AlertDialog(
            onDismissRequest = onDismiss,
            properties = DialogProperties(usePlatformDefaultWidth = false),
            modifier = Modifier.fillMaxWidth(0.9f),
            containerColor = SurfaceDark,
            title = {
                Column {
                    Text("IrssiDroid by pajretX", color = AccentBlue, fontSize = 19.sp, fontWeight = FontWeight.Bold)
                    Text(DS.aboutVersion(versionName), color = TextMuted, fontSize = 12.sp, fontFamily = FontFamily.Monospace)
                }
            },
            text = {
                Column(
                    modifier = Modifier
                        .heightIn(max = DialogMaxHeight)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        DS.aboutDesc,
                        color = TextPrimary,
                        fontSize = 13.sp,
                        lineHeight = 18.sp
                    )
                    Text(
                        DS.aboutLicense,
                        color = TextMuted,
                        fontSize = 12.sp
                    )
                Text(
                    text = repoUrl,
                    color = AccentBlue,
                    fontSize = 12.sp,
                    modifier = Modifier.clickable {
                        try {
                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(repoUrl)))
                        } catch (_: Exception) {}
                    }
                )
                HorizontalDivider(color = SurfaceElevated)
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        enabled = !checking,
                        onClick = {
                            checking = true
                            updateStatus = null
                            updateUrl = null
                            scope.launch {
                                val res = withContext(Dispatchers.IO) {
                                    try {
                                        val conn = (URL("https://api.github.com/repos/pajretX/IrssiDroid/releases/latest").openConnection() as HttpURLConnection).apply {
                                            connectTimeout = 6000
                                            readTimeout = 8000
                                            setRequestProperty("Accept", "application/vnd.github+json")
                                            setRequestProperty("User-Agent", "IrssiDroid/$versionName")
                                        }
                                        val code = conn.responseCode
                                        if (code == 404 || code == 403) {
                                            conn.disconnect()
                                            return@withContext Triple("Brak dostępu do release'ów (repo prywatne lub limit API).", null, false)
                                        }
                                        if (code != 200) {
                                            conn.disconnect()
                                            return@withContext Triple("Nie udało się sprawdzić (HTTP $code).", null, false)
                                        }
                                        val body = conn.inputStream.bufferedReader().use { it.readText() }
                                        conn.disconnect()
                                        val obj = org.json.JSONObject(body)
                                        val tag = obj.optString("tag_name")
                                        var dlUrl = obj.optString("html_url").ifBlank { "$repoUrl/releases/latest" }
                                        val assets = obj.optJSONArray("assets")
                                        if (assets != null) {
                                            for (i in 0 until assets.length()) {
                                                val a = assets.optJSONObject(i) ?: continue
                                                if (a.optString("name").endsWith(".apk", ignoreCase = true)) {
                                                    dlUrl = a.optString("browser_download_url").ifBlank { dlUrl }
                                                    break
                                                }
                                            }
                                        }
                                        if (tag.isNotBlank() && isNewerVersion(tag, versionName)) {
                                            Triple("Dostępna nowa wersja: $tag", dlUrl, true)
                                        } else {
                                            Triple("Masz najnowszą wersję (v$versionName).", null, false)
                                        }
                                    } catch (_: Exception) {
                                        Triple("Błąd połączenia z GitHubem.", null, false)
                                    }
                                }
                                checking = false
                                updateStatus = res.first
                                updateUrl = res.second
                            }
                        }
                    ) {
                        Text(if (checking) "Sprawdzanie..." else "Sprawdź aktualizacje", fontSize = 12.sp)
                    }
                    if (updateUrl != null) {
                        TextButton(onClick = {
                            try {
                                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(updateUrl!!)))
                            } catch (_: Exception) {}
                        }) {
                            Text("Pobierz", color = AccentGreen, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
                if (updateStatus != null) {
                    Text(
                        updateStatus!!,
                        color = if (updateUrl != null) AccentGreen else TextMuted,
                        fontSize = 12.sp
                    )
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Zamknij") }
        }
    )
}

@Composable
private fun DccFilesDialog(
    offers: List<DccOffer>,
    files: List<DccFile>,
    onDismiss: () -> Unit,
    onRefresh: () -> Unit,
    onAccept: (DccOffer) -> Unit,
    onReject: (DccOffer) -> Unit,
    onDownload: (String) -> Unit,
    onDelete: (String) -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
        modifier = Modifier.fillMaxWidth(0.9f),
        containerColor = SurfaceDark,
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Pliki DCC", color = AccentBlue, fontSize = 17.sp)
                IconButton(onClick = onRefresh) {
                    Icon(Icons.Default.Refresh, contentDescription = "Odśwież", tint = AccentBlue)
                }
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .heightIn(max = DialogMaxHeight)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (offers.isNotEmpty()) {
                    Text("Oczekujące oferty:", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = HighlightBar)
                    offers.forEach { o ->
                        Surface(color = BgDark, shape = RoundedCornerShape(8.dp), modifier = Modifier.fillMaxWidth()) {
                            Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(o.file, color = TextPrimary, fontSize = 13.sp, fontFamily = FontFamily.Monospace)
                                Text("Od: ${o.nick} (${o.network}) • ${formatBytes(o.size)}", color = TextMuted, fontSize = 11.sp)
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    TextButton(onClick = { onAccept(o) }) { Text("Akceptuj", color = AccentGreen, fontSize = 12.sp) }
                                    TextButton(onClick = { onReject(o) }) { Text("Odrzuć", color = AccentRed, fontSize = 12.sp) }
                                }
                            }
                        }
                    }
                    HorizontalDivider(color = SurfaceElevated)
                }
                Text("Odebrane pliki (${files.size}):", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = TextMuted)
                if (files.isEmpty()) {
                    Text("Brak odebranych plików w katalogu DCC.", color = TextMuted, fontSize = 12.sp)
                } else {
                    files.forEach { f ->
                        Surface(color = BgDark, shape = RoundedCornerShape(8.dp), modifier = Modifier.fillMaxWidth()) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(f.name, color = TextPrimary, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, fontFamily = FontFamily.Monospace)
                                    Text(formatBytes(f.size), color = TextMuted, fontSize = 10.sp)
                                }
                                TextButton(onClick = { onDownload(f.name) }) { Text("Pobierz", color = AccentBlue, fontSize = 11.sp) }
                                TextButton(onClick = { onDelete(f.name) }) { Text("Usuń", color = AccentRed, fontSize = 11.sp) }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Zamknij") }
        }
    )
}

@Composable
private fun MessageRow(
    msg: ChatMessage,
    nickItem: NickItem? = null,
    mark: NickMark? = null,
    fontScale: Float = 1.0f,
    previewsEnabled: Boolean = false,
    previewUrlProvider: (String) -> String = { "" },
    onNickClick: (String) -> Unit = {}
) {
    val timeStr = formatTime(msg.ts)
    val customColor = mark?.colorHex?.takeIf { it.isNotBlank() }?.let { parseHexColor(it) }?.let { ensureReadable(it) }
    val resolvedNickColor = when {
        customColor != null -> customColor
        msg.kind == "own" || msg.kind == "own_action" -> OwnNickColor
        nickItem != null -> roleColor(nickItem)
        else -> NickRegular
    }
    // Slightly softer/tinted shade of the nick color for message body across ALL themes
    val resolvedTextColor = when {
        customColor != null -> lerp(customColor, TextPrimary, 0.35f)
        msg.kind == "own" || msg.kind == "own_action" -> lerp(OwnNickColor, TextPrimary, 0.55f)
        nickItem != null && (nickItem.op || nickItem.halfop || nickItem.voice) -> lerp(resolvedNickColor, TextPrimary, 0.55f)
        else -> TextPrimary
    }
    val bg = when {
        mark?.highlightBg == true && customColor != null -> customColor.copy(alpha = 0.14f)
        msg.isHighlight && msg.kind != "own" -> HighlightBg
        else -> Color.Transparent
    }
    val barColor = when {
        mark?.highlightBg == true && customColor != null -> customColor
        msg.isHighlight && msg.kind != "own" -> HighlightBar
        else -> null
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(bg)
            .padding(horizontal = 12.dp, vertical = if (msg.kind == "event") 2.dp else 4.dp)
    ) {
        if (barColor != null) {
            Box(
                modifier = Modifier
                    .width(3.dp)
                    .height(18.dp)
                    .background(barColor)
            )
            Spacer(Modifier.width(6.dp))
        }

        val line = buildAnnotatedString {
            withStyle(SpanStyle(color = TextMuted, fontSize = (11f * fontScale).sp, fontFamily = FontFamily.Monospace)) {
                append("$timeStr ")
            }
            when (msg.kind) {
                "event" -> {
                    val eventText = localizeEventText(msg.text, LocalStrings.current.isEn)
                    withStyle(SpanStyle(color = customColor ?: TextMuted, fontSize = (12f * fontScale).sp, fontStyle = FontStyle.Italic)) {
                        append("* ${msg.nick} $eventText")
                    }
                }
                "action", "own_action" -> {
                    withLink(
                        LinkAnnotation.Clickable(
                            tag = "nick",
                            styles = TextLinkStyles(
                                style = SpanStyle(
                                    color = resolvedNickColor,
                                    fontWeight = FontWeight.Bold,
                                    fontStyle = FontStyle.Italic
                                )
                            ),
                            linkInteractionListener = { onNickClick(msg.nick) }
                        )
                    ) {
                        append("* ${msg.nick} ")
                    }
                    appendWithLinks(msg.text, resolvedTextColor, italic = true)
                }
                "notice" -> {
                    withLink(
                        LinkAnnotation.Clickable(
                            tag = "nick",
                            styles = TextLinkStyles(
                                style = SpanStyle(color = HighlightBar, fontWeight = FontWeight.Bold)
                            ),
                            linkInteractionListener = { onNickClick(msg.nick) }
                        )
                    ) {
                        append("-${msg.nick}- ")
                    }
                    appendWithLinks(msg.text, resolvedTextColor)
                }
                else -> {
                    withLink(
                        LinkAnnotation.Clickable(
                            tag = "nick",
                            styles = TextLinkStyles(
                                style = SpanStyle(color = resolvedNickColor, fontWeight = FontWeight.SemiBold)
                            ),
                            linkInteractionListener = { onNickClick(msg.nick) }
                        )
                    ) {
                        append("<${msg.nick}> ")
                    }
                    appendWithLinks(msg.text, resolvedTextColor)
                }
            }
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = line,
                fontSize = (14f * fontScale).sp,
                lineHeight = (19f * fontScale).sp,
                fontFamily = if (ForceMonospace) FontFamily.Monospace else FontFamily.Default
            )
            if (previewsEnabled) {
                val urls = remember(msg.id, msg.text) {
                    previewUrlRegex.findAll(msg.text).map { it.value.trimEnd('.', ',', ';', ')', ']') }.distinct().take(2).toList()
                }
                urls.forEach { rawUrl ->
                    val proxy = previewUrlProvider(rawUrl)
                    if (proxy.isNotBlank()) {
                        LinkImagePreview(rawUrl = rawUrl, proxyUrl = proxy)
                    }
                }
            }
        }
    }
}

@Composable
private fun NotificationSettingsDialog(
    initial: NotifySettings,
    statusMessage: String?,
    onDismiss: () -> Unit,
    onSave: (NotifySettings) -> Unit,
    onTest: () -> Unit
) {
    var enabled by remember(initial) { mutableStateOf(initial.enabled) }
    var notifyPm by remember(initial) { mutableStateOf(initial.notifyPm) }
    var notifyHighlight by remember(initial) { mutableStateOf(initial.notifyHighlight) }
    var notifyAll by remember(initial) { mutableStateOf(initial.notifyAll) }
    var notifyWhenShellActive by remember(initial) { mutableStateOf(initial.notifyWhenShellActive) }
    var otrNoLog by remember(initial) { mutableStateOf(initial.otrNoLog) }
    var keywords by remember(initial) { mutableStateOf(initial.keywords) }
    var topic by remember(initial) { mutableStateOf(initial.topic) }

    AlertDialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
        modifier = Modifier.fillMaxWidth(0.9f),
        containerColor = SurfaceDark,
        title = { Text("Powiadomienia (Ntfy)", color = TextPrimary) },
        text = {
            Column(
                modifier = Modifier
                    .heightIn(max = DialogMaxHeight)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                SwitchRow("Włącz powiadomienia Ntfy", enabled) { enabled = it }
                SwitchRow("Wiadomości prywatne (PM)", notifyPm, enabled) { notifyPm = it }
                SwitchRow("Highlight nicka / słowa kluczowe", notifyHighlight, enabled) { notifyHighlight = it }
                SwitchRow("Wszystkie wiadomości na kanałach", notifyAll, enabled) { notifyAll = it }
                SwitchRow("Wysyłaj powiadomienia przy aktywnej sesji shell", notifyWhenShellActive, enabled) { notifyWhenShellActive = it }
                SwitchRow("Nie zapisuj rozmów OTR w SQLite", otrNoLog) { otrNoLog = it }
                Spacer(Modifier.height(4.dp))
                OutlinedTextField(
                    value = keywords,
                    onValueChange = { keywords = it },
                    label = { Text("Słowa kluczowe (po przecinku)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = topic,
                    onValueChange = { topic = it },
                    label = { Text("Topic Ntfy (np. IRC)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                if (!statusMessage.isNullOrBlank()) {
                    Text(statusMessage, fontSize = 12.sp, color = AccentGreen)
                }
                TextButton(onClick = onTest) {
                    Text("Wyślij testowe powiadomienie", color = AccentBlue)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onSave(
                        NotifySettings(
                            enabled = enabled,
                            notifyPm = notifyPm,
                            notifyHighlight = notifyHighlight,
                            notifyAll = notifyAll,
                            notifyWhenShellActive = notifyWhenShellActive,
                            otrNoLog = otrNoLog,
                            keywords = keywords,
                            topic = topic
                        )
                    )
                }
            ) {
                Text("Zapisz")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Zamknij")
            }
        }
    )
}

@Composable
private fun SwitchRow(
    label: String,
    checked: Boolean,
    enabled: Boolean = true,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            label,
            color = if (enabled) TextPrimary else TextMuted,
            fontSize = 13.sp,
            modifier = Modifier.weight(1f).padding(end = 8.dp)
        )
        Switch(checked = checked, onCheckedChange = onCheckedChange, enabled = enabled)
    }
}

@Composable
private fun ChannelNotifyDialog(
    channel: ChannelInfo,
    previewOverride: Boolean?,
    globalPreviewsEnabled: Boolean,
    pmHapticOverride: Boolean? = null,
    globalPmHapticEnabled: Boolean = true,
    onDismiss: () -> Unit,
    onSelectMode: (String) -> Unit,
    onSelectPreview: (Boolean?) -> Unit,
    onSelectPmHaptic: (Boolean?) -> Unit = {}
) {
    val DS = LocalStrings.current
    val options = listOf(
        "default" to DS.notifyDefault,
        "mentions" to DS.notifyMentions,
        "all" to DS.notifyAll,
        "mute" to DS.notifyMute
    )
    AlertDialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
        modifier = Modifier.fillMaxWidth(0.9f),
        containerColor = SurfaceDark,
        title = { Text(DS.optionsTitle(channel.target), color = TextPrimary, fontSize = 17.sp) },
        text = {
            Column(
                modifier = Modifier
                    .heightIn(max = DialogMaxHeight)
                    .verticalScroll(rememberScrollState())
            ) {
                Text(DS.notifySection, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = TextMuted)
                options.forEach { (mode, label) ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onSelectMode(mode) }
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(
                            selected = channel.notifyMode == mode,
                            onClick = { onSelectMode(mode) }
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(label, color = TextPrimary, fontSize = 14.sp)
                    }
                }
                HorizontalDivider(color = SurfaceElevated, modifier = Modifier.padding(vertical = 8.dp))
                Text(
                    "Podgląd miniatur obrazków (globalnie: ${if (globalPreviewsEnabled) "wł." else "wył."})",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    color = TextMuted
                )
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    val pOpts: List<Pair<Boolean?, String>> = listOf(null to "Globalne", true to "Włączone", false to "Wyłączone")
                    pOpts.forEach { (valOpt, lbl) ->
                        FilterChip(
                            selected = previewOverride == valOpt,
                            onClick = { onSelectPreview(valOpt) },
                            label = { Text(lbl, fontSize = 11.sp) }
                        )
                    }
                }
                if (channel.isPm) {
                    HorizontalDivider(color = SurfaceElevated, modifier = Modifier.padding(vertical = 8.dp))
                    Text(
                        "Wibracje przy nowej wiadomości PM (globalnie: ${if (globalPmHapticEnabled) "wł." else "wył."})",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = TextMuted
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        val hOpts: List<Pair<Boolean?, String>> = listOf(null to "Globalne", true to "Włączone", false to "Wyłączone")
                        hOpts.forEach { (valOpt, lbl) ->
                            FilterChip(
                                selected = pmHapticOverride == valOpt,
                                onClick = { onSelectPmHaptic(valOpt) },
                                label = { Text(lbl, fontSize = 11.sp) }
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Anuluj")
            }
        }
    )
}

@Composable
private fun SettingsScreen(
    initialUrl: String,
    initialToken: String,
    lastError: String?,
    onSave: (String, String) -> Unit,
    onCancel: (() -> Unit)?
) {
    var url by remember { mutableStateOf(initialUrl) }
    var tok by remember { mutableStateOf(initialToken) }
    var showToken by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(BgDark)
            .statusBarsPadding()
            .padding(24.dp),
        verticalArrangement = Arrangement.Center
    ) {
        Text("IrssiDroid", fontSize = 28.sp, fontWeight = FontWeight.Bold, color = AccentBlue)
        Text("Połącz ze swoją sesją irssi (tmux)", fontSize = 14.sp, color = TextMuted)
        Spacer(Modifier.height(24.dp))

        OutlinedTextField(
            value = url,
            onValueChange = { url = it },
            label = { Text("Adres serwera (HTTPS)") },
            placeholder = { Text("https://irc.example.com") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(12.dp))
        OutlinedTextField(
            value = tok,
            onValueChange = { tok = it },
            label = { Text("Token dostępu (Bearer)") },
            singleLine = true,
            visualTransformation = if (showToken) VisualTransformation.None else PasswordVisualTransformation(),
            trailingIcon = {
                TextButton(onClick = { showToken = !showToken }) {
                    Text(if (showToken) "Ukryj" else "Pokaż", fontSize = 11.sp)
                }
            },
            modifier = Modifier.fillMaxWidth()
        )
        if (!lastError.isNullOrBlank()) {
            Spacer(Modifier.height(10.dp))
            Text(lastError, color = AccentRed, fontSize = 12.sp)
        }
        Spacer(Modifier.height(20.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(
                onClick = { onSave(url, tok) },
                enabled = url.isNotBlank() && tok.isNotBlank(),
                modifier = Modifier.weight(1f)
            ) {
                Text("Zapisz i połącz")
            }
            if (onCancel != null) {
                OutlinedButton(onClick = onCancel) {
                    Text("Anuluj")
                }
            }
        }
    }
}

@Composable
private fun AutoopDialog(
    entries: List<AutoopEntry>,
    defaultChannel: String,
    prefillMask: String? = null,
    prefillChannel: String? = null,
    onDismiss: () -> Unit,
    onAdd: (String, String, Boolean) -> Unit,
    onUpdate: (Int, String, String, Boolean) -> Unit,
    onDelete: (Int) -> Unit
) {
    var editingIndex by remember { mutableStateOf<Int?>(null) }
    var mask by remember(prefillMask) { mutableStateOf(prefillMask ?: "") }
    var channels by remember(prefillChannel) { mutableStateOf(prefillChannel ?: defaultChannel) }
    var dynamic by remember { mutableStateOf(false) }
    var pendingGlobalConfirm by remember { mutableStateOf<Triple<String, String, Boolean>?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
        modifier = Modifier.fillMaxWidth(0.9f),
        containerColor = SurfaceDark,
        title = { Text("Lista autoop (${entries.size})", color = AccentBlue) },
        text = {
            Column(
                modifier = Modifier
                    .heightIn(max = DialogMaxHeight)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                entries.forEach { e ->
                    Surface(color = SurfaceElevated, shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(10.dp)) {
                            Text(e.mask, color = TextPrimary, fontFamily = FontFamily.Monospace, fontSize = 12.sp)
                            Text(
                                "${e.channels}" + if (e.dynamic) " • dynamiczny" else "",
                                color = TextMuted,
                                fontSize = 11.sp
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                TextButton(onClick = {
                                    editingIndex = e.index
                                    mask = e.mask
                                    channels = e.channels
                                    dynamic = e.dynamic
                                }) { Text("Edytuj", fontSize = 11.sp, color = AccentBlue) }
                                TextButton(onClick = { onDelete(e.index) }) {
                                    Text("Usuń", fontSize = 11.sp, color = AccentRed)
                                }
                            }
                        }
                    }
                }
                HorizontalDivider(color = SurfaceElevated)
                Text(
                    if (editingIndex != null) "Edycja wpisu #${editingIndex!! + 1}" else "Dodaj nowy wpis",
                    color = TextPrimary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold
                )
                OutlinedTextField(
                    value = mask,
                    onValueChange = { mask = it },
                    label = { Text("Maska (np. *!ident@host.com)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = channels,
                    onValueChange = { channels = it },
                    label = { Text("Kanały (puste = globalny)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                SwitchRow("Dynamiczny host", dynamic) { dynamic = it }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        enabled = mask.isNotBlank(),
                        onClick = {
                            val chTrim = channels.trim()
                            val isGlobal = chTrim.isEmpty() || chTrim == "*"
                            if (isGlobal) {
                                pendingGlobalConfirm = Triple(mask.trim(), "*", dynamic)
                            } else {
                                val idx = editingIndex
                                if (idx != null) {
                                    onUpdate(idx, mask.trim(), chTrim, dynamic)
                                } else {
                                    onAdd(mask.trim(), chTrim, dynamic)
                                }
                                editingIndex = null
                                mask = ""
                                channels = defaultChannel
                                dynamic = false
                            }
                        }
                    ) { Text(if (editingIndex != null) "Zapisz" else "Dodaj") }
                    if (editingIndex != null) {
                        TextButton(onClick = {
                            editingIndex = null
                            mask = ""
                            channels = defaultChannel
                            dynamic = false
                        }) { Text("Anuluj") }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Zamknij") }
        }
    )

    pendingGlobalConfirm?.let { (m, ch, dyn) ->
        AlertDialog(
            onDismissRequest = { pendingGlobalConfirm = null },
            containerColor = SurfaceDark,
            title = { Text("UWAGA: wpis globalny!", color = AccentRed) },
            text = {
                Text(
                    "Ten wpis ($m) nie ma podanego kanału — użytkownik dostanie opa na wszystkich kanałach. Czy na pewno chcesz kontynuować?",
                    color = TextPrimary,
                    fontSize = 13.sp
                )
            },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = AccentRed, contentColor = Color.White),
                    onClick = {
                        val idx = editingIndex
                        if (idx != null) {
                            onUpdate(idx, m, ch, dyn)
                        } else {
                            onAdd(m, ch, dyn)
                        }
                        pendingGlobalConfirm = null
                        editingIndex = null
                        mask = ""
                        channels = defaultChannel
                        dynamic = false
                    }
                ) { Text("Tak, dodaj globalnie") }
            },
            dismissButton = {
                TextButton(onClick = { pendingGlobalConfirm = null }) { Text("Anuluj") }
            }
        )
    }
}

@Composable
private fun ScriptsDialog(
    scripts: List<ScriptInfo>,
    catalog: List<CatalogScript>,
    catalogLoading: Boolean,
    onDismiss: () -> Unit,
    onRefresh: () -> Unit,
    onAction: (String, String) -> Unit,
    onToggleAutorun: (String, Boolean) -> Unit,
    onDelete: (String) -> Unit,
    onSearchCatalog: (String) -> Unit,
    onInstall: (String) -> Unit
) {
    var tab by remember { mutableIntStateOf(0) }
    var search by remember { mutableStateOf("") }
    var helpScript by remember { mutableStateOf<ScriptInfo?>(null) }
    val clipboardManager = LocalClipboardManager.current
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val isLandscape = configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
    DialogMaxHeight = if (isLandscape) {
        (configuration.screenHeightDp - 205).coerceIn(120, 260).dp
    } else {
        (configuration.screenHeightDp - 260).coerceIn(300, 520).dp
    }

    LaunchedEffect(tab) {
        if (tab == 1 && catalog.isEmpty()) {
            onSearchCatalog(search)
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
        modifier = Modifier.fillMaxWidth(0.9f),
        containerColor = SurfaceDark,
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(if (tab == 0) "Skrypty (${scripts.size})" else "Katalog scripts.irssi.org", color = AccentBlue, fontSize = 16.sp)
                IconButton(onClick = { if (tab == 0) onRefresh() else onSearchCatalog(search) }) {
                    Icon(Icons.Default.Refresh, contentDescription = "Odśwież", tint = AccentBlue)
                }
            }
        },
        text = {
            Column(modifier = Modifier.heightIn(max = DialogMaxHeight)) {
                TabRow(selectedTabIndex = tab, containerColor = SurfaceDark, contentColor = AccentBlue) {
                    Tab(selected = tab == 0, onClick = { tab = 0 }, text = { Text("Zainstalowane", fontSize = 12.sp) })
                    Tab(selected = tab == 1, onClick = { tab = 1 }, text = { Text("Katalog", fontSize = 12.sp) })
                }
                Spacer(Modifier.height(8.dp))

                if (tab == 0) {
                    Column(
                        modifier = Modifier.verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        scripts.forEach { s ->
                            Surface(color = SurfaceElevated, shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth()) {
                                Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
                                    // Row 1: filename + status
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text(
                                            s.name,
                                            color = TextPrimary,
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            fontFamily = FontFamily.Monospace,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f).padding(end = 8.dp)
                                        )
                                        Text(
                                            if (s.loaded) "załadowany" else "niezaładowany",
                                            color = if (s.loaded) AccentGreen else TextMuted,
                                            fontSize = 11.sp,
                                            maxLines = 1
                                        )
                                    }
                                    // Row 2: autorun toggle
                                    Row(
                                        modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text("Autostart (autorun)", fontSize = 12.sp, color = TextMuted)
                                        Switch(
                                            checked = s.autorun,
                                            enabled = !s.protected,
                                            onCheckedChange = { onToggleAutorun(s.name, it) }
                                        )
                                    }
                                    HorizontalDivider(color = BgDark, modifier = Modifier.padding(vertical = 4.dp))
                                    // Row 3: full-width action buttons (never wrap)
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceEvenly,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        if (s.description.isNotBlank() || s.commands.isNotEmpty()) {
                                            TextButton(
                                                onClick = { helpScript = s },
                                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp)
                                            ) {
                                                Text("Komendy", fontSize = 11.sp, color = TextPrimary, maxLines = 1)
                                            }
                                        }
                                        if (s.loaded) {
                                            TextButton(
                                                onClick = { onAction(s.name, "reload") },
                                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp)
                                            ) {
                                                Text("Przeładuj", fontSize = 11.sp, color = AccentBlue, maxLines = 1)
                                            }
                                            if (!s.protected) {
                                                TextButton(
                                                    onClick = { onAction(s.name, "unload") },
                                                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp)
                                                ) {
                                                    Text("Wyładuj", fontSize = 11.sp, color = HighlightBar, maxLines = 1)
                                                }
                                            }
                                        } else {
                                            TextButton(
                                                onClick = { onAction(s.name, "load") },
                                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp)
                                            ) {
                                                Text("Załaduj", fontSize = 11.sp, color = AccentGreen, maxLines = 1)
                                            }
                                        }
                                        if (!s.protected) {
                                            TextButton(
                                                onClick = { onDelete(s.name) },
                                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp)
                                            ) {
                                                Text("Usuń", fontSize = 11.sp, color = AccentRed, maxLines = 1)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedTextField(
                            value = search,
                            onValueChange = { search = it },
                            label = { Text("Szukaj skryptu...") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        Button(onClick = { onSearchCatalog(search) }) {
                            Text("Szukaj", fontSize = 11.sp)
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    if (catalogLoading) {
                        Text("Ładowanie katalogu...", color = TextMuted, fontSize = 12.sp)
                    } else {
                        Column(
                            modifier = Modifier.verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            catalog.forEach { item ->
                                Surface(color = SurfaceElevated, shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth()) {
                                    Column(modifier = Modifier.padding(10.dp)) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(item.filename, color = TextPrimary, fontSize = 13.sp, fontFamily = FontFamily.Monospace)
                                            if (item.version.isNotBlank()) {
                                                Text("v${item.version}", color = TextMuted, fontSize = 10.sp)
                                            }
                                        }
                                        if (item.description.isNotBlank()) {
                                            Text(item.description, color = TextMuted, fontSize = 11.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                        }
                                        Spacer(Modifier.height(4.dp))
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(
                                                when {
                                                    item.installed -> "Zainstalowany"
                                                    item.missingModules.isNotEmpty() -> "Brak: ${item.missingModules.joinToString(", ")}"
                                                    else -> "Gotowy do instalacji"
                                                },
                                                color = when {
                                                    item.installed -> AccentBlue
                                                    item.missingModules.isNotEmpty() -> HighlightBar
                                                    else -> AccentGreen
                                                },
                                                fontSize = 10.sp,
                                                modifier = Modifier.weight(1f)
                                            )
                                            if (!item.installed) {
                                                TextButton(
                                                    enabled = item.missingModules.isEmpty(),
                                                    onClick = { onInstall(item.filename) }
                                                ) {
                                                    Text(
                                                        "Zainstaluj",
                                                        fontSize = 11.sp,
                                                        color = if (item.missingModules.isEmpty()) AccentGreen else TextMuted
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Zamknij") }
        }
    )

    helpScript?.let { hs ->
        AlertDialog(
            onDismissRequest = { helpScript = null },
            containerColor = SurfaceDark,
            title = {
                Column {
                    Text(hs.name, color = AccentBlue, fontFamily = FontFamily.Monospace, fontSize = 16.sp)
                    if (hs.version.isNotBlank()) {
                        Text("wersja ${hs.version}", color = TextMuted, fontSize = 11.sp)
                    }
                }
            },
            text = {
                Column(
                    modifier = Modifier
                        .heightIn(max = DialogMaxHeight)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (hs.description.isNotBlank()) {
                        Text(hs.description, color = TextPrimary, fontSize = 13.sp)
                    }
                    if (hs.commands.isNotEmpty()) {
                        HorizontalDivider(color = SurfaceElevated)
                        Text(
                            "Komendy (kliknij, aby skopiować):",
                            color = TextMuted,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold
                        )
                        hs.commands.forEach { cmd ->
                            Text(
                                text = cmd,
                                color = AccentGreen,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 13.sp,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        clipboardManager.setText(AnnotatedString(cmd))
                                        Toast.makeText(context, "Skopiowano: $cmd", Toast.LENGTH_SHORT).show()
                                    }
                                    .padding(vertical = 4.dp)
                            )
                        }
                    } else {
                        Text(
                            "Ten skrypt nie rejestruje żadnych własnych komend (działa automatycznie).",
                            color = TextMuted,
                            fontSize = 12.sp
                        )
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { helpScript = null }) { Text("Zamknij") }
            }
        )
    }
}

@Composable
private fun ThemePickerDialog(
    current: AppThemeId,
    onDismiss: () -> Unit,
    onSelect: (AppThemeId) -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = SurfaceDark,
        title = { Text("Motyw kolorystyczny", color = AccentBlue) },
        text = {
            Column(
                modifier = Modifier
                    .heightIn(max = DialogMaxHeight)
                    .verticalScroll(rememberScrollState())
            ) {
                AppThemeId.entries.forEach { id ->
                    val p = paletteFor(id)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onSelect(id) }
                            .padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(selected = current == id, onClick = { onSelect(id) })
                        Box(
                            modifier = Modifier
                                .size(18.dp)
                                .clip(CircleShape)
                                .background(p.bg)
                        )
                        Spacer(Modifier.width(4.dp))
                        Box(
                            modifier = Modifier
                                .size(18.dp)
                                .clip(CircleShape)
                                .background(p.accent)
                        )
                        Spacer(Modifier.width(10.dp))
                        Text(id.label, color = TextPrimary, fontSize = 14.sp)
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Zamknij") }
        }
    )
}

private fun formatBytes(bytes: Long): String = when {
    bytes >= 1024 * 1024 -> String.format(Locale.getDefault(), "%.1f MB", bytes / (1024.0 * 1024.0))
    bytes >= 1024 -> String.format(Locale.getDefault(), "%.1f KB", bytes / 1024.0)
    else -> "$bytes B"
}

@Composable
private fun LogsDialog(
    activeLogs: List<LogFileInfo>,
    archives: List<LogArchiveInfo>,
    totalBytes: Long,
    searchHits: List<LogSearchHit>,
    onDismiss: () -> Unit,
    onRefresh: () -> Unit,
    onToggle: (String, String, Boolean) -> Unit,
    onArchive: (String, String) -> Unit,
    onDelete: (String, String, Boolean) -> Unit,
    onDeleteArchive: (String) -> Unit,
    onDownload: (String) -> Unit,
    onSearch: (String) -> Unit
) {
    var tab by remember { mutableIntStateOf(0) }
    var query by remember { mutableStateOf("") }
    var confirmDelete by remember { mutableStateOf<LogFileInfo?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
        modifier = Modifier.fillMaxWidth(0.9f),
        containerColor = SurfaceDark,
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text("Logi irssi", color = AccentBlue, fontSize = 16.sp)
                    Text("Łącznie: ${formatBytes(totalBytes)}", color = TextMuted, fontSize = 11.sp)
                }
                IconButton(onClick = onRefresh) {
                    Icon(Icons.Default.Refresh, contentDescription = "Odśwież", tint = AccentBlue)
                }
            }
        },
        text = {
            Column(modifier = Modifier.heightIn(max = DialogMaxHeight)) {
                TabRow(selectedTabIndex = tab, containerColor = SurfaceDark, contentColor = AccentBlue) {
                    Tab(selected = tab == 0, onClick = { tab = 0 }, text = { Text("Aktywne", fontSize = 12.sp) })
                    Tab(selected = tab == 1, onClick = { tab = 1 }, text = { Text("Archiwum", fontSize = 12.sp) })
                }
                Spacer(Modifier.height(8.dp))

                if (tab == 0) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedTextField(
                            value = query,
                            onValueChange = { query = it },
                            label = { Text("Szukaj w logach...") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        Button(onClick = { onSearch(query) }) {
                            Text("Szukaj", fontSize = 11.sp)
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Column(
                        modifier = Modifier.verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        if (searchHits.isNotEmpty() && query.length >= 2) {
                            Text("Wyniki (${searchHits.size}):", fontSize = 11.sp, color = AccentGreen, fontWeight = FontWeight.Bold)
                            searchHits.take(25).forEach { h ->
                                Surface(color = SurfaceElevated, shape = RoundedCornerShape(8.dp), modifier = Modifier.fillMaxWidth()) {
                                    Column(modifier = Modifier.padding(8.dp)) {
                                        Text("${h.target} (${h.network})", fontSize = 10.sp, color = AccentBlue)
                                        Text(h.line, fontSize = 11.sp, color = TextPrimary, fontFamily = FontFamily.Monospace)
                                    }
                                }
                            }
                            HorizontalDivider(color = SurfaceElevated)
                        }

                        activeLogs.forEach { f ->
                            Surface(color = SurfaceElevated, shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth()) {
                                Column(modifier = Modifier.padding(10.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text("${f.target} (${f.network})", color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                                            Text(
                                                "${formatBytes(f.sizeBytes)} • ${SimpleDateFormat("dd.MM HH:mm", Locale.getDefault()).format(Date(f.modifiedTs))}",
                                                color = TextMuted,
                                                fontSize = 11.sp
                                            )
                                        }
                                        Switch(checked = f.enabled, onCheckedChange = { onToggle(f.network, f.target, it) })
                                    }
                                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                        TextButton(onClick = { onArchive(f.network, f.target) }) {
                                            Text("Archiwizuj", fontSize = 11.sp, color = HighlightBar)
                                        }
                                        TextButton(onClick = { onDownload(f.relPath) }) {
                                            Text("Pobierz", fontSize = 11.sp, color = AccentBlue)
                                        }
                                        TextButton(onClick = { confirmDelete = f }) {
                                            Text("Usuń", fontSize = 11.sp, color = AccentRed)
                                        }
                                    }
                                }
                            }
                        }
                    }
                } else {
                    Column(
                        modifier = Modifier.verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        if (archives.isEmpty()) {
                            Text("Brak zarchiwizowanych logów.", color = TextMuted, fontSize = 12.sp)
                        }
                        archives.forEach { a ->
                            Surface(color = SurfaceElevated, shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth()) {
                                Column(modifier = Modifier.padding(10.dp)) {
                                    Text(a.name, color = TextPrimary, fontSize = 12.sp, fontFamily = FontFamily.Monospace)
                                    Text(
                                        "${formatBytes(a.sizeBytes)} • ${SimpleDateFormat("dd.MM HH:mm", Locale.getDefault()).format(Date(a.modifiedTs))}",
                                        color = TextMuted,
                                        fontSize = 11.sp
                                    )
                                    Row {
                                        TextButton(onClick = { onDownload(a.relPath) }) {
                                            Text("Pobierz", fontSize = 11.sp, color = AccentBlue)
                                        }
                                        TextButton(onClick = { onDeleteArchive(a.relPath) }) {
                                            Text("Usuń", fontSize = 11.sp, color = AccentRed)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Zamknij") }
        }
    )

    confirmDelete?.let { f ->
        var clearDb by remember(f) { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { confirmDelete = null },
            containerColor = SurfaceDark,
            title = { Text("Usunąć log ${f.target}?", color = AccentRed) },
            text = {
                Column {
                    Text("Plik .log zostanie trwale usunięty z serwera.", color = TextPrimary, fontSize = 13.sp)
                    Spacer(Modifier.height(6.dp))
                    SwitchRow("Wyczyść też historię w bazie SQLite", clearDb) { clearDb = it }
                }
            },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = AccentRed, contentColor = Color.White),
                    onClick = {
                        onDelete(f.network, f.target, clearDb)
                        confirmDelete = null
                    }
                ) { Text("Usuń") }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = null }) { Text("Anuluj") }
            }
        )
    }
}

@Composable
private fun NickMarkDialog(
    network: String,
    channel: String,
    nick: String,
    existing: NickMark?,
    onDismiss: () -> Unit,
    onSave: (NickMark) -> Unit,
    onDelete: (() -> Unit)?
) {
    var colorHex by remember(existing) { mutableStateOf(existing?.colorHex?.ifBlank { "#4DABF7" } ?: "#4DABF7") }
    var highlightBg by remember(existing) { mutableStateOf(existing?.highlightBg ?: false) }
    var scopeChannel by remember(existing, channel) {
        mutableStateOf(
            when {
                existing != null && existing.scopeTarget == "*" -> ""
                existing != null -> existing.scopeTarget
                channel.startsWith("#") -> channel
                else -> ""
            }
        )
    }
    var note by remember(existing) { mutableStateOf(existing?.note ?: "") }
    var notifyMsg by remember(existing) { mutableStateOf(existing?.notifyMsg ?: false) }
    var notifyJoin by remember(existing) { mutableStateOf(existing?.notifyJoin ?: false) }
    var notifyPartQuit by remember(existing) { mutableStateOf(existing?.notifyPartQuit ?: false) }
    var notifyNick by remember(existing) { mutableStateOf(existing?.notifyNick ?: false) }

    val previewColor = parseHexColor(colorHex)?.let { ensureReadable(it) } ?: AccentBlue
    val previewText = lerp(previewColor, TextPrimary, 0.35f)

    AlertDialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
        modifier = Modifier.fillMaxWidth(0.9f),
        containerColor = SurfaceDark,
        title = { Text("Oznacz i obserwuj: $nick", color = previewColor, fontSize = 16.sp) },
        text = {
            Column(
                modifier = Modifier
                    .heightIn(max = DialogMaxHeight)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                // Live preview
                Surface(
                    color = if (highlightBg) previewColor.copy(alpha = 0.14f) else BgDark,
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = buildAnnotatedString {
                            withStyle(SpanStyle(color = previewColor, fontWeight = FontWeight.SemiBold)) {
                                append("<$nick> ")
                            }
                            withStyle(SpanStyle(color = previewText)) {
                                append("Przykładowa wiadomość")
                            }
                        },
                        fontSize = 13.sp,
                        modifier = Modifier.padding(10.dp)
                    )
                }

                Text("Paleta kolorów (auto-kontrast):", fontSize = 11.sp, color = TextMuted)
                MarkSwatches.chunked(4).forEach { row ->
                    Row(horizontalArrangement = Arrangement.SpaceEvenly, modifier = Modifier.fillMaxWidth()) {
                        row.forEach { hex ->
                            val c = parseHexColor(hex) ?: AccentBlue
                            Box(
                                modifier = Modifier
                                    .size(30.dp)
                                    .clip(CircleShape)
                                    .background(c)
                                    .clickable { colorHex = hex }
                            )
                        }
                    }
                }
                OutlinedTextField(
                    value = colorHex,
                    onValueChange = { colorHex = it.take(7) },
                    label = { Text("Własny kolor (#RRGGBB)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                SwitchRow("Podświetlaj tło wiadomości", highlightBg) { highlightBg = it }
                OutlinedTextField(
                    value = scopeChannel,
                    onValueChange = { scopeChannel = it },
                    label = { Text("#kanał (puste = globalnie)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    label = { Text("Notatka (opcjonalnie)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                HorizontalDivider(color = SurfaceElevated)
                Text("Powiadomienia Ntfy dla $nick:", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = TextMuted)
                SwitchRow("Nowa wiadomość na kanale", notifyMsg) { notifyMsg = it }
                SwitchRow("Dołączył(a) do kanału", notifyJoin) { notifyJoin = it }
                SwitchRow("Opuścił(a) kanał / sieć", notifyPartQuit) { notifyPartQuit = it }
                SwitchRow("Zmienił(a) nick", notifyNick) { notifyNick = it }

                if (onDelete != null) {
                    TextButton(onClick = onDelete) {
                        Text("Usuń oznaczenie", color = AccentRed)
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onSave(
                        NickMark(
                            network = network,
                            scopeTarget = scopeChannel.trim().ifEmpty { "*" },
                            nick = nick,
                            colorHex = colorHex.trim(),
                            highlightBg = highlightBg,
                            note = note.trim(),
                            notifyMsg = notifyMsg,
                            notifyJoin = notifyJoin,
                            notifyPartQuit = notifyPartQuit,
                            notifyNick = notifyNick
                        )
                    )
                }
            ) { Text("Zapisz") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Anuluj") }
        }
    )
}

@Composable
private fun MarksListDialog(
    marks: List<NickMark>,
    onDismiss: () -> Unit,
    onEdit: (NickMark) -> Unit,
    onDelete: (NickMark) -> Unit,
    onDeleteAll: () -> Unit
) {
    var search by remember { mutableStateOf("") }
    var confirmClearAll by remember { mutableStateOf(false) }

    val filtered = remember(marks, search) {
        val q = search.trim().lowercase()
        if (q.isEmpty()) marks
        else marks.filter {
            it.nick.lowercase().contains(q) ||
                it.scopeTarget.lowercase().contains(q) ||
                it.note.lowercase().contains(q)
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
        modifier = Modifier.fillMaxWidth(0.9f),
        containerColor = SurfaceDark,
        title = { Text("Oznaczone nicki (${marks.size})", color = AccentGreen, fontSize = 17.sp) },
        text = {
            Column(modifier = Modifier.heightIn(max = DialogMaxHeight)) {
                if (marks.isNotEmpty()) {
                    OutlinedTextField(
                        value = search,
                        onValueChange = { search = it },
                        label = { Text("Szukaj nicka / notatki...") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(8.dp))
                }
                if (filtered.isEmpty()) {
                    Text("Brak oznaczonych nicków.", color = TextMuted, fontSize = 13.sp)
                } else {
                    Column(
                        modifier = Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        filtered.forEach { m ->
                            val c = parseHexColor(m.colorHex)?.let { ensureReadable(it) } ?: AccentBlue
                            val alerts = buildList {
                                if (m.notifyMsg) add("msg")
                                if (m.notifyJoin) add("join")
                                if (m.notifyPartQuit) add("part/quit")
                                if (m.notifyNick) add("nick")
                            }
                            Surface(color = SurfaceElevated, shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth()) {
                                Column(modifier = Modifier.padding(10.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Box(
                                            modifier = Modifier
                                                .size(12.dp)
                                                .clip(CircleShape)
                                                .background(c)
                                        )
                                        Spacer(Modifier.width(8.dp))
                                        Text(m.nick, color = c, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                                        Spacer(Modifier.width(8.dp))
                                        Text(
                                            if (m.scopeTarget == "*") "globalnie" else m.scopeTarget,
                                            color = TextMuted,
                                            fontSize = 11.sp
                                        )
                                    }
                                    if (m.note.isNotBlank()) {
                                        Text(m.note, color = TextPrimary, fontSize = 11.sp)
                                    }
                                    if (alerts.isNotEmpty()) {
                                        Text("Alerty: ${alerts.joinToString(", ")}", color = HighlightBar, fontSize = 10.sp)
                                    }
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        TextButton(onClick = { onEdit(m) }) {
                                            Text("Edytuj", fontSize = 11.sp, color = AccentBlue)
                                        }
                                        TextButton(onClick = { onDelete(m) }) {
                                            Text("Wyczyść", fontSize = 11.sp, color = AccentRed)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                if (marks.isNotEmpty()) {
                    HorizontalDivider(color = SurfaceElevated, modifier = Modifier.padding(vertical = 6.dp))
                    TextButton(onClick = { confirmClearAll = true }) {
                        Text("Usuń wszystkie oznaczenia", color = AccentRed, fontSize = 12.sp)
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Zamknij") }
        }
    )

    if (confirmClearAll) {
        AlertDialog(
            onDismissRequest = { confirmClearAll = false },
            containerColor = SurfaceDark,
            title = { Text("Usunąć wszystkie oznaczenia?", color = AccentRed) },
            text = {
                Text(
                    "To trwale wyczyści wszystkie ${marks.size} oznaczone nicki, ich kolory, notatki i alerty Ntfy.",
                    color = TextPrimary,
                    fontSize = 13.sp
                )
            },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = AccentRed, contentColor = Color.White),
                    onClick = {
                        onDeleteAll()
                        confirmClearAll = false
                    }
                ) { Text("Tak, usuń wszystkie") }
            },
            dismissButton = {
                TextButton(onClick = { confirmClearAll = false }) { Text("Anuluj") }
            }
        )
    }
}

@Composable
private fun EventFiltersDialog(
    channel: ChannelInfo?,
    initial: EventFilters,
    hasCustomOverride: Boolean,
    onDismiss: () -> Unit,
    onSaveGlobal: (EventFilters) -> Unit,
    onSaveChannel: (String, EventFilters) -> Unit,
    onResetChannel: (String) -> Unit
) {
    var useCustom by remember(channel, hasCustomOverride) { mutableStateOf(channel == null || hasCustomOverride) }
    var chatOnly by remember(initial) { mutableStateOf(initial.chatOnly) }
    var showJoin by remember(initial) { mutableStateOf(initial.showJoin) }
    var showPart by remember(initial) { mutableStateOf(initial.showPart) }
    var showQuit by remember(initial) { mutableStateOf(initial.showQuit) }
    var showNick by remember(initial) { mutableStateOf(initial.showNick) }
    var showMode by remember(initial) { mutableStateOf(initial.showMode) }
    var showTopic by remember(initial) { mutableStateOf(initial.showTopic) }
    var showKickBan by remember(initial) { mutableStateOf(initial.showKickBan) }

    val detailsEnabled = !chatOnly && useCustom

        val DS = LocalStrings.current
        AlertDialog(
            onDismissRequest = onDismiss,
            properties = DialogProperties(usePlatformDefaultWidth = false),
            modifier = Modifier.fillMaxWidth(0.9f),
            containerColor = SurfaceDark,
            title = {
                Text(
                    if (channel != null) DS.filtersTitleChannel(channel.target) else DS.filtersTitleGlobal,
                    color = AccentBlue,
                    fontSize = 17.sp
                )
            },
            text = {
                Column(
                    modifier = Modifier
                        .heightIn(max = DialogMaxHeight)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        DS.filtersHint,
                        color = TextMuted,
                        fontSize = 11.sp
                    )
                    if (channel != null) {
                        SwitchRow(DS.filtersCustom, useCustom) { useCustom = it }
                        HorizontalDivider(color = SurfaceElevated, modifier = Modifier.padding(vertical = 4.dp))
                    }
                    SwitchRow(DS.filtersChatOnly, chatOnly, useCustom) { chatOnly = it }
                    HorizontalDivider(color = SurfaceElevated, modifier = Modifier.padding(vertical = 4.dp))
                    SwitchRow(DS.filtersShowJoin, showJoin, detailsEnabled) { showJoin = it }
                    SwitchRow(DS.filtersShowPart, showPart, detailsEnabled) { showPart = it }
                    SwitchRow(DS.filtersShowQuit, showQuit, detailsEnabled) { showQuit = it }
                    SwitchRow(DS.filtersShowNick, showNick, detailsEnabled) { showNick = it }
                    SwitchRow(DS.filtersShowMode, showMode, detailsEnabled) { showMode = it }
                    SwitchRow(DS.filtersShowTopic, showTopic, detailsEnabled) { showTopic = it }
                    SwitchRow(DS.filtersShowKickBan, showKickBan, detailsEnabled) { showKickBan = it }

                    if (channel != null && hasCustomOverride) {
                        TextButton(onClick = { onResetChannel(channel.key) }) {
                            Text(DS.filtersResetGlobal, color = HighlightBar, fontSize = 12.sp)
                        }
                    }
                }
            },
        confirmButton = {
            Button(
                onClick = {
                    val f = EventFilters(
                        chatOnly = chatOnly,
                        showJoin = showJoin,
                        showPart = showPart,
                        showQuit = showQuit,
                        showNick = showNick,
                        showMode = showMode,
                        showTopic = showTopic,
                        showKickBan = showKickBan
                    )
                    if (channel == null) {
                        onSaveGlobal(f)
                    } else if (useCustom) {
                        onSaveChannel(channel.key, f)
                    } else {
                        onResetChannel(channel.key)
                    }
                }
            ) { Text("Zapisz") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Anuluj") }
        }
    )
}

@Composable
private fun NewTargetDialog(
    defaultNetwork: String,
    onDismiss: () -> Unit,
    onJoin: (String, String) -> Unit,
    onQuery: (String, String) -> Unit
) {
    var network by remember { mutableStateOf(defaultNetwork) }
    var target by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
        modifier = Modifier.fillMaxWidth(0.9f),
        containerColor = SurfaceDark,
        title = { Text("Dołącz do kanału / Nowy PM", color = TextPrimary, fontSize = 17.sp) },
        text = {
            Column(
                modifier = Modifier
                    .heightIn(max = DialogMaxHeight)
                    .verticalScroll(rememberScrollState())
            ) {
                OutlinedTextField(
                    value = network,
                    onValueChange = { network = it },
                    label = { Text("Sieć (tag w irssi, opcjonalnie)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = target,
                    onValueChange = { target = it },
                    label = { Text("#kanał lub nick") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                enabled = target.isNotBlank(),
                onClick = {
                    val t = target.trim()
                    if (t.startsWith("#") || t.startsWith("&")) {
                        onJoin(network.trim(), t)
                    } else {
                        onQuery(network.trim(), t)
                    }
                }
            ) {
                Text("Otwórz")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Anuluj")
            }
        }
    )
}
