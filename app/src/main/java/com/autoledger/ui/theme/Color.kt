package com.autoledger.ui.theme

import androidx.compose.ui.graphics.Color

// 432 × 960 reference canvas, light palette.
val LedgerGreen = Color(0xFF20764E)
val LedgerGreenSoft = Color(0xFFEAF7F0)
val LedgerInk = Color(0xFF242C29)
val LedgerMuted = Color(0xFF747F7A)
val LedgerLine = Color(0xFFE8EDE9)
val LedgerCanvas = Color(0xFFF9FBFA)
val LedgerPurple = Color(0xFFF5EFFF)
val LedgerRose = Color(0xFF805F69)
val LedgerOrange = Color(0xFFFAEBDD)

/**
 * 链接色。**只用于正文里的行内链接**，不参与主题配色——
 * 把 Accent 换成蓝色会连带改掉整个 App 的观感，而这里要的只是
 * 「这段文字可以点」这一个约定俗成的信号。
 */
val LedgerLink = Color(0xFF1A6FE0)

val GreenPrimaryLight = LedgerGreen
val GreenOnPrimaryLight = Color.White
val GreenContainerLight = LedgerGreenSoft
val GreenOnContainerLight = LedgerGreen
val BackgroundLight = LedgerCanvas
val SurfaceLight = Color.White
val OnSurfaceLight = LedgerInk

val GreenPrimaryDark = Color(0xFF8DD6A4)
val GreenOnPrimaryDark = Color(0xFF00391A)
val GreenContainerDark = Color(0xFF00522A)
val GreenOnContainerDark = Color(0xFFA9F2C0)
val BackgroundDark = Color(0xFF0F1214)
val SurfaceDark = Color(0xFF1A1F23)
val OnSurfaceDark = Color(0xFFE2E3E5)
