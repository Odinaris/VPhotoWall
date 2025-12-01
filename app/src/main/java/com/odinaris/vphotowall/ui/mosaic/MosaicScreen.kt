package com.odinaris.vphotowall.ui.mosaic

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border

import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Share
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.TextButton
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImage

@Composable
fun MosaicScreen(
    viewModel: MosaicViewModel = viewModel()
) {
    val uiState by viewModel.uiState.collectAsState()
    val context = LocalContext.current
    
    // Photo Picker (Legacy ACTION_PICK for maximum compatibility on emulators/devices where SAF is buggy)
    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult(),
        onResult = { result ->
            if (result.resultCode == android.app.Activity.RESULT_OK) {
                val data = result.data
                val uris = mutableListOf<android.net.Uri>()
                
                // Handle multiple selection
                if (data?.clipData != null) {
                    val clipData = data.clipData
                    for (i in 0 until clipData!!.itemCount) {
                        uris.add(clipData.getItemAt(i).uri)
                    }
                } 
                // Handle single selection
                else if (data?.data != null) {
                    uris.add(data.data!!)
                }
                
                if (uris.isNotEmpty()) {
                    viewModel.addPhotos(uris, context)
                }
            }
        }
    )
    
    // Drag state
    var draggedPhotoId by remember { mutableStateOf<String?>(null) }
    var dragOffset by remember { mutableStateOf(Offset.Zero) }
    var dragStartPosition by remember { mutableStateOf(Offset.Zero) }

    Scaffold(
        topBar = {
            @OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
            androidx.compose.material3.TopAppBar(
                title = { Text("VPhotoWall") },
                actions = {
                    androidx.compose.material3.IconButton(onClick = { viewModel.exportMosaic(context) }) {
                        Icon(
                            imageVector = androidx.compose.material.icons.Icons.Default.Share, // Using Share icon for Export
                            contentDescription = "Export to Gallery"
                        )
                    }
                }
            )
        },
        floatingActionButton = {
            FloatingActionButton(
                onClick = {
                    try {
                        android.widget.Toast.makeText(context, "Opening Gallery (Legacy)...", android.widget.Toast.LENGTH_SHORT).show()
                        val intent = android.content.Intent(android.content.Intent.ACTION_PICK, android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI)
                        intent.putExtra(android.content.Intent.EXTRA_ALLOW_MULTIPLE, true)
                        // Some devices need this to allow multiple selection in ACTION_PICK
                        intent.type = "image/*" 
                        photoPickerLauncher.launch(intent)
                    } catch (e: Exception) {
                        android.widget.Toast.makeText(context, "Error opening gallery: ${e.message}", android.widget.Toast.LENGTH_LONG).show()
                    }
                }
            ) {
                Icon(Icons.Default.Add, contentDescription = "Add Photos")
            }
        },
        bottomBar = {
            androidx.compose.material3.BottomAppBar(
                containerColor = androidx.compose.material3.MaterialTheme.colorScheme.surfaceContainer
            ) {
                Column(
                    modifier = Modifier
                        .padding(horizontal = 16.dp)
                        .fillMaxSize(),
                    verticalArrangement = androidx.compose.foundation.layout.Arrangement.Center
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = androidx.compose.foundation.layout.Arrangement.SpaceBetween,
                        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Density: ${uiState.targetColumns.toInt()}",
                            style = androidx.compose.material3.MaterialTheme.typography.labelMedium
                        )
                        
                        androidx.compose.material3.TextButton(onClick = { viewModel.toggleSortOrder() }) {
                            Text("Sort: ${uiState.sortOrder.name}")
                        }
                    }
                    
                    androidx.compose.material3.Slider(
                        value = uiState.targetColumns,
                        onValueChange = { viewModel.onTargetColumnsChanged(it) },
                        valueRange = 1f..10f,
                        steps = 8
                    )
                }
            }
        }
    ) { innerPadding ->
        BoxWithConstraints(
            modifier = Modifier
                .padding(innerPadding)
                .fillMaxSize()
        ) {
            val width = constraints.maxWidth
            // We don't use constraints.maxHeight for layout anymore, we scroll.
            
            // Convert to float pixels for the algorithm
            val density = LocalDensity.current
            val widthPx = with(density) { width.toFloat() }

            LaunchedEffect(width) {
                viewModel.onCanvasWidthChanged(widthPx)
            }

            if (uiState.isLoading) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
            } else {
                // Scrollable Container
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                ) {
                    // The Mosaic Surface
                    // Height is determined by the algorithm
                    val heightDp = with(density) { uiState.requiredHeight.toDp() }
                    
                    Box(
                        modifier = Modifier
                            .size(width = with(density) { width.toDp() }, height = heightDp)
                            .pointerInput(Unit) {
                                detectDragGesturesAfterLongPress(
                                    onDragStart = { offset ->
                                        // Find which photo is under the touch point
                                        val photo = uiState.photos.find { 
                                            it.bounds.contains(offset.x, offset.y) 
                                        }
                                        if (photo != null) {
                                            draggedPhotoId = photo.photo.id
                                            dragStartPosition = offset
                                            dragOffset = Offset.Zero
                                        }
                                    },
                                    onDrag = { change, dragAmount ->
                                        change.consume()
                                        dragOffset += dragAmount
                                    },
                                    onDragEnd = {
                                        val draggedId = draggedPhotoId
                                        if (draggedId != null) {
                                            val dropPosition = dragStartPosition + dragOffset
                                            // Find target
                                            val targetPhoto = uiState.photos.find {
                                                it.bounds.contains(dropPosition.x, dropPosition.y)
                                            }
                                            
                                            if (targetPhoto != null && targetPhoto.photo.id != draggedId) {
                                                viewModel.onPhotoSwapped(draggedId, targetPhoto.photo.id)
                                            }
                                        }
                                        draggedPhotoId = null
                                        dragOffset = Offset.Zero
                                    },
                                    onDragCancel = {
                                        draggedPhotoId = null
                                        dragOffset = Offset.Zero
                                    }
                                )
                            }
                    ) {
                        uiState.photos.forEach { renderable ->
                            val isDragged = renderable.photo.id == draggedPhotoId
                            val rect = renderable.bounds
                            
                            // Convert back to Dp for Compose
                            val xDp = with(density) { rect.left.toDp() }
                            val yDp = with(density) { rect.top.toDp() }
                            val wDp = with(density) { (rect.right - rect.left).toDp() }
                            val hDp = with(density) { (rect.bottom - rect.top).toDp() }
                            
                            // Apply offset if dragged
                            val currentOffset = if (isDragged) {
                                with(density) {
                                    Offset(dragOffset.x.toDp().value, dragOffset.y.toDp().value)
                                }
                            } else {
                                Offset.Zero
                            }
                            
                            // Z-Index: Dragged item on top
                            val zIndex = if (isDragged) 1f else 0f

                            Box(
                                modifier = Modifier
                                    .offset(x = xDp + currentOffset.x.dp, y = yDp + currentOffset.y.dp)
                                    .size(width = wDp, height = hDp)
                                    .zIndex(zIndex)
                                    .background(Color.LightGray) // Background while loading
                                    .border(1.dp, Color.White), // Add a thin border to see edges
                                contentAlignment = Alignment.Center
                            ) {
                                AsyncImage(
                                    model = coil.request.ImageRequest.Builder(LocalContext.current)
                                        .data(renderable.photo.url)
                                        .crossfade(true)
                                        .build(),
                                    contentDescription = null,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize(),
                                    onState = { _ ->
                                        // Optional: Log state or handle error
                                        // if (state is coil.compose.AsyncImagePainter.State.Error) { ... }
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
