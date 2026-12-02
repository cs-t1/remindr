package io.github.cst1.remindr.data.settings

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import io.github.cst1.remindr.domain.Commute
import io.github.cst1.remindr.domain.EnergyCurve
import androidx.datastore.preferences.core.intPreferencesKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

private val Context.dataStore by preferencesDataStore("settings")

enum class AiProvider(val label: String, val defaultModel: String) {
    OFF("Off (on-device only)", ""),
    HERMES("Hermes (your agent)", "hermes"),
    CUSTOM("Custom OpenAI-compatible server", ""),
}

data class AppSettings(
    val energyDefaults: EnergyCurve = EnergyCurve.DEFAULT,
    val defaultCalendarId: Long? = null,
    val hiddenCalendars: Set<Long> = emptySet(),
    val aiProvider: AiProvider = AiProvider.OFF,
    val aiModel: String = "",
    val aiBaseUrl: String = "",
    val checkInNudges: Boolean = true,
    val nextUpLiveUpdates: Boolean = true,
    val dayFirstDates: Boolean = true,
    val transitionNudges: Boolean = true,
    val transitionLeadMinutes: Int = 10,
    val commute: Commute = Commute(),
    val healthConnectSleep: Boolean = false,
    val morningBrief: Boolean = true,
    val wakeAlarms: Boolean = true,
    val autoAlarm: Boolean = true,
    val autoAlarmMinute: Int = 21 * 60 + 30,
    val prepMinutes: Int = 60,
    val wallpaperColors: Boolean = false,
    val nagMinutes: Int = 10,
    val routines: List<io.github.cst1.remindr.domain.Routine> = io.github.cst1.remindr.domain.Routine.DEFAULTS,
    val speakSteps: Boolean = true,
    val intakeCalendarId: Long? = null,
    val hermesUrl: String = "",
    val hermesConversation: String = "remindr-planning",
    val quickSchedules: List<io.github.cst1.remindr.domain.QuickSchedule> = io.github.cst1.remindr.domain.QuickSchedule.DEFAULTS,
)

class SettingsStore(private val context: Context) {
    private object Keys {
        val curve = stringPreferencesKey("energy_curve")
        val calendar = longPreferencesKey("default_calendar")
        val hidden = stringSetPreferencesKey("hidden_calendars")
        val provider = stringPreferencesKey("ai_provider")
        val model = stringPreferencesKey("ai_model")
        val baseUrl = stringPreferencesKey("ai_base_url")
        val nudges = booleanPreferencesKey("check_in_nudges")
        val liveUpdates = booleanPreferencesKey("next_up_live_updates")
        val dayFirst = booleanPreferencesKey("day_first")
        val transitions = booleanPreferencesKey("transition_nudges")
        val transitionLead = intPreferencesKey("transition_lead")
        val home = stringPreferencesKey("commute_home")
        val work = stringPreferencesKey("commute_work")
        val commuteMinutes = intPreferencesKey("commute_minutes")
        val commuteMode = stringPreferencesKey("commute_mode")
        val healthSleep = booleanPreferencesKey("health_connect_sleep")
        val morningBrief = booleanPreferencesKey("morning_brief")
        val wakeAlarms = booleanPreferencesKey("wake_alarms")
        val autoAlarm = booleanPreferencesKey("auto_alarm")
        val autoAlarmMinute = intPreferencesKey("auto_alarm_minute")
        val prepMinutes = intPreferencesKey("prep_minutes")
        val wallpaperColors = booleanPreferencesKey("wallpaper_colors")
        val nagMinutes = intPreferencesKey("nag_minutes")
        val routines = stringPreferencesKey("routines")
        val speakSteps = booleanPreferencesKey("speak_steps")
        val intakeCalendar = longPreferencesKey("intake_calendar")
        val hermesUrl = stringPreferencesKey("hermes_url")
        val hermesConversation = stringPreferencesKey("hermes_conversation")
        val quickSchedules = stringPreferencesKey("quick_schedules")
    }

    val settings: Flow<AppSettings> = context.dataStore.data.map(::read)

    suspend fun current(): AppSettings = settings.first()

