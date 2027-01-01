package com.qingcheng.mask.domain.usecase

import com.qingcheng.mask.data.susfs.SuSFSRepository

class GetSuSFSStatusUseCase(private val repository: SuSFSRepository) {
    suspend operator fun invoke() = repository.getStatus()
}

