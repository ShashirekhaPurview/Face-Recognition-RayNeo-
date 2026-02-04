package com.shashi.facerecognitionrayneo

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PointF
import android.util.AttributeSet
import android.view.View
import kotlin.random.Random

class NeuralSearchOverlay @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null
) : View(context, attrs) {

    private val paintDot = Paint().apply {
        color = Color.parseColor("#00FFCC") // Neon Cyan
        style = Paint.Style.FILL
        alpha = 200
    }

    private val paintLine = Paint().apply {
        color = Color.parseColor("#00FFCC")
        strokeWidth = 2f
        alpha = 100
    }

    private val paintReticle = Paint().apply {
        color = Color.WHITE
        style = Paint.Style.STROKE
        strokeWidth = 5f
        alpha = 180
    }

    private data class Dot(var x: Float, var y: Float, var vx: Float, var vy: Float)
    private val dots = ArrayList<Dot>()
    private val DOT_COUNT = 20
    private val CONNECTION_DIST = 300f

    init {
        // Initialize dots slightly off-screen or random
        for (i in 0 until DOT_COUNT) {
            dots.add(Dot(0f, 0f, 0f, 0f))
        }
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        // Reset dots to random positions within screen
        for (dot in dots) {
            dot.x = Random.nextFloat() * w
            dot.y = Random.nextFloat() * h
            dot.vx = (Random.nextFloat() - 0.5f) * 5 // Random speed
            dot.vy = (Random.nextFloat() - 0.5f) * 5
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)

        val w = width.toFloat()
        val h = height.toFloat()
        val centerX = w / 2
        val centerY = h / 2

        // 1. Draw Center "Target" Reticle (Breathing effect)
        val time = System.currentTimeMillis()
        val radius = 150f + (Math.sin(time / 200.0) * 20).toFloat()

        // Draw brackets [  ]
        val bracketSize = 60f
        // Top-Left
        canvas.drawLine(centerX - radius, centerY - radius, centerX - radius + bracketSize, centerY - radius, paintReticle)
        canvas.drawLine(centerX - radius, centerY - radius, centerX - radius, centerY - radius + bracketSize, paintReticle)
        // Top-Right
        canvas.drawLine(centerX + radius, centerY - radius, centerX + radius - bracketSize, centerY - radius, paintReticle)
        canvas.drawLine(centerX + radius, centerY - radius, centerX + radius, centerY - radius + bracketSize, paintReticle)
        // Bottom-Left
        canvas.drawLine(centerX - radius, centerY + radius, centerX - radius + bracketSize, centerY + radius, paintReticle)
        canvas.drawLine(centerX - radius, centerY + radius, centerX - radius, centerY + radius - bracketSize, paintReticle)
        // Bottom-Right
        canvas.drawLine(centerX + radius, centerY + radius, centerX + radius - bracketSize, centerY + radius, paintReticle)
        canvas.drawLine(centerX + radius, centerY + radius, centerX + radius, centerY + radius - bracketSize, paintReticle)


        // 2. Draw Moving Dots (The "Neural Net")
        for (i in 0 until dots.size) {
            val d1 = dots[i]

            // Move
            d1.x += d1.vx
            d1.y += d1.vy

            // Bounce off edges
            if (d1.x < 0 || d1.x > w) d1.vx = -d1.vx
            if (d1.y < 0 || d1.y > h) d1.vy = -d1.vy

            // Draw Dot
            canvas.drawCircle(d1.x, d1.y, 6f, paintDot)

            // Draw Connections
            for (j in i + 1 until dots.size) {
                val d2 = dots[j]
                val dist = Math.hypot((d1.x - d2.x).toDouble(), (d1.y - d2.y).toDouble()).toFloat()
                if (dist < CONNECTION_DIST) {
                    // Alpha fades as distance increases
                    paintLine.alpha = ((1 - dist / CONNECTION_DIST) * 255).toInt()
                    canvas.drawLine(d1.x, d1.y, d2.x, d2.y, paintLine)
                }
            }
        }

        // Trigger next frame
        invalidate()
    }
}