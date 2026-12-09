package io.github.f000nkkk.livingrealms.foundation.config;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.api.parallel.Resources;

import static org.junit.jupiter.api.Assertions.*;

@ResourceLock(Resources.SYSTEM_PROPERTIES)
final class ExperimentalFeaturesTest {
    @Test
    void defaultsOffAndOnlyExplicitTrueEnablesMode() {
        String previous = System.getProperty(ExperimentalFeatures.PROPERTY);
        try {
            System.clearProperty(ExperimentalFeatures.PROPERTY);
            assertFalse(ExperimentalFeatures.enabled());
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
    void obsoleteFeatureFlagsCannotEnableExperimentalMode() {
        for (String legacy : new String[]{"livingrealms.backdrop.experimental", "livingrealms.experimental.surveySnapshots"}) {
            assertLegacyFlagIgnored(legacy);
        }
    }

    private static void assertLegacyFlagIgnored(String legacy) {
        String prior = System.getProperty(legacy);
        String previous = System.getProperty(ExperimentalFeatures.PROPERTY);
        try {
            System.clearProperty(ExperimentalFeatures.PROPERTY);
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
