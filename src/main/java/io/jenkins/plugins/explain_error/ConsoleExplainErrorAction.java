package io.jenkins.plugins.explain_error;

import com.google.common.annotations.VisibleForTesting;
import hudson.model.Result;
import hudson.model.Run;
import hudson.model.TaskListener;
import hudson.util.LogTaskListener;
import jenkins.model.RunAction2;
import net.sf.json.JSONArray;
import net.sf.json.JSONObject;
import org.kohsuke.stapler.StaplerRequest2;
import org.kohsuke.stapler.StaplerResponse2;
import org.kohsuke.stapler.interceptor.RequirePOST;

import java.io.IOException;
import java.io.PrintWriter;
import java.util.List;
import java.util.logging.Level;
import java.util.logging.Logger;
import javax.servlet.ServletException;

/**
 * Action to add "Explain Error" functionality to console output pages.
 * <p>
 * This action provides AJAX endpoints for explaining build failures. It supports
 * both single failure analysis and multi-step analysis for parallel pipelines.
 * </p>
 */
public class ConsoleExplainErrorAction implements RunAction2 {

    private static final Logger LOGGER = Logger.getLogger(ConsoleExplainErrorAction.class.getName());

    private transient Run<?, ?> run;
    private String urlString;

    public ConsoleExplainErrorAction(Run<?, ?> run) {
        this.run = run;
    }

    @Override
    public void onAttached(Run<?, ?> r) {
        this.run = r;
    }

    @Override
    public void onLoad(Run<?, ?> r) {
        this.run = r;
    }

    @Override
    public String getIconFileName() {
        return null; // No icon in sidebar - this is for AJAX functionality only
    }

    @Override
    public String getDisplayName() {
        return null; // No display name in sidebar
    }

    @Override
    public String getUrlName() {
        return "console-explain-error";
    }

    /**
     * AJAX endpoint to explain error from console output.
     * Called via JavaScript from the console output page.
     */
    @RequirePOST
    public void doExplainConsoleError(StaplerRequest2 req, StaplerResponse2 rsp) throws IOException {
        try {
            run.checkPermission(hudson.model.Item.READ);

            GlobalConfigurationImpl config = GlobalConfigurationImpl.get();
            if (!config.isEnableExplanation()) {
                writeJsonResponse(rsp, "warning", "Unknown" , "AI error explanation is disabled in global configuration.");
                return;
            }

            boolean forceNew = "true".equals(req.getParameter("forceNew"));
            boolean analyzeAll = "true".equals(req.getParameter("analyzeAll"));
            ErrorExplanationAction existingAction = run.getAction(ErrorExplanationAction.class);
            if (!forceNew && existingAction != null && existingAction.hasValidExplanation()) {
                if (existingAction.hasMultipleSteps()) {
                    writeMultiStepJsonResponse(rsp, existingAction, true);
                } else {
                    writeJsonResponse(rsp, "success", existingAction.getProviderName(), createCachedResponse(existingAction.getExplanation()));
                }
                return;
            }

            int maxLines = 200;
            String maxLinesParam = req.getParameter("maxLines");
            if (maxLinesParam != null) {
                try { maxLines = Integer.parseInt(maxLinesParam); } catch (NumberFormatException ignore) {}
            }

            if (analyzeAll) {
                doExplainAllFailedSteps(req, rsp, maxLines);
            } else {
                doExplainSingleStep(rsp, maxLines);
            }
        } catch (Exception e) {
            LOGGER.severe("=== EXPLAIN ERROR REQUEST FAILED ===");
            LOGGER.severe("Error explaining console error: " + e.getMessage());
            writeJsonResponse(rsp, "error", "Unknown" , "Error: " + e.getMessage());
        }
    }

