package com.buffy.storagevault;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.PowerManager;
import android.provider.Settings;
import android.text.InputType;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Main screen: pick the folder, start the listener, allow phone settings, and open files. */
public class MainActivity extends Activity {
    private static final int REQ_PICK = 101;
    private static final int REQ_NOTIF = 102;
    private static final int ACCENT = 0xFF5FA8FF;
    private static final int CARD = 0xFF18212B;
    private static final int STROKE = 0xFF2A3745;
    private static final int TEXT = 0xFFF2F5F8;
    private static final int SUB = 0xFF9AA6B2;

    private LinearLayout root;
    private TextView folderValue;
    private TextView listenerValue;
    private TextView topicValue;
    private TextView lastJobValue;
    private Button startStopBtn;
    private Button notifBtn;
    private Button batteryBtn;
    private LinearLayout fileList;
    private TextView fileEmpty;

    private int dp(int v) {
        return Math.round(getResources().getDisplayMetrics().density * v);
    }

    private GradientDrawable round(int color, int strokeColor, int radiusDp) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(radiusDp));
        if (strokeColor != 0) g.setStroke(dp(1), strokeColor);
        return g;
    }

    private int marginParams(int left, int top, int right, int bottom) {
        return 0;
    }

    private LinearLayout.LayoutParams lp(int w, int h, int l, int t, int r, int b) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(w, h);
        p.setMargins(dp(l), dp(t), dp(r), dp(b));
        return p;
    }

    private TextView title(String text, float sp, int color, boolean bold) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextSize(sp);
        tv.setTextColor(color);
        if (bold) tv.setTypeface(Typeface.DEFAULT_BOLD);
        return tv;
    }

    private Button button(String text, boolean primary) {
        Button b = new Button(this);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextSize(15);
        b.setTextColor(primary ? 0xFF08111C : TEXT);
        b.setBackground(round(primary ? ACCENT : 0xFF223040, primary ? 0 : STROKE, 12));
        b.setPadding(dp(14), dp(10), dp(14), dp(10));
        b.setMinHeight(dp(46));
        return b;
    }

    private LinearLayout card(String heading) {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setBackground(round(CARD, STROKE, 14));
        c.setPadding(dp(16), dp(14), dp(16), dp(14));
        c.setLayoutParams(lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0, 0, 0, 12));
        TextView h = title(heading, 13, SUB, true);
        h.setAllCaps(true);
        h.setLetterSpacing(0.08f);
        c.addView(h, lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0, 0, 0, 8));
        return c;
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setBackgroundColor(0xFF0F141A);
        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(18), dp(22), dp(18), dp(30));
        scroll.addView(root);
        setContentView(scroll);
        buildUi();
        refresh();
        if (Store.enabled(this) && Store.hasFolder(this)) VaultService.ensureRunning(this);
    }

    private void buildUi() {
        TextView appTitle = title("Storage Vault", 28, TEXT, true);
        root.addView(appTitle);
        TextView subtitle = title("Buffy can save, read, list and delete files only inside the one folder you pick. Nothing else on the phone.", 14, SUB, false);
        subtitle.setPadding(0, dp(4), 0, dp(16));
        root.addView(subtitle);

        // Vault folder card.
        LinearLayout folderCard = card("Vault folder");
        folderValue = title("Not picked yet", 16, TEXT, true);
        folderCard.addView(folderValue);
        TextView folderHint = title("Pick one folder. The app keeps only that folder's permission.", 13, SUB, false);
        folderHint.setPadding(0, dp(4), 0, dp(10));
        folderCard.addView(folderHint);
        Button pickBtn = button("Pick folder", true);
        pickBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                pickFolder();
            }
        });
        folderCard.addView(pickBtn, lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0, 0, 0, 0));
        root.addView(folderCard);

        // Listener card.
        LinearLayout listenerCard = card("Listener");
        listenerValue = title("Off", 16, TEXT, true);
        listenerCard.addView(listenerValue);
        topicValue = title("", 12, SUB, false);
        topicValue.setPadding(0, dp(3), 0, dp(2));
        listenerCard.addView(topicValue);
        lastJobValue = title("", 12, SUB, false);
        lastJobValue.setPadding(0, 0, 0, dp(10));
        listenerCard.addView(lastJobValue);
        startStopBtn = button("Start listener", false);
        startStopBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                toggleListener();
            }
        });
        listenerCard.addView(startStopBtn, lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0, 0, 0, 0));
        root.addView(listenerCard);

        // Phone settings card.
        LinearLayout settingsCard = card("Phone settings");
        notifBtn = button("Allow notifications", false);
        notifBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                askNotifications();
            }
        });
        settingsCard.addView(notifBtn, lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0, 0, 0, 8));
        batteryBtn = button("Allow battery unrestricted", false);
        batteryBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                askBattery();
            }
        });
        settingsCard.addView(batteryBtn, lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0, 0, 0, 0));
        root.addView(settingsCard);

        // Files card.
        LinearLayout filesCard = card("Files in your vault");
        Button refreshBtn = button("Refresh", false);
        refreshBtn.setTextSize(13);
        refreshBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                refreshFiles();
            }
        });
        filesCard.addView(refreshBtn, lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0, 0, 0, 8));
        fileEmpty = title("Pick a folder to see its files.", 14, SUB, false);
        filesCard.addView(fileEmpty);
        fileList = new LinearLayout(this);
        fileList.setOrientation(LinearLayout.VERTICAL);
        filesCard.addView(fileList);
        root.addView(filesCard);

        // Bottom row: Help and Connection.
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        Button helpBtn = button("Help & other routes", false);
        helpBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startActivity(new Intent(MainActivity.this, HelpActivity.class));
            }
        });
        Button settingsBtn = button("Connection", false);
        settingsBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showConnectionDialog();
            }
        });
        LinearLayout.LayoutParams lp1 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lp1.setMargins(0, 0, dp(6), 0);
        row.addView(helpBtn, lp1);
        row.addView(settingsBtn, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        root.addView(row, lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0, 0, 0, 14));

        TextView footer = title("Security: files stay inside the picked folder. Paths with .., a leading / or other escapes are rejected. The app asks for no storage permission.", 12, SUB, false);
        root.addView(footer);
    }

    @Override
    protected void onResume() {
        super.onResume();
        refresh();
    }

    private void toast(String text) {
        Toast.makeText(this, text, Toast.LENGTH_SHORT).show();
    }

    private boolean notifAllowed() {
        if (Build.VERSION.SDK_INT >= 33) {
            return checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED;
        }
        return true;
    }

    private boolean batteryFree() {
        PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
        return pm != null && pm.isIgnoringBatteryOptimizations(getPackageName());
    }

    private void refresh() {
        if (folderValue == null) return;
        if (!Store.hasFolder(this)) {
            folderValue.setText("Not picked yet");
        } else {
            String name;
            try {
                name = new VaultStore(this).folderName();
            } catch (Exception e) {
                name = "Folder permission lost. Pick it again.";
            }
            folderValue.setText(name);
        }

        boolean running = VaultService.isRunning();
        if (running) {
            listenerValue.setText("On");
            startStopBtn.setText("Stop listener");
        } else if (Store.enabled(this)) {
            listenerValue.setText("Starting…");
            startStopBtn.setText("Stop listener");
        } else {
            listenerValue.setText("Off");
            startStopBtn.setText("Start listener");
        }
        String status = Store.status(this);
        if (!status.isEmpty() && !status.equals("Not started")) {
            listenerValue.setText(listenerValue.getText() + " — " + status);
        }
        topicValue.setText("Phone topic: " + Store.topic(this) + "   Reply topic: " + Store.replyTopic(this));
        String last = Store.lastJob(this);
        lastJobValue.setText(last.isEmpty() ? "" : "Last job: " + last);

        if (notifAllowed()) {
            notifBtn.setText("Notifications allowed");
            notifBtn.setEnabled(false);
            notifBtn.setAlpha(0.6f);
        } else {
            notifBtn.setText("Allow notifications");
            notifBtn.setEnabled(true);
            notifBtn.setAlpha(1f);
        }
        if (batteryFree()) {
            batteryBtn.setText("Battery is unrestricted");
            batteryBtn.setEnabled(false);
            batteryBtn.setAlpha(0.6f);
        } else {
            batteryBtn.setText("Allow battery unrestricted");
            batteryBtn.setEnabled(true);
            batteryBtn.setAlpha(1f);
        }
        refreshFiles();
    }

    private void pickFolder() {
        try {
            Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION
                    | Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                    | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION
                    | Intent.FLAG_GRANT_PREFIX_URI_PERMISSION);
            startActivityForResult(intent, REQ_PICK);
        } catch (Exception e) {
            toast("This phone has no folder picker.");
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != REQ_PICK) return;
        if (resultCode != RESULT_OK || data == null || data.getData() == null) {
            toast("No folder picked.");
            return;
        }
        Uri uri = data.getData();
        boolean kept = false;
        try {
            getContentResolver().takePersistableUriPermission(uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
            kept = true;
        } catch (Exception e) {
            try {
                getContentResolver().takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
                kept = true;
            } catch (Exception e2) {
                kept = false;
            }
        }
        if (!kept) {
            toast("Android did not keep the folder permission. Try another folder.");
            return;
        }
        Store.setFolderUri(this, uri.toString());
        toast("Folder saved. Listener starting.");
        if (!notifAllowed()) askNotifications();
        Store.setEnabled(this, true);
        VaultService.restart(this);
        root.postDelayed(new Runnable() {
            @Override
            public void run() {
                refresh();
            }
        }, 700);
        refresh();
    }

    private void toggleListener() {
        if (VaultService.isRunning()) {
            Store.setEnabled(this, false);
            VaultService.stop(this);
            toast("Listener stopped.");
        } else {
            if (!Store.hasFolder(this)) {
                toast("Pick a folder first.");
                return;
            }
            if (!notifAllowed()) askNotifications();
            Store.setEnabled(this, true);
            VaultService.restart(this);
            toast("Starting listener…");
        }
        root.postDelayed(new Runnable() {
            @Override
            public void run() {
                refresh();
            }
        }, 800);
        refresh();
    }

    private void askNotifications() {
        if (Build.VERSION.SDK_INT >= 33 && !notifAllowed()) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, REQ_NOTIF);
        } else {
            toast("Notifications are already allowed.");
            refresh();
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_NOTIF) {
            if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                toast("Notifications allowed.");
            } else {
                toast("Notifications are off. The listener still runs, but Android may hide its notice.");
            }
            refresh();
        }
    }

    private void askBattery() {
        if (batteryFree()) {
            refresh();
            return;
        }
        try {
            Intent intent = new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS);
            intent.setData(Uri.parse("package:" + getPackageName()));
            startActivity(intent);
        } catch (Exception e) {
            try {
                startActivity(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));
            } catch (Exception e2) {
                toast("Open Android Settings > Apps > Storage Vault > Battery and pick Unrestricted.");
            }
        }
    }

    private void showConnectionDialog() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), dp(8), dp(20), 0);
        TextView l1 = title("Phone listen topic", 13, SUB, false);
        box.addView(l1);
        final EditText e1 = new EditText(this);
        e1.setText(Store.topic(this));
        e1.setSingleLine(true);
        e1.setTextColor(TEXT);
        e1.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD);
        box.addView(e1);
        TextView l2 = title("Reply topic", 13, SUB, false);
        l2.setPadding(0, dp(8), 0, 0);
        box.addView(l2);
        final EditText e2 = new EditText(this);
        e2.setText(Store.replyTopic(this));
        e2.setSingleLine(true);
        e2.setTextColor(TEXT);
        e2.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD);
        box.addView(e2);
        TextView hint = title("Default: bloodxcode-storage-9482 and bloodxcode-storage-9482-reply. The vault server uses the same defaults. Change both sides together.", 12, SUB, false);
        hint.setPadding(0, dp(8), 0, 0);
        box.addView(hint);
        new AlertDialog.Builder(this)
                .setTitle("Connection topics")
                .setView(box)
                .setPositiveButton("Save", new android.content.DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(android.content.DialogInterface dialog, int which) {
                        String a = cleanTopic(e1.getText().toString());
                        String b = cleanTopic(e2.getText().toString());
                        if (!validTopic(a) || !validTopic(b)) {
                            toast("Topics need 3 to 64 letters, numbers, - or _.");
                            return;
                        }
                        Store.setTopic(MainActivity.this, a);
                        Store.setReplyTopic(MainActivity.this, b);
                        toast("Topics saved. Restart the listener.");
                        if (Store.enabled(MainActivity.this) && Store.hasFolder(MainActivity.this)) VaultService.restart(MainActivity.this);
                        refresh();
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private static String cleanTopic(String s) {
        return s == null ? "" : s.trim();
    }

    private static boolean validTopic(String s) {
        return s != null && s.matches("[A-Za-z0-9_-]{3,64}");
    }

    private void refreshFiles() {
        if (fileList == null || fileEmpty == null) return;
        if (!Store.hasFolder(this)) {
            fileList.removeAllViews();
            fileEmpty.setVisibility(View.VISIBLE);
            fileEmpty.setText("Pick a folder to see its files.");
            return;
        }
        final Context app = getApplicationContext();
        new Thread(new Runnable() {
            @Override
            public void run() {
                final List<String[]> rows = new ArrayList<>();
                final String error;
                String err = null;
                try {
                    VaultStore store = new VaultStore(app);
                    collect(store, "", 0, rows);
                } catch (Exception e) {
                    err = e.getMessage() == null ? "Could not read the vault folder." : e.getMessage();
                }
                error = err;
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        if (isFinishing()) return;
                        renderFiles(rows, error);
                    }
                });
            }
        }, "vault-list-files").start();
    }

    private static void collect(VaultStore store, String path, int depth, List<String[]> out) {
        if (depth > 4 || out.size() > 300) return;
        JSONArray arr = store.list(path);
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o == null) continue;
            String type = o.optString("type", "file");
            String name = o.optString("path", o.optString("name", ""));
            if ("dir".equals(type)) {
                collect(store, name, depth + 1, out);
            } else {
                out.add(new String[]{
                        name,
                        o.optString("name", name),
                        String.valueOf(o.optLong("size", 0)),
                        o.optString("mime", "")
                });
            }
        }
    }

    private void renderFiles(List<String[]> rows, String error) {
        fileList.removeAllViews();
        if (error != null) {
            fileEmpty.setVisibility(View.VISIBLE);
            fileEmpty.setText(error);
            return;
        }
        if (rows.isEmpty()) {
            fileEmpty.setVisibility(View.VISIBLE);
            fileEmpty.setText("No files yet. When Buffy saves a file or image, it shows here.");
            return;
        }
        fileEmpty.setVisibility(View.GONE);
        for (int i = 0; i < rows.size(); i++) {
            final String path = rows.get(i)[0];
            String name = rows.get(i)[1];
            long size = 0;
            try {
                size = Long.parseLong(rows.get(i)[2]);
            } catch (Exception ignored) {
                // keep 0
            }
            String mime = rows.get(i)[3];
            String isImage = VaultStore.isImage(mime, name) ? "image" : (mime.startsWith("text/") || mime.equals("application/json") ? "text" : "file");
            final TextView row = title(name, 15, TEXT, false);
            final String sub = humanSize(size) + " · " + isImage + (path.contains("/") ? " · " + path : "");
            row.setText(name + "\n" + sub);
            row.setTextSize(14);
            row.setLineSpacing(dp(2), 1f);
            row.setPadding(dp(12), dp(10), dp(12), dp(10));
            row.setBackground(round(0xFF1F2B38, STROKE, 10));
            row.setLayoutParams(lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0, 0, 0, 8));
            row.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    openFile(path);
                }
            });
            row.setOnLongClickListener(new View.OnLongClickListener() {
                @Override
                public boolean onLongClick(View v) {
                    askDelete(path);
                    return true;
                }
            });
            fileList.addView(row);
        }
    }

    private static String humanSize(long bytes) {
        if (bytes < 1024) return bytes + " B";
        if (bytes < 1024 * 1024) return String.format(Locale.US, "%.1f KB", bytes / 1024.0);
        return String.format(Locale.US, "%.2f MB", bytes / (1024.0 * 1024.0));
    }

    private void openFile(String path) {
        Intent intent = new Intent(this, ViewerActivity.class);
        intent.putExtra("path", path);
        startActivity(intent);
    }

    private void askDelete(final String path) {
        new AlertDialog.Builder(this)
                .setTitle("Delete file?")
                .setMessage("Delete " + path + " from the vault folder?")
                .setPositiveButton("Delete", new android.content.DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(android.content.DialogInterface dialog, int which) {
                        deleteVaultFile(path);
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void deleteVaultFile(final String path) {
        final Context app = getApplicationContext();
        new Thread(new Runnable() {
            @Override
            public void run() {
                String msg;
                try {
                    new VaultStore(app).delete(path);
                    msg = "Deleted " + path;
                } catch (Exception e) {
                    msg = e.getMessage() == null ? "Could not delete the file." : e.getMessage();
                }
                final String message = msg;
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        if (isFinishing()) return;
                        toast(message);
                        refreshFiles();
                    }
                });
            }
        }, "vault-delete").start();
    }
}
