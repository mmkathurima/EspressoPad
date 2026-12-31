package com.github.espressopad.execution;

import java.util.List;

/** What settings screens may change about the environment scripts run in. */
public interface ScriptEnvironment {
    void addToClasspath(String path);

    void updateImports(List<String> imports);
}
