package com.qingcheng.mask.domain.usecase

import com.qingcheng.mask.data.AppSettingsRepository
import com.qingcheng.mask.data.startup.ApplicationInitializationRepository
import com.qingcheng.mask.data.startup.StartupRepository

class InitializeApplicationUseCase(
    private val settingsRepository: AppSettingsRepository,
    private val startupRepository: StartupRepository,
    private val initializationRepository: ApplicationInitializationRepository,
) {
    suspend operator fun invoke() {
        runCatching {
            settingsRepository.preload()
            initializationRepository.initialize()
        }.onSuccess {
            startupRepository.markReady()
        }.onFailure { error ->
            startupRepository.markFailed(error)
        }
    }
}
