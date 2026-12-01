package com.example.ui.components

import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.ZoomIn
import androidx.compose.material.icons.outlined.Label
import androidx.compose.material.icons.outlined.LabelOff
import androidx.compose.material3.Button
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.model.Resident
import com.example.data.model.ResidentStatus
import com.example.ui.viewmodel.MapCameraCommand
import com.example.ui.viewmodel.MapLayerMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.Collections
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.math.PI
import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sinh
import kotlin.math.tan

private const val MIN_MAP_ZOOM = 10.0
private const val MAX_MAP_ZOOM = 22.0
private const val MAX_TILE_ZOOM_STREET = 19
private const val MAX_TILE_ZOOM_SATELLITE = 19

private object MapTileCache {
    private val cache = object : LruCache<String, ImageBitmap>(240) {}
    private val inFlight = Collections.synchronizedSet(mutableSetOf<String>())
    private val failedTiles = Collections.synchronizedSet(mutableSetOf<String>())
    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build()

    fun getCached(key: String): ImageBitmap? = cache.get(key)

    fun isPermanentlyFailed(key: String): Boolean = failedTiles.contains(key)

    suspend fun loadTile(
        layer: MapLayerMode,
        z: Int,
        x: Int,
        y: Int
    ): ImageBitmap? {
        val key = "${layer.name}/$z/$x/$y"
        cache.get(key)?.let { return it }
        if (failedTiles.contains(key)) return null
        if (!inFlight.add(key)) return null

        return try {
            withContext(Dispatchers.IO) {
                val url = when (layer) {
                    MapLayerMode.PETA_JALAN -> "https://tile.openstreetmap.org/$z/$x/$y.png"
                    MapLayerMode.SATELIT -> "https://server.arcgisonline.com/ArcGIS/rest/services/World_Imagery/MapServer/tile/$z/$y/$x"
                }
                val request = Request.Builder()
                    .url(url)
                    .header("User-Agent", "PetaWargaBanjarAndroid/1.0")
                    .build()
                httpClient.newCall(request).execute().use { response ->
                    if (response.code == 404) {
                        failedTiles.add(key)
                        return@withContext null
                    }
                    if (!response.isSuccessful) return@withContext null
                    val bytes = response.body?.bytes() ?: return@withContext null
                    val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                        ?.asImageBitmap()
                    if (bitmap != null) {
                        cache.put(key, bitmap)
                    }
                    bitmap
                }
            }
        } catch (_: Exception) {
            null
        } finally {
            inFlight.remove(key)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun InteractiveMapCanvas(
    residents: List<Resident>,
    selectedResident: Resident?,
    layerMode: MapLayerMode,
    showPermanentLabels: Boolean,
    isPickingLocation: Boolean,
    cameraCommand: MapCameraCommand?,
    onToggleLayer: () -> Unit,
    onToggleLabels: () -> Unit,
    onCenterAll: () -> Unit,
    onSelectResident: (Resident) -> Unit,
    onPickCoordinate: (Double, Double) -> Unit,
    onCancelPick: () -> Unit,
    modifier: Modifier = Modifier
) {
    // Center on Banjar area from attached dataset (-8.5276, 115.3180)
    var centerLat by remember { mutableDoubleStateOf(-8.5276) }
    var centerLng by remember { mutableDoubleStateOf(115.3180) }
    var zoom by remember { mutableDoubleStateOf(17.5) }
    var tileRevision by remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current

    // React to external camera commands (e.g., Center All, Jump to Resident)
    LaunchedEffect(cameraCommand?.id) {
        val cmd = cameraCommand ?: return@LaunchedEffect
        if (cmd.fitAllResidents && residents.isNotEmpty()) {
            val minLat = residents.minOf { it.latitude }
            val maxLat = residents.maxOf { it.latitude }
            val minLng = residents.minOf { it.longitude }
            val maxLng = residents.maxOf { it.longitude }
            centerLat = (minLat + maxLat) / 2.0
            centerLng = (minLng + maxLng) / 2.0
            val latSpan = (maxLat - minLat).coerceAtLeast(0.0015)
            val lngSpan = (maxLng - minLng).coerceAtLeast(0.0015)
            val maxSpan = maxOf(latSpan, lngSpan)
            zoom = when {
                maxSpan > 0.08 -> 13.0
                maxSpan > 0.04 -> 14.0
                maxSpan > 0.02 -> 15.0
                maxSpan > 0.008 -> 16.5
                else -> 17.5
            }
        } else if (cmd.targetLat != null && cmd.targetLng != null) {
            centerLat = cmd.targetLat
            centerLng = cmd.targetLng
            zoom = (cmd.targetZoom ?: 20.2).coerceIn(MIN_MAP_ZOOM, MAX_MAP_ZOOM)
        }
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(
                if (layerMode == MapLayerMode.SATELIT) Color(0xFF10231C) else Color(0xFFEBE7DC)
            )
    ) {
        val widthPx = with(density) { maxWidth.toPx() }
        val heightPx = with(density) { maxHeight.toPx() }
        val maxNativeTileZoom = if (layerMode == MapLayerMode.SATELIT) {
            MAX_TILE_ZOOM_SATELLITE
        } else {
            MAX_TILE_ZOOM_STREET
        }
        val tileZoom = zoom.roundToInt().coerceIn(3, maxNativeTileZoom)
        val tileScale = 2.0.pow(zoom - tileZoom)
        val tileSizePx = 256.0 * tileScale

        val centerWorldX = lngToTileX(centerLng, tileZoom) * tileSizePx
        val centerWorldY = latToTileY(centerLat, tileZoom) * tileSizePx
        val topLeftWorldX = centerWorldX - widthPx / 2.0
        val topLeftWorldY = centerWorldY - heightPx / 2.0

        val minTileX = floor(topLeftWorldX / tileSizePx).toInt()
        val maxTileX = floor((topLeftWorldX + widthPx) / tileSizePx).toInt()
        val minTileY = floor(topLeftWorldY / tileSizePx).toInt()
        val maxTileY = floor((topLeftWorldY + heightPx) / tileSizePx).toInt()
        val maxTilesPerAxis = 1 shl tileZoom

        // Trigger async tile loads (including fallback z-1 / z-2 tiles for seamless ultra-close overzoom)
        LaunchedEffect(layerMode, tileZoom, minTileX, maxTileX, minTileY, maxTileY) {
            for (ty in minTileY..maxTileY) {
                if (ty < 0 || ty >= maxTilesPerAxis) continue
                for (tx in minTileX..maxTileX) {
                    val wrappedX = ((tx % maxTilesPerAxis) + maxTilesPerAxis) % maxTilesPerAxis
                    val key = "${layerMode.name}/$tileZoom/$wrappedX/$ty"
                    if (MapTileCache.getCached(key) == null && !MapTileCache.isPermanentlyFailed(key)) {
                        scope.launch {
                            val loaded = MapTileCache.loadTile(layerMode, tileZoom, wrappedX, ty)
                            if (loaded != null) {
                                tileRevision++
                            }
                        }
                    }
                    // Ensure fallback parent tiles (z-1..z-3) are cached when zoomed in closely (z >= 17)
                    if (tileZoom >= 17) {
                        val pAxis1 = 1 shl (tileZoom - 1)
                        val px1 = ((floor(tx / 2.0).toInt() % pAxis1) + pAxis1) % pAxis1
                        val py1 = floor(ty / 2.0).toInt()
                        val pKey1 = "${layerMode.name}/${tileZoom - 1}/$px1/$py1"
                        if (MapTileCache.getCached(pKey1) == null && !MapTileCache.isPermanentlyFailed(pKey1)) {
                            scope.launch {
                                val loaded1 = MapTileCache.loadTile(layerMode, tileZoom - 1, px1, py1)
                                if (loaded1 != null) {
                                    tileRevision++
                                } else {
                                    val pAxis2 = 1 shl (tileZoom - 2)
                                    val px2 = ((floor(tx / 4.0).toInt() % pAxis2) + pAxis2) % pAxis2
                                    val py2 = floor(ty / 4.0).toInt()
                                    val pKey2 = "${layerMode.name}/${tileZoom - 2}/$px2/$py2"
                                    if (MapTileCache.getCached(pKey2) == null && !MapTileCache.isPermanentlyFailed(pKey2)) {
                                        val loaded2 = MapTileCache.loadTile(layerMode, tileZoom - 2, px2, py2)
                                        if (loaded2 != null) tileRevision++
                                    }
                                }
                            }
                        } else if (MapTileCache.isPermanentlyFailed(pKey1)) {
                            val pz2 = tileZoom - 2
                            val pAxis2 = 1 shl pz2
                            val px2 = ((floor(tx / 4.0).toInt() % pAxis2) + pAxis2) % pAxis2
                            val py2 = floor(ty / 4.0).toInt()
                            val pKey2 = "${layerMode.name}/$pz2/$px2/$py2"
                            if (MapTileCache.getCached(pKey2) == null && !MapTileCache.isPermanentlyFailed(pKey2)) {
                                scope.launch {
                                    val loaded2 = MapTileCache.loadTile(layerMode, pz2, px2, py2)
                                    if (loaded2 != null) tileRevision++
                                }
                            }
                        }
                    }
                }
            }
        }

        // Interactive Canvas (Tiles + Parent-Tile Overzoom Fallback + Precision Crosshair)
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(Unit) {
                    detectTransformGestures { centroid, pan, gestureZoom, _ ->
                        val prevZoom = zoom
                        val nextZoom = (prevZoom + (ln(gestureZoom.toDouble()) / ln(2.0)))
                            .coerceIn(MIN_MAP_ZOOM, MAX_MAP_ZOOM)
                        val prevScalePx = 256.0 * 2.0.pow(prevZoom)
                        val cWorldX = lngToTileX(centerLng, 0) * prevScalePx
                        val cWorldY = latToTileY(centerLat, 0) * prevScalePx

                        val shiftedX = cWorldX - pan.x
                        val shiftedY = cWorldY - pan.y

                        val nextScalePx = 256.0 * 2.0.pow(nextZoom)
                        val ratio = nextScalePx / prevScalePx
                        val focalDx = (centroid.x - widthPx / 2f)
                        val focalDy = (centroid.y - heightPx / 2f)

                        val newWorldX = shiftedX * ratio + focalDx * (ratio - 1.0)
                        val newWorldY = shiftedY * ratio + focalDy * (ratio - 1.0)

                        centerLng = tileXToLng(newWorldX / nextScalePx, 0).coerceIn(-180.0, 180.0)
                        centerLat = tileYToLat(newWorldY / nextScalePx, 0).coerceIn(-85.0, 85.0)
                        zoom = nextZoom
                    }
                }
                .pointerInput(isPickingLocation, zoom, centerLat, centerLng) {
                    detectTapGestures(
                        onDoubleTap = { tapOffset ->
                            val prevZoom = zoom
                            val nextZoom = (prevZoom + 1.5).coerceAtMost(MAX_MAP_ZOOM)
                            if (nextZoom > prevZoom) {
                                val prevScalePx = 256.0 * 2.0.pow(prevZoom)
                                val cWorldX = lngToTileX(centerLng, 0) * prevScalePx
                                val cWorldY = latToTileY(centerLat, 0) * prevScalePx
                                val tapWorldX = cWorldX - widthPx / 2.0 + tapOffset.x
                                val tapWorldY = cWorldY - heightPx / 2.0 + tapOffset.y
                                val nextScalePx = 256.0 * 2.0.pow(nextZoom)
                                val ratio = nextScalePx / prevScalePx
                                val newCenterWorldX = tapWorldX * ratio - (tapOffset.x - widthPx / 2.0)
                                val newCenterWorldY = tapWorldY * ratio - (tapOffset.y - heightPx / 2.0)
                                centerLng = tileXToLng(newCenterWorldX / nextScalePx, 0).coerceIn(-180.0, 180.0)
                                centerLat = tileYToLat(newCenterWorldY / nextScalePx, 0).coerceIn(-85.0, 85.0)
                                zoom = nextZoom
                            }
                        },
                        onTap = { tapOffset ->
                            if (isPickingLocation) {
                                val scalePx = 256.0 * 2.0.pow(zoom)
                                val cWorldX = lngToTileX(centerLng, 0) * scalePx
                                val cWorldY = latToTileY(centerLat, 0) * scalePx
                                val tapWorldX = cWorldX - widthPx / 2.0 + tapOffset.x
                                val tapWorldY = cWorldY - heightPx / 2.0 + tapOffset.y
                                val pickedLng = tileXToLng(tapWorldX / scalePx, 0)
                                val pickedLat = tileYToLat(tapWorldY / scalePx, 0)
                                onPickCoordinate(pickedLat, pickedLng)
                            }
                        }
                    )
                }
        ) {
            // Read tileRevision to recompose when new tiles arrive
            val rev = tileRevision
            val gridColor = if (layerMode == MapLayerMode.SATELIT) {
                Color(0x22FFFFFF)
            } else {
                Color(0x220F5C4D)
            }

            // Subtle cartographic grid fallback underneath tiles
            val stepPx = 96f
            var gx = 0f
            while (gx < size.width) {
                drawLine(gridColor, Offset(gx, 0f), Offset(gx, size.height), strokeWidth = 1f)
                gx += stepPx
            }
            var gy = 0f
            while (gy < size.height) {
                drawLine(gridColor, Offset(0f, gy), Offset(size.width, gy), strokeWidth = 1f)
                gy += stepPx
            }

            // Draw cached map tiles with seamless parent-tile overzoom fallback
            for (ty in minTileY..maxTileY) {
                if (ty < 0 || ty >= maxTilesPerAxis) continue
                for (tx in minTileX..maxTileX) {
                    val wrappedX = ((tx % maxTilesPerAxis) + maxTilesPerAxis) % maxTilesPerAxis
                    val key = "${layerMode.name}/$tileZoom/$wrappedX/$ty"
                    val img = if (rev >= 0) MapTileCache.getCached(key) else null
                    val drawX = (tx * tileSizePx - topLeftWorldX).roundToInt()
                    val drawY = (ty * tileSizePx - topLeftWorldY).roundToInt()
                    val drawSize = tileSizePx.roundToInt() + 1

                    if (img != null) {
                        drawImage(
                            image = img,
                            dstOffset = IntOffset(drawX, drawY),
                            dstSize = IntSize(drawSize, drawSize)
                        )
                    } else {
                        // Fallback to zoomed-in quadrant from cached parent tile (z-1 .. z-4)
                        for (delta in 1..4) {
                            val pz = tileZoom - delta
                            if (pz < 3) break
                            val pAxis = 1 shl pz
                            val rawPx = floor(tx.toDouble() / (1 shl delta)).toInt()
                            val rawPy = floor(ty.toDouble() / (1 shl delta)).toInt()
                            if (rawPy < 0 || rawPy >= pAxis) continue
                            val wrappedPx = ((rawPx % pAxis) + pAxis) % pAxis
                            val pKey = "${layerMode.name}/$pz/$wrappedPx/$rawPy"
                            val parentImg = MapTileCache.getCached(pKey)
                            if (parentImg != null) {
                                val divisor = 1 shl delta
                                val subX = tx - rawPx * divisor
                                val subY = ty - rawPy * divisor
                                val srcW = (parentImg.width / divisor).coerceAtLeast(1)
                                val srcH = (parentImg.height / divisor).coerceAtLeast(1)
                                drawImage(
                                    image = parentImg,
                                    srcOffset = IntOffset(subX * srcW, subY * srcH),
                                    srcSize = IntSize(srcW, srcH),
                                    dstOffset = IntOffset(drawX, drawY),
                                    dstSize = IntSize(drawSize, drawSize)
                                )
                                break
                            }
                        }
                    }
                }
            }

            // Draw precision center crosshair when picking location on map
            if (isPickingLocation) {
                val cx = size.width / 2f
                val cy = size.height / 2f
                val ringRadius = 26f
                val armLen = 40f
                drawCircle(
                    color = Color.White,
                    radius = ringRadius + 2f,
                    center = Offset(cx, cy),
                    style = Stroke(width = 6f)
                )
                drawCircle(
                    color = Color(0xFFD93829),
                    radius = ringRadius,
                    center = Offset(cx, cy),
                    style = Stroke(width = 3.5f)
                )
                drawLine(Color.White, Offset(cx - armLen, cy), Offset(cx + armLen, cy), strokeWidth = 6f)
                drawLine(Color.White, Offset(cx, cy - armLen), Offset(cx, cy + armLen), strokeWidth = 6f)
                drawLine(Color(0xFFD93829), Offset(cx - armLen + 3f, cy), Offset(cx + armLen - 3f, cy), strokeWidth = 3f)
                drawLine(Color(0xFFD93829), Offset(cx, cy - armLen + 3f), Offset(cx, cy + armLen - 3f), strokeWidth = 3f)
                drawCircle(
                    color = Color(0xFFD93829),
                    radius = 5f,
                    center = Offset(cx, cy)
                )
            }
        }

        // Render Resident House Markers inside viewport
        residents.forEach { resident ->
            val worldX = lngToTileX(resident.longitude, tileZoom) * tileSizePx
            val worldY = latToTileY(resident.latitude, tileZoom) * tileSizePx
            val screenX = (worldX - topLeftWorldX).toFloat()
            val screenY = (worldY - topLeftWorldY).toFloat()

            if (screenX in -120f..(widthPx + 120f) && screenY in -120f..(heightPx + 120f)) {
                val isSelected = selectedResident?.id == resident.id
                val statusColor = resident.statusEnum.markerColor
                val markerSize = if (isSelected) 38.dp else 30.dp
                val touchSize = 48.dp
                val touchHalfPx = with(density) { 24.dp.toPx() }
                val markerHalfPx = with(density) { (markerSize / 2).toPx() }
                val labelHalfWidthPx = with(density) { 54.dp.toPx() }
                val labelHeightPx = with(density) { 28.dp.toPx() }

                if (showPermanentLabels || isSelected) {
                    Box(
                        contentAlignment = Alignment.BottomCenter,
                        modifier = Modifier
                            .offset {
                                IntOffset(
                                    x = (screenX - labelHalfWidthPx).roundToInt(),
                                    y = (screenY - markerHalfPx - labelHeightPx).roundToInt()
                                )
                            }
                            .width(108.dp)
                            .size(width = 108.dp, height = 26.dp)
                    ) {
                        Surface(
                            color = if (isSelected) statusColor else MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
                            contentColor = if (isSelected) Color.White else MaterialTheme.colorScheme.onSurface,
                            shape = RoundedCornerShape(8.dp),
                            shadowElevation = 3.dp
                        ) {
                            Text(
                                text = resident.namaWarga,
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                }

                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .offset {
                            IntOffset(
                                x = (screenX - touchHalfPx).roundToInt(),
                                y = (screenY - touchHalfPx).roundToInt()
                            )
                        }
                        .size(touchSize)
                        .clip(CircleShape)
                        .clickable { onSelectResident(resident) }
                        .testTag("marker_${resident.code}")
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(markerSize)
                            .shadow(if (isSelected) 8.dp else 4.dp, CircleShape)
                            .clip(CircleShape)
                            .background(statusColor)
                            .border(
                                width = if (isSelected) 3.dp else 2.dp,
                                color = Color.White,
                                shape = CircleShape
                            )
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Home,
                            contentDescription = "${resident.namaWarga} - ${resident.status}",
                            tint = Color.White,
                            modifier = Modifier.size(if (isSelected) 20.dp else 16.dp)
                        )
                    }
                }
            }
        }

        // Top Floating Layer & Label Controls
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(12.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.95f),
                shadowElevation = 4.dp,
                modifier = Modifier
                    .clip(RoundedCornerShape(14.dp))
                    .clickable(onClick = onToggleLayer)
                    .testTag("toggle_map_layer_button")
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.Layers,
                        contentDescription = "Ganti Lapisan Peta",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = layerMode.label,
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }

            Surface(
                shape = RoundedCornerShape(14.dp),
                color = if (showPermanentLabels) {
                    MaterialTheme.colorScheme.primaryContainer
                } else {
                    MaterialTheme.colorScheme.surface.copy(alpha = 0.95f)
                },
                shadowElevation = 4.dp,
                modifier = Modifier
                    .clip(RoundedCornerShape(14.dp))
                    .clickable(onClick = onToggleLabels)
                    .testTag("toggle_labels_button")
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp)
                ) {
                    Icon(
                        imageVector = if (showPermanentLabels) Icons.Outlined.Label else Icons.Outlined.LabelOff,
                        contentDescription = "Label Nama Warga",
                        tint = if (showPermanentLabels) {
                            MaterialTheme.colorScheme.onPrimaryContainer
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Label",
                        style = MaterialTheme.typography.labelLarge,
                        color = if (showPermanentLabels) {
                            MaterialTheme.colorScheme.onPrimaryContainer
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        }
                    )
                }
            }
        }

