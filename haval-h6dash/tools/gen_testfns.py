#!/usr/bin/env python3
"""Generate TestFns.java (the Test tab's table) from the decoded head-unit dump.

Inputs (gitignored, from tools/car.sh fulldump + the 2026-12-17 decode):
  recon/dump-<date>/fn-AptivCarSettingFunction.txt   value NAME, every constant in the car's library
  recon/dump-<date>/fn-AptivCarHvacFunction.txt      same for the climate library
Value names come from the library's own constants (e.g. DOME_LAMP_DELAY_TIME_10S = 1); the tables
below add what name matching can't find, and decide what the Test tab may write.

Usage: tools/gen_testfns.py ../recon/dump-20261216 > app/src/main/java/com/haval/h6dash/TestFns.java
"""
import re
import sys

DUMP = sys.argv[1]


def load(p):
    out = []
    for line in open(p):
        a = line.split()
        if len(a) >= 2:
            try:
                out.append((int(a[0], 0), a[1]))
            except ValueError:
                pass
    return out


ACRO = {"ldw", "lka", "lck", "awd", "ev", "2wd", "4wd", "tcs", "vdc", "esp", "hud", "tod", "plg", "kpa", "psi",
        "pm25", "aqs", "hmi", "ac", "dms", "cco", "dst", "tab", "eps", "4h", "2h", "4l", "soc", "soh", "wpc", "vr",
        "tcu", "ecm", "rr", "fl", "fr", "rl", "u", "hvac", "adas", "bt"}
WORDS = {"brigntness": "brightness", "onoff": "", "kmph": "km/h", "per": "%", "cel": "°C", "fah": "°F",
         "min": "min", "s": "s", "hk": "HK", "sk": "SK"}


def words(s):
    out = []
    for t in s.lower().split("_"):
        if re.fullmatch(r"level\d", t):
            out.append("level " + t[5:])
            continue
        m = re.fullmatch(r"(\d+)(min|s|kmph|per)", t)
        if m:
            out.append(m.group(1) + " " + WORDS[m.group(2)])
            continue
        if t in WORDS:
            if WORDS[t]:
                out.append(WORDS[t])
            continue
        out.append(t.upper() if t in ACRO else t)
    s = " ".join(out).strip()
    s = s.replace("1 3 open", "1/3 open")
    s = re.sub(r"^% (\d+)", r"\1 %", s)
    return s[:1].upper() + s[1:]


def label(fn_name):
    for c in CATS:
        if fn_name.startswith(c[0]):
            return c[1], words(fn_name[len(c[0]):])
    return "Other", words(fn_name)


CATS = [("LIGHT_", "Lights"), ("DRIVING_", "Driving"), ("SEAT_", "Seats"), ("INTELLIGENT_", "Driver assist"),
        ("PARKING_", "Parking"), ("HUD_", "Head-up display"), ("COMFORT_", "Comfort"), ("OFFROAD_", "Off-road and tyres"),
        ("EXPERT_", "Expert Mode"), ("INFORMATION_", "12 V battery"), ("BRIGHTNESS_", "Screens"), ("DISPLAY_", "Screens"),
        ("VIDEO_", "Screens"), ("FACTORY_", "System"), ("POWER_", "System"), ("VEHICLE_VR_", "Body"),
        ("VEHICLE_ACCOUNT", "Seats"), ("DMS_", "Driver monitoring"), ("RE300_", "Hybrid (not this car)")]

