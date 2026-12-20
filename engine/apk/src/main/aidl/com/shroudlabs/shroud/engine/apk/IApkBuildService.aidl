package com.shroudlabs.shroud.engine.apk;

import android.os.Bundle;
import com.shroudlabs.shroud.engine.apk.IApkBuildCallback;

interface IApkBuildService {
    /** Queues an APK build on the compiler thread; see ApkProtocol for the Bundles. */
    oneway void build(in Bundle request, IApkBuildCallback callback);

    int pid();
}
