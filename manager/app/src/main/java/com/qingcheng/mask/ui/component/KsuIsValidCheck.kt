package com.qingcheng.mask.ui.component

import androidx.compose.runtime.Composable
import com.qingcheng.mask.domain.model.KernelStatus

@Composable
inline fun KsuIsValid(
    status: KernelStatus,
    content: @Composable () -> Unit
) {
    if (status.isFullFeatured)
        content()
}
