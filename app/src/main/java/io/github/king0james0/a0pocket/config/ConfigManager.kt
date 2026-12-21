package io.github.king0james0.a0pocket.config

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.File

object ConfigManager {
    private const val PREFS = "a0pocket_prefs"

    private const val K_DISPLAY_NAME = "display_name"
    private const val K_SERVICE_ENABLED = "service_enabled"
    private const val K_ACTIVE_CHAT_CONTEXT = "active_chat_context"
    private const val K_DEMO_MODE = "demo_mode"
    private const val K_LITE_MODE = "lite_mode"
    private const val K_COMMAND_MODE = "command_mode"
    private const val K_AGREED_VERSION = "agreed_version"
    private const val K_AGREED_AT = "agreed_at"
    private const val K_LOCK_APP = "lock_app"
    private const val K_USER_AVATAR_PATH = "user_avatar_path"
    private const val K_AUTO_START_ON_BOOT = "auto_start_on_boot"
    private const val K_SSH_HOST = "ssh_host"
    private const val K_SSH_USER = "ssh_user"
    private const val K_SSH_PORT = "ssh_port"
    private const val K_THEME_MODE = "theme_mode"
    private const val K_NEW_ITEM_SOUND = "new_item_sound"
    private const val K_TERMINAL_FONT_SP = "terminal_font_sp"

    // Empty = no chat selected. Previously a default chat auto-opened
    // a default chat on every launch (#6). Now the user picks/creates one
    // from the drawer when they're ready.
    private const val DEFAULT_CHAT_CONTEXT = ""

    private lateinit var prefs: SharedPreferences

    private val _displayName = MutableStateFlow<String?>(null)
    val displayNameFlow: StateFlow<String?> = _displayName

    private val _serviceEnabled = MutableStateFlow(false)
    val serviceEnabledFlow: StateFlow<Boolean> = _serviceEnabled

    private val _activeChatContext = MutableStateFlow(DEFAULT_CHAT_CONTEXT)
    val activeChatContextFlow: StateFlow<String> = _activeChatContext

    private val _demoMode = MutableStateFlow(false)
    val demoModeFlow: StateFlow<Boolean> = _demoMode

    // Whether the BootReceiver auto-launches the foreground service on
    // device boot. Default false — the persistent "Connected to Agent Zero"
    // FGS notification stops reappearing after every reboot (#5).
    private val _autoStartOnBoot = MutableStateFlow(false)
    val autoStartOnBootFlow: StateFlow<Boolean> = _autoStartOnBoot

    fun init(context: Context) {
        prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        _displayName.value = prefs.getString(K_DISPLAY_NAME, null)
        _serviceEnabled.value = prefs.getBoolean(K_SERVICE_ENABLED, false)
        _activeChatContext.value = prefs.getString(K_ACTIVE_CHAT_CONTEXT, DEFAULT_CHAT_CONTEXT)
            ?: DEFAULT_CHAT_CONTEXT
        _demoMode.value = prefs.getBoolean(K_DEMO_MODE, false)
        if (prefs.contains(K_USER_AVATAR_PATH)) {        // 0.2.1 removed the Settings photo: drop what 0.2.0 saved
            prefs.edit().remove(K_USER_AVATAR_PATH).apply()
            val dir = File(context.applicationContext.filesDir, "profile")
            File(dir, "avatar.jpg").delete()
            dir.delete()                                  // only when empty
        }
        _autoStartOnBoot.value = prefs.getBoolean(K_AUTO_START_ON_BOOT, false)
        _themeMode.value = ThemeMode.of(prefs.getString(K_THEME_MODE, null))
        _newItemSound.value = prefs.getBoolean(K_NEW_ITEM_SOUND, true)
        _commandMode.value = CommandMode.of(prefs.getString(K_COMMAND_MODE, null))
        _seen.value = prefs.all.mapNotNull { (k, v) -> if (k.startsWith(SEEN) && v is Int) k.removePrefix(SEEN) to v else null }.toMap()
    }

    /**
     * N4: the log version of each chat the user has seen ("seen_<id>"). An idle chat whose version differs shows
     * "New reply". [syncSeen] starts a chat the phone never listed as "read" (no flood of marks after an update,
     * a new pairing or a new demo world) and drops the chats that are gone.
     */
    private const val SEEN = "seen_"
    private val _seen = MutableStateFlow<Map<String, Int>>(emptyMap())
    val seenFlow: StateFlow<Map<String, Int>> = _seen

