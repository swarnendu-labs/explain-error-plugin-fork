package io.jenkins.plugins.explain_error;

import edu.umd.cs.findbugs.annotations.CheckForNull;
import edu.umd.cs.findbugs.annotations.NonNull;
import java.io.Serializable;
import java.util.Collections;
import java.util.List;

/**
 * Holds information about a failed pipeline step including its log output.
 * <p>
 * This class is used to track individual step failures in parallel pipeline executions,
 * where multiple steps may fail independently. Each instance captures the node identifier,
 * display name, error details, and log lines associated with a specific failed step.
 * </p>
 */
public class FailedStepInfo implements Serializable {

    private static final long serialVersionUID = 1L;

    private final String nodeId;
    private final String displayName;
    private final String errorMessage;
    private final List<String> logLines;
    private final String url;
    private String explanation;

    /**
     * Creates a new FailedStepInfo instance.
     *
     * @param nodeId       the unique identifier of the flow node that failed
     * @param displayName  the human-readable name of the step (e.g., "sh", "bat", stage name)
     * @param errorMessage the error message from the exception, if available
     * @param logLines     the log lines captured from this step (may be truncated)
     * @param url          the URL to view this step's log in Jenkins
     */
    public FailedStepInfo(
            @NonNull String nodeId,
            @NonNull String displayName,
            @CheckForNull String errorMessage,
            @NonNull List<String> logLines,
            @NonNull String url) {
        this.nodeId = nodeId;
        this.displayName = displayName;
        this.errorMessage = errorMessage;
        this.logLines = Collections.unmodifiableList(logLines);
        this.url = url;
    }

    /**
     * Returns the unique identifier of the flow node.
     *
     * @return the node ID
     */
    @NonNull
    public String getNodeId() {
        return nodeId;
    }

    /**
     * Returns the human-readable display name of the step.
     *
     * @return the display name
     */
    @NonNull
    public String getDisplayName() {
        return displayName;
    }

    /**
     * Returns the error message from the exception that caused the failure.
     *
     * @return the error message, or null if not available
     */
    @CheckForNull
    public String getErrorMessage() {
        return errorMessage;
    }

    /**
     * Returns the log lines captured from this failed step.
     *
     * @return an unmodifiable list of log lines
     */
    @NonNull
    public List<String> getLogLines() {
        return logLines;
    }

    /**
     * Returns the combined log output as a single string.
     *
     * @return the log content with lines joined by newlines
     */
    @NonNull
    public String getLogContent() {
        return String.join("\n", logLines);
    }

    /**
     * Returns the URL to view this step's log in Jenkins.
     *
     * @return the step log URL
     */
    @NonNull
    public String getUrl() {
        return url;
    }

    /**
     * Gets the AI-generated explanation for this step's failure.
     *
     * @return the explanation, or null if not yet generated
     */
    @CheckForNull
    public String getExplanation() {
        return explanation;
    }

    /**
     * Sets the AI-generated explanation for this step's failure.
     *
     * @param explanation the explanation to set
     */
    public void setExplanation(@CheckForNull String explanation) {
        this.explanation = explanation;
    }

    /**
     * Checks if this step has an explanation.
     *
     * @return true if an explanation has been set
     */
    public boolean hasExplanation() {
        return explanation != null && !explanation.isBlank();
    }

    @Override
    public String toString() {
        return String.format("FailedStepInfo[nodeId=%s, displayName=%s, logLines=%d]",
                nodeId, displayName, logLines.size());
    }
}
