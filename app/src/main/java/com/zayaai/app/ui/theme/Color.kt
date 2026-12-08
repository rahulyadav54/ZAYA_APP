package com.zayaai.app.ui.theme

import androidx.compose.ui.graphics.Color

// ─── Approved Luxury 3D Glassmorphism + Neumorphism Palette (Zero Purple / Blue / Cyan) ───
val BurntOrange = Color(0xFFC65A32)          // Primary Brand Action & AI Identity
val WarmCoral = Color(0xFFE88A63)            // Creative Features & Highlights
val DeepTerracotta = Color(0xFF9F452A)       // Deep Brand Gradient Stop
val EmeraldGreen = Color(0xFF16866A)         // Productivity & Success States
val ForestGreen = Color(0xFF176B50)          // Deep Productivity Accent
val ChampagneGold = Color(0xFFD5AD69)        // Pro Membership & Luxury Borders
val SoftGold = Color(0xFFF0D9A8)             // Champagne Highlights
val WarmIvory = Color(0xFFFFF9EE)            // Warm Elevated Ivory
val PearlBackground = Color(0xFFF8F4EC)      // Luxury Pearl Canvas
val WhiteSurface = Color(0xFFFFFFFF)         // Crisp Card Surface
val CharcoalText = Color(0xFF252B27)         // High-Contrast Charcoal
val SecondaryWarmGray = Color(0xFF77756D)    // Muted Warm Secondary Text
val WarmBorder = Color(0xFFE9E0D3)           // Champagne-Pearl Border
val ProGold = ChampagneGold

// Semantic Palette Mapping (Keeps existing symbols across the app aligned to Burnt Orange / Gold / Emerald)
val PrimaryPurple = BurntOrange
val PrimaryPurpleDark = DeepTerracotta
val SecondaryIndigo = WarmCoral
val AccentCoral = WarmCoral
val AccentPink = Color(0xFFD95D48)           // Warm Terracotta-Rose
val EmeraldSuccess = EmeraldGreen
val AccentCyan = ChampagneGold
val AccentBlue = EmeraldGreen

// Legacy aliases for backward compatibility (Zero Purple / Blue / Cyan)
val NeonPurple = BurntOrange
val NeonCyan = ChampagneGold
val AccentGradientStart = BurntOrange
val AccentGradientEnd = DeepTerracotta

// ─── Light Mode Palette (Default — Pearl & Warm Ivory) ───
val LightBackground = PearlBackground
val LightSurface = WhiteSurface
val LightSurfaceVariant = WarmIvory
val LightPillActive = BurntOrange
val LightPillActiveText = WhiteSurface
val LightPillInactive = WarmIvory
val LightPillInactiveText = CharcoalText
val LightTextPrimary = CharcoalText
val LightTextSecondary = SecondaryWarmGray
val LightBorder = WarmBorder
val LightBottomBarSelected = Color(0xFFF7E8DB)
val LightBottomBarSelectedIcon = BurntOrange

// ─── Dark Mode Palette (Deep Warm Charcoal & Espresso Surfaces — Zero Purple / Blue) ───
val DarkBackground = Color(0xFF141614)
val DarkSurface = Color(0xFF1D201D)
val DarkSurfaceVariant = Color(0xFF272B27)
val DarkPillActive = BurntOrange
val DarkPillActiveText = WhiteSurface
val DarkPillInactive = Color(0xFF232623)
val DarkPillInactiveText = Color(0xFFB5B1A7)
val DarkTextPrimary = Color(0xFFFAF7F0)
val DarkTextSecondary = Color(0xFFA9A59B)
val DarkBorder = Color(0xFF343833)
val DarkBottomBarSelected = Color(0xFF2F231C)
val DarkBottomBarSelectedIcon = ChampagneGold

// Material 3 compatibility tokens mapped strictly to approved warm palette
val Purple80 = SoftGold
val PurpleGrey80 = WarmBorder
val Pink80 = WarmCoral
val Purple40 = BurntOrange
val PurpleGrey40 = SecondaryWarmGray
val Pink40 = DeepTerracotta
val LightPrimary = BurntOrange
val TextPrimary = DarkTextPrimary
val TextSecondary = DarkTextSecondary
val SurfaceDark = DarkSurface
