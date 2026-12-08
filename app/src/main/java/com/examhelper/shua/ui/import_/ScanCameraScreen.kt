package com.examhelper.shua.ui.import_

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.FlashOff
import androidx.compose.material.icons.filled.FlashOn
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import java.util.concurrent.TimeUnit
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.LocalLifecycleOwner
import coil.compose.AsyncImage
import com.examhelper.shua.data.storage.AppStorage
import com.examhelper.shua.ui.sound.Haptics
import com.examhelper.shua.ui.theme.safeBottomPadding
import com.examhelper.shua.ui.theme.safeTopPadding
import com.examhelper.shua.ui.theme.shuaColors
import kotlinx.coroutines.delay

private enum class CameraLightMode(val label: String) {
    OFF("闪光关"),
    TORCH("补光常亮"),
    FLASH_ON("拍照闪光")
}

@Composable
fun ScanCameraScreen(
    capturedCount: Int,
    lastPreviewModel: Any?,
    onPhotoCaptured: (Uri, String) -> Unit,
    onPickFromGallery: () -> Unit,
    onDone: () -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val extra = shuaColors
    var hasPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasPermission = granted
    }
    LaunchedEffect(Unit) {
        if (!hasPermission) {
            permissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    var lightMode by remember { mutableStateOf(CameraLightMode.OFF) }
    var boundCamera by remember { mutableStateOf<Camera?>(null) }
    var hasFlashUnit by remember { mutableStateOf(true) }
    var focusRing by remember { mutableStateOf<Offset?>(null) }
    var taking by remember { mutableStateOf(false) }
    var shutterFlash by remember { mutableStateOf(false) }
    var cameraError by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(shutterFlash) {
        if (shutterFlash) {
            delay(110)
            shutterFlash = false
        }
    }

    LaunchedEffect(focusRing) {
        if (focusRing != null) {
            delay(900)
            focusRing = null
        }
    }

    val captureResolutionSelector = remember {
        ResolutionSelector.Builder()
            .setAspectRatioStrategy(AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY)
            .setResolutionStrategy(ResolutionStrategy.HIGHEST_AVAILABLE_STRATEGY)
            .build()
    }
    val imageCapture = remember {
        ImageCapture.Builder()
            .setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY)
            .setJpegQuality(95)
            .setResolutionSelector(captureResolutionSelector)
            .build()
    }
    LaunchedEffect(boundCamera, lightMode) {
        val cam = boundCamera
        when (lightMode) {
            CameraLightMode.OFF -> {
                runCatching { cam?.cameraControl?.enableTorch(false) }
                imageCapture.flashMode = ImageCapture.FLASH_MODE_OFF
            }
            CameraLightMode.TORCH -> {
                imageCapture.flashMode = ImageCapture.FLASH_MODE_OFF
                runCatching { cam?.cameraControl?.enableTorch(true) }
            }
            CameraLightMode.FLASH_ON -> {
                runCatching { cam?.cameraControl?.enableTorch(false) }
                imageCapture.flashMode = ImageCapture.FLASH_MODE_ON
            }
        }
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        if (hasPermission) {
            val previewView = remember {
                PreviewView(context).apply {
                    implementationMode = PreviewView.ImplementationMode.COMPATIBLE
                    scaleType = PreviewView.ScaleType.FIT_CENTER
                }
            }
            DisposableEffect(lifecycleOwner) {
                val future = ProcessCameraProvider.getInstance(context)
                val executor = ContextCompat.getMainExecutor(context)
                val listener = Runnable {
                    runCatching {
                        val provider = future.get()
                        val previewSelector = ResolutionSelector.Builder()
                            .setAspectRatioStrategy(AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY)
                            .build()
                        val preview = Preview.Builder()
                            .setResolutionSelector(previewSelector)
                            .build()
                            .also { it.surfaceProvider = previewView.surfaceProvider }
                        provider.unbindAll()
                        val camera = provider.bindToLifecycle(
                            lifecycleOwner,
                            CameraSelector.DEFAULT_BACK_CAMERA,
                            preview,
                            imageCapture
                        )
                        boundCamera = camera
                        hasFlashUnit = camera.cameraInfo.hasFlashUnit()
                    }.onFailure { e ->
                        cameraError = "相机启动失败：${e.message}"
                    }
                }
                future.addListener(listener, executor)
                onDispose {
                    runCatching { boundCamera?.cameraControl?.enableTorch(false) }
                    boundCamera = null
                    runCatching { future.get().unbindAll() }
                }
            }

            Box(
                Modifier
                    .fillMaxSize()
                    .pointerInput(boundCamera, previewView) {
                        detectTapGestures { offset ->
                            focusRing = offset
                            val pt = previewView.meteringPointFactory.createPoint(offset.x, offset.y)
                            val action = FocusMeteringAction.Builder(
                                pt,
                                FocusMeteringAction.FLAG_AF or FocusMeteringAction.FLAG_AE
                            )
                                .setAutoCancelDuration(3, TimeUnit.SECONDS)
                                .build()
                            runCatching { boundCamera?.cameraControl?.startFocusAndMetering(action) }
                        }
                    }
            ) {
                AndroidView(
                    factory = { previewView },
                    modifier = Modifier.fillMaxSize()
                )
                focusRing?.let { center ->
                    Canvas(Modifier.fillMaxSize()) {
                        drawCircle(
                            color = extra.amber,
                            radius = 28.dp.toPx(),
                            center = center,
                            style = Stroke(width = 2.dp.toPx())
                        )
                        drawCircle(
                            color = Color.White.copy(alpha = 0.7f),
                            radius = 24.dp.toPx(),
                            center = center,
                            style = Stroke(width = 1.dp.toPx())
                        )
                    }
                }
            }
        } else {
            Column(
                Modifier
                    .fillMaxSize()
                    .padding(horizontal = 32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Text(
                    "需要相机权限以连续拍摄题目",
                    color = Color.White,
                    style = MaterialTheme.typography.titleMedium
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    "您也可以直接从相册多选已有照片进行扫描增强",
                    color = Color.White.copy(alpha = 0.72f),
                    style = MaterialTheme.typography.bodySmall
                )
                Spacer(Modifier.height(18.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(onClick = onPickFromGallery) {
                        Text("相册导入", color = Color.White)
                    }
                    Button(
                        onClick = { permissionLauncher.launch(Manifest.permission.CAMERA) },
                        colors = ButtonDefaults.buttonColors(containerColor = extra.terracotta)
                    ) {
                        Text("授予相机权限")
                    }
                }
            }
        }

        AnimatedVisibility(
            visible = shutterFlash,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.fillMaxSize()
        ) {
            Box(Modifier.fillMaxSize().background(Color.White.copy(alpha = 0.45f)))
        }

        // 顶部控制栏
        Row(
            Modifier
                .fillMaxWidth()
                .align(Alignment.TopCenter)
                .background(Color.Black.copy(alpha = 0.42f))
                .safeTopPadding()
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回", tint = Color.White)
            }
            Text(
                if (capturedCount > 0) "已添加 $capturedCount 张 · 可继续连拍" else "对准试卷或书籍拍照",
                color = Color.White,
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                modifier = Modifier.weight(1f)
            )
            if (hasPermission) {
                val lightActive = hasFlashUnit && lightMode != CameraLightMode.OFF
                Row(
                    Modifier
                        .clip(RoundedCornerShape(14.dp))
                        .background(
                            if (lightActive) extra.amber.copy(alpha = 0.28f)
                            else Color.White.copy(alpha = 0.14f)
                        )
                        .clickable(enabled = hasFlashUnit) {
                            lightMode = when (lightMode) {
                                CameraLightMode.OFF -> CameraLightMode.TORCH
                                CameraLightMode.TORCH -> CameraLightMode.FLASH_ON
                                CameraLightMode.FLASH_ON -> CameraLightMode.OFF
                            }
                        }
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(
                        imageVector = when {
                            !hasFlashUnit || lightMode == CameraLightMode.OFF -> Icons.Filled.FlashOff
                            else -> Icons.Filled.FlashOn
                        },
                        contentDescription = "闪光灯",
                        tint = if (lightActive) extra.amber else Color.White,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        if (!hasFlashUnit) "无闪光" else lightMode.label,
                        color = if (lightActive) extra.amber else Color.White,
                        style = MaterialTheme.typography.labelSmall
                    )
                }
            }
        }

        cameraError?.let { msg ->
            Text(
                msg,
                color = extra.amber,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier
                    .align(Alignment.Center)
                    .background(Color.Black.copy(alpha = 0.72f), RoundedCornerShape(10.dp))
                    .padding(horizontal = 14.dp, vertical = 8.dp)
            )
        }

        // 底部控制栏：相册导入 | 快门连拍 | 完成(N)
        Row(
            Modifier
                .fillMaxWidth()
                .align(Alignment.BottomCenter)
                .background(Color.Black.copy(alpha = 0.52f))
                .safeBottomPadding(minBottom = 14.dp)
                .padding(horizontal = 20.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(
                Modifier
                    .clip(RoundedCornerShape(12.dp))
                    .clickable(onClick = onPickFromGallery)
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Icon(Icons.Filled.PhotoLibrary, contentDescription = "相册导入", tint = Color.White, modifier = Modifier.size(24.dp))
                Text("相册导入", color = Color.White, style = MaterialTheme.typography.labelSmall)
            }

            // 快门按钮
            Box(
                Modifier
                    .size(72.dp)
                    .clip(CircleShape)
                    .border(3.dp, Color.White, CircleShape)
                    .padding(5.dp)
                    .clip(CircleShape)
                    .background(if (taking) Color.White.copy(alpha = 0.55f) else Color.White)
                    .clickable(enabled = hasPermission && !taking) {
                        taking = true
                        shutterFlash = true
                        Haptics.click()
                        val photoFile = AppStorage.newCameraPhoto(context)
                        val outOpts = ImageCapture.OutputFileOptions.Builder(photoFile).build()
                        imageCapture.takePicture(
                            outOpts,
                            ContextCompat.getMainExecutor(context),
                            object : ImageCapture.OnImageSavedCallback {
                                override fun onImageSaved(outputFileResults: ImageCapture.OutputFileResults) {
                                    taking = false
                                    val uri = FileProvider.getUriForFile(
                                        context,
                                        context.packageName + ".fileprovider",
                                        photoFile
                                    )
                                    onPhotoCaptured(uri, photoFile.name)
                                }

                                override fun onError(exception: ImageCaptureException) {
                                    taking = false
                                    cameraError = "拍照失败：${exception.message}"
                                }
                            }
                        )
                    }
            )

            // 右侧：缩略图 + 完成
            Row(
                Modifier
                    .clip(RoundedCornerShape(14.dp))
                    .background(
                        if (capturedCount > 0) extra.terracotta else Color.White.copy(alpha = 0.16f)
                    )
                    .clickable(enabled = capturedCount > 0, onClick = onDone)
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (lastPreviewModel != null) {
                    AsyncImage(
                        model = lastPreviewModel,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(26.dp)
                            .clip(RoundedCornerShape(6.dp))
                    )
                }
                Text(
                    if (capturedCount > 0) "完成 ($capturedCount)" else "完成",
                    color = if (capturedCount > 0) Color.White else Color.White.copy(alpha = 0.5f),
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold
                    )
                )
            }
        }
    }
}
