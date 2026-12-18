package com.jumpjump.ai

import android.graphics.Bitmap
import android.graphics.Color
import kotlin.math.abs
import kotlin.math.sqrt

class ImageDetector {

    fun detect(bitmap: Bitmap): JumpTarget? {
        val player = detectPlayer(bitmap) ?: return null
        val platform = detectPlatform(bitmap, player) ?: return null
        val distance = hypot(platform.x - player.x, platform.y - player.y)
        if (distance < 30f) return null
        return JumpTarget(player, platform, distance)
    }

    fun detectPlayer(bitmap: Bitmap): Point2D? = findPlayer(bitmap)

    fun detectPlatform(bitmap: Bitmap, player: Point2D): Point2D? =
        findPlatform(bitmap, player)

    private fun findPlayer(bitmap: Bitmap): Point2D? {
        if (bitmap.width < 200 || bitmap.height < 200) return null
        val w = bitmap.width
        val h = bitmap.height
        val x0 = (w * 0.10f).toInt()
        val x1 = (w * 0.90f).toInt()
        val y0 = (h * 0.20f).toInt()
        val y1 = (h * 0.85f).toInt()
        val bg = sampleBackground(bitmap)

        var bestX = -1
        var bestY = -1
        var bestScore = 0

        var y = y1
        while (y >= y0) {
            var x = x0
            while (x < x1) {
                val score = playerPixelScore(bitmap, x, y, bg)
                if (score > bestScore && hasPlayerBodyAbove(bitmap, x, y)) {
                    bestScore = score
                    bestX = x
                    bestY = y
                }
                x += 2
            }
            if (bestScore >= 5) break
            y -= 2
        }
        if (bestScore < 2 || bestX < 0) return null
        val cx = refinePlayerX(bitmap, bestX, bestY, bg)
        return Point2D(cx.toFloat(), bestY.toFloat())
    }
    private fun playerPixelScore(bitmap: Bitmap, x: Int, y: Int, bg: IntArray): Int {
    if (x < 1 || y < 1 || x >= bitmap.width - 1 || y >= bitmap.height - 1) return 0
    val c = bitmap.getPixel(x, y)
    val r = Color.red(c)
    val g = Color.green(c)
    val b = Color.blue(c)
    val lum = (r + g + b) / 3
    val bgLum = (bg[0] + bg[1] + bg[2]) / 3

    var score = 0
    if (lum < bgLum - 30) score += 2
    if (r > g && r > b && r - b > 10) score += 2
    if (lum > 200) score = 0
    val below = if (y + 3 < bitmap.height)
        brightness(bitmap.getPixel(x, y + 3)) else 255
    if (below > lum + 10) score += 1
    return score
}

private fun hasPlayerBodyAbove(bitmap: Bitmap, x: Int, y: Int): Boolean {
    var hits = 0
    for (dy in 4..36 step 4) {
        val yy = y - dy
        if (yy < 0) break
        val c = bitmap.getPixel(x.coerceIn(0, bitmap.width - 1), yy)
        val lum = (Color.red(c) + Color.green(c) + Color.blue(c)) / 3
        if (lum < 180) hits++
    }
    return hits >= 4
}
private fun refinePlayerX(bitmap: Bitmap, x: Int, y: Int, bg: IntArray): Int {
    var left = x
    var right = x
    val limit = 50
    while (left > x - limit && left > 0) {
        if (playerPixelScore(bitmap, left - 1, y, bg) < 2) break
        left--
    }
    while (right < x + limit && right < bitmap.width - 1) {
        if (playerPixelScore(bitmap, right + 1, y, bg) < 2) break
        right++
    }
    return (left + right) / 2
}

private fun findPlatform(bitmap: Bitmap, player: Point2D): Point2D? {
    if (bitmap.width < 200 || bitmap.height < 200) return null
    val w = bitmap.width
    val h = bitmap.height
    val px = player.x.toInt()
    val py = player.y.toInt()
    val bg = sampleBackground(bitmap)
    val candidates = mutableListOf<Point2D>()

    val yTop = (h * 0.15f).toInt()
    val yBot = (py - 30).coerceAtLeast(yTop + 10)

    scanSide(bitmap, (px + 40).coerceAtMost(w - 5), w - 5, yTop, yBot, bg, candidates)
    scanSide(bitmap, (px - 40).coerceAtLeast(5), 5, yTop, yBot, bg, candidates)

    if (candidates.isEmpty()) return null

    return candidates
        .filter { c ->
            val d = hypot(c.x - player.x, c.y - player.y)
            d in 60f..(w * 0.85f)
        }
        .minByOrNull { c ->
            val d = hypot(c.x - player.x, c.y - player.y)
            val up = player.y - c.y
            d - up * 0.4f
        }
}
private fun scanSide(
    bitmap: Bitmap,
    xStart: Int,
    xEnd: Int,
    yTop: Int,
    yBot: Int,
    bg: IntArray,
    out: MutableList<Point2D>
) {
    if (xStart >= bitmap.width || xEnd < 0 || yBot <= yTop) return
    val stepX = if (xEnd >= xStart) 2 else -2
    var x = xStart.coerceIn(0, bitmap.width - 1)
    var scanned = 0
    while (scanned < 400 &&
        ((stepX > 0 && x < xEnd) || (stepX < 0 && x > xEnd))) {
        var topY = -1
        var botY = -1
        var y = yTop
        while (y < yBot) {
            val c = bitmap.getPixel(x, y.coerceIn(0, bitmap.height - 1))
            if (colorDistance(c, bg) > 40) {
                if (topY < 0) topY = y
                botY = y
            } else if (topY >= 0 && botY - topY > 10) {
                break
            }
            y += 2
        }
        if (topY >= 0 && botY > topY + 8) {
            val midY = (topY + botY) / 2
            val cx = expandPlatformCenterX(bitmap, x, midY, bg)
            out.add(Point2D(cx.toFloat(), (topY + (botY - topY) / 3).toFloat()))
        }
        x += stepX
        scanned++
    }
}
private fun expandPlatformCenterX(bitmap: Bitmap, x: Int, y: Int, bg: IntArray): Int {
    var left = x
    var right = x
    val limit = 120
    while (left > x - limit && left > 1) {
        val c = bitmap.getPixel(left - 1, y.coerceIn(0, bitmap.height - 1))
        if (colorDistance(c, bg) < 40) break
        left--
    }
    while (right < x + limit && right < bitmap.width - 2) {
        val c = bitmap.getPixel(right + 1, y.coerceIn(0, bitmap.height - 1))
        if (colorDistance(c, bg) < 40) break
        right++
    }
    return (left + right) / 2
}

private fun sampleBackground(bitmap: Bitmap): IntArray {
    val w = bitmap.width
    val h = bitmap.height
    val s = intArrayOf(0, 0, 0)
    var n = 0
    val regions = listOf(
        Triple((w / 8), (w / 4), 10 until 60),
        Triple((w * 3 / 4), (w * 7 / 8), 10 until 60),
        Triple((w / 8), (w / 4), (h - 80) until (h - 20)),
        Triple((w * 3 / 4), (w * 7 / 8), (h - 80) until (h - 20))
    )
    for ((x0, x1, yr) in regions) {
        for (y in yr step 8) {
            for (x in x0 until x1 step 8) {
                if (x in 0 until w && y in 0 until h) {
                    val c = bitmap.getPixel(x, y)
                    s[0] += Color.red(c)
                    s[1] += Color.green(c)
                    s[2] += Color.blue(c)
                    n++
                }
            }
        }
    }
    return if (n == 0) intArrayOf(240, 240, 240)
           else intArrayOf(s[0] / n, s[1] / n, s[2] / n)
}
private fun colorDistance(pixel: Int, bg: IntArray): Int {
        val dr = Color.red(pixel) - bg[0]
        val dg = Color.green(pixel) - bg[1]
        val db = Color.blue(pixel) - bg[2]
        return abs(dr) + abs(dg) + abs(db)
    }

    private fun brightness(c: Int): Int =
        (Color.red(c) + Color.green(c) + Color.blue(c)) / 3

    private fun hypot(a: Float, b: Float): Float = sqrt(a * a + b * b)
}
