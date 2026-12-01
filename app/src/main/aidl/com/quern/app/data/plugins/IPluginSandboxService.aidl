package com.quern.app.data.plugins;

import com.quern.app.data.plugins.IPluginHostCallback;
import com.quern.app.data.plugins.IPluginResultCallback;

/**
 * Binder interface exposed by PluginSandboxService running in `:plugin` (isolatedProcess="true").
 */
interface IPluginSandboxService {
    int getPid();

    oneway void evaluate(
        String invocationId,
        String script,
        String requestJson,
        IPluginHostCallback hostCallback,
        IPluginResultCallback resultCallback
    );

    /**
     * Immediately terminates the `:plugin` process on a Binder pool thread, even if the QuickJS
     * evaluation thread is stuck in an infinite loop (`while(true){}`).
     */
    oneway void terminateProcess();
}
