package io.jenkins.plugins.explain_error;

import com.cloudbees.hudson.plugins.folder.AbstractFolder;
import edu.umd.cs.findbugs.annotations.CheckForNull;
import edu.umd.cs.findbugs.annotations.NonNull;
import hudson.model.ItemGroup;
import hudson.model.Run;
import hudson.model.TaskListener;
import hudson.util.LogTaskListener;
import io.jenkins.plugins.explain_error.provider.BaseAIProvider;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.regex.Pattern;
import org.apache.commons.lang3.StringUtils;

/**
 * Service class responsible for explaining errors using AI.
 */
public class ErrorExplainer {

    private String providerName;
    private String urlString;

    private static final Logger LOGGER = Logger.getLogger(ErrorExplainer.class.getName());

    public String getProviderName() {
        return providerName;
    }

    public String explainError(Run<?, ?> run, TaskListener listener, String logPattern, int maxLines) {
        return explainError(run, listener, logPattern, maxLines, null, null);
    }

    public String explainError(Run<?, ?> run, TaskListener listener, String logPattern, int maxLines, String language) {
        return explainError(run, listener, logPattern, maxLines, language, null);
    }

    public String explainError(Run<?, ?> run, TaskListener listener, String logPattern, int maxLines, String language, String customContext) {
        String jobInfo = run != null ? ("[" + run.getParent().getFullName() + " #" + run.getNumber() + "]") : "[unknown]";
        try {
            if (!isExplanationEnabled(run)) {
                listener.getLogger().println("AI error explanation is disabled.");
                return null;
            }

            BaseAIProvider provider = resolveProvider(run);;
            if (provider == null) {
                listener.getLogger().println("No AI provider configured.");
                return null;
            }

            String errorLogs = extractErrorLogs(run, logPattern, maxLines);
            String effectiveCustomContext = StringUtils.isNotBlank(customContext) ? customContext : GlobalConfigurationImpl.get().getCustomContext();

            try {
                String explanation = provider.explainError(errorLogs, listener, language, effectiveCustomContext);
                LOGGER.fine(jobInfo + " AI error explanation succeeded.");

                ErrorExplanationAction action = new ErrorExplanationAction(explanation, urlString, errorLogs, provider.getProviderName());
                run.addOrReplaceAction(action);
                
                return explanation;
            } catch (ExplanationException ee) {
                listener.getLogger().println(ee.getMessage());
                return null;
            }


        } catch (IOException e) {
            LOGGER.severe(jobInfo + " Failed to explain error: " + e.getMessage());
            listener.getLogger().println(jobInfo + " Failed to explain error: " + e.getMessage());
            return null;
        }
    }

    private String extractErrorLogs(Run<?, ?> run, String logPattern, int maxLines) throws IOException {
        PipelineLogExtractor logExtractor = new PipelineLogExtractor(run, maxLines);
        List<String> logLines =  logExtractor.getFailedStepLog();
        this.urlString = logExtractor.getUrl();

        if (StringUtils.isBlank(logPattern)) {
            return String.join("\n", logLines);
        }

        Pattern pattern = Pattern.compile(logPattern, Pattern.CASE_INSENSITIVE);
        StringBuilder errorLogs = new StringBuilder();

        for (String line : logLines) {
            if (pattern.matcher(line).find()) {
                errorLogs.append(line).append("\n");
            }
        }

        return errorLogs.toString();
    }

    /**
     * Explains error text directly without extracting from logs.
     * Used for console output error explanation.
     */
    public ErrorExplanationAction explainErrorText(String errorText, String url, @NonNull  Run<?, ?> run) throws IOException, ExplanationException {
        String jobInfo ="[" + run.getParent().getFullName() + " #" + run.getNumber() + "]";

        // Check if explanation is enabled (folder-level or global)
        if (!isExplanationEnabled(run)) {
            throw new ExplanationException("error", "AI error explanation is disabled.");
        }
        // Resolve provider (folder-level first, then global)
        BaseAIProvider provider = resolveProvider(run);
        if (provider == null) {
            throw new ExplanationException("error", "No AI provider configured.");
        }

        // Get AI explanation with global custom context
        String explanation = provider.explainError(errorText, new LogTaskListener(LOGGER, Level.FINE), null, GlobalConfigurationImpl.get().getCustomContext());
        LOGGER.fine(jobInfo + " AI error explanation succeeded.");
        LOGGER.fine("Explanation length: " + explanation.length());
        this.providerName = provider.getProviderName();
        ErrorExplanationAction action = new ErrorExplanationAction(explanation, url, errorText, provider.getProviderName());
        run.addOrReplaceAction(action);
        run.save();

        return action;
    }

