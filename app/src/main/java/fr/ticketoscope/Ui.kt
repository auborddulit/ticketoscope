/*
 * Ticketoscope — lecteur de cartes de transport Calypso (Navigo Easy)
 * Copyright (C) 2026 Les contributeurs de Ticketoscope
 * Licence : GNU GPL v3 ou ultérieure. Voir le fichier LICENSE.
 */
package fr.ticketoscope

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.roundToInt

/**
 * Petits outils pour construire l'interface en Kotlin, avec les couleurs de la [Palette].
 * Toute l'interface est construite ici plutôt qu'en XML : c'est ce qui permet de changer
 * de thème et de couleur d'accent instantanément.
 */
class Ui(val context: Context, val p: Palette) {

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

    /** Une carte blanche (ou gris foncé en thème sombre) aux coins arrondis. */
    fun card(gapDp: Int = 12): LinearLayout = vertical(gapDp).apply {
        background = rounded(p.surface, 20)
        setPadding(dp(18), dp(16), dp(18), dp(16))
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

    /** Barre du haut : retour éventuel, titre, actions. */
    fun topBar(title: String, onBack: (() -> Unit)?, vararg actions: View): LinearLayout = horizontal(4).apply {
        minimumHeight = dp(64)
        setPadding(dp(if (onBack != null) 8 else 20), 0, dp(8), 0)
        if (onBack != null) addView(iconButton(R.drawable.ic_back, "Retour", p.text, onBack))
        addView(text(title, 22f, bold = true).apply {
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        actions.forEach { addView(it) }
    }

    fun sectionTitle(value: String): TextView = text(value, 18f, bold = true).apply {
        setPadding(dp(4), dp(28), 0, dp(12))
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
