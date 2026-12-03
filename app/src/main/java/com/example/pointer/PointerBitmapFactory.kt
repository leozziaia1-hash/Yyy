package com.example.pointer

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader
import android.view.PointerIcon
import com.example.data.model.PointerPresetEntity
import com.example.data.model.PointerShape
import kotlin.math.roundToInt

object PointerBitmapFactory {

    fun createPointerIcon(preset: PointerPresetEntity): PointerIcon {
        val baseSize = 72
        val sizePx = (baseSize * preset.scale.coerceIn(0.65f, 2.2f)).roundToInt().coerceIn(48, 168)
        val bitmap = renderPointerBitmap(preset, sizePx)
        val hotspotX = (sizePx * preset.hotspotXRatio.coerceIn(0.05f, 0.95f))
            .coerceIn(0f, (sizePx - 1).toFloat())
        val hotspotY = (sizePx * preset.hotspotYRatio.coerceIn(0.05f, 0.95f))
            .coerceIn(0f, (sizePx - 1).toFloat())
        return PointerIcon.create(bitmap, hotspotX, hotspotY)
    }

    fun renderPointerBitmap(preset: PointerPresetEntity, sizePx: Int): Bitmap {
        val bitmap = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val accentColor = preset.colorArgb.toInt()
        val center = sizePx / 2f

        if (preset.haloIntensity > 0.05f) {
            val haloAlpha = (preset.haloIntensity.coerceIn(0f, 1f) * 110).roundToInt()
            val haloColor = Color.argb(
                haloAlpha,
                Color.red(accentColor),
                Color.green(accentColor),
                Color.blue(accentColor),
            )
            val haloPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = RadialGradient(
                    center,
                    center,
                    sizePx * 0.48f,
                    intArrayOf(haloColor, Color.TRANSPARENT),
                    floatArrayOf(0.2f, 1f),
                    Shader.TileMode.CLAMP,
                )
            }
            canvas.drawCircle(center, center, sizePx * 0.48f, haloPaint)
        }

        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = accentColor
            style = Paint.Style.FILL
        }
        val strokeDarkPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(230, 10, 15, 20)
            style = Paint.Style.STROKE
            strokeWidth = (sizePx * 0.045f).coerceAtLeast(2f)
            strokeJoin = Paint.Join.ROUND
            strokeCap = Paint.Cap.ROUND
        }
        val strokeAccentPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = accentColor
            style = Paint.Style.STROKE
            strokeWidth = (sizePx * 0.055f).coerceAtLeast(2.5f)
            strokeCap = Paint.Cap.ROUND
        }

        when (preset.shape) {
            PointerShape.TACTICAL_ARROW -> {
                val path = Path().apply {
                    moveTo(sizePx * 0.14f, sizePx * 0.12f)
                    lineTo(sizePx * 0.78f, sizePx * 0.48f)
                    lineTo(sizePx * 0.47f, sizePx * 0.56f)
                    lineTo(sizePx * 0.36f, sizePx * 0.86f)
                    close()
                }
                canvas.drawPath(path, fillPaint)
                canvas.drawPath(path, strokeDarkPaint)
            }

            PointerShape.PRECISION_RETICLE -> {
                val r = sizePx * 0.30f
                canvas.drawCircle(center, center, r, strokeDarkPaint)
                canvas.drawCircle(center, center, r, strokeAccentPaint)
                val gap = sizePx * 0.13f
                val outer = sizePx * 0.44f
                canvas.drawLine(center - outer, center, center - gap, center, strokeAccentPaint)
                canvas.drawLine(center + gap, center, center + outer, center, strokeAccentPaint)
                canvas.drawLine(center, center - outer, center, center - gap, strokeAccentPaint)
                canvas.drawLine(center, center + gap, center, center + outer, strokeAccentPaint)
                canvas.drawCircle(center, center, sizePx * 0.05f, fillPaint)
            }

            PointerShape.MINIMAL_RING -> {
                val r = sizePx * 0.28f
                canvas.drawCircle(center, center, r + 1.5f, strokeDarkPaint)
                canvas.drawCircle(center, center, r, strokeAccentPaint)
                canvas.drawCircle(center, center, sizePx * 0.055f, fillPaint)
            }

            PointerShape.LASER_PRESENTER -> {
                val corePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.WHITE
                    style = Paint.Style.FILL
                }
                canvas.drawCircle(center, center, sizePx * 0.24f, fillPaint)
                canvas.drawCircle(center, center, sizePx * 0.11f, corePaint)
            }

            PointerShape.HIGH_CONTRAST_HAND -> {
                val path = Path().apply {
                    moveTo(sizePx * 0.25f, sizePx * 0.10f)
                    lineTo(sizePx * 0.25f, sizePx * 0.62f)
                    lineTo(sizePx * 0.14f, sizePx * 0.52f)
                    lineTo(sizePx * 0.10f, sizePx * 0.60f)
                    lineTo(sizePx * 0.32f, sizePx * 0.88f)
                    lineTo(sizePx * 0.68f, sizePx * 0.88f)
                    lineTo(sizePx * 0.74f, sizePx * 0.48f)
                    lineTo(sizePx * 0.42f, sizePx * 0.42f)
                    lineTo(sizePx * 0.42f, sizePx * 0.10f)
                    close()
                }
                canvas.drawPath(path, fillPaint)
                canvas.drawPath(path, strokeDarkPaint)
            }
        }
        return bitmap
    }
}
