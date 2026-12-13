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
    fun handles(path: String) = path == "/backup/download" || path == "/backup/preview" || path == "/backup/unlock" || path == "/backup/restore"

    suspend fun handle(path: String, code: String, reader: BufferedSource, length: Int): String = lock.withLock {
        val service = checkNotNull(engine)
        if (path == "/backup/preview") {
            clear()
            require(length in 1..BACKUP_LIMIT)
            val preview = Pending(code, service.previewBackup(reader.readByteArray(length.toLong())))
            pending.set(preview)
            return@withLock buildJsonObject {
                put("ticket", preview.ticket)
                put("summary", preview.plan.summary())
            }.toString()
        }
        require(length in 1..8192)
        val options = Json.parseToJsonElement(reader.readUtf8(length.toLong())).jsonObject
        fun field(name: String) = options[name]?.jsonPrimitive?.content.orEmpty()
        if (path == "/backup/download") {
            val keys = field("keys") == "true"
            return@withLock service.exportBackup(field("password").takeIf { keys },
                field("repeat").takeIf { keys }).decodeToString()
        }
        val item = checkNotNull(pending.get())
        require(item.code == code && item.ticket == field("ticket"))
        require(System.nanoTime() - item.created < 300_000_000_000L)
        if (path == "/backup/unlock") {
            val unlocked = Pending(code, service.unlockBackup(item.plan, field("password")))
            require(pending.compareAndSet(item, unlocked))
            return@withLock buildJsonObject {
                put("ticket", unlocked.ticket)
                put("summary", unlocked.plan.summary())
            }.toString()
        }
        require(!item.plan.needsPassword)
        require(pending.compareAndSet(item, null))
        service.restoreBackup(item.plan, field("password"), field("replace") == "true", field("confirmation")).toString()
    }
}

