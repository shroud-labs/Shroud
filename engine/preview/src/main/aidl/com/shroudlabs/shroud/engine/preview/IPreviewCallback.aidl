package com.shroudlabs.shroud.engine.preview;

import android.os.Bundle;

/** Calls from the :preview process to Shroud. All oneway: a stuck Shroud never blocks the app. */
oneway interface IPreviewCallback {
    /** The SurfacePackage (or an error) for render [generation]; see PreviewProtocol. */
    void onRendered(in Bundle result);

    /** The first frame of [generation] was drawn. */
    void onFirstFrame(int generation);

    /** From the uncaught-exception handler, just before the process dies. */
    void onCrash(String stackTrace);

    /** Answer to ping(seq), sent from the preview's main thread. */
    void onPong(long seq);

    /** A tap in select mode; see PreviewProtocol. */
    void onSelected(in Bundle selection);
}
