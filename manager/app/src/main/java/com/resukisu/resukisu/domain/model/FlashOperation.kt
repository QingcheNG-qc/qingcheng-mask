package com.resukisu.resukisu.domain.model

sealed interface FlashOperation {
    data class Boot(
        val bootUri: String?,
        val lkm: LkmSelection = LkmSelection.KmiNone,
        val ota: Boolean,
        val partition: String?,
        val allowShell: Boolean = false,
        val enableAdb: Boolean = false,
        val forceBackup: Boolean = false,
        /** Comma-separated module names to block at boot; null leaves the ksud default alone. */
        val blockModules: String? = null,
    ) : FlashOperation

    data class Module(val uri: String) : FlashOperation
    data object Restore : FlashOperation
    data object Uninstall : FlashOperation
}

sealed interface FlashOperationUpdate {
    data class Output(val line: String) : FlashOperationUpdate
    data class ErrorOutput(val line: String) : FlashOperationUpdate
    data class Completed(val showReboot: Boolean, val code: Int) : FlashOperationUpdate
}