internal fun backupPanel(code: String) = """
<section id="panel-backup" class="panel">
  <h1>Full backup · النسخ الاحتياطي الكامل</h1>
  <div class="card">
    <p>Use trusted Wi-Fi only. This local connection is HTTP. A password encrypts all backup sections.</p>
    <p dir="rtl">استخدم شبكة موثوقة فقط. الاتصال المحلي HTTP وكلمة المرور تشفّر كل أقسام النسخة.</p>
    <label><input type="checkbox" id="bkKeys"> Include keys and passwords · تضمين المفاتيح وكلمات المرور</label>
    <div id="bkWarning">
      <p>Addon links can contain your personal service keys. Keep this file private, or add a password.</p>
      <p dir="rtl">روابط الإضافات قد تحتوي على مفاتيحك الشخصية. احتفظ بالملف لنفسك أو أضف كلمة مرور.</p>
    </div>
    <div id="bkFields" hidden>
      <input type="password" autocomplete="new-password" id="bkPass" placeholder="Password · كلمة المرور">
      <input type="password" autocomplete="new-password" id="bkRepeat" placeholder="Repeat password · تأكيد كلمة المرور">
    </div>
    <button class="btn-primary" id="bkDownload">Download backup · تنزيل النسخة</button>
  </div>
  <div class="card">
    <input type="file" id="bkFile" accept=".json,application/json">
    <button class="btn-primary" id="bkPreview">Upload backup · رفع النسخة (20 MB)</button>
    <div id="bkLocked" hidden>
      <input type="password" autocomplete="off" id="bkPassword" placeholder="Backup password · كلمة مرور النسخة">
      <button class="btn-primary" id="bkDecrypt">Unlock backup · فتح النسخة الاحتياطية</button>
    </div>
    <div id="bkPlan" hidden>
      <p id="bkSummary"></p>
      <div id="bkSecret" hidden>
        <p>Wrong password skips keys in Merge and cancels Replace. كلمة المرور الخاطئة تتخطى المفاتيح عند الدمج وتلغي الاستبدال.</p>
        <input type="password" autocomplete="off" id="bkUnlock" placeholder="Password · كلمة المرور">
      </div>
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
      try { await fn(); } catch (_) { status('Check the file, passwords and pairing. تحقق من الملف وكلمات المرور والاقتران.'); }
      finally { busy = false; }
    };
    el('Keys').onchange = () => {
      el('Fields').hidden = !el('Keys').checked;
      el('Warning').hidden = el('Keys').checked;
      el('Pass').value = el('Repeat').value = '';
    };
    el('Mode').onchange = () => el('Confirm').hidden = el('Mode').value !== 'replace';
    el('File').onchange = () => {
      ticket = null;
      el('Locked').hidden = el('Plan').hidden = true;
      el('Password').value = el('Unlock').value = '';
    };
    el('Download').onclick = () => run(async () => {
      const r = await post('download',{keys:el('Keys').checked,password:el('Pass').value,repeat:el('Repeat').value});
      el('Pass').value = el('Repeat').value = '';
      const a = document.createElement('a');
      a.href = URL.createObjectURL(await r.blob());
      a.download = r.headers.get('Content-Disposition').split('"')[1];
      a.click(); setTimeout(()=>URL.revokeObjectURL(a.href),60000); status('');
    });
    el('Preview').onclick = () => run(async () => {
      const file = el('File').files[0];
      if (!file || file.size > $BACKUP_LIMIT) throw Error();
      el('Plan').hidden = true;
      el('Locked').hidden = true;
      const response = await (await post('preview',file)).json();
      if (file === el('File').files[0]) show(response);
    });
    const failed = p => {
      if (!p.failure) return false;
      if (p.locked) status('Locked / مقفل '+p.locked+'s');
      else if (p.failure === 'password') status('Wrong password or damaged file. No changes. كلمة مرور خاطئة أو ملف تالف. لم يتغير شيء.');
      else status((p.writing ? 'Restore interrupted. Uploads paused until Replace succeeds. توقفت الاستعادة والرفع حتى نجاح الاستبدال. ' :
        'Replace cancelled. No changes. أُلغي الاستبدال ولم يتغير شيء. ')+p.failure);
      return true;
    };
    const show = p => {
      if (failed(p)) return;
      const s = p.summary;
      ticket = p.ticket;
      el('Locked').hidden = !s.needsPassword;
      if (s.needsPassword) return status('');
      el('Summary').textContent = 'Items / العناصر · '+['Profiles / الملفات '+s.profiles,'Addons / الإضافات '+s.addons,
        'Favorites / المفضلة '+s.favorites,'Progress / التقدم '+s.progress,'Servers / الخوادم '+s.servers,
        'Collections / المجموعات '+s.collections,'Keys / المفاتيح '+(s.secrets?'Yes / نعم':'No / لا'),
        s.skipped?'Skipped / مستبعد '+s.skipped:''].join(' · ');
      el('Mode').value = 'merge'; el('Confirm').hidden = true; el('Word').value = el('Unlock').value = '';
      el('Secret').hidden = !s.legacySecrets; el('Plan').hidden = false; status('');
    };
    el('Decrypt').onclick = () => run(async () => {
      const password = el('Password').value, requested = ticket;
      el('Password').value = '';
      if (!password) throw Error();
      const p = await (await post('unlock',{ticket,password})).json();
      if (ticket === requested) show(p);
    });
    el('Restore').onclick = () => run(async () => {
      const replace = el('Mode').value === 'replace', confirmation = el('Word').value;
      if (replace && confirmation !== 'Replace') return status('Type Replace · اكتب Replace');
      if (!el('Secret').hidden && !el('Unlock').value) return status('Enter password · أدخل كلمة المرور');
      const r = await (await post('restore',{ticket,replace,confirmation,password:el('Unlock').value})).json();
      el('Unlock').value = ''; el('Plan').hidden = true;
      if (failed(r)) return;
      status('Imported · تم الاستيراد '+(r.skipped?'Skipped / تم تخطي '+r.skipped:'')+(r.locked?' · Keys locked / قفل المفاتيح '+r.locked+'s':''));
    });
  })();
  </script>
</section>
"""