    /**
     * Explains all failed steps in a pipeline build.
     * <p>
     * This method is designed for parallel pipeline executions where multiple steps may fail
     * independently. It extracts logs from each failed step and generates AI explanations
     * for each one.
     * </p>
     *
     * @param run          the build run to analyze
     * @param listener     the task listener for logging
     * @param logPattern   optional regex pattern to filter log lines
     * @param maxLines     maximum number of log lines to extract per step
     * @param language     optional language for the explanation
     * @param customContext optional custom context for the AI
     * @return a list of FailedStepInfo objects with explanations populated
     */
    public List<FailedStepInfo> explainAllFailedSteps(
            Run<?, ?> run,
            TaskListener listener,
            String logPattern,
            int maxLines,
            String language,
            String customContext) {

        String jobInfo = run != null ? ("[" + run.getParent().getFullName() + " #" + run.getNumber() + "]") : "[unknown]";
        List<FailedStepInfo> results = new ArrayList<>();

        try {
            if (!isExplanationEnabled(run)) {
                listener.getLogger().println("AI error explanation is disabled.");
                return results;
            }

            BaseAIProvider provider = resolveProvider(run);;
            if (provider == null) {
                listener.getLogger().println("No AI provider configured.");
                return results;
            }

            PipelineLogExtractor logExtractor = new PipelineLogExtractor(run, maxLines);
            List<FailedStepInfo> failedSteps = logExtractor.getAllFailedSteps();
            this.urlString = logExtractor.getUrl();

            if (failedSteps.isEmpty()) {
                listener.getLogger().println("No failed steps found to explain.");
                return results;
            }

            String effectiveCustomContext = StringUtils.isNotBlank(customContext) 
                    ? customContext 
                    : GlobalConfigurationImpl.get().getCustomContext();

            listener.getLogger().println("Found " + failedSteps.size() + " failed step(s) to analyze.");

            for (FailedStepInfo stepInfo : failedSteps) {
                try {
                    String errorLogs = filterLogs(stepInfo.getLogContent(), logPattern);

                    if (StringUtils.isBlank(errorLogs)) {
                        LOGGER.fine("Skipping step " + stepInfo.getDisplayName() + " - no matching log content");
                        continue;
                    }

                    String stepContext = String.format(
                            "This error occurred in the pipeline step '%s' (node ID: %s).%s",
                            stepInfo.getDisplayName(),
                            stepInfo.getNodeId(),
                            stepInfo.getErrorMessage() != null 
                                    ? " Error: " + stepInfo.getErrorMessage() 
                                    : ""
                    );

                    String fullContext = StringUtils.isNotBlank(effectiveCustomContext)
                            ? effectiveCustomContext + "\n\n" + stepContext
                            : stepContext;

                    String explanation = provider.explainError(errorLogs, listener, language, fullContext);
                    stepInfo.setExplanation(explanation);

                    LOGGER.fine(jobInfo + " Explained step: " + stepInfo.getDisplayName());
                    results.add(stepInfo);

                } catch (ExplanationException ee) {
                    listener.getLogger().println("Failed to explain step " + stepInfo.getDisplayName() + ": " + ee.getMessage());
                    LOGGER.warning(jobInfo + " Failed to explain step " + stepInfo.getDisplayName() + ": " + ee.getMessage());
                }
            }

            if (!results.isEmpty()) {
                ErrorExplanationAction action = new ErrorExplanationAction(
                        results,
                        urlString,
                        provider.getProviderName()
                );
                run.addOrReplaceAction(action);
            }

            LOGGER.fine(jobInfo + " Successfully explained " + results.size() + " of " + failedSteps.size() + " failed step(s).");

        } catch (IOException e) {
            LOGGER.severe(jobInfo + " Failed to explain errors: " + e.getMessage());
            listener.getLogger().println(jobInfo + " Failed to explain errors: " + e.getMessage());
        }

        return results;
    }

    /**
     * Filters log content using a regex pattern.
     *
     * @param logContent the original log content
     * @param logPattern the regex pattern to match, or null to return all content
     * @return filtered log content or original if no pattern specified
     */
    private String filterLogs(String logContent, String logPattern) {
        if (StringUtils.isBlank(logPattern)) {
            return logContent;
        }

        Pattern pattern = Pattern.compile(logPattern, Pattern.CASE_INSENSITIVE);
        StringBuilder filtered = new StringBuilder();

        for (String line : logContent.split("\n")) {
            if (pattern.matcher(line).find()) {
                filtered.append(line).append("\n");
            }
        }

        return filtered.toString();
    }

