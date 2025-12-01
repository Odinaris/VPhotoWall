package com.odinaris.vphotowall.ui.mosaic

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.odinaris.vphotowall.domain.algorithm.MosaicAlgorithm
import com.odinaris.vphotowall.domain.model.PhotoItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID
import android.graphics.RectF

data class RenderablePhoto(
    val photo: PhotoItem,
    val bounds: RectF
)

enum class SortOrder {
    TIME, COLOR
}

data class MosaicUiState(
    val photos: List<RenderablePhoto> = emptyList(),
    val isLoading: Boolean = false,
    val requiredHeight: Float = 0f,
    val targetColumns: Float = 3.0f,
    val sortOrder: SortOrder = SortOrder.TIME
)

class MosaicViewModel : ViewModel() {

    private val _uiState = MutableStateFlow(MosaicUiState())
    val uiState: StateFlow<MosaicUiState> = _uiState.asStateFlow()

    private var allPhotos: List<PhotoItem> = emptyList()

    init {
        // Start with empty list
    }

    private var lastWidth: Float = 0f

    fun onCanvasWidthChanged(width: Float) {
        if (width <= 0) return
        lastWidth = width
        if (allPhotos.isEmpty()) return
        refreshLayout()
    }
    
    fun onTargetColumnsChanged(columns: Float) {
        _uiState.value = _uiState.value.copy(targetColumns = columns)
        refreshLayout()
    }
    
    fun toggleSortOrder() {
        val newOrder = if (_uiState.value.sortOrder == SortOrder.TIME) SortOrder.COLOR else SortOrder.TIME
        _uiState.value = _uiState.value.copy(sortOrder = newOrder)
        sortPhotos()
        refreshLayout()
    }

    fun addPhotos(uris: List<android.net.Uri>, context: android.content.Context) {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLoading = true)
            
            val newPhotos = withContext(Dispatchers.IO) {
                uris.map { uri ->
                    try {
                        val takeFlags = android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION
                        context.contentResolver.takePersistableUriPermission(uri, takeFlags)
                    } catch (e: Exception) {
                        // Ignore
                    }

                    // 1. Decode bounds for aspect ratio
                    val options = android.graphics.BitmapFactory.Options().apply {
                        inJustDecodeBounds = true
                    }
                    
                    // Always decode bounds first
                    try {
                        context.contentResolver.openInputStream(uri)?.use { inputStream ->
                            android.graphics.BitmapFactory.decodeStream(inputStream, null, options)
                        }
                    } catch (e: Exception) {
                        e.printStackTrace()
                    }

                    var orientation = 0
                    
                    // Try getting orientation from MediaStore first (Fast & Reliable for Gallery)
                    try {
                        val cursor = context.contentResolver.query(
                            uri,
                            arrayOf(android.provider.MediaStore.Images.ImageColumns.ORIENTATION),
                            null, null, null
                        )
                        cursor?.use {
                            if (it.moveToFirst()) {
                                val orientationIndex = it.getColumnIndex(android.provider.MediaStore.Images.ImageColumns.ORIENTATION)
                                if (orientationIndex != -1) {
                                    val degrees = it.getInt(orientationIndex)
                                    orientation = when (degrees) {
                                        90 -> androidx.exifinterface.media.ExifInterface.ORIENTATION_ROTATE_90
                                        180 -> androidx.exifinterface.media.ExifInterface.ORIENTATION_ROTATE_180
                                        270 -> androidx.exifinterface.media.ExifInterface.ORIENTATION_ROTATE_270
                                        else -> androidx.exifinterface.media.ExifInterface.ORIENTATION_NORMAL
                                    }
                                }
                            }
                        }
                    } catch (e: Exception) {
                        // Ignore MediaStore failure
                    }

                    // Fallback to ExifInterface if MediaStore didn't give a valid rotation
                    if (orientation == 0) {
                        try {
                            context.contentResolver.openInputStream(uri)?.use { inputStream ->
                                val exif = androidx.exifinterface.media.ExifInterface(inputStream)
                                orientation = exif.getAttributeInt(androidx.exifinterface.media.ExifInterface.TAG_ORIENTATION, androidx.exifinterface.media.ExifInterface.ORIENTATION_NORMAL)
                            }
                        } catch (e: Exception) {
                            e.printStackTrace()
                        }
                    }
                    
                    var width = options.outWidth
                    var height = options.outHeight
                    
                    // Swap width/height if rotated 90 or 270 degrees
                    if (orientation == androidx.exifinterface.media.ExifInterface.ORIENTATION_ROTATE_90 || 
                        orientation == androidx.exifinterface.media.ExifInterface.ORIENTATION_ROTATE_270) {
                        val temp = width
                        width = height
                        height = temp
                    }
                    
                    val ratio = if (width > 0 && height > 0) {
                        width.toFloat() / height.toFloat()
                    } else {
                        1.0f
                    }

                    // 2. Extract dominant color (Hue)
                    // Decode a small sample
                    var avgColor = 0
                    try {
                        val colorOptions = android.graphics.BitmapFactory.Options().apply {
                            inJustDecodeBounds = false
                            inSampleSize = 32 // Downsample significantly
                        }
                        context.contentResolver.openInputStream(uri)?.use { inputStream ->
                            val bitmap = android.graphics.BitmapFactory.decodeStream(inputStream, null, colorOptions)
                            if (bitmap != null) {
                                // Simple average of center area
                                val cx = bitmap.width / 2
                                val cy = bitmap.height / 2
                                val pixel = bitmap.getPixel(cx, cy)
                                
                                // Convert to HSV to get Hue
                                val hsv = FloatArray(3)
                                android.graphics.Color.colorToHSV(pixel, hsv)
                                avgColor = hsv[0].toInt() // Hue is [0 .. 360)
                                
                                bitmap.recycle()
                            }
                        }
                    } catch (e: Exception) {
                        e.printStackTrace()
                    }

                    PhotoItem(
                        id = UUID.randomUUID().toString(),
                        aspectRatio = ratio,
                        timestamp = System.currentTimeMillis(),
                        url = uri.toString(),
                        avgColor = avgColor
                    )
                }
            }
            
