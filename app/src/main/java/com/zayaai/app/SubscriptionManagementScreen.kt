package com.zayaai.app

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.zayaai.app.ui.theme.*
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun SubscriptionManagementScreen(
    paddingValues: PaddingValues,
    onOpenPaywall: () -> Unit
) {
    val context = LocalContext.current
    val isDark = LocalIsDarkTheme.current
    val scope = rememberCoroutineScope()
    val coordinator = remember { SubscriptionCoordinator.getInstance(context) }

    val entitlement by coordinator.entitlement.collectAsState()
    val subscriptions by coordinator.subscriptions.collectAsState()
    val billingState by coordinator.billingUiState.collectAsState()

    var isRefreshing by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        isRefreshing = true
        coordinator.refreshEntitlement()
        isRefreshing = false
    }

    val pageBg = if (isDark) DarkBackground else PearlBackground
    val cardBg = if (isDark) DarkSurface else WhiteSurface
    val cardBorder = if (isDark) DarkBorder else WarmBorder
    val primaryText = if (isDark) Color.White else CharcoalText
    val secondaryText = if (isDark) Color(0xFFA8A39A) else SecondaryWarmGray

    val dateFormatter = remember { SimpleDateFormat("dd MMM yyyy, HH:mm", Locale.getDefault()) }
    val expiryFormatted = entitlement.entitlementExpiryMs?.let { dateFormatter.format(Date(it)) } ?: "Not applicable"

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(pageBg)
            .padding(paddingValues)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // 1. Current Subscription Card
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = cardBg,
            border = BorderStroke(1.dp, if (entitlement.isEffectivelyPro) ChampagneGold else cardBorder),
            shadowElevation = if (isDark) 0.dp else 4.dp,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(18.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Zaya3DIcon(
                            icon = if (entitlement.isEffectivelyPro) Icons.Rounded.WorkspacePremium else Icons.Rounded.AutoAwesome,
                            contentDescription = "Subscription Status",
                            gradientColors = if (entitlement.isEffectivelyPro) {
                                listOf(ChampagneGold, BurntOrange)
                            } else {
                                listOf(WarmCoral, DeepTerracotta)
                            },
                            size = 46.dp,
                            iconSize = 24.dp
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column {
                            Text(
                                text = entitlement.activePlanName ?: "AI ZAYA Free Plan",
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = 18.sp,
                                color = primaryText
                            )
                            Text(
                                text = entitlement.subscriptionTier.label,
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = if (entitlement.isEffectivelyPro) EmeraldGreen else BurntOrange
                            )
                        }
                    }

                    if (isRefreshing) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            strokeWidth = 2.dp,
                            color = BurntOrange
                        )
                    } else {
                        IconButton(onClick = {
                            scope.launch {
                                isRefreshing = true
                                coordinator.refreshEntitlement()
                                isRefreshing = false
                            }
                        }) {
                            Icon(Icons.Rounded.Refresh, contentDescription = "Refresh", tint = BurntOrange)
                        }
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))
                HorizontalDivider(color = cardBorder)
                Spacer(modifier = Modifier.height(12.dp))

                // Status Rows
                SubscriptionInfoRow("Plan Status", entitlement.subscriptionTier.label, primaryText, secondaryText)
                SubscriptionInfoRow(
                    label = if (entitlement.autoRenewEnabled) "Next Renewal Date" else "Access Expires On",
                    value = if (entitlement.entitlementExpiryMs != null) expiryFormatted else if (entitlement.isEffectivelyPro) "Active" else "N/A",
                    primaryText = primaryText,
                    secondaryText = secondaryText
                )
                SubscriptionInfoRow(
                    label = "Auto-Renewal",
                    value = when {
                        entitlement.subscriptionTier == SubscriptionStatus.PRO_CANCELED_BUT_ACTIVE -> "Off (Canceled)"
                        entitlement.autoRenewEnabled -> "Enabled"
                        else -> "Off"
                    },
                    primaryText = primaryText,
                    secondaryText = secondaryText
                )
                SubscriptionInfoRow(
                    label = "AI Usage Allowance",
                    value = if (entitlement.isEffectivelyPro) {
                        "Unlimited AI Prompts (Pro)"
                    } else {
                        "${entitlement.aiPromptUsage} / ${entitlement.aiPromptLimit} free prompts used"
                    },
                    primaryText = primaryText,
                    secondaryText = secondaryText
                )

                // Free Progress Meter
                if (!entitlement.isEffectivelyPro) {
                    Spacer(modifier = Modifier.height(10.dp))
                    val progress = (entitlement.aiPromptUsage.toFloat() / entitlement.aiPromptLimit.coerceAtLeast(1).toFloat()).coerceIn(0f, 1f)
                    LinearProgressIndicator(
                        progress = { progress },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(8.dp),
                        color = if (entitlement.hasFreeQuotaRemaining) EmeraldGreen else BurntOrange,
                        trackColor = cardBorder
                    )
                }

                // Canceled-but-active clarification banner
                if (entitlement.subscriptionTier == SubscriptionStatus.PRO_CANCELED_BUT_ACTIVE) {
                    Spacer(modifier = Modifier.height(12.dp))
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = WarmIvory,
                        border = BorderStroke(1.dp, ChampagneGold)
                    ) {
                        Text(
                            text = "Auto-renewal is turned off. Your AI ZAYA Pro access remains active until $expiryFormatted.",
                            fontSize = 12.sp,
                            color = DeepTerracotta,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                } else if (entitlement.subscriptionTier == SubscriptionStatus.PURCHASE_PENDING) {
                    Spacer(modifier = Modifier.height(12.dp))
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = WarmIvory,
                        border = BorderStroke(1.dp, BurntOrange.copy(alpha = 0.4f))
                    ) {
                        Text(
                            text = "Your Google Play payment is pending confirmation. Pro features unlock automatically once confirmed.",
                            fontSize = 12.sp,
                            color = BurntOrange,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                }
            }
        }

        // 2. Actions Card
        Surface(
            shape = RoundedCornerShape(22.dp),
            color = cardBg,
            border = BorderStroke(1.dp, cardBorder),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Subscription Actions",
                    fontWeight = FontWeight.Bold,
                    fontSize = 15.sp,
                    color = primaryText
                )

                Button(
                    onClick = onOpenPaywall,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = BurntOrange)
                ) {
                    Text(
                        text = if (entitlement.isEffectivelyPro) "Change Plan / View Pro Benefits" else "Upgrade to AI ZAYA Pro",
                        fontWeight = FontWeight.Bold,
                        color = Color.White
                    )
                }

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(
                        onClick = { coordinator.restorePurchases() },
                        enabled = !billingState.isRestoring,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, EmeraldGreen)
                    ) {
                        Text(
                            text = if (billingState.isRestoring) "Restoring..." else "Restore Purchases",
                            color = EmeraldGreen,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }

                    OutlinedButton(
                        onClick = { openPlaySubscriptionsPage(context, entitlement.activeProductId) },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, ChampagneGold)
                    ) {
                        Text(
                            text = "Manage in Play",
                            color = DeepTerracotta,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }

                if (!billingState.infoMessage.isNullOrBlank()) {
                    Text(
                        text = billingState.infoMessage ?: "",
                        color = EmeraldGreen,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                if (!billingState.errorMessage.isNullOrBlank()) {
                    Text(
                        text = billingState.errorMessage ?: "",
                        color = Color(0xFFB91C1C),
                        fontSize = 12.sp
                    )
                }
            }
        }

        // 3. Included Features Card
        Surface(
            shape = RoundedCornerShape(22.dp),
            color = cardBg,
            border = BorderStroke(1.dp, cardBorder),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Plan Access Overview",
                    fontWeight = FontWeight.Bold,
                    fontSize = 15.sp,
                    color = primaryText
                )

                val proFeatures = listOf(
                    "AI Chat & Voice Assistant",
                    "AI Code Generator & Text Writer",
                    "AI PPT Generator & Resume Builder",
                    "Document Analyzer & Quiz Generator",
                    "Handwriting Math AI & Study Suite",
                    "Ad-Free Workspace Experience"
                )
                proFeatures.forEach { feat ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = if (entitlement.isEffectivelyPro) Icons.Rounded.CheckCircle else Icons.Rounded.Lock,
                            contentDescription = null,
                            tint = if (entitlement.isEffectivelyPro) EmeraldGreen else ChampagneGold,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(text = feat, fontSize = 13.sp, color = primaryText)
                    }
                }

                HorizontalDivider(color = cardBorder, modifier = Modifier.padding(vertical = 6.dp))
                Text(
                    text = "Always Free Tools: To-Do List, Smart Alarms, Reminders, Calendar, Pomodoro & Timers, Calculator, Unit Converter, Notes, Events Hub, Profile & Settings.",
                    fontSize = 12.sp,
                    color = secondaryText,
                    lineHeight = 17.sp
                )
            }
        }

        // 4. Billing Verification Records (if any)
        if (subscriptions.isNotEmpty()) {
            Surface(
                shape = RoundedCornerShape(22.dp),
                color = cardBg,
                border = BorderStroke(1.dp, cardBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Verified Billing History",
                        fontWeight = FontWeight.Bold,
                        fontSize = 15.sp,
                        color = primaryText
                    )
                    subscriptions.forEach { sub ->
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = pageBg,
                            border = BorderStroke(1.dp, cardBorder),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(10.dp)) {
                                Text(
                                    text = "${sub.productId} • ${sub.status.label}",
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 12.5.sp,
                                    color = primaryText
                                )
                                val exp = sub.expiresAtMs?.let { dateFormatter.format(Date(it)) } ?: "N/A"
                                Text(
                                    text = "Verified: ${dateFormatter.format(Date(sub.lastVerifiedAtMs))} • Expiry: $exp",
                                    fontSize = 11.sp,
                                    color = secondaryText
                                )
                            }
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(24.dp))
    }
}

@Composable
private fun SubscriptionInfoRow(
    label: String,
    value: String,
    primaryText: Color,
    secondaryText: Color
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(text = label, fontSize = 12.5.sp, color = secondaryText)
        Text(text = value, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, color = primaryText)
    }
}
