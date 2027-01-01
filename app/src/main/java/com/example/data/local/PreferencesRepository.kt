package com.example.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.localization.AppLanguage
import com.example.ui.theme.AccentTheme
import com.example.ui.theme.ThemeMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.kurdStbPrefs: DataStore<Preferences> by preferencesDataStore(name = "kurdstb_prefs")

enum class AspectRatioMode(val key: String) {
    FIT("fit"),
    FILL("fill"),
    ZOOM("zoom"),
    RATIO_16_9("16_9"),
    RATIO_4_3("4_3");

    companion object {
        fun fromKey(key: String): AspectRatioMode =
            entries.firstOrNull { it.key == key } ?: FIT
    }
}

enum class BufferProfile(val key: String, val minMs: Int, val maxMs: Int, val playbackMs: Int) {
    LOW_LATENCY("low_latency", 5_000, 15_000, 1_000),
    NORMAL("normal", 15_000, 35_000, 2_500),
    STABLE("stable", 25_000, 75_000, 4_000),
    ULTRA_4K("ultra_4k", 35_000, 120_000, 5_000);

    companion object {
        fun fromKey(key: String): BufferProfile =
            entries.firstOrNull { it.key == key } ?: NORMAL
    }
}

enum class PlayerEngineMode(val key: String) {
    AUTO("auto"),
    MPV("mpv"),
    EXO("exo");

    companion object {
        fun fromKey(key: String): PlayerEngineMode = when (key.lowercase()) {
            "mpv", "vlc" -> MPV
            "exo" -> EXO
            else -> AUTO
        }
    }
}

enum class DecoderMode(val key: String) {
    HW_PLUS("hw_plus"),
    HW("hw"),
    SW("sw");

    companion object {
        fun fromKey(key: String): DecoderMode =
            entries.firstOrNull { it.key == key } ?: HW_PLUS
    }
}

data class AppPreferences(
    val language: AppLanguage = AppLanguage.KURDISH,
    val activePortalId: Long = -1L,
    val themeMode: ThemeMode = ThemeMode.DARK,
    val accentTheme: AccentTheme = AccentTheme.CYAN_SKY,
    val aspectRatioMode: AspectRatioMode = AspectRatioMode.FIT,
    val playerEngineMode: PlayerEngineMode = PlayerEngineMode.AUTO,
    val decoderMode: DecoderMode = DecoderMode.HW_PLUS,
    val useTextureView: Boolean = true,
    val preferExternalPlayer: Boolean = false,
    val autoPlayLastChannel: Boolean = false,
    val bufferProfile: BufferProfile = BufferProfile.NORMAL,
    val compactMode: Boolean = false,
    val userAgent: String = "Mozilla/5.0 (QtEmbedded; U; Linux; C) AppleWebKit/533.3 (KHTML, like Gecko) MAG200 stbapp ver: 2 rev: 250 Safari/533.3",
    val parentalEnabled: Boolean = false,
    val parentalPin: String = "",
    val lastChannelId: Long = -1L,
)

class PreferencesRepository(private val context: Context) {

    private object Keys {
        val LANGUAGE = stringPreferencesKey("language")
        val ACTIVE_PORTAL_ID = longPreferencesKey("active_portal_id")
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val ACCENT_THEME = stringPreferencesKey("accent_theme")
        val ASPECT_RATIO = stringPreferencesKey("aspect_ratio")
        val PLAYER_ENGINE = stringPreferencesKey("player_engine")
        val DECODER_MODE = stringPreferencesKey("decoder_mode")
        val USE_TEXTURE_VIEW = booleanPreferencesKey("use_texture_view")
        val EXTERNAL_PLAYER = booleanPreferencesKey("external_player")
        val AUTO_PLAY_LAST = booleanPreferencesKey("auto_play_last")
        val BUFFER_PROFILE = stringPreferencesKey("buffer_profile")
        val COMPACT_MODE = booleanPreferencesKey("compact_mode")
        val USER_AGENT = stringPreferencesKey("user_agent")
        val PARENTAL_ENABLED = booleanPreferencesKey("parental_enabled")
        val PARENTAL_PIN = stringPreferencesKey("parental_pin")
        val LAST_CHANNEL_ID = longPreferencesKey("last_channel_id")
    }

