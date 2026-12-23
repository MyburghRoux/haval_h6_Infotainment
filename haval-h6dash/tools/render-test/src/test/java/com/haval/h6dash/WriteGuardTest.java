package com.haval.h6dash;

import org.junit.Test;

import java.io.File;
import java.nio.file.Files;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * Writes to the car go one way only: Controls (with its allow-list) calls the three send
 * methods in AptivBridge, and those are the only places the vendor setters appear. Nothing
 * else writes: no car properties, no system settings, no shell commands. (This was
 * ReadOnlyTest until the 2026-12-15 controls.)
 */
public class WriteGuardTest {
    static final Pattern WRITE = Pattern.compile(
        "setProperty|setVehicleFunction|setHvacFunction|setFunctionValue|\"set[A-Z]\\w*\"|Settings\\.(System|Global|Secure)\\.put|Runtime\\.getRuntime|ProcessBuilder|SystemProperties");
    /** The vendor setters, allowed in AptivBridge only. */
    static final java.util.Set<String> SETTERS = new java.util.HashSet<String>(java.util.Arrays.asList(
        "setHvacFunctionAction", "setHvacFunctionValue", "setVehicleFunctionValue",
        "setPropertyValue",   // one raw drive mode command, from Controls.raceTest only (driver's ask 2026-12-23)
        "setGroupVolume",   // media volume, driver's yes 2026-12-17 (sent only through Controls.volume)
        // the amplifier's sound, driver's ask 2026-12-23 (only through Controls, checked by CarSound's allow-list)
        "setTuningCommand", "setSpeakerDelay", "setAudioBalance", "setAudioFade", "setSpeedCompensationLevel",
        "setAudioBestPosition", "setAudioEQ", "enableDTSForInternalAMP"));

    static File src() {
        File dir = new File(System.getProperty("src.dir", "src/main-java/com/haval/h6dash"));
        if (!dir.isDirectory()) dir = new File("../../app/src/main/java/com/haval/h6dash");   // layout in the delivered folder
        return dir;
    }

    /** The 360 camera commands (2026-12-16, Trail camera), allowed in TrailCamera only. */
    static final java.util.Set<String> CAMERA = new java.util.HashSet<String>(java.util.Arrays.asList(
        "setAvmStartByKey", "setAvmExit", "setViewAngleSwitchMode", "setDMode"));
    /** Filling in a cluster message (a picture on the cluster or HUD), in ClusterBridge only (driver's picks 2026-12-22). */
    static final java.util.Set<String> CLUSTER = new java.util.HashSet<String>(java.util.Arrays.asList(
        "setNaviApp", "setNaviStatus", "setNextRoadName", "setNextArrowIcon",
        "setDistanceToNextArrow", "setDistanceToNextArrowUnit",
        "setSequenceNO", "setThemeID", "setLayoutType", "setThemePackageName", "setThemeVersion"));   // which of GWM's cluster designs to show (driver's yes 2026-12-23)
    static final Pattern SET_NAME = Pattern.compile("\"(set[A-Z]\\w*)\"");
    static final Pattern OTHER_WRITE = Pattern.compile(
        "setProperty|setVehicleFunction|setHvacFunction|setFunctionValue|Settings\\.(System|Global|Secure)\\.put|Runtime\\.getRuntime|ProcessBuilder|SystemProperties");

    /** Every "setX" string on the line is one of the camera commands, and nothing else writes. */
    static boolean cameraOnly(String line) { return only(CAMERA, line); }
    static boolean only(java.util.Set<String> names, String line) {
        Matcher m = SET_NAME.matcher(line);
        boolean any = false;
        while (m.find()) { if (!names.contains(m.group(1))) return false; any = true; }
        return any && !OTHER_WRITE.matcher(line).find();
    }

