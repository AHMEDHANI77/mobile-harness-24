package com.jarves.mh.codebridge.ui

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jarves.mh.R
import com.jarves.mh.codebridge.changes.CodeBridgeContextBuilder
import com.jarves.mh.codebridge.changes.CodeBridgeDiffLineType
import com.jarves.mh.codebridge.changes.CodeBridgeHistoryEntry
import com.jarves.mh.codebridge.changes.CodeBridgePlan
import com.jarves.mh.codebridge.changes.CodeBridgePlannedOperation
import com.jarves.mh.codebridge.changes.CodeBridgeTransactionEngine
import com.jarves.mh.codebridge.changes.CodeBridgeTrustLevel
import com.jarves.mh.codebridge.protocol.CodeBridgeOperationType
import com.jarves.mh.codebridge.protocol.CodeBridgeParseResult
import com.jarves.mh.codebridge.browser.CodeBridgeBrowserScreen
import com.jarves.mh.codebridge.context.ProjectContextIndex
import com.jarves.mh.codebridge.preview.WebPreviewDetector
import com.jarves.mh.codebridge.preview.WebPreviewInfo
import com.jarves.mh.codebridge.preview.WebPreviewManager
import com.jarves.mh.codebridge.protocol.CodeBridgeParser
import com.jarves.mh.codebridge.protocol.CodeBridgeProtocol
import com.jarves.mh.codebridge.settings.CodeBridgeSettings
import com.jarves.mh.codebridge.settings.CodeBridgeSettingsStore
import java.io.File
import java.security.SecureRandom
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CodeBridgeScreen(
    projectId: String,
    projectName: String,
    projectRoot: File,
    workspaceBusy: Boolean,
    initialText: String?,
    onInitialTextConsumed: () -> Unit,
    onBusyChanged: (Boolean) -> Unit,
    onApplied: () -> Unit,
    onBack: () -> Unit,
    onOpenGit: () -> Unit = {},
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    val settingsStore = remember { CodeBridgeSettingsStore(context.applicationContext) }
    var settings by remember(projectId) { mutableStateOf(settingsStore.load()) }
    val engine = remember(projectId, projectRoot) {
        CodeBridgeTransactionEngine(
            projectRoot,
            context.filesDir,
            projectId,
            settingsProvider = { settings },
        )
    }
    var selectedTab by remember(projectId) { mutableStateOf(CodeBridgeTab.IMPORT) }
    var browserExpanded by remember(projectId) { mutableStateOf(false) }
    var input by remember(projectId) { mutableStateOf("") }
    var plan by remember(projectId) { mutableStateOf<CodeBridgePlan?>(null) }
    var errors by remember(projectId) { mutableStateOf<List<String>>(emptyList()) }
    var status by remember(projectId) { mutableStateOf<String?>(null) }
    var history by remember(projectId) { mutableStateOf<List<CodeBridgeHistoryEntry>>(emptyList()) }
    var working by remember(projectId) { mutableStateOf(false) }
    var sensitiveApproved by remember(projectId) { mutableStateOf(false) }
    var destructiveApproved by remember(projectId) { mutableStateOf(false) }
    var replaceApproved by remember(projectId) { mutableStateOf(false) }
    var applyFeedback by remember(projectId) { mutableStateOf<String?>(null) }
    var applyFeedbackIsError by remember(projectId) { mutableStateOf(false) }
    var previewInfo by remember(projectId) { mutableStateOf<WebPreviewInfo?>(WebPreviewManager.current(projectId)) }
    var previewRefresh by remember(projectId) { mutableStateOf(0) }
    var reapplyApproved by remember(projectId) { mutableStateOf(false) }

    fun refreshHistory() {
        scope.launch {
            history = withContext(Dispatchers.IO) { runCatching { engine.history() }.getOrDefault(emptyList()) }
        }
    }

    fun applyPlan(
        currentPlan: CodeBridgePlan,
        sensitive: Boolean,
        destructive: Boolean,
        replace: Boolean = false,
        reapply: Boolean,
        automatic: Boolean = false,
    ) {
        if (working || workspaceBusy) {
            applyFeedback = context.getString(R.string.codebridge_busy)
            applyFeedbackIsError = true
            return
        }
        errors = emptyList()
        status = null
        applyFeedback = null
        applyFeedbackIsError = false
        working = true
        onBusyChanged(true)
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    engine.apply(
                        transaction = currentPlan.transaction,
                        sensitiveApproved = sensitive,
                        destructiveApproved = destructive,
                        replaceApproved = replace,
                        allowReapply = reapply,
                    )
                }
            }
            working = false
            onBusyChanged(false)
            result.onSuccess {
                val message = context.getString(
                    if (automatic) R.string.codebridge_auto_applied else R.string.codebridge_applied,
                )
                status = message
                applyFeedback = message
                applyFeedbackIsError = false
                Toast.makeText(context, message, Toast.LENGTH_LONG).show()
                plan = null
                input = ""
                previewRefresh++
                refreshHistory()
                onApplied()
            }.onFailure {
                val detail = it.message ?: "CodeBridge apply failed."
                val message = context.getString(R.string.codebridge_apply_failed, detail)
                errors = listOf(detail)
                applyFeedback = message
                applyFeedbackIsError = true
                Toast.makeText(context, message, Toast.LENGTH_LONG).show()
            }
        }
    }

    fun preview(text: String, fromBrowser: Boolean = false) {
        plan = null
        errors = emptyList()
        status = null
        sensitiveApproved = false
        destructiveApproved = false
        replaceApproved = false
        reapplyApproved = false
        applyFeedback = null
        applyFeedbackIsError = false
        val limits = CodeBridgeProtocol.Limits(
            maxInputBytes = settings.maxTransactionKiB * 1024 + 512 * 1024,
            maxOperations = settings.maxOperations,
            maxFileBytes = settings.maxFileKiB * 1024,
            maxTransactionContentBytes = settings.maxTransactionKiB * 1024,
        )
        when (val parsed = CodeBridgeParser.parse(text, limits = limits)) {
            is CodeBridgeParseResult.Failure -> {
                errors = parsed.errors.map { error ->
                    listOfNotNull(error.line?.let { "Line $it" }, error.message).joinToString(": ")
                }
            }
            is CodeBridgeParseResult.Success -> {
                working = true
                scope.launch {
                    val result = withContext(Dispatchers.IO) {
                        runCatching { engine.plan(parsed.transaction) }
                    }
                    working = false
                    result.onSuccess { planned ->
                        plan = planned
                        val eligibleForAutoApply = fromBrowser && settings.autoApplySafe &&
                            planned.canApply && planned.duplicateState == null &&
                            !planned.requiresSensitiveApproval &&
                            !planned.requiresDestructiveApproval &&
                            !planned.requiresReplaceApproval &&
                            planned.operations.all {
                                it.trust.level == CodeBridgeTrustLevel.STANDARD &&
                                    it.operation.type in setOf(
                                        CodeBridgeOperationType.CREATE,
                                        CodeBridgeOperationType.UPDATE,
                                    )
                            }
                        if (eligibleForAutoApply && !workspaceBusy) {
                            applyPlan(
                                currentPlan = planned,
                                sensitive = false,
                                destructive = false,
                                replace = false,
                                reapply = false,
                                automatic = true,
                            )
                        }
                    }.onFailure { errors = listOf(it.message ?: "CodeBridge preview failed.") }
                }
            }
        }
    }

    LaunchedEffect(projectId) { refreshHistory() }
    DisposableEffect(projectId) {
        onDispose { WebPreviewManager.stop(projectId) }
    }
    LaunchedEffect(initialText) {
        val shared = initialText?.takeIf { it.isNotBlank() } ?: return@LaunchedEffect
        input = shared
        onInitialTextConsumed()
        preview(shared)
    }
    BackHandler(enabled = !working, onBack = onBack)

    Scaffold(
        topBar = {
            // Browser-first: in the AI browser tab the page gets the height
            // previously spent on the app bar; tabs remain as compact exit.
            if (selectedTab != CodeBridgeTab.BROWSER) TopAppBar(
                title = {
                    Column {
                        Text(stringResource(R.string.codebridge_title), fontWeight = FontWeight.SemiBold)
                        Text(projectName, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack, enabled = !working) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null)
                    }
                },
            )
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            if (!browserExpanded) Row(
                Modifier.fillMaxWidth().height(42.dp)
                    .horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                CodeBridgeTab.entries.forEach { tab ->
                    val label = stringResource(
                        when (tab) {
                            CodeBridgeTab.IMPORT -> R.string.codebridge_tab_import
                            CodeBridgeTab.BROWSER -> R.string.codebridge_tab_browser
                            CodeBridgeTab.SETTINGS -> R.string.codebridge_tab_settings
                        },
                    )
                    if (selectedTab == tab) {
                        Button(onClick = { selectedTab = tab }) { Text(label) }
                    } else {
                        OutlinedButton(onClick = { selectedTab = tab }) { Text(label) }
                    }
                }
                OutlinedButton(
                    onClick = onOpenGit,
                    modifier = Modifier.height(36.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                ) {
                    Text(stringResource(R.string.codebridge_open_git), fontSize = 12.sp, maxLines = 1)
                }
            }
            when (selectedTab) {
                CodeBridgeTab.BROWSER -> CodeBridgeBrowserScreen(
                    projectId = projectId,
                    projectName = projectName,
                    projectRoot = projectRoot,
                    settings = settings,
                    onSettingsChanged = { updated ->
                        settings = updated.normalized()
                        settingsStore.save(settings)
                    },
                    onCaptured = { captured ->
                        input = captured
                        selectedTab = CodeBridgeTab.IMPORT
                        preview(captured, fromBrowser = true)
                    },
                    onExpandedChanged = { browserExpanded = it },
                    modifier = Modifier.weight(1f),
                )
                CodeBridgeTab.SETTINGS -> CodeBridgeSettingsPanel(
                    settings = settings,
                    onSave = { updated ->
                        settings = updated.normalized()
                        settingsStore.save(settings)
                        status = context.getString(R.string.codebridge_settings_saved)
                        selectedTab = CodeBridgeTab.IMPORT
                    },
                    modifier = Modifier.weight(1f),
                )
                CodeBridgeTab.IMPORT -> LazyColumn(
            modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Text(
                    stringResource(R.string.codebridge_subtitle),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (workspaceBusy) {
                    Spacer(Modifier.height(8.dp))
                    Text(stringResource(R.string.codebridge_busy), color = MaterialTheme.colorScheme.error)
                }
            }
            item {
                val previewRoot = remember(projectId, projectRoot, previewRefresh) {
                    WebPreviewDetector.detect(projectRoot)
                }
                if (previewRoot != null) {
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                stringResource(R.string.codebridge_web_preview_title),
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                previewInfo?.let {
                                    stringResource(R.string.codebridge_web_preview_running, it.url)
                                } ?: stringResource(R.string.codebridge_web_preview_stopped),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                if (previewInfo == null) {
                                    Button(onClick = {
                                        scope.launch {
                                            val result = withContext(Dispatchers.IO) {
                                                runCatching { WebPreviewManager.start(projectId, previewRoot) }
                                            }
                                            result.onSuccess { info ->
                                                previewInfo = info
                                                runCatching {
                                                    context.startActivity(
                                                        Intent(Intent.ACTION_VIEW, Uri.parse(info.url)),
                                                    )
                                                }
                                            }.onFailure {
                                                errors = listOf(
                                                    context.getString(
                                                        R.string.codebridge_web_preview_failed,
                                                        it.message ?: "unknown error",
                                                    ),
                                                )
                                            }
                                        }
                                    }) { Text(stringResource(R.string.codebridge_web_preview_start)) }
                                } else {
                                    Button(onClick = {
                                        previewInfo?.let { info ->
                                            runCatching {
                                                context.startActivity(
                                                    Intent(Intent.ACTION_VIEW, Uri.parse(info.url)),
                                                )
                                            }
                                        }
                                    }) { Text(stringResource(R.string.codebridge_web_preview_open)) }
                                    OutlinedButton(onClick = {
                                        WebPreviewManager.stop(projectId)
                                        previewInfo = null
                                    }) { Text(stringResource(R.string.codebridge_web_preview_stop)) }
                                }
                            }
                        }
                    }
                }
            }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        enabled = !working,
                        onClick = {
                            working = true
                            scope.launch {
                                val copied = withContext(Dispatchers.IO) {
                                    runCatching {
                                        val nonce = ByteArray(4).also { SecureRandom().nextBytes(it) }
                                            .joinToString("") { "%02x".format(it.toInt() and 0xff) }
                                        ProjectContextIndex(projectRoot, context.filesDir, projectId)
                                            .snapshot(projectName, nonce, settings).contextText
                                    }
                                }
                                working = false
                                copied.onSuccess {
                                    clipboard.setText(AnnotatedString(it))
                                    status = context.getString(R.string.codebridge_context_copied)
                                }.onFailure {
                                    errors = listOf(it.message ?: "Could not build project context.")
                                }
                            }
                        },
                    ) { Text(stringResource(R.string.codebridge_copy_context)) }
                    OutlinedButton(
                        enabled = !working,
                        onClick = {
                            val pasted = clipboard.getText()?.text.orEmpty()
                            if (pasted.isBlank()) {
                                status = context.getString(R.string.codebridge_no_clipboard)
                            } else {
                                input = pasted
                                preview(pasted)
                            }
                        },
                    ) { Text(stringResource(R.string.codebridge_paste_clipboard)) }
                }
            }
            item {
                OutlinedTextField(
                    value = input,
                    onValueChange = {
                        input = it
                        plan = null
                        errors = emptyList()
                    },
                    label = { Text(stringResource(R.string.codebridge_input_label)) },
                    placeholder = { Text(stringResource(R.string.codebridge_input_hint)) },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 180.dp, max = 320.dp),
                    minLines = 8,
                )
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        enabled = input.isNotBlank() && !working,
                        onClick = { preview(input) },
                    ) { Text(stringResource(R.string.codebridge_preview)) }
                    TextButton(
                        enabled = !working,
                        onClick = {
                            input = ""
                            plan = null
                            errors = emptyList()
                            status = null
                        },
                    ) { Text(stringResource(R.string.codebridge_clear)) }
                    if (working) CircularProgressIndicator()
                }
            }
            if (status != null) {
                item { Text(status.orEmpty(), color = MaterialTheme.colorScheme.primary) }
            }
            if (errors.isNotEmpty()) {
                item {
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                stringResource(R.string.codebridge_parse_failed),
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.error,
                            )
                            errors.forEach { Text(it, fontFamily = FontFamily.Monospace, fontSize = 13.sp) }
                        }
                    }
                }
            }
            plan?.let { currentPlan ->
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(stringResource(R.string.codebridge_plan_title), fontWeight = FontWeight.Bold, fontSize = 18.sp)
                        Text(
                            stringResource(
                                R.string.codebridge_plan_summary,
                                currentPlan.operations.size,
                                currentPlan.additions,
                                currentPlan.deletions,
                            ),
                        )
                        if (currentPlan.duplicateState != null) {
                            Text(
                                stringResource(R.string.codebridge_duplicate, currentPlan.duplicateState),
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                        currentPlan.errors.forEach {
                            Text(it, color = MaterialTheme.colorScheme.error, fontFamily = FontFamily.Monospace, fontSize = 13.sp)
                        }
                    }
                }
                items(currentPlan.operations, key = { "${it.operation.type}:${it.operation.path}:${it.operation.targetPath}" }) {
                    PlannedOperationCard(it)
                }
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (currentPlan.requiresSensitiveApproval) {
                            ApprovalRow(
                                checked = sensitiveApproved,
                                text = stringResource(R.string.codebridge_approve_sensitive),
                                onCheckedChange = { sensitiveApproved = it; applyFeedback = null; errors = emptyList() },
                            )
                        }
                        if (currentPlan.requiresDestructiveApproval) {
                            ApprovalRow(
                                checked = destructiveApproved,
                                text = stringResource(R.string.codebridge_approve_destructive),
                                onCheckedChange = { destructiveApproved = it; applyFeedback = null; errors = emptyList() },
                            )
                        }
                        if (currentPlan.requiresReplaceApproval) {
                            ApprovalRow(
                                checked = replaceApproved,
                                text = stringResource(R.string.codebridge_approve_replace),
                                onCheckedChange = { replaceApproved = it; applyFeedback = null; errors = emptyList() },
                            )
                        }
                        if (currentPlan.duplicateState != null) {
                            ApprovalRow(
                                checked = reapplyApproved,
                                text = stringResource(R.string.codebridge_approve_reapply),
                                onCheckedChange = { reapplyApproved = it; applyFeedback = null; errors = emptyList() },
                            )
                        }
                        val approvalsReady =
                            (!currentPlan.requiresSensitiveApproval || sensitiveApproved) &&
                                (!currentPlan.requiresDestructiveApproval || destructiveApproved) &&
                                (!currentPlan.requiresReplaceApproval || replaceApproved) &&
                                (currentPlan.duplicateState == null || reapplyApproved)
                        Button(
                            enabled = currentPlan.canApply && approvalsReady && !working && !workspaceBusy,
                            modifier = Modifier.fillMaxWidth(),
                            onClick = {
                                applyPlan(
                                    currentPlan = currentPlan,
                                    sensitive = sensitiveApproved,
                                    destructive = destructiveApproved,
                                    replace = replaceApproved,
                                    reapply = reapplyApproved,
                                )
                            },
                        ) {
                            Text(
                                if (working) stringResource(R.string.codebridge_applying)
                                else stringResource(R.string.codebridge_apply),
                            )
                        }
                        applyFeedback?.let { feedback ->
                            Text(
                                feedback,
                                color = if (applyFeedbackIsError) {
                                    MaterialTheme.colorScheme.error
                                } else {
                                    MaterialTheme.colorScheme.primary
                                },
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                }
            }
            item {
                Spacer(Modifier.height(8.dp))
                Text(stringResource(R.string.codebridge_history), fontWeight = FontWeight.Bold, fontSize = 18.sp)
                if (history.isEmpty()) {
                    Text(
                        stringResource(R.string.codebridge_history_empty),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            items(history, key = { it.fingerprint + it.createdAtMillis }) { entry ->
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("${entry.state} · ${entry.operationCount}", fontWeight = FontWeight.SemiBold)
                        Text(entry.summary, fontFamily = FontFamily.Monospace, fontSize = 12.sp)
                    }
                }
            }
            item {
                OutlinedButton(
                    enabled = !working && !workspaceBusy && history.any { it.state == "APPLIED" },
                    modifier = Modifier.fillMaxWidth(),
                    onClick = {
                        working = true
                        onBusyChanged(true)
                        scope.launch {
                            val result = withContext(Dispatchers.IO) { runCatching { engine.undoLatest() } }
                            working = false
                            onBusyChanged(false)
                            result.onSuccess {
                                status = context.getString(R.string.codebridge_undone)
                                refreshHistory()
                                onApplied()
                            }.onFailure {
                                errors = listOf(it.message ?: "CodeBridge undo failed.")
                            }
                        }
                    },
                ) { Text(stringResource(R.string.codebridge_undo_latest)) }
                Spacer(Modifier.height(24.dp))
            }
                }
            }
        }
    }
}

