package com.tx24.spicyplayer.wear.settings

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf

/** How big the words are drawn. [scale] multiplies the size the screen would give them. */
internal enum class TextSize(val label: String, val scale: Float) {
    Small("Small", 0.82f),
    Medium("Medium", 1f),
    Large("Large", 1.16f),
    Huge("Huge", 1.32f),
    Giant("Giant", 1.5f),
}

internal enum class Alignment(val label: String) {
    Start("Left"),
    Center("Centred"),
    End("Right"),
}

internal enum class BackgroundStyle(val label: String) {
    /** The phone's Kawarp background, run on the watch from a still of the cover. */
    Kawarp("Kawarp"),
    Cover("Still cover"),
    Song("Song colours"),
    Black("Black"),
}

/** How much room a line leaves under it before the next one. */
internal enum class LineSpacing(val label: String, val scale: Float) {
    Compact("Compact", 0.62f),
    Normal("Normal", 0.88f),
    Airy("Airy", 1.15f),
}

/** How many lines show at once: the one being sung, and how many around it. */
internal enum class LinesShown(val label: String, val beside: Int) {
    One("Just the line", 0),
    Three("Three lines", 1),
    Five("Five lines", 2),
}

/** How much of the motion the watch draws: all of it, all but the halos, or none. */
internal enum class EffectLevel(val label: String) {
    Full("Full"),
    Lite("Lite"),
    None("None"),
}

/** Which of the phone's renderers the watch follows. */
/** Where the app's one bright colour comes from. */
internal enum class AccentStyle(val label: String) {
    Song("Song's colours"),
    Watch("Watch theme"),
    Mono("Monochrome"),
}

internal enum class MotionStyle(val label: String) {
    Bloom("Bloom"),
    Spring("Spring"),
}

/** Where the pronunciation goes, if it is shown at all. */
internal enum class RomanizationMode(val label: String) {
    Off("Off"),
    Under("Under each line"),
    Replace("Replace the line"),
}

internal enum class TranslationMode(val label: String) {
    Off("Off"),
    Under("Under each line"),
    Replace("Replace the line"),
}

/** How wide the lyric column is: a narrower column wraps sooner and reads larger. */
internal enum class LineWidth(val label: String, val scale: Float) {
    Narrow("Narrow", 0.88f),
    Normal("Normal", 1f),
    Wide("Wide", 1.1f),
}

/** Which typeface the lyrics are drawn in: the bundled one, or the watch's own. */
internal enum class FontChoice(val label: String) {
    Bundled("Spicy"),
    System("System"),
}

/** How far the background steps back from the words. */
internal enum class BackgroundDim(val label: String, val alpha: Float) {
    Subtle("Subtle", 0.30f),
    Normal("Normal", 0.42f),
    Strong("Strong", 0.56f),
}

/**
 * The watch's own display settings, in the watch's SharedPreferences so they survive the phone
 * being away. Every value is Compose state as well as a preference: a change made on the settings
 * screen redraws the lyrics screen behind it, without either activity being recreated.
 *
 * One instance per process ([of]), because the settings screen and the lyrics screen are separate
 * activities that must see the same values.
 */
internal class WearSettings private constructor(context: Context) {
    private val prefs: SharedPreferences = context.getSharedPreferences("wear_settings", 0)

