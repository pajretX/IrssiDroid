package ninja.krawczyk.irssidroid

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

class BridgeClient(private val context: Context) {

    private val prefs = context.getSharedPreferences("irssidroid_prefs", Context.MODE_PRIVATE)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val jsonMedia = "application/json; charset=utf-8".toMediaType()

    private val http = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .pingInterval(25, TimeUnit.SECONDS)
        .build()

    private var webSocket: WebSocket? = null
    private var reconnectJob: Job? = null
    private var intentionalDisconnect = false
    private var reconnectAttempt = 0
    private var pendingDeepLink: Pair<String, String>? = null

    private val _serverUrl = MutableStateFlow(
        prefs.getString("server_url", "") ?: ""
    )
    val serverUrl: StateFlow<String> = _serverUrl.asStateFlow()

    private val _token = MutableStateFlow(prefs.getString("token", "") ?: "")
    val token: StateFlow<String> = _token.asStateFlow()

    private val _wsState = MutableStateFlow(ConnectionState.DISCONNECTED)
    val wsState: StateFlow<ConnectionState> = _wsState.asStateFlow()

    private val _irssiConnected = MutableStateFlow(false)
    val irssiConnected: StateFlow<Boolean> = _irssiConnected.asStateFlow()

    private val _lastError = MutableStateFlow<String?>(null)
    val lastError: StateFlow<String?> = _lastError.asStateFlow()

    private val _channels = MutableStateFlow<List<ChannelInfo>>(emptyList())
    val channels: StateFlow<List<ChannelInfo>> = _channels.asStateFlow()

    private val _servers = MutableStateFlow<List<ServerInfo>>(emptyList())
    val servers: StateFlow<List<ServerInfo>> = _servers.asStateFlow()

    private val _activeChannel = MutableStateFlow<ChannelInfo?>(null)
    val activeChannel: StateFlow<ChannelInfo?> = _activeChannel.asStateFlow()

    private val _messages = MutableStateFlow<Map<String, List<ChatMessage>>>(emptyMap())
    val messages: StateFlow<Map<String, List<ChatMessage>>> = _messages.asStateFlow()

    private val _nicklist = MutableStateFlow<List<NickItem>>(emptyList())
    val nicklist: StateFlow<List<NickItem>> = _nicklist.asStateFlow()

    private val _ownOp = MutableStateFlow(false)
    val ownOp: StateFlow<Boolean> = _ownOp.asStateFlow()

    private val _ownHop = MutableStateFlow(false)
    val ownHop: StateFlow<Boolean> = _ownHop.asStateFlow()

    private val _channelModeInfo = MutableStateFlow<ChannelModeInfo?>(null)
    val channelModeInfo: StateFlow<ChannelModeInfo?> = _channelModeInfo.asStateFlow()

    private val _whoisInfo = MutableStateFlow<WhoisInfo?>(null)
    val whoisInfo: StateFlow<WhoisInfo?> = _whoisInfo.asStateFlow()

    private val _toastMessage = MutableStateFlow<String?>(null)
    val toastMessage: StateFlow<String?> = _toastMessage.asStateFlow()

    private val _isLoadingOlder = MutableStateFlow(false)
    val isLoadingOlder: StateFlow<Boolean> = _isLoadingOlder.asStateFlow()

    private val _notifySettings = MutableStateFlow(NotifySettings())
    val notifySettings: StateFlow<NotifySettings> = _notifySettings.asStateFlow()

    private val _notifyStatus = MutableStateFlow<String?>(null)
    val notifyStatus: StateFlow<String?> = _notifyStatus.asStateFlow()

    private val _themeId = MutableStateFlow(
        AppThemeId.fromKey(prefs.getString("theme_id", AppThemeId.DARK.key))
    )
    val themeId: StateFlow<AppThemeId> = _themeId.asStateFlow()

    private val _appLang = MutableStateFlow(
        AppLang.fromKey(prefs.getString("app_lang", AppLang.SYSTEM.key))
    )
    val appLang: StateFlow<AppLang> = _appLang.asStateFlow()

    fun setAppLang(lang: AppLang) {
        _appLang.value = lang
        prefs.edit().putString("app_lang", lang.key).apply()
    }

    private val _channelSortMode = MutableStateFlow(
        ChannelSortMode.fromKey(prefs.getString("channel_sort_mode", ChannelSortMode.ACTIVITY.key))
    )
    val channelSortMode: StateFlow<ChannelSortMode> = _channelSortMode.asStateFlow()

    private val _channelCustomOrder = MutableStateFlow(loadCustomOrder())
    val channelCustomOrder: StateFlow<List<String>> = _channelCustomOrder.asStateFlow()

