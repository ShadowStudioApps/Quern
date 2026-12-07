package com.quern.app.ui.screens

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.zxing.BarcodeFormat
import com.google.zxing.MultiFormatWriter
import com.quern.app.R
import com.quern.app.data.companion.CompanionSessionState
import com.quern.app.data.plugins.PendingPluginRepoPreview
import com.quern.app.data.plugins.PluginRefreshOutcome
import com.quern.app.domain.model.InstalledPlugin
import com.quern.app.domain.model.MediaType
import com.quern.app.domain.model.PluginRepository
import com.quern.app.ui.DialogFocusReturnEffect
import com.quern.app.ui.components.LocalQuernLayout
import com.quern.app.ui.components.QuernAlertDialog
import com.quern.app.ui.components.QuernLayoutClass
import com.quern.app.ui.components.isTvHardware
import com.quern.app.ui.components.rememberSafeFocusRequester
import com.quern.app.ui.components.safeFocusRequester
import com.quern.app.ui.components.tvClickable
import com.quern.app.ui.components.tvTextFieldFocusEscape
import com.quern.app.ui.theme.LocalQuernPalette
import com.quern.app.ui.theme.LumaTextPrimary
import com.quern.app.ui.theme.LumaTextSecondary
import com.quern.app.ui.theme.qString
import com.quern.app.data.plugins.PendingPluginDisclosure
import java.net.URI
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal val LocalPlugins = staticCompositionLocalOf<PluginsUi?> { null }

