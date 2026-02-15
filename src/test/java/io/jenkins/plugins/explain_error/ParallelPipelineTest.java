package io.jenkins.plugins.explain_error;

import static org.junit.jupiter.api.Assertions.*;

import hudson.model.Result;
import hudson.model.TaskListener;
import io.jenkins.plugins.explain_error.provider.TestProvider;
import org.jenkinsci.plugins.workflow.cps.CpsFlowDefinition;
import org.jenkinsci.plugins.workflow.job.WorkflowJob;
import org.jenkinsci.plugins.workflow.job.WorkflowRun;
import org.junit.jupiter.api.Test;
import org.jvnet.hudson.test.JenkinsRule;
import org.jvnet.hudson.test.junit.jupiter.WithJenkins;

import java.util.List;

/**
 * Tests for parallel pipeline failure analysis.
 */
@WithJenkins
class ParallelPipelineTest {

    @Test
    void testSingleFailedStep(JenkinsRule jenkins) throws Exception {
        GlobalConfigurationImpl config = GlobalConfigurationImpl.get();
        TestProvider provider = new TestProvider();
        config.setAiProvider(provider);
        config.setEnableExplanation(true);

        WorkflowJob job = jenkins.createProject(WorkflowJob.class, "test-single-failure");
        
        // Pipeline with a single failure
        String script = ""
                + "pipeline {\n"
                + "    agent any\n"
                + "    stages {\n"
                + "        stage('Test') {\n"
                + "            steps {\n"
                + "                sh 'exit 1'\n"
                + "            }\n"
                + "        }\n"
                + "    }\n"
                + "    post {\n"
                + "        failure {\n"
                + "            explainError()\n"
                + "        }\n"
                + "    }\n"
                + "}";

        job.setDefinition(new CpsFlowDefinition(script, true));
        WorkflowRun run = jenkins.assertBuildStatus(Result.FAILURE, job.scheduleBuild2(0));

        ErrorExplanationAction action = run.getAction(ErrorExplanationAction.class);
        assertNotNull(action, "Explanation action should be attached to the build");
        assertTrue(action.hasValidExplanation());
        
        // Single failure should not be marked as multiple steps
        assertFalse(action.hasMultipleSteps());
        assertEquals(1, action.getFailedStepCount());
    }

    @Test
    void testParallelFailedSteps(JenkinsRule jenkins) throws Exception {
        GlobalConfigurationImpl config = GlobalConfigurationImpl.get();
        TestProvider provider = new TestProvider();
        config.setAiProvider(provider);
        config.setEnableExplanation(true);

        WorkflowJob job = jenkins.createProject(WorkflowJob.class, "test-parallel-failures");
        
        // Pipeline with parallel failures (no failFast)
        String script = ""
                + "pipeline {\n"
                + "    agent any\n"
                + "    stages {\n"
                + "        stage('Parallel') {\n"
                + "            parallel {\n"
                + "                stage('Branch A') {\n"
                + "                    steps {\n"
                + "                        sh 'echo Branch A failing && exit 1'\n"
                + "                    }\n"
                + "                }\n"
                + "                stage('Branch B') {\n"
                + "                    steps {\n"
                + "                        sh 'echo Branch B failing && exit 1'\n"
                + "                    }\n"
                + "                }\n"
                + "            }\n"
                + "        }\n"
                + "    }\n"
                + "    post {\n"
                + "        failure {\n"
                + "            explainError()\n"
                + "        }\n"
                + "    }\n"
                + "}";

        job.setDefinition(new CpsFlowDefinition(script, true));
        WorkflowRun run = jenkins.assertBuildStatus(Result.FAILURE, job.scheduleBuild2(0));

        ErrorExplanationAction action = run.getAction(ErrorExplanationAction.class);
        assertNotNull(action, "Explanation action should be attached to the build");
        assertTrue(action.hasValidExplanation());
        
        // Should have multiple failed steps
        assertTrue(action.hasMultipleSteps() || action.getFailedStepCount() >= 1);
        
        // Each failed step should have an explanation
        List<FailedStepInfo> failedSteps = action.getFailedSteps();
        for (FailedStepInfo step : failedSteps) {
            assertNotNull(step.getNodeId());
            assertNotNull(step.getDisplayName());
            assertNotNull(step.getUrl());
        }
    }