    fun markSeen(contextId: String, version: Int) {
        if (contextId.isBlank() || _seen.value[contextId] == version) return
        prefs.edit().putInt(SEEN + contextId, version).apply()
        _seen.value = _seen.value + (contextId to version)
    }

    /** N4: one chat list ([versions]: id -> log version) read from the server. */
    fun syncSeen(versions: Map<String, Int>) {
        val old = _seen.value
        val added = versions.filterKeys { it !in old }
        val gone = old.keys - versions.keys
        if (added.isEmpty() && gone.isEmpty()) return
        prefs.edit().apply { added.forEach { (id, v) -> putInt(SEEN + id, v) }; gone.forEach { remove(SEEN + it) } }.apply()
        _seen.value = old - gone + added
    }

    /** Light, dark, or as the phone (A9). An unknown stored value reads as SYSTEM, so it cannot lock anyone out. */
    enum class ThemeMode {
        SYSTEM, LIGHT, DARK;
        companion object { fun of(s: String?) = entries.firstOrNull { it.name == s } ?: SYSTEM }
    }

    private val _themeMode = MutableStateFlow(ThemeMode.SYSTEM)
    val themeModeFlow: StateFlow<ThemeMode> = _themeMode
    var themeMode: ThemeMode
        get() = _themeMode.value
        set(value) {
            prefs.edit().putString(K_THEME_MODE, value.name).apply()
            _themeMode.value = value
        }

    /** "Forget this server" (A9): this phone's pairing is removed here. The SSH target, look and profile stay. */
    fun forgetServer() {
        prefs.edit().remove(K_ACTIVE_CHAT_CONTEXT).remove(K_DEMO_MODE).apply()
        _demoMode.value = false                          // A10: "Forget this server" is also the way out of demo mode
        _activeChatContext.value = DEFAULT_CHAT_CONTEXT
    }

    /** The terminal's SSH host, user and port (A7). Null until the user sets all three. */
    var sshTarget: io.github.king0james0.a0pocket.ssh.SshTarget?
        get() {
            val host = prefs.getString(K_SSH_HOST, null) ?: return null
            val user = prefs.getString(K_SSH_USER, null) ?: return null
            val port = prefs.getInt(K_SSH_PORT, 0).takeIf { it in 1..65535 } ?: return null
            return io.github.king0james0.a0pocket.ssh.SshTarget(host, user, port)
        }
        set(value) {
            prefs.edit().apply {
                if (value == null) {
                    remove(K_SSH_HOST); remove(K_SSH_USER); remove(K_SSH_PORT)
                } else {
                    putString(K_SSH_HOST, value.host); putString(K_SSH_USER, value.user); putInt(K_SSH_PORT, value.port)
                }
            }.apply()
        }

    /** The terminal's text size in sp; a pinch on the terminal changes it and it is kept (B7). */
    var terminalFontSp: Float
        get() = prefs.getFloat(K_TERMINAL_FONT_SP, 11f)
        set(value) { prefs.edit().putFloat(K_TERMINAL_FONT_SP, value).apply() }

    var autoStartOnBoot: Boolean
        get() = _autoStartOnBoot.value
        set(value) {
            prefs.edit().putBoolean(K_AUTO_START_ON_BOOT, value).apply()
            _autoStartOnBoot.value = value
        }

    var displayName: String?
        get() = _displayName.value
        set(value) {
            prefs.edit().apply { if (value == null) remove(K_DISPLAY_NAME) else putString(K_DISPLAY_NAME, value) }.apply()
            _displayName.value = value
        }

    var serviceEnabled: Boolean
        get() = _serviceEnabled.value
        set(value) {
            prefs.edit().putBoolean(K_SERVICE_ENABLED, value).apply()
            _serviceEnabled.value = value
        }

    var activeChatContext: String
        get() = _activeChatContext.value
        set(value) {
            prefs.edit().putString(K_ACTIVE_CHAT_CONTEXT, value).apply()
            _activeChatContext.value = value
            // Opening a real context always exits new-chat compose mode.
            if (value.isNotBlank()) _composingNewChat.value = false
        }