internal data class PluginsUi(
    val pluginsEnabled: Boolean,
    val repositories: List<PluginRepository>,
    val plugins: List<InstalledPlugin>,
    val pendingDisclosures: List<PendingPluginDisclosure>,
    val pendingCompanionUrl: String?,
    val companionUrl: String?,
    val companionSession: CompanionSessionState?,
    val onToggleMasterEnabled: (Boolean) -> Unit,
    val onPreviewRepository: suspend (String) -> Result<PendingPluginRepoPreview>,
    val onConfirmInstallRepository: suspend (PendingPluginRepoPreview) -> Result<PluginRepository>,
    val onRefreshRepository: suspend (String) -> Result<PluginRefreshOutcome>,
    val onToggleRepositoryEnabled: (String, Boolean) -> Unit,
    val onMoveRepository: (String, Int) -> Unit,
    val onRemoveRepository: (String) -> Unit,
    val onTogglePluginEnabled: (String, String, Boolean) -> Unit,
    val onMovePlugin: (String, String, Int) -> Unit,
    val onClearPendingCompanionUrl: () -> Unit,
    val onBindCompanionServer: () -> Unit,
    val onUnbindCompanionServer: () -> Unit,
    val onRefreshCompanionSession: () -> Unit,
    val onShowToast: (String) -> Unit
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PluginsEditor(
    ui: PluginsUi,
    anchorFocus: FocusRequester? = null
) {
    val palette = LocalQuernPalette.current
    val context = LocalContext.current
    val isTvDevice = remember(context) { isTvHardware(context) }
    val isTv = LocalQuernLayout.current == QuernLayoutClass.TV
    val isCompact = LocalQuernLayout.current == QuernLayoutClass.COMPACT
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val scope = rememberCoroutineScope()

    var showAddDialog by rememberSaveable { mutableStateOf(false) }
    var repoUrlInput by rememberSaveable { mutableStateOf("") }
    var addError by remember { mutableStateOf<String?>(null) }
    var isFetching by remember { mutableStateOf(false) }
    var pendingDisclosure by remember { mutableStateOf<PendingPluginRepoPreview?>(null) }
    var pendingRemoveRepo by remember { mutableStateOf<PluginRepository?>(null) }
    var showCompanionQr by remember { mutableStateOf(false) }
    var updatingRepoId by remember { mutableStateOf<String?>(null) }

    val masterSwitchFocus = rememberSafeFocusRequester()
    val addButtonFocus = rememberSafeFocusRequester()

    val mismatchMsg = qString(R.string.plugins_repo_identity_changed)
    val addedMsg = qString(R.string.plugins_repo_added)
    val updatedMsg = qString(R.string.plugins_repo_updated)
    val removedMsg = qString(R.string.plugins_repo_removed)
    val loadRepoErrMsg = qString(R.string.plugins_err_load_repo)
    val updateFailedErrMsg = qString(R.string.plugins_err_update_failed)
    val invalidManifestErrMsg = qString(R.string.plugins_err_invalid_manifest)
    val saveRepoErrMsg = qString(R.string.plugins_err_save_repo)
    val movieTypeLabel = qString(R.string.plugins_type_movie)
    val seriesTypeLabel = qString(R.string.plugins_type_series)

    // When the TV companion receives a repository URL from the phone, fetch & open disclosure.
    LaunchedEffect(ui.pendingCompanionUrl) {
        val queued = ui.pendingCompanionUrl ?: return@LaunchedEffect
        ui.onClearPendingCompanionUrl()
        showCompanionQr = false
        isFetching = true
        val res = ui.onPreviewRepository(queued)
        isFetching = false
        res.fold(
            onSuccess = { preview -> pendingDisclosure = preview },
            onFailure = { err -> ui.onShowToast(err.message ?: loadRepoErrMsg) }
        )
    }

    val pluginsByRepo = remember(ui.plugins) {
        ui.plugins.groupBy { it.repoId }
    }

    val navBarBottom = if (isCompact) WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() else 0.dp
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = if (isCompact) navBarBottom + 104.dp else 32.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        ui.pendingDisclosures.forEach { (id, url, revision) ->
            item(key = "disclosure_$id") {
                SelectablePillOption(qString(R.string.plugins_review_repository) + " · " + id, false) {
                    scope.launch {
                        ui.onPreviewRepository(url).onSuccess {
                            if (it.manifest.id == id && (it.existingRepoId == null || it.existingRepoId == id)) {
                                pendingDisclosure = it.copy(disclosureRevision = revision)
                            } else ui.onShowToast(mismatchMsg)
                        }.onFailure { ui.onShowToast(it.message.orEmpty()) }
                    }
                }
            }
        }
        // Master Kill Switch Card — full-width focus target like SettingToggleRow
        item(key = "master_switch") {
            var masterFocused by remember { mutableStateOf(false) }
            val shape = RoundedCornerShape(14.dp)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .safeFocusRequester(masterSwitchFocus)
                    .focusProperties { down = addButtonFocus.destination() }
                    .clip(shape)
                    .background(
                        if (masterFocused) palette.accent.copy(alpha = 0.16f)
                        else palette.surface.copy(alpha = 0.72f)
                    )
                    .border(
                        width = if (masterFocused) 2.dp else 1.dp,
                        color = if (masterFocused) palette.focusRing else Color.White.copy(alpha = 0.12f),
                        shape = shape
                    )
                    .tvClickable(
                        onFocusChangedState = { masterFocused = it },
                        onClick = { ui.onToggleMasterEnabled(!ui.pluginsEnabled) }
                    )
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                    Text(
                        text = qString(R.string.plugins_enable_title),
                        color = if (masterFocused) palette.focusRing else LumaTextPrimary,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = qString(R.string.plugins_enable_desc),
                        color = LumaTextSecondary,
                        fontSize = 12.sp
                    )
                }
                Switch(
                    checked = ui.pluginsEnabled,
                    onCheckedChange = null,
                    modifier = Modifier.focusProperties { canFocus = false },
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = palette.onAccent,
                        checkedTrackColor = palette.accent
                    )
                )
            }
        }

        // Actions row: Add repository + (TV-only) Add from phone
        item(key = "actions_row") {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                SelectablePillOption(
                    label = qString(R.string.plugins_add_repo),
                    selected = true,
                    modifier = Modifier
                        .safeFocusRequester(addButtonFocus)
                        .focusProperties { up = masterSwitchFocus.destination() }
                ) {
                    repoUrlInput = ""
                    addError = null
                    showAddDialog = true
                }
                if (isTvDevice) {
                    SelectablePillOption(
                        label = qString(R.string.plugins_add_from_phone),
                        selected = false,
                        modifier = Modifier.focusProperties { up = masterSwitchFocus.destination() }
                    ) {
                        showCompanionQr = true
                    }
                }
            }
        }

        if (isFetching) {
            item(key = "loading_indicator") {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.padding(vertical = 4.dp)
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = palette.accent
                    )
                    Text(
                        text = qString(R.string.plugins_validating),
                        color = LumaTextSecondary,
                        fontSize = 13.sp
                    )
                }
            }
        }

        if (ui.repositories.isEmpty()) {
            item(key = "empty_state") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(palette.surface.copy(alpha = 0.55f))
                        .padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = qString(R.string.plugins_empty_title),
                        color = LumaTextPrimary,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = qString(R.string.plugins_empty_desc),
                        color = LumaTextSecondary,
                        fontSize = 13.sp
                    )
                }
            }
        } else {
            itemsIndexed(ui.repositories, key = { _, repo -> repo.id }) { repoIdx, repo ->
                val repoPlugins = pluginsByRepo[repo.id].orEmpty()
                val hostLabel = remember(repo.manifestUrl) {
                    runCatching { URI(repo.manifestUrl).host }.getOrNull().orEmpty().ifBlank { repo.manifestUrl }
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(palette.surface.copy(alpha = 0.72f))
                        .border(1.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(14.dp))
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    // Repo title & status
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "${repo.name}  v${repo.version}",
                                color = LumaTextPrimary,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = hostLabel,
                                color = LumaTextSecondary,
                                fontSize = 12.sp
                            )
                        }
                        PluginStatusBadge(
                            text = if (repo.enabled) qString(R.string.plugins_status_enabled) else qString(R.string.plugins_status_disabled),
                            tint = if (repo.enabled) palette.accent else LumaTextSecondary
                        )
                    }

                    // Repo controls
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        SelectablePillOption(
                            label = if (repo.enabled) qString(R.string.plugins_disable) else qString(R.string.plugins_enable),
                            selected = false
                        ) {
                            ui.onToggleRepositoryEnabled(repo.id, !repo.enabled)
                        }
                        SelectablePillOption(
                            label = if (updatingRepoId == repo.id) qString(R.string.plugins_updating) else qString(R.string.plugins_update),
                            selected = false
                        ) {
                            if (updatingRepoId == null) {
                                updatingRepoId = repo.id
                                scope.launch {
                                    val res = ui.onRefreshRepository(repo.id)
                                    updatingRepoId = null
                                    res.fold(
                                        onSuccess = { outcome ->
                                            when (outcome) {
                                                is PluginRefreshOutcome.Updated -> ui.onShowToast(updatedMsg)
                                                is PluginRefreshOutcome.NeedsHostApproval -> {
                                                    pendingDisclosure = outcome.preview
                                                }
                                            }
                                        },
                                        onFailure = { err ->
                                            ui.onShowToast(err.message ?: updateFailedErrMsg)
                                        }
                                    )
                                }
                            }
                        }
                        if (repoIdx > 0) {
                            SelectablePillOption(qString(R.string.collections_up), false) {
                                ui.onMoveRepository(repo.id, -1)
                            }
                        }
                        if (repoIdx < ui.repositories.lastIndex) {
                            SelectablePillOption(qString(R.string.collections_down), false) {
                                ui.onMoveRepository(repo.id, 1)
                            }
                        }
                        SelectablePillOption(qString(R.string.plugins_remove), false) {
                            pendingRemoveRepo = repo
                        }
                    }

                    // Nested plugins inside this repository
                    repoPlugins.forEachIndexed { pluginIdx, plugin ->
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(Color.Black.copy(alpha = 0.25f))
                                .padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "${plugin.name}  v${plugin.version}",
                                        color = LumaTextPrimary,
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.Medium
                                    )
                                    val typesLabel = plugin.supportedTypes.joinToString(" · ") {
                                        if (it == MediaType.SERIES) seriesTypeLabel else movieTypeLabel
                                    }
                                    val hostsLabel = plugin.declaredHosts.joinToString(", ")
                                    Text(
                                        text = "$typesLabel  •  $hostsLabel",
                                        color = LumaTextSecondary,
                                        fontSize = 11.sp
                                    )
                                }
                                when {
                                    plugin.autoDisabled -> PluginStatusBadge(
                                        text = qString(R.string.plugins_status_paused_failures),
                                        tint = Color(0xFFEF5350)
                                    )
                                    plugin.consecutiveFailures > 0 -> PluginStatusBadge(
                                        text = "${plugin.consecutiveFailures} ${qString(R.string.plugins_status_failures_suffix)}",
                                        tint = Color(0xFFFFB74D)
                                    )
                                    plugin.enabled -> PluginStatusBadge(
                                        text = qString(R.string.plugins_status_active),
                                        tint = palette.accent
                                    )
                                    else -> PluginStatusBadge(
                                        text = qString(R.string.plugins_status_disabled),
                                        tint = LumaTextSecondary
                                    )
                                }
                            }

                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                SelectablePillOption(
                                    label = if (plugin.isRunnable) qString(R.string.plugins_disable) else qString(R.string.plugins_enable),
                                    selected = false
                                ) {
                                    ui.onTogglePluginEnabled(plugin.repoId, plugin.pluginId, !plugin.isRunnable)
                                }
                                if (pluginIdx > 0) {
                                    SelectablePillOption(qString(R.string.collections_up), false) {
                                        ui.onMovePlugin(plugin.repoId, plugin.pluginId, -1)
                                    }
                                }
                                if (pluginIdx < repoPlugins.lastIndex) {
                                    SelectablePillOption(qString(R.string.collections_down), false) {
                                        ui.onMovePlugin(plugin.repoId, plugin.pluginId, 1)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    val anyDialogOpen = showAddDialog || pendingDisclosure != null || pendingRemoveRepo != null || showCompanionQr
    DialogFocusReturnEffect(
        isOpen = anyDialogOpen,
        isTv = isTv,
        openerFocus = anchorFocus ?: addButtonFocus.requester
    )

    // Dialog 1: Add Repository URL (with tvTextFieldFocusEscape)
    if (showAddDialog) {
        val continueFocus = remember { FocusRequester() }
        QuernAlertDialog(
            onDismissRequest = { if (!isFetching) showAddDialog = false },
            title = {
                Text(
                    text = qString(R.string.plugins_add_repo_title),
                    color = LumaTextPrimary,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = qString(R.string.plugins_add_repo_hint),
                        color = LumaTextSecondary,
                        fontSize = 13.sp
                    )
                    OutlinedTextField(
                        value = repoUrlInput,
                        onValueChange = {
                            repoUrlInput = it
                            addError = null
                        },
                        singleLine = true,
                        label = { Text(qString(R.string.plugins_repo_url_label)) },
                        placeholder = { Text("https://example.com/plugins.json") },
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Uri,
                            imeAction = ImeAction.Done
                        ),
                        keyboardActions = KeyboardActions(
                            onDone = {
                                keyboard?.hide()
                                if (runCatching { continueFocus.requestFocus() }.isFailure) {
                                    focusManager.moveFocus(FocusDirection.Down)
                                }
                            }
                        ),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = palette.accent,
                            unfocusedBorderColor = LumaTextSecondary.copy(alpha = 0.5f),
                            focusedTextColor = LumaTextPrimary,
                            unfocusedTextColor = LumaTextPrimary,
                            focusedLabelColor = palette.accent,
                            unfocusedLabelColor = LumaTextSecondary
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .tvTextFieldFocusEscape()
                    )
                    if (addError != null) {
                        Text(
                            text = addError.orEmpty(),
                            color = Color(0xFFEF5350),
                            fontSize = 12.sp
                        )
                    }
                }
            },
            confirmButton = {
                SelectablePillOption(
                    label = if (isFetching) qString(R.string.plugins_validating) else qString(R.string.plugins_continue),
                    selected = true,
                    modifier = Modifier.focusRequester(continueFocus)
                ) {
                    if (!isFetching) {
                        isFetching = true
                        addError = null
                        scope.launch {
                            val res = ui.onPreviewRepository(repoUrlInput)
                            isFetching = false
                            res.fold(
                                onSuccess = { preview ->
                                    showAddDialog = false
                                    pendingDisclosure = preview
                                },
                                onFailure = { err ->
                                    addError = err.message ?: invalidManifestErrMsg
                                }
                            )
                        }
                    }
                }
            },
            dismissButton = {
                SelectablePillOption(qString(R.string.common_cancel), false) {
                    if (!isFetching) showAddDialog = false
                }
            }
        )
    }

    // Dialog 2: Pre-Enable Security Disclosure (Cancel is ALWAYS initial focus)
    pendingDisclosure?.let { preview ->
        val cancelFocus = remember { FocusRequester() }
        LaunchedEffect(preview.manifestUrl) {
            withFrameNanos { }
            runCatching { cancelFocus.requestFocus() }
        }
        QuernAlertDialog(
            onDismissRequest = { pendingDisclosure = null },
            title = {
                Text(
                    text = qString(R.string.plugins_disclosure_title),
                    color = LumaTextPrimary,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "${preview.manifest.name} v${preview.manifest.version} (${preview.hostDisplay})",
                        color = LumaTextPrimary,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "${qString(R.string.plugins_disclosure_plugins_count)}: ${preview.manifest.plugins.size}",
                        color = LumaTextSecondary,
                        fontSize = 12.sp
                    )
                    Text(
                        text = qString(R.string.plugins_disclosure_hosts_label),
                        color = LumaTextPrimary,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium
                    )
                    Text(
                        text = preview.manifest.allDeclaredHosts.joinToString("\n") { "• $it" },
                        color = palette.accent,
                        fontSize = 12.sp
                    )
                    Text(
                        text = qString(R.string.plugins_disclosure_body),
                        color = LumaTextSecondary,
                        fontSize = 12.sp
                    )
                }
            },
            confirmButton = {
                SelectablePillOption(qString(R.string.plugins_enable), false) {
                    val approved = preview
                    pendingDisclosure = null
                    scope.launch {
                        ui.onConfirmInstallRepository(approved).fold(
                            onSuccess = {
                                ui.onShowToast(if (approved.existingRepoId != null) updatedMsg else addedMsg)
                            },
                            onFailure = { err ->
                                ui.onShowToast(err.message ?: saveRepoErrMsg)
                            }
                        )
                    }
                }
            },
            dismissButton = {
                SelectablePillOption(
                    label = qString(R.string.common_cancel),
                    selected = true,
                    modifier = Modifier.focusRequester(cancelFocus)
                ) {
                    pendingDisclosure = null
                }
            }
        )
    }

    // Dialog 3: Remove Repository Confirmation (Cancel is initial focus)
    pendingRemoveRepo?.let { repo ->
        val cancelFocus = remember { FocusRequester() }
        LaunchedEffect(repo.id) {
            withFrameNanos { }
            runCatching { cancelFocus.requestFocus() }
        }
        QuernAlertDialog(
            onDismissRequest = { pendingRemoveRepo = null },
            title = {
                Text(
                    text = qString(R.string.plugins_remove_title),
                    color = LumaTextPrimary,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Text(
                    text = "${repo.name} (${repo.manifestUrl})",
                    color = LumaTextSecondary,
                    fontSize = 13.sp
                )
            },
            confirmButton = {
                SelectablePillOption(qString(R.string.plugins_remove), false) {
                    val targetId = repo.id
                    pendingRemoveRepo = null
                    ui.onRemoveRepository(targetId)
                    ui.onShowToast(removedMsg)
                }
            },
            dismissButton = {
                SelectablePillOption(
                    label = qString(R.string.common_cancel),
                    selected = true,
                    modifier = Modifier.focusRequester(cancelFocus)
                ) {
                    pendingRemoveRepo = null
                }
            }
        )
    }

    // Dialog 4: TV-only Companion QR to add a repository URL from phone
    if (showCompanionQr && isTvDevice) {
        DisposableEffect(Unit) {
            ui.onBindCompanionServer()
            onDispose { ui.onUnbindCompanionServer() }
        }
        val closeFocus = remember { FocusRequester() }
        LaunchedEffect(Unit) {
            withFrameNanos { }
            runCatching { closeFocus.requestFocus() }
        }
        val qrUrl = ui.companionUrl?.let { base ->
            val trimmed = base.trimEnd('/')
            "$trimmed/?tab=addons"
        }
        val qrBitmapState by produceState<Bitmap?>(initialValue = null, key1 = qrUrl) {
            value = qrUrl?.let { url ->
                withContext(Dispatchers.Default) { renderPluginQrBitmap(url, 320) }
            }
        }
        val qrBitmap = qrBitmapState
        QuernAlertDialog(
            onDismissRequest = { showCompanionQr = false },
            title = {
                Text(
                    text = qString(R.string.plugins_add_from_phone),
                    color = LumaTextPrimary,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = qString(R.string.plugins_companion_hint),
                        color = LumaTextSecondary,
                        fontSize = 13.sp
                    )
                    if (qrBitmap != null) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(12.dp))
                                .background(Color.White)
                                .padding(8.dp)
                        ) {
                            Image(
                                bitmap = qrBitmap.asImageBitmap(),
                                contentDescription = qString(R.string.plugins_add_from_phone),
                                modifier = Modifier.size(168.dp)
                            )
                        }
                    }
                    if (!qrUrl.isNullOrBlank()) {
                        Text(
                            text = qrUrl,
                            color = palette.accent,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }
                    ui.companionSession?.shortCode?.takeIf { it.isNotBlank() }?.let { code ->
                        Text(
                            text = "${qString(R.string.plugins_companion_code)}: $code",
                            color = LumaTextPrimary,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            },
            confirmButton = {
                SelectablePillOption(
                    label = qString(R.string.common_close),
                    selected = true,
                    modifier = Modifier.focusRequester(closeFocus)
                ) {
                    showCompanionQr = false
                }
            },
            dismissButton = {
                SelectablePillOption(qString(R.string.plugins_companion_new_code), false) {
                    ui.onRefreshCompanionSession()
                }
            }
        )
    }
}

@Composable
private fun PluginStatusBadge(text: String, tint: Color) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .background(tint.copy(alpha = 0.18f))
            .border(1.dp, tint.copy(alpha = 0.45f), RoundedCornerShape(999.dp))
            .padding(horizontal = 10.dp, vertical = 4.dp)
    ) {
        Text(
            text = text,
            color = tint,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold
        )
    }
}

private fun renderPluginQrBitmap(content: String, sizePx: Int): Bitmap? = runCatching {
    val matrix = MultiFormatWriter().encode(content, BarcodeFormat.QR_CODE, sizePx, sizePx)
    val bmp = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
    for (x in 0 until sizePx) {
        for (y in 0 until sizePx) {
            bmp.setPixel(x, y, if (matrix[x, y]) android.graphics.Color.BLACK else android.graphics.Color.WHITE)
        }
    }
    bmp
}.getOrNull()
