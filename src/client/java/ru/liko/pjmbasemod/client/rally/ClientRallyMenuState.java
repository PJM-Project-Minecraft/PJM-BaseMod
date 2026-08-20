package ru.liko.pjmbasemod.client.rally;

/** Small client-side clock for the cooldown received when the rally radial menu opens. */
public final class ClientRallyMenuState {

    private static int receivedSeconds;
    private static long receivedAtMillis;

    private ClientRallyMenuState() {}

    public static void update(int seconds) {
        receivedSeconds = Math.max(0, seconds);
        receivedAtMillis = System.currentTimeMillis();
    }

    public static int remainingSeconds() {
        if (receivedSeconds <= 0) return 0;
        long elapsed = Math.max(0L, (System.currentTimeMillis() - receivedAtMillis) / 1000L);
        return Math.max(0, receivedSeconds - (int) elapsed);
    }

    public static String timerText() {
        int seconds = remainingSeconds();
        if (seconds <= 0) return "";
        return String.format(java.util.Locale.ROOT, "%d:%02d", seconds / 60, seconds % 60);
    }
}