private enum class CodeBridgeTab { IMPORT, BROWSER, SETTINGS }

@Composable
private fun CodeBridgeSettingsPanel(
    settings: CodeBridgeSettings,
    onSave: (CodeBridgeSettings) -> Unit,
    modifier: Modifier = Modifier,
) {
    var draft by remember(settings) { mutableStateOf(settings) }
    LazyColumn(
        modifier = modifier.fillMaxWidth().padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Text(
                stringResource(R.string.codebridge_settings_title),
                fontWeight = FontWeight.Bold,
                fontSize = 20.sp,
            )
        }
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.codebridge_auto_apply), fontWeight = FontWeight.SemiBold)
                    Text(
                        stringResource(R.string.codebridge_auto_apply_help),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = 12.sp,
                    )
                }
                Switch(
                    checked = draft.autoApplySafe,
                    onCheckedChange = { draft = draft.copy(autoApplySafe = it) },
                )
            }
        }
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.codebridge_auto_send), fontWeight = FontWeight.SemiBold)
                    Text(
                        stringResource(R.string.codebridge_auto_send_help),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = 12.sp,
                    )
                }
                Switch(
                    checked = draft.autoSendContext,
                    onCheckedChange = { draft = draft.copy(autoSendContext = it) },
                )
            }
        }
        item {
            NumberSetting(
                label = stringResource(R.string.codebridge_context_limit),
                value = draft.maxContextChars,
                onChange = { draft = draft.copy(maxContextChars = it) },
            )
        }
        item {
            NumberSetting(
                label = stringResource(R.string.codebridge_max_operations),
                value = draft.maxOperations,
                onChange = { draft = draft.copy(maxOperations = it) },
            )
        }
        item {
            NumberSetting(
                label = stringResource(R.string.codebridge_max_file),
                value = draft.maxFileKiB,
                onChange = { draft = draft.copy(maxFileKiB = it) },
            )
        }
        item {
            NumberSetting(
                label = stringResource(R.string.codebridge_max_transaction),
                value = draft.maxTransactionKiB,
                onChange = { draft = draft.copy(maxTransactionKiB = it) },
            )
        }
        item {
            PatternSetting(
                label = stringResource(R.string.codebridge_protected_patterns),
                values = draft.protectedPatterns,
                onChange = { draft = draft.copy(protectedPatterns = it) },
            )
        }
        item {
            PatternSetting(
                label = stringResource(R.string.codebridge_excluded_patterns),
                values = draft.excludedPatterns,
                onChange = { draft = draft.copy(excludedPatterns = it) },
            )
        }
        item {
            PatternSetting(
                label = stringResource(R.string.codebridge_sensitive_patterns),
                values = draft.sensitivePatterns,
                onChange = { draft = draft.copy(sensitivePatterns = it) },
            )
        }
        item {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(stringResource(R.string.codebridge_diagnostics), fontWeight = FontWeight.SemiBold)
                    Text(stringResource(R.string.codebridge_diagnostics_text), fontSize = 12.sp)
                }
            }
        }
        item {
            Button(
                onClick = { onSave(draft) },
                modifier = Modifier.fillMaxWidth(),
            ) { Text(stringResource(R.string.codebridge_save_settings)) }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun NumberSetting(label: String, value: Int, onChange: (Int) -> Unit) {
    var text by remember(value) { mutableStateOf(value.toString()) }
    OutlinedTextField(
        value = text,
        onValueChange = { updated ->
            text = updated.filter(Char::isDigit).take(7)
            text.toIntOrNull()?.let(onChange)
        },
        label = { Text(label) },
        modifier = Modifier.fillMaxWidth(),
        singleLine = true,
    )
}

@Composable
private fun PatternSetting(
    label: String,
    values: List<String>,
    onChange: (List<String>) -> Unit,
) {
    var text by remember(values) { mutableStateOf(values.joinToString("\n")) }
    OutlinedTextField(
        value = text,
        onValueChange = { updated ->
            text = updated
            onChange(updated.lines().map { it.trim() }.filter { it.isNotBlank() })
        },
        label = { Text(label) },
        modifier = Modifier.fillMaxWidth().heightIn(min = 90.dp, max = 180.dp),
        minLines = 3,
    )
}

@Composable
private fun ApprovalRow(checked: Boolean, text: String, onCheckedChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Checkbox(checked = checked, onCheckedChange = onCheckedChange)
        Text(text)
    }
}

