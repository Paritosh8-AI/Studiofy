package com.studiochain.acoustic

import android.content.Intent
import android.graphics.SurfaceTexture
import android.media.MediaPlayer
import android.net.Uri
import android.os.Bundle
import android.view.Surface
import android.view.TextureView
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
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
            Text(
                text = if (isStudiofied) "STUDIOFY" else "RAW AUDIO",
                color = if (isStudiofied) c.accentBright else c.textMuted,
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 3.sp,
            )
        }
    }
}

@Composable
fun StudiofyScreen(vm: MainViewModel = viewModel()) {
    val c = StudioTheme.colors
    val ui by vm.ui.collectAsState()
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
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

    Box(modifier = Modifier.fillMaxSize()) {
        Scaffold(
            containerColor = c.bgDark,
            topBar = {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(c.bgDark)
                        .statusBarsPadding()
                        .padding(horizontal = 20.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = "Studiofy",
                            color = c.textPri,
                            fontSize = 22.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = (-0.5).sp,
                        )
                        Spacer(Modifier.width(10.dp))
                        Surface(
                            color = c.bgCard,
                            shape = RoundedCornerShape(8.dp),
                            border = BorderStroke(1.dp, c.accent.copy(alpha = 0.3f)),
                        ) {
                            Text(
                                text = "PRO STUDIO",
                                color = c.accentBright,
                                fontSize = 9.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 1.sp,
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
                            )
                        }
                    }

                    // Compact ⓘ About Button
                    Surface(
                        color = c.bgCard,
                        shape = CircleShape,
                        border = BorderStroke(1.dp, c.borderSub),
                        modifier = Modifier
                            .size(32.dp)
                            .clip(CircleShape)
                            .clickable { showAboutModal = true },
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text(
                                text = "i",
                                color = c.textSec,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                fontFamily = FontFamily.Serif,
                            )
                        }
                    }
                }
            },
            bottomBar = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(c.bgPanel)
                        .navigationBarsPadding()
                ) {
                    // Hairline top divider
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(1.dp)
                            .background(c.borderSub)
                    )
                    if (ui.isExporting || (ui.progress > 0f && ui.progress < 1f)) {
                        LinearProgressIndicator(
                            progress = { ui.progress },
                            color = c.accentBright,
                            trackColor = c.bgCard,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(3.dp),
                        )
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        val canExport = ui.selectedUri != null && !ui.isExporting && !ui.isAnalyzing
                        Button(
                            onClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                vm.masterAndExport()
                            },
                            enabled = canExport,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = c.bgCard,
                                contentColor = c.textPri,
                                disabledContainerColor = c.bgCard.copy(alpha = 0.5f),
                                disabledContentColor = c.textMuted,
                            ),
                            border = BorderStroke(1.dp, if (canExport) c.borderSub else Color.White.copy(alpha = 0.04f)),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(50.dp),
                        ) {
                            SaveIcon(
                                color = if (canExport) c.textPri else c.textMuted,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = if (ui.isExporting) "Saving…" else "Save Video",
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }

                        Button(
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
                            enabled = canExport,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = c.accent,
                                contentColor = c.onAccent,
                                disabledContainerColor = c.accent.copy(alpha = 0.22f),
                                disabledContentColor = c.textMuted,
                            ),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .weight(1.1f)
                                .height(50.dp),
                        ) {
                            ShareIcon(
                                color = if (canExport) c.onAccent else c.textMuted,
                                modifier = Modifier.size(15.dp),
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = "Share to Reels",
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }
                }
            },
        ) { padding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                // ── 1. Hero Media Stage ───────────────────────────────────────
                Surface(
                    color = c.bgCard,
                    shape = RoundedCornerShape(20.dp),
                    border = BorderStroke(
                        1.dp,
                        if (ui.selectedUri != null) c.accent.copy(alpha = 0.28f) else c.borderSub,
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .innerTopHighlight(20.dp, c.topHighlight),
                ) {
                    if (ui.selectedUri == null) {
                        // Unified Interactive Upload Card
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { openMediaPicker() }
                                .padding(vertical = 28.dp, horizontal = 20.dp),
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .size(64.dp)
                                    .shadow(
                                        elevation = 18.dp,
                                        shape = CircleShape,
                                        ambientColor = c.accent,
                                        spotColor = c.accent,
                                    )
                                    .clip(CircleShape)
                                    .background(
                                        Brush.radialGradient(
                                            listOf(c.accent.copy(alpha = 0.22f), c.bgDark)
                                        )
                                    )
                                    .border(1.dp, c.accent.copy(alpha = 0.45f), CircleShape),
                            ) {
                                StudioMicWaveIcon(
                                    color = c.accentBright,
                                    modifier = Modifier.size(30.dp),
                                )
                            }
                            Spacer(Modifier.height(16.dp))
                            Text(
                                text = "Drop or Tap to Import Cover",
                                color = c.textPri,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = "MP4  ·  MOV  ·  WAV  ·  M4A",
                                color = c.textMuted,
                                fontSize = 11.sp,
                                fontFamily = FontFamily.Monospace,
                                letterSpacing = 1.sp,
                            )
                        }
                    } else {
                        // Selected Media Stage: 9:16 video + waveform scrubber + RAW | STUDIOFY switch
                        Column(modifier = Modifier.padding(14.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(14.dp),
                            ) {
                                // 9:16 miniature synced video player
                                Box(
                                    modifier = Modifier
                                        .width(96.dp)
                                        .height(170.dp)
                                        .clip(RoundedCornerShape(14.dp))
                                        .background(Color.Black)
                                        .border(1.dp, c.borderSub, RoundedCornerShape(14.dp)),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    if (ui.videoThumbnail != null) {
                                        Image(
                                            bitmap = ui.videoThumbnail!!.asImageBitmap(),
                                            contentDescription = "Cover thumbnail",
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.fillMaxSize(),
                                        )
                                    }
                                    if (ui.hasVideoTrack && !ui.isFullscreenVideo) {
                                        SyncedVideoPlayer(
                                            uri = ui.selectedUri!!,
                                            isPlaying = ui.isPlayingPreview,
                                            seekVersion = ui.seekVersion,
                                            seekFraction = ui.previewPlaybackProgress,
                                            modifier = Modifier.fillMaxSize(),
                                        )
                                    } else if (ui.videoThumbnail == null) {
                                        StudioMicWaveIcon(
                                            color = c.accent.copy(alpha = 0.6f),
                                            modifier = Modifier.size(28.dp),
                                        )
                                    }

                                    if (ui.hasVideoTrack) {
                                        Surface(
                                            color = Color.Black.copy(alpha = 0.68f),
                                            shape = RoundedCornerShape(8.dp),
                                            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.18f)),
                                            modifier = Modifier
                                                .align(Alignment.TopEnd)
                                                .padding(6.dp)
                                                .clickable { vm.setFullscreenVideo(true) },
                                        ) {
                                            Text(
                                                text = "⛶",
                                                color = Color.White,
                                                fontSize = 12.sp,
                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                            )
                                        }
                                    }
                                }

                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Text(
                                        text = ui.fileName,
                                        color = c.textPri,
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = ui.statusText,
                                        color = c.accentBright,
                                        fontSize = 11.sp,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    OutlinedButton(
                                        onClick = { openMediaPicker() },
                                        border = BorderStroke(1.dp, c.borderSub),
                                        shape = RoundedCornerShape(10.dp),
                                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                                    ) {
                                        Text("Replace File", color = c.textSec, fontSize = 11.sp)
                                    }
                                }
                            }

                            if (ui.waveformBars.isNotEmpty()) {
                                Spacer(Modifier.height(14.dp))
                                // Interactive Waveform Scrubber + Compact Play/Stop button
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Surface(
                                        color = if (ui.isPlayingPreview) c.accent else c.bgDark,
                                        shape = CircleShape,
                                        border = BorderStroke(1.dp, if (ui.isPlayingPreview) c.accent else c.borderSub),
                                        modifier = Modifier
                                            .size(38.dp)
                                            .clip(CircleShape)
                                            .clickable {
                                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                if (ui.isPlayingPreview) vm.stopPreview() else vm.renderAndPlayPreview()
                                            },
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Text(
                                                text = if (ui.isPlayingPreview) "■" else "▶",
                                                color = if (ui.isPlayingPreview) c.onAccent else c.textPri,
                                                fontSize = 13.sp,
                                                fontWeight = FontWeight.Bold,
                                            )
                                        }
                                    }

                                    Box(modifier = Modifier.weight(1f)) {
                                        WaveformSeekBar(
                                            bars = ui.waveformBars,
                                            progress = ui.previewPlaybackProgress,
                                            activeColor = if (ui.abMode == AbMode.MASTERED) c.accentBright else c.textSec,
                                            inactiveColor = c.trackInactive,
                                            onSeek = vm::seekPreview,
                                        )
                                    }
                                }

                                Spacer(Modifier.height(12.dp))
                                // Sleek compact RAW | STUDIOFY pill switch right below waveform
                                AbToggleBar(
                                    abMode = ui.abMode,
                                    onSelect = {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        vm.setAbMode(it)
                                    },
                                )
                            }
                        }
                    }
                }

                // ── 2. Hero Primary CTA: "Studiofy My Cover" ──────────────────
                StudiofyHeroButton(
                    enabled = ui.selectedUri != null && !ui.isAnalyzing && !ui.isExporting,
                    isAnalyzing = ui.isAnalyzing,
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        vm.studiofyCover()
                    },
                )

                ui.autoProfile?.let { prof ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        InsightChip(if (prof.transientDensity > 0.6f) "Percussive" else "Smooth")
                        InsightChip("Box ${prof.deboxFreqHz.toInt()} Hz")
                        InsightChip("Warmth ${if (prof.warmthDb >= 0) "+" else ""}${"%.1f".format(prof.warmthDb)} dB")
                        InsightChip("HPF ${prof.highpassHz.toInt()} Hz")
                        if (prof.addStereoWidth) InsightChip("Stereo Widen")
                    }
                }

                // ── 3. Preset Selector 2×2 Hardware Grid ──────────────────────
                Text(
                    text = "SOUND PRESETS",
                    color = c.textMuted,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.4.sp,
                )
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    val presets = TonePreset.entries
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        PresetHardwareCard(
                            preset = presets[0],
                            selected = ui.activePreset == presets[0],
                            modifier = Modifier.weight(1f),
                            onClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                vm.applyPreset(presets[0])
                            },
                        )
                        PresetHardwareCard(
                            preset = presets[1],
                            selected = ui.activePreset == presets[1],
                            modifier = Modifier.weight(1f),
                            onClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                vm.applyPreset(presets[1])
                            },
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        PresetHardwareCard(
                            preset = presets[2],
                            selected = ui.activePreset == presets[2],
                            modifier = Modifier.weight(1f),
                            onClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                vm.applyPreset(presets[2])
                            },
                        )
                        PresetHardwareCard(
                            preset = presets[3],
                            selected = ui.activePreset == presets[3],
                            modifier = Modifier.weight(1f),
                            onClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                vm.applyPreset(presets[3])
                            },
                        )
                    }
                }

                // ── 4. Glassmorphic Fine-Tune Mix Drawer ──────────────────────
                Surface(
                    color = c.bgCard,
                    shape = RoundedCornerShape(16.dp),
                    border = BorderStroke(1.dp, c.borderSub),
                    modifier = Modifier
                        .fillMaxWidth()
                        .innerTopHighlight(16.dp, c.topHighlight),
                ) {
                    Column {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { vm.toggleFineTune() }
                                .padding(horizontal = 16.dp, vertical = 15.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                FaderSlidersIcon(color = c.accentBright, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(10.dp))
                                Text(
                                    text = "Fine-Tune Mix",
                                    color = c.textPri,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }
                            Text(
                                text = if (ui.fineTuneExpanded) "▲" else "▾",
                                color = c.accentBright,
                                fontSize = 13.sp,
                            )
                        }

                        AnimatedVisibility(
                            visible = ui.fineTuneExpanded,
                            enter = expandVertically(),
                            exit = shrinkVertically(),
                        ) {
                            Column(
                                modifier = Modifier
                                    .padding(horizontal = 16.dp)
                                    .padding(bottom = 14.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(1.dp)
                                        .background(c.borderSub)
                                )
                                Spacer(Modifier.height(12.dp))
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
                                            checkedColor = c.accent,
                                            checkmarkColor = c.onAccent,
                                            uncheckedColor = c.textMuted,
                                        ),
                                    )
                                    Text("Also save 48 kHz .wav audio", color = c.textSec, fontSize = 12.sp)
                                }
                            }
                        }
                    }
                }
            }
        }

        // ── Smooth Fullscreen 9:16 Video Overlay ──────────────────────────────
        AnimatedVisibility(
            visible = ui.isFullscreenVideo && ui.selectedUri != null,
            enter = fadeIn(animationSpec = tween(180)),
            exit = fadeOut(animationSpec = tween(180)),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black)
                    .statusBarsPadding()
                    .navigationBarsPadding(),
            ) {
                if (ui.videoThumbnail != null) {
                    Image(
                        bitmap = ui.videoThumbnail!!.asImageBitmap(),
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(9f / 16f)
                            .align(Alignment.Center),
                    )
                }
                SyncedVideoPlayer(
                    uri = ui.selectedUri!!,
                    isPlaying = ui.isPlayingPreview,
                    seekVersion = ui.seekVersion,
                    seekFraction = ui.previewPlaybackProgress,
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(9f / 16f)
                        .align(Alignment.Center),
                )

                Surface(
                    color = Color.Black.copy(alpha = 0.65f),
                    shape = CircleShape,
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.25f)),
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(16.dp)
                        .clickable { vm.setFullscreenVideo(false) },
                ) {
                    Text(
                        text = "✕",
                        color = Color.White,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 13.dp, vertical = 8.dp),
                    )
                }

                Column(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .background(
                            Brush.verticalGradient(
                                listOf(Color.Transparent, Color.Black.copy(alpha = 0.90f))
                            )
                        )
                        .padding(16.dp),
                ) {
                    AbToggleBar(
                        abMode = ui.abMode,
                        onSelect = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            vm.setAbMode(it)
                        },
                    )
                    if (ui.waveformBars.isNotEmpty()) {
                        Spacer(Modifier.height(10.dp))
                        WaveformSeekBar(
                            bars = ui.waveformBars,
                            progress = ui.previewPlaybackProgress,
                            activeColor = if (ui.abMode == AbMode.MASTERED) c.accentBright else c.textSec,
                            inactiveColor = c.trackInactive,
                            onSeek = vm::seekPreview,
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Button(
                            onClick = { vm.renderAndPlayPreview() },
                            colors = ButtonDefaults.buttonColors(containerColor = c.accent, contentColor = c.onAccent),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.weight(1f),
                        ) {
                            Text(
                                text = if (ui.isPlayingPreview) "↻ Restart" else "▶ Play",
                                fontWeight = FontWeight.Bold,
                            )
                        }
                        if (ui.isPlayingPreview) {
                            Button(
                                onClick = { vm.stopPreview() },
                                colors = ButtonDefaults.buttonColors(containerColor = c.danger),
                                shape = RoundedCornerShape(12.dp),
                            ) {
                                Text("■ Stop", fontWeight = FontWeight.Bold)
                            }
                        }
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
                        Text("Studiofy", fontWeight = FontWeight.Bold, fontSize = 20.sp)
                        Spacer(Modifier.width(8.dp))
                        Text("v1.0", color = c.accentBright, fontSize = 12.sp, fontFamily = FontFamily.Monospace)
                    }
                },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            text = "Real-time adaptive acoustic & vocal studio mastering on your phone — zero cloud uploads, -14 LUFS ready.",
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

    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            TextureView(ctx).apply {
                surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                    override fun onSurfaceTextureAvailable(st: SurfaceTexture, w: Int, h: Int) {
                        runCatching {
                            val mp = MediaPlayer().apply {
                                setDataSource(context, uri)
                                setSurface(Surface(st))
                                setVolume(0f, 0f)
                                setOnPreparedListener { readyMp ->
                                    runCatching {
                                        readyMp.setVideoScalingMode(MediaPlayer.VIDEO_SCALING_MODE_SCALE_TO_FIT_WITH_CROPPING)
                                    }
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
                    override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, w: Int, h: Int) {}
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
        val sw = w * 0.12f
        drawLine(color = color, start = Offset(w * 0.5f, h * 0.65f), end = Offset(w * 0.5f, h * 0.16f), strokeWidth = sw, cap = StrokeCap.Round)
        drawLine(color = color, start = Offset(w * 0.3f, h * 0.36f), end = Offset(w * 0.5f, h * 0.14f), strokeWidth = sw, cap = StrokeCap.Round)
        drawLine(color = color, start = Offset(w * 0.7f, h * 0.36f), end = Offset(w * 0.5f, h * 0.14f), strokeWidth = sw, cap = StrokeCap.Round)
        drawLine(color = color, start = Offset(w * 0.2f, h * 0.86f), end = Offset(w * 0.8f, h * 0.86f), strokeWidth = sw, cap = StrokeCap.Round)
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
                Text(label, color = c.textPri, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                Text(subtitle, color = c.textMuted, fontSize = 10.sp)
            }
            Text(
                text = "${value.toInt()}%",
                color = c.accentBright,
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
                thumbColor = c.accentBright,
                activeTrackColor = c.accent,
                inactiveTrackColor = c.trackInactive,
            ),
        )
    }
}
