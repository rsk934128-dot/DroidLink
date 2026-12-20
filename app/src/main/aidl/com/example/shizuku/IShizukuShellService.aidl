package com.example.shizuku;

interface IShizukuShellService {
    void destroy();
    int getUid();
    String getStatusSummary();
    String applyMaxPerformanceAndPermissions(String packageName, String accessibilityComponent);
    String applyKeepAliveBoost(String packageName);
    boolean injectTap(int x, int y);
    boolean injectSwipe(int x1, int y1, int x2, int y2, int durationMs);
    boolean injectKeyEvent(int keyCode);
    boolean setScreenPower(boolean wake);
    boolean injectText(String text);
    boolean setScreenBrightness(int level);
    boolean launchApp(String packageName);
    byte[] captureScreenshotPng();
    String runSafeDiagnostic(String commandKey, String argument);
}