    val preferences: Flow<AppPreferences> = context.kurdStbPrefs.data.map { prefs ->
        AppPreferences(
            language = AppLanguage.fromCode(prefs[Keys.LANGUAGE] ?: AppLanguage.KURDISH.code),
            activePortalId = prefs[Keys.ACTIVE_PORTAL_ID] ?: -1L,
            themeMode = ThemeMode.fromKey(prefs[Keys.THEME_MODE] ?: ThemeMode.DARK.key),
            accentTheme = AccentTheme.fromKey(prefs[Keys.ACCENT_THEME] ?: AccentTheme.CYAN_SKY.key),
            aspectRatioMode = AspectRatioMode.fromKey(prefs[Keys.ASPECT_RATIO] ?: AspectRatioMode.FIT.key),
            playerEngineMode = PlayerEngineMode.fromKey(prefs[Keys.PLAYER_ENGINE] ?: PlayerEngineMode.AUTO.key),
            decoderMode = DecoderMode.fromKey(prefs[Keys.DECODER_MODE] ?: DecoderMode.HW_PLUS.key),
            useTextureView = prefs[Keys.USE_TEXTURE_VIEW] ?: true,
            preferExternalPlayer = prefs[Keys.EXTERNAL_PLAYER] ?: false,
            autoPlayLastChannel = prefs[Keys.AUTO_PLAY_LAST] ?: false,
            bufferProfile = BufferProfile.fromKey(prefs[Keys.BUFFER_PROFILE] ?: BufferProfile.NORMAL.key),
            compactMode = prefs[Keys.COMPACT_MODE] ?: false,
            userAgent = prefs[Keys.USER_AGENT] ?: "Mozilla/5.0 (QtEmbedded; U; Linux; C) AppleWebKit/533.3 (KHTML, like Gecko) MAG200 stbapp ver: 2 rev: 250 Safari/533.3",
            parentalEnabled = prefs[Keys.PARENTAL_ENABLED] ?: false,
            parentalPin = prefs[Keys.PARENTAL_PIN] ?: "",
            lastChannelId = prefs[Keys.LAST_CHANNEL_ID] ?: -1L,
        )
    }

    suspend fun setLanguage(language: AppLanguage) {
        context.kurdStbPrefs.edit { it[Keys.LANGUAGE] = language.code }
    }

    suspend fun setActivePortalId(portalId: Long) {
        context.kurdStbPrefs.edit { it[Keys.ACTIVE_PORTAL_ID] = portalId }
    }

    suspend fun setThemeMode(mode: ThemeMode) {
        context.kurdStbPrefs.edit { it[Keys.THEME_MODE] = mode.key }
    }

    suspend fun setAccentTheme(theme: AccentTheme) {
        context.kurdStbPrefs.edit { it[Keys.ACCENT_THEME] = theme.key }
    }

    suspend fun setAspectRatio(mode: AspectRatioMode) {
        context.kurdStbPrefs.edit { it[Keys.ASPECT_RATIO] = mode.key }
    }

    suspend fun setPlayerEngineMode(mode: PlayerEngineMode) {
        context.kurdStbPrefs.edit { it[Keys.PLAYER_ENGINE] = mode.key }
    }

    suspend fun setDecoderMode(mode: DecoderMode) {
        context.kurdStbPrefs.edit { it[Keys.DECODER_MODE] = mode.key }
    }

    suspend fun setUseTextureView(enabled: Boolean) {
        context.kurdStbPrefs.edit { it[Keys.USE_TEXTURE_VIEW] = enabled }
    }

    suspend fun setPreferExternalPlayer(enabled: Boolean) {
        context.kurdStbPrefs.edit { it[Keys.EXTERNAL_PLAYER] = enabled }
    }

    suspend fun setAutoPlayLastChannel(enabled: Boolean) {
        context.kurdStbPrefs.edit { it[Keys.AUTO_PLAY_LAST] = enabled }
    }

    suspend fun setBufferProfile(profile: BufferProfile) {
        context.kurdStbPrefs.edit { it[Keys.BUFFER_PROFILE] = profile.key }
    }

    suspend fun setCompactMode(enabled: Boolean) {
        context.kurdStbPrefs.edit { it[Keys.COMPACT_MODE] = enabled }
    }

    suspend fun setUserAgent(userAgent: String) {
        context.kurdStbPrefs.edit {
            it[Keys.USER_AGENT] = userAgent.ifBlank { "Mozilla/5.0 (QtEmbedded; U; Linux; C) AppleWebKit/533.3 (KHTML, like Gecko) MAG200 stbapp ver: 2 rev: 250 Safari/533.3" }
        }
    }

    suspend fun setParentalPin(pin: String, enabled: Boolean) {
        context.kurdStbPrefs.edit {
            it[Keys.PARENTAL_PIN] = pin
            it[Keys.PARENTAL_ENABLED] = enabled
        }
    }

    suspend fun setParentalEnabled(enabled: Boolean) {
        context.kurdStbPrefs.edit { it[Keys.PARENTAL_ENABLED] = enabled }
    }

    suspend fun setLastChannelId(channelId: Long) {
        context.kurdStbPrefs.edit { it[Keys.LAST_CHANNEL_ID] = channelId }
    }
}
