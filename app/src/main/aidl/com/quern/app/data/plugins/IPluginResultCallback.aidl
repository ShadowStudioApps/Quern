package com.quern.app.data.plugins;

/**
 * Asynchronous completion callback invoked by `:plugin` when plugin evaluation finishes.
 */
oneway interface IPluginResultCallback {
    void onSuccess(String invocationId, String resultJson);
    void onError(String invocationId, String errorCode, String message);
}
