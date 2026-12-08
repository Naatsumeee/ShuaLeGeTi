package com.examhelper.shua.ui.import_

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CropFree
import androidx.compose.material.icons.filled.RotateRight
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.examhelper.shua.data.ingest.DocumentQuadGeometry
import com.examhelper.shua.ui.theme.safeBottomPadding
import com.examhelper.shua.ui.theme.safeTopPadding
import com.examhelper.shua.ui.theme.serifTitle
import com.examhelper.shua.ui.theme.shuaColors
import kotlin.math.hypot

@Composable
fun ScanQuadEditorDialog(
    page: ImportViewModel.PendingImagePage,
    filter: ImportViewModel.ScanFilterMode,
    onRenderPreview: suspend (ImportViewModel.PendingImagePage, FloatArray?, Int, ImportViewModel.ScanFilterMode) -> Bitmap?,
    onDismiss: () -> Unit,
    onConfirm: (quad: FloatArray, rotationDeg: Int) -> Unit
) {
    val extra = shuaColors
    var rotationDeg by remember(page.id) { mutableIntStateOf(page.rotationDeg) }
    var corners by remember(page.id) {
        mutableStateOf((page.quad ?: DocumentQuadGeometry.FULL_QUAD).copyOf())
    }
    var previewMode by remember { mutableStateOf(false) }
    var previewBmp by remember { mutableStateOf<Bitmap?>(null) }
    var rendering by remember { mutableStateOf(false) }

    val baseBitmap = remember(page.previewPath, rotationDeg) {
        val path = page.previewPath ?: return@remember null
        val raw = BitmapFactory.decodeFile(path) ?: return@remember null
        if (rotationDeg == 0) raw
        else {
            val m = android.graphics.Matrix().apply { postRotate(rotationDeg.toFloat()) }
            val rotated = Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, m, true)
            if (rotated !== raw) raw.recycle()
            rotated
        }
    }

    LaunchedEffect(previewMode, corners, rotationDeg, filter) {
        if (!previewMode) {
            previewBmp = null
            return@LaunchedEffect
        }
        rendering = true
        previewBmp = onRenderPreview(page, corners, rotationDeg, filter)
        rendering = false
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Column(
            Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.94f))
                .safeTopPadding()
                .safeBottomPadding(minBottom = 10.dp)
                .padding(horizontal = 14.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Filled.Close, contentDescription = "关闭", tint = Color.White)
                }
                Text(
                    if (previewMode) "扫描效果预览" else "拖动四角微调纠偏",
                    style = serifTitle(16.sp, FontWeight.Medium),
                    color = Color.White,
                    modifier = Modifier.weight(1f)
                )
                Row(
                    Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(extra.amber.copy(alpha = 0.22f))
                        .clickable { previewMode = !previewMode }
                        .padding(horizontal = 12.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        if (previewMode) "返回框选" else "预览效果",
                        color = extra.amber,
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Medium)
                    )
                }
            }

            Box(
                Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentAlignment = Alignment.Center
            ) {
                if (previewMode) {
                    val pb = previewBmp
                    if (rendering || pb == null) {
                        CircularProgressIndicator(color = extra.terracotta)
                    } else {
                        Image(
                            bitmap = pb.asImageBitmap(),
                            contentDescription = null,
                            modifier = Modifier.fillMaxSize(),
                            contentScale = ContentScale.Fit
                        )
                    }
                } else {
                    val bmp = baseBitmap
                    if (bmp == null) {
                        CircularProgressIndicator(color = extra.terracotta)
                    } else {
                        QuadOverlayCanvas(
                            bitmap = bmp,
                            corners = corners,
                            accentColor = extra.terracotta,
                            onCornersChange = { corners = it }
                        )
                    }
                }
            }

            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color.White.copy(alpha = 0.12f))
                        .clickable {
                            rotationDeg = (rotationDeg + 90) % 360
                            corners = DocumentQuadGeometry.rotate90Cw(corners)
                        }
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Filled.RotateRight, null, tint = Color.White, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("旋转", color = Color.White, style = MaterialTheme.typography.labelMedium)
                }
                Row(
                    Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color.White.copy(alpha = 0.12f))
                        .clickable {
                            corners = DocumentQuadGeometry.FULL_QUAD.copyOf()
                        }
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Filled.CropFree, null, tint = Color.White, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("全图", color = Color.White, style = MaterialTheme.typography.labelMedium)
                }
                Spacer(Modifier.weight(1f))
                Button(
                    onClick = { onConfirm(corners, rotationDeg) },
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = extra.terracotta),
                    modifier = Modifier.heightIn(min = 42.dp)
                ) {
                    Text("应用此页")
                }
            }
        }
    }
}

