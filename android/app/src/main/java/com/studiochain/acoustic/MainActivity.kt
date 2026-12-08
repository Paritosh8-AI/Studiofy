package com.studiochain.acoustic

import android.content.Intent
import android.content.res.Configuration
import android.graphics.Matrix
import android.graphics.SurfaceTexture
import android.media.MediaPlayer
import android.net.Uri
import android.os.Bundle
import android.view.Surface
import android.view.TextureView
import androidx.core.view.WindowCompat
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.viewmodel.compose.viewModel
import com.studiochain.acoustic.ui.theme.*

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        setContent {
            StudioChainTheme {
                var showIntro by remember { mutableStateOf(true) }
                Box(modifier = Modifier.fillMaxSize()) {
                    StudiofyScreen()
                    AnimatedVisibility(
                        visible = showIntro,
                        exit = fadeOut(animationSpec = tween(260)),
                    ) {
                        StudiofyIntroOverlay(onFinished = { showIntro = false })
                    }
                }
            }
        }
    }
}

private fun Modifier.innerTopHighlight(cornerRadiusDp: Dp = 18.dp, highlightColor: Color = Color(0x14FFFFFF)): Modifier = drawWithContent {
    drawContent()
    val r = cornerRadiusDp.toPx()
    drawLine(
        color = highlightColor,
        start = Offset(r * 0.5f, 1.dp.toPx()),
        end = Offset(size.width - r * 0.5f, 1.dp.toPx()),
        strokeWidth = 1.dp.toPx(),
    )
}

@Composable
private fun StudiofyIntroOverlay(onFinished: () -> Unit) {
    val c = StudioTheme.colors
    val sweep = remember { Animatable(0f) }

    LaunchedEffect(Unit) {
        sweep.animateTo(
            targetValue = 1.15f,
            animationSpec = tween(durationMillis = 1900, easing = FastOutSlowInEasing),
        )
        kotlinx.coroutines.delay(550)
        onFinished()
    }

    val rawHeights = remember {
        listOf(0.18f, 0.72f, 0.22f, 0.88f, 0.15f, 0.55f, 0.92f, 0.14f, 0.63f, 0.25f, 0.80f, 0.19f,
               0.42f, 0.85f, 0.16f, 0.68f, 0.24f, 0.90f, 0.20f, 0.60f, 0.30f, 0.75f, 0.17f, 0.35f)
    }
    val studioHeights = remember {
        listOf(0.28f, 0.42f, 0.58f, 0.72f, 0.65f, 0.80f, 0.90f, 0.76f, 0.68f, 0.85f, 0.94f, 0.82f,
               0.78f, 0.92f, 0.84f, 0.70f, 0.82f, 0.88f, 0.72f, 0.62f, 0.50f, 0.44f, 0.34f, 0.24f)
    }

    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .fillMaxSize()
            .background(c.bgDark)
            .clickable { onFinished() },
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.padding(horizontal = 40.dp),
        ) {
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(84.dp)
            ) {
                val count = rawHeights.size
                val slotW = size.width / count
                val barW = slotW * 0.52f
                val maxH = size.height
                val scanX = sweep.value * size.width

                for (i in 0 until count) {
                    val centerX = (i + 0.5f) * slotW
                    val t = ((scanX - centerX) / (slotW * 2.5f) + 0.5f).coerceIn(0f, 1f)
                    val amp = rawHeights[i] * (1f - t) + studioHeights[i] * t
                    val h = (amp * maxH).coerceAtLeast(6f)
                    val x = centerX - barW * 0.5f
                    val y = (maxH - h) * 0.5f

                    val rawColor = c.trackInactive
                    val studioColor = if (i % 2 == 0) c.accentBright else c.accent
                    val barColor = Color(
                        red = rawColor.red * (1f - t) + studioColor.red * t,
                        green = rawColor.green * (1f - t) + studioColor.green * t,
                        blue = rawColor.blue * (1f - t) + studioColor.blue * t,
                        alpha = 1f,
                    )
                    drawRoundRect(
                        color = barColor,
                        topLeft = Offset(x, y),
                        size = Size(barW, h),
                        cornerRadius = CornerRadius(barW * 0.5f, barW * 0.5f),
                    )
                }

                if (sweep.value in 0.02f..1.02f) {
                    drawLine(
                        color = c.accentBright.copy(alpha = 0.9f),
                        start = Offset(scanX, 0f),
                        end = Offset(scanX, maxH),
                        strokeWidth = 3f,
                    )
                }
            }

            Spacer(Modifier.height(22.dp))
            val isStudiofied = sweep.value > 0.52f
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier.height(36.dp),
            ) {
                if (isStudiofied) {
                    Image(
                        painter = painterResource(id = R.drawable.studiofy_wordmark),
                        contentDescription = "Studiofy",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.height(32.dp),
                    )
                } else {
                    Text(
                        text = "RAW AUDIO",
                        color = c.textMuted,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 3.sp,
                    )
                }
            }
        }
    }
}