    /**
     * Resolve the AI provider to use for error explanation.
     * Resolution order:
     * 1. Folder-level configuration (if defined)
     * 2. Global configuration (fallback)
     * 
     * @param run the build run to resolve configuration for
     * @return the resolved AI provider, or null if not configured
     */
    @CheckForNull
    private BaseAIProvider resolveProvider(@CheckForNull Run<?, ?> run) {
        if (run != null) {
            // Try folder-level configuration first
            BaseAIProvider folderProvider = ExplainErrorFolderProperty.findFolderProvider(run.getParent().getParent());
            if (folderProvider != null) {
                String jobInfo = "[" + run.getParent().getFullName() + " #" + run.getNumber() + "]";
                LOGGER.fine(jobInfo + " Using FOLDER-LEVEL AI provider: " + folderProvider.getProviderName() + ", Model: " + folderProvider.getModel());
                return folderProvider;
            }
        }

        // Fallback to global configuration
        GlobalConfigurationImpl config = GlobalConfigurationImpl.get();
        BaseAIProvider globalProvider = config.getAiProvider();
        if (globalProvider != null) {
            String jobInfo = run != null ? ("[" + run.getParent().getFullName() + " #" + run.getNumber() + "]") : "[unknown]";
            LOGGER.fine(jobInfo + " Using GLOBAL AI provider: " + globalProvider.getProviderName() + ", Model: " + globalProvider.getModel());
        }
        return globalProvider;
    }

    /**
     * Check if error explanation is enabled.
     * Folder-level configuration takes precedence over global configuration.
     * If no folder-level configuration exists, falls back to global configuration.
     * 
     * @param run the build run to check
     * @return true if explanation is enabled, false otherwise
     */
    private boolean isExplanationEnabled(@CheckForNull Run<?, ?> run) {
        if (run != null) {
            // Check if there's an explicit folder-level property with configured provider
            ExplainErrorFolderProperty folderProperty = findFolderPropertyWithProvider(run.getParent().getParent());
            if (folderProperty != null) {
                // Folder-level provider is configured, use its enableExplanation setting
                boolean folderEnabled = folderProperty.isEnableExplanation();
                if (!folderEnabled) {
                    LOGGER.fine("Error explanation explicitly disabled at folder level for " + run.getParent().getFullName());
                } else {
                    LOGGER.fine("Error explanation enabled at folder level for " + run.getParent().getFullName());
                }
                return folderEnabled;
            } else {
                LOGGER.fine("No folder-level provider found for " + run.getParent().getFullName() + ", falling back to global configuration");
            }
        }

        // No folder-level provider configured, fall back to global
        GlobalConfigurationImpl config = GlobalConfigurationImpl.get();
        boolean globalEnabled = config.isEnableExplanation();
        LOGGER.fine("Global configuration enabled: " + globalEnabled);
        return globalEnabled;
    }

    /**
     * Find folder property with configured provider by walking up the folder hierarchy.
     * Only returns a property if it has an AI provider configured AND explanation is enabled.
     * If a folder has a provider but explanation is disabled, it continues searching parent folders.
     * 
     * @param itemGroup the item group to search from
     * @return the folder property with provider if found and enabled, null otherwise
     */
    @CheckForNull
    private ExplainErrorFolderProperty findFolderPropertyWithProvider(@CheckForNull ItemGroup<?> itemGroup) {
        if (itemGroup == null) {
            return null;
        }

        if (itemGroup instanceof AbstractFolder) {
            AbstractFolder<?> folder = (AbstractFolder<?>) itemGroup;
            ExplainErrorFolderProperty property = folder.getProperties().get(ExplainErrorFolderProperty.class);
            
            if (property != null) {
                LOGGER.fine("Found folder property for " + folder.getFullName() + 
                           ", enableExplanation=" + property.isEnableExplanation() + 
                           ", hasProvider=" + (property.getAiProvider() != null));
            }
            
            // Only return property if it has a provider configured AND is enabled
            // If disabled at folder level, continue searching parent folders or fallback to global
            if (property != null && property.getAiProvider() != null && property.isEnableExplanation()) {
                LOGGER.fine("Using folder-level provider from " + folder.getFullName());
                return property;
            }
            
            // Recursively check parent folder
            return findFolderPropertyWithProvider(folder.getParent());
        }

        return null;
    }
}
