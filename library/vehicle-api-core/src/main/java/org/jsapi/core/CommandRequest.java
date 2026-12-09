package org.jsapi.core;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/** Immutable, adapter-neutral request description for a vehicle command. */
public final class CommandRequest {
    private final String commandId;
    private final Map<String, String> arguments;
    private final boolean explicitOptIn;
    private final boolean dryRun;

    public CommandRequest(String commandId, Map<String, String> arguments,
            boolean explicitOptIn, boolean dryRun) {
        if (commandId == null || commandId.trim().length() == 0) {
            throw new IllegalArgumentException("commandId must not be empty");
        }
        if (arguments == null) throw new IllegalArgumentException("arguments must not be null");
        this.commandId = commandId;
        Map<String, String> copy = new LinkedHashMap<String, String>();
        for (Map.Entry<String, String> argument : arguments.entrySet()) {
            String key = argument.getKey();
            if (key == null || key.trim().length() == 0) {
                throw new IllegalArgumentException("argument names must not be empty");
            }
            if (argument.getValue() == null) {
                throw new IllegalArgumentException("argument values must not be null");
            }
            copy.put(key, argument.getValue());
        }
        this.arguments = Collections.unmodifiableMap(copy);
        this.explicitOptIn = explicitOptIn;
        this.dryRun = dryRun;
    }

    public String getCommandId() { return commandId; }
    public Map<String, String> getArguments() { return arguments; }
    public boolean hasExplicitOptIn() { return explicitOptIn; }
    public boolean isDryRun() { return dryRun; }
}
