package io.jenkins.plugins.explain_error;

import static org.junit.jupiter.api.Assertions.*;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Tests for {@link FailedStepInfo} model class.
 */
class FailedStepInfoTest {

    @Test
    void testBasicConstruction() {
        List<String> logLines = Arrays.asList("Line 1", "Line 2", "Line 3");
        FailedStepInfo info = new FailedStepInfo(
                "12",
                "sh",
                "Command failed with exit code 1",
                logLines,
                "http://jenkins/job/test/1/execution/node/12/log/"
        );

        assertEquals("12", info.getNodeId());
        assertEquals("sh", info.getDisplayName());
        assertEquals("Command failed with exit code 1", info.getErrorMessage());
        assertEquals(logLines, info.getLogLines());
        assertEquals("http://jenkins/job/test/1/execution/node/12/log/", info.getUrl());
        assertNull(info.getExplanation());
        assertFalse(info.hasExplanation());
    }

    @Test
    void testGetLogContent() {
        List<String> logLines = Arrays.asList("Error: something went wrong", "at line 42", "Stack trace here");
        FailedStepInfo info = new FailedStepInfo("1", "test", null, logLines, "http://test");

        String expected = "Error: something went wrong\nat line 42\nStack trace here";
        assertEquals(expected, info.getLogContent());
    }

    @Test
    void testEmptyLogLines() {
        FailedStepInfo info = new FailedStepInfo("1", "test", null, Collections.emptyList(), "http://test");
        
        assertEquals("", info.getLogContent());
        assertTrue(info.getLogLines().isEmpty());
    }

    @Test
    void testSetExplanation() {
        FailedStepInfo info = new FailedStepInfo("1", "test", null, Collections.emptyList(), "http://test");
        
        assertFalse(info.hasExplanation());
        assertNull(info.getExplanation());

        info.setExplanation("This error occurred because...");
        
        assertTrue(info.hasExplanation());
        assertEquals("This error occurred because...", info.getExplanation());
    }

    @Test
    void testHasExplanationWithBlankString() {
        FailedStepInfo info = new FailedStepInfo("1", "test", null, Collections.emptyList(), "http://test");
        
        info.setExplanation("   ");
        assertFalse(info.hasExplanation());
        
        info.setExplanation("");
        assertFalse(info.hasExplanation());
    }

    @Test
    void testNullErrorMessage() {
        FailedStepInfo info = new FailedStepInfo("1", "test", null, Collections.emptyList(), "http://test");
        assertNull(info.getErrorMessage());
    }

    @Test
    void testLogLinesAreUnmodifiable() {
        List<String> logLines = Arrays.asList("Line 1", "Line 2");
        FailedStepInfo info = new FailedStepInfo("1", "test", null, logLines, "http://test");

        assertThrows(UnsupportedOperationException.class, () -> {
            info.getLogLines().add("New line");
        });
    }

    @Test
    void testToString() {
        List<String> logLines = Arrays.asList("Line 1", "Line 2", "Line 3");
        FailedStepInfo info = new FailedStepInfo("12", "sh", "error", logLines, "http://test");

        String result = info.toString();
        assertTrue(result.contains("nodeId=12"));
        assertTrue(result.contains("displayName=sh"));
        assertTrue(result.contains("logLines=3"));
    }
}
