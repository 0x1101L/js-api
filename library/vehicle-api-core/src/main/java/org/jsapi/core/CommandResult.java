package org.jsapi.core;

/** Outcome of a command request without implying a real vehicle-side effect. */
public final class CommandResult {
    public enum State { DRY_RUN, SIMULATED, DENIED, FAILED, UNSUPPORTED }

    private final String commandId;
    private final State state;
    private final String code;
    private final String message;

    private CommandResult(String commandId, State state, String code, String message) {
        if (commandId == null || commandId.trim().length() == 0) {
            throw new IllegalArgumentException("commandId must not be empty");
        }
        if (state == null) throw new IllegalArgumentException("state must not be null");
        if (code == null || code.trim().length() == 0) {
            throw new IllegalArgumentException("code must not be empty");
        }
        if (message == null) throw new IllegalArgumentException("message must not be null");
        this.commandId = commandId;
        this.state = state;
        this.code = code;
        this.message = message;
    }

    public static CommandResult dryRun(String commandId) {
        return new CommandResult(commandId, State.DRY_RUN, "DRY_RUN", "Request validated without execution.");
    }

    public static CommandResult simulated(String commandId) {
        return new CommandResult(commandId, State.SIMULATED, "SIMULATED", "Fake adapter recorded the request.");
    }

    public static CommandResult denied(String commandId, String code, String message) {
        return new CommandResult(commandId, State.DENIED, code, message);
    }

    public static CommandResult failed(String commandId, String code, String message) {
        return new CommandResult(commandId, State.FAILED, code, message);
    }

    public static CommandResult unsupported(String commandId, String code, String message) {
        return new CommandResult(commandId, State.UNSUPPORTED, code, message);
    }

    public String getCommandId() { return commandId; }
    public State getState() { return state; }
    public String getCode() { return code; }
    public String getMessage() { return message; }
}
