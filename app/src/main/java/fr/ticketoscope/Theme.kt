/*
 * Ticketoscope — lecteur de cartes de transport Calypso (Navigo Easy)
 * Copyright (C) 2026 Les contributeurs de Ticketoscope
 * Licence : GNU GPL v3 ou ultérieure. Voir le fichier LICENSE.
 */
package fr.ticketoscope

import android.app.LocaleManager
import android.content.Context
import android.content.res.Configuration
import android.os.Build
import android.os.LocaleList
import io.github.auborddulit.kit.base.R as KitR

/** Le thème, dans l'ordre du kit graphisme : Système · Clair · Sombre. */
enum class ThemeMode(val label: Int) {
    SYSTEM(KitR.string.kit_theme_systeme), LIGHT(KitR.string.kit_theme_clair), DARK(KitR.string.kit_theme_sombre),
}

/**
 * Les couleurs d'accent du kit graphisme : Système (la couleur du téléphone, Android 12 et plus) et les six
 * accents du kit. [old] : nom de l'ancienne couleur de Ticketoscope qui devient celle-ci.
 */
enum class Accent(
    val label: Int,
    val main: Int,
    val onMain: Int,
    val soft: Int,
    val onSoft: Int,
    val old: String?,
) {
    SYSTEM(KitR.string.kit_accent_systeme, 0, 0, 0, 0, "PHONE"),
    SARCELLE(KitR.string.kit_accent_sarcelle, KitR.color.kit_sarcelle, KitR.color.kit_sarcelle_sur_accent, KitR.color.kit_sarcelle_doux, KitR.color.kit_sarcelle_texte_doux, null),
    BLEU(KitR.string.kit_accent_bleu, KitR.color.kit_bleu, KitR.color.kit_bleu_sur_accent, KitR.color.kit_bleu_doux, KitR.color.kit_bleu_texte_doux, "NAVY"),
    PRUNE(KitR.string.kit_accent_prune, KitR.color.kit_prune, KitR.color.kit_prune_sur_accent, KitR.color.kit_prune_doux, KitR.color.kit_prune_texte_doux, "VIOLET"),
    CUIVRE(KitR.string.kit_accent_cuivre, KitR.color.kit_cuivre, KitR.color.kit_cuivre_sur_accent, KitR.color.kit_cuivre_doux, KitR.color.kit_cuivre_texte_doux, "BRICK"),
    OCRE(KitR.string.kit_accent_ocre, KitR.color.kit_ocre, KitR.color.kit_ocre_sur_accent, KitR.color.kit_ocre_doux, KitR.color.kit_ocre_texte_doux, "AMBER"),
    VERT(KitR.string.kit_accent_vert, KitR.color.kit_vert, KitR.color.kit_vert_sur_accent, KitR.color.kit_vert_doux, KitR.color.kit_vert_texte_doux, "FIR"),
}

/** Les réglages de l'app et la dernière lecture, gardés dans le stockage privé du téléphone. */
class Prefs(context: Context) {
    private val sp = context.getSharedPreferences("ticketoscope", Context.MODE_PRIVATE)

    var theme: ThemeMode
        get() = ThemeMode.entries.firstOrNull { it.name == sp.getString("theme", null) } ?: ThemeMode.SYSTEM
        set(value) = sp.edit().putString("theme", value.name).apply()

    /** Les anciennes couleurs (Bleu marine, Vert sapin…) deviennent les accents du kit les plus proches. */
    var accent: Accent
        get() {
            val name = sp.getString("accent", null)
            val stored = Accent.entries.firstOrNull { it.name == name } ?: Accent.entries.firstOrNull { it.old == name }
            val chosen = stored ?: Accent.SYSTEM
            return if (chosen == Accent.SYSTEM && !dynamicColorAvailable) Accent.SARCELLE else chosen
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

/** La langue de l'app (Android 13 et plus) : "" = celle du téléphone, sinon "fr" ou "en". */
object Language {
    val available: Boolean get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU

    fun current(context: Context): String {
        if (!available) return ""
        val locales = context.getSystemService(LocaleManager::class.java)?.applicationLocales ?: return ""
        return if (locales.isEmpty) "" else locales[0].language
    }

    fun set(context: Context, language: String) {
        if (!available) return
        context.getSystemService(LocaleManager::class.java)?.applicationLocales =
            if (language.isEmpty()) LocaleList.getEmptyLocaleList() else LocaleList.forLanguageTags(language)
    }
}

/**
 * Toutes les couleurs d'un écran, tirées du kit graphisme : fonds blanc et noir purs, cartes grises,
 * une seule couleur d'accent (avec sa teinte douce), des gris et le rouge des erreurs.
 */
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
    val textMuted: Int,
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
            val kit = themed(context, dark)
            val a = accentColors(context, prefs.accent, dark)
            val error = kit.getColor(KitR.color.kit_erreur)
            return Palette(
                dark, a[0], a[1], a[2], a[3],
                background = kit.getColor(KitR.color.kit_fond),
                surface = kit.getColor(KitR.color.kit_carte),
                surfaceVariant = kit.getColor(KitR.color.kit_separateur),
                text = kit.getColor(KitR.color.kit_texte),
                textSecondary = kit.getColor(KitR.color.kit_texte_secondaire),
                textMuted = kit.getColor(KitR.color.kit_texte_attenue),
                outline = kit.getColor(KitR.color.kit_separateur),
                error = error,
                errorContainer = (error and 0x00FFFFFF) or 0x33000000,
                hexBackground = kit.getColor(KitR.color.kit_fond),
            )
        }

        /** Les couleurs du kit existent en clair et en sombre : on lit celles du thème choisi. */
        private fun themed(context: Context, dark: Boolean): Context {
            val conf = Configuration(context.resources.configuration)
            conf.uiMode = (conf.uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or
                (if (dark) Configuration.UI_MODE_NIGHT_YES else Configuration.UI_MODE_NIGHT_NO)
            return context.createConfigurationContext(conf)
        }

        /** Les 4 couleurs d'un accent (principale, texte dessus, teinte douce, texte sur la teinte douce). */
        fun accentColors(context: Context, accent: Accent, dark: Boolean): IntArray {
            if (accent == Accent.SYSTEM && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val ids = if (dark) {
                    intArrayOf(
                        android.R.color.system_accent1_200, android.R.color.system_accent1_800,
                        android.R.color.system_accent1_800, android.R.color.system_accent1_100,
                    )
                } else {
                    intArrayOf(
                        android.R.color.system_accent1_600, android.R.color.system_accent1_0,
                        android.R.color.system_accent1_50, android.R.color.system_accent1_800,
                    )
                }
                return IntArray(4) { context.getColor(ids[it]) }
            }
            val chosen = if (accent == Accent.SYSTEM) Accent.SARCELLE else accent
            val kit = themed(context, dark)
            return intArrayOf(kit.getColor(chosen.main), kit.getColor(chosen.onMain), kit.getColor(chosen.soft), kit.getColor(chosen.onSoft))
        }
    }
}
