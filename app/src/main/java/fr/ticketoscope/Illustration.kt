/*
 * Hannibal Lecteur — lecteur de cartes de transport Calypso (Navigo Easy)
 * Copyright (C) 2026 Les contributeurs d'Hannibal Lecteur
 * Licence : GNU GPL v3 ou ultérieure. Voir le fichier LICENSE.
 */
package fr.ticketoscope

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.os.SystemClock
import android.view.View

/**
 * Les grandes illustrations des écrans, dessinées en code pour suivre le thème et la couleur d'accent.
 * Le dessin se fait dans un carré de 248 × 248 unités, mis à l'échelle de la vue.
 */
class Illustration(context: Context, private val kind: Kind, private val p: Palette) : View(context) {

    enum class Kind { WAITING, READING, NFC_OFF, TAG_LOST, UNKNOWN }

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val rect = RectF()

    init {
        contentDescription = when (kind) {
            Kind.WAITING -> "Une carte posée au dos d'un téléphone"
            Kind.READING -> "Lecture de la carte en cours"
            Kind.NFC_OFF -> "NFC coupé"
            Kind.TAG_LOST -> "Carte éloignée trop tôt du téléphone"
            Kind.UNKNOWN -> "Carte inconnue"
        }
    }

    override fun onDraw(canvas: Canvas) {
        val scale = minOf(width, height) / 248f
        canvas.save()
        canvas.translate((width - 248f * scale) / 2f, (height - 248f * scale) / 2f)
        canvas.scale(scale, scale)
        when (kind) {
            Kind.WAITING -> drawWaiting(canvas)
            Kind.READING -> drawReading(canvas)
            Kind.NFC_OFF -> drawNfcOff(canvas)
            Kind.TAG_LOST -> drawTagLost(canvas)
            Kind.UNKNOWN -> drawUnknown(canvas)
        }
        canvas.restore()
        if (kind == Kind.READING) postInvalidateOnAnimation()
    }

    private fun circle(c: Canvas, cx: Float, cy: Float, r: Float, color: Int) {
        fill.color = color
        c.drawCircle(cx, cy, r, fill)
    }

    private fun roundRect(c: Canvas, l: Float, t: Float, r: Float, b: Float, radius: Float, color: Int, strokeColor: Int? = null, strokeWidth: Float = 4f) {
        rect.set(l, t, r, b)
        fill.color = color
        c.drawRoundRect(rect, radius, radius, fill)
        if (strokeColor != null) {
            stroke.color = strokeColor
            stroke.strokeWidth = strokeWidth
            c.drawRoundRect(rect, radius, radius, stroke)
        }
    }

    private fun line(c: Canvas, x1: Float, y1: Float, x2: Float, y2: Float, color: Int, width: Float) {
        stroke.color = color
        stroke.strokeWidth = width
        c.drawLine(x1, y1, x2, y2, stroke)
    }

    private fun arc(c: Canvas, cx: Float, cy: Float, r: Float, start: Float, sweep: Float, color: Int, width: Float) {
        stroke.color = color
        stroke.strokeWidth = width
        rect.set(cx - r, cy - r, cx + r, cy + r)
        c.drawArc(rect, start, sweep, false, stroke)
    }

    /** Une petite carte de transport avec sa puce, tournée de [angle] degrés autour de (px, py). */
    private fun card(c: Canvas, l: Float, t: Float, w: Float, h: Float, angle: Float, px: Float, py: Float, body: Int, chip: Int) {
        c.save()
        c.rotate(angle, px, py)
        roundRect(c, l, t, l + w, t + h, 8f, body)
        roundRect(c, l + w * 0.135f, t + h * 0.27f, l + w * 0.345f, t + h * 0.54f, 3f, chip)
        c.restore()
    }

    private fun drawWaiting(c: Canvas) {
        circle(c, 124f, 124f, 120f, p.container)
        stroke.alpha = 255
        arc(c, 124f, 124f, 92f, 0f, 360f, (p.primary and 0x00FFFFFF) or 0x40000000, 2f)
        roundRect(c, 86f, 44f, 162f, 184f, 14f, p.surface, p.primary, 4f)
        card(c, 106f, 128f, 104f, 66f, -12f, 150f, 160f, p.primary, p.container)
        arc(c, 158.3f, 103f, 26f, -40.8f, 81.6f, p.primary, 5f)
        arc(c, 160.5f, 103f, 40f, -42.5f, 85f, p.primary, 5f)
    }

    private fun drawReading(c: Canvas) {
        circle(c, 124f, 124f, 120f, p.container)
        arc(c, 124f, 124f, 100f, 0f, 360f, p.surface, 8f)
        val turn = (SystemClock.uptimeMillis() % 1400L) / 1400f * 360f
        arc(c, 124f, 124f, 100f, turn - 90f, 240f, p.primary, 8f)
        card(c, 72f, 91f, 104f, 66f, -12f, 124f, 124f, p.primary, p.container)
    }

    private fun drawNfcOff(c: Canvas) {
        circle(c, 124f, 124f, 120f, p.errorContainer)
        stroke.color = p.error
        stroke.strokeWidth = 6f
        rect.set(80f, 80f, 168f, 168f)
        c.drawRoundRect(rect, 18f, 18f, stroke)
        val n = Path().apply { moveTo(104f, 146f); lineTo(104f, 102f); lineTo(144f, 146f); lineTo(144f, 102f) }
        c.drawPath(n, stroke)
        line(c, 66f, 66f, 182f, 182f, p.errorContainer, 16f)
        line(c, 66f, 66f, 182f, 182f, p.error, 6f)
    }

    private fun drawTagLost(c: Canvas) {
        circle(c, 124f, 124f, 120f, p.errorContainer)
        roundRect(c, 64f, 58f, 134f, 186f, 13f, p.surface, p.text, 4f)
        card(c, 128f, 92f, 88f, 56f, 10f, 160f, 120f, p.text, p.errorContainer)
        line(c, 140f, 172f, 174f, 172f, p.error, 5f)
        line(c, 150f, 186f, 172f, 186f, p.error, 5f)
        circle(c, 196f, 64f, 22f, p.error)
        line(c, 196f, 52f, 196f, 66f, p.errorContainer, 5f)
        line(c, 196f, 74f, 196f, 74.5f, p.errorContainer, 5f)
    }

    private fun drawUnknown(c: Canvas) {
        circle(c, 124f, 124f, 120f, p.errorContainer)
        roundRect(c, 62f, 84f, 186f, 164f, 10f, p.surface, p.text, 4f)
        roundRect(c, 78f, 102f, 104f, 123f, 4f, p.surfaceVariant)
        line(c, 78f, 144f, 134f, 144f, p.surfaceVariant, 6f)
        circle(c, 180f, 82f, 26f, p.error)
        stroke.color = p.errorContainer
        stroke.strokeWidth = 4.5f
        rect.set(171f, 66f, 189f, 84f)
        val q = Path().apply {
            arcTo(rect, 180f, 250f)
            lineTo(180f, 89f)
        }
        c.drawPath(q, stroke)
        line(c, 180f, 96f, 180f, 96.5f, p.errorContainer, 4.5f)
    }
}
