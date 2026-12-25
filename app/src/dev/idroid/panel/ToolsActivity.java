// SPDX-License-Identifier: GPL-3.0-or-later
package dev.idroid.panel;

import android.app.Activity;
import android.content.ClipData;
import android.content.Intent;
import android.media.projection.MediaProjectionManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.widget.Toast;

import java.util.ArrayList;

/** The bubble's tools that need an Android dialog first: screenshot consent and the file picker. */
public final class ToolsActivity extends Activity {
    static final String SHOT = "dev.idroid.panel.SHOT", SEND = "dev.idroid.panel.PICK_SEND";
    static volatile boolean busy;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        if (state != null) return;  // the dialog is still open
        try {
            if (SEND.equals(getIntent().getAction())) {
                startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT)
                        .addCategory(Intent.CATEGORY_OPENABLE).setType("*/*")
                        .putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true), 2);
            } else if (Build.VERSION.SDK_INT >= 29) {  // screenshot and recording
                startActivityForResult(getSystemService(MediaProjectionManager.class)
                        .createScreenCaptureIntent(), 1);
            } else {
                end(true);
            }
        } catch (android.content.ActivityNotFoundException e) {
            end(true);
        }
    }

    @Override
    protected void onActivityResult(int request, int result, Intent data) {
        if (result != RESULT_OK || data == null) {
            end(false);
        } else if (request == 1) {
            boolean record = "record".equals(getIntent().getAction());
            startForegroundService(new Intent(this, record ? RecordService.class : ScreenshotService.class)
                    .putExtra("code", result).putExtra("data", data));
            if (record) {  // back to iOS
                busy = false;
                startActivity(new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            }
            finish();  // busy until the service has its picture
        } else {
            send(data);
            end(false);
        }
    }

    private void send(Intent data) {
        ArrayList<Uri> files = new ArrayList<>();
        ClipData clip = data.getClipData();
        if (clip != null) {
            for (int i = 0; i < clip.getItemCount(); i++) files.add(clip.getItemAt(i).getUri());
        } else if (data.getData() != null) {
            files.add(data.getData());
        }
        if (files.isEmpty()) return;
        // IPA files are installed; everything else goes to iOS's Files app.
        ArrayList<Uri> apps = new ArrayList<>();
        for (Uri u : files) {
            String name = Installer.displayName(this, u);
            if (name != null && InstallJobs.packageName(name)) apps.add(u);
        }
        files.removeAll(apps);
        if (!apps.isEmpty()) forward(InstallActivity.class, apps);
        if (!files.isEmpty()) forward(SendActivity.class, files);
    }

    private void forward(Class<?> target, ArrayList<Uri> files) {
        ClipData grant = ClipData.newRawUri("files", files.get(0));
        for (int i = 1; i < files.size(); i++) grant.addItem(new ClipData.Item(files.get(i)));
        Intent send = new Intent(this, target).setAction(Intent.ACTION_SEND_MULTIPLE)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        send.setClipData(grant);
        startActivity(send);
    }

    private void end(boolean failed) {
        if (failed) Toast.makeText(this, R.string.shot_failed, Toast.LENGTH_SHORT).show();
        busy = false;
        finish();
    }
}
