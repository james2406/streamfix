package tv.streamfix;

import android.content.*;

public final class Boot extends BroadcastReceiver {
    @Override public void onReceive(Context context, Intent intent) {
        if (Intent.ACTION_BOOT_COMPLETED.equals(intent.getAction())
                && StreamService.bootEnabled(context) && StreamService.enabled(context)) {
            context.startForegroundService(new Intent(context, StreamService.class));
        }
    }
}
