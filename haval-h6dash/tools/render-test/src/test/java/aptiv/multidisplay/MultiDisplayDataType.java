package aptiv.multidisplay;
/** The two messages H6 Dash sends, with the car library's setters (smali, 2026-12-22). */
public class MultiDisplayDataType {
    public static class NaviCurrentNaviStatus {
        private int app = 127, status = 127;
        public void setNaviApp(int a) { app = a; } public void setNaviStatus(int s) { status = s; }
        @Override public String toString() { return "status " + app + "," + status; }
    }
    public static class NaviTurnByTurnInformation {
        private int app = 127, arrow, metres; private String road = "";
        public void setNaviApp(int a) { app = a; } public void setNextArrowIcon(int a) { arrow = a; }
        public void setNextRoadName(String s) { road = s; } public void setDistanceToNextArrowNumber(int m) { metres = m; }
        @Override public String toString() { return "arrow " + app + "," + arrow + "," + road + "," + metres; }
    }
}