    private fun loadCustomOrder(): List<String> {
        val raw = prefs.getString("channel_custom_order", null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val v = arr.optString(i)
                    if (v.isNotBlank()) add(v)
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun setChannelSortMode(mode: ChannelSortMode) {
        _channelSortMode.value = mode
        prefs.edit().putString("channel_sort_mode", mode.key).apply()
    }

    fun moveChannelInGroup(ch: ChannelInfo, delta: Int, group: List<ChannelInfo>) {
        if (group.size < 2) return
        val groupKeys = group.map { it.key.lowercase() }.toMutableList()
        val idx = groupKeys.indexOf(ch.key.lowercase())
        if (idx < 0) return
        val targetIdx = idx + delta
        if (targetIdx !in groupKeys.indices) return
        val tmp = groupKeys[idx]
        groupKeys[idx] = groupKeys[targetIdx]
        groupKeys[targetIdx] = tmp

        val existingRest = _channelCustomOrder.value
            .map { it.lowercase() }
            .filter { it !in groupKeys }
        val merged = groupKeys + existingRest
        _channelCustomOrder.value = merged
        _channelSortMode.value = ChannelSortMode.CUSTOM
        val arr = JSONArray()
        merged.forEach { arr.put(it) }
        prefs.edit()
            .putString("channel_custom_order", arr.toString())
            .putString("channel_sort_mode", ChannelSortMode.CUSTOM.key)
            .apply()
    }

    private val _fontScale = MutableStateFlow(
        prefs.getFloat("font_scale", 1.0f).coerceIn(0.7f, 2.0f)
    )
    val fontScale: StateFlow<Float> = _fontScale.asStateFlow()

    private val _globalFilters = MutableStateFlow(loadGlobalFilters())
    val globalFilters: StateFlow<EventFilters> = _globalFilters.asStateFlow()

    private val _channelFilters = MutableStateFlow(loadChannelFilters())
    val channelFilters: StateFlow<Map<String, EventFilters>> = _channelFilters.asStateFlow()

    private val _globalPreviewsEnabled = MutableStateFlow(
        prefs.getBoolean("global_previews_enabled", true)
    )
    val globalPreviewsEnabled: StateFlow<Boolean> = _globalPreviewsEnabled.asStateFlow()

    private val _channelPreviewsOverride = MutableStateFlow(loadChannelPreviewsOverride())
    val channelPreviewsOverride: StateFlow<Map<String, Boolean>> = _channelPreviewsOverride.asStateFlow()

    private val _dccOffers = MutableStateFlow<List<DccOffer>>(emptyList())
    val dccOffers: StateFlow<List<DccOffer>> = _dccOffers.asStateFlow()

    private val _dccFiles = MutableStateFlow<List<DccFile>>(emptyList())
    val dccFiles: StateFlow<List<DccFile>> = _dccFiles.asStateFlow()

    private val _hapticSettings = MutableStateFlow(loadHapticSettings())
    val hapticSettings: StateFlow<HapticSettings> = _hapticSettings.asStateFlow()

    private val _pmHapticOverride = MutableStateFlow(loadPmHapticOverride())
    val pmHapticOverride: StateFlow<Map<String, Boolean>> = _pmHapticOverride.asStateFlow()

    private val _incomingAlert = MutableStateFlow<Pair<Long, ChatMessage>?>(null)
    val incomingAlert: StateFlow<Pair<Long, ChatMessage>?> = _incomingAlert.asStateFlow()
    private var incomingAlertSeq = 0L

    private fun loadHapticSettings(): HapticSettings {
        val raw = prefs.getString("haptic_settings", null) ?: return HapticSettings()
        return try {
            val o = JSONObject(raw)
            HapticSettings(
                enabled = o.optBoolean("enabled", true),
                onLongPress = o.optBoolean("on_long_press", true),
                onSend = o.optBoolean("on_send", true),
                onAction = o.optBoolean("on_action", true),
                onSwitchChannel = o.optBoolean("on_switch_channel", false),
                onHighlight = o.optBoolean("on_highlight", true),
                onPmMessage = o.optBoolean("on_pm_message", true)
            )
        } catch (_: Exception) {
            HapticSettings()
        }
    }

    private fun loadPmHapticOverride(): Map<String, Boolean> {
        val raw = prefs.getString("pm_haptic_override", null) ?: return emptyMap()
        return try {
            val o = JSONObject(raw)
            buildMap {
                o.keys().forEach { k -> put(k.lowercase(), o.optBoolean(k, true)) }
            }
        } catch (_: Exception) {
            emptyMap()
        }
    }

    fun setPmHapticOverride(channelKey: String, enabled: Boolean?) {
        val lk = channelKey.lowercase()
        val next = _pmHapticOverride.value.toMutableMap()
        if (enabled == null) next.remove(lk) else next[lk] = enabled
        _pmHapticOverride.value = next
        val o = JSONObject()
        next.forEach { (k, v) -> o.put(k, v) }
        prefs.edit().putString("pm_haptic_override", o.toString()).apply()
    }

    fun setHapticSettings(s: HapticSettings) {
        _hapticSettings.value = s
        val o = JSONObject()
            .put("enabled", s.enabled)
            .put("on_long_press", s.onLongPress)
            .put("on_send", s.onSend)
            .put("on_action", s.onAction)
            .put("on_switch_channel", s.onSwitchChannel)
            .put("on_highlight", s.onHighlight)
            .put("on_pm_message", s.onPmMessage)
        prefs.edit().putString("haptic_settings", o.toString()).apply()
    }

    private fun loadChannelPreviewsOverride(): Map<String, Boolean> {
        val raw = prefs.getString("channel_previews_override", null) ?: return emptyMap()
        return try {
            val obj = JSONObject(raw)
            buildMap {
                obj.keys().forEach { k -> put(k.lowercase(), obj.optBoolean(k, true)) }
            }
        } catch (_: Exception) {
            emptyMap()
        }
    }

    fun setGlobalPreviewsEnabled(enabled: Boolean) {
        _globalPreviewsEnabled.value = enabled
        prefs.edit().putBoolean("global_previews_enabled", enabled).apply()
    }

    fun setChannelPreviewsOverride(channelKey: String, enabled: Boolean?) {
        val lk = channelKey.lowercase()
        val next = _channelPreviewsOverride.value.toMutableMap()
        if (enabled == null) next.remove(lk) else next[lk] = enabled
        _channelPreviewsOverride.value = next
        val obj = JSONObject()
        next.forEach { (k, v) -> obj.put(k, v) }
        prefs.edit().putString("channel_previews_override", obj.toString()).apply()
    }

    fun isPreviewsEnabledFor(channel: ChannelInfo?): Boolean {
        if (channel == null) return _globalPreviewsEnabled.value
        return _channelPreviewsOverride.value[channel.key.lowercase()] ?: _globalPreviewsEnabled.value
    }

    fun previewUrlFor(rawUrl: String): String {
        val base = _serverUrl.value.trimEnd('/')
        return "$base/api/preview?url=" +
            URLEncoder.encode(rawUrl, "UTF-8") +
            "&token=" + URLEncoder.encode(_token.value, "UTF-8")
    }

    fun dccDownloadUrl(fileName: String): String {
        val base = _serverUrl.value.trimEnd('/')
        return "$base/api/dcc/download?file=" +
            URLEncoder.encode(fileName, "UTF-8") +
            "&token=" + URLEncoder.encode(_token.value, "UTF-8")
    }

    fun fetchDccFiles() {
        scope.launch {
            try {
                val base = _serverUrl.value.trimEnd('/')
                val req = Request.Builder()
                    .url("$base/api/dcc/files")
                    .header("Authorization", "Bearer ${_token.value}")
                    .get()
                    .build()
                http.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@launch
                    val obj = JSONObject(resp.body?.string() ?: return@launch)
                    _dccOffers.value = parseDccOffers(obj.optJSONArray("offers"))
                    _dccFiles.value = parseDccFiles(obj.optJSONArray("files"))
                }
            } catch (_: Exception) {}
        }
    }

    fun acceptDccOffer(offer: DccOffer) {
        scope.launch {
            try {
                val base = _serverUrl.value.trimEnd('/')
                val body = JSONObject()
                    .put("network", offer.network)
                    .put("nick", offer.nick)
                    .put("file", offer.file)
                    .toString()
                    .toRequestBody(jsonMedia)
                val req = Request.Builder()
                    .url("$base/api/dcc/accept")
                    .header("Authorization", "Bearer ${_token.value}")
                    .post(body)
                    .build()
                http.newCall(req).execute().use { resp ->
                    if (resp.isSuccessful) {
                        val obj = JSONObject(resp.body?.string() ?: "{}")
                        if (obj.has("offers")) _dccOffers.value = parseDccOffers(obj.optJSONArray("offers"))
                        _toastMessage.value = "Pobieranie DCC: ${offer.file}"
                    }
                }
            } catch (_: Exception) {}
        }
    }

    fun rejectDccOffer(offer: DccOffer) {
        scope.launch {
            try {
                val base = _serverUrl.value.trimEnd('/')
                val body = JSONObject()
                    .put("network", offer.network)
                    .put("nick", offer.nick)
                    .put("file", offer.file)
                    .toString()
                    .toRequestBody(jsonMedia)
                val req = Request.Builder()
                    .url("$base/api/dcc/reject")
                    .header("Authorization", "Bearer ${_token.value}")
                    .post(body)
                    .build()
                http.newCall(req).execute().use { resp ->
                    if (resp.isSuccessful) {
                        val obj = JSONObject(resp.body?.string() ?: "{}")
                        if (obj.has("offers")) _dccOffers.value = parseDccOffers(obj.optJSONArray("offers"))
                    }
                }
            } catch (_: Exception) {}
        }
    }

    fun deleteDccFile(fileName: String) {
        scope.launch {
            try {
                val base = _serverUrl.value.trimEnd('/')
                val req = Request.Builder()
                    .url("$base/api/dcc/file?file=" + URLEncoder.encode(fileName, "UTF-8"))
                    .header("Authorization", "Bearer ${_token.value}")
                    .delete()
                    .build()
                http.newCall(req).execute().use { resp ->
                    if (resp.isSuccessful) {
                        val obj = JSONObject(resp.body?.string() ?: "{}")
                        _dccFiles.value = parseDccFiles(obj.optJSONArray("files"))
                        _toastMessage.value = "Usunięto plik: $fileName"
                    }
                }
            } catch (_: Exception) {}
        }
    }

    private fun parseDccOffers(arr: JSONArray?): List<DccOffer> {
        if (arr == null) return emptyList()
        val list = mutableListOf<DccOffer>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            list.add(
                DccOffer(
                    network = o.optString("network"),
                    nick = o.optString("nick"),
                    file = o.optString("file"),
                    size = o.optLong("size", 0L),
                    ip = o.optString("ip"),
                    port = o.optInt("port", 0),
                    ts = o.optLong("ts", 0L)
                )
            )
        }
        return list
    }

    private fun parseDccFiles(arr: JSONArray?): List<DccFile> {
        if (arr == null) return emptyList()
        val list = mutableListOf<DccFile>()
        for (i in 0 until arr.length()) {
            val f = arr.optJSONObject(i) ?: continue
            list.add(
                DccFile(
                    name = f.optString("name"),
                    size = f.optLong("size", 0L),
                    mtime = f.optLong("mtime", 0L)
                )
            )
        }
        return list
    }

    fun setFontScale(scale: Float) {
        val clamped = scale.coerceIn(0.7f, 2.0f)
        _fontScale.value = clamped
        prefs.edit().putFloat("font_scale", clamped).apply()
    }

    fun setGlobalFilters(filters: EventFilters) {
        _globalFilters.value = filters
        prefs.edit().putString("global_filters", filterToJson(filters).toString()).apply()
    }

    fun setChannelFilters(channelKey: String, filters: EventFilters) {
        val k = channelKey.lowercase()
        val updated = _channelFilters.value + (k to filters)
        _channelFilters.value = updated
        saveChannelFiltersMap(updated)
    }

