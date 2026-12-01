package com.quern.app.data.plugins;

import android.os.ParcelFileDescriptor;

/**
 * Callback implemented in the main app process so the isolated `:plugin` process
 * can execute host-restricted HTTPS fetches without holding network or storage permissions.
 *
 * The returned ParcelFileDescriptor is the read end of a pipe streaming a UTF-8 JSON envelope
 * (`{"ok":true,"status":200,"headers":{...},"body":"..."}` or `{"ok":false,"error":"..."}`),
 * safely supporting up to 2 MB response bodies without hitting Binder's 1 MB transaction limit.
 */
interface IPluginHostCallback {
    ParcelFileDescriptor fetch(
        String invocationId,
        String url,
        String method,
        String headersJson,
        String body
    );

    oneway void log(String invocationId, String level, String message);
}
