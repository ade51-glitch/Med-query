package com.example.ui.tv

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Campaign
import androidx.compose.material.icons.rounded.CastConnected
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.FullscreenExit
import androidx.compose.material.icons.rounded.LocalHospital
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.model.TokenItem
import com.example.ui.components.CategoryBadge
import com.example.ui.theme.EmeraldLive
import com.example.ui.theme.JetBrainsMono
import com.example.ui.theme.SpaceGrotesk
import com.example.ui.theme.TvColors
import com.example.ui.util.TimeFormatters
import com.example.ui.viewmodel.ClinicQueueUiState
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun TvDisplayScreen(
    state: ClinicQueueUiState,
    modifier: Modifier = Modifier,
    isCompactSplitPreview: Boolean = false,
    onToggleFullscreen: (() -> Unit)? = null,
    onOpenTvPairing: (() -> Unit)? = null,
    onBackToController: (() -> Unit)? = null
) {
    // Keep screen awake while displaying Waiting Area TV
    val view = LocalView.current
    DisposableEffect(Unit) {
        val previous = view.keepScreenOn
        view.keepScreenOn = true
        onDispose {
            view.keepScreenOn = previous
        }
    }

    val pulseScale = remember { Animatable(1f) }
    val flashAlpha = remember { Animatable(0f) }
    var showAnnouncementBanner by remember { mutableStateOf(false) }

    LaunchedEffect(state.pulseTokenKey) {
        if (state.pulseTokenKey != 0L) {
            showAnnouncementBanner = true
            launch {
                pulseScale.snapTo(1.16f)
                pulseScale.animateTo(
                    targetValue = 1f,
                    animationSpec = spring(
                        dampingRatio = Spring.DampingRatioMediumBouncy,
                        stiffness = Spring.StiffnessMediumLow
                    )
                )
            }
            launch {
                flashAlpha.snapTo(1f)
                flashAlpha.animateTo(0f, animationSpec = tween(durationMillis = 1400))
            }
            delay(4500L)
            showAnnouncementBanner = false
        }
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(TvColors.NavyDeep, TvColors.NavyMid)
                )
            )
            .let { if (isCompactSplitPreview || state.isTvFullscreen) it else it.safeDrawingPadding() }
            .testTag("tv_display_screen")
    ) {
        val useHorizontalSplit = maxWidth >= 500.dp || isCompactSplitPreview
        val compactScale = isCompactSplitPreview || maxHeight < 420.dp

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(
                    start = if (compactScale) 14.dp else 24.dp,
                    end = if (compactScale) 14.dp else 24.dp,
                    top = when {
                        isCompactSplitPreview -> 10.dp
                        else -> 14.dp
                    },
                    bottom = if (compactScale) 10.dp else 14.dp
                ),
            verticalArrangement = Arrangement.spacedBy(if (compactScale) 8.dp else 14.dp)
        ) {
            // Top Header Bar (matches video's crisp header + thin divider)
            TvTopHeaderBar(
                clinicName = state.effectiveTvClinicName,
                nowMillis = state.nowMillis,
                compact = compactScale
            )

            // Main Split Area (Left 55% NOW SERVING / Right 45% LAST CALLED)
            if (useHorizontalSplit) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(if (compactScale) 12.dp else 20.dp)
                ) {
                    NowServingTvPanel(
                        servingToken = state.effectiveTvServing,
                        activeDeskName = state.activeDesk.name,
                        activeCategory = state.activeDesk.category,
                        pulseScale = pulseScale.value,
                        flashAlpha = flashAlpha.value,
                        announcementCaption = state.announcementCaption,
                        showAnnouncementBanner = showAnnouncementBanner,
                        compact = compactScale,
                        modifier = Modifier
                            .weight(0.55f)
                            .fillMaxHeight()
                    )

                    LastCalledTvPanel(
                        lastCalled = state.effectiveTvLastCalled,
                        waitingCount = state.effectiveTvWaitingCount,
                        compact = compactScale,
                        modifier = Modifier
                            .weight(0.45f)
                            .fillMaxHeight()
                    )
                }
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    NowServingTvPanel(
                        servingToken = state.effectiveTvServing,
                        activeDeskName = state.activeDesk.name,
                        activeCategory = state.activeDesk.category,
                        pulseScale = pulseScale.value,
                        flashAlpha = flashAlpha.value,
                        announcementCaption = state.announcementCaption,
                        showAnnouncementBanner = showAnnouncementBanner,
                        compact = false,
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(0.54f)
                    )

                    LastCalledTvPanel(
                        lastCalled = state.effectiveTvLastCalled,
                        waitingCount = state.effectiveTvWaitingCount,
                        compact = false,
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(0.46f)
                    )
                }
            }

            // Subtle TV Utility Footer (Wi-Fi TV URL / Paired Status + Fullscreen Toggle)
            if (!isCompactSplitPreview) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val statusText = when {
                        state.remoteTvSnapshot != null -> {
                            val snap = state.remoteTvSnapshot
                            if (snap.isConnected) "Paired to ${snap.hostAddress}" else "Connecting to ${snap.hostAddress}..."
                        }
                        state.lanServerStatus.url != null -> "Smart TV URL: ${state.lanServerStatus.url}"
                        else -> "Waiting Area Display"
                    }

                    Surface(
                        shape = RoundedCornerShape(50),
                        color = TvColors.CardSurface.copy(alpha = 0.6f),
                        border = BorderStroke(1.dp, TvColors.CardBorder),
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .let { mod ->
                                if (onOpenTvPairing != null) mod.clickable(onClick = onOpenTvPairing) else mod
                            }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.CastConnected,
                                contentDescription = null,
                                tint = TvColors.AccentCyan,
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = statusText,
                                style = MaterialTheme.typography.labelMedium,
                                color = TvColors.TextSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (onBackToController != null) {
                            Surface(
                                shape = RoundedCornerShape(50),
                                color = TvColors.CardSurface.copy(alpha = 0.6f),
                                border = BorderStroke(1.dp, TvColors.CardBorder),
                                modifier = Modifier
                                    .clip(RoundedCornerShape(50))
                                    .clickable(onClick = onBackToController)
                                    .testTag("tv_back_to_controller")
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                                        contentDescription = "Back to Controller",
                                        tint = TvColors.TextPrimary,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Text(
                                        text = "Controller",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = TvColors.TextPrimary
                                    )
                                }
                            }
                        }

                        if (onToggleFullscreen != null) {
                            Surface(
                                shape = RoundedCornerShape(50),
                                color = TvColors.CardSurface.copy(alpha = 0.6f),
                                border = BorderStroke(1.dp, TvColors.CardBorder),
                                modifier = Modifier
                                    .clip(RoundedCornerShape(50))
                                    .clickable(onClick = onToggleFullscreen)
                                    .testTag("tv_fullscreen_toggle")
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                                ) {
                                    Icon(
                                        imageVector = if (state.isTvFullscreen) Icons.Rounded.FullscreenExit else Icons.Rounded.Fullscreen,
                                        contentDescription = "Toggle Fullscreen",
                                        tint = TvColors.TextPrimary,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Text(
                                        text = if (state.isTvFullscreen) "Exit Fullscreen" else "Landscape / Full",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = TvColors.TextPrimary
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TvTopHeaderBar(
    clinicName: String,
    nowMillis: Long,
    compact: Boolean
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = if (compact) 6.dp else 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(if (compact) 8.dp else 12.dp),
                modifier = Modifier.weight(1f)
            ) {
                Box(
                    modifier = Modifier
                        .size(if (compact) 26.dp else 36.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(TvColors.AccentBlue.copy(alpha = 0.25f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.LocalHospital,
                        contentDescription = null,
                        tint = TvColors.GoldHeader,
                        modifier = Modifier.size(if (compact) 16.dp else 20.dp)
                    )
                }
                Text(
                    text = clinicName,
                    fontFamily = SpaceGrotesk,
                    fontWeight = FontWeight.Bold,
                    fontSize = if (compact) 15.sp else 24.sp,
                    color = TvColors.TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.testTag("tv_clinic_name")
                )
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(EmeraldLive)
                )
            }

            Column(horizontalAlignment = Alignment.End) {
                Text(
                    text = TimeFormatters.formatTvClock(nowMillis),
                    fontFamily = JetBrainsMono,
                    fontWeight = FontWeight.Bold,
                    fontSize = if (compact) 16.sp else 26.sp,
                    color = TvColors.TextPrimary,
                    modifier = Modifier.testTag("tv_digital_clock")
                )
                Text(
                    text = TimeFormatters.formatTvDate(nowMillis),
                    style = MaterialTheme.typography.labelMedium,
                    fontSize = if (compact) 10.sp else 13.sp,
                    color = TvColors.TextSecondary,
                    modifier = Modifier.testTag("tv_date_text")
                )
            }
        }
        HorizontalDivider(color = Color.White.copy(alpha = 0.12f))
    }
}

@Composable
private fun NowServingTvPanel(
    servingToken: TokenItem?,
    activeDeskName: String,
    activeCategory: com.example.data.model.ServiceCategory,
    pulseScale: Float,
    flashAlpha: Float,
    announcementCaption: String?,
    showAnnouncementBanner: Boolean,
    compact: Boolean,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(if (compact) 16.dp else 24.dp),
        color = TvColors.CardSurface.copy(alpha = 0.78f),
        border = BorderStroke(
            width = if (flashAlpha > 0.05f) 3.dp else 1.5.dp,
            color = if (flashAlpha > 0.05f) {
                TvColors.GoldHeader.copy(alpha = (0.45f + flashAlpha * 0.55f).coerceAtMost(1f))
            } else {
                TvColors.CardBorder
            }
        ),
        modifier = modifier.testTag("tv_now_serving_panel")
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            if (flashAlpha > 0.01f) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .alpha(flashAlpha * 0.22f)
                        .background(
                            Brush.radialGradient(
                                colors = listOf(TvColors.GoldHeader, Color.Transparent)
                            )
                        )
                )
            }

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(if (compact) 12.dp else 22.dp),
                verticalArrangement = Arrangement.SpaceBetween,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                // Header: NOW SERVING | اب باری
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "NOW SERVING",
                        fontFamily = SpaceGrotesk,
                        fontWeight = FontWeight.Bold,
                        fontSize = if (compact) 13.sp else 20.sp,
                        letterSpacing = 1.4.sp,
                        color = TvColors.GoldHeader
                    )
                    Text(
                        text = "اب باری",
                        fontWeight = FontWeight.Bold,
                        fontSize = if (compact) 14.sp else 22.sp,
                        color = TvColors.GoldGlow
                    )
                }

                // Giant Centered Token Number + Yellow Circle Arrow Room Pill + Category Badge (matches video!)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    AnimatedContent(
                        targetState = servingToken?.tokenNumber,
                        transitionSpec = { (fadeIn() + scaleIn(initialScale = 0.8f)) togetherWith fadeOut() },
                        label = "tv_token_number_anim"
                    ) { number ->
                        val numberSize: TextUnit = if (compact) 60.sp else 110.sp
                        Text(
                            text = number?.toString() ?: "--",
                            fontFamily = SpaceGrotesk,
                            fontWeight = FontWeight.Bold,
                            fontSize = numberSize,
                            lineHeight = numberSize,
                            color = if (flashAlpha > 0.2f) TvColors.GoldGlow else TvColors.TextPrimary,
                            modifier = Modifier
                                .scale(pulseScale)
                                .testTag("tv_now_serving_number")
                        )
                    }

                    Spacer(Modifier.height(if (compact) 6.dp else 14.dp))

                    // Centered Room Destination Pill with solid yellow circle arrow (matches video!)
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = TvColors.NavyDeep.copy(alpha = 0.72f),
                        border = BorderStroke(1.dp, TvColors.CardBorder)
                    ) {
                        Row(
                            modifier = Modifier.padding(
                                horizontal = if (compact) 10.dp else 18.dp,
                                vertical = if (compact) 5.dp else 10.dp
                            ),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(if (compact) 6.dp else 10.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(if (compact) 18.dp else 28.dp)
                                    .clip(CircleShape)
                                    .background(TvColors.GoldHeader),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                                    contentDescription = null,
                                    tint = TvColors.NavyDeep,
                                    modifier = Modifier.size(if (compact) 12.dp else 18.dp)
                                )
                            }
                            Text(
                                text = servingToken?.deskName ?: activeDeskName,
                                fontFamily = SpaceGrotesk,
                                fontWeight = FontWeight.Bold,
                                fontSize = if (compact) 13.sp else 23.sp,
                                color = TvColors.TextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.testTag("tv_room_name")
                            )
                        }
                    }

                    Spacer(Modifier.height(if (compact) 4.dp else 10.dp))

                    CategoryBadge(
                        category = servingToken?.category ?: activeCategory,
                        darkMode = true
                    )
                }

                // Subtle Urdu/English announcement caption bar when triggered
                AnimatedVisibility(
                    visible = showAnnouncementBanner && !announcementCaption.isNullOrBlank(),
                    enter = fadeIn(),
                    exit = fadeOut()
                ) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = TvColors.GoldHeader.copy(alpha = 0.16f),
                        border = BorderStroke(1.dp, TvColors.GoldHeader.copy(alpha = 0.45f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Campaign,
                                contentDescription = null,
                                tint = TvColors.GoldHeader,
                                modifier = Modifier.size(if (compact) 14.dp else 18.dp)
                            )
                            Text(
                                text = announcementCaption.orEmpty(),
                                style = MaterialTheme.typography.labelMedium,
                                fontSize = if (compact) 10.sp else 13.sp,
                                color = TvColors.GoldGlow,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LastCalledTvPanel(
    lastCalled: List<TokenItem>,
    waitingCount: Int,
    compact: Boolean,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(if (compact) 16.dp else 24.dp),
        color = TvColors.CardSurface.copy(alpha = 0.65f),
        border = BorderStroke(1.dp, TvColors.CardBorder),
        modifier = modifier.testTag("tv_last_called_panel")
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(if (compact) 12.dp else 20.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(if (compact) 6.dp else 10.dp)
            ) {
                // Header: LAST CALLED | پچھلے نمبر
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "LAST CALLED",
                        fontFamily = SpaceGrotesk,
                        fontWeight = FontWeight.Bold,
                        fontSize = if (compact) 12.sp else 18.sp,
                        letterSpacing = 1.2.sp,
                        color = TvColors.GoldHeader
                    )
                    Text(
                        text = "پچھلے نمبر",
                        fontWeight = FontWeight.Bold,
                        fontSize = if (compact) 13.sp else 19.sp,
                        color = TvColors.GoldGlow
                    )
                }

                if (lastCalled.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "No previous tokens yet",
                            style = MaterialTheme.typography.bodyMedium,
                            color = TvColors.TextMuted
                        )
                    }
                } else {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(if (compact) 5.dp else 8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        lastCalled.take(5).forEach { token ->
                            LastCalledRowCard(
                                token = token,
                                compact = compact
                            )
                        }
                    }
                }
            }

            // Bottom-right Waiting Count Footer Badge
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = if (compact) 4.dp else 8.dp),
                horizontalArrangement = Arrangement.End
            ) {
                Surface(
                    shape = RoundedCornerShape(50),
                    color = TvColors.NavyDeep.copy(alpha = 0.8f),
                    border = BorderStroke(1.dp, TvColors.CardBorder),
                    modifier = Modifier.testTag("tv_waiting_count_badge")
                ) {
                    Row(
                        modifier = Modifier.padding(
                            horizontal = if (compact) 10.dp else 14.dp,
                            vertical = if (compact) 4.dp else 7.dp
                        ),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(7.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(if (compact) 8.dp else 10.dp)
                                .clip(CircleShape)
                                .background(TvColors.WaitingDot)
                        )
                        Text(
                            text = "$waitingCount waiting",
                            fontFamily = JetBrainsMono,
                            fontWeight = FontWeight.Bold,
                            fontSize = if (compact) 11.sp else 14.sp,
                            color = TvColors.TextPrimary
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun LastCalledRowCard(
    token: TokenItem,
    compact: Boolean
) {
    val rowHeight: Dp = if (compact) 28.dp else 48.dp
    Surface(
        shape = RoundedCornerShape(if (compact) 8.dp else 12.dp),
        color = TvColors.NavyDeep.copy(alpha = 0.55f),
        border = BorderStroke(1.dp, TvColors.CardBorder.copy(alpha = 0.7f)),
        modifier = Modifier
            .fillMaxWidth()
            .height(rowHeight)
            .testTag("tv_last_called_${token.tokenNumber}")
    ) {
        Row(
            modifier = Modifier.fillMaxSize(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .width(if (compact) 4.dp else 6.dp)
                    .fillMaxHeight()
                    .background(TvColors.AccentBlue)
            )
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = if (compact) 8.dp else 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = token.tokenNumber.toString(),
                    fontFamily = JetBrainsMono,
                    fontWeight = FontWeight.Bold,
                    fontSize = if (compact) 13.sp else 20.sp,
                    color = TvColors.TextPrimary
                )
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                    contentDescription = null,
                    tint = TvColors.AccentCyan,
                    modifier = Modifier.size(if (compact) 12.dp else 16.dp)
                )
                Text(
                    text = token.deskName,
                    style = MaterialTheme.typography.bodyLarge,
                    fontSize = if (compact) 11.sp else 16.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = TvColors.TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}
