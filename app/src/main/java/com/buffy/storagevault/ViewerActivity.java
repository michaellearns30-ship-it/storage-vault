package com.buffy.storagevault;

import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Typeface;
import android.os.Bundle;
import android.text.method.LinkMovementMethod;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.buffy.storagevault.core.PathSafety;

import java.nio.ByteBuffer;
import java.nio.charset.CharsetDecoder;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

/** Opens one file from the vault folder: images show as pictures, text shows as text. */
public class ViewerActivity extends Activity {
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        final String rawPath = getIntent() == null ? null : getIntent().getStringExtra("path");
        final String path;
        try {
            path = PathSafety.normalize(rawPath);
        } catch (Exception e) {
            showMessage("Bad file path.");
            return;
        }
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(0xFF0F141A);
        int pad = Math.round(getResources().getDisplayMetrics().density * 16);
        root.setPadding(pad, pad, pad, pad);

        TextView heading = new TextView(this);
        heading.setText(path);
        heading.setTextColor(0xFFF2F5F8);
        heading.setTextSize(17);
        heading.setTypeface(Typeface.DEFAULT_BOLD);
        heading.setPadding(0, 0, 0, pad / 2);
        root.addView(heading);

        final TextView status = new TextView(this);
        status.setText("Loading…");
        status.setTextColor(0xFF9AA6B2);
        status.setTextSize(14);
        root.addView(status);

        final ScrollView scroll = new ScrollView(this);
        scroll.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        root.addView(scroll);
        setContentView(root);

        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    byte[] data = new VaultStore(ViewerActivity.this).read(path);
                    String mime = VaultStore.guessMime(path);
                    if (VaultStore.isImage(mime, path)) {
                        final Bitmap bmp = BitmapFactory.decodeByteArray(data, 0, data.length);
                        runOnUiThread(new Runnable() {
                            @Override
                            public void run() {
                                if (isFinishing()) return;
                                if (bmp == null) {
                                    status.setText("This image could not be opened.");
                                    return;
                                }
                                status.setText("Image · " + humanSize(data.length));
                                ImageView iv = new ImageView(ViewerActivity.this);
                                iv.setImageBitmap(bmp);
                                iv.setAdjustViewBounds(true);
                                iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
                                iv.setLayoutParams(new ScrollView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
                                scroll.addView(iv);
                            }
                        });
                    } else {
                        final String text = isText(data) ? new String(data, StandardCharsets.UTF_8) : null;
                        runOnUiThread(new Runnable() {
                            @Override
                            public void run() {
                                if (isFinishing()) return;
                                if (text == null) {
                                    status.setText("Binary file · " + humanSize(data.length) + " · " + VaultStore.guessMime(path));
                                    TextView note = new TextView(ViewerActivity.this);
                                    note.setText("This file is not an image or UTF-8 text. Buffy can still read its bytes with storage_read.");
                                    note.setTextColor(0xFF9AA6B2);
                                    note.setTextSize(14);
                                    note.setPadding(0, Math.round(getResources().getDisplayMetrics().density * 10), 0, 0);
                                    scroll.addView(note);
                                    return;
                                }
                                status.setText("Text · " + humanSize(data.length));
                                TextView tv = new TextView(ViewerActivity.this);
                                tv.setText(text);
                                tv.setTextColor(0xFFF2F5F8);
                                tv.setTextSize(14);
                                tv.setTypeface(Typeface.MONOSPACE);
                                tv.setTextIsSelectable(true);
                                tv.setMovementMethod(LinkMovementMethod.getInstance());
                                tv.setLayoutParams(new ScrollView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
                                scroll.addView(tv);
                            }
                        });
                    }
                } catch (final Exception e) {
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            if (isFinishing()) return;
                            status.setText(e.getMessage() == null ? "Could not open the file." : e.getMessage());
                        }
                    });
                }
            }
        }, "vault-viewer").start();
    }

    private void showMessage(String message) {
        TextView tv = new TextView(this);
        tv.setText(message);
        tv.setTextColor(0xFFF2F5F8);
        tv.setTextSize(16);
        tv.setGravity(Gravity.CENTER);
        setContentView(tv);
    }

    private static boolean isText(byte[] data) {
        if (data == null) return true;
        for (byte b : data) if (b == 0) return false;
        try {
            CharsetDecoder dec = StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT);
            dec.decode(ByteBuffer.wrap(data));
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    private static String humanSize(long bytes) {
        if (bytes < 1024) return bytes + " B";
        if (bytes < 1024 * 1024) return String.format(Locale.US, "%.1f KB", bytes / 1024.0);
        return String.format(Locale.US, "%.2f MB", bytes / (1024.0 * 1024.0));
    }
}
