package com.jumpjump.ai

import android.graphics.Bitmap
import android.graphics.Color
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

class ImageDetector {

    fun detectPlayer(bitmap: Bitmap): Point2D? {
        val w = bitmap.width
        val h = bitmap.height
        if (w < 200 || h < 200) return null

        val x0 = (w * 0.08f).toInt()
        val x1 = (w * 0.92f).toInt()
        val y0 = (h * 0.25f).toInt()
        val y1 = (h * 0.85f).toInt()
        val step = 4

        var bestScore = 0
        var bestX = -1
        var bestY = -1

        var y = y0
        while (y < y1) {
            var x = x0
            while (x < x1) {
                if (isBrown(bitmap.getPixel(x, y))) {
                    var brown = 0
                    var red = 0
                    var green = 0
                    var white = 0
                    var dy = -48
                    while (dy <= 28) {
                        var dx = -40
                        while (dx <= 40) {
                            val nx = x + dx
                            val ny = y + dy
                            if (nx in 0 until w && ny in 0 until h) {
                                val c = bitmap.getPixel(nx, ny)
                                if (isBrown(c)) brown++
                                if (dy < -2 && isRed(c)) red++
                                if (dy in -24..20 && isGreen(c)) green++
                                if (dy < -4 && abs(dx) < 18 && isWhite(c)) white++
                            }
                            dx += 6
                        }
                        dy += 6
                    }
                    if (brown >= 2 && red >= 2 && (green >= 1 || white >= 1)) {
                        val score = brown * 2 + red * 3 + green * 2 + white * 2
                        if (score > bestScore) {
                            bestScore = score
                            bestX = x
                            bestY = y
                        }
                    }
                }
                x += step
            }
            y += step
        }
        if (bestX < 0 || bestScore < 12) return null
        var minX = bestX
        var maxX = bestX
        var minY = bestY
        var maxY = bestY
        val rx0 = max(0, bestX - 90)
        val rx1 = min(w - 1, bestX + 90)
        val ry0 = max(0, bestY - 120)
        val ry1 = min(h - 1, bestY + 100)
        var py = ry0
        while (py <= ry1) {
            var px = rx0
            while (px <= rx1) {
                val c = bitmap.getPixel(px, py)
                if (isBrown(c) || isRed(c) || isGreen(c)) {
                    if (px < minX) minX = px
                    if (px > maxX) maxX = px
                    if (py < minY) minY = py
                    if (py > maxY) maxY = py
                }
                px += 2
            }
            py += 2
        }
        return Point2D((minX + maxX) / 2f, (maxY - 4).toFloat())
    }

    private fun isBrown(c: Int): Boolean {
        val r = Color.red(c); val g = Color.green(c); val b = Color.blue(c)
        return r in 110..215 && g in 55..150 && b in 20..100 &&
            r - g >= 18 && g - b >= 5 && r - b >= 40
    }

    private fun isRed(c: Int): Boolean {
        val r = Color.red(c); val g = Color.green(c); val b = Color.blue(c)
        return r >= 145 && g <= 95 && b <= 95 && r - g >= 50 && r - b >= 50
    }

    private fun isGreen(c: Int): Boolean {
        val r = Color.red(c); val g = Color.green(c); val b = Color.blue(c)
        return g >= 75 && g - r >= 8 && g - b >= 5
    }

    private fun isWhite(c: Int): Boolean {
        val r = Color.red(c); val g = Color.green(c); val b = Color.blue(c)
        return r >= 195 && g >= 195 && b >= 195
    }
}
