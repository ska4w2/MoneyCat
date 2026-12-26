package io.github.localledger.capture;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

import java.io.File;
import java.nio.file.Files;
import java.util.Properties;

public class ProcessStateFileTest {
    @Test public void updatesAreVisibleAcrossInstancesAndNeverOverwriteSeed() throws Exception {
        File directory = Files.createTempDirectory("capture-state-test").toFile();
        ProcessStateFile first = new ProcessStateFile(directory, "state");
        ProcessStateFile second = new ProcessStateFile(directory, "state");
        Properties seed = new Properties();
        seed.setProperty("seed", "yes");
        first.initialize(seed);
        first.initialize(new Properties());

        first.update(properties -> properties.setProperty("value", "hello-longer"));
        assertEquals("hello-longer", second.getString("value", ""));
        assertEquals("yes", second.getString("seed", ""));

        second.update(properties -> properties.setProperty("value", "x"));
        assertEquals("x", first.getString("value", ""));
    }
}