        // Right Zoom & Center All Controls (supports up to 22.0x rooftop precision zoom)
        Column(
            verticalArrangement = Arrangement.spacedBy(8.dp),
            horizontalAlignment = Alignment.End,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(12.dp)
        ) {
            SmallFloatingActionButton(
                onClick = onCenterAll,
                containerColor = MaterialTheme.colorScheme.surface,
                contentColor = MaterialTheme.colorScheme.primary,
                elevation = FloatingActionButtonDefaults.elevation(4.dp),
                modifier = Modifier.testTag("center_map_button")
            ) {
                Icon(
                    imageVector = Icons.Filled.MyLocation,
                    contentDescription = "Pusatkan Peta ke Seluruh Rumah"
                )
            }

            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f),
                shadowElevation = 4.dp
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.width(48.dp)
                ) {
                    IconButton(
                        onClick = { zoom = (zoom + 1.0).coerceAtMost(MAX_MAP_ZOOM) },
                        enabled = zoom < MAX_MAP_ZOOM,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("zoom_in_button")
                    ) {
                        Icon(Icons.Filled.Add, contentDescription = "Perbesar Peta")
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))
                    Text(
                        text = String.format(Locale.US, "%.1fx", zoom),
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(vertical = 3.dp)
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))
                    IconButton(
                        onClick = { zoom = (zoom - 1.0).coerceAtLeast(MIN_MAP_ZOOM) },
                        enabled = zoom > MIN_MAP_ZOOM,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("zoom_out_button")
                    ) {
                        Icon(Icons.Filled.Remove, contentDescription = "Perkecil Peta")
                    }
                }
            }

            // Quick 1-tap rooftop ultra-close zoom shortcut (21.0x)
            SmallFloatingActionButton(
                onClick = {
                    val target = selectedResident
                    if (target != null) {
                        centerLat = target.latitude
                        centerLng = target.longitude
                    }
                    zoom = if (zoom < 21.0) 21.0 else MAX_MAP_ZOOM
                },
                containerColor = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                elevation = FloatingActionButtonDefaults.elevation(4.dp),
                modifier = Modifier.testTag("zoom_rooftop_button")
            ) {
                Icon(
                    imageVector = Icons.Filled.ZoomIn,
                    contentDescription = "Zoom Sangat Dekat ke Atap Rumah"
                )
            }
        }

        // Coordinate Pick Banner with live crosshair coordinates & 1-tap confirm
        if (isPickingLocation) {
            Surface(
                color = MaterialTheme.colorScheme.surface,
                contentColor = MaterialTheme.colorScheme.onSurface,
                shape = RoundedCornerShape(18.dp),
                shadowElevation = 8.dp,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(horizontal = 14.dp, vertical = 16.dp)
                    .fillMaxWidth()
                    .border(
                        1.5.dp,
                        MaterialTheme.colorScheme.primary.copy(alpha = 0.45f),
                        RoundedCornerShape(18.dp)
                    )
            ) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(12.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            Icons.Filled.MyLocation,
                            contentDescription = null,
                            tint = Color(0xFFD93829)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Arahkan (+) ke atap rumah atau ketuk titik peta",
                                style = MaterialTheme.typography.titleSmall
                            )
                            Text(
                                text = String.format(
                                    Locale.US,
                                    "Titik (+): %.6f, %.6f • Zoom %.1fx",
                                    centerLat,
                                    centerLng,
                                    zoom
                                ),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        IconButton(
                            onClick = onCancelPick,
                            modifier = Modifier.size(36.dp)
                        ) {
                            Icon(Icons.Filled.Close, contentDescription = "Batal Pilih Titik")
                        }
                    }
                    Button(
                        onClick = { onPickCoordinate(centerLat, centerLng) },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("confirm_crosshair_pick_button")
                    ) {
                        Icon(Icons.Filled.Check, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Gunakan Titik Tengah (+)")
                    }
                }
            }
        } else {
            // Compact 5-Status Legend at bottom-left
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f),
                shadowElevation = 3.dp,
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(12.dp)
            ) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)
                ) {
                    ResidentStatus.entries.forEach { st ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(st.markerColor)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = st.shortLabel,
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun lngToTileX(lng: Double, zoom: Int): Double {
    return (lng + 180.0) / 360.0 * (1 shl zoom)
}

private fun latToTileY(lat: Double, zoom: Int): Double {
    val latRad = Math.toRadians(lat.coerceIn(-85.0511, 85.0511))
    return (1.0 - ln(tan(latRad) + 1.0 / cos(latRad)) / PI) / 2.0 * (1 shl zoom)
}

private fun tileXToLng(x: Double, zoom: Int): Double {
    return x / (1 shl zoom) * 360.0 - 180.0
}

private fun tileYToLat(y: Double, zoom: Int): Double {
    val n = PI - 2.0 * PI * y / (1 shl zoom)
    return Math.toDegrees(atan(sinh(n)))
}
