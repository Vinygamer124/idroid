// SPDX-License-Identifier: GPL-3.0-or-later
package dev.idroid.panel;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.ContentValues;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.graphics.Bitmap;
import android.graphics.PixelFormat;
import android.hardware.display.VirtualDisplay;
import android.media.Image;
import android.media.ImageReader;
import android.media.projection.MediaProjection;
import android.media.projection.MediaProjectionManager;
import android.net.Uri;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.provider.MediaStore;
import android.util.DisplayMetrics;
import android.view.Display;
import android.widget.Toast;

import java.io.OutputStream;

/** One picture of the screen, saved to Android's Pictures/Screenshots. Android 10 or later. */
@android.annotation.TargetApi(29)
public final class ScreenshotService extends Service {
    private final Handler main = new Handler(Looper.getMainLooper());
    private MediaProjection projection;
    private VirtualDisplay display;
    private ImageReader reader;
    private boolean done;

    @Override public IBinder onBind(Intent intent) { return null; }

    @Override
    public int onStartCommand(Intent intent, int flags, int id) {
        if (intent == null || projection != null) return START_NOT_STICKY;
        NotificationManager nm = getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel("shot",
                getString(R.string.nav_screenshot), NotificationManager.IMPORTANCE_LOW));
        startForeground(71, new Notification.Builder(this, "shot")
                .setSmallIcon(R.drawable.nav_shot)
                .setContentTitle(getString(R.string.nav_screenshot)).build(),
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION);
        // The consent dialog and the bubble need a moment to leave the screen.
        main.postDelayed(() -> capture(intent), 800);
        return START_NOT_STICKY;
    }

    @SuppressWarnings("deprecation")
    private void capture(Intent intent) {
        try {
            projection = getSystemService(MediaProjectionManager.class)
                    .getMediaProjection(intent.getIntExtra("code", 0), intent.getParcelableExtra("data"));
            projection.registerCallback(new MediaProjection.Callback() { }, main);
            DisplayMetrics m = new DisplayMetrics();
            getSystemService(android.hardware.display.DisplayManager.class)
                    .getDisplay(Display.DEFAULT_DISPLAY).getRealMetrics(m);
            reader = ImageReader.newInstance(m.widthPixels, m.heightPixels, PixelFormat.RGBA_8888, 2);
            reader.setOnImageAvailableListener(r -> {
                if (done) return;
                try (Image image = r.acquireLatestImage()) {
                    if (image == null) return;
                    done = true;
                    save(image);
                    end(R.string.shot_saved);
                } catch (Exception e) {
                    done = true;
                    end(R.string.shot_failed);
                }
            }, main);
            display = projection.createVirtualDisplay("shot", m.widthPixels, m.heightPixels,
                    m.densityDpi, android.hardware.display.DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                    reader.getSurface(), null, main);
            main.postDelayed(() -> {
                if (!done) { done = true; end(R.string.shot_failed); }
            }, 4000);
        } catch (RuntimeException e) {
            done = true;
            end(R.string.shot_failed);
        }
    }

    private void save(Image image) throws java.io.IOException {
        Image.Plane plane = image.getPlanes()[0];
        int w = image.getWidth(), h = image.getHeight();
        Bitmap padded = Bitmap.createBitmap(plane.getRowStride() / plane.getPixelStride(), h,
                Bitmap.Config.ARGB_8888);
        padded.copyPixelsFromBuffer(plane.getBuffer());
        Bitmap shot = Bitmap.createBitmap(padded, 0, 0, w, h);
        ContentValues values = new ContentValues();
        values.put(MediaStore.MediaColumns.DISPLAY_NAME, "iOS_" + System.currentTimeMillis() + ".png");
        values.put(MediaStore.MediaColumns.MIME_TYPE, "image/png");
        values.put(MediaStore.MediaColumns.RELATIVE_PATH, "Pictures/Screenshots");
        Uri uri = getContentResolver().insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values);
        if (uri == null) throw new java.io.IOException("no media entry");
        try (OutputStream out = getContentResolver().openOutputStream(uri)) {
            if (out == null || !shot.compress(Bitmap.CompressFormat.PNG, 100, out))
                throw new java.io.IOException("not written");
        } catch (java.io.IOException e) {
            getContentResolver().delete(uri, null, null);
            throw e;
        }
    }

    private void end(int message) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show();
        stopSelf();
    }

    @Override
    public void onDestroy() {
        main.removeCallbacksAndMessages(null);
        if (display != null) display.release();
        if (reader != null) reader.close();
        if (projection != null) projection.stop();
        ToolsActivity.busy = false;
        // The panel is in front again: bring the bubble back.
        getSharedPreferences("panel", MODE_PRIVATE).edit()
                .putLong("shot-done", System.currentTimeMillis()).apply();
        super.onDestroy();
    }
}