@Composable
fun StudiofyScreen(vm: MainViewModel = viewModel()) {
    val c = StudioTheme.colors
    val ui by vm.ui.collectAsState()
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val isLandscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    var showAboutModal by remember { mutableStateOf(false) }

    val mediaPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) vm.onFileSelected(uri)
    }

    fun openMediaPicker() {
        mediaPicker.launch(arrayOf("video/*", "audio/*"))
    }

    fun launchShare(shareUri: Uri, mime: String) {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = mime
            putExtra(Intent.EXTRA_STREAM, shareUri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, "Share Studiofied Cover"))
    }

    val canAction = ui.selectedUri != null && !ui.isExporting && !ui.isAnalyzing

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF09090B)),
    ) {
        // ── 1. Full-Canvas Edge-to-Edge Media Backdrop ───────────────────────
        if (ui.selectedUri == null) {
            // Sleek Empty Studio Canvas
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.radialGradient(
                            colors = listOf(Color(0xFF18181D), Color(0xFF09090B)),
                        )
                    )
                    .clickable { openMediaPicker() },
                contentAlignment = Alignment.Center,
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.padding(horizontal = 32.dp),
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(76.dp)
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.08f))
                            .border(1.dp, Color.White.copy(alpha = 0.20f), CircleShape),
                    ) {
                        StudioMicWaveIcon(
                            color = Color.White,
                            modifier = Modifier.size(32.dp),
                        )
                    }
                    Spacer(Modifier.height(20.dp))
                    Text(
                        text = "Tap to Import Cover",
                        color = Color.White,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = (-0.3).sp,
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = "MP4  ·  MOV  ·  WAV  ·  M4A",
                        color = Color.White.copy(alpha = 0.55f),
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace,
                        letterSpacing = 1.2.sp,
                    )
                    Spacer(Modifier.height(22.dp))
                    Surface(
                        color = Color.White,
                        shape = RoundedCornerShape(100.dp),
                    ) {
                        Text(
                            text = "Choose Video or Audio",
                            color = Color(0xFF09090B),
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 20.dp, vertical = 11.dp),
                        )
                    }
                }
            }
        } else {
            // Full-bleed video / audio stage; tap anywhere to play/pause
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clickable(
                        indication = null,
                        interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                    ) {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        if (ui.isPlayingPreview) vm.stopPreview() else vm.renderAndPlayPreview()
                    },
                contentAlignment = Alignment.Center,
            ) {
                if (ui.videoThumbnail != null) {
                    Image(
                        bitmap = ui.videoThumbnail!!.asImageBitmap(),
                        contentDescription = "Cover preview",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                if (ui.hasVideoTrack) {
                    SyncedVideoPlayer(
                        uri = ui.selectedUri!!,
                        isPlaying = ui.isPlayingPreview,
                        seekVersion = ui.seekVersion,
                        seekFraction = ui.previewPlaybackProgress,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else if (ui.videoThumbnail == null) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(92.dp)
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.08f))
                            .border(1.dp, Color.White.copy(alpha = 0.18f), CircleShape),
                    ) {
                        StudioMicWaveIcon(
                            color = Color.White.copy(alpha = 0.85f),
                            modifier = Modifier.size(38.dp),
                        )
                    }
                }

                // Subtle center play indicator when paused
                AnimatedVisibility(
                    visible = !ui.isPlayingPreview && !ui.fineTuneExpanded,
                    enter = fadeIn(tween(150)),
                    exit = fadeOut(tween(150)),
                ) {
                    Surface(
                        color = Color.Black.copy(alpha = 0.45f),
                        shape = CircleShape,
                        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.24f)),
                        modifier = Modifier.size(62.dp),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text(
                                text = "▶",
                                color = Color.White,
                                fontSize = 20.sp,
                                modifier = Modifier.padding(start = 3.dp),
                            )
                        }
                    }
                }
            }
        }

        // ── 2. Top & Bottom Subtle Scrims for Legibility ─────────────────────
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(150.dp)
                .align(Alignment.TopCenter)
                .background(
                    Brush.verticalGradient(
                        listOf(Color.Black.copy(alpha = 0.72f), Color.Transparent)
                    )
                ),
        )
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(230.dp)
                .align(Alignment.BottomCenter)
                .background(
                    Brush.verticalGradient(
                        listOf(Color.Transparent, Color.Black.copy(alpha = 0.86f))
                    )
                ),
        )

        // ── 3. Top Overlay Bar (Wordmark + Replace Pill + Info) ──────────────
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f, fill = false),
                ) {
                    Image(
                        painter = painterResource(id = R.drawable.studiofy_wordmark),
                        contentDescription = "Studiofy",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.height(26.dp),
                    )
                    if (ui.selectedUri != null) {
                        Spacer(Modifier.width(10.dp))
                        Surface(
                            color = Color.Black.copy(alpha = 0.44f),
                            shape = RoundedCornerShape(100.dp),
                            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.18f)),
                            modifier = Modifier
                                .clip(RoundedCornerShape(100.dp))
                                .clickable { openMediaPicker() },
                        ) {
                            Text(
                                text = ui.fileName.ifBlank { "Replace" },
                                color = Color.White.copy(alpha = 0.88f),
                                fontSize = 11.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier
                                    .widthIn(max = 170.dp)
                                    .padding(horizontal = 11.dp, vertical = 5.dp),
                            )
                        }
                    }
                }

                Spacer(Modifier.width(10.dp))

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (isLandscape && ui.selectedUri != null) {
                        GlassCompactPillButton(
                            label = if (ui.isAnalyzing) "Wait…" else "Studiofy",
                            enabled = canAction,
                            highlighted = ui.autoProfile != null || ui.isAnalyzing,
                            onClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                vm.studiofyCover()
                            },
                        ) { tint -> MagicWandIcon(color = tint, modifier = Modifier.size(14.dp)) }

                        GlassCompactPillButton(
                            label = "Mix",
                            enabled = true,
                            highlighted = ui.fineTuneExpanded,
                            onClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                vm.toggleFineTune()
                            },
                        ) { tint -> FaderSlidersIcon(color = tint, modifier = Modifier.size(14.dp)) }

                        GlassCompactPillButton(
                            label = if (ui.isExporting) "Saving" else "Save",
                            enabled = canAction,
                            highlighted = false,
                            onClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                vm.masterAndExport()
                            },
                        ) { tint -> SaveIcon(color = tint, modifier = Modifier.size(14.dp)) }

                        GlassCompactPillButton(
                            label = "Share",
                            enabled = canAction,
                            highlighted = false,
                            onClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                val readyUri = ui.lastExportedVideoUri ?: ui.lastExportedWavUri
                                if (readyUri != null) {
                                    val mime = if (ui.lastExportedVideoUri != null) "video/mp4" else "audio/wav"
                                    launchShare(readyUri, mime)
                                } else {
                                    vm.masterAndExport { outUri, mime ->
                                        (context as? ComponentActivity)?.runOnUiThread { launchShare(outUri, mime) }
                                    }
                                }
                            },
                        ) { tint -> ShareIcon(color = tint, modifier = Modifier.size(14.dp)) }
                    }

                    Surface(
                        color = Color.Black.copy(alpha = 0.44f),
                        shape = CircleShape,
                        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.20f)),
                        modifier = Modifier
                            .size(34.dp)
                            .clip(CircleShape)
                            .clickable { showAboutModal = true },
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text(
                                text = "i",
                                color = Color.White,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                fontFamily = FontFamily.Serif,
                            )
                        }
                    }
                }
            }

            if (ui.selectedUri != null && (ui.isAnalyzing || ui.isExporting || ui.statusText.isNotBlank())) {
                Text(
                    text = ui.statusText,
                    color = Color.White.copy(alpha = 0.78f),
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            ui.autoProfile?.let { prof ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    GlassInsightChip(if (prof.transientDensity > 0.6f) "Percussive" else "Smooth")
                    GlassInsightChip("Box ${prof.deboxFreqHz.toInt()} Hz")
                    GlassInsightChip("Warmth ${if (prof.warmthDb >= 0) "+" else ""}${"%.1f".format(prof.warmthDb)} dB")
                    GlassInsightChip("HPF ${prof.highpassHz.toInt()} Hz")
                    if (prof.addStereoWidth) GlassInsightChip("Stereo Widen")
                }
            }
        }

        // ── 4. Right-Edge One-Thumb Glass Icon Rail (Portrait only; Landscape uses top bar) ─
        if (ui.selectedUri != null && !isLandscape) {
            Column(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .navigationBarsPadding()
                    .padding(end = 14.dp, bottom = 128.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                GlassRailButton(
                    label = if (ui.isAnalyzing) "Wait…" else "Studiofy",
                    enabled = canAction,
                    highlighted = ui.autoProfile != null || ui.isAnalyzing,
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        vm.studiofyCover()
                    },
                ) { tint ->
                    MagicWandIcon(color = tint, modifier = Modifier.size(19.dp))
                }

                GlassRailButton(
                    label = "Mix",
                    enabled = true,
                    highlighted = ui.fineTuneExpanded,
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        vm.toggleFineTune()
                    },
                ) { tint ->
                    FaderSlidersIcon(color = tint, modifier = Modifier.size(19.dp))
                }

                GlassRailButton(
                    label = if (ui.isExporting) "Saving" else "Save",
                    enabled = canAction,
                    highlighted = false,
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        vm.masterAndExport()
                    },
                ) { tint ->
                    SaveIcon(color = tint, modifier = Modifier.size(18.dp))
                }

                GlassRailButton(
                    label = "Share",
                    enabled = canAction,
                    highlighted = false,
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        val readyUri = ui.lastExportedVideoUri ?: ui.lastExportedWavUri
                        if (readyUri != null) {
                            val mime = if (ui.lastExportedVideoUri != null) "video/mp4" else "audio/wav"
                            launchShare(readyUri, mime)
                        } else {
                            vm.masterAndExport { outUri, mime ->
                                (context as? ComponentActivity)?.runOnUiThread { launchShare(outUri, mime) }
                            }
                        }
                    },
                ) { tint ->
                    ShareIcon(color = tint, modifier = Modifier.size(18.dp))
                }
            }
        }

        // ── 5. Bottom Overlay Dock (A/B + Waveform + Vibe Pills) ──────────────
        if (ui.selectedUri != null) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (ui.isExporting || (ui.progress > 0f && ui.progress < 1f)) {
                    LinearProgressIndicator(
                        progress = { ui.progress },
                        color = Color.White,
                        trackColor = Color.White.copy(alpha = 0.22f),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(3.dp)
                            .clip(RoundedCornerShape(100.dp)),
                    )
                }

                // Compact RAW | STUDIOFY switch + thin white waveform
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(end = if (isLandscape) 0.dp else 60.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    GlassAbToggle(
                        abMode = ui.abMode,
                        onSelect = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            vm.setAbMode(it)
                        },
                    )
                    if (ui.waveformBars.isNotEmpty()) {
                        Box(modifier = Modifier.weight(1f)) {
                            WaveformSeekBar(
                                bars = ui.waveformBars,
                                progress = ui.previewPlaybackProgress,
                                activeColor = if (ui.abMode == AbMode.MASTERED) Color.White else Color.White.copy(alpha = 0.70f),
                                inactiveColor = Color.White.copy(alpha = 0.26f),
                                onSeek = vm::seekPreview,
                            )
                        }
                    }
                }

                // Swipeable Vibe Pills (Natural · Warm · Crisp · Studio)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    TonePreset.entries.forEach { preset ->
                        val selected = ui.activePreset == preset
                        Surface(
                            color = if (selected) Color.White else Color.Black.copy(alpha = 0.45f),
                            shape = RoundedCornerShape(100.dp),
                            border = BorderStroke(
                                1.dp,
                                if (selected) Color.White else Color.White.copy(alpha = 0.20f),
                            ),
                            modifier = Modifier
                                .clip(RoundedCornerShape(100.dp))
                                .clickable {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    vm.applyPreset(preset)
                                },
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
                            ) {
                                PresetIcon(
                                    preset = preset,
                                    color = if (selected) Color(0xFF09090B) else Color.White.copy(alpha = 0.85f),
                                    modifier = Modifier.size(13.dp),
                                )
                                Text(
                                    text = preset.label,
                                    color = if (selected) Color(0xFF09090B) else Color.White,
                                    fontSize = 13.sp,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                )
                            }
                        }
                    }
                }
            }
        }

        // ── 6. Translucent Fine-Tune Mix Sheet (opened via "Mix" rail button) ─
        AnimatedVisibility(
            visible = ui.fineTuneExpanded && ui.selectedUri != null,
            enter = slideInVertically(initialOffsetY = { it }) + fadeIn(tween(180)),
            exit = slideOutVertically(targetOffsetY = { it }) + fadeOut(tween(180)),
            modifier = Modifier.align(Alignment.BottomCenter),
        ) {
            Surface(
                color = Color(0xEC111115),
                shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.14f)),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier
                        .navigationBarsPadding()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 20.dp, vertical = 16.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            FaderSlidersIcon(color = Color.White, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(10.dp))
                            Text(
                                text = "Fine-Tune Mix",
                                color = Color.White,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                        Surface(
                            color = Color.White,
                            shape = RoundedCornerShape(100.dp),
                            modifier = Modifier
                                .clip(RoundedCornerShape(100.dp))
                                .clickable { vm.toggleFineTune() },
                        ) {
                            Text(
                                text = "Done",
                                color = Color(0xFF09090B),
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                            )
                        }
                    }

                    Spacer(Modifier.height(14.dp))
                    ToneSlider("Room De-Box", "Cuts boxy room resonance", ui.deboxPct, vm::setDebox, vm::onToneTweakFinished)
                    ToneSlider("Vocal Compression", "Evens out soft & loud singing", ui.compressionPct, vm::setCompression, vm::onToneTweakFinished)
                    ToneSlider("Air & Brightness", "Silky vocal & string sparkle", ui.brightnessPct, vm::setBrightness, vm::onToneTweakFinished)
                    ToneSlider("Studio Reverb", "Tight acoustic booth space", ui.reverbPct, vm::setReverb, vm::onToneTweakFinished)

                    Spacer(Modifier.height(4.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.clickable { vm.setExportWav(!ui.exportWav) },
                    ) {
                        Checkbox(
                            checked = ui.exportWav,
                            onCheckedChange = vm::setExportWav,
                            colors = CheckboxDefaults.colors(
                                checkedColor = Color.White,
                                checkmarkColor = Color(0xFF09090B),
                                uncheckedColor = Color.White.copy(alpha = 0.5f),
                            ),
                        )
                        Text("Also save 48 kHz .wav audio", color = Color.White.copy(alpha = 0.8f), fontSize = 12.sp)
                    }
                }
            }
        }

        // ── About Modal (ⓘ) ──────────────────────────────────────────────────
        if (showAboutModal) {
            AlertDialog(
                onDismissRequest = { showAboutModal = false },
                containerColor = c.bgCard,
                titleContentColor = c.textPri,
                textContentColor = c.textSec,
                shape = RoundedCornerShape(20.dp),
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Image(
                            painter = painterResource(id = R.drawable.studiofy_wordmark),
                            contentDescription = "Studiofy",
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.height(24.dp),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text("v1.1.0", color = c.accentBright, fontSize = 12.sp, fontFamily = FontFamily.Monospace)
                    }
                },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            text = "Offline acoustic and vocal mastering on your phone, tuned to -14 LUFS for Reels and social video.",
                            fontSize = 13.sp,
                            color = c.textSec,
                        )
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(1.dp)
                                .background(c.borderSub)
                        )
                        Text(
                            text = "Made with ❤️ for music by Paritosh Mukherjee",
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Medium,
                            color = c.textPri,
                            textAlign = TextAlign.Center,
                            maxLines = 1,
                            softWrap = false,
                            letterSpacing = (-0.2).sp,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                },
                confirmButton = {
                    TextButton(onClick = { showAboutModal = false }) {
                        Text("Close", color = c.accentBright, fontWeight = FontWeight.SemiBold)
                    }
                },
            )
        }
    }
}

