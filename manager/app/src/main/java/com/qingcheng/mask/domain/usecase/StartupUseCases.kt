package com.qingcheng.mask.domain.usecase

import com.qingcheng.mask.data.startup.StartupRepository

class ObserveStartupStateUseCase(
    private val repository: StartupRepository,
) {
    operator fun invoke() = repository.state
}
