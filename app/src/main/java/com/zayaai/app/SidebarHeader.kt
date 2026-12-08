package com.zayaai.app

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.clickable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.zayaai.app.ui.theme.*

@Composable
fun SidebarHeader(userName: String, userEmail: String, onProClick: () -> Unit = {}) {
    val isDark = LocalIsDarkTheme.current
    val context = LocalContext.current
    val coordinator = remember { SubscriptionCoordinator.getInstance(context) }
    val entitlement by coordinator.entitlement.collectAsState()
    val isPro = entitlement.isEffectivelyPro
    val displayName = if (userName.isNotBlank() && !userName.equals("User", ignoreCase = true)) userName else "AI Explorer"
    val displayEmail = if (userEmail.isNotBlank()) userEmail else "zayacodehub@gmail.com"

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp)
            .clip(RoundedCornerShape(20.dp))
            .background(
                if (isDark) DarkSurface
                else WhiteSurface
            )
            .border(
                width = 1.dp,
                color = if (isDark) DarkBorder else WarmBorder,
                shape = RoundedCornerShape(20.dp)
            )
            .padding(18.dp)
    ) {
        Column {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                // User Avatar with Burnt Orange - Champagne Gold gradient ring
                Box(
                    modifier = Modifier
                        .size(52.dp)
                        .clip(CircleShape)
                        .background(
                            Brush.linearGradient(
                                listOf(BurntOrange, ChampagneGold)
                            )
                        )
                        .padding(2.dp)
                        .clip(CircleShape)
                        .background(if (isDark) DarkSurface else Color.White),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = displayName.take(1).uppercase(),
                        color = BurntOrange,
                        style = MaterialTheme.typography.titleLarge.copy(
                            fontWeight = FontWeight.Bold,
                            fontSize = 20.sp
                        )
                    )
                }

                // Entitlement Status Badge
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .background(
                            if (isPro) {
                                if (isDark) Color(0xFF2D2316) else Color(0xFFFEF3C7)
                            } else {
                                if (isDark) Color(0xFF281F1A) else WarmIvory
                            }
                        )
                        .clickable { onProClick() }
                        .padding(horizontal = 10.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(text = if (isPro) "👑" else "✨", fontSize = 12.sp)
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = if (isPro) "Pro Member" else "Free • ${entitlement.remainingFreePrompts} Left",
                        color = if (isPro) DeepTerracotta else BurntOrange,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            Text(
                text = displayName,
                style = MaterialTheme.typography.titleMedium.copy(
                    fontWeight = FontWeight.Bold,
                    fontSize = 17.sp
                ),
                color = if (isDark) Color.White else Color(0xFF252B27)
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = displayEmail,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 12.sp),
                color = if (isDark) Color(0xFF94A3B8) else Color(0xFF77756D)
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "Powered by ZAYA CODE HUB",
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = 10.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 0.8.sp
                ),
                color = if (isDark) ChampagneGold else BurntOrange
            )
        }
    }
}