    @Test public void writesOnlyInTheBridge() throws Exception {
        File[] files = src().listFiles();
        assertTrue("source not found at " + src().getAbsolutePath(), files != null && files.length > 5);
        StringBuilder hits = new StringBuilder();
        int inBridge = 0, inCamera = 0, inTheme = 0, inExpert = 0, inPopup = 0, inProjection = 0, inVolPopup = 0, inCluster = 0, inPack = 0;
        for (File f : files) {
            if (!f.getName().endsWith(".java")) continue;
            String[] lines = new String(Files.readAllBytes(f.toPath()), "UTF-8").split("\n");
            for (int i = 0; i < lines.length; i++) {
                Matcher m = WRITE.matcher(lines[i]);
                if (!m.find()) continue;
                boolean vendorSetter = SETTERS.contains(m.group().replace("\"", "")) || m.group().startsWith("setHvacFunction") || m.group().startsWith("setVehicleFunction");
                if (f.getName().equals("AptivBridge.java") && vendorSetter) { inBridge++; continue; }
                if (f.getName().equals("TrailCamera.java") && cameraOnly(lines[i])) { inCamera++; continue; }
                if (f.getName().equals("ClusterBridge.java") && only(CLUSTER, lines[i])) { inCluster++; continue; }
                // Expert Mode: which of the car's presets is in use, as the car's own screen records it (2026-12-17)
                if (f.getName().equals("Controls.java") && lines[i].contains("Settings.System.putInt(") && lines[i].contains("Car.EXPERT_SELECT")) { inExpert++; continue; }
                // The climate popup guard: only that one key, only in PopupGuard (driver's yes 2026-12-17)
                // The phone projection switches: one write, of a key Controls checks against PROJECTION_KEYS.
                if (f.getName().equals("Controls.java") && lines[i].contains("Settings.System.putInt(cr, key, on ? 1 : 0)")) { inProjection++; continue; }
                if (f.getName().equals("PopupGuard.java") && lines[i].contains("Settings.System.putInt(cr, KEY,")) { inPopup++; continue; }
                // The car's volume popup kept away for H6 Dash's own volume change: one key, set and put back (driver's ask 2026-12-17)
                if (f.getName().equals("Controls.java") && lines[i].contains("Settings.System.putInt(") && lines[i].contains("AUDIO_HMI")) { inVolPopup++; continue; }
                // ... and while H6 Dash is in front (driver, 2026-12-19: the steering wheel buttons still showed it): set and put back in PopupGuard
                if (f.getName().equals("PopupGuard.java") && lines[i].contains("Settings.System.putInt(cr, Controls.AUDIO_HMI,")) { inVolPopup++; continue; }
                // The centre screen's theme pack: one key, one of three packs (driver's yes 2026-12-23)
                if (f.getName().equals("Controls.java") && lines[i].contains("Settings.System.putString(cr, THEME_PACK, pack)")) { inPack++; continue; }
                // Send logs (driver, 2026-12-19): reads the system log for the zip, nothing else
                if (f.getName().equals("PhoneShare.java") && lines[i].contains("new ProcessBuilder(\"logcat\", \"-d\",")) continue;
                if (f.getName().equals("ThemeBridge.java") && lines[i].contains("\"setTheme\"") && !OTHER_WRITE.matcher(lines[i]).find()) { inTheme++; continue; }
                hits.append(f.getName()).append(':').append(i + 1).append(' ').append(lines[i].trim()).append('\n');
            }
        }
        assertEquals("", hits.toString());
        assertTrue("the bridge's setters weren't found, so the scan is broken", inBridge >= 3);
        assertTrue("the camera commands weren't found, so the scan is broken", inCamera >= 3);
        assertTrue("the cluster messages weren't found, so the scan is broken", inCluster >= 5);
        assertTrue("the theme switch wasn't found, so the scan is broken", inTheme == 1);
        assertTrue("one theme pack write, in Controls", inPack == 1);
        assertTrue("one Expert preset write, in Controls", inExpert == 1);
        assertTrue("the popup guard sets, holds and restores one key", inPopup == 3);
        assertTrue("the volume popup key is set, held and restored, in Controls and PopupGuard", inVolPopup == 5);
        assertTrue("one head-unit switch write, in Controls (projection keys and the Test tab's listed keys)", inProjection == 1);
    }

