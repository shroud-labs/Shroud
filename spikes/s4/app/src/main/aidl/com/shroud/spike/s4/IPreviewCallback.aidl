package com.shroud.spike.s4;

oneway interface IPreviewCallback {
    /** Sent by the preview process from its uncaught-exception handler, just before it dies. */
    void onCrash(String stackTrace);
}
