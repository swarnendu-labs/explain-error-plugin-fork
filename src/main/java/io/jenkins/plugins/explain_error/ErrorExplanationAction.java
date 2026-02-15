package io.jenkins.plugins.explain_error;

import edu.umd.cs.findbugs.annotations.CheckForNull;
import edu.umd.cs.findbugs.annotations.NonNull;
import hudson.model.Run;
import jenkins.model.RunAction2;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Build action to store and display error explanations.
 * <p>
 * This action supports both single explanations (for simple builds) and multiple
 * step explanations (for parallel pipeline failures). When multiple steps fail,
 * each step's explanation is stored separately and can be viewed individually.
 * </p>
 */
public class ErrorExplanationAction implements RunAction2 {

    private final String explanation;
    private final String urlString;
    private final transient String originalErrorLogs;
    private final long timestamp;
    private String providerName = "Unknown";
    private transient Run<?, ?> run;

    /**
     * List of failed step explanations for parallel pipeline support.
     * This list is populated when multiple steps fail in a parallel execution.
     */
    private final List<FailedStepInfo> failedSteps;

    /**
     * Creates an action for a single explanation (backward compatibility).
     *
     * @param explanation       the AI-generated explanation
     * @param urlString         the URL to the failure location
     * @param originalErrorLogs the original error logs analyzed
     * @param providerName      the name of the AI provider used
     */
    public ErrorExplanationAction(String explanation, String urlString, String originalErrorLogs, String providerName) {
        this.explanation = explanation;
        this.originalErrorLogs = originalErrorLogs;
        this.timestamp = System.currentTimeMillis();
        this.providerName = providerName;
        this.urlString = urlString;
        this.failedSteps = Collections.emptyList();
    }

    /**
     * Creates an action for multiple step explanations (parallel pipeline support).
     *
     * @param failedSteps   list of failed steps with their explanations
     * @param urlString     the URL to the pipeline overview
     * @param providerName  the name of the AI provider used
     */
    public ErrorExplanationAction(
            @NonNull List<FailedStepInfo> failedSteps,
            String urlString,
            String providerName) {
        this.failedSteps = new ArrayList<>(failedSteps);
        this.urlString = urlString;
        this.providerName = providerName;
        this.timestamp = System.currentTimeMillis();

        // For backward compatibility, create a combined explanation
        if (failedSteps.size() == 1) {
            FailedStepInfo step = failedSteps.get(0);
            this.explanation = step.getExplanation();
            this.originalErrorLogs = step.getLogContent();
        } else if (!failedSteps.isEmpty()) {
            StringBuilder combined = new StringBuilder();
            StringBuilder combinedLogs = new StringBuilder();
            for (int i = 0; i < failedSteps.size(); i++) {
                FailedStepInfo step = failedSteps.get(i);
                combined.append("=== Failed Step ").append(i + 1)
                        .append(": ").append(step.getDisplayName())
                        .append(" ===\n");
                if (step.hasExplanation()) {
                    combined.append(step.getExplanation());
                } else {
                    combined.append("(No explanation available)");
                }
                combined.append("\n\n");

                combinedLogs.append("=== ").append(step.getDisplayName()).append(" ===\n");
                combinedLogs.append(step.getLogContent()).append("\n\n");
            }
            this.explanation = combined.toString().trim();
            this.originalErrorLogs = combinedLogs.toString().trim();
        } else {
            this.explanation = null;
            this.originalErrorLogs = null;
        }
    }

    public Object readResolve() {
        if (providerName == null) {
            providerName = "Unknown";
        }
        return this;
    }

    @Override
    public String getIconFileName() {
        return "symbol-cube";
    }

    @Override
    public String getDisplayName() {
        return "AI Error Explanation";
    }

    @Override
    public String getUrlName() {
        return "error-explanation";
    }

    public String getExplanation() {
        return explanation;
    }

    public String getOriginalErrorLogs() {
        return originalErrorLogs;
    }

    public long getTimestamp() {
        return timestamp;
    }

    public String getFormattedTimestamp() {
        return new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss").format(new java.util.Date(timestamp));
    }

    public String getProviderName() {
        return providerName;
    }

    public String getUrlString() {
        return urlString;
    }

    @Override
    public void onAttached(Run<?, ?> r) {
        this.run = r;
    }

    @Override
    public void onLoad(Run<?, ?> r) {
        this.run = r;
    }

    /**
     * Get the associated run.
     * @return the run this action is attached to
     */
    public Run<?, ?> getRun() {
        return run;
    }

    /**
     * Check if this action has a valid explanation.
     * @return true if explanation is not null, not empty, and not just whitespace
     */
    public boolean hasValidExplanation() {
        return explanation != null && !explanation.isBlank();
    }

    /**
     * Returns the list of failed steps with their individual explanations.
     * <p>
     * For parallel pipeline failures, this returns each failed step with its
     * dedicated explanation. For single failures or legacy explanations, this
     * returns an empty list.
     * </p>
     *
     * @return an unmodifiable list of failed step information
     */
    @NonNull
    public List<FailedStepInfo> getFailedSteps() {
        return failedSteps != null ? Collections.unmodifiableList(failedSteps) : Collections.emptyList();
    }

    /**
     * Checks if this action contains multiple step explanations.
     *
     * @return true if there are multiple failed steps
     */
    public boolean hasMultipleSteps() {
        return failedSteps != null && failedSteps.size() > 1;
    }

    /**
     * Gets the number of failed steps.
     *
     * @return the count of failed steps
     */
    public int getFailedStepCount() {
        return failedSteps != null ? failedSteps.size() : 0;
    }

    /**
     * Gets a specific failed step by index.
     *
     * @param index the zero-based index
     * @return the failed step info, or null if index is out of bounds
     */
    @CheckForNull
    public FailedStepInfo getFailedStep(int index) {
        if (failedSteps != null && index >= 0 && index < failedSteps.size()) {
            return failedSteps.get(index);
        }
        return null;
    }

    /**
     * Gets a specific failed step by node ID.
     *
     * @param nodeId the flow node ID
     * @return the failed step info, or null if not found
     */
    @CheckForNull
    public FailedStepInfo getFailedStepByNodeId(String nodeId) {
        if (failedSteps != null && nodeId != null) {
            for (FailedStepInfo step : failedSteps) {
                if (nodeId.equals(step.getNodeId())) {
                    return step;
                }
            }
        }
        return null;
    }
}
