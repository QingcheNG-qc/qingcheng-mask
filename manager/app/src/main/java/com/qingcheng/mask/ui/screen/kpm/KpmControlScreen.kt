package com.qingcheng.mask.ui.screen.kpm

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
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberTopAppBarState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.qingcheng.mask.R
import com.qingcheng.mask.data.kpm.KpmCommandResult
import com.qingcheng.mask.data.kpm.KpmControlRepository
import com.qingcheng.mask.data.kpm.KpmDiagnostics
import com.qingcheng.mask.data.legacy.LegacyPatchRepository
import com.qingcheng.mask.ui.component.settings.AppBackButton
import com.qingcheng.mask.ui.component.settings.SegmentedColumn
import com.qingcheng.mask.ui.navigation.LocalNavigator
import com.qingcheng.mask.ui.theme.blurEffect
import com.qingcheng.mask.ui.theme.blurSource
import com.qingcheng.mask.ui.util.adaptiveScaffoldWindowInsets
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
    val modeSection = stringResource(R.string.kpm_section_mode)
    val allAppsLabel = stringResource(R.string.kpm_all_apps)
    val allAppsSummary = stringResource(R.string.kpm_all_apps_summary)
    val wlLabel = stringResource(R.string.kpm_wl)
    val wlSummary = stringResource(R.string.kpm_wl_summary)
    val wlApply = stringResource(R.string.kpm_wl_apply)
    val wlClear = stringResource(R.string.kpm_wl_clear)
    val bootInstall = stringResource(R.string.kpm_boot_install)
    val bootRemove = stringResource(R.string.kpm_boot_remove)
    val bootRemovedText = stringResource(R.string.kpm_boot_removed)
    val rawLabel = stringResource(R.string.kpm_raw)
    val rawSummary = stringResource(R.string.kpm_raw_summary)
    val rawInvalid = stringResource(R.string.kpm_raw_invalid)
    val runLabel = stringResource(R.string.kpm_run)
    val logEmpty = stringResource(R.string.kpm_log_empty)
    val unsupported = stringResource(R.string.kpm_unsupported)
    val connected = stringResource(R.string.kpm_connection_ready)
    val keyPersistFailed = stringResource(R.string.kpm_key_persist_failed)
    val diagFailedText = stringResource(R.string.kpm_diag_status_failed)
    val diagBootlogEmpty = stringResource(R.string.kpm_diag_bootlog_empty)

    val topAppBarState = rememberTopAppBarState()
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior(topAppBarState)

    val available = remember { kpmRepository.binaryAvailable() }

    var busy by remember { mutableStateOf(false) }
    var log by remember { mutableStateOf("") }
    var key by remember { mutableStateOf(legacyRepository.superkey()) }
    var probeText by remember { mutableStateOf<String?>(null) }
    var statusWarning by remember { mutableStateOf<String?>(null) }
    var loadPath by remember { mutableStateOf("") }
    var unloadName by remember { mutableStateOf("") }
    var uidsInput by remember { mutableStateOf("") }
    var uidsHint by remember { mutableStateOf("") }
    var allMode by remember { mutableStateOf(false) }
    var remoteWlLoaded by remember { mutableStateOf(false) }
    var wlInput by remember { mutableStateOf("") }
    var bootHint by remember { mutableStateOf("") }
    var modeHint by remember { mutableStateOf("") }
    var rawInput by remember { mutableStateOf("") }
    var showLoadConfirm by remember { mutableStateOf(false) }
    var showUnloadConfirm by remember { mutableStateOf(false) }

    // Diagnostics / self-check state
    var diag by remember { mutableStateOf<KpmDiagnostics?>(null) }
    var diagHint by remember { mutableStateOf("") }
    var bootLogText by remember { mutableStateOf("") }
    var sysctlHint by remember { mutableStateOf("") }
    var avcEnabled by remember { mutableStateOf(true) }
    var avcHint by remember { mutableStateOf("") }
    var unameOn by remember { mutableStateOf(false) }
    var unameRelease by remember { mutableStateOf("") }
    var unameVersion by remember { mutableStateOf("") }
    var unameHint by remember { mutableStateOf("") }
    var hideBlEnabled by remember { mutableStateOf(false) }
    var hideBlHint by remember { mutableStateOf("") }

    val keyValid = key.trim().length in 8..63 && key.trim().matches(Regex("[A-Za-z0-9]+"))
    val loadPathValid = loadPath.trim().isNotEmpty()
    val unloadNameValid = unloadName.trim().isNotEmpty()
    val rawTokens = rawInput.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
    val rawValid = rawTokens.isNotEmpty() && rawTokens[0] in ALLOWED_SUBCOMMANDS
    val canRun = available && keyValid && !busy
    val invalidText = stringResource(R.string.kpm_spoof_uname_invalid)
    val appliedText = stringResource(R.string.kpm_spoof_hidebl_applied)
    val restoredText = stringResource(R.string.kpm_spoof_hidebl_restored)
    val modeSummary = probeText?.let { Regex("mode=([^ ]+) uids=(\\d+) wl=(\\d+)").find(it)?.value } ?: ""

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
                if (result.command.endsWith(" status")) {
                    val statusOk = !result.failed && result.output.contains("enabled=") && result.output.contains("wl_uids=")
                    probeText = result.output.ifEmpty { null }
                    remoteWlLoaded = statusOk
                    if (statusOk) {
                        allMode = result.output.contains("mode=all>=10000")
                        // A valid status with an empty list is authoritative and clears the local cache.
                        wlInput = Regex("wl_uids=([^ ]*)").find(result.output)?.groupValues?.get(1).orEmpty()
                        avcEnabled = result.output.contains("avc=on")
                        unameOn = Regex("(^| )uname=on( |$)").containsMatchIn(result.output)
                    }
                    statusWarning = when {
                        result.output.contains("WARN:path partial", ignoreCase = true) -> {
                            "qc-hide path hook 不完整（WARN:path partial）。常见原因：内核未开启 CONFIG_KALLSYMS_ALL=y，导致 do_filp_open/do_faccessat/show_mountinfo/show_vfsmnt/do_readlinkat 等静态符号无法解析；open/access/mounts/readlink 可能失效。可用 SUSFS 补充。"
                        }
                        result.output.contains("not loaded", ignoreCase = true) -> "qc-hide 未加载。"
                        result.output.isBlank() -> "状态为空（命令无输出）。"
                        else -> null
                    }
                }
            } catch (t: Throwable) {
                remoteWlLoaded = false
                appendLog("qc-kpmctl", t.message ?: t.javaClass.simpleName)
            } finally {
                busy = false
            }
        }
    }

    LaunchedEffect(available) {
        if (available) runCommand { kpmRepository.status(key.trim()) }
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
                            statusWarning?.let { warn ->
                                Spacer(modifier = Modifier.height(8.dp))
                                Text(
                                    text = warn,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.error,
                                )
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
                SegmentedColumn(title = stringResource(R.string.kpm_diag_title)) {
                    item {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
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
                                                val st = kpmRepository.status(key.trim())
                                                appendLog(st.command, st.output)
                                                val statusOk = !st.failed && st.output.contains("enabled=") &&
                                                    st.output.contains("wl_uids=")
                                                probeText = st.output.ifEmpty { null }
                                                remoteWlLoaded = statusOk
                                                if (statusOk) {
                                                    allMode = st.output.contains("mode=all>=10000")
                                                    wlInput = Regex("wl_uids=([^ ]*)").find(st.output)
                                                        ?.groupValues?.get(1).orEmpty()
                                                    avcEnabled = st.output.contains("avc=on")
                                                    unameOn = Regex("(^| )uname=on( |$)")
                                                        .containsMatchIn(st.output)
                                                }
                                                val d = kpmRepository.diagnostics(key.trim())
                                                diag = d
                                                hideBlEnabled = d.hideBl == "enabled"
                                                diagHint = if (statusOk) "" else diagFailedText
                                            } catch (t: Throwable) {
                                                diagHint = t.message ?: t.javaClass.simpleName
                                            } finally {
                                                busy = false
                                            }
                                        }
                                    },
                                    enabled = canRun,
                                ) { Text(stringResource(R.string.kpm_diag_refresh)) }
                                TextButton(
                                    onClick = {
                                        if (!canRun) return@TextButton
                                        busy = true
                                        scope.launch {
                                            try {
                                                val r = kpmRepository.readBootLog()
                                                bootLogText = r.output.ifEmpty { diagBootlogEmpty }
                                            } catch (t: Throwable) {
                                                bootLogText = t.message ?: t.javaClass.simpleName
                                            } finally {
                                                busy = false
                                            }
                                        }
                                    },
                                    enabled = canRun,
                                ) { Text(stringResource(R.string.kpm_diag_bootlog)) }
                                TextButton(
                                    onClick = {
                                        if (!canRun) return@TextButton
                                        busy = true
                                        scope.launch {
                                            try {
                                                val r = kpmRepository.restoreSysctl()
                                                sysctlHint = r.output
                                            } catch (t: Throwable) {
                                                sysctlHint = t.message ?: t.javaClass.simpleName
                                            } finally {
                                                busy = false
                                            }
                                        }
                                    },
                                    enabled = canRun,
                                ) { Text(stringResource(R.string.kpm_diag_restore_sysctl)) }
                            }
                            if (diagHint.isNotEmpty()) {
                                Spacer(modifier = Modifier.height(8.dp))
                                Text(
                                    diagHint,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.error,
                                )
                            }
                            diag?.let { d ->
                                Spacer(modifier = Modifier.height(8.dp))
                                val st = d.status
                                fun field(name: String): String =
                                    Regex("(^| )" + Regex.escape(name) + "=([^ ]*)").find(st)?.groupValues?.get(2) ?: "-"
                                val hookRows = listOf(
                                    "statx" to field("statx"),
                                    "getdents" to field("getdents"),
                                    "compat_statx" to field("compat_statx"),
                                    "compat_getdents" to field("compat_getdents"),
                                    "mountinfo" to field("mountinfo"),
                                    "mounts" to field("mounts"),
                                    "vfsstat" to field("vfsstat"),
                                    "mountconsist" to field("mountconsist"),
                                    "getattr" to field("getattr"),
                                    "open" to field("open"),
                                    "access" to field("access"),
                                    "statfs" to field("statfs"),
                                    "readlink" to field("readlink"),
                                    "xattr" to field("xattr"),
                                    "listxattr" to field("listxattr"),
                                    "seqpath" to field("seqpath"),
                                    "filename" to field("filename"),
                                    "maps" to field("maps"),
                                    "unix" to field("unix"),
                                    "pid" to field("pid"),
                                    "kallsyms" to field("kallsyms"),
                                    "modules" to field("modules"),
                                    "config" to field("config"),
                                    "cmdline" to field("cmdline"),
                                )
                                Text(
                                    stringResource(R.string.kpm_diag_kernel, d.kernelRelease),
                                    style = MaterialTheme.typography.bodySmall,
                                )
                                Text(
                                    stringResource(
                                        R.string.kpm_diag_mode,
                                        field("mode"),
                                        field("uids"),
                                        field("wl"),
                                    ),
                                    style = MaterialTheme.typography.bodySmall,
                                )
                                val qcapdText = when (d.qcapd) {
                                    "match" -> stringResource(R.string.kpm_diag_qcapd_ok)
                                    "mismatch" -> stringResource(R.string.kpm_diag_qcapd_mismatch)
                                    "missing" -> stringResource(R.string.kpm_diag_qcapd_missing)
                                    else -> d.qcapd
                                }
                                Text(
                                    stringResource(R.string.kpm_diag_qcapd, qcapdText),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (d.qcapd == "match") MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error,
                                )
                                val sysctlPrevText = if (d.sysctlPrev == "none" || d.sysctlPrev.isBlank()) {
                                    stringResource(R.string.kpm_diag_sysctl_none)
                                } else {
                                    stringResource(R.string.kpm_diag_sysctl_recorded)
                                }
                                Text(
                                    stringResource(
                                        R.string.kpm_diag_boot_state,
                                        d.bootPolicy,
                                        d.hideBl,
                                        sysctlPrevText,
                                    ),
                                    style = MaterialTheme.typography.bodySmall,
                                )
                                val resetpropMissing = d.resetprop.isBlank() || d.resetprop == "missing"
                                val resetpropText = if (resetpropMissing) {
                                    stringResource(R.string.kpm_diag_resetprop_missing)
                                } else {
                                    d.resetprop
                                }
                                Text(
                                    stringResource(R.string.kpm_diag_resetprop, resetpropText),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (resetpropMissing) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Text(
                                    stringResource(
                                        R.string.kpm_diag_avc_uname_path,
                                        field("avc"),
                                        field("uname"),
                                        field("path"),
                                    ),
                                    style = MaterialTheme.typography.bodySmall,
                                )
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    stringResource(R.string.kpm_diag_hooks),
                                    style = MaterialTheme.typography.bodySmall,
                                )
                                hookRows.chunked(2).forEach { pair ->
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    ) {
                                        pair.forEach { (n, v) ->
                                            Text(
                                                "$n=$v",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = if (v == "1") MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error,
                                                modifier = Modifier.weight(1f),
                                            )
                                        }
                                    }
                                }
                                if (st.contains("WARN:path partial")) {
                                    Spacer(modifier = Modifier.height(4.dp))
                                    Text(
                                        stringResource(R.string.kpm_diag_warn_partial),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.error,
                                    )
                                }
                                if (st.contains("WARN:filter fail")) {
                                    Text(
                                        stringResource(R.string.kpm_diag_warn_filter),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.error,
                                    )
                                }
                                if (d.bootLog.lineSequence().any {
                                        Regex(
                                            "failed|missing|empty|not ready|unresolved",
                                            RegexOption.IGNORE_CASE,
                                        ).containsMatchIn(it)
                                    }) {
                                    Spacer(modifier = Modifier.height(4.dp))
                                    Text(
                                        stringResource(R.string.kpm_diag_boot_failed),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.error,
                                    )
                                }
                            }
                            if (sysctlHint.isNotEmpty()) {
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    stringResource(R.string.kpm_diag_sysctl, sysctlHint),
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                            if (bootLogText.isNotEmpty()) {
                                Spacer(modifier = Modifier.height(4.dp))
                                SelectionContainer {
                                    Text(bootLogText, style = MaterialTheme.typography.bodySmall)
                                }
                            }
                        }
                    }
                }
            }

            item {
                SegmentedColumn(title = stringResource(R.string.kpm_spoof_title)) {
                    item {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    stringResource(R.string.kpm_spoof_avc),
                                    style = MaterialTheme.typography.bodyMedium,
                                    modifier = Modifier.weight(1f),
                                )
                                Switch(
                                    checked = avcEnabled,
                                    onCheckedChange = { checked ->
                                        if (!canRun) return@Switch
                                        busy = true
                                        scope.launch {
                                            try {
                                                val r = kpmRepository.ctl0(
                                                    key.trim(),
                                                    if (checked) "set_avc on" else "set_avc off",
                                                )
                                                appendLog(r.command, r.output)
                                                if (r.failed || r.output.startsWith("err")) {
                                                    avcHint = r.output
                                                } else {
                                                    avcEnabled = checked
                                                    avcHint = ""
                                                }
                                            } catch (t: Throwable) {
                                                avcHint = t.message ?: t.javaClass.simpleName
                                            } finally {
                                                busy = false
                                            }
                                        }
                                    },
                                    enabled = canRun,
                                )
                            }
                            Text(
                                stringResource(R.string.kpm_spoof_avc_desc),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            if (avcHint.isNotEmpty()) {
                                Text(
                                    stringResource(R.string.kpm_spoof_avc_failed, avcHint),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.error,
                                )
                            }
                            Spacer(modifier = Modifier.height(12.dp))
                            Text(
                                stringResource(R.string.kpm_spoof_uname),
                                style = MaterialTheme.typography.bodyMedium,
                            )
                            OutlinedTextField(
                                value = unameRelease,
                                onValueChange = { unameRelease = it },
                                modifier = Modifier.fillMaxWidth(),
                                label = { Text(stringResource(R.string.kpm_spoof_uname_release)) },
                                singleLine = true,
                                enabled = !busy,
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            OutlinedTextField(
                                value = unameVersion,
                                onValueChange = { unameVersion = it },
                                modifier = Modifier.fillMaxWidth(),
                                label = { Text(stringResource(R.string.kpm_spoof_uname_version)) },
                                singleLine = true,
                                enabled = !busy,
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            val unameStateText = stringResource(
                                if (unameOn) R.string.kpm_spoof_uname_on else R.string.kpm_spoof_uname_off,
                            )
                            Text(
                                stringResource(R.string.kpm_spoof_uname_state, unameStateText),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(
                                    onClick = {
                                        if (!canRun) return@Button
                                        val rel = unameRelease.trim()
                                        val ver = unameVersion.trim()
                                        if (rel.isEmpty() || rel.contains('|') || ver.contains('|')) {
                                            unameHint = invalidText
                                            return@Button
                                        }
                                        busy = true
                                        scope.launch {
                                            try {
                                                val r = kpmRepository.ctl0(key.trim(), "set_uname $rel|$ver")
                                                appendLog(r.command, r.output)
                                                if (r.failed || r.output.startsWith("err")) {
                                                    unameHint = r.output
                                                } else {
                                                    unameOn = true
                                                    unameHint = ""
                                                }
                                            } catch (t: Throwable) {
                                                unameHint = t.message ?: t.javaClass.simpleName
                                            } finally {
                                                busy = false
                                            }
                                        }
                                    },
                                    enabled = canRun && unameRelease.isNotBlank(),
                                ) { Text(stringResource(R.string.kpm_spoof_uname_apply)) }
                                TextButton(
                                    onClick = {
                                        if (!canRun) return@TextButton
                                        busy = true
                                        scope.launch {
                                            try {
                                                val r = kpmRepository.ctl0(key.trim(), "set_uname off")
                                                appendLog(r.command, r.output)
                                                if (r.failed || r.output.startsWith("err")) {
                                                    unameHint = r.output
                                                } else {
                                                    unameOn = false
                                                    unameHint = ""
                                                }
                                            } catch (t: Throwable) {
                                                unameHint = t.message ?: t.javaClass.simpleName
                                            } finally {
                                                busy = false
                                            }
                                        }
                                    },
                                    enabled = canRun,
                                ) { Text(stringResource(R.string.kpm_spoof_uname_restore)) }
                            }
                            if (unameHint.isNotEmpty()) {
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    unameHint,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.error,
                                )
                            }
                            Spacer(modifier = Modifier.height(12.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    stringResource(R.string.kpm_spoof_hidebl),
                                    style = MaterialTheme.typography.bodyMedium,
                                    modifier = Modifier.weight(1f),
                                )
                                Switch(
                                    checked = hideBlEnabled,
                                    onCheckedChange = { checked ->
                                        if (!canRun) return@Switch
                                        busy = true
                                        scope.launch {
                                            try {
                                                val r = kpmRepository.hideBl(checked)
                                                appendLog(r.command, r.output)
                                                if (r.output.contains("err=")) {
                                                    hideBlHint = r.output
                                                    hideBlEnabled = !checked
                                                } else {
                                                    hideBlEnabled = checked
                                                    hideBlHint = if (checked) appliedText else restoredText
                                                }
                                            } catch (t: Throwable) {
                                                hideBlHint = t.message ?: t.javaClass.simpleName
                                            } finally {
                                                busy = false
                                            }
                                        }
                                    },
                                    enabled = canRun && (diag?.resetprop?.let { it.isNotBlank() && it != "missing" } ?: false),
                                )
                            }
                            Text(
                                stringResource(R.string.kpm_spoof_hidebl_desc),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            if (hideBlHint.isNotEmpty()) {
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(hideBlHint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
                                enabled = canRun && !allMode && uidsInput.isNotBlank(),
                            ) {
                                Text(runLabel)
                            }
                        }
                    }
                }
            }

            item {
                SegmentedColumn(title = "应用选择") {
                    item {
                        AppPickerSection(canRun = canRun && !allMode, busy = busy) { csv ->
                            uidsInput = csv
                            runCommand { kpmRepository.setUids(key.trim(), csv) }
                        }
                    }
                }
            }

            item {
                SegmentedColumn(title = modeSection) {
                    item {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(allAppsLabel, style = MaterialTheme.typography.bodyMedium)
                                Switch(
                                    checked = allMode,
                                    onCheckedChange = { checked ->
                                        if (canRun) {
                                            if (checked) {
                                                if (!remoteWlLoaded) {
                                                    modeHint = "!尚未读取到当前白名单，请先刷新 status 再开启全量模式。"
                                                } else {
                                                    val managerUid = android.os.Process.myUid().toString()
                                                    val parts = wlInput.trim().split(',', ' ', ';', '\n').filter { it.isNotBlank() }
                                                    val mergedAll = (listOf(managerUid) + parts).distinct()
                                                    val merged = mergedAll.take(KpmControlRepository.MAX_WL_UIDS).joinToString(",")
                                                    val sizeWarning = if (mergedAll.size > KpmControlRepository.MAX_WL_UIDS)
                                                        "白名单最多 ${KpmControlRepository.MAX_WL_UIDS} 个；已优先保留管理器自身 UID，多余项会被 KPM 截断。" else ""
                                                    modeHint = "正在写入白名单并开启全量模式…"
                                                    runCommand {
                                                        // Whitelist first: if set_all fails, the manager stays whitelisted.
                                                        val setWl = kpmRepository.ctl0(key.trim(), "set_wl $merged")
                                                        if (setWl.failed) {
                                                            modeHint = "!写入白名单失败，未开启全量模式：" + setWl.output
                                                            setWl
                                                        } else {
                                                            appendLog(setWl.command, setWl.output)
                                                            wlInput = merged
                                                            val setAll = kpmRepository.ctl0(key.trim(), "set_all")
                                                            if (setAll.failed) {
                                                                modeHint = "!开启全量模式失败（白名单已写入）：" + setAll.output
                                                                setAll
                                                            } else {
                                                                allMode = true
                                                                modeHint = sizeWarning
                                                                setAll
                                                            }
                                                        }
                                                    }
                                                }
                                            } else if (uidsInput.isBlank()) {
                                                modeHint = "!关闭全量模式前，请先在上方填写至少一个 UID。"
                                            } else {
                                                modeHint = "正在关闭全量模式…"
                                                runCommand {
                                                    val res = kpmRepository.ctl0(
                                                        key.trim(),
                                                        "set_uids ${uidsInput.trim()}",
                                                    )
                                                    if (res.failed) {
                                                        modeHint = "!关闭全量模式失败：" + res.output
                                                    } else {
                                                        allMode = false
                                                        modeHint = ""
                                                    }
                                                    res
                                                }
                                            }
                                        }
                                    },
                                    enabled = canRun && (allMode || remoteWlLoaded),
                                )
                            }
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                allAppsSummary,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            if (modeSummary.isNotEmpty()) {
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(modeSummary, style = MaterialTheme.typography.bodySmall)
                            }
                            if (!allMode && !remoteWlLoaded && available && keyValid) {
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    "尚未读取到当前白名单；读取成功前无法开启全量模式，请先刷新 status。",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.error,
                                )
                            }
                            if (modeHint.isNotEmpty()) {
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    modeHint.removePrefix("!"),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (modeHint.startsWith("!")) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Spacer(modifier = Modifier.height(12.dp))
                            OutlinedTextField(
                                value = wlInput,
                                onValueChange = { wlInput = it },
                                modifier = Modifier.fillMaxWidth(),
                                label = { Text(wlLabel) },
                                enabled = !busy,
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                wlSummary,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(
                                    onClick = {
                                        val payload = if (allMode) {
                                            val managerUid = android.os.Process.myUid().toString()
                                            val parts = wlInput.trim().split(',', ' ', ';', '\n').filter { it.isNotBlank() }
                                            val merged = (listOf(managerUid) + parts.filter { it != managerUid })
                                                .distinct().take(KpmControlRepository.MAX_WL_UIDS).joinToString(",")
                                            wlInput = merged
                                            merged
                                        } else {
                                            wlInput.trim()
                                        }
                                        runCommand { kpmRepository.ctl0(key.trim(), "set_wl $payload") }
                                    },
                                    enabled = canRun && allMode,
                                ) { Text(wlApply) }
                                TextButton(
    onClick = {
        val managerUid = android.os.Process.myUid().toString()
        if (allMode) {
            wlInput = managerUid
            runCommand { kpmRepository.ctl0(key.trim(), "set_wl $managerUid") }
        } else {
            wlInput = ""
            runCommand { kpmRepository.ctl0(key.trim(), "set_wl ") }
        }
    },
    enabled = canRun && allMode,
) { Text(wlClear) }
                                Spacer(modifier = Modifier.height(12.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Button(
                                        onClick = {
                                            runCommand {
                                                val res = kpmRepository.installBootPolicy(
                                                    key.trim(),
                                                    if (allMode) "all" else "list",
                                                    uidsInput.trim(),
                                                    wlInput.trim(),
                                                    avc = if (avcEnabled) "on" else "off",
                                                    uname = if (unameOn && unameRelease.isNotBlank()) {
                                                        "${unameRelease.trim()}|${unameVersion.trim()}"
                                                    } else {
                                                        ""
                                                    },
                                                )
                                                bootHint = res.output
                                                res
                                            }
                                        },
                                        enabled = canRun,
                                    ) { Text(bootInstall) }
                                    TextButton(
                                        onClick = {
                                            runCommand {
                                                val res = kpmRepository.removeBootPolicy()
                                                if (res.failed) {
                                                    bootHint = res.output
                                                } else {
                                                    bootHint = bootRemovedText
                                                    val d = kpmRepository.diagnostics(key.trim())
                                                    diag = d
                                                    hideBlEnabled = d.hideBl == "enabled"
                                                }
                                                res
                                            }
                                        },
                                        enabled = canRun,
                                    ) { Text(bootRemove) }
                                }
                                if (bootHint.isNotEmpty()) {
                                    Spacer(modifier = Modifier.height(4.dp))
                                    Text(bootHint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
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