    // Transient (not persisted): true while the user is composing a brand-new
    // chat that hasn't been created on the server yet. The server context is
    // created lazily on the first send, so backing out without sending leaves
    // no empty phantom context behind. Set true by "New chat"; cleared when a
    // real context becomes active (see the setter above).
    private val _composingNewChat = MutableStateFlow(false)
    val composingNewChatFlow: StateFlow<Boolean> = _composingNewChat
    var composingNewChat: Boolean
        get() = _composingNewChat.value
        set(value) { _composingNewChat.value = value }

    /** B4 (James's O3): a new what-is-new item plays the phone's notification sound while the app is open. ON by default. */
    private val _newItemSound = MutableStateFlow(true)
    val newItemSoundFlow: StateFlow<Boolean> = _newItemSound
    var newItemSound: Boolean
        get() = _newItemSound.value
        set(value) {
            prefs.edit().putBoolean(K_NEW_ITEM_SOUND, value).apply()
            _newItemSound.value = value
        }

    var demoMode: Boolean
        get() = _demoMode.value
        set(value) {
            prefs.edit().putBoolean(K_DEMO_MODE, value).apply()
            _demoMode.value = value
        }

    /** "Try the demo" (A10): demo mode on. The profile stays the user's own, so a Forget leaves nothing of the demo. */
    fun applyDemoDefaults() {
        prefs.edit().putBoolean(K_DEMO_MODE, true).apply()
        _demoMode.value = true
    }

    /** L2/L3: the chats are A0 Lite's, on the phone, not a server's. The first-start screens and Settings set it (L4, L12). */
    var liteMode: Boolean
        get() = prefs.getBoolean(K_LITE_MODE, false)
        set(value) { prefs.edit().putBoolean(K_LITE_MODE, value).apply() }

    /** L8 (D-11, O3): what A0 Lite does before a command. An unknown stored value reads as ASK, the safe one. */
    enum class CommandMode(val wire: String, val label: String) {
        ASK("ask", "Restricted"), PLAN("plan", "Plan only"), FREE("free", "Unrestricted");   // names: James, 2026-12-20
        companion object { fun of(s: String?) = entries.firstOrNull { it.name == s } ?: ASK }
    }

    private val _commandMode = MutableStateFlow(CommandMode.ASK)
    val commandModeFlow: StateFlow<CommandMode> = _commandMode
    var commandMode: CommandMode
        get() = _commandMode.value
        set(value) {
            prefs.edit().putString(K_COMMAND_MODE, value.name).apply()
            _commandMode.value = value
        }

    /** L4 (house rule 32): the agreement version the user accepted, 0 = never, and when (ISO time). */
    val agreedVersion: Int get() = prefs.getInt(K_AGREED_VERSION, 0)
    val agreedAt: String? get() = prefs.getString(K_AGREED_AT, null)
    fun agree(version: Int) {
        prefs.edit().putInt(K_AGREED_VERSION, version).putString(K_AGREED_AT, java.time.Instant.now().toString()).apply()
    }

    /** L7: "Lock the app": the phone's PIN, face or fingerprint at start and after 5 minutes away (ui/lock/AppLock). */
    var lockApp: Boolean
        get() = prefs.getBoolean(K_LOCK_APP, false)
        set(value) { prefs.edit().putBoolean(K_LOCK_APP, value).apply() }

    /** True in demo mode, in A0 Lite mode, or when A3's store gave [io.github.king0james0.a0pocket.live.PocketServer] a server. */
    fun isConfigured(): Boolean = demoMode || liteMode || io.github.king0james0.a0pocket.live.PocketServer.url != null

    // Per-chat composer drafts. Stored as one SharedPreferences entry per
    // context id ("draft_<id>") so a blank draft is just a missing key and
    // each chat is independent. The active composer subscribes via the
    // ChatViewModel; ConfigManager itself does not expose a flow because
    // the VM only ever needs the draft for the currently-active context.
    fun getDraft(contextId: String): String {
        if (contextId.isBlank()) return ""
        return prefs.getString(draftKey(contextId), null) ?: ""
    }

    fun setDraft(contextId: String, text: String) {
        if (contextId.isBlank()) return
        val key = draftKey(contextId)
        prefs.edit().apply {
            if (text.isEmpty()) remove(key) else putString(key, text)
        }.apply()
    }

    fun clearDraft(contextId: String) {
        if (contextId.isBlank()) return
        prefs.edit().remove(draftKey(contextId)).apply()
    }

    private fun draftKey(contextId: String): String = "draft_$contextId"
}