    fun clearChannelFilters(channelKey: String) {
        val k = channelKey.lowercase()
        val updated = _channelFilters.value - k
        _channelFilters.value = updated
        saveChannelFiltersMap(updated)
    }

    private fun filterToJson(f: EventFilters): JSONObject = JSONObject()
        .put("chat_only", f.chatOnly)
        .put("show_join", f.showJoin)
        .put("show_part", f.showPart)
        .put("show_quit", f.showQuit)
        .put("show_nick", f.showNick)
        .put("show_mode", f.showMode)
        .put("show_topic", f.showTopic)
        .put("show_kick_ban", f.showKickBan)

    private fun jsonToFilter(o: JSONObject): EventFilters = EventFilters(
        chatOnly = o.optBoolean("chat_only", false),
        showJoin = o.optBoolean("show_join", true),
        showPart = o.optBoolean("show_part", true),
        showQuit = o.optBoolean("show_quit", true),
        showNick = o.optBoolean("show_nick", true),
        showMode = o.optBoolean("show_mode", true),
        showTopic = o.optBoolean("show_topic", true),
        showKickBan = o.optBoolean("show_kick_ban", true)
    )

    private fun loadGlobalFilters(): EventFilters {
        val raw = prefs.getString("global_filters", null) ?: return EventFilters()
        return runCatching { jsonToFilter(JSONObject(raw)) }.getOrDefault(EventFilters())
    }

    private fun loadChannelFilters(): Map<String, EventFilters> {
        val raw = prefs.getString("channel_filters", null) ?: return emptyMap()
        return runCatching {
            val obj = JSONObject(raw)
            val map = mutableMapOf<String, EventFilters>()
            obj.keys().forEach { key ->
                map[key] = jsonToFilter(obj.getJSONObject(key))
            }
            map
        }.getOrDefault(emptyMap())
    }

    private fun saveChannelFiltersMap(map: Map<String, EventFilters>) {
        val obj = JSONObject()
        map.forEach { (k, v) -> obj.put(k, filterToJson(v)) }
        prefs.edit().putString("channel_filters", obj.toString()).apply()
    }

    private val _autoopEntries = MutableStateFlow<List<AutoopEntry>>(emptyList())
    val autoopEntries: StateFlow<List<AutoopEntry>> = _autoopEntries.asStateFlow()

    private val _scripts = MutableStateFlow<List<ScriptInfo>>(emptyList())
    val scripts: StateFlow<List<ScriptInfo>> = _scripts.asStateFlow()

    private val _catalogScripts = MutableStateFlow<List<CatalogScript>>(emptyList())
    val catalogScripts: StateFlow<List<CatalogScript>> = _catalogScripts.asStateFlow()

    private val _catalogLoading = MutableStateFlow(false)
    val catalogLoading: StateFlow<Boolean> = _catalogLoading.asStateFlow()

    private val _pendingInstalledScript = MutableStateFlow<String?>(null)
    val pendingInstalledScript: StateFlow<String?> = _pendingInstalledScript.asStateFlow()

    private val _logFiles = MutableStateFlow<List<LogFileInfo>>(emptyList())
    val logFiles: StateFlow<List<LogFileInfo>> = _logFiles.asStateFlow()

    private val _logArchives = MutableStateFlow<List<LogArchiveInfo>>(emptyList())
    val logArchives: StateFlow<List<LogArchiveInfo>> = _logArchives.asStateFlow()

    private val _logsTotalBytes = MutableStateFlow(0L)
    val logsTotalBytes: StateFlow<Long> = _logsTotalBytes.asStateFlow()

    private val _logSearchHits = MutableStateFlow<List<LogSearchHit>>(emptyList())
    val logSearchHits: StateFlow<List<LogSearchHit>> = _logSearchHits.asStateFlow()

    private val _nickMarks = MutableStateFlow<List<NickMark>>(emptyList())
    val nickMarks: StateFlow<List<NickMark>> = _nickMarks.asStateFlow()

    fun logDownloadUrl(relPath: String): String {
        val base = _serverUrl.value.trimEnd('/')
        return "$base/api/logs/download?file=" +
            URLEncoder.encode(relPath, "UTF-8") +
            "&token=" + URLEncoder.encode(_token.value, "UTF-8")
    }

    fun clearPendingInstalledScript() {
        _pendingInstalledScript.value = null
    }

    private val _otrStates = MutableStateFlow<Map<String, String>>(emptyMap())
    val otrStates: StateFlow<Map<String, String>> = _otrStates.asStateFlow()

    private val _otrInfoText = MutableStateFlow<String?>(null)
    val otrInfoText: StateFlow<String?> = _otrInfoText.asStateFlow()

    fun clearOtrInfo() {
        _otrInfoText.value = null
    }