    private fun read(p: Preferences) = AppSettings(
        energyDefaults = EnergyCurve.parse(p[Keys.curve]) ?: EnergyCurve.DEFAULT,
        defaultCalendarId = p[Keys.calendar],
        hiddenCalendars = p[Keys.hidden].orEmpty().mapNotNull { it.toLongOrNull() }.toSet(),
        aiProvider = p[Keys.provider]?.let { runCatching { AiProvider.valueOf(it) }.getOrNull() } ?: AiProvider.OFF,
        aiModel = p[Keys.model].orEmpty(),
        aiBaseUrl = p[Keys.baseUrl].orEmpty(),
        checkInNudges = p[Keys.nudges] ?: true,
        nextUpLiveUpdates = p[Keys.liveUpdates] ?: true,
        dayFirstDates = p[Keys.dayFirst] ?: true,
        transitionNudges = p[Keys.transitions] ?: true,
        transitionLeadMinutes = p[Keys.transitionLead] ?: 10,
        commute = Commute(
            home = p[Keys.home].orEmpty(),
            work = p[Keys.work].orEmpty(),
            defaultMinutes = p[Keys.commuteMinutes] ?: 30,
            mode = p[Keys.commuteMode] ?: "transit",
        ),
        healthConnectSleep = p[Keys.healthSleep] ?: false,
        morningBrief = p[Keys.morningBrief] ?: true,
        wakeAlarms = p[Keys.wakeAlarms] ?: true,
        autoAlarm = p[Keys.autoAlarm] ?: true,
        autoAlarmMinute = p[Keys.autoAlarmMinute] ?: (21 * 60 + 30),
        prepMinutes = p[Keys.prepMinutes] ?: 60,
        wallpaperColors = p[Keys.wallpaperColors] ?: false,
        nagMinutes = p[Keys.nagMinutes] ?: 10,
        routines = p[Keys.routines]?.let { raw -> raw.lines().mapNotNull(io.github.cst1.remindr.domain.Routine::parse) } ?: io.github.cst1.remindr.domain.Routine.DEFAULTS,
        speakSteps = p[Keys.speakSteps] ?: true,
        intakeCalendarId = p[Keys.intakeCalendar],
        hermesUrl = p[Keys.hermesUrl].orEmpty(),
        hermesConversation = p[Keys.hermesConversation] ?: "remindr-planning",
        quickSchedules = p[Keys.quickSchedules]?.lines()?.mapNotNull(io.github.cst1.remindr.domain.QuickSchedule::parse)
            ?: io.github.cst1.remindr.domain.QuickSchedule.DEFAULTS,
    )

    suspend fun update(transform: (AppSettings) -> AppSettings) {
        context.dataStore.edit { p ->
            val s = transform(read(p))
            p[Keys.curve] = s.energyDefaults.serialize()
            s.defaultCalendarId?.let { p[Keys.calendar] = it } ?: p.remove(Keys.calendar)
            p[Keys.hidden] = s.hiddenCalendars.map(Long::toString).toSet()
            p[Keys.provider] = s.aiProvider.name
            p[Keys.model] = s.aiModel
            p[Keys.baseUrl] = s.aiBaseUrl
            p[Keys.nudges] = s.checkInNudges
            p[Keys.liveUpdates] = s.nextUpLiveUpdates
            p[Keys.dayFirst] = s.dayFirstDates
            p[Keys.transitions] = s.transitionNudges
            p[Keys.transitionLead] = s.transitionLeadMinutes
            p[Keys.home] = s.commute.home
            p[Keys.work] = s.commute.work
            p[Keys.commuteMinutes] = s.commute.defaultMinutes
            p[Keys.commuteMode] = s.commute.mode
            p[Keys.healthSleep] = s.healthConnectSleep
            p[Keys.morningBrief] = s.morningBrief
            p[Keys.wakeAlarms] = s.wakeAlarms
            p[Keys.autoAlarm] = s.autoAlarm
            p[Keys.autoAlarmMinute] = s.autoAlarmMinute
            p[Keys.prepMinutes] = s.prepMinutes
            p[Keys.wallpaperColors] = s.wallpaperColors
            p[Keys.nagMinutes] = s.nagMinutes
            p[Keys.routines] = s.routines.joinToString("\n") { it.serialize() }
            p[Keys.speakSteps] = s.speakSteps
            s.intakeCalendarId?.let { p[Keys.intakeCalendar] = it } ?: p.remove(Keys.intakeCalendar)
            p[Keys.hermesUrl] = s.hermesUrl
            p[Keys.hermesConversation] = s.hermesConversation
            p[Keys.quickSchedules] = s.quickSchedules.joinToString("\n") { it.serialize() }
        }
    }
}

class SecretStore(context: Context) {
    private val prefs = context.getSharedPreferences("secrets", Context.MODE_PRIVATE)

    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getEntry(ALIAS, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .build(),
        )
        return gen.generateKey()
    }

    fun put(name: String, value: String?) {
        if (value.isNullOrBlank()) {
            prefs.edit().remove(name).apply()
            return
        }
        val cipher = Cipher.getInstance(TRANSFORM).apply { init(Cipher.ENCRYPT_MODE, key()) }
        val blob = cipher.iv + cipher.doFinal(value.toByteArray())
        prefs.edit().putString(name, Base64.encodeToString(blob, Base64.NO_WRAP)).apply()
    }

    fun get(name: String): String? {
        val raw = prefs.getString(name, null) ?: return null
        return runCatching {
            val blob = Base64.decode(raw, Base64.NO_WRAP)
            val cipher = Cipher.getInstance(TRANSFORM).apply {
                init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, blob, 0, 12))
            }
            String(cipher.doFinal(blob, 12, blob.size - 12))
        }.getOrNull()
    }

    fun has(name: String) = prefs.contains(name)

    fun fingerprint(name: String): String? = get(name)?.let { v ->
        java.security.MessageDigest.getInstance("SHA-256").digest(v.toByteArray())
            .joinToString("") { "%02x".format(it) }.take(8)
    }

    companion object {
        private const val ALIAS = "remindr-secrets"
        private const val TRANSFORM = "AES/GCM/NoPadding"
        const val CUSTOM_KEY = "custom_api_key"
        const val HERMES_KEY = "hermes_api_key"
    }
}