# Constant groups for functions name matching misses: function id -> constant prefix.
MANUAL_GROUP = {64: "SEAT_HEATING_", 65: "SEAT_HEATING_", 66: "SEAT_VENTILATION_", 67: "SEAT_VENTILATION_",
                68: "SEAT_MASSAGE_", 69: "SEAT_MASSAGE_", 70: "SEAT_WAIST_SUPPORTER_", 71: "SEAT_WAIST_SUPPORTER_",
                74: "SEAT_MASSAGE_MODE_", 75: "SEAT_SUPPORT_POSITION_", 77: "SEAT_HEATING_REMINDER_",
                85: "WARNING_SENSITIVITY_", 92: "WARNING_SENSITIVITY_", 108: "WARNING_SENSITIVITY_",
                144: "WASH_WIPE_TIME_", 154: "WPC_CHARGE_STATE_", 187: "DIFFERENTIAL_LOCK_", 257: "ESP_",
                258: "TAB_", 259: "TAB_", 321: "WINDOW_STATE_", 322: "WINDOW_STATE_", 323: "WINDOW_STATE_",
                324: "WINDOW_STATE_", 325: "SUN_ROOF_", 326: "SUN_ROOF_", 329: "WINDOW_STATE_POSITION_",
                330: "WINDOW_STATE_POSITION_", 331: "WINDOW_STATE_POSITION_", 332: "WINDOW_STATE_POSITION_",
                333: "WINDOW_STATE_LEARN_", 334: "WINDOW_STATE_LEARN_", 335: "WINDOW_STATE_LEARN_",
                336: "WINDOW_STATE_LEARN_", 337: "WINDOW_STATE_HOT_PROTECT_", 338: "WINDOW_STATE_HOT_PROTECT_",
                339: "WINDOW_STATE_HOT_PROTECT_", 340: "WINDOW_STATE_HOT_PROTECT_", 341: "SUN_ROOF_SHADE_ANTI_PINCH_",
                342: "SUN_ROOF_SHADE_ANTI_PINCH_", 57: "DRIVING_MODE_"}
for i in range(168, 184):
    MANUAL_GROUP[i] = "TIRE_COLOR_"

# Writable values when they differ from the named list. Windows take 1..6; sunroof/shade the values the
# library's setter translates (read in its smali: 0 tilt, 13 stop, 10..100 %, 101 close; shade no tilt).
WRITE_VALUES = {57: [0, 1, 6, 2, 4, 10],   # what the car's own drive screen sends on this H6 (Car.MODES)
                58: [0, 1, 2],             # steering weights the car's screen sends (Car.STEER)
                325: [0, 13, 10, 20, 30, 40, 50, 60, 70, 80, 90, 100, 101],
                326: [13, 10, 20, 30, 40, 50, 60, 70, 80, 90, 100, 101]}
for w in (321, 322, 323, 324):
    WRITE_VALUES[w] = [1, 2, 3, 4, 5, 6]

# Steppers: id -> (lo, hi, step)
RANGES = {23: (0, 63, 1), 24: (1, 10, 1), 104: (0, 30, 1), 130: (1, 21, 1), 131: (1, 9, 1), 132: (0, 10, 1),
          242: (1, 10, 1), 243: (1, 10, 1), 244: (1, 10, 1), 245: (1, 10, 1)}

# Never written from the Test tab, with the reason shown on the row.
BLOCKED = {54: "stability control: Drive tab, Expert panel", 213: "stability control: Drive tab, Expert panel",
           210: "the car turns this on with the Expert key", 212: "Drive tab, Expert presets",
           246: "video while driving: not offered", 250: "resets every car setting: not offered",
           333: "window learning: not offered", 334: "window learning: not offered",
           335: "window learning: not offered", 336: "window learning: not offered",
           327: "tailgate direction not checked yet"}

# Status and telemetry: shown, never written.
READONLY = re.compile(r"POWER_MODE|_STATE|_STATUS|_COLOR_|TIRE_(PRESSURE|TEMPERATURE)_(FRONT|REAR)|AXLE_TORQUE$|"
                      r"ALTITUDE|BAROMETER|^INFORMATION_|VEHICLE_SPEED|TAB_AVAILABLE|_OPTION$|_CONFIG$|_DIS$|"
                      r"_WINDOW(_REAR)?_POSITION|EVALUATION|FAILURE|ACCOUNT|STEER_WHEEL_ANGLE|ENERGY_STATISTICS|"
                      r"CHARGE_(CONNECTION|DURATION|STATE)|HOT_PROTECT|ANTI_PINCH|POWER_CUT|TRAILER|DRIVER_(TCU|ECM)|"
                      r"SYSTEM_OPERATION_MODE|HMI_DISPLAY|_DISPLAY$|CHAIR_MEMORY|LIGHT_AMBIENT_OPTION|RESULT|"
                      r"DRIVING_MODE_ESP|BATTERY_SOC$")
SKIP = re.compile(r"_(MIN|MAX|MAIN|SETTINGS)$|^(ON|OFF)$|_LIST[12]$|ENERGY_STATISTICS_(HISTORY|CREATE)")
DROP_LABEL = re.compile(r"^(MIN|MAX|DEFAULT|INVALID|NO_ACTION|INITIALIZE|SIGNAL_LOST|NOT_AVAILABLE|UNKNOWN)$")


