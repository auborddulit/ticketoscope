/*
 * Hannibal Lecteur — lecteur de cartes de transport Calypso (Navigo Easy)
 * Copyright (C) 2026 Les contributeurs d'Hannibal Lecteur
 * Licence : GNU GPL v3 ou ultérieure. Voir le fichier LICENSE.
 */
package fr.ticketoscope

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.TextPaint
import android.text.TextUtils
import android.text.style.ForegroundColorSpan
import android.text.style.MetricAffectingSpan
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.roundToInt
import io.github.auborddulit.kit.base.R as KitR

/**
 * Petits outils pour construire l'interface en Kotlin, avec les couleurs de la [Palette].
 * Toute l'interface est construite ici plutôt qu'en XML : c'est ce qui permet de changer
 * de thème et de couleur d'accent instantanément.
 */
class Ui(val context: Context, val p: Palette) {
    private companion object {
        const val BANNER = "ticketoscope_bandeau"
    }

    fun dp(value: Number): Int = (value.toFloat() * context.resources.displayMetrics.density).roundToInt()

    fun rounded(color: Int, radiusDp: Number, strokeColor: Int? = null, strokeDp: Number = 1): GradientDrawable =
        GradientDrawable().apply {
            setColor(color)
            cornerRadius = dp(radiusDp).toFloat()
            if (strokeColor != null) setStroke(dp(strokeDp), strokeColor)
        }