@Composable
private fun GlassRailButton(
    label: String,
    enabled: Boolean,
    highlighted: Boolean,
    onClick: () -> Unit,
    icon: @Composable (Color) -> Unit,
) {
    val bgColor = when {
        highlighted -> Color.White
        enabled -> Color.Black.copy(alpha = 0.46f)
        else -> Color.Black.copy(alpha = 0.25f)
    }
    val tint = when {
        highlighted -> Color(0xFF09090B)
        enabled -> Color.White
        else -> Color.White.copy(alpha = 0.35f)
    }
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .clip(RoundedCornerShape(14.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(2.dp),
    ) {
        Surface(
            color = bgColor,
            shape = CircleShape,
            border = BorderStroke(
                1.dp,
                if (highlighted) Color.White else Color.White.copy(alpha = 0.20f),
            ),
            modifier = Modifier.size(44.dp),
        ) {
            Box(contentAlignment = Alignment.Center) {
                icon(tint)
            }
        }
        Spacer(Modifier.height(4.dp))
        Text(
            text = label,
            color = if (enabled) Color.White else Color.White.copy(alpha = 0.40f),
            fontSize = 10.sp,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

@Composable
private fun GlassCompactPillButton(
    label: String,
    enabled: Boolean,
    highlighted: Boolean,
    onClick: () -> Unit,
    icon: @Composable (Color) -> Unit,
) {
    val bgColor = when {
        highlighted -> Color.White
        enabled -> Color.Black.copy(alpha = 0.46f)
        else -> Color.Black.copy(alpha = 0.25f)
    }
    val tint = when {
        highlighted -> Color(0xFF09090B)
        enabled -> Color.White
        else -> Color.White.copy(alpha = 0.35f)
    }
    Surface(
        color = bgColor,
        shape = RoundedCornerShape(100.dp),
        border = BorderStroke(
            1.dp,
            if (highlighted) Color.White else Color.White.copy(alpha = 0.20f),
        ),
        modifier = Modifier
            .clip(RoundedCornerShape(100.dp))
            .clickable(enabled = enabled, onClick = onClick),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
        ) {
            icon(tint)
            Text(
                text = label,
                color = tint,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}

@Composable
private fun GlassAbToggle(
    abMode: AbMode,
    onSelect: (AbMode) -> Unit,
) {
    Surface(
        color = Color.Black.copy(alpha = 0.50f),
        shape = RoundedCornerShape(100.dp),
        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.20f)),
    ) {
        Row(modifier = Modifier.padding(3.dp)) {
            listOf(AbMode.RAW to "RAW", AbMode.MASTERED to "STUDIOFY").forEach { (mode, text) ->
                val selected = abMode == mode
                Surface(
                    color = if (selected) Color.White else Color.Transparent,
                    shape = RoundedCornerShape(100.dp),
                    modifier = Modifier
                        .clip(RoundedCornerShape(100.dp))
                        .clickable { onSelect(mode) },
                ) {
                    Text(
                        text = text,
                        color = if (selected) Color(0xFF09090B) else Color.White.copy(alpha = 0.72f),
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.5.sp,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun GlassInsightChip(text: String) {
    Surface(
        color = Color.Black.copy(alpha = 0.42f),
        shape = RoundedCornerShape(100.dp),
        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.16f)),
    ) {
        Text(
            text = text,
            color = Color.White.copy(alpha = 0.88f),
            fontSize = 10.sp,
            fontFamily = FontFamily.Monospace,
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
        )
    }
}

@Composable
private fun StudiofyHeroButton(
    enabled: Boolean,
    isAnalyzing: Boolean,
    onClick: () -> Unit,
) {
    val c = StudioTheme.colors
    val infinite = rememberInfiniteTransition(label = "shimmer")
    val pulse by infinite.animateFloat(
        initialValue = 0.78f,
        targetValue = 1.0f,
        animationSpec = infiniteRepeatable(
            animation = tween(750, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "pulse",
    )

    val shape = RoundedCornerShape(16.dp)
    val glowModifier = if (enabled || isAnalyzing) {
        Modifier.shadow(
            elevation = 16.dp,
            shape = shape,
            ambientColor = c.accent,
            spotColor = c.accent,
        )
    } else Modifier

    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .fillMaxWidth()
            .height(56.dp)
            .then(glowModifier)
            .clip(shape)
            .background(
                brush = if (enabled || isAnalyzing) {
                    Brush.linearGradient(listOf(c.accent, c.accentDeep))
                } else {
                    Brush.linearGradient(listOf(c.bgCard, c.bgCard))
                }
            )
            .border(
                width = 1.dp,
                color = if (enabled || isAnalyzing) c.accentBright.copy(alpha = 0.55f) else c.borderSub,
                shape = shape,
            )
            .alpha(if (isAnalyzing) pulse else 1f)
            .clickable(enabled = enabled, onClick = onClick),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            MagicWandIcon(
                color = if (enabled || isAnalyzing) c.onAccent else c.textMuted,
                modifier = Modifier.size(19.dp),
            )
            Spacer(Modifier.width(10.dp))
            Text(
                text = if (isAnalyzing) "Studiofying Your Cover…" else "Studiofy My Cover",
                fontSize = 16.sp,
                fontWeight = FontWeight.ExtraBold,
                color = if (enabled || isAnalyzing) c.onAccent else c.textMuted,
                letterSpacing = (-0.2).sp,
            )
        }
    }
}

@Composable
private fun PresetHardwareCard(
    preset: TonePreset,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val c = StudioTheme.colors
    val borderColor by animateColorAsState(
        if (selected) c.accentBright else c.borderSub,
        label = "presetBorder",
    )
    val bgColor by animateColorAsState(
        if (selected) c.accent.copy(alpha = 0.10f) else c.bgCard,
        label = "presetBg",
    )

    Surface(
        color = bgColor,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(if (selected) 1.5.dp else 1.dp, borderColor),
        modifier = modifier
            .innerTopHighlight(16.dp, c.topHighlight)
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick),
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                PresetIcon(
                    preset = preset,
                    color = if (selected) c.accentBright else c.textSec,
                    modifier = Modifier.size(18.dp),
                )
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(if (selected) c.accentBright else c.trackInactive)
                )
            }
            Spacer(Modifier.height(10.dp))
            Text(
                text = preset.label,
                color = if (selected) c.textPri else c.textPri.copy(alpha = 0.9f),
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = preset.subtitle,
                color = if (selected) c.accentBright.copy(alpha = 0.85f) else c.textMuted,
                fontSize = 11.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun SyncedVideoPlayer(
    uri: Uri,
    isPlaying: Boolean,
    seekVersion: Int,
    seekFraction: Float,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val playerState = remember { mutableStateOf<MediaPlayer?>(null) }
    val preparedState = remember { mutableStateOf(false) }

    DisposableEffect(uri) {
        onDispose {
            runCatching { playerState.value?.release() }
            playerState.value = null
            preparedState.value = false
        }
    }

    LaunchedEffect(isPlaying, preparedState.value) {
        val mp = playerState.value ?: return@LaunchedEffect
        if (!preparedState.value) return@LaunchedEffect
        if (isPlaying) {
            if (!mp.isPlaying) {
                runCatching { mp.start() }
            }
        } else {
            if (mp.isPlaying) {
                runCatching { mp.pause() }
            }
        }
    }

    LaunchedEffect(seekVersion) {
        if (seekVersion == 0) return@LaunchedEffect
        val mp = playerState.value ?: return@LaunchedEffect
        if (preparedState.value && mp.duration > 0) {
            val targetMs = (seekFraction.coerceIn(0f, 1f) * mp.duration).toLong()
            runCatching {
                if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                    mp.seekTo(targetMs, MediaPlayer.SEEK_CLOSEST_SYNC)
                } else {
                    mp.seekTo(targetMs.toInt())
                }
            }
        }
    }

    val currentIsPlaying by rememberUpdatedState(isPlaying)
    val currentSeekFraction by rememberUpdatedState(seekFraction)
    var videoWidth by remember { mutableIntStateOf(0) }
    var videoHeight by remember { mutableIntStateOf(0) }

    fun updateCenterCropMatrix(tv: TextureView, viewW: Int, viewH: Int, vidW: Int, vidH: Int) {
        if (viewW <= 0 || viewH <= 0 || vidW <= 0 || vidH <= 0) return
        val viewRatio = viewW.toFloat() / viewH.toFloat()
        val videoRatio = vidW.toFloat() / vidH.toFloat()
        val scaleX: Float
        val scaleY: Float
        if (videoRatio > viewRatio) {
            scaleX = videoRatio / viewRatio
            scaleY = 1f
        } else {
            scaleX = 1f
            scaleY = viewRatio / videoRatio
        }
        val matrix = Matrix()
        matrix.setScale(scaleX, scaleY, viewW / 2f, viewH / 2f)
        tv.setTransform(matrix)
    }

    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            TextureView(ctx).apply {
                val tv = this
                surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                    override fun onSurfaceTextureAvailable(st: SurfaceTexture, w: Int, h: Int) {
                        runCatching {
                            val mp = MediaPlayer().apply {
                                setDataSource(context, uri)
                                setSurface(Surface(st))
                                setVolume(0f, 0f)
                                setOnVideoSizeChangedListener { _, vw, vh ->
                                    videoWidth = vw
                                    videoHeight = vh
                                    updateCenterCropMatrix(tv, tv.width, tv.height, vw, vh)
                                }
                                setOnPreparedListener { readyMp ->
                                    videoWidth = readyMp.videoWidth
                                    videoHeight = readyMp.videoHeight
                                    updateCenterCropMatrix(tv, tv.width, tv.height, readyMp.videoWidth, readyMp.videoHeight)
                                    if (readyMp.duration > 0 && currentSeekFraction > 0.01f) {
                                        val targetMs = (currentSeekFraction.coerceIn(0f, 1f) * readyMp.duration).toLong()
                                        runCatching {
                                            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                                                readyMp.seekTo(targetMs, MediaPlayer.SEEK_CLOSEST_SYNC)
                                            } else {
                                                readyMp.seekTo(targetMs.toInt())
                                            }
                                        }
                                    }
                                    preparedState.value = true
                                    if (currentIsPlaying) {
                                        runCatching { readyMp.start() }
                                    }
                                }
                                prepareAsync()
                            }
                            playerState.value = mp
                        }
                    }
                    override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, w: Int, h: Int) {
                        updateCenterCropMatrix(tv, w, h, videoWidth, videoHeight)
                    }
                    override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
                        runCatching { playerState.value?.release() }
                        playerState.value = null
                        preparedState.value = false
                        return true
                    }
                    override fun onSurfaceTextureUpdated(st: SurfaceTexture) {}
                }
            }
        },
    )
}

@Composable
private fun AbToggleBar(abMode: AbMode, onSelect: (AbMode) -> Unit) {
    val c = StudioTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(100.dp))
            .background(c.bgDark)
            .border(1.dp, c.borderSub, RoundedCornerShape(100.dp))
            .padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        AbSegmentButton(
            label = "RAW",
            selected = abMode == AbMode.RAW,
            activeColor = c.trackInactive,
            isMint = false,
            modifier = Modifier.weight(1f),
            onClick = { onSelect(AbMode.RAW) },
        )
        AbSegmentButton(
            label = "STUDIOFY",
            selected = abMode == AbMode.MASTERED,
            activeColor = c.accent,
            isMint = true,
            modifier = Modifier.weight(1f),
            onClick = { onSelect(AbMode.MASTERED) },
        )
    }
}

