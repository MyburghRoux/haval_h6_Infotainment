package aptiv.support.car;
import java.util.List; import java.util.concurrent.CopyOnWriteArrayList;
/** The simulated car's sound: the calls H6 Dash makes, shaped as the installed library has them. */
public class AptivCarAudio {
    public enum VolumeGroup { VG_NONE, VG_MEDIA, VG_PROMPT, VG_PHONE, VG_RING, VG_NAVI, VG_NOTIFICATION, VG_MAX_NUM }
    public enum AudioEQType { EQ_BASS, EQ_MID, EQ_TREBLE, EQ_NUM }
    public enum BestPosition { BP_WHOLEVEHICLE, BP_FRONTSIDE, BP_BACKSIDE, BP_DRIVER, BP_BOSS, BP_CHILDREN, BP_NUM }
    public enum SpeedCompensation { SCV_OFF, SCV_LEVEL_LOW, SCV_LEVEL_MID, SCV_LEVEL_HIGH, SCV_NUM }
    public enum SpeakerPosition { SP_FrontLeft, SP_FrontRight, SP_RearLeft, SP_RearRight, SP_Center, SP_SubWoofer_one, SP_SubWoofer_two, SP_NUM }
    public enum TuningCommands { TUNING_CMD_NONE, TUNING_CMD_AUDIO_EQ_PARAMS, TUNING_CMD_VOLUME_TABLE_RANGE, TUNING_CMD_AUDIO_FADE_VOLUME, TUNING_CMD_AUDIO_BALANCE_VOL, TUNING_CMD_AUDIO_MODE_BALANCE, TUNING_CMD_BEEP_CONTROL, TUNING_CMD_SPEED_COMPENSATION_MODE, TUNING_CMD_ALE_REF_LEVEL, TUNING_CMD_ALE_HEAD_ROOM_LEVEL, TUNING_CMD_ALE_PASSTHROUGH_LEVEL, TUNING_CMD_ALE_LOUDNESS_SMOOTH_TIME, TUNING_CMD_AUTO_LEVELER_RELEASE, TUNING_CMD_ALE_EXPANDER_THRESHOLD_TIME, TUNING_CMD_AUTO_EQ_REF_SPECTRUM, TUNING_CMD_AUTO_EQ_TARGET_SPECT, TUNING_CMD_ALE_LIM_TARGET_LEVEL, TUNING_CMD_ALE_LIM_ATTACH_TIME, TUNING_CMD_ALE_LIM_RELEASE_TIME, TUNING_CMD_ALE_LIM_MINIMUM_GAIN, TUNING_CMD_ALE_CONTOL_SMOOTH_TIME, TUNING_CMD_DTS_INPUT_GAIN, TUNING_CMD_DTS_LISTEN_MODE, TUNING_CMD_DTS_SPEAKER_SIZE, TUNING_CMD_DTS_REAR_MIXING, TUNING_CMD_DTS_TRUE_BASS_GAIN, TUNING_CMD_DTS_FOCUS_GAIN, TUNING_CMD_ENABLE_ALE_CONTROL, TUNING_CMD_ENABLE_AUTO_LEVELER, TUNING_CMD_ENABLE_AUTO_EQ, TUNING_CMD_ENABLE_DTS_FADE_MODE, TUNING_CMD_ENABLE_DTS_TRUE_BASS_POS, TUNING_CMD_ENABLE_DTS_FOCUS_POS, TUNING_CMD_ENABLE_DTS_PHANTOM_SPEAKER, TUNING_CMD_ENABLE_DTS_BYPASS_MODE, TUNING_CMD_ENABLE_DTS_OUT_MODE, TUNING_CMD_ENABLE_DTS_CENTER_MODE, TUNING_CMD_SET_PEQ_PARAM, TUNING_CMD_SET_GEQ_PARAM, TUNING_CMD_SET_CHANNEL_DELAY, TUNING_CMD_SET_LOUDNESS, TUNING_CMD_TUNE_LOUDNESS, TUNING_CMD_NUM }

    /** Off unless a test wants sound: the other tests run as before, without this library class. */
    public static volatile boolean fitted;
    public static final List<String> SENT = new CopyOnWriteArrayList<String>();
    public static final float[] DELAY = new float[7];
    public static final int[] TONE = {5, 3, 6};
    public static volatile int volume = 12, balance, fade, speed, seat;
    public static volatile boolean dts = true;
    public static void reset() { SENT.clear(); java.util.Arrays.fill(DELAY, 0); TONE[0] = 5; TONE[1] = 3; TONE[2] = 6; volume = 12; balance = fade = speed = seat = 0; dts = true; fitted = true; }

    public AptivCarAudio(AndroidCarClient a, AptivCarClient b) { if (!fitted) throw new IllegalStateException("no sound service"); }
    public int getGroupVolume(VolumeGroup g) { return volume; }
    public int getGroupMaxVolume(VolumeGroup g) { return 39; }
    public void setGroupVolume(VolumeGroup g, int v) { volume = v; }
    public void setTuningCommand(TuningCommands c, int n, float a, float b, float d, float e, float f, float g, float h, float i) {
        float[] v = {a, b, d, e, f, g, h, i};
        SENT.add(c.name().substring(11) + java.util.Arrays.toString(java.util.Arrays.copyOf(v, n)));
    }
    public void setSpeakerDelay(SpeakerPosition p, float ms) { DELAY[p.ordinal()] = ms; SENT.add("delay " + p.ordinal() + "=" + ms); }
    public float getSpeakerDelay(SpeakerPosition p) { return DELAY[p.ordinal()]; }
    public int getAudioBalance() { return balance; }
    public int getAudioFade() { return fade; }
    public void setAudioBalance(int v) { balance = v; SENT.add("balance " + v); }
    public void setAudioFade(int v) { fade = v; SENT.add("fade " + v); }
    public SpeedCompensation getSpeedCompensationLevel() { return SpeedCompensation.values()[speed]; }
    public void setSpeedCompensationLevel(SpeedCompensation s) { speed = s.ordinal(); SENT.add("speed " + speed); }
    public BestPosition getAudioBestPosition() { return BestPosition.values()[seat]; }
    public void setAudioBestPosition(BestPosition p) { seat = p.ordinal(); SENT.add("seat " + seat); }
    public boolean isDTSForInternalAMPEnabled() { return dts; }
    public void enableDTSForInternalAMP(boolean on) { dts = on; SENT.add("dts " + on); }
    public int getAudioEQIndex(AudioEQType t) { return TONE[t.ordinal()]; }
    public void setAudioEQ(AudioEQType t, int v) { TONE[t.ordinal()] = v; SENT.add("tone " + t.ordinal() + "=" + v); }
}
