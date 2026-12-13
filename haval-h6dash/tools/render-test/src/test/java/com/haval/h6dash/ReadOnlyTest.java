package com.haval.h6dash;

import org.junit.Test;

import java.io.File;
import java.nio.file.Files;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/** The app must never write to the car: no setter is looked up or called anywhere in the source. */
public class ReadOnlyTest {
    static final Pattern WRITE = Pattern.compile(
        "setProperty|setVehicleFunction|setHvacFunction|setFunctionValue|\"set[A-Z]\\w*\"|Settings\\.(System|Global|Secure)\\.put|Runtime\\.getRuntime|ProcessBuilder|SystemProperties");

    @Test public void noWritePaths() throws Exception {
        File dir = new File(System.getProperty("src.dir", "src/main-java/com/haval/h6dash"));
        if (!dir.isDirectory()) dir = new File("../../app/src/main/java/com/haval/h6dash");   // layout in the delivered folder
        File[] files = dir.listFiles();
        assertTrue("source not found at " + dir.getAbsolutePath(), files != null && files.length > 5);
        StringBuilder hits = new StringBuilder();
        for (File f : files) {
            if (!f.getName().endsWith(".java")) continue;
            String[] lines = new String(Files.readAllBytes(f.toPath()), "UTF-8").split("\n");
            for (int i = 0; i < lines.length; i++) {
                Matcher m = WRITE.matcher(lines[i]);
                if (m.find()) hits.append(f.getName()).append(':').append(i + 1).append(' ').append(lines[i].trim()).append('\n');
            }
        }
        assertEquals("", hits.toString());
    }

    /** Every method the app looks up by name (car service and vendor API) is on this read-only list. */
    static final java.util.Set<String> ALLOWED = new java.util.HashSet<String>(java.util.Arrays.asList(
        "createCar", "connect", "disconnect", "getCarManager", "getPropertyList", "getPropertyId", "getAreaIds",
        "getProperty", "getValue", "initFunction", "getVehicleFunctionValue", "getVehicleFunctionState",
        "getHvacFunctionValue", "getHvacFunctionState", "getVehicleGear", "toTemperatureValue"));
    static final Pattern LOOKUP = Pattern.compile("get(?:Declared)?Method\\(\\s*\"(\\w+)\"");

    @Test public void onlyReadMethodsAreLookedUp() throws Exception {
        File dir = new File(System.getProperty("src.dir", "src/main-java/com/haval/h6dash"));
        if (!dir.isDirectory()) dir = new File("../../app/src/main/java/com/haval/h6dash");
        StringBuilder bad = new StringBuilder();
        int seen = 0;
        for (File f : dir.listFiles()) {
            if (!f.getName().endsWith(".java")) continue;
            Matcher m = LOOKUP.matcher(new String(Files.readAllBytes(f.toPath()), "UTF-8"));
            while (m.find()) { seen++; if (!ALLOWED.contains(m.group(1))) bad.append(f.getName()).append(": ").append(m.group(1)).append('\n'); }
        }
        assertTrue("found no lookups at all, so the scan is broken", seen > 10);
        assertEquals("", bad.toString());
    }
}
