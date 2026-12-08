package com.zayaai.app

import android.app.Activity
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Chat
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.zayaai.app.ui.theme.*

private data class PaywallBenefitItem(
    val title: String,
    val subtitle: String,
    val icon: ImageVector,
    val gradient: List<Color>
)

@Composable
fun ProPaywallScreen(
    paddingValues: PaddingValues = PaddingValues(0.dp),
    exhaustedQuota: Boolean = false,
    triggerFeature: AIUsageFeature? = null,
    onClose: () -> Unit,
    onOpenSubscriptionManagement: () -> Unit = {}
) {
    val context = LocalContext.current
    val activity = context as? Activity
    val isDark = LocalIsDarkTheme.current
    val coordinator = remember { SubscriptionCoordinator.getInstance(context) }

    val entitlement by coordinator.entitlement.collectAsState()
    val billingState by coordinator.billingUiState.collectAsState()

    var showTermsDialog by remember { mutableStateOf(false) }
    var showPrivacyDialog by remember { mutableStateOf(false) }

    DisposableEffect(Unit) {
        coordinator.isPaywallVisible = true
        coordinator.billingManager.startConnection()
        onDispose {
            coordinator.isPaywallVisible = false
            coordinator.clearMessages()
        }
    }

    val pageBg = if (isDark) DarkBackground else PearlBackground
    val cardBg = if (isDark) DarkSurface else WhiteSurface
    val cardBorder = if (isDark) DarkBorder else WarmBorder
    val primaryText = if (isDark) Color.White else CharcoalText
    val secondaryText = if (isDark) Color(0xFFA8A39A) else SecondaryWarmGray

    val benefits = remember {
        listOf(
            PaywallBenefitItem("Unlimited AI Chat", "Deep reasoning with priority throughput", Icons.AutoMirrored.Rounded.Chat, listOf(BurntOrange, DeepTerracotta)),
            PaywallBenefitItem("AI Image Generation", "Access future creative image studio releases", Icons.Rounded.Image, listOf(WarmCoral, BurntOrange)),
            PaywallBenefitItem("AI PPT Creation", "Full multi-slide designer decks (.pptx)", Icons.Rounded.Slideshow, listOf(BurntOrange, ChampagneGold)),
            PaywallBenefitItem("AI Code Assistant", "Architecture, generation & debugging", Icons.Rounded.Code, listOf(EmeraldGreen, ForestGreen)),
            PaywallBenefitItem("AI Voice Assistant", "Natural spoken conversations & commands", Icons.Rounded.Mic, listOf(WarmCoral, DeepTerracotta)),
            PaywallBenefitItem("Document Analysis", "Smart PDF & file summaries and Q&A", Icons.Rounded.FindInPage, listOf(EmeraldGreen, BurntOrange)),
            PaywallBenefitItem("Advanced AI Writing", "Essays, resumes, prompts & study notes", Icons.Rounded.EditNote, listOf(ChampagneGold, BurntOrange)),
            PaywallBenefitItem("All Future AI Features", "Automatic access to upcoming Pro tools", Icons.Rounded.AutoAwesome, listOf(EmeraldGreen, ChampagneGold))
        )
    }

    val offers = billingState.offers
    val selectedOffer = offers.firstOrNull { it.planConfig.productId == billingState.selectedProductId }
        ?: offers.firstOrNull()

    val showLimitBanner = exhaustedQuota || (!entitlement.isEffectivelyPro && !entitlement.hasFreeQuotaRemaining)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(pageBg)
            .padding(paddingValues)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp, vertical = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // Top bar with Crown badge & Close button
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    shape = RoundedCornerShape(50.dp),
                    color = WarmIvory,
                    border = BorderStroke(1.dp, ChampagneGold)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("👑", fontSize = 14.sp)
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "AI ZAYA PRO",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = DeepTerracotta,
                            letterSpacing = 0.8.sp
                        )
                    }
                }

                IconButton(
                    onClick = onClose,
                    modifier = Modifier
                        .size(38.dp)
                        .clip(CircleShape)
                        .background(cardBg)
                        .border(1.dp, cardBorder, CircleShape)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Close",
                        tint = primaryText,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            // Hero Header Card
            Surface(
                shape = RoundedCornerShape(26.dp),
                color = Color.Transparent,
                shadowElevation = if (isDark) 0.dp else 6.dp,
                modifier = Modifier.fillMaxWidth()
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            Brush.linearGradient(
                                listOf(DeepTerracotta, BurntOrange, WarmCoral)
                            )
                        )
                        .padding(22.dp)
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                        Zaya3DIcon(
                            icon = Icons.Rounded.WorkspacePremium,
                            contentDescription = "AI ZAYA Pro",
                            gradientColors = listOf(SoftGold, ChampagneGold),
                            size = 64.dp,
                            iconSize = 34.dp
                        )
                        Spacer(modifier = Modifier.height(14.dp))
                        Text(
                            text = "Unlock the Full Power of AI ZAYA",
                            style = MaterialTheme.typography.headlineSmall.copy(
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = 23.sp,
                                lineHeight = 29.sp
                            ),
                            color = Color.White,
                            textAlign = TextAlign.Center
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "One subscription. Every AI tool. Unlimited possibilities.",
                            style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp),
                            color = WarmIvory.copy(alpha = 0.94f),
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            // Quota Exhausted / Usage Notice Banner
            if (showLimitBanner) {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = if (isDark) Color(0xFF281B16) else WarmIvory,
                    border = BorderStroke(1.2.dp, BurntOrange.copy(alpha = 0.5f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.LockOpen,
                            contentDescription = null,
                            tint = BurntOrange,
                            modifier = Modifier
                                .padding(top = 2.dp)
                                .size(22.dp)
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column {
                            if (triggerFeature != null) {
                                Text(
                                    text = "${triggerFeature.displayName} paused",
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 13.sp,
                                    color = BurntOrange
                                )
                                Spacer(modifier = Modifier.height(2.dp))
                            }
                            Text(
                                text = "You've used your ${entitlement.aiPromptLimit} free AI prompts.\n\nUpgrade to AI ZAYA Pro to continue using all your favorite AI tools.",
                                style = MaterialTheme.typography.bodySmall.copy(
                                    fontSize = 13.sp,
                                    lineHeight = 18.sp
                                ),
                                color = primaryText
                            )
                        }
                    }
                }
                Spacer(modifier = Modifier.height(14.dp))
            } else if (!entitlement.isEffectivelyPro) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = cardBg,
                    border = BorderStroke(1.dp, cardBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Free Introductory Allowance",
                                fontWeight = FontWeight.Bold,
                                fontSize = 13.sp,
                                color = primaryText
                            )
                            Text(
                                text = "${entitlement.remainingFreePrompts} of ${entitlement.aiPromptLimit} free AI prompts remaining across all AI tools",
                                fontSize = 12.sp,
                                color = secondaryText
                            )
                        }
                        Surface(
                            shape = RoundedCornerShape(50.dp),
                            color = EmeraldGreen.copy(alpha = 0.14f)
                        ) {
                            Text(
                                text = "${entitlement.aiPromptUsage}/${entitlement.aiPromptLimit}",
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = 12.sp,
                                color = EmeraldGreen
                            )
                        }
                    }
                }
                Spacer(modifier = Modifier.height(14.dp))
            }

            // Benefits Grid (2 columns)
            Text(
                text = "What You Unlock With Pro",
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                color = primaryText,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 10.dp)
            )

            benefits.chunked(2).forEach { rowItems ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    rowItems.forEach { item ->
                        Surface(
                            shape = RoundedCornerShape(18.dp),
                            color = cardBg,
                            border = BorderStroke(1.dp, cardBorder),
                            modifier = Modifier.weight(1f)
                        ) {
                            Column(modifier = Modifier.padding(12.dp)) {
                                Zaya3DIcon(
                                    icon = item.icon,
                                    contentDescription = item.title,
                                    gradientColors = item.gradient,
                                    size = 38.dp,
                                    iconSize = 19.dp
                                )
                                Spacer(modifier = Modifier.height(8.dp))
                                Text(
                                    text = item.title,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 12.5.sp,
                                    color = primaryText,
                                    maxLines = 1
                                )
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(
                                    text = item.subtitle,
                                    fontSize = 11.sp,
                                    lineHeight = 14.sp,
                                    color = secondaryText,
                                    maxLines = 2
                                )
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            // Subscription Plan Options (Localized prices strictly from Play Billing)
            Text(
                text = "Choose Your Plan",
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                color = primaryText,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 10.dp)
            )

            if (billingState.isLoadingProducts && offers.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 18.dp),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator(color = BurntOrange, modifier = Modifier.size(28.dp))
                }
            } else {
                offers.forEach { offer ->
                    val isSelected = offer.planConfig.productId == selectedOffer?.planConfig?.productId
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = if (isSelected) {
                            if (isDark) Color(0xFF281F1A) else WarmIvory
                        } else cardBg,
                        border = BorderStroke(
                            width = if (isSelected) 2.dp else 1.dp,
                            color = if (isSelected) BurntOrange else cardBorder
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 10.dp)
                            .clip(RoundedCornerShape(20.dp))
                            .clickable { coordinator.selectProduct(offer.planConfig.productId) }
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        text = offer.planConfig.planName,
                                        fontWeight = FontWeight.ExtraBold,
                                        fontSize = 16.sp,
                                        color = primaryText
                                    )
                                    if (offer.calculatedSavingsPercent != null) {
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Surface(
                                            shape = RoundedCornerShape(50.dp),
                                            color = EmeraldGreen
                                        ) {
                                            Text(
                                                text = "Save ${offer.calculatedSavingsPercent}%",
                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                                fontSize = 10.5.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = Color.White
                                            )
                                        }
                                    } else if (!offer.freeTrialDescription.isNullOrBlank()) {
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Surface(
                                            shape = RoundedCornerShape(50.dp),
                                            color = ChampagneGold.copy(alpha = 0.3f)
                                        ) {
                                            Text(
                                                text = offer.freeTrialDescription,
                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                                fontSize = 10.5.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = DeepTerracotta
                                            )
                                        }
                                    }
                                }
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = offer.planConfig.description,
                                    fontSize = 12.sp,
                                    color = secondaryText
                                )
                            }

                            Spacer(modifier = Modifier.width(12.dp))

                            Column(horizontalAlignment = Alignment.End) {
                                Text(
                                    text = offer.formattedPrice ?: "Unavailable",
                                    fontWeight = FontWeight.ExtraBold,
                                    fontSize = 17.sp,
                                    color = if (offer.isPurchasable) BurntOrange else secondaryText
                                )
                                Text(
                                    text = if (offer.isPurchasable) offer.billingPeriodLabel else "Google Play",
                                    fontSize = 11.sp,
                                    color = secondaryText
                                )
                            }
                        }
                    }
                }
            }

            if (!billingState.billingUnavailableReason.isNullOrBlank()) {
                Text(
                    text = billingState.billingUnavailableReason ?: "",
                    fontSize = 12.sp,
                    color = secondaryText,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(vertical = 4.dp)
                )
            }

            if (!billingState.errorMessage.isNullOrBlank()) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = Color(0xFFFEE2E2),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 6.dp)
                ) {
                    Text(
                        text = billingState.errorMessage ?: "",
                        color = Color(0xFF991B1B),
                        fontSize = 12.sp,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }

            if (!billingState.infoMessage.isNullOrBlank()) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = EmeraldGreen.copy(alpha = 0.14f),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 6.dp)
                ) {
                    Text(
                        text = billingState.infoMessage ?: "",
                        color = EmeraldGreen,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Primary CTA: Upgrade to Pro
            val busy = billingState.isPurchasing || billingState.isVerifying || billingState.isRestoring
            Button(
                onClick = {
                    if (activity != null && selectedOffer != null) {
                        coordinator.billingManager.launchPurchaseFlow(activity, selectedOffer)
                    }
                },
                enabled = !busy && selectedOffer?.isPurchasable == true && activity != null,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp)
                    .shadow(4.dp, RoundedCornerShape(16.dp), spotColor = BurntOrange.copy(alpha = 0.4f)),
                shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = BurntOrange,
                    disabledContainerColor = BurntOrange.copy(alpha = 0.45f)
                )
            ) {
                if (billingState.isPurchasing || billingState.isVerifying) {
                    CircularProgressIndicator(
                        color = Color.White,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(
                        text = if (billingState.isVerifying) "Verifying Subscription..." else "Opening Google Play...",
                        color = Color.White,
                        fontWeight = FontWeight.Bold
                    )
                } else {
                    Text(
                        text = "Upgrade to Pro",
                        color = Color.White,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 16.sp
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Subscription Renewal Disclosure
            Text(
                text = "Subscriptions auto-renew through Google Play unless canceled at least 24 hours before the end of the current period. Free tools remain available anytime.",
                fontSize = 11.sp,
                lineHeight = 15.sp,
                color = secondaryText,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(horizontal = 8.dp)
            )

            Spacer(modifier = Modifier.height(12.dp))

            // Secondary Actions Row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly
            ) {
                TextButton(
                    onClick = { coordinator.restorePurchases() },
                    enabled = !busy
                ) {
                    Text(
                        text = if (billingState.isRestoring) "Restoring..." else "Restore Purchases",
                        color = BurntOrange,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 12.5.sp
                    )
                }
                TextButton(onClick = {
                    if (entitlement.isEffectivelyPro) {
                        onOpenSubscriptionManagement()
                    } else {
                        openPlaySubscriptionsPage(context, entitlement.activeProductId)
                    }
                }) {
                    Text(
                        text = "Manage Subscription",
                        color = EmeraldGreen,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 12.5.sp
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center
            ) {
                TextButton(onClick = { showTermsDialog = true }) {
                    Text("Terms of Service", color = secondaryText, fontSize = 11.5.sp)
                }
                Text("•", color = secondaryText, modifier = Modifier.align(Alignment.CenterVertically))
                TextButton(onClick = { showPrivacyDialog = true }) {
                    Text("Privacy Policy", color = secondaryText, fontSize = 11.5.sp)
                }
                Text("•", color = secondaryText, modifier = Modifier.align(Alignment.CenterVertically))
                TextButton(onClick = onClose) {
                    Text("Continue Free", color = secondaryText, fontSize = 11.5.sp)
                }
            }

            Spacer(modifier = Modifier.height(20.dp))
        }
    }

    if (showTermsDialog) {
        AlertDialog(
            onDismissRequest = { showTermsDialog = false },
            containerColor = cardBg,
            title = { Text("Terms of Service", color = primaryText, fontWeight = FontWeight.Bold) },
            text = {
                Text(
                    "AI ZAYA Pro subscriptions are billed securely through Google Play and automatically renew unless canceled in Google Play Subscriptions at least 24 hours prior to renewal. Free non-AI productivity tools remain available without a subscription. Fair-use rate protections apply to prevent automated abuse.",
                    color = secondaryText,
                    fontSize = 13.sp,
                    lineHeight = 18.sp
                )
            },
            confirmButton = {
                TextButton(onClick = { showTermsDialog = false }) {
                    Text("Close", color = BurntOrange, fontWeight = FontWeight.Bold)
                }
            }
        )
    }

    if (showPrivacyDialog) {
        AlertDialog(
            onDismissRequest = { showPrivacyDialog = false },
            containerColor = cardBg,
            title = { Text("Privacy Policy", color = primaryText, fontWeight = FontWeight.Bold) },
            text = {
                Text(
                    "AI ZAYA verifies purchase tokens and AI usage entitlements securely on our backend linked only to your authenticated Firebase user ID. Sensitive billing credentials are never stored in public collections or shared with third parties.",
                    color = secondaryText,
                    fontSize = 13.sp,
                    lineHeight = 18.sp
                )
            },
            confirmButton = {
                TextButton(onClick = { showPrivacyDialog = false }) {
                    Text("Close", color = BurntOrange, fontWeight = FontWeight.Bold)
                }
            }
        )
    }
}

fun openPlaySubscriptionsPage(context: android.content.Context, productId: String? = null) {
    val uriStr = if (!productId.isNullOrBlank()) {
        "https://play.google.com/store/account/subscriptions?package=${context.packageName}&sku=$productId"
    } else {
        "https://play.google.com/store/account/subscriptions?package=${context.packageName}"
    }
    try {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(uriStr)))
    } catch (_: Exception) {
    }
}
