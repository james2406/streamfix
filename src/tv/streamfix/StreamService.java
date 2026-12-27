package tv.streamfix;

import android.app.*;
import android.content.*;
import android.os.IBinder;

import java.io.IOException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class StreamService extends Service {
    private static final String CHANNEL = "playback";
    // Serialize stop and start so an old listener can never outlive a reconfiguration.
    private static final ExecutorService lifecycle = Executors.newSingleThreadExecutor();
    static volatile Relay active;
    static volatile String problem;

    private static SharedPreferences settings(Context context) {
        return context.getSharedPreferences("relay", MODE_PRIVATE);
    }

    static String origin(Context context) {
        return settings(context).getString("origin", "");
    }

    static boolean enabled(Context context) {
        return settings(context).getBoolean("enabled", false);
    }

    static boolean bootEnabled(Context context) {
        return settings(context).getBoolean("boot", false);
    }

    static void setBootEnabled(Context context, boolean value) {
        settings(context).edit().putBoolean("boot", value).apply();
    }

    static void enable(Context context, String origin) {
        settings(context).edit().putString("origin", origin).putBoolean("enabled", true).apply();
        context.startForegroundService(new Intent(context, StreamService.class));
    }

    static void disable(Context context) {
        settings(context).edit().putBoolean("enabled", false).apply();
        context.stopService(new Intent(context, StreamService.class));
        problem = null;
    }

    @Override public int onStartCommand(Intent intent, int flags, int id) {
        NotificationManager manager = getSystemService(NotificationManager.class);
        manager.createNotificationChannel(new NotificationChannel(CHANNEL, "Playback",
                NotificationManager.IMPORTANCE_LOW));
        PendingIntent openSettings = PendingIntent.getActivity(this, 0,
                new Intent(this, MainActivity.class), PendingIntent.FLAG_IMMUTABLE);
        startForeground(1, new Notification.Builder(this, CHANNEL)
                .setSmallIcon(R.drawable.icon).setContentTitle("StreamFix")
                .setContentText("Local video repair is running").setContentIntent(openSettings)
                .setOngoing(true).build());
        if (!enabled(this)) {
            stopSelf(id);
            return START_NOT_STICKY;
        }
        String origin = origin(this);
        problem = null;
        lifecycle.execute(() -> {
            shutdown();
            try {
                Relay relay = new Relay(origin);
                relay.start();
                active = relay;
            } catch (IOException | IllegalArgumentException failed) {
                problem = "Can’t start. Check the server and local port 8787.";
                stopSelf(id);
            }
        });
        return START_STICKY;
    }

    private static void shutdown() {
        Relay relay = active;
        active = null;
        if (relay != null) {
            try { relay.close(); } catch (IOException ignored) { }
        }
    }

    @Override public void onDestroy() {
        lifecycle.execute(StreamService::shutdown);
        super.onDestroy();
    }

    @Override public IBinder onBind(Intent intent) { return null; }
}