@Composable
private fun AbSegmentButton(
    label: String,
    selected: Boolean,
    activeColor: Color,
    isMint: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val c = StudioTheme.colors
    val bg by animateColorAsState(if (selected) activeColor else Color.Transparent, label = "abBg")
    val txtColor = when {
        selected && isMint -> c.onAccent
        selected -> c.textPri
        else -> c.textMuted
    }

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .clip(RoundedCornerShape(100.dp))
            .background(bg)
            .clickable(onClick = onClick)
            .padding(vertical = 8.dp),
    ) {
        Text(
            text = label,
            color = txtColor,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 1.sp,
        )
    }
}

@Composable
private fun WaveformSeekBar(
    bars: List<Float>,
    progress: Float,
    activeColor: Color,
    inactiveColor: Color,
    onSeek: (Float) -> Unit,
) {
    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(38.dp)
            .pointerInput(bars) {
                detectTapGestures { offset ->
                    val frac = (offset.x / size.width).coerceIn(0f, 1f)
                    onSeek(frac)
                }
            }
    ) {
        val count = bars.size
        if (count == 0) return@Canvas
        val slotW = size.width / count
        val barW = slotW * 0.56f
        val maxH = size.height

        bars.forEachIndexed { idx, amp ->
            val barFrac = (idx + 0.5f) / count
            val color = if (barFrac <= progress) activeColor else inactiveColor
            val h = (amp * maxH).coerceAtLeast(4f)
            val x = idx * slotW + (slotW - barW) * 0.5f
            val y = (maxH - h) * 0.5f
            drawRoundRect(
                color = color,
                topLeft = Offset(x, y),
                size = Size(barW, h),
                cornerRadius = CornerRadius(barW * 0.5f, barW * 0.5f),
            )
        }
    }
}

