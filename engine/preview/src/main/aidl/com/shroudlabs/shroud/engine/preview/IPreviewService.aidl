package com.shroudlabs.shroud.engine.preview;

import android.os.Bundle;
import com.shroudlabs.shroud.engine.preview.IPreviewCallback;

interface IPreviewService {
    int pid();

    void setCallback(IPreviewCallback callback);

    /** Loads the dex files of [request] in memory and renders the entry; see PreviewProtocol. */
    oneway void render(in Bundle request);

    oneway void resize(int width, int height);

    oneway void setSelectMode(boolean enabled);

    oneway void ping(long seq);

    /** The shroudId under (x, y) in surface pixels, or null. Answers within 2 s even if the app hangs. */
    Bundle hitTest(float x, float y);

    /** Visible semantics nodes (text, shroudId, bounds), for tests and the agent. */
    Bundle describe();
}