    var textSize by enumPref("text_size", TextSize.Medium)
    var alignment by enumPref("alignment", Alignment.Center)
    var background by enumPref("background", BackgroundStyle.Kawarp)
    var effects by enumPref("effects", EffectLevel.Full)
    var motionStyle by enumPref("motion_style", MotionStyle.Bloom)
    var accent by enumPref("accent", AccentStyle.Song)
    var lineSpacing by enumPref("line_spacing", LineSpacing.Normal)
    var linesShown by enumPref("lines_shown", LinesShown.Three)
    var lineWidth by enumPref("line_width", LineWidth.Normal)
    var font by enumPref("font", FontChoice.Bundled)
    var backgroundDim by enumPref("background_dim", BackgroundDim.Normal)
    var romanizationMode by enumPref("romanization_mode", RomanizationMode.Under)
    var translationMode by enumPref("translation_mode", TranslationMode.Under)
    var backgroundVocals by boolPref("background_vocals", true)
    var interludeDots by boolPref("interlude_dots", true)
    var glow by boolPref("glow", true)
    var distanceBlur by boolPref("distance_blur", false)
    var fadePrevious by boolPref("fade_previous", true)
    var keepScreenOn by boolPref("keep_screen_on", true)
    var tapToSeek by boolPref("tap_to_seek", true)
    var haptics by boolPref("haptics", true)
    /** The watch's own lyric delay, on top of the phone's: positive shows the lyrics earlier. */
    var delayMs by intPref("delay_ms", 0)
    /** The background drifts slowly. Off is still, for battery. */
    var motion by boolPref("motion", true)

    init {
        // The first builds stored romanization and translation as plain switches; carry those
        // choices into the display modes the settings screen now offers.
        if (!prefs.contains("romanization_mode") && prefs.contains("romanization")) {
            romanizationMode = if (prefs.getBoolean("romanization", true)) RomanizationMode.Under else RomanizationMode.Off
        }
        if (!prefs.contains("translation_mode") && prefs.contains("translation")) {
            translationMode = if (prefs.getBoolean("translation", true)) TranslationMode.Under else TranslationMode.Off
        }
    }

    /** Puts every setting back the way it was on a new install. */
    fun reset() {
        textSize = TextSize.Medium
        alignment = Alignment.Center
        background = BackgroundStyle.Kawarp
        effects = EffectLevel.Full
        motionStyle = MotionStyle.Bloom
        accent = AccentStyle.Song
        lineSpacing = LineSpacing.Normal
        linesShown = LinesShown.Three
        lineWidth = LineWidth.Normal
        font = FontChoice.Bundled
        backgroundDim = BackgroundDim.Normal
        romanizationMode = RomanizationMode.Under
        translationMode = TranslationMode.Under
        backgroundVocals = true
        interludeDots = true
        glow = true
        distanceBlur = false
        fadePrevious = true
        keepScreenOn = true
        tapToSeek = true
        haptics = true
        delayMs = 0
        motion = true
    }

    private fun boolPref(key: String, fallback: Boolean) = object : StatePref<Boolean>() {
        override fun load() = prefs.getBoolean(key, fallback)
        override fun save(value: Boolean) { prefs.edit().putBoolean(key, value).apply() }
    }

    private fun intPref(key: String, fallback: Int) = object : StatePref<Int>() {
        override fun load() = prefs.getInt(key, fallback)
        override fun save(value: Int) { prefs.edit().putInt(key, value).apply() }
    }

    private inline fun <reified T : Enum<T>> enumPref(key: String, fallback: T) = object : StatePref<T>() {
        override fun load(): T {
            val name = prefs.getString(key, null) ?: return fallback
            return runCatching { enumValueOf<T>(name) }.getOrDefault(fallback)
        }

        override fun save(value: T) { prefs.edit().putString(key, value.name).apply() }
    }

    /** A preference that is also a Compose state, loaded once and written through on every change. */
    private abstract class StatePref<T> : kotlin.properties.ReadWriteProperty<Any?, T> {
        private val state: MutableState<T> by lazy { mutableStateOf(load()) }

        abstract fun load(): T
        abstract fun save(value: T)

        override fun getValue(thisRef: Any?, property: kotlin.reflect.KProperty<*>): T = state.value

        override fun setValue(thisRef: Any?, property: kotlin.reflect.KProperty<*>, value: T) {
            state.value = value
            save(value)
        }
    }

    companion object {
        @Volatile private var instance: WearSettings? = null

        fun of(context: Context): WearSettings = instance ?: synchronized(this) {
            instance ?: WearSettings(context.applicationContext).also { instance = it }
        }
    }
}