// ── Custom Lightweight Vector Icons (Canvas) ─────────────────────────────────

@Composable
private fun StudioMicWaveIcon(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val heights = listOf(0.32f, 0.65f, 0.95f, 0.65f, 0.32f)
        val slotW = w / heights.size
        val barW = slotW * 0.48f
        heights.forEachIndexed { i, amp ->
            val bh = h * amp
            val x = i * slotW + (slotW - barW) * 0.5f
            val y = (h - bh) * 0.5f
            drawRoundRect(
                color = color,
                topLeft = Offset(x, y),
                size = Size(barW, bh),
                cornerRadius = CornerRadius(barW * 0.5f, barW * 0.5f),
            )
        }
    }
}

@Composable
private fun MagicWandIcon(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val stroke = w * 0.14f
        drawLine(
            color = color,
            start = Offset(w * 0.14f, h * 0.86f),
            end = Offset(w * 0.72f, h * 0.28f),
            strokeWidth = stroke,
            cap = StrokeCap.Round,
        )
        val cx = w * 0.76f
        val cy = h * 0.24f
        val r = w * 0.18f
        drawLine(color = color, start = Offset(cx - r, cy), end = Offset(cx + r, cy), strokeWidth = stroke * 0.75f, cap = StrokeCap.Round)
        drawLine(color = color, start = Offset(cx, cy - r), end = Offset(cx, cy + r), strokeWidth = stroke * 0.75f, cap = StrokeCap.Round)
        drawCircle(color = color, radius = w * 0.06f, center = Offset(w * 0.34f, h * 0.22f))
        drawCircle(color = color, radius = w * 0.05f, center = Offset(w * 0.84f, h * 0.62f))
    }
}

