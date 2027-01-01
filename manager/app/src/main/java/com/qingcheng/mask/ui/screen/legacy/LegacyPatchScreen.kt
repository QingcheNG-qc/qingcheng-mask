package com.qingcheng.mask.ui.screen.legacy

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.material3.FilterChip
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.qingcheng.mask.R
import com.qingcheng.mask.data.legacy.LegacyPatchRepository
import com.qingcheng.mask.data.legacy.LegacyPatchedImage
import com.qingcheng.mask.ui.component.settings.AppBackButton
import com.qingcheng.mask.ui.component.settings.SegmentedColumn
import com.qingcheng.mask.ui.navigation.LocalNavigator
import com.qingcheng.mask.ui.navigation.Route
import com.qingcheng.mask.ui.theme.blurEffect
import com.qingcheng.mask.ui.theme.blurSource
import com.qingcheng.mask.ui.util.adaptiveScaffoldWindowInsets
import kotlinx.coroutines.launch
import org.koin.compose.koinInject

/**
 * 3.x / 4.x on-device patcher UI.
 *
 * This screen is only reachable from the legacy branch of the settings page. It reuses the
 * 倾城 kpimg/kptools kernel injection flow, never reboots automatically, and never chooses a
 * flash target silently.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun LegacyPatchScreen() {
    val repository = koinInject<LegacyPatchRepository>()
    val context = LocalContext.current
    val navigator = LocalNavigator.current
    val scope = rememberCoroutineScope()

    val legacyPatchTitle = stringResource(R.string.legacy_patch_title)
    val legacyPatchDeviceInfo = stringResource(R.string.legacy_patch_device_info)
    val legacyPatchKernelVersion = stringResource(R.string.legacy_patch_kernel_version)
    val legacyPatchRouteSupported = stringResource(R.string.legacy_patch_route_supported)
    val legacyPatchRouteUnsupported = stringResource(R.string.legacy_patch_route_unsupported)
    val legacyPatchSettings = stringResource(R.string.legacy_patch_settings)
    val legacyPatchTargetPartition = stringResource(R.string.legacy_patch_target_partition)
    val legacyPatchBoot = stringResource(R.string.legacy_patch_boot)
    val legacyPatchInitBoot = stringResource(R.string.legacy_patch_init_boot)
    val legacyPatchVendorBootNote = stringResource(R.string.legacy_patch_vendor_boot_note)
    val legacyPatchSuperkey = stringResource(R.string.legacy_patch_superkey)
    val legacyPatchSuperkeyInvalid = stringResource(R.string.legacy_patch_superkey_invalid)
    val legacyPatchSelectImage = stringResource(R.string.legacy_patch_select_image)
    val legacyPatchNotSelected = stringResource(R.string.legacy_patch_not_selected)
    val legacyPatchSelected = stringResource(R.string.legacy_patch_selected)
    val legacyPatchStartPatch = stringResource(R.string.legacy_patch_start_patch)
    val legacyPatchPatching = stringResource(R.string.legacy_patch_patching)
    val legacyPatchLog = stringResource(R.string.legacy_patch_log)
    val legacyPatchLogEmpty = stringResource(R.string.legacy_patch_log_empty)
    val legacyPatchArtifact = stringResource(R.string.legacy_patch_artifact)
    val legacyPatchPath = stringResource(R.string.legacy_patch_path)
    val legacyPatchPartition = stringResource(R.string.legacy_patch_partition)
    val legacyPatchSize = stringResource(R.string.legacy_patch_size)
    val legacyPatchSha256 = stringResource(R.string.legacy_patch_sha256)
    val legacyPatchFlashNoAuto = stringResource(R.string.legacy_patch_flash_no_auto)
    val legacyPatchFlashConfirmTitle = stringResource(R.string.legacy_patch_flash_confirm_title)
    val legacyPatchFlashConfirm = stringResource(R.string.legacy_patch_flash_confirm)
    val legacyPatchFlashCurrentSlot = stringResource(R.string.legacy_patch_flash_current_slot)
    val legacyPatchFlashOtherSlot = stringResource(R.string.legacy_patch_flash_other_slot)
    val legacyPatchConfirm = stringResource(R.string.legacy_patch_confirm)
    val legacyPatchCancel = stringResource(R.string.legacy_patch_cancel)

    val topAppBarState = rememberTopAppBarState()
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior(topAppBarState)

    val legacyCapable = remember { repository.supported() }
    val supported = legacyCapable
    val kernelRelease = remember { repository.kernelRelease() }

    var partition by remember { mutableStateOf("boot") }
    var superkey by remember { mutableStateOf(repository.superkey()) }
    var selectedUri by remember { mutableStateOf<Uri?>(null) }
    var selectedName by remember { mutableStateOf("") }
    var extraKpmUri by remember { mutableStateOf<Uri?>(null) }
    var extraKpmName by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var log by remember { mutableStateOf("") }
    var output by remember { mutableStateOf<LegacyPatchedImage?>(null) }
    var showFlashConfirm by remember { mutableStateOf(false) }
    var pendingOtherSlot by remember { mutableStateOf(false) }

    val superkeyValid = superkey.trim().length in 8..63 &&
        superkey.trim().matches(Regex("[A-Za-z0-9]+"))

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            selectedUri = uri
            selectedName = displayName(context, uri)
            output = null
            // boot 与 init_boot 的魔数相同，必须按文件名把目标分区切到实际镜像，
            // 否则用户选 boot.img 却刷入 init_boot 会破坏分区。
            when (repository.guessPartition(selectedName)) {
                "init_boot" -> partition = "init_boot"
                "boot" -> partition = "boot"
            }
        }
    }

    val kpmPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            extraKpmUri = uri
            extraKpmName = displayName(context, uri)
        }
    }

    fun startFlash(otherSlot: Boolean) {
        if (output == null) return
        pendingOtherSlot = otherSlot
        showFlashConfirm = true
    }

    Scaffold(
        contentWindowInsets = adaptiveScaffoldWindowInsets(),
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            LargeFlexibleTopAppBar(
                modifier = Modifier.blurEffect(),
                title = { Text(legacyPatchTitle) },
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
                SegmentedColumn(title = legacyPatchDeviceInfo) {
                    item {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Text(stringResource(R.string.legacy_patch_kernel_version, kernelRelease))
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                if (legacyCapable) {
                                    legacyPatchRouteSupported
                                } else {
                                    legacyPatchRouteUnsupported
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }

            item {
                SegmentedColumn(title = legacyPatchSettings) {
                    item {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Text(legacyPatchTargetPartition)
                            Spacer(modifier = Modifier.height(8.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                FilterChip(
                                    selected = partition == "boot",
                                    onClick = { partition = "boot" },
                                    label = { Text(legacyPatchBoot) },
                                )
                                FilterChip(
                                    selected = partition == "init_boot",
                                    onClick = { partition = "init_boot" },
                                    label = { Text(legacyPatchInitBoot) },
                                )
                            }
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                legacyPatchVendorBootNote,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    item {
                        Column(modifier = Modifier.padding(16.dp)) {
                            OutlinedTextField(
                                value = superkey,
                                onValueChange = { superkey = it },
                                modifier = Modifier.fillMaxWidth(),
                                label = { Text(legacyPatchSuperkey) },
                                singleLine = true,
                                isError = !superkeyValid,
                                supportingText = if (!superkeyValid) {
                                    { Text(legacyPatchSuperkeyInvalid) }
                                } else {
                                    null
                                },
                            )
                        }
                    }
                    item {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Text(
                                if (selectedName.isEmpty()) {
                                    legacyPatchNotSelected
                                } else {
                                    stringResource(R.string.legacy_patch_selected, selectedName)
                                },
                                style = MaterialTheme.typography.bodyMedium,
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(
                                    onClick = {
                                        picker.launch(arrayOf("application/octet-stream", "*/*"))
                                    },
                                    enabled = !busy,
                                ) {
                                    Text(legacyPatchSelectImage)
                                }
                                val superkeyInvalidText = stringResource(R.string.legacy_patch_superkey_invalid)
                                val superkeySaveFailedText = stringResource(R.string.legacy_patch_superkey_save_failed)
                                val patchingText = stringResource(R.string.legacy_patch_patching)
                                Button(
                                    onClick = {
                                        val uri = selectedUri ?: return@Button
                                        if (!superkeyValid) {
                                            log = superkeyInvalidText
                                            return@Button
                                        }
                                        if (!repository.setSuperkey(superkey)) {
                                            log = superkeySaveFailedText
                                            return@Button
                                        }
                                        busy = true
                                        output = null
                                        log = patchingText
                                        scope.launch {
                                            try {
                                                val result = repository.patch(
                                                    uri = uri,
                                                    displayName = selectedName.ifEmpty { "boot.img" },
                                                    partition = partition,
                                                    superkey = superkey,
                                                    extraKpmUri = extraKpmUri,
                                                    extraKpmDisplayName = extraKpmName.takeIf { it.isNotBlank() },
                                                )
                                                log = result.log
                                                output = result.output
                                            } catch (t: Throwable) {
                                                log = t.message ?: t.javaClass.simpleName
                                            } finally {
                                                busy = false
                                            }
                                        }
                                    },
                                    enabled = !busy && legacyCapable && selectedUri != null && superkeyValid,
                                ) {
                                    Text(if (busy) legacyPatchPatching else legacyPatchStartPatch)
                                }
                            }
                            Text(if (extraKpmUri != null) "额外 KPM：$extraKpmName" else "可选：额外嵌入一个 KPM；任意 KPM 都是内核代码，可能导致无法开机，请先备份。")
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(
                                    onClick = { kpmPicker.launch(arrayOf("application/octet-stream", "*/*")) },
                                    enabled = !busy,
                                ) {
                                    Text(if (extraKpmUri == null) "选择额外 KPM" else "重新选择 KPM")
                                }
                                if (extraKpmUri != null) {
                                    Button(
                                        onClick = {
                                            extraKpmUri = null
                                            extraKpmName = ""
                                        },
                                        enabled = !busy,
                                    ) {
                                        Text("清除")
                                    }
                                }
                            }
                        }
                    }
                }
            }

            item {
                SegmentedColumn(title = stringResource(R.string.legacy_patch_kpm_section)) {
                    item {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Text(
                                text = stringResource(R.string.legacy_patch_kpm_hint),
                                style = MaterialTheme.typography.bodyMedium,
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            Button(
                                onClick = { navigator.push(Route.KpmControl) },
                                enabled = !busy,
                            ) {
                                Text(stringResource(R.string.legacy_patch_open_kpm))
                            }
                        }
                    }
                }
            }

            item {
                SegmentedColumn(title = legacyPatchLog) {
                    item {
                        SelectionContainer {
                            Text(
                                text = log.ifEmpty { legacyPatchLogEmpty },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(16.dp),
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                }
            }

            val patched = output
            if (patched != null) {
                item {
                    SegmentedColumn(title = legacyPatchArtifact) {
                        item {
                            Column(modifier = Modifier.padding(16.dp)) {
                                Text(stringResource(R.string.legacy_patch_path, patched.path))
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(stringResource(R.string.legacy_patch_partition, patched.partition))
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(stringResource(R.string.legacy_patch_size, patched.size))
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(stringResource(R.string.legacy_patch_sha256, patched.sha256))
                                Spacer(modifier = Modifier.height(12.dp))
                                Text(legacyPatchFlashNoAuto)
                                Spacer(modifier = Modifier.height(8.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Button(
                                        onClick = { startFlash(false) },
                                        enabled = !busy,
                                    ) {
                                        Text(legacyPatchFlashCurrentSlot)
                                    }
                                    Button(
                                        onClick = { startFlash(true) },
                                        enabled = !busy,
                                    ) {
                                        Text(legacyPatchFlashOtherSlot)
                                    }
                                }
                            }
                        }
                    }
                }
            }

            item {
                if (showFlashConfirm) {
                    val target = output
                    AlertDialog(
                        onDismissRequest = { showFlashConfirm = false },
                        title = { Text(legacyPatchFlashConfirmTitle) },
                        text = {
                            val target = output
                            val slotLabel = if (pendingOtherSlot) legacyPatchFlashOtherSlot else legacyPatchFlashCurrentSlot
                            Text(
                                stringResource(
                                    R.string.legacy_patch_flash_confirm,
                                    (target?.partition ?: partition) + " (" + slotLabel + ")",
                                ),
                            )
                        },
                        confirmButton = {
                            TextButton(
                                onClick = {
                                    showFlashConfirm = false
                                    val image = target ?: return@TextButton
                                    busy = true
                                    scope.launch {
                                        val result = if (pendingOtherSlot) {
                                            repository.flashOtherSlot(image.path, image.partition)
                                        } else {
                                            repository.flashCurrent(image.path, image.partition)
                                        }
                                        log = log + "\n\n" + result.log
                                        busy = false
                                    }
                                },
                            ) {
                                Text(legacyPatchConfirm)
                            }
                        },
                        dismissButton = {
                            TextButton(onClick = { showFlashConfirm = false }) {
                                Text(legacyPatchCancel)
                            }
                        },
                    )
                }
            }
        }
    }
}

private fun displayName(context: Context, uri: Uri): String {
    var name = uri.lastPathSegment ?: "boot.img"
    runCatching {
        context.contentResolver.query(
            uri,
            arrayOf(OpenableColumns.DISPLAY_NAME),
            null,
            null,
            null,
        )?.use { cursor ->
            val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (index >= 0 && cursor.moveToFirst()) {
                name = cursor.getString(index) ?: name
            }
        }
    }
    return name
}
