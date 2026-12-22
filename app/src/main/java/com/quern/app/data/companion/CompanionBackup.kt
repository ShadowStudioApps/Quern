package com.quern.app.data.companion

import com.quern.app.data.sync.BACKUP_LIMIT
import com.quern.app.data.sync.BackupPlan
import com.quern.app.data.sync.BackupFailure
import com.quern.app.data.sync.QuernSyncEngine
import java.util.UUID
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.*
import okio.BufferedSource

/** Called only after the companion verifies the current session's pairing header. */
internal class CompanionBackup(private val engine: QuernSyncEngine?) {
    private class Pending(val code: String, val plan: BackupPlan) {
        val ticket = UUID.randomUUID().toString()
        val created = System.nanoTime()
    }
    private val pending = AtomicReference<Pending?>()
    private val lock = Mutex()
    fun clear() = pending.set(null)
    fun handles(path: String) = path == "/backup/download" || path == "/backup/preview" || path == "/backup/restore"

    suspend fun handle(path: String, code: String, reader: BufferedSource, length: Int): String = lock.withLock {
        val service = checkNotNull(engine)
        if (path == "/backup/preview") {
            clear()
            require(length in 1..BACKUP_LIMIT)
            val preview = Pending(code, service.previewBackup(reader.readByteArray(length.toLong())))
            if (preview.plan.needsPassword || preview.plan.hasSecrets) {
                return@withLock buildJsonObject { put("failure", "keys") }.toString()
            }
            pending.set(preview)
            return@withLock buildJsonObject {
                put("ticket", preview.ticket)
                put("summary", preview.plan.summary())
            }.toString()
        }
        require(length in 1..8192)
        val options = Json.parseToJsonElement(reader.readUtf8(length.toLong())).jsonObject
        fun field(name: String) = options[name]?.jsonPrimitive?.content.orEmpty()
        if (path == "/backup/download") return@withLock service.exportBackup(null, null).decodeToString()
        val item = checkNotNull(pending.get())
        require(item.code == code && item.ticket == field("ticket"))
        require(System.nanoTime() - item.created < 300_000_000_000L)
        require(pending.compareAndSet(item, null))
        service.restoreBackup(item.plan, "", field("replace") == "true", field("confirmation")).toString()
    }
}

internal fun backupPanel(code: String) = """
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
      const r = await fetch('/backup/'+path,{method:'POST',headers:{'X-Quern-Code':'$code'},
        body:body instanceof File ? body : JSON.stringify(body),cache:'no-store'});
      if (!r.ok) throw Error();
      return r;
    };
    const run = async fn => {
      if (busy) return;
      busy = true; status('…');
      try { await fn(); } catch (_) { status('Check the file and pairing. تحقق من الملف والاقتران.'); }
      finally { busy = false; }
    };
    el('Mode').onchange = () => el('Confirm').hidden = el('Mode').value !== 'replace';
    el('File').onchange = () => {
      ticket = null;
      el('Plan').hidden = true;
    };
    el('Download').onclick = () => run(async () => {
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
      const r = await (await post('restore',{ticket,replace,confirmation})).json();
      el('Plan').hidden = true;
      if (failed(r)) return;
      status('Imported · تم الاستيراد '+(r.skipped?'Skipped / تم تخطي '+r.skipped:'')+(r.locked?' · Keys locked / قفل المفاتيح '+r.locked+'s':''));
    });
  })();
  </script>
</section>
"""
