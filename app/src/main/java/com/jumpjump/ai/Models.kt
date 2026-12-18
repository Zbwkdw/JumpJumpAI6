package com.jumpjump.ai

data class Point2D(
    val x: Float,
    val y: Float
)

data class JumpTarget(
    val player: Point2D,
    val platform: Point2D,
    val distance: Float
)
