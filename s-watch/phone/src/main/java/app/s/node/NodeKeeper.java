package app.s.node;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.IBinder;

/** Foreground service that keeps the PC gateway listening while the person has it switched on. */
public class NodeKeeper extends Service {
    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        NotificationManager nm = getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel("keep", getString(R.string.keep_channel), NotificationManager.IMPORTANCE_LOW));
        Notification n = new Notification.Builder(this, "keep").setSmallIcon(R.drawable.s_icon).setContentTitle(getString(R.string.keep_title)).setContentText(getString(R.string.keep_text))
                .setContentIntent(PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class), PendingIntent.FLAG_IMMUTABLE)).setOngoing(true).build();
        if (Build.VERSION.SDK_INT >= 34) startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE); else startForeground(1, n);
        PhoneNode.get(this).gateway.start();
        return START_STICKY;
    }
    @Override public void onDestroy() { PhoneNode.get(this).gateway.stop(); super.onDestroy(); }
    @Override public IBinder onBind(Intent i) { return null; }
}