    private void doExplainSingleStep(StaplerResponse2 rsp, int maxLines) throws IOException {
        PipelineLogExtractor logExtractor = new PipelineLogExtractor(run, maxLines);
        List<String> logLines = logExtractor.getFailedStepLog();
        this.urlString = logExtractor.getUrl();

        String errorText = String.join("\n", logLines);

        ErrorExplainer explainer = new ErrorExplainer();
        try {
            ErrorExplanationAction action = explainer.explainErrorText(errorText, urlString, run);
            writeJsonResponse(rsp, "success", action.getProviderName(), action.getExplanation());
        } catch (ExplanationException ee) {
            writeJsonResponse(rsp, ee.getLevel(), explainer.getProviderName(), ee.getMessage());
        }
    }

    private void doExplainAllFailedSteps(StaplerRequest2 req, StaplerResponse2 rsp, int maxLines) throws IOException {
        TaskListener listener = new LogTaskListener(LOGGER, Level.FINE);
        ErrorExplainer explainer = new ErrorExplainer();

        List<FailedStepInfo> results = explainer.explainAllFailedSteps(
                run,
                listener,
                null, // No log pattern for console explanation
                maxLines,
                null, // Default language
                null  // Use global custom context
        );

        if (results.isEmpty()) {
            writeJsonResponse(rsp, "warning", "Unknown", "No failed steps found to explain.");
            return;
        }

        ErrorExplanationAction action = run.getAction(ErrorExplanationAction.class);
        if (action != null) {
            writeMultiStepJsonResponse(rsp, action, false);
        } else {
            writeJsonResponse(rsp, "success", explainer.getProviderName(), results.get(0).getExplanation());
        }
    }

    /**
     * AJAX endpoint to explain a specific failed step by node ID.
     */
    @RequirePOST
    public void doExplainStep(StaplerRequest2 req, StaplerResponse2 rsp) throws IOException {
        try {
            run.checkPermission(hudson.model.Item.READ);

            String nodeId = req.getParameter("nodeId");
            if (nodeId == null || nodeId.isBlank()) {
                writeJsonResponse(rsp, "error", "Unknown", "Node ID is required.");
                return;
            }

                ErrorExplanationAction existingAction = run.getAction(ErrorExplanationAction.class);
            if (existingAction != null) {
                FailedStepInfo stepInfo = existingAction.getFailedStepByNodeId(nodeId);
                if (stepInfo != null && stepInfo.hasExplanation()) {
                    JSONObject json = buildStepJson(stepInfo);
                    json.put("status", "success");
                    json.put("cached", true);
                    writeJson(rsp, json);
                    return;
                }
            }

            int maxLines = 200;
            String maxLinesParam = req.getParameter("maxLines");
            if (maxLinesParam != null) {
                try { maxLines = Integer.parseInt(maxLinesParam); } catch (NumberFormatException ignore) {}
            }

            PipelineLogExtractor logExtractor = new PipelineLogExtractor(run, maxLines);
            List<FailedStepInfo> allSteps = logExtractor.getAllFailedSteps();

            FailedStepInfo targetStep = null;
            for (FailedStepInfo step : allSteps) {
                if (nodeId.equals(step.getNodeId())) {
                    targetStep = step;
                    break;
                }
            }

            if (targetStep == null) {
                writeJsonResponse(rsp, "error", "Unknown", "Step with node ID " + nodeId + " not found.");
                return;
            }

            TaskListener listener = new LogTaskListener(LOGGER, Level.FINE);
            ErrorExplainer explainer = new ErrorExplainer();

            List<FailedStepInfo> results = explainer.explainAllFailedSteps(
                    run,
                    listener,
                    null,
                    maxLines,
                    null,
                    null
            );

            for (FailedStepInfo result : results) {
                if (nodeId.equals(result.getNodeId())) {
                    JSONObject json = buildStepJson(result);
                    json.put("status", "success");
                    json.put("cached", false);
                    writeJson(rsp, json);
                    return;
                }
            }

            writeJsonResponse(rsp, "error", "Unknown", "Failed to explain step " + nodeId);

        } catch (Exception e) {
            LOGGER.severe("Error explaining step: " + e.getMessage());
            writeJsonResponse(rsp, "error", "Unknown", "Error: " + e.getMessage());
        }
    }