@Composable
private fun PresetIcon(preset: TonePreset, color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val sw = w * 0.12f
        when (preset) {
            TonePreset.NATURAL -> {
                // Smooth sine wave
                drawArc(color = color, startAngle = 180f, sweepAngle = 180f, useCenter = false, topLeft = Offset(w * 0.1f, h * 0.25f), size = Size(w * 0.4f, h * 0.5f), style = Stroke(sw, cap = StrokeCap.Round))
                drawArc(color = color, startAngle = 0f, sweepAngle = 180f, useCenter = false, topLeft = Offset(w * 0.5f, h * 0.25f), size = Size(w * 0.4f, h * 0.5f), style = Stroke(sw, cap = StrokeCap.Round))
            }
            TonePreset.WARM -> {
                // Warm analog sun / tube glow
                drawCircle(color = color, radius = w * 0.24f, style = Stroke(sw))
                drawCircle(color = color, radius = w * 0.09f)
            }
            TonePreset.CRISP -> {
                // Crisp 4-point sparkle
                drawLine(color = color, start = Offset(w * 0.5f, h * 0.1f), end = Offset(w * 0.5f, h * 0.9f), strokeWidth = sw, cap = StrokeCap.Round)
                drawLine(color = color, start = Offset(w * 0.1f, h * 0.5f), end = Offset(w * 0.9f, h * 0.5f), strokeWidth = sw, cap = StrokeCap.Round)
            }
            TonePreset.STUDIO -> {
                // 3 studio meter bars
                drawLine(color = color, start = Offset(w * 0.22f, h * 0.85f), end = Offset(w * 0.22f, h * 0.35f), strokeWidth = sw * 1.2f, cap = StrokeCap.Round)
                drawLine(color = color, start = Offset(w * 0.50f, h * 0.85f), end = Offset(w * 0.50f, h * 0.15f), strokeWidth = sw * 1.2f, cap = StrokeCap.Round)
                drawLine(color = color, start = Offset(w * 0.78f, h * 0.85f), end = Offset(w * 0.78f, h * 0.45f), strokeWidth = sw * 1.2f, cap = StrokeCap.Round)
            }
        }
    }
}

