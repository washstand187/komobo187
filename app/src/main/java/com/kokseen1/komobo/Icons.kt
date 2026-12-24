package com.kokseen1.komobo

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.View

enum class IconShape {
    ARROW_RIGHT,
    ARROW_LEFT,
    RELOAD,
    GEAR,
    SUN,
    MOON,
    LOCK_CLOSED,
    LOCK_OPEN,
    BLUETOOTH,
    PHONE,
    POWER
}

class IconView(context: Context, private val shape: IconShape, tint: Int) : View(context) {

    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        strokeWidth = 1.75f
        this.color = tint
    }

    private val teethPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.BUTT
        strokeWidth = 3.5f
        this.color = tint
    }

    private val outline = Path().apply {
        when (shape) {
            IconShape.ARROW_RIGHT -> {
                moveTo(4f, 12f)
                lineTo(20f, 12f)
                moveTo(14f, 6f)
                lineTo(20f, 12f)
                lineTo(14f, 18f)
            }
            IconShape.ARROW_LEFT -> {
                moveTo(20f, 12f)
                lineTo(4f, 12f)
                moveTo(10f, 6f)
                lineTo(4f, 12f)
                lineTo(10f, 18f)
            }
            IconShape.RELOAD -> {
                moveTo(19f, 12f)
                arcTo(RectF(5f, 5f, 19f, 19f), 0f, 315f)
                lineTo(20f, 9f)
                moveTo(20f, 4f)
                lineTo(20f, 9f)
                lineTo(15f, 9f)
            }
            IconShape.MOON -> {
                moveTo(20.96f, 12.78f)
                arcTo(RectF(3f, 3f, 21f, 21f), 5f, 260f)
                arcTo(RectF(9.83f, 0.17f, 23.83f, 14.17f), 216.6f, -163.2f)
                close()
            }
            IconShape.LOCK_CLOSED -> {
                moveTo(8f, 11f)
                lineTo(8f, 8f)
                arcTo(RectF(8f, 4f, 16f, 12f), 180f, 180f)
                lineTo(16f, 11f)
            }
            IconShape.LOCK_OPEN -> {
                moveTo(8f, 11f)
                lineTo(8f, 8f)
                arcTo(RectF(8f, 4f, 16f, 12f), 180f, 150f)
            }
            IconShape.POWER -> {
                moveTo(16f, 5.07f)
                arcTo(RectF(4f, 4f, 20f, 20f), 300f, 300f)
                moveTo(12f, 3f)
                lineTo(12f, 12f)
            }
            IconShape.BLUETOOTH -> {
                moveTo(7f, 7.5f)
                lineTo(17f, 16.5f)
                lineTo(12f, 21f)
                lineTo(12f, 3f)
                lineTo(17f, 7.5f)
                lineTo(7f, 16.5f)
            }
            else -> Unit
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val size = minOf(width, height).toFloat()
        if (size <= 0f) return
        val scale = size / 24f
        canvas.save()
        canvas.translate((width - size) / 2f, (height - size) / 2f)
        canvas.scale(scale, scale)
        canvas.drawPath(outline, linePaint)
        when (shape) {
            IconShape.GEAR -> {
                canvas.drawCircle(12f, 12f, 3f, linePaint)
                canvas.drawCircle(12f, 12f, 6.5f, linePaint)
                for (step in 0 until 8) {
                    canvas.save()
                    canvas.rotate(step * 45f, 12f, 12f)
                    canvas.drawLine(18.5f, 12f, 21.5f, 12f, teethPaint)
                    canvas.restore()
                }
            }
            IconShape.SUN -> {
                canvas.drawCircle(12f, 12f, 4f, linePaint)
                for (step in 0 until 8) {
                    canvas.save()
                    canvas.rotate(step * 45f, 12f, 12f)
                    canvas.drawLine(19f, 12f, 21.5f, 12f, linePaint)
                    canvas.restore()
                }
            }
            IconShape.LOCK_CLOSED, IconShape.LOCK_OPEN -> {
                canvas.drawRoundRect(5f, 11f, 19f, 21f, 2.5f, 2.5f, linePaint)
                canvas.drawLine(12f, 15.5f, 12f, 17.5f, linePaint)
            }
            IconShape.PHONE -> {
                canvas.drawRoundRect(7f, 2.5f, 17f, 21.5f, 2.5f, 2.5f, linePaint)
                canvas.drawLine(11f, 18.5f, 13f, 18.5f, linePaint)
            }
            else -> Unit
        }
        canvas.restore()
    }
}
