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
        val isVertical: Boolean // true = vertical split (top/bottom), false = horizontal split (left/right)
    ) : LayoutNode() {
        
        override val aspectRatio: Float
            get() = if (isVertical) {
                // Vertical split (Left / Right): heights are same, widths add up
                // R_total = (W1 + W2) / H
                // W1 = H * R1, W2 = H * R2
                // R_total = (H*R1 + H*R2) / H = R1 + R2
                leftChild.aspectRatio + rightChild.aspectRatio
            } else {
                // Horizontal split (Top / Bottom): widths are same, heights add up
                // R_total = W / (H1 + H2)
                // H1 = W / R1, H2 = W / R2
                // R_total = W / (W/R1 + W/R2) = 1 / (1/R1 + 1/R2) = (R1 * R2) / (R1 + R2)
                (leftChild.aspectRatio * rightChild.aspectRatio) / (leftChild.aspectRatio + rightChild.aspectRatio)
            }
    }
}