@Composable
private fun FaderSlidersIcon(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val sw = w * 0.11f
        drawLine(color = color, start = Offset(w * 0.1f, h * 0.3f), end = Offset(w * 0.9f, h * 0.3f), strokeWidth = sw, cap = StrokeCap.Round)
        drawCircle(color = color, radius = w * 0.12f, center = Offset(w * 0.35f, h * 0.3f))
        drawLine(color = color, start = Offset(w * 0.1f, h * 0.7f), end = Offset(w * 0.9f, h * 0.7f), strokeWidth = sw, cap = StrokeCap.Round)
        drawCircle(color = color, radius = w * 0.12f, center = Offset(w * 0.68f, h * 0.7f))
    }
}

@Composable
private fun SaveIcon(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val sw = w * 0.12f
        drawLine(color = color, start = Offset(w * 0.5f, h * 0.15f), end = Offset(w * 0.5f, h * 0.68f), strokeWidth = sw, cap = StrokeCap.Round)
        drawLine(color = color, start = Offset(w * 0.3f, h * 0.48f), end = Offset(w * 0.5f, h * 0.70f), strokeWidth = sw, cap = StrokeCap.Round)
        drawLine(color = color, start = Offset(w * 0.7f, h * 0.48f), end = Offset(w * 0.5f, h * 0.70f), strokeWidth = sw, cap = StrokeCap.Round)
        drawLine(color = color, start = Offset(w * 0.18f, h * 0.86f), end = Offset(w * 0.82f, h * 0.86f), strokeWidth = sw, cap = StrokeCap.Round)
    }
}