    /** Every method looked up by name is a read, or one of the three setters inside AptivBridge. */
    static final java.util.Set<String> READS = new java.util.HashSet<String>(java.util.Arrays.asList(
        "createCar", "connect", "disconnect", "getCarManager", "getPropertyList", "getPropertyId", "getAreaIds",
        "getProperty", "getValue", "initFunction", "getVehicleFunctionValue", "getVehicleFunctionState",
        "getManager", "getHvacFunctionValue", "getHvacFunctionState", "getVehicleGear", "toTemperatureValue",
        "getAptivAvmManager", "getAptivRvcManager", "isLiveFrameSupported", "getLatestLiveFrame",
        "getVehicleFunctionValueArray",
        "createInsecureRfcommSocket",   // Bluetooth: the dongle's channel-1 socket
        "createThemeManager", "isConnected", "getLocalThemeList", "getCurrentTheme",
        "getSpeakerDelay", "getAudioBalance", "getAudioFade", "getSpeedCompensationLevel", "getAudioBestPosition",
        "isDTSForInternalAMPEnabled", "getAudioEQIndex",               // the car's sound settings
        "getGroupVolume", "getGroupMaxVolume",                         // media volume reads
        "getIPodManager", "getId3Info", "getTitle", "getArtist", "getAlbum", "getPlaybackStatus",
        "getPlaybackDuration", "getPlaybackElapsedTime", "getArtwork"));   // CarPlay now playing   // theme service reads   // Bluetooth: the dongle's channel-1 socket
    static final Pattern LOOKUP = Pattern.compile("get(?:Declared)?Method\\(\\s*\"(\\w+)\"");

    @Test public void onlyKnownMethodsAreLookedUp() throws Exception {
        StringBuilder bad = new StringBuilder();
        int seen = 0;
        for (File f : src().listFiles()) {
            if (!f.getName().endsWith(".java")) continue;
            Matcher m = LOOKUP.matcher(new String(Files.readAllBytes(f.toPath()), "UTF-8"));
            while (m.find()) {
                seen++;
                String n = m.group(1);
                if (READS.contains(n)) continue;
                if (SETTERS.contains(n) && f.getName().equals("AptivBridge.java")) continue;
                if (n.equals("notifyValue") && f.getName().equals("ClusterBridge.java")) continue;   // the cluster's message channel (2026-12-22)
                if (n.equals("setTheme") && f.getName().equals("ThemeBridge.java")) continue;   // the theme switch, driver's yes 2026-12-17
                if (n.equals("playControl") && f.getName().equals("NowPlaying.java")) continue;   // next / previous / play-pause, driver's ask 2026-12-17
                bad.append(f.getName()).append(": ").append(n).append('\n');
            }
        }
        assertTrue("found no lookups at all, so the scan is broken", seen > 10);
        assertEquals("", bad.toString());
    }

    /** Only Controls switches the theme. */
    @Test public void onlyControlsSwitchesTheme() throws Exception {
        StringBuilder bad = new StringBuilder();
        int seen = 0;
        Pattern apply = Pattern.compile("\\.switchTo\\(");
        for (File f : src().listFiles()) {
            if (!f.getName().endsWith(".java")) continue;
            Matcher m = apply.matcher(new String(Files.readAllBytes(f.toPath()), "UTF-8"));
            while (m.find()) { seen++; if (!f.getName().equals("Controls.java")) bad.append(f.getName()).append('\n'); }
        }
        assertEquals("Controls switches the theme once", 1, seen);
        assertEquals("", bad.toString());
    }

    /** Only Controls calls the bridge's send methods, so every write passes its allow-list. */
    static final Pattern SEND = Pattern.compile("\\.(send(HvacAction|HvacValue|Setting|Navigating|Arrow|Tilt|ClusterTheme|DriveCommand|Tuning|Delay|Sound)|setMediaVolume)\\(");

    @Test public void onlyControlsSends() throws Exception {
        StringBuilder bad = new StringBuilder();
        int seen = 0;
        for (File f : src().listFiles()) {
            if (!f.getName().endsWith(".java")) continue;
            Matcher m = SEND.matcher(new String(Files.readAllBytes(f.toPath()), "UTF-8"));
            while (m.find()) { seen++; if (!f.getName().equals("Controls.java")) bad.append(f.getName()).append(": ").append(m.group()).append('\n'); }
        }
        assertTrue("Controls makes all three kinds of call", seen >= 3);
        assertEquals("", bad.toString());
    }
}
