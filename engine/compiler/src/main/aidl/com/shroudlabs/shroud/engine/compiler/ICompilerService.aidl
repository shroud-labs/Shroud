package com.shroudlabs.shroud.engine.compiler;

import android.os.Bundle;
import com.shroudlabs.shroud.engine.compiler.ICompileCallback;

interface ICompilerService {
    /** Queues a compile; [callback] gets the result Bundle (see CompileProtocol). */
    oneway void compile(in Bundle request, ICompileCallback callback);

    int pid();
}
