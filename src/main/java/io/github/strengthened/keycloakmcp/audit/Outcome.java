package io.github.strengthened.keycloakmcp.audit;

/**
 * What the caller of a tool saw, as the audit line and the {@code keycloak.mcp.tool.calls} counter record it. A refusal
 * marks the current call with {@link #mark()}, so the audit can tell it from a plain tool error.
 */
public enum Outcome {
    OK("ok"),
    TOOL_ERROR("tool_error"),
    DECLINED("declined"),
    LIMITED("limited");

    // The tools are blocking, so the input side, the refusal and the output side of one call run on one worker thread
    private static final ThreadLocal<Outcome> MARKED = new ThreadLocal<>();

    private final String value;

    Outcome(String value) {
        this.value = value;
    }

    /** The value in the audit line and the counter's {@code outcome} tag. */
    public String value() {
        return value;
    }

    /** Marks the current call with this outcome. */
    public void mark() {
        MARKED.set(this);
    }

    /** Returns the current call's mark, or null, and clears it. */
    public static Outcome takeMark() {
        Outcome marked = MARKED.get();
        MARKED.remove();
        return marked;
    }
}
