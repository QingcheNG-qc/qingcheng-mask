package com.qingcheng.mask.domain.usecase

import com.qingcheng.mask.data.update.ManagerUpdateRepository
import com.qingcheng.mask.domain.model.ManagerUpdateChannel
import com.qingcheng.mask.domain.model.ManagerUpdateInfo

class CheckManagerUpdateUseCase(
    private val repository: ManagerUpdateRepository,
) {
    suspend operator fun invoke(channel: ManagerUpdateChannel): ManagerUpdateInfo? =
        when (channel) {
            ManagerUpdateChannel.STABLE -> repository.checkStableUpdate()
            ManagerUpdateChannel.BETA -> repository.checkBetaUpdate()
        }
}
