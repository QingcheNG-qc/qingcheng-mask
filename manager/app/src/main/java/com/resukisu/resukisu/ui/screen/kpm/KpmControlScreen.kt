package com.resukisu.resukisu.ui.screen.kpm

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.add
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberTopAppBarState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.resukisu.resukisu.R
import com.resukisu.resukisu.data.kpm.KpmCommandResult
import com.resukisu.resukisu.data.kpm.KpmControlRepository
import com.resukisu.resukisu.data.legacy.LegacyPatchRepository
import com.resukisu.resukisu.ui.component.settings.AppBackButton
import com.resukisu.resukisu.ui.component.settings.SegmentedColumn
import com.resukisu.resukisu.ui.navigation.LocalNavigator
import com.resukisu.resukisu.ui.theme.blurEffect
import com.resukisu.resukisu.ui.theme.blurSource
import com.resukisu.resukisu.ui.util.adaptiveScaffoldWindowInsets
import kotlinx.coroutines.launch
import org.koin.compose.koinInject
import java.util.Locale

/** Subcommands qc-kpmctl accepts; anything else never reaches the binary. */
private val ALLOWED_SUBCOMMANDS =
    setOf("hello", "list", "load", "unload", "ctl0", "status", "set_uids")

/**
 * Runtime console for KernelPatch modules (KPM) on kernels patched by the 4.x flow.
 *
 * Every command is logged with the exact command line so users can replay it from adb
 * if they want to. Load/unload always go through a confirmation dialog: they mutate the
 * running kernel, even though a wrong path or name simply fails.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun KpmControlScreen() {
    val kpmRepository = koinInject<KpmControlRepository>()
    val legacyRepository = koinInject<LegacyPatchRepository>()
    val navigator = LocalNavigator.current
    val scope = rememberCoroutineScope()

    val screenTitle = stringResource(R.string.kpm_control_title)
    val connectionSection = stringResource(R.string.kpm_section_connection)
    val actionsSection = stringResource(R.string.kpm_section_actions)
    val targetsSection = stringResource(R.string.kpm_section_targets)
    val uidsSection = stringResource(R.string.kpm_section_uids)
    val advancedSection = stringResource(R.string.kpm_section_advanced)
    val logSection = stringResource(R.string.kpm_section_log)
    val keyLabel = stringResource(R.string.legacy_patch_superkey)
    val keyInvalid = stringResource(R.string.legacy_patch_superkey_invalid)
    val probeLabel = stringResource(R.string.kpm_probe)
    val listLabel = stringResource(R.string.kpm_list)
    val statusLabel = stringResource(R.string.kpm_status)
    val loadLabel = stringResource(R.string.kpm_load)
    val loadSummary = stringResource(R.string.kpm_load_summary)
    val unloadLabel = stringResource(R.string.kpm_unload)
    val unloadSummary = stringResource(R.string.kpm_unload_summary)
    val uidsLabel = stringResource(R.string.kpm_uids)
    val uidsSummary = stringResource(R.string.kpm_uids_summary)
    val uidsInvalid = stringResource(R.string.kpm_uids_invalid)
    val uidsWarningTpl = stringResource(R.string.kpm_uids_warning)
    val uidsUnresolvedTpl = stringResource(R.string.kpm_uids_unresolved)
    val rawLabel = stringResource(R.string.kpm_raw)
    val rawSummary = stringResource(R.string.kpm_raw_summary)
    val rawInvalid = stringResource(R.string.kpm_raw_invalid)
    val runLabel = stringResource(R.string.kpm_run)
    val logEmpty = stringResource(R.string.kpm_log_empty)
    val unsupported = stringResource(R.string.kpm_unsupported)
    val connected = stringResource(R.string.kpm_connection_ready)
    val keyPersistFailed = stringResource(R.string.kpm_key_persist_failed)

    val topAppBarState = rememberTopAppBarState()
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior(topAppBarState)

    val available = remember { kpmRepository.binaryAvailable() }

    var busy by remember { mutableStateOf(false) }
    var log by remember { mutableStateOf("") }
    var key by remember { mutableStateOf(legacyRepository.superkey()) }
    var probeText by remember { mutableStateOf<String?>(null) }
    var loadPath by remember { mutableStateOf("") }
    var unloadName by remember { mutableStateOf("") }
    var uidsInput by remember { mutableStateOf("") }
    var uidsHint by remember { mutableStateOf("") }
    var rawInput by remember { mutableStateOf("") }
    var showLoadConfirm by remember { mutableStateOf(false) }
    var showUnloadConfirm by remember { mutableStateOf(false) }

    val keyValid = key.trim().length in 8..63 && key.trim().matches(Regex("[A-Za-z0-9]+"))
    val loadPathValid = loadPath.trim().isNotEmpty()
    val unloadNameValid = unloadName.trim().isNotEmpty()
    val rawTokens = rawInput.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
    val rawValid = rawTokens.isNotEmpty() && rawTokens[0] in ALLOWED_SUBCOMMANDS
    val canRun = available && keyValid && !busy

    fun appendLog(command: String, output: String) {
        log = buildString {
            append(log)
            if (isNotEmpty()) append("\n\n")
            append("$ ")
            append(command)
            append('\n')
            append(output.ifEmpty { "(no output)" })
        }
    }

    fun runCommand(block: suspend () -> KpmCommandResult) {
        if (!canRun) return
        busy = true
        scope.launch {
            try {
                if (!legacyRepository.setSuperkey(key.trim())) {
                    appendLog("qc-kpmctl", keyPersistFailed)
                    return@launch
                }
                val result = block()
                appendLog(result.command, result.output)
                if (result.command.endsWith(" hello")) {
                    probeText = result.output.ifEmpty { null }
                }
            } catch (t: Throwable) {
                appendLog("qc-kpmctl", t.message ?: t.javaClass.simpleName)
            } finally {
                busy = false
            }
        }
    }

    Scaffold(
        contentWindowInsets = adaptiveScaffoldWindowInsets(),
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            LargeFlexibleTopAppBar(
                modifier = Modifier.blurEffect(),
                title = { Text(screenTitle) },
                navigationIcon = {
                    AppBackButton(onClick = { navigator.pop() })
                },
                windowInsets = TopAppBarDefaults.windowInsets.add(WindowInsets(left = 12.dp)),
                scrollBehavior = scrollBehavior,
            )
        },
        containerColor = MaterialTheme.colorScheme.background,
    ) { paddingValues ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .nestedScroll(scrollBehavior.nestedScrollConnection)
                .blurSource(),
            contentPadding = PaddingValues(
                top = paddingValues.calculateTopPadding() + 8.dp,
                bottom = paddingValues.calculateBottomPadding() + 24.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                SegmentedColumn(title = connectionSection) {
                    item {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Text(
                                text = if (available) connected else unsupported,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            OutlinedTextField(
                                value = key,
                                onValueChange = { key = it },
                                modifier = Modifier.fillMaxWidth(),
                                label = { Text(keyLabel) },
                                singleLine = true,
                                enabled = !busy,
                                isError = !keyValid,
                                supportingText = if (!keyValid) {
                                    { Text(keyInvalid) }
                                } else {
                                    null
                                },
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(
                                    onClick = {
                                        runCommand { kpmRepository.hello(key.trim()) }
                                    },
                                    enabled = canRun,
                                ) {
                                    Text(probeLabel)
                                }
                            }
                            probeText?.let { text ->
                                Spacer(modifier = Modifier.height(8.dp))
                                SelectionContainer {
                                    Text(
                                        text = text,
                                        style = MaterialTheme.typography.bodySmall,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            item {
                SegmentedColumn(title = actionsSection) {
                    item {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(
                                    onClick = {
                                        runCommand { kpmRepository.list(key.trim()) }
                                    },
                                    enabled = canRun,
                                ) {
                                    Text(listLabel)
                                }
                                Button(
                                    onClick = {
                                        runCommand { kpmRepository.status(key.trim()) }
                                    },
                                    enabled = canRun,
                                ) {
                                    Text(statusLabel)
                                }
                            }
                        }
                    }
                }
            }

            item {
                SegmentedColumn(title = targetsSection) {
                    item {
                        Column(modifier = Modifier.padding(16.dp)) {
                            OutlinedTextField(
                                value = loadPath,
                                onValueChange = { loadPath = it },
                                modifier = Modifier.fillMaxWidth(),
                                label = { Text(loadLabel) },
                                singleLine = true,
                                enabled = !busy,
                                isError = loadPath.isNotEmpty() && !loadPathValid,
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = loadSummary,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            Button(
                                onClick = { showLoadConfirm = true },
                                enabled = canRun && loadPathValid,
                            ) {
                                Text(loadLabel)
                            }
                        }
                    }
                    item {
                        Column(modifier = Modifier.padding(16.dp)) {
                            OutlinedTextField(
                                value = unloadName,
                                onValueChange = { unloadName = it },
                                modifier = Modifier.fillMaxWidth(),
                                label = { Text(unloadLabel) },
                                singleLine = true,
                                enabled = !busy,
                                isError = unloadName.isNotEmpty() && !unloadNameValid,
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = unloadSummary,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            Button(
                                onClick = { showUnloadConfirm = true },
                                enabled = canRun && unloadNameValid,
                            ) {
                                Text(unloadLabel)
                            }
                        }
                    }
                }
            }

            item {
                SegmentedColumn(title = uidsSection) {
                    item {
                        Column(modifier = Modifier.padding(16.dp)) {
                            OutlinedTextField(
                                value = uidsInput,
                                onValueChange = { uidsInput = it },
                                modifier = Modifier.fillMaxWidth(),
                                label = { Text(uidsLabel) },
                                enabled = !busy,
                                isError = uidsHint.startsWith("!"),
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = uidsSummary,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            if (uidsHint.isNotEmpty()) {
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = uidsHint.removePrefix("!"),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (uidsHint.startsWith("!")) {
                                        MaterialTheme.colorScheme.error
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                )
                            }
                            Spacer(modifier = Modifier.height(8.dp))
                            Button(
                                onClick = {
                                    if (!canRun) return@Button
                                    busy = true
                                    scope.launch {
                                        try {
                                            if (!legacyRepository.setSuperkey(key.trim())) {
                                                appendLog("qc-kpmctl", keyPersistFailed)
                                                return@launch
                                            }
                                            val resolved =
                                                kpmRepository.resolveUids(uidsInput)
                                            if (resolved.csv.isEmpty()) {
                                                uidsHint = "!$uidsInvalid"
                                                return@launch
                                            }
                                            val warnings = StringBuilder()
                                            if (resolved.unresolved.isNotEmpty()) {
                                                warnings.append(
                                                    String.format(
                                                        Locale.getDefault(),
                                                        uidsUnresolvedTpl,
                                                        resolved.unresolved.joinToString(", "),
                                                    ),
                                                )
                                            }
                                            if (resolved.count > KpmControlRepository.MAX_UIDS) {
                                                if (warnings.isNotEmpty()) warnings.append('\n')
                                                warnings.append(
                                                    String.format(
                                                        Locale.getDefault(),
                                                        uidsWarningTpl,
                                                        resolved.count,
                                                    ),
                                                )
                                            }
                                            uidsHint = warnings.toString()
                                            val result =
                                                kpmRepository.setUids(key.trim(), resolved.csv)
                                            appendLog(result.command, result.output)
                                        } catch (t: Throwable) {
                                            appendLog(
                                                "qc-kpmctl",
                                                t.message ?: t.javaClass.simpleName,
                                            )
                                        } finally {
                                            busy = false
                                        }
                                    }
                                },
                                enabled = canRun && uidsInput.isNotBlank(),
                            ) {
                                Text(runLabel)
                            }
                        }
                    }
                }
            }

            item {
                SegmentedColumn(title = advancedSection) {
                    item {
                        Column(modifier = Modifier.padding(16.dp)) {
                            OutlinedTextField(
                                value = rawInput,
                                onValueChange = { rawInput = it },
                                modifier = Modifier.fillMaxWidth(),
                                label = { Text(rawLabel) },
                                enabled = !busy,
                                isError = rawInput.isNotBlank() && !rawValid,
                                supportingText = if (rawInput.isNotBlank() && !rawValid) {
                                    { Text(rawInvalid) }
                                } else {
                                    null
                                },
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = rawSummary,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            Button(
                                onClick = {
                                    runCommand { kpmRepository.raw(key.trim(), rawInput) }
                                },
                                enabled = canRun && rawValid,
                            ) {
                                Text(runLabel)
                            }
                        }
                    }
                }
            }

            item {
                SegmentedColumn(title = logSection) {
                    item {
                        SelectionContainer {
                            Text(
                                text = log.ifEmpty { logEmpty },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(16.dp),
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                }
            }

            item {
                if (showLoadConfirm) {
                    AlertDialog(
                        onDismissRequest = { showLoadConfirm = false },
                        title = { Text(stringResource(R.string.kpm_confirm_load_title)) },
                        text = {
                            Text(
                                stringResource(
                                    R.string.kpm_confirm_load,
                                    loadPath.trim(),
                                ),
                            )
                        },
                        confirmButton = {
                            TextButton(
                                onClick = {
                                    showLoadConfirm = false
                                    val path = loadPath.trim()
                                    runCommand { kpmRepository.load(key.trim(), path) }
                                },
                            ) {
                                Text(loadLabel)
                            }
                        },
                        dismissButton = {
                            TextButton(onClick = { showLoadConfirm = false }) {
                                Text(stringResource(R.string.kpm_cancel))
                            }
                        },
                    )
                }
            }

            item {
                if (showUnloadConfirm) {
                    AlertDialog(
                        onDismissRequest = { showUnloadConfirm = false },
                        title = { Text(stringResource(R.string.kpm_confirm_unload_title)) },
                        text = {
                            Text(
                                stringResource(
                                    R.string.kpm_confirm_unload,
                                    unloadName.trim(),
                                ),
                            )
                        },
                        confirmButton = {
                            TextButton(
                                onClick = {
                                    showUnloadConfirm = false
                                    val name = unloadName.trim()
                                    runCommand { kpmRepository.unload(key.trim(), name) }
                                },
                            ) {
                                Text(unloadLabel)
                            }
                        },
                        dismissButton = {
                            TextButton(onClick = { showUnloadConfirm = false }) {
                                Text(stringResource(R.string.kpm_cancel))
                            }
                        },
                    )
                }
            }
        }
    }
}
