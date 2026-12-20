package com.shroudlabs.shroud.engine.apk;

import android.os.Bundle;

oneway interface IApkBuildCallback {
    void onProgress(int step, int done, int total);
    void onResult(in Bundle result);
}
