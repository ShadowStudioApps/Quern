package com.quern.app.ui.screens

import com.quern.app.ui.components.rememberSoundInteractions
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.quern.app.QuernApplication
import com.quern.app.R
import com.quern.app.data.sync.BackupFailure
import com.quern.app.data.sync.BackupPlan
import com.quern.app.data.sync.backupFilename
import com.quern.app.data.sync.readBackup
import com.quern.app.ui.components.QuernAlertDialog
import com.quern.app.ui.theme.LumaTextSecondary
import com.quern.app.ui.theme.qString
import java.io.File
import kotlinx.coroutines.*
import kotlinx.serialization.json.jsonPrimitive

@Composable
internal fun PhoneBackupCard() {
    val context = LocalContext.current
    val engine = (context.applicationContext as? QuernApplication)?.container?.syncEngine ?: return
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("") }
    var export by remember { mutableStateOf(false) }
    var preview by remember { mutableStateOf<BackupPlan?>(null) }
    var pending by remember { mutableStateOf<ByteArray?>(null) }
    val wrongPassword = qString(R.string.backup_wrong_password)
    val aborted = qString(R.string.backup_aborted)
    val interrupted = qString(R.string.backup_interrupted)
    val failed = qString(R.string.backup_failed)
    val saved = qString(R.string.backup_saved)
    val imported = qString(R.string.backup_imported)
    val skipped = qString(R.string.backup_skipped)
    val locked = qString(R.string.backup_locked)
    val noKeys = qString(R.string.backup_no_keys)
    fun runTask(action: suspend () -> Unit) {
        if (busy) return
        busy = true
        status = ""
        scope.launch {
            try { action() }
            catch (e: CancellationException) { throw e }
            catch (e: BackupFailure) {
                status = when {
                    e.seconds > 0 -> "$locked ${e.seconds}"
                    e.part == "password" -> wrongPassword
                    e.duringWrite -> "$interrupted ${e.part}"
                    else -> "$aborted ${e.part}"
                }
            }
            catch (_: Exception) { status = failed }
            finally { busy = false }
        }
    }
    val create = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        val bytes = pending
        pending = null
        if (uri != null && bytes != null) runTask {
            withContext(Dispatchers.IO) {
                checkNotNull(context.contentResolver.openOutputStream(uri, "wt")).use { it.write(bytes) }
            }
            status = saved
        } else if (uri != null) status = failed
    }
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) runTask {
            preview = withContext(Dispatchers.IO) {
                val bytes = checkNotNull(context.contentResolver.openInputStream(uri)).use { it.readBackup() }
                engine.previewBackup(bytes)
            }
        }
    }
    SettingSectionCard(qString(R.string.backup_full)) {
        Text(qString(R.string.backup_hint), color = LumaTextSecondary)
        Text(qString(R.string.backup_link_warning), color = LumaTextSecondary)
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            SelectablePillOption(qString(R.string.backup_export), false, enabled = !busy) { export = true }
            SelectablePillOption(qString(R.string.backup_import), false, enabled = !busy) {
                open.launch(arrayOf("application/json", "text/plain", "application/octet-stream"))
            }
        }
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (status.isNotEmpty()) Text(status, color = LumaTextSecondary, modifier = Modifier.padding(top = 10.dp))
    }

    val plan = preview
    if (!export && plan == null) return
    var keys by remember { mutableStateOf(false) }
    var password by remember { mutableStateOf("") }
    var repeat by remember { mutableStateOf("") }
    var replace by remember { mutableStateOf(false) }
    var word by remember { mutableStateOf("") }
    fun dismiss() { export = false; preview = null }
    fun save(share: Boolean) {
        val first = password.takeIf { keys }
        val second = repeat.takeIf { keys }
        dismiss()
        runTask {
            val bytes = engine.exportBackup(first, second)
            if (share) {
                val uri = withContext(Dispatchers.IO) {
                    val dir = File(context.cacheDir, "backups").apply { mkdirs() }
                    val file = File.createTempFile("quern-backup-", ".json", dir)
                    file.writeBytes(bytes)
                    FileProvider.getUriForFile(context, context.packageName + ".fileprovider", file)
                }
                val send = Intent(Intent.ACTION_SEND).setType("application/json")
                    .putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                context.startActivity(Intent.createChooser(send, null))
            } else {
                pending = bytes
                create.launch(backupFilename())
            }
        }
    }
    if (plan?.needsPassword == true) {
        QuernAlertDialog(
            onDismissRequest = { if (!busy) dismiss() },
            title = { Text(qString(R.string.backup_unlock)) },
            text = {
                Column {
                    OutlinedTextField(password, { password = it }, enabled = !busy,
                        visualTransformation = PasswordVisualTransformation(), singleLine = true,
                        label = { Text(qString(R.string.backup_password)) })
                    if (busy) LinearProgressIndicator()
                    if (status.isNotEmpty()) Text(status)
                }
            },
            dismissButton = { TextButton(interactionSource = rememberSoundInteractions(), enabled = !busy, onClick = { dismiss() }) { Text(qString(R.string.common_cancel)) } },
            confirmButton = {
                Button(interactionSource = rememberSoundInteractions(), enabled = !busy && password.isNotBlank(), onClick = {
                    val entered = password
                    password = ""
                    runTask { preview = engine.unlockBackup(plan, entered) }
                }) { Text(qString(R.string.backup_unlock)) }
            }
        )
        return
    }
    val valid = !keys || (password.isNotBlank() && password == repeat)
    QuernAlertDialog(
        onDismissRequest = { dismiss() },
        title = { Text(qString(R.string.backup_full)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (plan == null) {
                    Text(qString(R.string.backup_hint))
                    if (!keys) Text(qString(R.string.backup_link_warning))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(keys, { keys = it }, interactionSource = rememberSoundInteractions())
                        Text(qString(R.string.backup_keys))
                    }
                } else {
                    Text(qString(R.string.backup_summary, plan.count("profiles"), plan.count("addons"),
                        plan.count("favorites"), plan.count("progress"), plan.count("servers"), plan.count("collections")))
                    Text(qString(when {
                        plan.legacySecrets -> R.string.backup_has_keys
                        plan.hasSecrets -> R.string.backup_unlocked
                        else -> R.string.backup_without_keys
                    }))
                    if (plan.bad.isNotEmpty()) Text(skipped + " " + plan.bad.joinToString())
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(!replace, { replace = false }, interactionSource = rememberSoundInteractions())
                        Text(qString(R.string.backup_merge))
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(replace, { replace = true }, interactionSource = rememberSoundInteractions())
                        Text(qString(R.string.backup_replace))
                    }
                    if (replace) {
                        Text(qString(R.string.backup_warning))
                        OutlinedTextField(word, { word = it }, singleLine = true, label = { Text("Replace") })
                    }
                }
                if (keys || plan?.legacySecrets == true) {
                    OutlinedTextField(password, { password = it }, visualTransformation = PasswordVisualTransformation(),
                        singleLine = true, label = { Text(qString(R.string.backup_password)) })
                    if (keys) OutlinedTextField(repeat, { repeat = it }, visualTransformation = PasswordVisualTransformation(),
                        singleLine = true, label = { Text(qString(R.string.backup_repeat)) })
                }
                if (plan == null) {
                    OutlinedButton(interactionSource = rememberSoundInteractions(), onClick = { save(true) }, enabled = valid) { Text(qString(R.string.backup_share)) }
                }
            }
        },
        dismissButton = { TextButton(interactionSource = rememberSoundInteractions(), onClick = { dismiss() }) { Text(qString(R.string.common_cancel)) } },
        confirmButton = {
            if (plan == null) {
                Button(interactionSource = rememberSoundInteractions(), onClick = { save(false) }, enabled = valid) { Text(qString(R.string.backup_export)) }
            } else {
                Button(interactionSource = rememberSoundInteractions(), enabled = (!replace || (word == "Replace" && plan.count("profiles") > 0)) &&
                    (!plan.legacySecrets || password.isNotBlank()), onClick = {
                    dismiss()
                    runTask {
                        val result = engine.restoreBackup(plan, password, replace, word)
                        val missed = result.getValue("skipped").jsonPrimitive.content
                        val seconds = result.getValue("locked").jsonPrimitive.content
                        status = listOfNotNull(imported, if ("secrets" in missed) noKeys else null,
                            if (missed.isNotEmpty()) "$skipped $missed" else null,
                            if (seconds != "0") "$locked $seconds" else null).joinToString("\n")
                    }
                }) { Text(qString(R.string.backup_import)) }
            }
        }
    )
}