    fun fetchMarks() {
        scope.launch {
            try {
                val base = _serverUrl.value.trimEnd('/')
                val req = Request.Builder()
                    .url("$base/api/marks")
                    .header("Authorization", "Bearer ${_token.value}")
                    .get()
                    .build()
                http.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@launch
                    val arr = JSONObject(resp.body?.string() ?: return@launch).optJSONArray("marks")
                    _nickMarks.value = parseNickMarks(arr)
                }
            } catch (_: Exception) {}
        }
    }

    fun saveNickMark(mark: NickMark) {
        scope.launch {
            try {
                val base = _serverUrl.value.trimEnd('/')
                val body = JSONObject()
                    .put("network", mark.network)
                    .put("scope_target", mark.scopeTarget)
                    .put("nick", mark.nick)
                    .put("color_hex", mark.colorHex)
                    .put("highlight_bg", mark.highlightBg)
                    .put("note", mark.note)
                    .put("notify_msg", mark.notifyMsg)
                    .put("notify_join", mark.notifyJoin)
                    .put("notify_part_quit", mark.notifyPartQuit)
                    .put("notify_nick", mark.notifyNick)
                    .toString()
                    .toRequestBody(jsonMedia)
                val req = Request.Builder()
                    .url("$base/api/marks")
                    .header("Authorization", "Bearer ${_token.value}")
                    .post(body)
                    .build()
                http.newCall(req).execute().use { resp ->
                    if (resp.isSuccessful) {
                        val arr = JSONObject(resp.body?.string() ?: return@launch).optJSONArray("marks")
                        _nickMarks.value = parseNickMarks(arr)
                        _toastMessage.value = "Zapisano oznaczenie: ${mark.nick}"
                    }
                }
            } catch (_: Exception) {}
        }
    }

    fun deleteAllNickMarks() {
        scope.launch {
            try {
                val base = _serverUrl.value.trimEnd('/')
                val req = Request.Builder()
                    .url("$base/api/marks/all")
                    .header("Authorization", "Bearer ${_token.value}")
                    .delete()
                    .build()
                http.newCall(req).execute().use { resp ->
                    if (resp.isSuccessful) {
                        _nickMarks.value = emptyList()
                        _toastMessage.value = "Usunięto wszystkie oznaczenia"
                    }
                }
            } catch (_: Exception) {}
        }
    }

    fun deleteNickMark(network: String, scopeTarget: String, nick: String) {
        scope.launch {
            try {
                val base = _serverUrl.value.trimEnd('/')
                val url = "$base/api/marks?network=" +
                    URLEncoder.encode(network, "UTF-8") +
                    "&scope_target=" + URLEncoder.encode(scopeTarget, "UTF-8") +
                    "&nick=" + URLEncoder.encode(nick, "UTF-8")
                val req = Request.Builder()
                    .url(url)
                    .header("Authorization", "Bearer ${_token.value}")
                    .delete()
                    .build()
                http.newCall(req).execute().use { resp ->
                    if (resp.isSuccessful) {
                        val arr = JSONObject(resp.body?.string() ?: return@launch).optJSONArray("marks")
                        _nickMarks.value = parseNickMarks(arr)
                        _toastMessage.value = "Usunięto oznaczenie: $nick"
                    }
                }
            } catch (_: Exception) {}
        }
    }

    private fun parseNickMarks(arr: JSONArray?): List<NickMark> {
        if (arr == null) return emptyList()
        val list = mutableListOf<NickMark>()
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            list.add(
                NickMark(
                    network = o.optString("network"),
                    scopeTarget = o.optString("scope_target", "*"),
                    nick = o.optString("nick"),
                    colorHex = o.optString("color_hex"),
                    highlightBg = o.optBoolean("highlight_bg", false),
                    note = o.optString("note"),
                    notifyMsg = o.optBoolean("notify_msg", false),
                    notifyJoin = o.optBoolean("notify_join", false),
                    notifyPartQuit = o.optBoolean("notify_part_quit", false),
                    notifyNick = o.optBoolean("notify_nick", false)
                )
            )
        }
        return list
    }

    fun fetchLogs() {
        scope.launch {
            try {
                val base = _serverUrl.value.trimEnd('/')
                val req = Request.Builder()
                    .url("$base/api/logs")
                    .header("Authorization", "Bearer ${_token.value}")
                    .get()
                    .build()
                http.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@launch
                    val obj = JSONObject(resp.body?.string() ?: return@launch)
                    _logsTotalBytes.value = obj.optLong("total_bytes", 0L)
                    val activeArr = obj.optJSONArray("active")
                    val files = mutableListOf<LogFileInfo>()
                    if (activeArr != null) {
                        for (i in 0 until activeArr.length()) {
                            val o = activeArr.getJSONObject(i)
                            files.add(
                                LogFileInfo(
                                    network = o.optString("network"),
                                    target = o.optString("target"),
                                    relPath = o.optString("rel_path"),
                                    sizeBytes = o.optLong("size_bytes"),
                                    modifiedTs = o.optLong("modified_ts"),
                                    enabled = o.optBoolean("enabled", true)
                                )
                            )
                        }
                    }
                    _logFiles.value = files
                    val archArr = obj.optJSONArray("archives")
                    val archs = mutableListOf<LogArchiveInfo>()
                    if (archArr != null) {
                        for (i in 0 until archArr.length()) {
                            val o = archArr.getJSONObject(i)
                            archs.add(
                                LogArchiveInfo(
                                    name = o.optString("name"),
                                    relPath = o.optString("rel_path"),
                                    sizeBytes = o.optLong("size_bytes"),
                                    modifiedTs = o.optLong("modified_ts")
                                )
                            )
                        }
                    }
                    _logArchives.value = archs
                }
            } catch (_: Exception) {}
        }
    }

    fun toggleLog(network: String, target: String, enabled: Boolean) {
        scope.launch {
            val base = _serverUrl.value.trimEnd('/')
            val body = JSONObject()
                .put("network", network)
                .put("target", target)
                .put("enabled", enabled)
                .toString()
                .toRequestBody(jsonMedia)
            val req = Request.Builder()
                .url("$base/api/logs/toggle")
                .header("Authorization", "Bearer ${_token.value}")
                .post(body)
                .build()
            runCatching { http.newCall(req).execute().close() }
            fetchLogs()
            _toastMessage.value = if (enabled) "Logowanie włączone: $target" else "Logowanie wyłączone: $target"
        }
    }

    fun archiveLog(network: String, target: String) {
        scope.launch {
            val base = _serverUrl.value.trimEnd('/')
            val body = JSONObject()
                .put("network", network)
                .put("target", target)
                .toString()
                .toRequestBody(jsonMedia)
            val req = Request.Builder()
                .url("$base/api/logs/archive")
                .header("Authorization", "Bearer ${_token.value}")
                .post(body)
                .build()
            runCatching {
                http.newCall(req).execute().use { resp ->
                    _toastMessage.value = if (resp.isSuccessful) {
                        "Zarchiwizowano log: $target"
                    } else {
                        "Plik pusty lub błąd archiwizacji"
                    }
                }
            }
            fetchLogs()
        }
    }

    fun deleteLogFile(network: String, target: String, clearDb: Boolean) {
        scope.launch {
            val base = _serverUrl.value.trimEnd('/')
            val url = "$base/api/logs/file?network=" +
                URLEncoder.encode(network, "UTF-8") +
                "&target=" + URLEncoder.encode(target, "UTF-8") +
                "&clear_db=$clearDb"
            val req = Request.Builder()
                .url(url)
                .header("Authorization", "Bearer ${_token.value}")
                .delete()
                .build()
            runCatching { http.newCall(req).execute().close() }
            _toastMessage.value = "Usunięto log: $target"
            fetchLogs()
        }
    }

    fun deleteLogArchive(relPath: String) {
        scope.launch {
            val base = _serverUrl.value.trimEnd('/')
            val url = "$base/api/logs/archive?file=" + URLEncoder.encode(relPath, "UTF-8")
            val req = Request.Builder()
                .url(url)
                .header("Authorization", "Bearer ${_token.value}")
                .delete()
                .build()
            runCatching { http.newCall(req).execute().close() }
            _toastMessage.value = "Usunięto archiwum"
            fetchLogs()
        }
    }

    fun searchLogs(query: String) {
        val q = query.trim()
        if (q.length < 2) {
            _logSearchHits.value = emptyList()
            return
        }
        scope.launch {
            try {
                val base = _serverUrl.value.trimEnd('/')
                val url = "$base/api/logs/search?q=" + URLEncoder.encode(q, "UTF-8")
                val req = Request.Builder()
                    .url(url)
                    .header("Authorization", "Bearer ${_token.value}")
                    .get()
                    .build()
                http.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@launch
                    val arr = JSONObject(resp.body?.string() ?: return@launch).optJSONArray("hits")
                    val list = mutableListOf<LogSearchHit>()
                    if (arr != null) {
                        for (i in 0 until arr.length()) {
                            val o = arr.getJSONObject(i)
                            list.add(
                                LogSearchHit(
                                    network = o.optString("network"),
                                    target = o.optString("target"),
                                    line = o.optString("line")
                                )
                            )
                        }
                    }
                    _logSearchHits.value = list
                }
            } catch (_: Exception) {}
        }
    }

    fun setTheme(id: AppThemeId) {
        prefs.edit().putString("theme_id", id.key).apply()
        _themeId.value = id
    }

    fun clearToast() {
        _toastMessage.value = null
    }

    fun clearWhois() {
        _whoisInfo.value = null
    }

    fun hasCredentials(): Boolean =
        _serverUrl.value.isNotBlank() && _token.value.isNotBlank()

    fun openFromDeepLink(network: String, target: String) {
        if (target.isBlank()) return
        val existing = _channels.value.find {
            it.target.equals(target, ignoreCase = true) &&
                (network.isBlank() || it.network.equals(network, ignoreCase = true))
        }
        if (existing != null) {
            pendingDeepLink = null
            selectChannel(existing)
        } else {
            pendingDeepLink = network to target
        }
    }

    fun saveAndConnect(url: String, tok: String) {
        val cleanUrl = url.trim().trimEnd('/')
        val cleanTok = tok.trim()
        prefs.edit()
            .putString("server_url", cleanUrl)
            .putString("token", cleanTok)
            .apply()
        _serverUrl.value = cleanUrl
        _token.value = cleanTok
        _lastError.value = null
        connect()
    }

    fun connect() {
        if (!hasCredentials()) {
            _wsState.value = ConnectionState.DISCONNECTED
            return
        }
        intentionalDisconnect = false
        reconnectJob?.cancel()
        val previousWs = webSocket
        webSocket = null
        previousWs?.cancel()

        _wsState.value = ConnectionState.CONNECTING
        val base = _serverUrl.value.trimEnd('/')
        val wsUrl = base
            .replaceFirst("https://", "wss://")
            .replaceFirst("http://", "ws://") +
            "/ws?token=" + URLEncoder.encode(_token.value, "UTF-8")

        val request = Request.Builder().url(wsUrl).build()
        lateinit var newWs: WebSocket
        newWs = http.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(ws: WebSocket, response: Response) {
                if (ws !== webSocket) return
                reconnectAttempt = 0
                _wsState.value = ConnectionState.CONNECTED
                _lastError.value = null
                fetchScripts()
                fetchMarks()
                fetchDccFiles()
                val active = _activeChannel.value
                if (active != null) {
                    sendWsJson(
                        JSONObject()
                            .put("cmd", "set_active")
                            .put("network", active.network)
                            .put("target", active.target)
                    )
                    loadMessages(active, limit = 100)
                    if (!active.isPm) {
                        requestNames(active)
                    }
                }
            }

            override fun onMessage(ws: WebSocket, text: String) {
                if (ws !== webSocket) return
                handleIncoming(text)
            }

            override fun onFailure(ws: WebSocket, t: Throwable, response: Response?) {
                if (ws !== webSocket) return
                val code = response?.code
                _wsState.value = ConnectionState.ERROR
                _lastError.value = if (code == 401 || code == 403) {
                    "Błędny token dostępu (HTTP $code)"
                } else {
                    t.message ?: "Błąd połączenia"
                }
                if (!intentionalDisconnect && code != 401 && code != 403) {
                    scheduleReconnect()
                }
            }

            override fun onClosed(ws: WebSocket, code: Int, reason: String) {
                if (ws !== webSocket) return
                if (code == 4401) {
                    _wsState.value = ConnectionState.ERROR
                    _lastError.value = "Nieprawidłowy token dostępu"
                    return
                }
                if (!intentionalDisconnect) {
                    _wsState.value = ConnectionState.DISCONNECTED
                    scheduleReconnect()
                }
            }
        })
        webSocket = newWs
    }

    fun disconnect() {
        intentionalDisconnect = true
        reconnectJob?.cancel()
        val oldWs = webSocket
        webSocket = null
        oldWs?.close(1000, "User disconnect")
        _wsState.value = ConnectionState.DISCONNECTED
    }

    private fun scheduleReconnect() {
        if (reconnectJob?.isActive == true) return
        reconnectJob = scope.launch {
            val delayMs = (1500L * (1L shl reconnectAttempt.coerceAtMost(4))).coerceAtMost(15000L)
            reconnectAttempt++
            delay(delayMs)
            if (!intentionalDisconnect) {
                connect()
            }
        }
    }

    private fun sendWsJson(obj: JSONObject): Boolean {
        val ws = webSocket ?: return false
        return ws.send(obj.toString())
    }

    private fun handleIncoming(raw: String) {
        try {
            val obj = JSONObject(raw)
            when (obj.optString("type")) {
                "hello", "channels_update" -> {
                    _irssiConnected.value = obj.optBoolean("irssi_connected", _irssiConnected.value)
                    obj.optJSONArray("servers")?.let { arr ->
                        _servers.value = parseServers(arr)
                    }
                    obj.optJSONArray("channels")?.let { arr ->
                        val parsed = parseChannels(arr)
                        _channels.value = parsed

                        // Resolve pending deep link or pending query switch
                        val dl = pendingDeepLink
                        if (dl != null) {
                            val match = parsed.find {
                                it.target.equals(dl.second, ignoreCase = true) &&
                                    (dl.first.isBlank() || it.network.equals(dl.first, ignoreCase = true))
                            }
                            if (match != null) {
                                pendingDeepLink = null
                                selectChannel(match)
                                return
                            }
                        }

                        val current = _activeChannel.value
                        if (current == null && parsed.isNotEmpty()) {
                            selectChannel(parsed.first())
                        } else if (current != null) {
                            parsed.find { it.key.equals(current.key, ignoreCase = true) }?.let {
                                _activeChannel.value = it
                            }
                        }
                    }
                }

                "irssi_status" -> {
                    _irssiConnected.value = obj.optBoolean("irssi_connected", false)
                }

                "history_cleared" -> {
                    val net = obj.optString("network")
                    val tgt = obj.optString("target")
                    val key = "$net|$tgt"
                    _messages.update { map ->
                        map.filterKeys { !it.equals(key, ignoreCase = true) }
                    }
                }

                "message" -> {
                    val m = obj.optJSONObject("message") ?: return
                    val msg = parseMessage(m)
                    val key = "${msg.network}|${msg.target}"
                    var isNew = false
                    _messages.update { map ->
                        val existing = map[key].orEmpty()
                        if (existing.any { it.id == msg.id }) {
                            map
                        } else {
                            isNew = true
                            map + (key to (existing + msg))
                        }
                    }
                    if (isNew && msg.kind != "own" && msg.kind != "own_action" && msg.kind != "event") {
                        if (msg.isPm || msg.isHighlight) {
                            incomingAlertSeq += 1L
                            _incomingAlert.value = incomingAlertSeq to msg
                        }
                    }
                }

                "names" -> {
                    _ownOp.value = obj.optBoolean("own_op", false)
                    _ownHop.value = obj.optBoolean("own_hop", false)
                    val arr = obj.optJSONArray("nicks") ?: return
                    val list = mutableListOf<NickItem>()
                    for (i in 0 until arr.length()) {
                        val n = arr.getJSONObject(i)
                        list.add(
                            NickItem(
                                nick = n.optString("nick"),
                                host = n.optString("host"),
                                prefix = n.optString("prefix"),
                                op = n.optBoolean("op"),
                                halfop = n.optBoolean("halfop"),
                                voice = n.optBoolean("voice"),
                                ignored = n.optBoolean("ignored", false)
                            )
                        )
                    }
                    list.sortWith(
                        compareByDescending<NickItem> { it.op }
                            .thenByDescending { it.halfop }
                            .thenByDescending { it.voice }
                            .thenBy { it.nick.lowercase() }
                    )
                    _nicklist.value = list
                }

                "channel_info" -> {
                    val bans = parseStringArray(obj.optJSONArray("bans"))
                    _channelModeInfo.value = ChannelModeInfo(
                        network = obj.optString("network"),
                        target = obj.optString("target"),
                        topic = obj.optString("topic"),
                        mode = obj.optString("mode"),
                        key = obj.optString("key"),
                        limit = obj.optInt("limit", 0),
                        bans = bans,
                        excepts = _channelModeInfo.value?.takeIf {
                            it.target.equals(obj.optString("target"), ignoreCase = true)
                        }?.excepts.orEmpty(),
                        invex = _channelModeInfo.value?.takeIf {
                            it.target.equals(obj.optString("target"), ignoreCase = true)
                        }?.invex.orEmpty()
                    )
                }

                "mode_list" -> {
                    val tgt = obj.optString("target")
                    val kind = obj.optString("kind")
                    val items = parseStringArray(obj.optJSONArray("items"))
                    val current = _channelModeInfo.value ?: ChannelModeInfo(
                        network = obj.optString("network"),
                        target = tgt
                    )
                    if (current.target.equals(tgt, ignoreCase = true)) {
                        _channelModeInfo.value = when (kind) {
                            "e" -> current.copy(excepts = items)
                            "I" -> current.copy(invex = items)
                            else -> current
                        }
                    }
                }

                "whois" -> {
                    _whoisInfo.value = WhoisInfo(
                        nick = obj.optString("nick"),
                        network = obj.optString("network"),
                        userhost = obj.optString("userhost"),
                        realname = obj.optString("realname"),
                        server = obj.optString("server"),
                        channels = obj.optString("channels"),
                        idle = obj.optString("idle"),
                        signon = obj.optString("signon"),
                        account = obj.optString("account"),
                        away = obj.optString("away"),
                        ircop = obj.optString("ircop"),
                        secure = obj.optString("secure"),
                        actual = obj.optString("actual"),
                        modes = obj.optString("modes")
                    )
                }

                "scripts_update" -> {
                    obj.optJSONArray("scripts")?.let { arr ->
                        _scripts.value = parseScripts(arr)
                    }
                }

                "ctcp_reply" -> {
                    val from = obj.optString("nick")
                    val reply = obj.optString("reply")
                    _toastMessage.value = "CTCP od $from: $reply"
                }

                "otr_status" -> {
                    val net = obj.optString("network").lowercase()
                    val tgt = obj.optString("target").lowercase()
                    val state = obj.optString("state", "off")
                    _otrStates.update { it + ("$net|$tgt" to state) }
                }

                "otr_info" -> {
                    val text = obj.optString("text")
                    if (text.isNotBlank()) {
                        _otrInfoText.value = text
                    }
                }

                "marks_update" -> {
                    _nickMarks.value = parseNickMarks(obj.optJSONArray("marks"))
                }

                "dcc_offer" -> {
                    if (obj.has("offers")) {
                        _dccOffers.value = parseDccOffers(obj.optJSONArray("offers"))
                    }
                    obj.optJSONObject("offer")?.let { o ->
                        _toastMessage.value = "Oferta DCC od ${o.optString("nick")}: ${o.optString("file")}"
                    }
                }

                "dcc_status" -> {
                    if (obj.has("offers")) {
                        _dccOffers.value = parseDccOffers(obj.optJSONArray("offers"))
                    }
                    val st = obj.optString("status")
                    if (st == "done") {
                        _toastMessage.value = "Odebrano plik DCC: ${obj.optString("file")}"
                        fetchDccFiles()
                    }
                }
            }
        } catch (_: Exception) {
            // Ignore malformed packets
        }
    }

    fun selectChannel(channel: ChannelInfo) {
        _activeChannel.value = channel
        _nicklist.value = emptyList()
        sendWsJson(
            JSONObject()
                .put("cmd", "set_active")
                .put("network", channel.network)
                .put("target", channel.target)
        )
        loadMessages(channel, limit = 100)
        if (!channel.isPm) {
            requestNames(channel)
        }
    }

    fun loadMessages(channel: ChannelInfo, beforeId: Long? = null, limit: Int = 100) {
        scope.launch {
            if (beforeId != null) _isLoadingOlder.value = true
            try {
                val base = _serverUrl.value.trimEnd('/')
                val url = buildString {
                    append("$base/api/messages?network=")
                    append(URLEncoder.encode(channel.network, "UTF-8"))
                    append("&target=")
                    append(URLEncoder.encode(channel.target, "UTF-8"))
                    append("&limit=$limit")
                    if (beforeId != null) append("&before_id=$beforeId")
                }
                val req = Request.Builder()
                    .url(url)
                    .header("Authorization", "Bearer ${_token.value}")
                    .get()
                    .build()
                http.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@launch
                    val body = resp.body?.string() ?: return@launch
                    val arr = JSONObject(body).optJSONArray("messages") ?: return@launch
                    val fetched = mutableListOf<ChatMessage>()
                    for (i in 0 until arr.length()) {
                        fetched.add(parseMessage(arr.getJSONObject(i)))
                    }
                    val key = channel.key
                    _messages.update { map ->
                        val existing = map[key].orEmpty()
                        val merged = (fetched + existing)
                            .associateBy { it.id }
                            .values
                            .sortedBy { it.id }
                        map + (key to merged)
                    }
                }
            } catch (_: Exception) {
            } finally {
                if (beforeId != null) _isLoadingOlder.value = false
            }
        }
    }

    fun sendMessage(text: String) {
        val ch = _activeChannel.value ?: return
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return
        val sentViaWs = sendWsJson(
            JSONObject()
                .put("cmd", "send_msg")
                .put("network", ch.network)
                .put("target", ch.target)
                .put("text", trimmed)
        )
        if (!sentViaWs) {
            postJson("/api/send", JSONObject()
                .put("network", ch.network)
                .put("target", ch.target)
                .put("text", trimmed))
        }
    }

    fun requestNames(channel: ChannelInfo? = _activeChannel.value) {
        val ch = channel ?: return
        sendWsJson(
            JSONObject()
                .put("cmd", "get_names")
                .put("network", ch.network)
                .put("target", ch.target)
        )
    }

    fun requestChannelInfo(channel: ChannelInfo? = _activeChannel.value) {
        val ch = channel ?: return
        sendWsJson(
            JSONObject()
                .put("cmd", "get_channel_info")
                .put("network", ch.network)
                .put("target", ch.target)
        )
    }

    fun setChannelMode(network: String, target: String, mode: String) {
        postJson(
            "/api/mode",
            JSONObject()
                .put("network", network)
                .put("target", target)
                .put("mode", mode)
        )
    }

    fun setChannelTopic(network: String, target: String, topic: String) {
        postJson(
            "/api/topic",
            JSONObject()
                .put("network", network)
                .put("target", target)
                .put("topic", topic)
        )
    }

    fun kickUser(network: String, target: String, nick: String, reason: String = "") {
        postJson(
            "/api/kick",
            JSONObject()
                .put("network", network)
                .put("target", target)
                .put("nick", nick)
                .put("reason", reason)
        )
    }

    fun banUser(network: String, target: String, mask: String, kickNick: String = "", reason: String = "") {
        postJson(
            "/api/ban",
            JSONObject()
                .put("network", network)
                .put("target", target)
                .put("mask", mask)
                .put("kick_nick", kickNick)
                .put("reason", reason)
        )
    }

    fun requestWhois(network: String, nick: String) {
        _whoisInfo.value = null
        postJson("/api/whois", JSONObject().put("network", network).put("nick", nick))
    }

    fun setIgnore(nick: String, ignore: Boolean) {
        val endpoint = if (ignore) "/api/ignore" else "/api/unignore"
        postJson(endpoint, JSONObject().put("nick", nick))
        _toastMessage.value = if (ignore) "Ignorujesz: $nick" else "Przestano ignorować: $nick"
    }

    fun markRead(channel: ChannelInfo) {
        postJson("/api/read", JSONObject().put("network", channel.network).put("target", channel.target))
    }

    fun setPinned(channel: ChannelInfo, pinned: Boolean) {
        postJson(
            "/api/channels/pin",
            JSONObject()
                .put("network", channel.network)
                .put("target", channel.target)
                .put("pinned", pinned)
        )
    }

    fun clearHistory(channel: ChannelInfo) {
        postJson(
            "/api/channels/clear",
            JSONObject()
                .put("network", channel.network)
                .put("target", channel.target)
        )
        _toastMessage.value = "Wyczyszczono historię: ${channel.target}"
    }

    fun joinChannel(network: String, channelName: String) {
        postJson("/api/join", JSONObject().put("network", network).put("channel", channelName.trim()))
    }

    fun openQuery(network: String, nick: String, switchImmediately: Boolean = true) {
        val cleanNick = nick.trim()
        if (cleanNick.isEmpty()) return
        if (switchImmediately) {
            val local = ChannelInfo(
                network = network,
                target = cleanNick,
                isPm = true,
                topic = "",
                ownNick = _activeChannel.value?.ownNick ?: "",
                lastMsgTs = System.currentTimeMillis(),
                lastMsgPreview = "",
                unreadCount = 0,
                highlightCount = 0
            )
            pendingDeepLink = network to cleanNick
            val already = _channels.value.find {
                it.isPm && it.target.equals(cleanNick, ignoreCase = true) &&
                    (network.isBlank() || it.network.equals(network, ignoreCase = true))
            }
            selectChannel(already ?: local)
        }
        postJson("/api/query", JSONObject().put("network", network).put("nick", cleanNick))
    }

    fun closeWindow(channel: ChannelInfo) {
        scope.launch {
            val base = _serverUrl.value.trimEnd('/')
            val payload = JSONObject()
                .put("network", channel.network)
                .put("target", channel.target)
                .toString()
                .toRequestBody(jsonMedia)
            val req = Request.Builder()
                .url("$base/api/close")
                .header("Authorization", "Bearer ${_token.value}")
                .post(payload)
                .build()
            runCatching { http.newCall(req).execute().close() }
            if (_activeChannel.value?.key == channel.key) {
                val remaining = _channels.value.filterNot { it.key == channel.key }
                _activeChannel.value = remaining.firstOrNull()
                _activeChannel.value?.let { selectChannel(it) }
            }
        }
    }

    fun uploadDccFile(network: String, nick: String, uri: Uri) {
        scope.launch {
            try {
                _toastMessage.value = "Wysyłanie pliku do $nick..."
                val resolver = context.contentResolver
                var fileName = "plik"
                resolver.query(uri, null, null, null, null)?.use { cursor ->
                    val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0 && cursor.moveToFirst()) {
                        fileName = cursor.getString(idx) ?: "plik"
                    }
                }
                val bytes = resolver.openInputStream(uri)?.use { it.readBytes() }
                if (bytes == null) {
                    _toastMessage.value = "Nie udało się odczytać pliku"
                    return@launch
                }
                val mime = resolver.getType(uri) ?: "application/octet-stream"
                val multipart = MultipartBody.Builder()
                    .setType(MultipartBody.FORM)
                    .addFormDataPart("network", network)
                    .addFormDataPart("nick", nick)
                    .addFormDataPart("file", fileName, bytes.toRequestBody(mime.toMediaTypeOrNull()))
                    .build()
                val base = _serverUrl.value.trimEnd('/')
                val req = Request.Builder()
                    .url("$base/api/dcc/send")
                    .header("Authorization", "Bearer ${_token.value}")
                    .post(multipart)
                    .build()
                http.newCall(req).execute().use { resp ->
                    if (resp.isSuccessful) {
                        _toastMessage.value = "DCC SEND uruchomiony: $fileName → $nick"
                    } else {
                        _toastMessage.value = "Błąd DCC (HTTP ${resp.code})"
                    }
                }
            } catch (e: Exception) {
                _toastMessage.value = "Błąd wysyłania DCC: ${e.message}"
            }
        }
    }

    fun fetchNotifySettings() {
        scope.launch {
            _notifyStatus.value = null
            try {
                val base = _serverUrl.value.trimEnd('/')
                val req = Request.Builder()
                    .url("$base/api/notifications")
                    .header("Authorization", "Bearer ${_token.value}")
                    .get()
                    .build()
                http.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) {
                        _notifyStatus.value = "Błąd odczytu ustawień (HTTP ${resp.code})"
                        return@launch
                    }
                    val obj = JSONObject(resp.body?.string() ?: return@launch)
                    _notifySettings.value = NotifySettings(
                        enabled = obj.optBoolean("enabled", true),
                        notifyPm = obj.optBoolean("notify_pm", true),
                        notifyHighlight = obj.optBoolean("notify_highlight", true),
                        notifyAll = obj.optBoolean("notify_all", false),
                        notifyWhenShellActive = obj.optBoolean("notify_when_shell_active", false),
                        otrNoLog = obj.optBoolean("otr_no_log", true),
                        keywords = obj.optString("keywords", ""),
                        topic = obj.optString("topic", "IRC")
                    )
                }
            } catch (e: Exception) {
                _notifyStatus.value = e.message ?: "Błąd połączenia"
            }
        }
    }

    fun saveNotifySettings(settings: NotifySettings) {
        scope.launch {
            _notifyStatus.value = "Zapisywanie..."
            try {
                val base = _serverUrl.value.trimEnd('/')
                val body = JSONObject()
                    .put("enabled", settings.enabled)
                    .put("notify_pm", settings.notifyPm)
                    .put("notify_highlight", settings.notifyHighlight)
                    .put("notify_all", settings.notifyAll)
                    .put("notify_when_shell_active", settings.notifyWhenShellActive)
                    .put("otr_no_log", settings.otrNoLog)
                    .put("keywords", settings.keywords.trim())
                    .put("topic", settings.topic.trim())
                    .toString()
                    .toRequestBody(jsonMedia)
                val req = Request.Builder()
                    .url("$base/api/notifications")
                    .header("Authorization", "Bearer ${_token.value}")
                    .put(body)
                    .build()
                http.newCall(req).execute().use { resp ->
                    if (resp.isSuccessful) {
                        _notifySettings.value = settings
                        _notifyStatus.value = "Zapisano!"
                    } else {
                        _notifyStatus.value = "Błąd zapisu (HTTP ${resp.code})"
                    }
                }
            } catch (e: Exception) {
                _notifyStatus.value = e.message ?: "Błąd zapisu"
            }
        }
    }

    fun sendTestNotification() {
        scope.launch {
            _notifyStatus.value = "Wysyłanie testu..."
            try {
                val base = _serverUrl.value.trimEnd('/')
                val req = Request.Builder()
                    .url("$base/api/notifications/test")
                    .header("Authorization", "Bearer ${_token.value}")
                    .post("{}".toRequestBody(jsonMedia))
                    .build()
                http.newCall(req).execute().use { resp ->
                    _notifyStatus.value = if (resp.isSuccessful) {
                        "Wysłano testowe powiadomienie!"
                    } else {
                        "Błąd Ntfy (HTTP ${resp.code})"
                    }
                }
            } catch (e: Exception) {
                _notifyStatus.value = e.message ?: "Błąd wysyłania"
            }
        }
    }

    fun setChannelNotifyMode(channel: ChannelInfo, mode: String) {
        postJson(
            "/api/channels/notify",
            JSONObject()
                .put("network", channel.network)
                .put("target", channel.target)
                .put("notify_mode", mode)
        )
    }

    fun sendCtcp(network: String, nick: String, command: String, text: String = "") {
        postJson(
            "/api/ctcp",
            JSONObject()
                .put("network", network)
                .put("nick", nick)
                .put("command", command)
                .put("text", text)
        )
        _toastMessage.value = "Wysłano CTCP $command do $nick"
    }

    fun sendOtrAction(network: String, nick: String, action: String, secret: String = "") {
        postJson(
            "/api/otr",
            JSONObject()
                .put("network", network)
                .put("nick", nick)
                .put("action", action)
                .put("secret", secret)
        )
    }

    fun fetchAutoop() {
        scope.launch {
            try {
                val base = _serverUrl.value.trimEnd('/')
                val req = Request.Builder()
                    .url("$base/api/autoop")
                    .header("Authorization", "Bearer ${_token.value}")
                    .get()
                    .build()
                http.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@launch
                    val arr = JSONObject(resp.body?.string() ?: return@launch).optJSONArray("entries")
                    _autoopEntries.value = parseAutoop(arr)
                }
            } catch (_: Exception) {}
        }
    }

    fun addAutoop(mask: String, channels: String, dynamic: Boolean) {
        scope.launch {
            try {
                val base = _serverUrl.value.trimEnd('/')
                val body = JSONObject()
                    .put("mask", mask.trim())
                    .put("channels", channels.trim())
                    .put("dynamic", dynamic)
                    .toString()
                    .toRequestBody(jsonMedia)
                val req = Request.Builder()
                    .url("$base/api/autoop")
                    .header("Authorization", "Bearer ${_token.value}")
                    .post(body)
                    .build()
                http.newCall(req).execute().use { resp ->
                    if (resp.isSuccessful) {
                        val arr = JSONObject(resp.body?.string() ?: return@launch).optJSONArray("entries")
                        _autoopEntries.value = parseAutoop(arr)
                        _toastMessage.value = "Dodano do autoop!"
                    }
                }
            } catch (_: Exception) {}
        }
    }

    fun updateAutoop(index: Int, mask: String, channels: String, dynamic: Boolean) {
        scope.launch {
            try {
                val base = _serverUrl.value.trimEnd('/')
                val body = JSONObject()
                    .put("mask", mask.trim())
                    .put("channels", channels.trim())
                    .put("dynamic", dynamic)
                    .toString()
                    .toRequestBody(jsonMedia)
                val req = Request.Builder()
                    .url("$base/api/autoop/$index")
                    .header("Authorization", "Bearer ${_token.value}")
                    .put(body)
                    .build()
                http.newCall(req).execute().use { resp ->
                    if (resp.isSuccessful) {
                        val arr = JSONObject(resp.body?.string() ?: return@launch).optJSONArray("entries")
                        _autoopEntries.value = parseAutoop(arr)
                        _toastMessage.value = "Zaktualizowano autoop!"
                    }
                }
            } catch (_: Exception) {}
        }
    }

    fun deleteAutoop(index: Int) {
        scope.launch {
            try {
                val base = _serverUrl.value.trimEnd('/')
                val req = Request.Builder()
                    .url("$base/api/autoop/$index")
                    .header("Authorization", "Bearer ${_token.value}")
                    .delete()
                    .build()
                http.newCall(req).execute().use { resp ->
                    if (resp.isSuccessful) {
                        val arr = JSONObject(resp.body?.string() ?: return@launch).optJSONArray("entries")
                        _autoopEntries.value = parseAutoop(arr)
                        _toastMessage.value = "Usunięto wpis autoop"
                    }
                }
            } catch (_: Exception) {}
        }
    }

    fun fetchScripts() {
        scope.launch {
            try {
                val base = _serverUrl.value.trimEnd('/')
                val req = Request.Builder()
                    .url("$base/api/scripts")
                    .header("Authorization", "Bearer ${_token.value}")
                    .get()
                    .build()
                http.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@launch
                    val arr = JSONObject(resp.body?.string() ?: return@launch).optJSONArray("scripts")
                    _scripts.value = parseScripts(arr)
                }
            } catch (_: Exception) {}
        }
    }

    fun runScriptAction(name: String, action: String) {
        scope.launch {
            try {
                val base = _serverUrl.value.trimEnd('/')
                val body = JSONObject()
                    .put("name", name)
                    .put("action", action)
                    .toString()
                    .toRequestBody(jsonMedia)
                val req = Request.Builder()
                    .url("$base/api/scripts/action")
                    .header("Authorization", "Bearer ${_token.value}")
                    .post(body)
                    .build()
                http.newCall(req).execute().use { resp ->
                    if (resp.isSuccessful) {
                        val arr = JSONObject(resp.body?.string() ?: return@launch).optJSONArray("scripts")
                        _scripts.value = parseScripts(arr)
                    } else {
                        _toastMessage.value = "Błąd operacji na skrypcie (HTTP ${resp.code})"
                    }
                }
            } catch (_: Exception) {}
        }
    }

    fun fetchCatalog(query: String = "") {
        scope.launch {
            _catalogLoading.value = true
            try {
                val base = _serverUrl.value.trimEnd('/')
                val url = "$base/api/scripts/catalog?limit=80&q=" + URLEncoder.encode(query.trim(), "UTF-8")
                val req = Request.Builder()
                    .url(url)
                    .header("Authorization", "Bearer ${_token.value}")
                    .get()
                    .build()
                http.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) {
                        _toastMessage.value = "Błąd pobierania katalogu (HTTP ${resp.code})"
                        return@launch
                    }
                    val arr = JSONObject(resp.body?.string() ?: return@launch).optJSONArray("scripts")
                    _catalogScripts.value = parseCatalog(arr)
                }
            } catch (e: Exception) {
                _toastMessage.value = "Błąd katalogu: ${e.message}"
            } finally {
                _catalogLoading.value = false
            }
        }
    }

    fun installScript(filename: String) {
        scope.launch {
            try {
                _toastMessage.value = "Pobieranie $filename..."
                val base = _serverUrl.value.trimEnd('/')
                val body = JSONObject().put("name", filename).toString().toRequestBody(jsonMedia)
                val req = Request.Builder()
                    .url("$base/api/scripts/install")
                    .header("Authorization", "Bearer ${_token.value}")
                    .post(body)
                    .build()
                http.newCall(req).execute().use { resp ->
                    val raw = resp.body?.string().orEmpty()
                    if (resp.isSuccessful) {
                        val obj = JSONObject(raw)
                        _scripts.value = parseScripts(obj.optJSONArray("scripts"))
                        _catalogScripts.update { list ->
                            list.map { if (it.filename == filename) it.copy(installed = true) else it }
                        }
                        _pendingInstalledScript.value = filename
                    } else {
                        val detail = runCatching { JSONObject(raw).optString("detail") }.getOrDefault("")
                        _toastMessage.value = detail.ifBlank { "Błąd instalacji (HTTP ${resp.code})" }
                    }
                }
            } catch (e: Exception) {
                _toastMessage.value = "Błąd instalacji: ${e.message}"
            }
        }
    }

    fun setScriptAutorun(filename: String, enabled: Boolean) {
        scope.launch {
            try {
                val base = _serverUrl.value.trimEnd('/')
                val body = JSONObject()
                    .put("name", filename)
                    .put("enabled", enabled)
                    .toString()
                    .toRequestBody(jsonMedia)
                val req = Request.Builder()
                    .url("$base/api/scripts/autorun")
                    .header("Authorization", "Bearer ${_token.value}")
                    .post(body)
                    .build()
                http.newCall(req).execute().use { resp ->
                    if (resp.isSuccessful) {
                        val arr = JSONObject(resp.body?.string() ?: return@launch).optJSONArray("scripts")
                        _scripts.value = parseScripts(arr)
                    } else {
                        _toastMessage.value = "Błąd autorun (HTTP ${resp.code})"
                    }
                }
            } catch (_: Exception) {}
        }
    }

    fun deleteScript(filename: String) {
        scope.launch {
            try {
                val base = _serverUrl.value.trimEnd('/')
                val req = Request.Builder()
                    .url("$base/api/scripts/" + URLEncoder.encode(filename, "UTF-8"))
                    .header("Authorization", "Bearer ${_token.value}")
                    .delete()
                    .build()
                http.newCall(req).execute().use { resp ->
                    if (resp.isSuccessful) {
                        val arr = JSONObject(resp.body?.string() ?: return@launch).optJSONArray("scripts")
                        _scripts.value = parseScripts(arr)
                        _catalogScripts.update { list ->
                            list.map { if (it.filename == filename) it.copy(installed = false) else it }
                        }
                        _toastMessage.value = "Usunięto skrypt: $filename"
                    } else {
                        _toastMessage.value = "Błąd usuwania (HTTP ${resp.code})"
                    }
                }
            } catch (_: Exception) {}
        }
    }

    private fun parseCatalog(arr: JSONArray?): List<CatalogScript> {
        if (arr == null) return emptyList()
        val list = mutableListOf<CatalogScript>()
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            list.add(
                CatalogScript(
                    filename = o.optString("filename"),
                    name = o.optString("name"),
                    description = o.optString("description"),
                    authors = o.optString("authors"),
                    version = o.optString("version"),
                    modules = parseStringArray(o.optJSONArray("modules")),
                    missingModules = parseStringArray(o.optJSONArray("missing_modules")),
                    installed = o.optBoolean("installed", false)
                )
            )
        }
        return list
    }

    private fun parseAutoop(arr: JSONArray?): List<AutoopEntry> {
        if (arr == null) return emptyList()
        val list = mutableListOf<AutoopEntry>()
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            list.add(
                AutoopEntry(
                    index = o.optInt("index", i),
                    mask = o.optString("mask"),
                    channels = o.optString("channels"),
                    dynamic = o.optBoolean("dynamic", false)
                )
            )
        }
        return list
    }

    private fun parseScripts(arr: JSONArray?): List<ScriptInfo> {
        if (arr == null) return emptyList()
        val list = mutableListOf<ScriptInfo>()
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            list.add(
                ScriptInfo(
                    name = o.optString("name"),
                    autorun = o.optBoolean("autorun", false),
                    loaded = o.optBoolean("loaded", false),
                    protected = o.optBoolean("protected", false),
                    description = o.optString("description", ""),
                    version = o.optString("version", ""),
                    commands = parseStringArray(o.optJSONArray("commands"))
                )
            )
        }
        return list
    }

    private fun postJson(path: String, payload: JSONObject) {
        scope.launch {
            val base = _serverUrl.value.trimEnd('/')
            val req = Request.Builder()
                .url("$base$path")
                .header("Authorization", "Bearer ${_token.value}")
                .post(payload.toString().toRequestBody(jsonMedia))
                .build()
            runCatching { http.newCall(req).execute().close() }
        }
    }

    private fun parseStringArray(arr: JSONArray?): List<String> {
        if (arr == null) return emptyList()
        val list = mutableListOf<String>()
        for (i in 0 until arr.length()) {
            val s = arr.optString(i)
            if (s.isNotBlank()) list.add(s)
        }
        return list
    }

    private fun parseServers(arr: JSONArray): List<ServerInfo> {
        val list = mutableListOf<ServerInfo>()
        for (i in 0 until arr.length()) {
            val s = arr.getJSONObject(i)
            list.add(
                ServerInfo(
                    tag = s.optString("tag"),
                    address = s.optString("address"),
                    nick = s.optString("nick"),
                    connected = s.optBoolean("connected")
                )
            )
        }
        return list
    }

    private fun parseChannels(arr: JSONArray): List<ChannelInfo> {
        val list = mutableListOf<ChannelInfo>()
        for (i in 0 until arr.length()) {
            val c = arr.getJSONObject(i)
            list.add(
                ChannelInfo(
                    network = c.optString("network"),
                    target = c.optString("target"),
                    isPm = c.optBoolean("is_pm"),
                    topic = c.optString("topic"),
                    ownNick = c.optString("own_nick"),
                    lastMsgTs = c.optLong("last_msg_ts"),
                    lastMsgPreview = c.optString("last_msg_preview"),
                    unreadCount = c.optInt("unread_count"),
                    highlightCount = c.optInt("highlight_count"),
                    notifyMode = c.optString("notify_mode", "default"),
                    pinned = c.optBoolean("pinned", false),
                    ignored = c.optBoolean("ignored", false),
                    joined = c.optBoolean("joined", true)
                )
            )
        }
        return list
    }

    private fun parseMessage(m: JSONObject): ChatMessage = ChatMessage(
        id = m.optLong("id"),
        network = m.optString("network"),
        target = m.optString("target"),
        nick = m.optString("nick"),
        text = m.optString("text"),
        kind = m.optString("kind"),
        isPm = m.optBoolean("is_pm"),
        isHighlight = m.optBoolean("is_highlight"),
        ts = m.optLong("ts")
    )
}
