package aptiv.thememanager;
/** The simulated theme service: only there when a test wants it, with the driver's own theme. */
public class AptivThemeManager {
    public static volatile int current = 0;   // 0: no service
    public static AptivThemeManager createThemeManager(android.content.Context c, android.content.ServiceConnection s) { return current == 0 ? null : new AptivThemeManager(); }
    public void connect() {}
    public boolean isConnected() { return current != 0; }
    public java.util.Map<String, Theme> getLocalThemeList() { return new java.util.HashMap<String, Theme>(); }
    public Theme getCurrentTheme() { return new Theme(current); }
    public boolean setTheme(Theme t) { return false; }
    public static class Theme {
        public int mThemeID; public String mThemeName = "x", mAPKPackageName = "x", mCommand = "";
        public Theme(int id) { mThemeID = id; }
    }
}