    fun oval(color: Int, strokeColor: Int? = null, strokeDp: Number = 1): GradientDrawable =
        GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(color)
            if (strokeColor != null) setStroke(dp(strokeDp), strokeColor)
        }

    /** Effet d'appui (ondulation) aux couleurs du thème. */
    fun ripple(content: Drawable?, radiusDp: Number): RippleDrawable {
        val rippleColor = (if (p.dark) 0x33FFFFFF else 0x22000000)
        return RippleDrawable(ColorStateList.valueOf(rippleColor), content, rounded(0xFF000000.toInt(), radiusDp))
    }

    fun text(
        value: CharSequence,
        sizeSp: Float,
        color: Int = p.text,
        bold: Boolean = false,
        mono: Boolean = false,
        center: Boolean = false,
    ): TextView = TextView(context).apply {
        text = value
        setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp)
        setTextColor(color)
        typeface = when {
            mono -> Typeface.MONOSPACE
            bold -> Typeface.create("sans-serif-medium", Typeface.NORMAL)
            else -> Typeface.DEFAULT
        }
        if (center) gravity = Gravity.CENTER_HORIZONTAL
        setLineSpacing(0f, 1.2f)
    }

    fun title(value: CharSequence): TextView = text(value, 26f, bold = true, center = true).apply {
        typeface = Typeface.create("sans-serif", Typeface.BOLD)
        setLineSpacing(0f, 1.1f)
    }

    fun icon(res: Int, color: Int, sizeDp: Int = 24): ImageView = ImageView(context).apply {
        setImageResource(res)
        imageTintList = ColorStateList.valueOf(color)
        layoutParams = LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp))
    }

    /** Icône dans une pastille ronde colorée. */
    fun iconBadge(res: Int, background: Int, color: Int, sizeDp: Int = 40, iconDp: Int = 22): FrameLayout =
        FrameLayout(context).apply {
            this.background = oval(background)
            layoutParams = LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp))
            addView(icon(res, color, iconDp).apply {
                layoutParams = FrameLayout.LayoutParams(dp(iconDp), dp(iconDp), Gravity.CENTER)
            })
        }

    fun iconButton(res: Int, description: String, color: Int = p.textSecondary, onClick: () -> Unit): ImageView =
        ImageView(context).apply {
            setImageResource(res)
            imageTintList = ColorStateList.valueOf(color)
            contentDescription = description
            scaleType = ImageView.ScaleType.CENTER
            background = ripple(null, 24)
            layoutParams = LinearLayout.LayoutParams(dp(48), dp(48))
            isClickable = true
            setOnClickListener { onClick() }
        }

    fun vertical(gapDp: Int = 0): LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        if (gapDp > 0) gap(gapDp)
    }

    fun horizontal(gapDp: Int = 0): LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        if (gapDp > 0) gap(gapDp)
    }

    /** Espace régulier entre les éléments d'une ligne ou d'une colonne. */
    fun LinearLayout.gap(gapDp: Int) {
        dividerDrawable = GradientDrawable().apply { setSize(dp(gapDp), dp(gapDp)); setColor(0) }
        showDividers = LinearLayout.SHOW_DIVIDER_MIDDLE
    }

    /** Une carte grise du kit graphisme, aux coins arrondis (16 dp). */
    fun card(gapDp: Int = 12): LinearLayout = vertical(gapDp).apply {
        background = rounded(p.surface, 16)
        setPadding(dp(16), dp(16), dp(16), dp(16))
    }

    fun primaryButton(label: String, iconRes: Int?, onClick: () -> Unit): LinearLayout = horizontal(10).apply {
        gravity = Gravity.CENTER
        background = ripple(rounded(p.primary, 26), 26)
        minimumHeight = dp(52)
        setPadding(dp(20), 0, dp(20), 0)
        if (iconRes != null) addView(icon(iconRes, p.onPrimary, 20))
        addView(text(label, 16f, p.onPrimary, bold = true))
        isClickable = true
        contentDescription = label
        setOnClickListener { onClick() }
    }

    fun outlinedButton(label: String, iconRes: Int?, onClick: () -> Unit): LinearLayout = horizontal(8).apply {
        gravity = Gravity.CENTER
        background = ripple(rounded(0, 22, p.outline), 22)
        minimumHeight = dp(44)
        setPadding(dp(16), 0, dp(16), 0)
        if (iconRes != null) addView(icon(iconRes, p.primary, 18))
        addView(text(label, 15f, p.primary, bold = true))
        isClickable = true
        contentDescription = label
        setOnClickListener { onClick() }
    }

    fun tonalPill(label: String, onClick: () -> Unit): TextView = text(label, 14f, p.onContainer, bold = true).apply {
        background = ripple(rounded(p.container, 20), 20)
        setPadding(dp(16), dp(10), dp(16), dp(10))
        isClickable = true
        setOnClickListener { onClick() }
    }

    fun chip(label: String): TextView = text(label, 14f, p.textSecondary).apply {
        background = rounded(0, 8, p.outline)
        setPadding(dp(12), dp(6), dp(12), dp(6))
    }

    /** En-tête d'un écran secondaire (kit graphisme) : retour éventuel, titre sur une ligne, actions. */
    fun topBar(title: String, onBack: (() -> Unit)?, vararg actions: View): LinearLayout = horizontal(4).apply {
        minimumHeight = dp(64)
        setPadding(dp(if (onBack != null) 4 else 20), 0, dp(8), 0)
        if (onBack != null) addView(iconButton(R.drawable.ic_back, context.getString(KitR.string.kit_retour), p.text, onBack))
        addView(text(title, 22f).apply {
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            isAccessibilityHeading = true
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        actions.forEach { addView(it) }
    }

    /** En-tête de l'accueil (kit graphisme) : icône au trait et nom de l'app à gauche, ⚙ à droite. */
    fun homeBar(onSettings: () -> Unit): LinearLayout = horizontal(10).apply {
        minimumHeight = dp(72)
        setPadding(dp(20), dp(8), dp(16), dp(8))
        addView(icon(R.drawable.ic_trait, p.text, 40))
        addView(weight(TextView(context).apply {
            text = wordmark()
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 25f)
            maxLines = 1
            isAccessibilityHeading = true
            contentDescription = context.getString(R.string.app_name)
        }))
        addView(FrameLayout(context).apply {
            background = ripple(oval(p.surface), 22)
            layoutParams = LinearLayout.LayoutParams(dp(48), dp(48))
            contentDescription = context.getString(KitR.string.kit_reglages)
            isClickable = true
            setOnClickListener { onSettings() }
            addView(icon(R.drawable.ic_settings, p.text, 24).apply {
                layoutParams = FrameLayout.LayoutParams(dp(24), dp(24), Gravity.CENTER)
            })
        })
    }

    /** Police appliquée à une partie d'un texte (le nom de l'app en Outfit). */
    private class FontSpan(private val font: Typeface) : MetricAffectingSpan() {
        override fun updateDrawState(tp: TextPaint) { tp.typeface = font }
        override fun updateMeasureState(tp: TextPaint) { tp.typeface = font }
    }

    /** « Hannibal » fin et gris, « Lecteur » gras et couleur d'accent, en Outfit. */
    fun wordmark(): CharSequence {
        val res = context.resources
        val light = res.getFont(KitR.font.kit_outfit_light)
        val bold = res.getFont(KitR.font.kit_outfit_bold)
        val start = context.getString(R.string.nom_debut)
        return SpannableStringBuilder(start).apply {
            setSpan(FontSpan(light), 0, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            setSpan(ForegroundColorSpan(p.textSecondary), 0, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            val from = length
            append(context.getString(R.string.nom_fin))
            setSpan(FontSpan(bold), from, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            setSpan(ForegroundColorSpan(p.primary), from, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
    }

    /** Petit titre gris au-dessus d'une carte (kit graphisme). */
    fun sectionTitle(value: String): TextView = text(value, 13f, p.textSecondary, bold = true).apply {
        isAccessibilityHeading = true
        setPadding(dp(10), dp(20), 0, dp(8))
    }

    /** Sélecteur à cases (2 ou 3 choix) ; la case choisie est pleine, couleur d'accent. */
    fun segmented(labels: List<String>, selected: Int, onSelect: (Int) -> Unit): LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        background = rounded(p.background, 12, p.outline)
        setPadding(dp(4), dp(4), dp(4), dp(4))
        labels.forEachIndexed { index, label ->
            val on = index == selected
            addView(text(label, 14f, if (on) p.onPrimary else p.text, bold = on, center = true).apply {
                gravity = Gravity.CENTER
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                minHeight = dp(44)
                background = ripple(if (on) rounded(p.primary, 9) else null, 9)
                isClickable = true
                isSelected = on
                setOnClickListener { if (!on) onSelect(index) }
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            })
        }
    }

    /** Pastilles des couleurs d'accent : Système (icône palette) puis les accents du kit ; l'anneau marque le choix. */
    fun swatches(accents: List<Pair<Accent, Int?>>, selected: Accent, onSelect: (Accent) -> Unit): LinearLayout =
        LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            for ((accent, color) in accents) {
                val on = accent == selected
                addView(FrameLayout(context).apply {
                    contentDescription = context.getString(accent.label)
                    if (android.os.Build.VERSION.SDK_INT >= 30) stateDescription = if (on) "✓" else null
                    isSelected = on
                    isClickable = true
                    setOnClickListener { if (!on) onSelect(accent) }
                    layoutParams = LinearLayout.LayoutParams(0, dp(48), 1f)
                    addView(View(context).apply {
                        if (on) background = oval(0, p.text, 2)
                        layoutParams = FrameLayout.LayoutParams(dp(42), dp(42), Gravity.CENTER)
                    })
                    val dot: View = if (color == null) {
                        ImageView(context).apply {
                            setImageResource(R.drawable.ic_palette)
                            imageTintList = ColorStateList.valueOf(p.textSecondary)
                            scaleType = ImageView.ScaleType.CENTER
                            background = oval(0, p.textMuted, 1.5f)
                        }
                    } else {
                        View(context).apply { background = oval(color) }
                    }
                    addView(dot.apply { layoutParams = FrameLayout.LayoutParams(dp(32), dp(32), Gravity.CENTER) })
                })
            }
        }

    /** Ligne de réglage : titre, valeur à droite, chevron si elle ouvre quelque chose. */
    fun row(title: String, value: String? = null, onClick: (() -> Unit)? = null): LinearLayout = horizontal(12).apply {
        minimumHeight = dp(56)
        addView(weight(text(title, 16f)))
        if (value != null) addView(text(value, 14f, p.textSecondary))
        if (onClick != null) {
            addView(icon(R.drawable.ic_chevron, p.textMuted, 20))
            background = ripple(null, 12)
            isClickable = true
            setOnClickListener { onClick() }
        }
    }

    /** Trait fin entre deux lignes d'une carte. */
    fun separator(): View = View(context).apply {
        setBackgroundColor(p.outline)
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1).coerceAtLeast(1))
    }

    /** Bandeau en bas de l'écran, à la place des petits messages d'Android : couleurs inversées du kit. */
    fun banner(root: FrameLayout, message: String) {
        root.findViewWithTag<View>(BANNER)?.let { root.removeView(it) }
        val bar = text(message, 14f, p.background).apply {
            tag = BANNER
            background = rounded(p.text, 12)
            minHeight = dp(48)
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(12))
            elevation = dp(6).toFloat()
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        }
        val bottom = if (android.os.Build.VERSION.SDK_INT >= 30) {
            root.rootWindowInsets?.getInsets(android.view.WindowInsets.Type.systemBars())?.bottom ?: 0
        } else {
            0
        }
        root.addView(bar, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM).apply {
            setMargins(dp(16), 0, dp(16), dp(16) + bottom)
        })
        bar.postDelayed({ root.removeView(bar) }, 4000)
    }

    fun matchWidth(view: View, topMarginDp: Int = 0, sideMarginDp: Int = 0): View = view.apply {
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(topMarginDp)
            leftMargin = dp(sideMarginDp)
            rightMargin = dp(sideMarginDp)
        }
    }

    fun weight(view: View, weight: Float = 1f): View = view.apply {
        layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, weight)
    }
}
