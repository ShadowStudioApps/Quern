package com.quern.app.data.companion

import com.quern.app.data.sync.BACKUP_LIMIT
import com.quern.app.data.sync.BackupFailure
import com.quern.app.data.sync.QuernSyncEngine
import java.util.UUID
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.*
import okio.BufferedSource

internal class BackupPreview(
    val hasKeys: Boolean,
    val summary: () -> JsonElement,
    val restore: suspend (replace: Boolean, confirmation: String) -> String
)

internal interface BackupSource {
    suspend fun preview(bytes: ByteArray): BackupPreview
    suspend fun export(): String
}

internal fun QuernSyncEngine.asBackupSource(): BackupSource = object : BackupSource {
    override suspend fun preview(bytes: ByteArray): BackupPreview {
        val plan = previewBackup(bytes)
        return BackupPreview(plan.needsPassword || plan.hasSecrets, { plan.summary() }) { replace, confirmation ->
            restoreBackup(plan, "", replace, confirmation).toString()
        }
    }

    override suspend fun export(): String = exportBackup(null, null).decodeToString()
}

internal sealed interface BackupReply {
    data class Body(val json: String, val status: String = "200 OK", val changed: Boolean = false) : BackupReply
    data class Download(val text: String) : BackupReply
}

/** Called only after the companion verifies the paired session and its token header. */
internal class CompanionBackup(
    private val source: BackupSource?,
    private val approvals: CompanionApprovals = CompanionApprovals()
) {
    private class Pending(val token: String, val preview: BackupPreview) {
        val ticket = UUID.randomUUID().toString()
        val created = System.nanoTime()
    }
    private val pending = AtomicReference<Pending?>()
    private val lock = Mutex()
    fun clear() = pending.set(null)
    fun handles(path: String) = path == "/backup/download" || path == "/backup/preview" || path == "/backup/restore"

    private fun ticketMatches(item: Pending, token: String, ticket: String) =
        item.token == token && item.ticket == ticket && System.nanoTime() - item.created < 300_000_000_000L

    suspend fun handle(
        path: String,
        token: String,
        ip: String,
        reader: BufferedSource,
        length: Int,
        stillAllowed: () -> Boolean
    ): BackupReply {
        val service = checkNotNull(source)
        if (path == "/backup/preview") return lock.withLock {
            clear()
            require(length in 1..BACKUP_LIMIT)
            val preview = Pending(token, service.preview(reader.readByteArray(length.toLong())))
            if (preview.preview.hasKeys) {
                BackupReply.Body(buildJsonObject { put("failure", "keys") }.toString())
            } else {
                pending.set(preview)
                BackupReply.Body(buildJsonObject {
                    put("ticket", preview.ticket)
                    put("summary", preview.preview.summary())
                }.toString())
            }
        }
        require(length in 1..8192)
        val options = Json.parseToJsonElement(reader.readUtf8(length.toLong())).jsonObject
        fun field(name: String) = options[name]?.jsonPrimitive?.content.orEmpty()

        if (path == "/backup/download") {
            val result = approvals.run(CompanionAction.BACKUP_DOWNLOAD, "", ip, stillAllowed) { service.export() }
            return when (result) {
                is Approval.Done -> BackupReply.Download(result.value)
                Approval.Denied -> BackupReply.Body("""{"denied":true}""", "403 Forbidden")
                Approval.Busy -> BackupReply.Body("""{"busy":true}""", "409 Conflict")
            }
        }

        val ticket = field("ticket")
        val replace = field("replace") == "true"
        val confirmation = field("confirmation")
        val item = checkNotNull(pending.get())
        require(ticketMatches(item, token, ticket))
        require(!replace || confirmation == "Replace")
        val action = if (replace) CompanionAction.BACKUP_REPLACE else CompanionAction.BACKUP_MERGE
        // Asked outside the lock; the ticket is checked again and used up only after a yes.
        val result = approvals.run(action, "", ip, stillAllowed) {
            lock.withLock {
                require(ticketMatches(item, token, ticket))
                require(pending.compareAndSet(item, null))
                item.preview.restore(replace, confirmation)
            }
        }
        return when (result) {
            is Approval.Done -> BackupReply.Body(result.value, changed = true)
            Approval.Denied -> BackupReply.Body("""{"denied":true}""")
            Approval.Busy -> BackupReply.Body("""{"busy":true}""")
        }
    }
}