def groups_for(consts, fnkeys, fid, name):
    keys = [MANUAL_GROUP[fid]] if fid in MANUAL_GROUP else []
    if not keys:
        k = name
        keys = [k + "_"]
        for c, _ in CATS:
            if k.startswith(c):
                keys.append(k[len(c):] + "_")
    for k in sorted(set(keys), key=len, reverse=True):
        longer = [f + "_" for f in fnkeys if f + "_" != k and (f + "_").startswith(k)]
        m = []
        for v, n in consts:
            if not n.startswith(k):
                continue
            if any(n.startswith(l) for l in longer):
                continue
            rest = n[len(k):]
            if rest.startswith("OPTION_") and not name.endswith("OPTION"):
                continue
            if k == "WINDOW_STATE_" and re.match(r"(POSITION|LEARN|HOT_PROTECT)_", rest):
                continue
            if k == "SUN_ROOF_" and rest.startswith("SHADE_ANTI"):
                continue
            if k in ("DRIVING_MODE_",) and re.match(r"(CONFIG|OPTION|EVALUATION|FAILURE)", rest):
                continue
            if k == "SEAT_MASSAGE_" and rest.startswith("MODE_"):
                continue
            if k == "ESP_" and rest.startswith("MODE_"):
                continue
            m.append((v, rest))
        if len(m) >= 2:
            return m
    return None


def opts(m):
    seen, out = set(), []
    for v, n in sorted(m, key=lambda x: x[0]):
        if DROP_LABEL.match(n) or v in seen:
            continue
        seen.add(v)
        n = n.replace("SHADE_", "").replace("STATE_", "")
        out.append((v, words(n)))
    return out


def rows_for(path, fnprefix, kind, sub):
    rows = load(path)
    fns = [(v, n[len(fnprefix):]) for v, n in rows if n.startswith(fnprefix)]
    consts = [(v, n) for v, n in rows if not n.startswith(fnprefix)]
    fnkeys = [n for _, n in fns]
    for k in list(fnkeys):
        for c, _ in CATS:
            if k.startswith(c):
                fnkeys.append(k[len(c):])
    out = []
    for fid, name in fns:
        if SKIP.search(name) or fid in (0, 1) and kind == "S":
            continue
        out.append(sub(fid, name, consts, fnkeys))
    return out


LABELS = {15: "Power mode", 246: "Video restriction", 250: "Factory setting restore", 512: "Account for seat",
          225: "Charge, %", 226: "Health (SOH / SUL)", 227: "Voltage x10", 256: "Vehicle speed, km/h",
          57: "Drive mode", 58: "Steering weight", 52: "Auto stop-start", 60: "CCO (off-road cruise)",
          186: "Barometer (raw)", 196: "Altitude (raw)", 193: "Front axle torque, %", 194: "Rear axle torque, %"}
NO_OPTS = {225, 262, 289}


def setting_row(fid, name, consts, fnkeys):
    group, lab = label(name)
    lab = LABELS.get(fid, lab)
    m = None if fid in NO_OPTS else groups_for(consts, fnkeys, fid, name)
    o = opts(m) if m else []
    if not o and name.endswith("ONOFF"):
        o = [(0, "Off"), (1, "On")]
    mode, why = "W", ""
    if fid in BLOCKED:
        mode, why = "B", BLOCKED[fid]
    elif READONLY.search(name) or name.startswith("RE300_"):
        mode = "R"
    rng = ""
    if fid in RANGES:
        rng = "%d..%d/%d" % RANGES[fid]
        o = [x for x in o if x[0] in (RANGES[fid][0], RANGES[fid][1])] if o else []
    if mode == "W" and not o and not rng:
        mode = "R"
    w = WRITE_VALUES.get(fid)
    return ("S", fid, group, lab, mode, o, rng, why, w)


HVAC_GROUP = {1: "HMI_DISPLAY_", 4: "LOOP_MODE_", 5: "ZONE_MODE_", 19: "AIR_DISTRIBUTION_MODE_",
              20: "COMFORT_OPERATION_MODE_", 27: "TEMPERATURE_UNIT_", 22: "PM25_LEVEL_", 24: "PM25_LEVEL_"}