    /**
     * AJAX endpoint to check build status.
     * Returns JSON with buildingStatus to determine if button should be shown. 0 - SUCCESS, 1 - RUNNING, 2 - FINISHED and FAILURE
     */
    @RequirePOST
    public void doCheckBuildStatus(StaplerRequest2 req, StaplerResponse2 rsp) throws ServletException, IOException {
        try {
            run.checkPermission(hudson.model.Item.READ);

            Integer buildingStatus = run.isBuilding() ? 1 : 0;

            if (buildingStatus == 0) {
                Result result = run.getResult();
                if (result == Result.SUCCESS) {
                    buildingStatus = 0;
                } else {
                    buildingStatus = 2;
                }
            }

            int failedStepCount = 0;
            try {
                PipelineLogExtractor extractor = new PipelineLogExtractor(run, 10);
                List<FailedStepInfo> failedSteps = extractor.getAllFailedSteps();
                failedStepCount = failedSteps.size();
            } catch (Exception e) {
                LOGGER.fine("Could not determine failed step count: " + e.getMessage());
            }

            rsp.setContentType("application/json");
            rsp.setCharacterEncoding("UTF-8");
            PrintWriter writer = rsp.getWriter();

            JSONObject json = new JSONObject();
            json.put("buildingStatus", buildingStatus);
            json.put("failedStepCount", failedStepCount);
            writer.write(json.toString());
            writer.flush();
        } catch (Exception e) {
            LOGGER.severe("Error checking build status: " + e.getMessage());
            rsp.setStatus(500);
        }
    }

    private void writeJsonResponse(StaplerResponse2 rsp, String status, String providerName, String message) throws IOException {
        JSONObject json = new JSONObject();
        json.put("status", status);
        json.put("providerName", providerName);
        json.put("message", message);
        json.put("url", urlString);
        json.put("multipleSteps", false);
        writeJson(rsp, json);
    }

    private void writeMultiStepJsonResponse(StaplerResponse2 rsp, ErrorExplanationAction action, boolean cached) throws IOException {
        JSONObject json = new JSONObject();
        json.put("status", "success");
        json.put("providerName", action.getProviderName());
        json.put("multipleSteps", action.hasMultipleSteps());
        json.put("cached", cached);
        json.put("url", action.getUrlString());

        if (action.hasMultipleSteps()) {
            JSONArray stepsArray = new JSONArray();
            for (FailedStepInfo step : action.getFailedSteps()) {
                stepsArray.add(buildStepJson(step));
            }
            json.put("steps", stepsArray);
            json.put("message", action.getExplanation()); // Combined explanation
        } else {
            json.put("message", cached ? createCachedResponse(action.getExplanation()) : action.getExplanation());
        }

        writeJson(rsp, json);
    }

    private JSONObject buildStepJson(FailedStepInfo step) {
        JSONObject stepJson = new JSONObject();
        stepJson.put("nodeId", step.getNodeId());
        stepJson.put("displayName", step.getDisplayName());
        stepJson.put("url", step.getUrl());
        stepJson.put("errorMessage", step.getErrorMessage());
        stepJson.put("explanation", step.getExplanation());
        stepJson.put("hasExplanation", step.hasExplanation());
        return stepJson;
    }

    private void writeJson(StaplerResponse2 rsp, JSONObject json) throws IOException {
        rsp.setContentType("application/json");
        rsp.setCharacterEncoding("UTF-8");
        PrintWriter writer = rsp.getWriter();
        writer.write(json.toString());
        writer.flush();
    }

    /**
     * Create a response indicating this is a cached result.
     * @param explanation The cached explanation
     * @return The response string with cached indicator
     */
    @VisibleForTesting
    String createCachedResponse(String explanation) {
        return explanation + "\n\n[Note: This is a previously generated explanation. Use the 'Generate New' option to create a new one.]";
    }

    public Run<?, ?> getRun() {
        return run;
    }
}