@Composable
private fun QuadOverlayCanvas(
    bitmap: Bitmap,
    corners: FloatArray,
    accentColor: Color,
    onCornersChange: (FloatArray) -> Unit
) {
    var boxSize by remember { mutableStateOf(IntSize.Zero) }
    val density = LocalDensity.current
    val hitRadiusPx = with(density) { 28.dp.toPx() }
    val handleRadiusPx = with(density) { 10.dp.toPx() }
    var activeHandle by remember { mutableIntStateOf(-1) }
    val latestCorners by rememberUpdatedState(corners)
    val latestOnChange by rememberUpdatedState(onCornersChange)

    val imgW = bitmap.width.toFloat().coerceAtLeast(1f)
    val imgH = bitmap.height.toFloat().coerceAtLeast(1f)
    val boxW = boxSize.width.toFloat().coerceAtLeast(1f)
    val boxH = boxSize.height.toFloat().coerceAtLeast(1f)
    val scale = minOf(boxW / imgW, boxH / imgH)
    val drawnW = imgW * scale
    val drawnH = imgH * scale
    val left = (boxW - drawnW) / 2f
    val top = (boxH - drawnH) / 2f

    Box(
        Modifier
            .fillMaxSize()
            .onSizeChanged { boxSize = it }
            .pointerInput(boxSize, bitmap) {
                detectDragGestures(
                    onDragStart = { offset ->
                        val c = latestCorners
                        var best = -1
                        var bestDist = Float.MAX_VALUE
                        for (i in 0 until 4) {
                            val px = left + c[i * 2] * drawnW
                            val py = top + c[i * 2 + 1] * drawnH
                            val d = hypot(offset.x - px, offset.y - py)
                            if (d < hitRadiusPx && d < bestDist) {
                                bestDist = d
                                best = i
                            }
                        }
                        activeHandle = best
                    },
                    onDragEnd = {
                        if (activeHandle >= 0) {
                            latestOnChange(DocumentQuadGeometry.orderAndClamp(latestCorners))
                        }
                        activeHandle = -1
                    },
                    onDragCancel = { activeHandle = -1 },
                    onDrag = { change, drag ->
                        if (activeHandle !in 0..3) return@detectDragGestures
                        change.consume()
                        val idx = activeHandle
                        val c = latestCorners
                        val nx = ((c[idx * 2] * drawnW + drag.x) / drawnW).coerceIn(0f, 1f)
                        val ny = ((c[idx * 2 + 1] * drawnH + drag.y) / drawnH).coerceIn(0f, 1f)
                        val updated = c.copyOf()
                        updated[idx * 2] = nx
                        updated[idx * 2 + 1] = ny
                        latestOnChange(updated)
                    }
                )
            }
    ) {
        Image(
            bitmap = bitmap.asImageBitmap(),
            contentDescription = null,
            modifier = Modifier.fillMaxSize(),
            contentScale = ContentScale.Fit
        )
        if (boxSize.width > 0 && boxSize.height > 0) {
            Canvas(Modifier.fillMaxSize()) {
                val pts = (0 until 4).map { i ->
                    Offset(left + corners[i * 2] * drawnW, top + corners[i * 2 + 1] * drawnH)
                }
                val path = Path().apply {
                    moveTo(pts[0].x, pts[0].y)
                    lineTo(pts[1].x, pts[1].y)
                    lineTo(pts[2].x, pts[2].y)
                    lineTo(pts[3].x, pts[3].y)
                    close()
                }
                drawPath(path, color = accentColor.copy(alpha = 0.14f))
                drawPath(path, color = accentColor, style = Stroke(width = 2.5.dp.toPx()))
                pts.forEach { p ->
                    drawCircle(color = Color.White, radius = handleRadiusPx, center = p)
                    drawCircle(color = accentColor, radius = handleRadiusPx, center = p, style = Stroke(width = 2.5.dp.toPx()))
                }
            }
        }
    }
}