@Composable
private fun PlannedOperationCard(planned: CodeBridgePlannedOperation) {
    var expanded by remember(planned.operation.path, planned.operation.type) { mutableStateOf(false) }
    val operation = planned.operation
    val typeLabel = stringResource(
        when {
            planned.replacesExisting -> R.string.codebridge_replace_existing
            operation.type == CodeBridgeOperationType.CREATE -> R.string.codebridge_create
            operation.type == CodeBridgeOperationType.UPDATE -> R.string.codebridge_update
            operation.type == CodeBridgeOperationType.DELETE -> R.string.codebridge_delete
            else -> R.string.codebridge_rename
        },
    )
    val trustLabel = stringResource(
        when (planned.trust.level) {
            CodeBridgeTrustLevel.STANDARD -> R.string.codebridge_standard
            CodeBridgeTrustLevel.SENSITIVE -> R.string.codebridge_sensitive
            CodeBridgeTrustLevel.DESTRUCTIVE -> R.string.codebridge_destructive
            CodeBridgeTrustLevel.BLOCKED -> R.string.codebridge_blocked
        },
    )
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("$typeLabel · $trustLabel", fontWeight = FontWeight.SemiBold)
            Text(
                if (operation.targetPath == null) operation.path else "${operation.path} → ${operation.targetPath}",
                fontFamily = FontFamily.Monospace,
                fontSize = 13.sp,
            )
            Text(
                "+${planned.diff.additions} / −${planned.diff.deletions}",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 12.sp,
            )
            planned.trust.reasons.forEach {
                Text(it, color = MaterialTheme.colorScheme.error, fontSize = 13.sp)
            }
            TextButton(onClick = { expanded = !expanded }) {
                Text(
                    stringResource(
                        if (expanded) R.string.codebridge_hide_diff else R.string.codebridge_show_diff,
                    ),
                )
            }
            if (expanded) {
                Column(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                ) {
                    planned.diff.lines.forEach { line ->
                        val prefix = when (line.type) {
                            CodeBridgeDiffLineType.ADDITION -> "+"
                            CodeBridgeDiffLineType.DELETION -> "−"
                            CodeBridgeDiffLineType.CONTEXT -> " "
                            CodeBridgeDiffLineType.INFO -> "!"
                        }
                        val color = when (line.type) {
                            CodeBridgeDiffLineType.ADDITION -> Color(0xFF2E7D32)
                            CodeBridgeDiffLineType.DELETION -> MaterialTheme.colorScheme.error
                            CodeBridgeDiffLineType.CONTEXT -> MaterialTheme.colorScheme.onSurfaceVariant
                            CodeBridgeDiffLineType.INFO -> MaterialTheme.colorScheme.primary
                        }
                        Text(
                            "$prefix ${line.text}",
                            color = color,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 12.sp,
                            softWrap = false,
                        )
                    }
                }
            }
        }
    }
}
