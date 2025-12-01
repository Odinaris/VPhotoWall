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
        // 初始为空列表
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

                    // 1. 解码边界以获取长宽比

                    val options = android.graphics.BitmapFactory.Options().apply {
                        inJustDecodeBounds = true
                    }
                    
                    // 始终先解码边界

                    try {
                        context.contentResolver.openInputStream(uri)?.use { inputStream ->
                            android.graphics.BitmapFactory.decodeStream(inputStream, null, options)
                        }
                    } catch (e: Exception) {
                        e.printStackTrace()
                    }

                    var orientation = 0
                    
                    // 优先尝试从 MediaStore 获取方向（对图库图片更快更可靠）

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

                    // 如果 MediaStore 未提供有效旋转，则回退到 ExifInterface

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
                    
                    // 如果旋转了 90 或 270 度，交换宽/高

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

                    // 2. 提取主色调 (色相)
                    // 解码一个小样本

                    var avgColor = 0
                    try {
                        val colorOptions = android.graphics.BitmapFactory.Options().apply {
                            inJustDecodeBounds = false
                            inSampleSize = 32 // 大幅降采样

                        }
                        context.contentResolver.openInputStream(uri)?.use { inputStream ->
                            val bitmap = android.graphics.BitmapFactory.decodeStream(inputStream, null, colorOptions)
                            if (bitmap != null) {
                                // 中心区域的简单平均

                                val cx = bitmap.width / 2
                                val cy = bitmap.height / 2
                                val pixel = bitmap.getPixel(cx, cy)
                                
                                // 转换为 HSV 以获取色相

                                val hsv = FloatArray(3)
                                android.graphics.Color.colorToHSV(pixel, hsv)
                                avgColor = hsv[0].toInt() // 色相范围 [0 .. 360)

                                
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
            // 交换项目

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

                // 创建 Bitmap
                // 限制大小以避免 OOM？目前尝试全尺寸。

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

                // 保存到 MediaStore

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
                // 使用区块拼图布局 (Block Mosaic Layout)
                // 这保证了完美的长宽比、全宽且无缝隙。

                
                val columns = _uiState.value.targetColumns
                val boundsMap = MosaicAlgorithm.createBlockMosaicLayout(allPhotos, lastWidth, columns)
                
                // 根据边界计算总高度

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