@Composable
private fun ShareIcon(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val sw = w * 0.11f
        val r = w * 0.13f
        val pLeft = Offset(w * 0.22f, h * 0.50f)
        val pTop = Offset(w * 0.76f, h * 0.22f)
        val pBot = Offset(w * 0.76f, h * 0.78f)
        drawLine(color = color, start = pLeft, end = pTop, strokeWidth = sw, cap = StrokeCap.Round)
        drawLine(color = color, start = pLeft, end = pBot, strokeWidth = sw, cap = StrokeCap.Round)
        drawCircle(color = color, radius = r, center = pLeft)
        drawCircle(color = color, radius = r, center = pTop)
        drawCircle(color = color, radius = r, center = pBot)
    }
}

@Composable
private fun InsightChip(text: String) {
    val c = StudioTheme.colors
    Surface(
        color = c.bgCard,
        shape = RoundedCornerShape(100.dp),
        border = BorderStroke(1.dp, c.accent.copy(alpha = 0.28f)),
    ) {
        Text(
            text = text,
            color = c.accentBright,
            fontSize = 11.sp,
            fontFamily = FontFamily.Monospace,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
        )
    }
}

@Composable
private fun ToneSlider(
    label: String,
    subtitle: String,
    value: Float,
    onValueChange: (Float) -> Unit,
    onValueChangeFinished: () -> Unit,
) {
    val c = StudioTheme.colors
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column {
                Text(label, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                Text(subtitle, color = Color.White.copy(alpha = 0.58f), fontSize = 10.sp)
            }
            Text(
                text = "${value.toInt()}%",
                color = Color.White,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.Monospace,
            )
        }
        Slider(
            value = value,
            onValueChange = onValueChange,
            onValueChangeFinished = onValueChangeFinished,
            valueRange = 0f..100f,
            colors = SliderDefaults.colors(
                thumbColor = Color.White,
                activeTrackColor = Color.White,
                inactiveTrackColor = Color.White.copy(alpha = 0.22f),
            ),
        )
    }
}
