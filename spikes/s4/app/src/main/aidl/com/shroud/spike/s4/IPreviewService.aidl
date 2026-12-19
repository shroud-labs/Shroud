package com.shroud.spike.s4;

import android.os.Bundle;
import com.shroud.spike.s4.IPreviewCallback;

interface IPreviewService {
    void setCallback(IPreviewCallback callback);

    /**
     * Loads [dex] in memory, renders composable [className].[methodName] into a
     * SurfaceControlViewHost and returns it in a Bundle under "pkg". Null plus a log line on failure.
     */
    Bundle render(in byte[] dex, String className, String methodName,
            IBinder hostToken, int displayId, int width, int height);

    int pid();
}