HVAC_RANGES = {16: (160, 320, 5), 17: (160, 320, 5), 18: (1, 7, 1)}
HVAC_READONLY = {1, 22, 23, 24, 25, 26, 28}


def hvac_row(fid, name, consts, fnkeys):
    lab = "Off switch (1 = climate off)" if fid == 7 else words(name.replace("HVAC_", ""))
    o = []
    if fid in HVAC_GROUP:
        k = HVAC_GROUP[fid]
        o = opts([(v, n[len(k):]) for v, n in consts if n.startswith(k)])
    elif name.endswith("ONOFF"):
        o = [(0, "Off"), (1, "On")]
    rng = "%d..%d/%d" % HVAC_RANGES[fid] if fid in HVAC_RANGES else ""
    mode = "R" if fid in HVAC_READONLY or not (o or rng) else "W"
    return ("H", fid, "Climate", lab, mode, o, rng, "", None)


def hvac_fns(path):
    rows = load(path)
    keep = []
    for v, n in rows:
        if not n.startswith("FUNCTION_HVAC_") or "_VR_" in n or n.endswith("MAIN"):
            continue
        if re.search(r"_(INCREASE|DECREASE|STEPLESS)$", n):
            continue
        keep.append(v)
    return set(keep)


def esc(s):
    return s.replace("\\", "\\\\").replace("\"", "\\\"").replace("|", "/").replace(";", ",")


settings = rows_for(DUMP + "/fn-AptivCarSettingFunction.txt", "FUNCTION_", "S", setting_row)
hv_ok = hvac_fns(DUMP + "/fn-AptivCarHvacFunction.txt")
hvac = [r for r in rows_for(DUMP + "/fn-AptivCarHvacFunction.txt", "FUNCTION_", "H", hvac_row) if r[1] in hv_ok]

# Settings.System keys found in the car's apps (APPS.md). W: 0/1 switches the Test tab may set.
KEYS = [
    ("def_torque_display_enable", "Torque display switch", "W", "launcher axle-torque widget"),
    ("def_offroad_drive_axle_torque_enable", "Axle torque display (USB-mode page)", "W", "default 1"),
    ("def_offroad_information_enable", "Off-road info switch", "W", "only used on project codes 34/59/60; this car is 51"),
    ("def_custom_tai_enable", "Custom key TAI", "W", "off resets a user-defined hard key of type 14-16"),
    ("def_config_carplay_wireless_enable", "Wireless CarPlay", "W", "needs a head-unit restart"),
    ("def_config_android_auto_enable", "Android Auto", "W", "needs a head-unit restart"),
    ("video_limit", "Video-while-driving cutoff, km/h", "R", "default 15"),
    ("def_expert_mode_select", "Expert Mode preset", "R", "set by the Drive tab presets"),
    ("home_widget_hvac_create", "Climate widget on screen (2 = no AC popup)", "R", ""),
    ("def_offroad_slope_angle", "Off-road slope (from navigation; none fitted)", "R", ""),
    ("def_offroad_roll_angle", "Off-road roll (from navigation; none fitted)", "R", ""),
    ("def_offroad_bearing_angle", "Off-road bearing (from navigation; none fitted)", "R", ""),
    ("def_offroad_altitude_gga_value", "GPS altitude, m", "R", ""),
    ("def_front_differential_lock_state", "Front diff lock state", "R", ""),
    ("def_rear_differential_lock_state", "Rear diff lock state", "R", ""),
    ("avm_status", "360 camera status", "R", ""),
    ("POWER_SAVING", "Power saving", "R", ""),
]

