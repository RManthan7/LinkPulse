package com.linkpulse.app.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ArrowBack
import androidx.compose.material.icons.outlined.FlashlightOff
import androidx.compose.material.icons.outlined.FlashlightOn
import androidx.compose.material.icons.outlined.QrCodeScanner
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.common.InputImage
import com.linkpulse.app.data.LinkPulseUiState
import com.linkpulse.app.theme.LinkPulseColors
import java.util.concurrent.Executors

@androidx.annotation.OptIn(androidx.camera.core.ExperimentalGetImage::class)
@Composable
fun ScanQrScreen(
    state: LinkPulseUiState,
    onBackToHub: () -> Unit,
    onToggleFlash: (Boolean) -> Unit,
    onManualPair: (host: String, pin: String) -> Unit,
    onQrDetected: (String) -> Unit,
    onUsbFallback: () -> Unit,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var showManualBox by remember { mutableStateOf(false) }
    var hostInput by remember(state.discoveredPc?.host) { mutableStateOf(state.discoveredPc?.host.orEmpty()) }
    var pinInput by remember { mutableStateOf("") }
    var cameraRef by remember { mutableStateOf<Camera?>(null) }

    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        )
    }

    val permLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted -> hasCameraPermission = granted }

    DisposableEffect(cameraRef, state.flashEnabled) {
        cameraRef?.cameraControl?.enableTorch(state.flashEnabled)
        onDispose {}
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .animateContentSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .background(LinkPulseColors.SurfaceContainerLow)
                    .border(1.dp, LinkPulseColors.OutlineVariant, CircleShape)
                    .clickable(onClick = onBackToHub),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Outlined.ArrowBack,
                    contentDescription = "Back",
                    tint = LinkPulseColors.OnSurface,
                    modifier = Modifier.size(18.dp)
                )
            }

            Text(
                "Scan PC QR Code",
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold,
                color = LinkPulseColors.OnSurface
            )

            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .background(
                        if (state.flashEnabled) LinkPulseColors.Primary
                        else LinkPulseColors.SurfaceContainerLow
                    )
                    .border(
                        1.dp,
                        if (state.flashEnabled) LinkPulseColors.Primary else LinkPulseColors.OutlineVariant,
                        CircleShape
                    )
                    .clickable { onToggleFlash(!state.flashEnabled) },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = if (state.flashEnabled) Icons.Outlined.FlashlightOn else Icons.Outlined.FlashlightOff,
                    contentDescription = "Toggle flashlight",
                    tint = if (state.flashEnabled) LinkPulseColors.OnPrimary else LinkPulseColors.OnSurfaceVariant,
                    modifier = Modifier.size(18.dp)
                )
            }
        }

        // CameraX QR Viewfinder
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(230.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(LinkPulseColors.SurfaceContainerLowest)
                    .border(2.dp, LinkPulseColors.Primary, RoundedCornerShape(16.dp)),
                contentAlignment = Alignment.Center
            ) {
                if (hasCameraPermission) {
                    AndroidView(
                        modifier = Modifier.fillMaxSize(),
                        factory = { ctx ->
                            val previewView = PreviewView(ctx)
                            val executor = Executors.newSingleThreadExecutor()
                            val scanner = BarcodeScanning.getClient()
                            val providerFuture = ProcessCameraProvider.getInstance(ctx)
                            providerFuture.addListener({
                                val provider = providerFuture.get()
                                val preview = Preview.Builder().build().also {
                                    it.setSurfaceProvider(previewView.surfaceProvider)
                                }
                                val analysis = ImageAnalysis.Builder()
                                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                                    .build()
                                    .also { ia ->
                                        ia.setAnalyzer(executor) { imageProxy ->
                                            val mediaImage = imageProxy.image
                                            if (mediaImage != null) {
                                                val img = InputImage.fromMediaImage(
                                                    mediaImage,
                                                    imageProxy.imageInfo.rotationDegrees
                                                )
                                                scanner.process(img)
                                                    .addOnSuccessListener { barcodes ->
                                                        barcodes.firstOrNull()?.rawValue?.let { raw ->
                                                            onQrDetected(raw)
                                                        }
                                                    }
                                                    .addOnCompleteListener { imageProxy.close() }
                                            } else {
                                                imageProxy.close()
                                            }
                                        }
                                    }
                                runCatching {
                                    provider.unbindAll()
                                    cameraRef = provider.bindToLifecycle(
                                        lifecycleOwner,
                                        CameraSelector.DEFAULT_BACK_CAMERA,
                                        preview,
                                        analysis
                                    )
                                }
                            }, ContextCompat.getMainExecutor(ctx))
                            previewView
                        }
                    )
                } else {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier
                            .clickable { permLauncher.launch(Manifest.permission.CAMERA) }
                            .padding(16.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.QrCodeScanner,
                            contentDescription = null,
                            tint = LinkPulseColors.OnSurfaceVariant.copy(alpha = 0.6f),
                            modifier = Modifier.size(44.dp)
                        )
                        Text(
                            text = "Tap to enable CameraX QR",
                            fontSize = 12.sp,
                            fontFamily = FontFamily.Monospace,
                            color = LinkPulseColors.Primary
                        )
                    }
                }
            }

            Text(
                text = "Point your camera at the QR code shown in LinkPulse Desktop → Easy Pairing",
                fontSize = 12.sp,
                color = LinkPulseColors.OnSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(horizontal = 24.dp)
            )
        }

        // Manual IP + 6-Digit PIN + USB ADB Fallback Card
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(LinkPulseColors.SurfaceContainerLow)
                .border(1.dp, LinkPulseColors.OutlineVariant, RoundedCornerShape(16.dp))
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(LinkPulseColors.SurfaceContainerHigh)
                    .border(1.dp, LinkPulseColors.OutlineVariant, RoundedCornerShape(12.dp))
                    .clickable { showManualBox = !showManualBox }
                    .padding(vertical = 10.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    "Enter PC IP & 6-digit PIN manually",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    color = LinkPulseColors.OnSurface
                )
            }

            if (showManualBox) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(LinkPulseColors.SurfaceContainer)
                        .border(1.dp, LinkPulseColors.OutlineVariant, RoundedCornerShape(10.dp))
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    BasicTextField(
                        value = hostInput,
                        onValueChange = { hostInput = it },
                        singleLine = true,
                        cursorBrush = SolidColor(LinkPulseColors.Primary),
                        textStyle = TextStyle(
                            color = LinkPulseColors.OnSurface,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 13.sp
                        ),
                        decorationBox = { inner ->
                            if (hostInput.isEmpty()) {
                                Text(
                                    "PC IP (e.g. 192.168.1.x)",
                                    color = LinkPulseColors.OnSurfaceVariant.copy(alpha = 0.5f),
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 12.sp
                                )
                            }
                            inner()
                        },
                        modifier = Modifier.weight(1f)
                    )
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(LinkPulseColors.SurfaceContainer)
                        .border(1.dp, LinkPulseColors.OutlineVariant, RoundedCornerShape(10.dp))
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    BasicTextField(
                        value = pinInput,
                        onValueChange = { if (it.length <= 7) pinInput = it },
                        singleLine = true,
                        cursorBrush = SolidColor(LinkPulseColors.Primary),
                        textStyle = TextStyle(
                            color = LinkPulseColors.OnSurface,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 14.sp
                        ),
                        decorationBox = { inner ->
                            if (pinInput.isEmpty()) {
                                Text(
                                    "6-digit PIN",
                                    color = LinkPulseColors.OnSurfaceVariant.copy(alpha = 0.5f),
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 13.sp
                                )
                            }
                            inner()
                        },
                        modifier = Modifier.weight(1f)
                    )
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(LinkPulseColors.Primary)
                            .clickable { onManualPair(hostInput, pinInput) }
                            .padding(horizontal = 14.dp, vertical = 6.dp)
                    ) {
                        Text(
                            "Pair",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = LinkPulseColors.OnPrimary
                        )
                    }
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .border(1.dp, LinkPulseColors.OutlineVariant, RoundedCornerShape(10.dp))
                    .clickable(onClick = onUsbFallback)
                    .padding(vertical = 8.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "Use USB ADB Cable Fallback",
                    fontSize = 11.sp,
                    fontFamily = FontFamily.Monospace,
                    color = LinkPulseColors.Primary
                )
            }

            state.pairingStatusMessage?.let { msg ->
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = msg,
                    fontSize = 11.sp,
                    fontFamily = FontFamily.Monospace,
                    color = LinkPulseColors.StatusConnected,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}
