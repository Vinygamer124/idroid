// SPDX-License-Identifier: GPL-3.0-or-later
package dev.idroid.panel;

import android.app.*;
import android.content.*;
import android.content.pm.ServiceInfo;
import android.hardware.display.*;
import android.media.MediaRecorder;
import android.media.projection.*;
import android.net.Uri;
import android.os.*;
import android.provider.MediaStore;
import android.util.DisplayMetrics;
import android.view.Display;
import android.widget.Toast;

/** Records the screen to Movies/iDroid (no sound), with the floating button hidden. */
@android.annotation.TargetApi(29)
public final class RecordService extends Service {
    static volatile boolean active;
    private final Handler main = new Handler(Looper.getMainLooper());
    private MediaProjection projection;
    private VirtualDisplay display;
    private MediaRecorder recorder;
    private ParcelFileDescriptor file;
    private Uri uri;
    private boolean started;
    private int width, height;

    @Override public IBinder onBind(Intent i) { return null; }

    @Override public int onStartCommand(Intent intent, int flags, int id) {
        if (intent == null || "stop".equals(intent.getAction())) { stopSelf(); return START_NOT_STICKY; }
        if (projection != null) return START_NOT_STICKY;
        NotificationManager nm = getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel("record",
                getString(R.string.record_title), NotificationManager.IMPORTANCE_LOW));
        PendingIntent stop = PendingIntent.getService(this, 0,
                new Intent(this, RecordService.class).setAction("stop"), PendingIntent.FLAG_IMMUTABLE);
        startForeground(72, new Notification.Builder(this, "record")
                .setSmallIcon(R.drawable.nav_shot).setContentTitle(getString(R.string.record_title))
                .setContentText(getString(R.string.record_stop)).setContentIntent(stop).setOngoing(true).build(),
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION);
        try {
            record(intent);
        } catch (Exception e) {
            android.util.Log.w("iDroid", "cannot record", e);
            Toast.makeText(this, R.string.shot_failed, Toast.LENGTH_LONG).show();
            stopSelf();
        }
        return START_NOT_STICKY;
    }

    @SuppressWarnings("deprecation")
    private void record(Intent intent) throws Exception {
        projection = getSystemService(MediaProjectionManager.class)
                .getMediaProjection(intent.getIntExtra("code", 0), intent.getParcelableExtra("data"));
        projection.registerCallback(new MediaProjection.Callback() {
            @Override public void onStop() { stopSelf(); }
        }, main);
        DisplayMetrics m = new DisplayMetrics();
        getSystemService(DisplayManager.class).getDisplay(Display.DEFAULT_DISPLAY).getRealMetrics(m);
        ContentValues v = new ContentValues();
        v.put(MediaStore.Video.Media.DISPLAY_NAME, "iDroid-" + System.currentTimeMillis() + ".mp4");
        v.put(MediaStore.Video.Media.MIME_TYPE, "video/mp4");
        v.put(MediaStore.Video.Media.RELATIVE_PATH, "Movies/iDroid");
        uri = getContentResolver().insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, v);
        file = getContentResolver().openFileDescriptor(uri, "rw");
        // The encoder shares the GPU and memory with the guest: record less on a weak SoC,
        // and fall back to the light profile where the full one cannot be prepared.
        boolean light = WeakSoc.detected();
        try {
            prepare(m, light);
        } catch (Exception e) {
            if (light) throw e;
            recorder.release();
            recorder = null;
            prepare(m, true);
        }
        display = projection.createVirtualDisplay("record", width, height, m.densityDpi,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, recorder.getSurface(), null, main);
        recorder.start();
        started = true;
        mark(true);
    }

    private void prepare(DisplayMetrics m, boolean light) throws Exception {
        float k = Math.min(1f, (light ? 1280f : 1920f) / Math.max(m.widthPixels, m.heightPixels));
        width = (int) (m.widthPixels * k) / 16 * 16;
        height = (int) (m.heightPixels * k) / 16 * 16;
        recorder = new MediaRecorder();
        recorder.setVideoSource(MediaRecorder.VideoSource.SURFACE);
        recorder.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4);
        recorder.setVideoEncoder(MediaRecorder.VideoEncoder.H264);
        recorder.setVideoSize(width, height);
        recorder.setVideoFrameRate(light ? 30 : 60);
        recorder.setVideoEncodingBitRate(light ? 8_000_000 : 16_000_000);
        recorder.setOutputFile(file.getFileDescriptor());
        recorder.prepare();
    }

    private void mark(boolean on) {
        active = on;
        getSharedPreferences("panel", MODE_PRIVATE).edit().putLong("shot-done", System.nanoTime()).apply();
    }

    @Override public void onDestroy() {
        boolean saved = false;
        if (started) {
            try { recorder.stop(); saved = true; } catch (RuntimeException ignored) { }
        }
        if (recorder != null) recorder.release();
        if (display != null) display.release();
        if (projection != null) projection.stop();
        try { if (file != null) file.close(); } catch (java.io.IOException ignored) { }
        if (uri != null && !saved) getContentResolver().delete(uri, null, null);
        mark(false);
        super.onDestroy();
    }
}