internal fun backupPanel(formToken: String) = """
<section id="panel-backup" class="panel">
  <h1>Full backup · النسخ الاحتياطي الكامل</h1>
  <div class="card">
    <p>Use trusted Wi-Fi only. This local connection is HTTP, so you can't enter passwords or API keys here.</p>
    <p dir="rtl">استخدم شبكة موثوقة فقط. الاتصال المحلي HTTP، لذلك لا يمكن إدخال كلمات مرور أو مفاتيح API هنا.</p>
    <p>The backup has no keys or passwords. Addon links can contain your personal service keys and are visible to anyone monitoring this network. Keep the file private.</p>
    <p dir="rtl">النسخة بدون مفاتيح أو كلمات مرور. روابط الإضافات قد تحتوي على مفاتيحك الشخصية ويمكن لمن يراقب الشبكة رؤيتها. احتفظ بالملف لنفسك.</p>
    <button class="btn-primary" id="bkDownload">Download backup · تنزيل النسخة</button>
  </div>
  <div class="card">
    <input type="file" id="bkFile" accept=".json,application/json">
    <button class="btn-primary" id="bkPreview">Upload backup · رفع النسخة (20 MB)</button>
    <div id="bkPlan" hidden>
      <p id="bkSummary"></p>
      <select id="bkMode"><option value="merge">Merge · دمج</option><option value="replace">Replace this device's data · استبدال بيانات الجهاز</option></select>
      <div id="bkConfirm" hidden>
        <p>After validation, this clears local data including keys and syncs if signed in. بعد التحقق سيتم مسح البيانات المحلية والمفاتيح والمزامنة عند تسجيل الدخول.</p>
        <input id="bkWord" placeholder="Type Replace · اكتب Replace">
      </div>
      <button class="btn-primary" id="bkRestore">Import · استيراد</button>
    </div>
    <p id="bkStatus" role="status"></p>
  </div>
  <script>
  (() => {
    const el = id => document.getElementById('bk'+id);
    let ticket, busy = false;
    const status = text => el('Status').textContent = text;
    const post = async (path, body) => {
      const r = await fetch('/backup/'+path,{method:'POST',headers:{'X-Quern-Token':'$formToken'},
        body:body instanceof File ? body : JSON.stringify(body),cache:'no-store'});
      if (r.status === 403 || r.status === 409) {
        const why = await r.json().catch(() => ({}));
        if (why.denied || why.busy) throw Error(why.busy ? busyText : deniedText);
      }
      if (!r.ok) throw Error();
      return r;
    };
    const confirmText = 'Confirm on your TV · أكد على التلفزيون';
    const deniedText = 'Not approved on the TV. Nothing changed. لم تتم الموافقة على التلفزيون ولم يتغير شيء.';
    const busyText = 'Another request is waiting on the TV. طلب آخر بانتظار الموافقة على التلفزيون.';
    const run = async fn => {
      if (busy) return;
      busy = true; status('…');
      try { await fn(); } catch (e) { status(e.message === deniedText || e.message === busyText ? e.message : 'Check the file and pairing. تحقق من الملف والاقتران.'); }
      finally { busy = false; }
    };
    el('Mode').onchange = () => el('Confirm').hidden = el('Mode').value !== 'replace';
    el('File').onchange = () => {
      ticket = null;
      el('Plan').hidden = true;
    };
    el('Download').onclick = () => run(async () => {
      status(confirmText);
      const r = await post('download',{});
      const a = document.createElement('a');
      a.href = URL.createObjectURL(await r.blob());
      a.download = r.headers.get('Content-Disposition').split('"')[1];
      a.click(); setTimeout(()=>URL.revokeObjectURL(a.href),60000); status('');
    });
    const refused = () => status('This file holds keys or passwords. Import it in the Quern phone app. هذا الملف يحتوي على مفاتيح أو كلمات مرور. استورده من تطبيق Quern على الهاتف.');
    el('Preview').onclick = () => run(async () => {
      const file = el('File').files[0];
      if (!file || file.size > $BACKUP_LIMIT) throw Error();
      el('Plan').hidden = true;
      const data = JSON.parse(await file.text());
      // Checked here so that such a file never leaves this device.
      if (data.encrypted || (data.sections && data.sections.secrets)) return refused();
      const response = await (await post('preview',file)).json();
      if (file === el('File').files[0]) show(response);
    });
    const failed = p => {
      if (!p.failure) return false;
      if (p.locked) status('Locked / مقفل '+p.locked+'s');
      else if (p.failure === 'keys') refused();
      else status((p.writing ? 'Restore interrupted. Uploads paused until Replace succeeds. توقفت الاستعادة والرفع حتى نجاح الاستبدال. ' :
        'Replace cancelled. No changes. أُلغي الاستبدال ولم يتغير شيء. ')+p.failure);
      return true;
    };
    const show = p => {
      if (failed(p)) return;
      const s = p.summary;
      ticket = p.ticket;
      el('Summary').textContent = 'Items / العناصر · '+['Profiles / الملفات '+s.profiles,'Addons / الإضافات '+s.addons,
        'Favorites / المفضلة '+s.favorites,'Progress / التقدم '+s.progress,'Servers / الخوادم '+s.servers,
        'Collections / المجموعات '+s.collections,
        s.skipped?'Skipped / مستبعد '+s.skipped:''].join(' · ');
      el('Mode').value = 'merge'; el('Confirm').hidden = true; el('Word').value = '';
      el('Plan').hidden = false; status('');
    };
    el('Restore').onclick = () => run(async () => {
      const replace = el('Mode').value === 'replace', confirmation = el('Word').value;
      if (replace && confirmation !== 'Replace') return status('Type Replace · اكتب Replace');
      status(confirmText);
      const r = await (await post('restore',{ticket,replace,confirmation})).json();
      if (r.denied) return status(deniedText);
      if (r.busy) return status(busyText);
      el('Plan').hidden = true;
      if (failed(r)) return;
      status('Imported · تم الاستيراد '+(r.skipped?'Skipped / تم تخطي '+r.skipped:'')+(r.locked?' · Keys locked / قفل المفاتيح '+r.locked+'s':''));
    });
  })();
  </script>
</section>
"""
