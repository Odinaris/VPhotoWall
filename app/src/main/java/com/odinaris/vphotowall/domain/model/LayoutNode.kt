package com.odinaris.vphotowall.domain.model

sealed class LayoutNode {
    abstract val aspectRatio: Float

    data class LeafNode(
        val photo: PhotoItem
    ) : LayoutNode() {
        override val aspectRatio: Float = photo.aspectRatio
    }

    data class SplitNode(
        val leftChild: LayoutNode,
        val rightChild: LayoutNode,
        val isVertical: Boolean // true = 垂直分割 (上/下), false = 水平分割 (左/右)

    ) : LayoutNode() {
        
        override val aspectRatio: Float
            get() = if (isVertical) {
                // 垂直分割 (左 / 右): 高度相同，宽度相加
                // R_total = (W1 + W2) / H
                // W1 = H * R1, W2 = H * R2
                // R_total = (H*R1 + H*R2) / H = R1 + R2
                leftChild.aspectRatio + rightChild.aspectRatio
            } else {
                // 水平分割 (上 / 下): 宽度相同，高度相加
                // R_total = W / (H1 + H2)
                // H1 = W / R1, H2 = W / R2
                // R_total = W / (W/R1 + W/R2) = 1 / (1/R1 + 1/R2) = (R1 * R2) / (R1 + R2)
                (leftChild.aspectRatio * rightChild.aspectRatio) / (leftChild.aspectRatio + rightChild.aspectRatio)
            }
    }
}