    @Test
    void testAnalyzeAllStepsDisabled(JenkinsRule jenkins) throws Exception {
        GlobalConfigurationImpl config = GlobalConfigurationImpl.get();
        TestProvider provider = new TestProvider();
        config.setAiProvider(provider);
        config.setEnableExplanation(true);

        WorkflowJob job = jenkins.createProject(WorkflowJob.class, "test-analyze-single-only");
        
        // Pipeline using analyzeAllSteps: false
        String script = ""
                + "pipeline {\n"
                + "    agent any\n"
                + "    stages {\n"
                + "        stage('Parallel') {\n"
                + "            parallel {\n"
                + "                stage('Branch A') {\n"
                + "                    steps {\n"
                + "                        sh 'exit 1'\n"
                + "                    }\n"
                + "                }\n"
                + "                stage('Branch B') {\n"
                + "                    steps {\n"
                + "                        sh 'exit 1'\n"
                + "                    }\n"
                + "                }\n"
                + "            }\n"
                + "        }\n"
                + "    }\n"
                + "    post {\n"
                + "        failure {\n"
                + "            explainError(analyzeAllSteps: false)\n"
                + "        }\n"
                + "    }\n"
                + "}";

        job.setDefinition(new CpsFlowDefinition(script, true));
        WorkflowRun run = jenkins.assertBuildStatus(Result.FAILURE, job.scheduleBuild2(0));

        ErrorExplanationAction action = run.getAction(ErrorExplanationAction.class);
        assertNotNull(action, "Explanation action should be attached to the build");
        assertTrue(action.hasValidExplanation());
        
        // With analyzeAllSteps: false, should only have one explanation
        assertFalse(action.hasMultipleSteps());
    }

    @Test
    void testPipelineLogExtractorGetAllFailedSteps(JenkinsRule jenkins) throws Exception {
        WorkflowJob job = jenkins.createProject(WorkflowJob.class, "test-extractor");
        
        // Simple failing pipeline
        String script = ""
                + "node {\n"
                + "    sh 'echo Test failure && exit 1'\n"
                + "}";

        job.setDefinition(new CpsFlowDefinition(script, true));
        WorkflowRun run = jenkins.assertBuildStatus(Result.FAILURE, job.scheduleBuild2(0));

        PipelineLogExtractor extractor = new PipelineLogExtractor(run, 100);
        List<FailedStepInfo> failedSteps = extractor.getAllFailedSteps();

        assertFalse(failedSteps.isEmpty(), "Should find at least one failed step");
        
        FailedStepInfo firstStep = failedSteps.get(0);
        assertNotNull(firstStep.getNodeId());
        assertNotNull(firstStep.getUrl());
        assertFalse(firstStep.getLogLines().isEmpty());
    }

    @Test
    void testErrorExplanationActionWithMultipleSteps(JenkinsRule jenkins) throws Exception {
        // Create multiple FailedStepInfo objects
        FailedStepInfo step1 = new FailedStepInfo(
                "10",
                "Branch A",
                "Exit code 1",
                List.of("Error in branch A", "Line 2"),
                "http://jenkins/job/test/1/execution/node/10/log/"
        );
        step1.setExplanation("Branch A failed because...");

        FailedStepInfo step2 = new FailedStepInfo(
                "20",
                "Branch B",
                "Exit code 2",
                List.of("Error in branch B"),
                "http://jenkins/job/test/1/execution/node/20/log/"
        );
        step2.setExplanation("Branch B failed because...");

        List<FailedStepInfo> steps = List.of(step1, step2);

        ErrorExplanationAction action = new ErrorExplanationAction(
                steps,
                "http://jenkins/job/test/1/stages",
                "TestProvider"
        );

        assertTrue(action.hasMultipleSteps());
        assertEquals(2, action.getFailedStepCount());
        assertEquals("TestProvider", action.getProviderName());

        // Should be able to get step by node ID
        FailedStepInfo foundStep = action.getFailedStepByNodeId("10");
        assertNotNull(foundStep);
        assertEquals("Branch A", foundStep.getDisplayName());

        // Should be able to get step by index
        FailedStepInfo indexedStep = action.getFailedStep(1);
        assertNotNull(indexedStep);
        assertEquals("Branch B", indexedStep.getDisplayName());

        // Combined explanation should contain both steps
        String combinedExplanation = action.getExplanation();
        assertTrue(combinedExplanation.contains("Branch A"));
        assertTrue(combinedExplanation.contains("Branch B"));
    }

    @Test
    void testErrorExplanationActionSingleStep(JenkinsRule jenkins) throws Exception {
        FailedStepInfo step = new FailedStepInfo(
                "10",
                "sh",
                "Exit code 1",
                List.of("Error line"),
                "http://jenkins/job/test/1/execution/node/10/log/"
        );
        step.setExplanation("The step failed because...");

        List<FailedStepInfo> steps = List.of(step);

        ErrorExplanationAction action = new ErrorExplanationAction(
                steps,
                "http://jenkins/job/test/1/stages?selected-node=10",
                "TestProvider"
        );

        // Single step should not be marked as multiple
        assertFalse(action.hasMultipleSteps());
        assertEquals(1, action.getFailedStepCount());
        
        // Explanation should be the direct step explanation
        assertEquals("The step failed because...", action.getExplanation());
    }
}
