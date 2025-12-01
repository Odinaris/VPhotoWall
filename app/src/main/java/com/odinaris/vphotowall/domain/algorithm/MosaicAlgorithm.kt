package com.odinaris.vphotowall.domain.algorithm

import android.graphics.RectF
import com.odinaris.vphotowall.domain.model.LayoutNode
import com.odinaris.vphotowall.domain.model.PhotoItem
import kotlin.math.abs
import kotlin.math.ln

object MosaicAlgorithm {

    /**
     * Sorts photos to keep related ones together.
     * Currently sorts by timestamp.
     */
    fun sortPhotos(photos: List<PhotoItem>): List<PhotoItem> {
        return photos.sortedBy { it.timestamp }
    }

    /**
     * Generates a Block Mosaic layout.
     * Builds the layout row by row (block by block).
     * For each block, it finds the best arrangement of k photos to match a target aspect ratio.
     *
     * @param photos The list of photos to layout.
     * @param width The width of the container.
     * @param columns The target number of columns (density).
     * @return A Map of PhotoItem to RectF.
     */
    fun createBlockMosaicLayout(photos: List<PhotoItem>, width: Float, columns: Float): Map<PhotoItem, RectF> {
        val results = mutableMapOf<PhotoItem, RectF>()
        if (photos.isEmpty()) return results
        
        val targetRowHeight = width / columns.coerceAtLeast(1.0f)
        val targetAspectRatio = width / targetRowHeight
        
        var currentIndex = 0
        var currentY = 0f
        
        while (currentIndex < photos.size) {
            // Look ahead to find best block
            var bestK = 1
            var bestLayout: LayoutNode? = null
            var bestError = Float.MAX_VALUE
            
            val maxK = 6.coerceAtMost(photos.size - currentIndex)
            
            for (k in 1..maxK) {
                val subPhotos = photos.subList(currentIndex, currentIndex + k)
                val layouts = generateAllLayouts(subPhotos)
                
                // Find layout closest to targetAspectRatio
                val bestForK = layouts.minByOrNull { 
                    abs(ln(it.aspectRatio / targetAspectRatio)) 
                }
                
                if (bestForK != null) {
                    val error = abs(ln(bestForK.aspectRatio / targetAspectRatio))
                    // Bias slightly towards more photos to avoid single-photo rows unless necessary
                    // Error / k^0.5 ? No, just simple error for now.
                    // Or maybe penalize very small k if error is similar.
                    
                    if (error < bestError) {
                        bestError = error
                        bestK = k
                        bestLayout = bestForK
                    }
                }
            }
            
            // Render the best block
            if (bestLayout != null) {
                // Calculate actual height for this block to fit width
                val blockHeight = width / bestLayout.aspectRatio
                
                // Render the layout into the rect (0, currentY, width, currentY + blockHeight)
                renderLayoutNode(bestLayout, 0f, currentY, width, blockHeight, results)
                
                currentY += blockHeight
                currentIndex += bestK
            } else {
                // Should not happen, fallback to single photo
                val photo = photos[currentIndex]
                val h = width / photo.aspectRatio
                results[photo] = RectF(0f, currentY, width, currentY + h)
                currentY += h
                currentIndex++
            }
        }
        
        return results
    }
    
    // Helper to generate all possible binary tree layouts for a list of photos
    private fun generateAllLayouts(photos: List<PhotoItem>): List<LayoutNode> {
        if (photos.size == 1) {
            return listOf(LayoutNode.LeafNode(photos[0]))
        }
        
        val results = mutableListOf<LayoutNode>()
        
        // Try all split points
        for (i in 1 until photos.size) {
            val leftPhotos = photos.subList(0, i)
            val rightPhotos = photos.subList(i, photos.size)
            
            val leftLayouts = generateAllLayouts(leftPhotos)
            val rightLayouts = generateAllLayouts(rightPhotos)
            
            for (l in leftLayouts) {
                for (r in rightLayouts) {
                    // Combine Vertically (Split Line Vertical, children side-by-side)
                    // AR = AR_l + AR_r
                    results.add(LayoutNode.SplitNode(l, r, true)) 
                    
                    // Combine Horizontally (Split Line Horizontal, children top-bottom)
                    // AR = (AR_t * AR_b) / (AR_t + AR_b)
                    results.add(LayoutNode.SplitNode(l, r, false))
                }
            }
        }
        return results
    }
    
    private fun renderLayoutNode(node: LayoutNode, x: Float, y: Float, w: Float, h: Float, results: MutableMap<PhotoItem, RectF>) {
        when (node) {
            is LayoutNode.LeafNode -> {
                results[node.photo] = RectF(x, y, x + w, y + h)
            }
            is LayoutNode.SplitNode -> {
                if (node.isVertical) {
                    // Vertical Split (Side-by-Side). Children: Left, Right.
                    // Widths are proportional to Aspect Ratios.
                    // W_l = W * (AR_l / (AR_l + AR_r))
                    val arL = node.leftChild.aspectRatio
                    val arR = node.rightChild.aspectRatio
                    val splitW = w * (arL / (arL + arR))
                    
                    renderLayoutNode(node.leftChild, x, y, splitW, h, results)
                    renderLayoutNode(node.rightChild, x + splitW, y, w - splitW, h, results)
                } else {
                    // Horizontal Split (Top-Bottom). Children: Top, Bottom.
                    // Heights are proportional to Inverse Aspect Ratios (or just Heights).
                    // H_t = H * (H_t_ideal / H_total_ideal)
                    // H_ideal = W / AR.
                    // H_t_ideal = W / AR_t. H_b_ideal = W / AR_b.
                    // Ratio = (1/AR_t) / (1/AR_t + 1/AR_b) = AR_b / (AR_t + AR_b).
                    
                    val arT = node.leftChild.aspectRatio
                    val arB = node.rightChild.aspectRatio
                    val splitH = h * (arB / (arT + arB))
                    
                    renderLayoutNode(node.leftChild, x, y, w, splitH, results)
                    renderLayoutNode(node.rightChild, x, y + splitH, w, h - splitH, results)
                }
            }
        }
    }
}
