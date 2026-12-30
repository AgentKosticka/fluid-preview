package com.agentkosticka.fluidpreview;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ReachSettingsTest {
    @TempDir Path temp;

    @Test void previousDefaultAndMaximumNoLongerCutWaterfallsShort() throws IOException {
        var path=temp.resolve("old.json");
        for(int oldDepth:new int[]{6,12}) {
            Files.writeString(path,"{\"radius\":12,\"depth\":"+oldDepth+"}");
            var settings=Settings.load(path);
            assertEquals(72,settings.depth);
            assertEquals(16,settings.radius);
            settings.save(path);
            settings=Settings.load(path);
            assertEquals(72,settings.depth);
            assertEquals(2,settings.reachVersion);
        }
    }

    @Test void deliberateShorterAndNewlyConfiguredLimitsArePreserved() throws IOException {
        var path=temp.resolve("custom.json");
        Files.writeString(path,"{\"radius\":7,\"depth\":3}");
        var settings=Settings.load(path);
        assertEquals(7,settings.radius);
        assertEquals(3,settings.depth);
        Files.writeString(path,"{\"reachVersion\":2,\"radius\":12,\"depth\":6}");
        settings=Settings.load(path);
        assertEquals(12,settings.radius);
        assertEquals(6,settings.depth);
    }

    @Test void optionalLavaRenewalDefaultsOffAndRoundTripsIndependently() throws IOException {
        var path=temp.resolve("old.json");
        Files.writeString(path,"{\"renewable\":true}");
        var settings=Settings.load(path);
        assertTrue(settings.renewable);
        assertFalse(settings.renewableLava);
        settings.renewable=false;
        settings.renewableLava=true;
        settings.save(path);
        settings=Settings.load(path);
        assertFalse(settings.renewable);
        assertTrue(settings.renewableLava);
    }

    @Test void reachIsBoundedEvenWhenConfigWasManuallyEdited() throws IOException {
        var path=temp.resolve("oversized.json");
        Files.writeString(path,"{\"reachVersion\":2,\"radius\":9999,\"depth\":9999}");
        var settings=Settings.load(path);
        assertEquals(Settings.MAX_RADIUS,settings.radius);
        assertEquals(Settings.MAX_DEPTH,settings.depth);
    }
}
