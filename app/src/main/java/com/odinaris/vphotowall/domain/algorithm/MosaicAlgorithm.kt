package com.odinaris.vphotowall.domain.algorithm

import android.graphics.RectF
import com.odinaris.vphotowall.domain.model.LayoutNode
import com.odinaris.vphotowall.domain.model.PhotoItem
import kotlin.math.abs
import kotlin.math.ln

object MosaicAlgorithm {

    /**
     * 对照片进行排序，将相关的照片放在一起。
     * 目前按时间戳排序。
     */
    fun sortPhotos(photos: List<PhotoItem>): List<PhotoItem> {
        return photos.sortedBy { it.timestamp }
    }

    /**
     * 生成区块拼图布局 (Block Mosaic Layout)。
     * 逐行（逐块）构建布局。
     * 对于每个区块，它会找到 k 张照片的最佳排列方式，以匹配目标长宽比。
     *
     * @param photos 要布局的照片列表。
     * @param width 容器的宽度。
     * @param columns 目标列数（密度）。
     * @return PhotoItem 到 RectF 的映射表。
     */
    fun createBlockMosaicLayout(photos: List<PhotoItem>, width: Float, columns: Float): Map<PhotoItem, RectF> {
        val results = mutableMapOf<PhotoItem, RectF>()
        if (photos.isEmpty()) return results
        
        val targetRowHeight = width / columns.coerceAtLeast(1.0f)
        val targetAspectRatio = width / targetRowHeight
        
        var currentIndex = 0
        var currentY = 0f
        
        while (currentIndex < photos.size) {
            // 向前查找最佳区块

            var bestK = 1
            var bestLayout: LayoutNode? = null
            var bestError = Float.MAX_VALUE
            
            val maxK = 6.coerceAtMost(photos.size - currentIndex)
            
            for (k in 1..maxK) {
                val subPhotos = photos.subList(currentIndex, currentIndex + k)
                val layouts = generateAllLayouts(subPhotos)
                
                // 找到最接近目标长宽比的布局

                val bestForK = layouts.minByOrNull { 
                    abs(ln(it.aspectRatio / targetAspectRatio)) 
                }
                
                if (bestForK != null) {
                    val error = abs(ln(bestForK.aspectRatio / targetAspectRatio))
                    // 稍微偏向于更多的照片，以避免非必要的单张照片行
                    // Error / k^0.5 ? 不，目前只用简单的误差。
                    // 或者如果误差相似，可以惩罚非常小的 k。
                    
                    if (error < bestError) {
                        bestError = error
                        bestK = k
                        bestLayout = bestForK
                    }
                }
            }
            
            // 渲染最佳区块

            if (bestLayout != null) {
                // 计算该区块适应宽度的实际高度

                val blockHeight = width / bestLayout.aspectRatio
                
                // 将布局渲染到矩形区域 (0, currentY, width, currentY + blockHeight)

                renderLayoutNode(bestLayout, 0f, currentY, width, blockHeight, results)
                
                currentY += blockHeight
                currentIndex += bestK
            } else {
                // 不应该发生，回退到单张照片

                val photo = photos[currentIndex]
                val h = width / photo.aspectRatio
                results[photo] = RectF(0f, currentY, width, currentY + h)
                currentY += h
                currentIndex++
            }
        }
        
        return results
    }
    
    // 辅助函数：为一组照片生成所有可能的二叉树布局

    private fun generateAllLayouts(photos: List<PhotoItem>): List<LayoutNode> {
        if (photos.size == 1) {
            return listOf(LayoutNode.LeafNode(photos[0]))
        }
        
        val results = mutableListOf<LayoutNode>()
        
        // 尝试所有分割点

        for (i in 1 until photos.size) {
            val leftPhotos = photos.subList(0, i)
            val rightPhotos = photos.subList(i, photos.size)
            
            val leftLayouts = generateAllLayouts(leftPhotos)
            val rightLayouts = generateAllLayouts(rightPhotos)
            
            for (l in leftLayouts) {
                for (r in rightLayouts) {
                    // 垂直合并（分割线垂直，子节点并排）
                    // AR = AR_l + AR_r
                    results.add(LayoutNode.SplitNode(l, r, true)) 
                    
                    // 水平合并（分割线水平，子节点上下排列）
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
                    // 垂直分割（并排）。子节点：左，右。
                    // 宽度与长宽比成正比。
                    // W_l = W * (AR_l / (AR_l + AR_r))
                    val arL = node.leftChild.aspectRatio
                    val arR = node.rightChild.aspectRatio
                    val splitW = w * (arL / (arL + arR))
                    
                    renderLayoutNode(node.leftChild, x, y, splitW, h, results)
                    renderLayoutNode(node.rightChild, x + splitW, y, w - splitW, h, results)
                } else {
                    // 水平分割（上下）。子节点：上，下。
                    // 高度与长宽比的倒数成正比（或者直接与高度成正比）。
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
