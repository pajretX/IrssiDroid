package ninja.krawczyk.irssidroid

data class ChannelInfo(
    val network: String,
    val target: String,
    val isPm: Boolean,
    val topic: String,
    val ownNick: String,
    val lastMsgTs: Long,
    val lastMsgPreview: String,
    val unreadCount: Int,
    val highlightCount: Int,
    val notifyMode: String = "default",
    val pinned: Boolean = false,
    val ignored: Boolean = false,
    val joined: Boolean = true
) {
    val key: String get() = "$network|$target"
}

data class NotifySettings(
    val enabled: Boolean = true,
    val notifyPm: Boolean = true,
    val notifyHighlight: Boolean = true,
    val notifyAll: Boolean = false,
    val notifyWhenShellActive: Boolean = false,
    val otrNoLog: Boolean = true,
    val keywords: String = "",
    val topic: String = "IRC"
)

data class ChatMessage(
    val id: Long,
    val network: String,
    val target: String,
    val nick: String,
    val text: String,
    val kind: String,
    val isPm: Boolean,
    val isHighlight: Boolean,
    val ts: Long
)

data class NickItem(
    val nick: String,
    val host: String,
    val prefix: String,
    val op: Boolean,
    val halfop: Boolean,
    val voice: Boolean,
    val ignored: Boolean = false
)

data class ChannelModeInfo(
    val network: String = "",
    val target: String = "",
    val topic: String = "",
    val mode: String = "",
    val key: String = "",
    val limit: Int = 0,
    val bans: List<String> = emptyList(),
    val excepts: List<String> = emptyList(),
    val invex: List<String> = emptyList()
)

data class WhoisInfo(
    val nick: String = "",
    val network: String = "",
    val userhost: String = "",
    val realname: String = "",
    val server: String = "",
    val channels: String = "",
    val idle: String = "",
    val signon: String = "",
    val account: String = "",
    val away: String = "",
    val ircop: String = "",
    val secure: String = "",
    val actual: String = "",
    val modes: String = ""
)

data class ServerInfo(
    val tag: String,
    val address: String,
    val nick: String,
    val connected: Boolean
)

data class AutoopEntry(
    val index: Int = -1,
    val mask: String,
    val channels: String,
    val dynamic: Boolean = false
)

data class ScriptInfo(
    val name: String,
    val autorun: Boolean,
    val loaded: Boolean,
    val protected: Boolean = false,
    val description: String = "",
    val version: String = "",
    val commands: List<String> = emptyList()
)

data class CatalogScript(
    val filename: String,
    val name: String,
    val description: String,
    val authors: String,
    val version: String,
    val modules: List<String>,
    val missingModules: List<String>,
    val installed: Boolean
)

data class LogFileInfo(
    val network: String,
    val target: String,
    val relPath: String,
    val sizeBytes: Long,
    val modifiedTs: Long,
    val enabled: Boolean
)

data class LogArchiveInfo(
    val name: String,
    val relPath: String,
    val sizeBytes: Long,
    val modifiedTs: Long
)

data class LogSearchHit(
    val network: String,
    val target: String,
    val line: String
)

data class NickMark(
    val network: String = "",
    val scopeTarget: String = "*",
    val nick: String,
    val colorHex: String = "",
    val highlightBg: Boolean = false,
    val note: String = "",
    val notifyMsg: Boolean = false,
    val notifyJoin: Boolean = false,
    val notifyPartQuit: Boolean = false,
    val notifyNick: Boolean = false
)

data class EventFilters(
    val chatOnly: Boolean = false,
    val showJoin: Boolean = true,
    val showPart: Boolean = true,
    val showQuit: Boolean = true,
    val showNick: Boolean = true,
    val showMode: Boolean = true,
    val showTopic: Boolean = true,
    val showKickBan: Boolean = true
)

data class DccOffer(
    val network: String,
    val nick: String,
    val file: String,
    val size: Long,
    val ip: String = "",
    val port: Int = 0,
    val ts: Long = 0L
)

data class DccFile(
    val name: String,
    val size: Long,
    val mtime: Long
)

data class HapticSettings(
    val enabled: Boolean = true,
    val onLongPress: Boolean = true,
    val onSend: Boolean = true,
    val onAction: Boolean = true,
    val onSwitchChannel: Boolean = false,
    val onHighlight: Boolean = true,
    val onPmMessage: Boolean = true
)

enum class ChannelSortMode(val key: String) {
    ACTIVITY("activity"),
    ALPHA("alpha"),
    CUSTOM("custom");

    companion object {
        fun fromKey(k: String?): ChannelSortMode = entries.find { it.key == k } ?: ACTIVITY
    }
}

enum class AppThemeId(val key: String, val label: String) {
    DARK("dark", "Ciemny (Domyślny)"),
    AMOLED("amoled", "AMOLED (Czerń + fiolet)"),
    AMBER("amber", "Amber CRT (Bursztyn)"),
    TERMINAL("terminal", "Terminal (Retro Green)"),
    NORD("nord", "Nord"),
    LIGHT("light", "Jasny");

    companion object {
        fun fromKey(k: String?): AppThemeId =
            entries.find { it.key == k } ?: DARK
    }
}

enum class ConnectionState {
    DISCONNECTED,
    CONNECTING,
    CONNECTED,
    ERROR
}
