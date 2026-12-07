/*
 * Ticketoscope — lecteur de cartes de transport Calypso (Navigo Easy)
 * Copyright (C) 2026 Les contributeurs de Ticketoscope
 * Licence : GNU GPL v3 ou ultérieure. Voir le fichier LICENSE.
 */
package fr.ticketoscope

import android.content.Context
import android.content.res.Configuration
import android.os.Build

enum class ThemeMode(val label: String) {
    LIGHT("Clair"), DARK("Sombre"), SYSTEM("Comme le téléphone"),
}

/**
 * Les couleurs d'accent proposées. Pour chacune : [principale, texte sur principale, fond teinté, texte sur fond teinté],
 * en thème clair puis en thème sombre. PHONE reprend la couleur Material You du téléphone (Android 12 et plus).
 */
enum class Accent(val label: String, val light: IntArray, val dark: IntArray) {
    PHONE("Téléphone", colors(0xFF006A6A, 0xFFFFFFFF, 0xFF9CF1F0, 0xFF002020), colors(0xFF80D5D4, 0xFF003737, 0xFF004F4F, 0xFF9CF1F0)),
    NAVY("Bleu marine", colors(0xFF1E3A8A, 0xFFFFFFFF, 0xFFDCE4F5, 0xFF142A66), colors(0xFFB3C5FF, 0xFF102A63, 0xFF2A3D73, 0xFFDCE4FF)),
    FIR("Vert sapin", colors(0xFF1F6B4A, 0xFFFFFFFF, 0xFFCDEBDA, 0xFF0A3A25), colors(0xFF8FD5B0, 0xFF00391F, 0xFF1E4D37, 0xFFCDEBDA)),
    VIOLET("Violet", colors(0xFF6D3FC0, 0xFFFFFFFF, 0xFFEADDFF, 0xFF2A0F66), colors(0xFFD0BCFF, 0xFF381E72, 0xFF4F378B, 0xFFEADDFF)),
    BRICK("Orange brique", colors(0xFFA8431B, 0xFFFFFFFF, 0xFFFFDBCF, 0xFF3A0B00), colors(0xFFFFB59B, 0xFF5A1A00, 0xFF7A2E0F, 0xFFFFDBCF)),
    AMBER("Ambre", colors(0xFF7A5000, 0xFFFFFFFF, 0xFFFFDDA8, 0xFF2B1700), colors(0xFFF8BC4C, 0xFF452B00, 0xFF634100, 0xFFFFDDA8)),
}

private fun colors(vararg values: Long) = IntArray(values.size) { values[it].toInt() }

/** Les réglages de l'app et la dernière lecture, gardés dans le stockage privé du téléphone. */
class Prefs(context: Context) {
    private val sp = context.getSharedPreferences("ticketoscope", Context.MODE_PRIVATE)

    var theme: ThemeMode
        get() = ThemeMode.entries.firstOrNull { it.name == sp.getString("theme", null) } ?: ThemeMode.SYSTEM
        set(value) = sp.edit().putString("theme", value.name).apply()

    var accent: Accent
        get() {
            val stored = Accent.entries.firstOrNull { it.name == sp.getString("accent", null) }
            val default = if (dynamicColorAvailable) Accent.PHONE else Accent.NAVY
            return if (stored == Accent.PHONE && !dynamicColorAvailable) Accent.NAVY else stored ?: default
        }
        set(value) = sp.edit().putString("accent", value.name).apply()

    fun saveLastRead(dump: CardDump, timeMillis: Long) {
        sp.edit().putString("last_dump", dump.toStorage()).putLong("last_time", timeMillis).apply()
    }

    fun lastRead(): Pair<CardDump, Long>? {
        val text = sp.getString("last_dump", null) ?: return null
        val dump = CardDump.fromStorage(text) ?: return null
        return dump to sp.getLong("last_time", 0L)
    }

    companion object {
        val dynamicColorAvailable: Boolean get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    }
}

/** Toutes les couleurs d'un écran : une seule couleur d'accent, des gris, et le rouge des erreurs. */
class Palette(
    val dark: Boolean,
    val primary: Int,
    val onPrimary: Int,
    val container: Int,
    val onContainer: Int,
    val background: Int,
    val surface: Int,
    val surfaceVariant: Int,
    val text: Int,
    val textSecondary: Int,
    val outline: Int,
    val error: Int,
    val errorContainer: Int,
    val hexBackground: Int,
) {
    companion object {
        fun resolve(context: Context, prefs: Prefs): Palette {
            val systemDark = (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
                Configuration.UI_MODE_NIGHT_YES
            val dark = when (prefs.theme) {
                ThemeMode.LIGHT -> false
                ThemeMode.DARK -> true
                ThemeMode.SYSTEM -> systemDark
            }
            val a = accentColors(context, prefs.accent, dark)
            return if (dark) {
                Palette(
                    true, a[0], a[1], a[2], a[3],
                    background = 0xFF111318.toInt(), surface = 0xFF1D2026.toInt(), surfaceVariant = 0xFF2A2E36.toInt(),
                    text = 0xFFE3E4EA.toInt(), textSecondary = 0xFFB4B8C2.toInt(), outline = 0xFF444851.toInt(),
                    error = 0xFFFFB4AB.toInt(), errorContainer = 0xFF93000A.toInt(), hexBackground = 0xFF24272E.toInt(),
                )
            } else {
                Palette(
                    false, a[0], a[1], a[2], a[3],
                    background = 0xFFF7F7FA.toInt(), surface = 0xFFFFFFFF.toInt(), surfaceVariant = 0xFFECEEF3.toInt(),
                    text = 0xFF1A1C20.toInt(), textSecondary = 0xFF4A4F58.toInt(), outline = 0xFFC4C7CF.toInt(),
                    error = 0xFFBA1A1A.toInt(), errorContainer = 0xFFFFDAD6.toInt(), hexBackground = 0xFFF0F1F5.toInt(),
                )
            }
        }

        /** Les 4 couleurs d'un accent ; pour « Téléphone », les teintes Material You du système. */
        fun accentColors(context: Context, accent: Accent, dark: Boolean): IntArray {
            if (accent == Accent.PHONE && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val ids = if (dark) {
                    intArrayOf(
                        android.R.color.system_accent1_200, android.R.color.system_accent1_800,
                        android.R.color.system_accent1_700, android.R.color.system_accent1_100,
                    )
                } else {
                    intArrayOf(
                        android.R.color.system_accent1_600, android.R.color.system_accent1_0,
                        android.R.color.system_accent1_100, android.R.color.system_accent1_900,
                    )
                }
                return IntArray(4) { context.getColor(ids[it]) }
            }
            val chosen = if (accent == Accent.PHONE) Accent.NAVY else accent
            return if (dark) chosen.dark else chosen.light
        }
    }
}