# Every vendor property the car published in the dump (props/dump-a.txt), named from vendor-property-names.txt.
VGROUPS = [("OFFROAD_", "CAN frames: drivetrain"), ("CCO_", "CAN frames: crawl control"), ("RE300_", "Hybrid (not this car)"),
           ("CAN_ABNORMAL", "CAN faults"), ("CAMERA_", "Cameras and parking"), ("AUDIO_", "Audio"), ("EXT_AMP", "Audio"),
           ("DTS_", "Audio"), ("SET_", "Audio"), ("TUNE_", "Audio"), ("TUNER_", "Radio"), ("FM_", "Radio"), ("AM_", "Radio"),
           ("BAND_", "Radio"), ("MULTI_", "Screens and sources"), ("SOURCE_", "Screens and sources"), ("DMS_", "Driver monitoring"),
           ("TPMS", "Tyres"), ("HVAC_", "Climate signals"), ("APTIV_REAR", "Climate signals"), ("APTIV_FAN", "Climate signals"),
           ("APTIV_AIR", "Climate signals"), ("APTIV_HVAC", "Climate signals"), ("AIRCONDITION", "Climate signals"),
           ("APTIV_AQS", "Climate signals"), ("APTIV_PM25", "Climate signals"), ("VIP_", "Climate signals"), ("DEFOG", "Climate signals"),
           ("APTIV_TEMPERATURE", "Climate signals"), ("APTIV_DRIVER", "Climate signals"), ("APTIV_PASS", "Climate signals"),
           ("APTIV_OUTSIDE", "Climate signals"), ("APTIV_OUTDOOR", "Climate signals"), ("APTIV_DUAL", "Climate signals"),
           ("SEAT_", "Seats"), ("CHAIR_", "Seats"), ("HUD_", "Head-up display"), ("APTIV_HUD", "Head-up display"),
           ("OTA", "System"), ("REPORT_OTA", "System"), ("REQUEST_OTA", "System"), ("PITS_", "System"), ("ECU_", "System"),
           ("ETHERNET", "System"), ("CONFIGURATION", "System"), ("VEHICLE_CONFIGURE", "System"), ("DISPLAY_", "Screens and sources"),
           ("TBOX", "System"), ("APTIV_VEHICLE", "Vehicle"), ("", "Vehicle")]
names = {}
for line in open(DUMP + "/vendor-property-names.txt"):
    a = line.split()
    if len(a) >= 2:
        names[int(a[0], 16)] = a[1]
vend = []
for line in open(DUMP + "/props/dump-a.txt"):
    m = re.match(r"p (0x21[0-9a-f]{6}):(\d+) ", line)
    if not m:
        continue
    pid, area = int(m.group(1), 16), int(m.group(2))
    nm = names.get(pid, "")
    grp = next(g for pre, g in VGROUPS if nm.startswith(pre)) if nm else "Unnamed"
    lab = words(nm.replace("APTIV_", "")) if nm else "0x%08x" % pid
    vend.append(("V", pid, grp, lab, area, nm))
vend.sort(key=lambda r: (r[2] == "Unnamed", r[2], r[3]))

out = []
seen = set()
for kind, fid, group, lab, mode, o, rng, why, w in hvac + settings:
    if (kind, fid) in seen:
        continue   # 245 is both BRIGHTNESS_HVAC and BRIGHTNESS_TOUCH
    seen.add((kind, fid))
    if kind == "S" and fid == 245:
        lab = "Climate / touch panel"
    ov = ",".join("%d=%s" % (v, esc(n)) for v, n in o)
    wv = ",".join(str(x) for x in w) if w else ""
    out.append("%s|%d|%s|%s|%s|%s|%s|%s|%s" % (kind, fid, group, esc(lab), mode, ov, rng, esc(why), wv))
for kind, pid, grp, lab, area, nm in vend:
    out.append("V|%d|%s|%s|R|||%s|%d" % (pid, esc(grp), esc(lab), esc(nm.lower() if nm else ""), area))
for key, lab, mode, why in KEYS:
    ov = "0=Off,1=On" if mode == "W" else ""
    out.append("K|0|Head unit settings|%s|%s|%s||%s|%s" % (esc(lab), mode, ov, esc(why), key))

print("package com.haval.h6dash;")
print()
print("/**")
print(" * The Test tab's table: every car function in the head unit's library, with the value names from")
print(" * the library's own constants. Generated by tools/gen_testfns.py from the 2026-12-16 dump; do not edit.")
print(" * Row: kind (S setting function, H climate function, K Settings.System key, V vendor signal) | id | group | label |")
print(" * mode (W may be written, R status only, B never written) | value names | stepper lo..hi/step | note |")
print(" * values allowed to write when not the named ones (K rows: the key; V rows: the area).")
print(" */")
print("final class TestFns {")
print("    private TestFns() {}")
print("    static final String[] ROWS = {")
for r in out:
    print("        \"%s\"," % r)
print("    };")
print("}")