            allPhotos = allPhotos + newPhotos
            sortPhotos()
            refreshLayout()
            _uiState.value = _uiState.value.copy(isLoading = false)
        }
    }
    
    private fun sortPhotos() {
        allPhotos = when (_uiState.value.sortOrder) {
            SortOrder.TIME -> allPhotos.sortedBy { it.timestamp }
            SortOrder.COLOR -> allPhotos.sortedBy { it.avgColor }
        }
    }

    fun onPhotoSwapped(fromId: String, toId: String) {
        if (fromId == toId) return
        
        val fromIndex = allPhotos.indexOfFirst { it.id == fromId }
        val toIndex = allPhotos.indexOfFirst { it.id == toId }
        
        if (fromIndex != -1 && toIndex != -1) {
            val mutablePhotos = allPhotos.toMutableList()
            // Swap the items
            val temp = mutablePhotos[fromIndex]
            mutablePhotos[fromIndex] = mutablePhotos[toIndex]
            mutablePhotos[toIndex] = temp
            
            allPhotos = mutablePhotos
            refreshLayout()
        }
    }

    fun exportMosaic(context: android.content.Context) {
        viewModelScope.launch(Dispatchers.IO) {
            _uiState.value = _uiState.value.copy(isLoading = true)
            try {
                val photos = _uiState.value.photos
                if (photos.isEmpty()) return@launch

                val width = lastWidth.toInt()
                val height = _uiState.value.requiredHeight.toInt()
                
                if (width <= 0 || height <= 0) return@launch

                // Create Bitmap
                // Limit size to avoid OOM? For now, try full size.
                val bitmap = android.graphics.Bitmap.createBitmap(width, height, android.graphics.Bitmap.Config.ARGB_8888)
                val canvas = android.graphics.Canvas(bitmap)
                canvas.drawColor(android.graphics.Color.WHITE)

                val paint = android.graphics.Paint().apply {
                    isAntiAlias = true
                    isFilterBitmap = true
                }

                photos.forEach { renderable ->
                    val rect = renderable.bounds
                    val uri = android.net.Uri.parse(renderable.photo.url)
                    
                    try {
                        context.contentResolver.openInputStream(uri)?.use { inputStream ->
                            val srcBitmap = android.graphics.BitmapFactory.decodeStream(inputStream)
                            if (srcBitmap != null) {
                                val destRect = android.graphics.Rect(
                                    rect.left.toInt(),
                                    rect.top.toInt(),
                                    rect.right.toInt(),
                                    rect.bottom.toInt()
                                )
                                canvas.drawBitmap(srcBitmap, null, destRect, paint)
                                srcBitmap.recycle()
                            }
                        }
                    } catch (e: Exception) {
                        e.printStackTrace()
                    }
                }

                // Save to MediaStore
                val filename = "Mosaic_${System.currentTimeMillis()}.jpg"
                val contentValues = android.content.ContentValues().apply {
                    put(android.provider.MediaStore.Images.Media.DISPLAY_NAME, filename)
                    put(android.provider.MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
                    put(android.provider.MediaStore.Images.Media.RELATIVE_PATH, android.os.Environment.DIRECTORY_PICTURES)
                }

                val resolver = context.contentResolver
                val uri = resolver.insert(android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI, contentValues)

                if (uri != null) {
                    resolver.openOutputStream(uri)?.use { outputStream ->
                        bitmap.compress(android.graphics.Bitmap.CompressFormat.JPEG, 90, outputStream)
                    }
                    withContext(Dispatchers.Main) {
                        android.widget.Toast.makeText(context, "Saved to Pictures!", android.widget.Toast.LENGTH_LONG).show()
                    }
                }
                
                bitmap.recycle()

            } catch (e: Exception) {
                e.printStackTrace()
                withContext(Dispatchers.Main) {
                    android.widget.Toast.makeText(context, "Export failed: ${e.message}", android.widget.Toast.LENGTH_LONG).show()
                }
            } finally {
                _uiState.value = _uiState.value.copy(isLoading = false)
            }
        }
    }

    private fun refreshLayout() {
        if (lastWidth <= 0) return

        viewModelScope.launch {
            val renderables = withContext(Dispatchers.Default) {
                // Use Block Mosaic Layout
                // This guarantees perfect aspect ratios, full width, and no gaps.
                
                val columns = _uiState.value.targetColumns
                val boundsMap = MosaicAlgorithm.createBlockMosaicLayout(allPhotos, lastWidth, columns)
                
                // Calculate total height from the bounds
                val totalHeight = boundsMap.values.maxOfOrNull { it.bottom } ?: 0f
                
                boundsMap.map { (photo, rect) ->
                    RenderablePhoto(photo, rect)
                } to totalHeight
            }
            _uiState.value = _uiState.value.copy(
                photos = renderables.first,
                requiredHeight = renderables.second
            )
        }
    }
}
