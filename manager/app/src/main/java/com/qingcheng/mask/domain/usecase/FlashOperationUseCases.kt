package com.qingcheng.mask.domain.usecase

import com.qingcheng.mask.data.flash.FlashRepository
import com.qingcheng.mask.domain.model.FlashOperation

class ExecuteFlashOperationUseCase(private val repository: FlashRepository) {
    operator fun invoke(operation: FlashOperation) = repository.execute(operation)
}
