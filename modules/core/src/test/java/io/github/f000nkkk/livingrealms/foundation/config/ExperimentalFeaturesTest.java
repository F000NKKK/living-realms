package io.github.f000nkkk.livingrealms.foundation.config;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.api.parallel.Resources;

import static org.junit.jupiter.api.Assertions.*;

@ResourceLock(Resources.SYSTEM_PROPERTIES)
final class ExperimentalFeaturesTest {
    @Test
    void defaultBuildEnablesFeaturesAndExplicitFalseStillOptsOut() {
        String previous = System.getProperty(ExperimentalFeatures.PROPERTY);
        try {
            System.clearProperty(ExperimentalFeatures.PROPERTY);
            assertTrue(ExperimentalFeatures.enabled());
            for (String value : new String[]{"", "false", "FALSE", "1", "yes", "on", " true ", "unexpected"}) {
                System.setProperty(ExperimentalFeatures.PROPERTY, value);
                assertFalse(ExperimentalFeatures.enabled(), value);
            }
            for (String value : new String[]{"true", "TRUE", "TrUe"}) {
                System.setProperty(ExperimentalFeatures.PROPERTY, value);
                assertTrue(ExperimentalFeatures.enabled(), value);
            }
        } finally {
            if (previous == null) {
                System.clearProperty(ExperimentalFeatures.PROPERTY);
            } else {
                System.setProperty(ExperimentalFeatures.PROPERTY, previous);
            }
        }
    }

    @Test
    void surveyGpuIsStandardAndEitherExplicitOptOutDisablesIt() {
        String previousMode = System.getProperty(ExperimentalFeatures.PROPERTY);
        String previousGpu = System.getProperty(ExperimentalFeatures.SURVEY_GPU_PROPERTY);
        try {
            System.clearProperty(ExperimentalFeatures.PROPERTY);
            System.clearProperty(ExperimentalFeatures.SURVEY_GPU_PROPERTY);
            assertTrue(ExperimentalFeatures.surveyGpuEnabled());
            System.setProperty(ExperimentalFeatures.PROPERTY, "false");
            System.setProperty(ExperimentalFeatures.SURVEY_GPU_PROPERTY, "true");
            assertFalse(ExperimentalFeatures.surveyGpuEnabled());
            System.setProperty(ExperimentalFeatures.PROPERTY, "true");
            assertTrue(ExperimentalFeatures.surveyGpuEnabled());
            System.clearProperty(ExperimentalFeatures.SURVEY_GPU_PROPERTY);
            assertTrue(ExperimentalFeatures.surveyGpuEnabled());
            assertTrue(ExperimentalFeatures.enabled());
            for (String invalid : new String[]{"", "false", "1", " true "}) {
                System.setProperty(ExperimentalFeatures.SURVEY_GPU_PROPERTY, invalid);
                assertFalse(ExperimentalFeatures.surveyGpuEnabled());
            }
            System.setProperty(ExperimentalFeatures.SURVEY_GPU_PROPERTY, "TRUE");
            assertTrue(ExperimentalFeatures.surveyGpuEnabled());
        } finally {
            if (previousMode == null) {
                System.clearProperty(ExperimentalFeatures.PROPERTY);
            } else {
                System.setProperty(ExperimentalFeatures.PROPERTY, previousMode);
            }
            if (previousGpu == null) {
                System.clearProperty(ExperimentalFeatures.SURVEY_GPU_PROPERTY);
            } else {
                System.setProperty(ExperimentalFeatures.SURVEY_GPU_PROPERTY, previousGpu);
            }
        }
    }

    @Test
    void obsoleteFlagsCannotOverrideTheExplicitCompatibilityOptOut() {
        for (String legacy : new String[]{"livingrealms.backdrop.experimental", "livingrealms.experimental.surveySnapshots"}) {
            assertLegacyFlagIgnored(legacy);
        }
    }

    private static void assertLegacyFlagIgnored(String legacy) {
        String prior = System.getProperty(legacy);
        String previous = System.getProperty(ExperimentalFeatures.PROPERTY);
        try {
            System.setProperty(ExperimentalFeatures.PROPERTY, "false");
            System.setProperty(legacy, "true");
            assertFalse(ExperimentalFeatures.enabled());
        } finally {
            if (previous == null) {
                System.clearProperty(ExperimentalFeatures.PROPERTY);
            } else {
                System.setProperty(ExperimentalFeatures.PROPERTY, previous);
            }
            if (prior == null) {
                System.clearProperty(legacy);
            } else {
                System.setProperty(legacy, prior);
            }
        }
    }
}
