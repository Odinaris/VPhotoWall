package com.odinaris.vphotowall.domain.model

import androidx.compose.ui.graphics.Color

data class PhotoItem(
    val id: String,
    val aspectRatio: Float, // width / height
    val timestamp: Long,
    val url: String? = null,
    val avgColor: Int = 0 // Color Int (Hue)
)
