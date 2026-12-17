package com.buffy.storagevault;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;

import com.buffy.storagevault.core.Chunking;
import com.buffy.storagevault.core.JobAssembler;
import com.buffy.storagevault.core.PathSafety;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.nio.ByteBuffer;
import java.nio.charset.CharsetDecoder;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Foreground listener for Storage Vault. It keeps an ntfy stream open for the
 * phone topic, runs each JSON job only inside the picked folder, and posts the
 * result back to the reply topic.
 */
public class VaultService extends Service {
    private static final String CHANNEL_ID = "vault_listener";
    private static final int ONGOING_ID = 2001;
    private static volatile VaultService current;

    private volatile boolean alive = false;
    private volatile HttpURLConnection streamConn;
    private Thread listenerThread;
    private ExecutorService jobPool;
    private ExecutorService replyPool;

    private static final class Pending {
        JSONObject meta;
        JobAssembler assembler;
        long updated;
    }

    private final Map<String, Pending> pending = new ConcurrentHashMap<>();
    private final LinkedHashMap<String, Long> doneIds = new LinkedHashMap<String, Long>(64, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Long> eldest) {
            return size() > 200;
        }
    };

    public static boolean isRunning() {
        VaultService s = current;
        return s != null && s.alive;
    }

    public static void ensureRunning(Context c) {
        if (isRunning()) return;
        Context app = c.getApplicationContext();
        if (!Store.enabled(app) || !Store.hasFolder(app)) return;
        start(app);
    }

    public static void start(Context c) {
        Context app = c.getApplicationContext();
        try {
            Intent intent = new Intent(app, VaultService.class);
            if (Build.VERSION.SDK_INT >= 26) app.startForegroundService(intent);
            else app.startService(intent);
        } catch (Exception e) {
            Store.setStatus(app, "Android did not let the listener start. Open Storage Vault and tap Start listener.");
        }
    }

    public static void stop(Context c) {
        Context app = c.getApplicationContext();
        app.stopService(new Intent(app, VaultService.class));
    }

    public static void restart(Context c) {
        final Context app = c.getApplicationContext();
        app.stopService(new Intent(app, VaultService.class));
        new Handler(Looper.getMainLooper()).postDelayed(new Runnable() {
            @Override
            public void run() {
                if (Store.enabled(app) && Store.hasFolder(app)) start(app);
            }
        }, 400L);
    }

    @Override
    public void onCreate() {
        super.onCreate();
        alive = true;
        current = this;
        makeChannel();
        Notification notification = buildNotification("Starting the listener…");
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(ONGOING_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
        } else {
            startForeground(ONGOING_ID, notification);
        }
        jobPool = Executors.newSingleThreadExecutor();
        replyPool = Executors.newSingleThreadExecutor();
        Store.setStatus(this, "Starting the listener…");
        listenerThread = new Thread(new Runnable() {
            @Override
            public void run() {
                listenLoop();
            }
        }, "vault-listener");
        listenerThread.start();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && "com.buffy.storagevault.STOP".equals(intent.getAction())) {
            Store.setEnabled(this, false);
            stopSelf();
            return START_NOT_STICKY;
        }
        if (!Store.enabled(this)) {
            stopSelf();
            return START_NOT_STICKY;
        }
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        alive = false;
        current = null;
        try {
            HttpURLConnection c = streamConn;
            if (c != null) c.disconnect();
        } catch (Exception ignored) {
            // closing the stream
        }
        if (jobPool != null) jobPool.shutdownNow();
        if (replyPool != null) replyPool.shutdownNow();
        Store.setStatus(this, Store.enabled(this) ? "Listener stopped by Android. Open Storage Vault and tap Start listener." : "Listener is off.");
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    private void makeChannel() {
        try {
            NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            if (Build.VERSION.SDK_INT >= 26 && nm != null) {
                NotificationChannel ch = new NotificationChannel(CHANNEL_ID, "Storage Vault listener", NotificationManager.IMPORTANCE_LOW);
                ch.setDescription("Shows that Storage Vault is listening for Buffy jobs.");
                ch.setShowBadge(false);
                nm.createNotificationChannel(ch);
            }
        } catch (Exception ignored) {
            // notification channel setup is best effort
        }
    }

    private Notification buildNotification(String text) {
        Intent open = new Intent(this, MainActivity.class);
        PendingIntent pi = PendingIntent.getActivity(this, 0, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder b = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(this, CHANNEL_ID)
                : new Notification.Builder(this);
        b.setSmallIcon(R.drawable.ic_stat_vault)
                .setContentTitle("Storage Vault")
                .setContentText(text)
                .setContentIntent(pi)
                .setOngoing(true);
        return b.build();
    }

    private void refreshNotification(String text) {
        try {
            NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            if (nm != null) nm.notify(ONGOING_ID, buildNotification(text));
        } catch (Exception ignored) {
            // updating the notification is best effort
        }
    }

    private void listenLoop() {
        final Context app = getApplicationContext();
        while (alive) {
            HttpURLConnection c = null;
            try {
                Store.setStatus(app, "Connecting to ntfy…");
                refreshNotification("Connecting…");
                c = Ntfy.openStream(Store.topic(app));
                streamConn = c;
                Store.setStatus(app, "Listening for Buffy jobs");
                refreshNotification("Listening for Buffy jobs");
                BufferedReader reader = new BufferedReader(new InputStreamReader(c.getInputStream(), StandardCharsets.UTF_8));
                String line;
                while (alive && (line = reader.readLine()) != null) {
                    handleLine(line);
                }
            } catch (Exception e) {
                if (!alive) break;
                Store.setStatus(app, "Connection lost: " + shortMsg(e) + ". Retrying…");
                refreshNotification("Reconnecting…");
            } finally {
                if (c != null) {
                    try {
                        c.disconnect();
                    } catch (Exception ignored) {
                        // closed
                    }
                }
                streamConn = null;
            }
            if (!alive) break;
            try {
                Thread.sleep(3000L);
            } catch (InterruptedException e) {
                break;
            }
        }
    }

    private void handleLine(String line) {
        String t = line == null ? "" : line.trim();
        if (t.isEmpty()) return;
        try {
            JSONObject event = new JSONObject(t);
            if (!"message".equals(event.optString("event", ""))) return;
            String raw = event.optString("message", "");
            if (raw.isEmpty()) return;
            JSONObject meta = new JSONObject(raw);
            handleIncoming(meta, event);
        } catch (Exception ignored) {
            // Not a Storage Vault message (for example a keepalive or a Tasker note).
        }
    }

    private synchronized boolean isDone(String id) {
        Long t = doneIds.get(id);
        if (t == null) return false;
        if (System.currentTimeMillis() - t > 3600000L) {
            doneIds.remove(id);
            return false;
        }
        return true;
    }

    private synchronized void markDone(String id) {
        doneIds.put(id, System.currentTimeMillis());
    }

    private void cleanupPending() {
        long now = System.currentTimeMillis();
        for (Map.Entry<String, Pending> e : pending.entrySet()) {
            Pending p = e.getValue();
            if (p != null && now - p.updated > 180000L) pending.remove(e.getKey(), p);
        }
    }

    private void handleIncoming(JSONObject meta, JSONObject event) {
        try {
            if (meta.optInt("v", 0) != 1) return;
            final String id = meta.optString("id", "");
            if (!PathSafety.isSafeId(id)) return;
            if (isDone(id)) return;
            if (pending.size() > 40) cleanupPending();

            String enc = meta.optString("enc", "");
            if ("chunks".equals(enc)) {
                int chunk = meta.optInt("chunk", -1);
                int chunks = meta.optInt("chunks", 0);
                byte[] part;
                try {
                    part = Base64.getDecoder().decode(meta.optString("data", ""));
                } catch (Exception e) {
                    sendError(id, "BAD_JOB", "Chunk data is not valid base64.");
                    return;
                }
                Pending p = pending.get(id);
                if (p == null) {
                    if (chunks < 1 || chunk < 0 || chunk >= chunks) return;
                    JobAssembler asm;
                    try {
                        asm = new JobAssembler(chunks, meta.optLong("size", -1), meta.optString("sha256", ""));
                    } catch (Exception e) {
                        sendError(id, "BAD_JOB", e.getMessage());
                        return;
                    }
                    p = new Pending();
                    p.meta = meta;
                    p.assembler = asm;
                    p.updated = System.currentTimeMillis();
                    pending.put(id, p);
                }
                p.updated = System.currentTimeMillis();
                boolean complete;
                try {
                    complete = p.assembler.put(chunk, part);
                } catch (Exception e) {
                    return;
                }
                if (complete) {
                    pending.remove(id);
                    byte[] all;
                    try {
                        all = p.assembler.assemble();
                    } catch (Exception e) {
                        sendError(id, "CHECKSUM", "The file did not pass its size or checksum check: " + e.getMessage());
                        return;
                    }
                    markDone(id);
                    final JSONObject jobMeta = p.meta;
                    jobPool.execute(new Runnable() {
                        @Override
                        public void run() {
                            runJobSync(jobMeta, all);
                        }
                    });
                }
                return;
            }

            if (pending.containsKey(id)) return;
            Pending p = new Pending();
            p.meta = meta;
            p.updated = System.currentTimeMillis();
            pending.put(id, p);

            if ("attach".equals(enc)) {
                JSONObject att = event.optJSONObject("attachment");
                final String url = att == null ? "" : att.optString("url", "");
                if (url.isEmpty()) {
                    pending.remove(id);
                    sendError(id, "BAD_JOB", "The job file attachment is missing.");
                    return;
                }
                final JSONObject jobMeta = meta;
                jobPool.execute(new Runnable() {
                    @Override
                    public void run() {
                        try {
                            byte[] data = Ntfy.download(url);
                            long wantSize = jobMeta.optLong("size", -1);
                            String wantSha = jobMeta.optString("sha256", "");
                            if (wantSize >= 0 && data.length != wantSize) {
                                pending.remove(id);
                                sendError(id, "SIZE", "The job file size did not match.");
                                return;
                            }
                            if (!wantSha.isEmpty() && !Chunking.sha256Hex(data).equalsIgnoreCase(wantSha)) {
                                pending.remove(id);
                                sendError(id, "CHECKSUM", "The job file did not pass its checksum check.");
                                return;
                            }
                            pending.remove(id);
                            markDone(id);
                            runJobSync(jobMeta, data);
                        } catch (Exception e) {
                            pending.remove(id);
                            sendError(id, "IO_ERROR", "Could not download the job file: " + shortMsg(e));
                        }
                    }
                });
                return;
            }

            byte[] inline = null;
            if ("inline".equals(enc)) {
                try {
                    inline = Base64.getDecoder().decode(meta.optString("data", ""));
                } catch (Exception e) {
                    pending.remove(id);
                    sendError(id, "BAD_JOB", "Job data is not valid base64.");
                    return;
                }
                String wantSha = meta.optString("sha256", "");
                if (!wantSha.isEmpty() && !Chunking.sha256Hex(inline).equalsIgnoreCase(wantSha)) {
                    pending.remove(id);
                    sendError(id, "CHECKSUM", "The job data did not pass its checksum check.");
                    return;
                }
            }
            pending.remove(id);
            markDone(id);
            final JSONObject jobMeta = meta;
            final byte[] payload = inline;
            jobPool.execute(new Runnable() {
                @Override
                public void run() {
                    runJobSync(jobMeta, payload);
                }
            });
        } catch (Exception ignored) {
            // Ignore messages that are not valid jobs.
        }
    }

    private void runJobSync(JSONObject meta, byte[] payload) {
        final String id = meta.optString("id", "");
        String job = meta.optString("job", "");
        String path = meta.optString("path", "");
        String as = meta.optString("as", "auto");
        String mime = meta.optString("mime", "");
        Store.setLastJob(this, job + (path == null || path.isEmpty() ? "" : " " + path));
        try {
            VaultStore store = new VaultStore(this);
            if ("info".equals(job)) {
                sendResult(id, store.info());
            } else if ("list".equals(job)) {
                String norm = PathSafety.normalize(path == null ? "" : path, true);
                sendResult(id, J.obj("path", norm, "entries", store.list(norm)));
            } else if ("stat".equals(job)) {
                sendResult(id, store.stat(path));
            } else if ("delete".equals(job)) {
                sendResult(id, store.delete(path));
            } else if ("write".equals(job)) {
                if (payload == null) throw new VaultException("BAD_JOB", "The write job had no file bytes.");
                sendResult(id, store.write(path, payload, mime));
            } else if ("save_image".equals(job)) {
                if (payload == null) throw new VaultException("BAD_JOB", "The image job had no image bytes.");
                String useMime = (mime == null || mime.isEmpty()) ? VaultStore.guessMime(path) : mime;
                if (!useMime.toLowerCase().startsWith("image/")) {
                    throw new VaultException("BAD_MIME", "save_image needs an image path or an image MIME type.");
                }
                sendResult(id, store.write(path, payload, useMime));
            } else if ("read".equals(job)) {
                handleRead(id, path, as, store);
            } else {
                sendError(id, "BAD_JOB", "Unknown job: " + job);
            }
        } catch (VaultException e) {
            sendError(id, e.code, e.getMessage());
        } catch (Exception e) {
            sendError(id, "ERROR", "Storage Vault could not do the job: " + shortMsg(e));
        }
        refreshNotification("Last job: " + job + (path == null || path.isEmpty() ? "" : " " + path));
    }

    private void handleRead(String id, String path, String as, VaultStore store) {
        String norm;
        try {
            norm = PathSafety.normalize(path);
        } catch (IllegalArgumentException e) {
            sendError(id, "BAD_PATH", e.getMessage());
            return;
        }
        byte[] data = store.read(norm);
        String sha = Chunking.sha256Hex(data);
        boolean isText = isUtf8Text(data);
        String mode = as == null ? "auto" : as.toLowerCase();
        if (!mode.equals("auto") && !mode.equals("text") && !mode.equals("base64")) {
            sendError(id, "BAD_JOB", "The read mode must be auto, text or base64.");
            return;
        }
        if (mode.equals("text") && !isText) {
            sendError(id, "NOT_TEXT", "File is not UTF-8 text: " + norm + ". Use auto or base64.");
            return;
        }
        String mime = VaultStore.guessMime(norm);
        boolean wantText = mode.equals("text") || (mode.equals("auto") && isText);
        if (wantText) {
            String text = new String(data, StandardCharsets.UTF_8);
            JSONObject result = J.obj(
                    "path", norm, "size", data.length, "sha256", sha, "mime", mime,
                    "encoding", "text", "content", text);
            String reply = J.obj("v", 1, "id", id, "kind", "reply", "ok", true, "result", result).toString();
            if (reply.getBytes(StandardCharsets.UTF_8).length <= Chunking.INLINE_REPLY_LIMIT) {
                sendReplyJson(id, reply);
            } else {
                sendResult(id, J.obj("path", norm, "size", data.length, "sha256", sha, "mime", mime, "encoding", "text", "inline", false));
                sendDataReply(id, data);
            }
        } else {
            String b64 = Base64.getEncoder().encodeToString(data);
            JSONObject result = J.obj(
                    "path", norm, "size", data.length, "sha256", sha, "mime", mime,
                    "encoding", "base64", "content", b64);
            String reply = J.obj("v", 1, "id", id, "kind", "reply", "ok", true, "result", result).toString();
            if (reply.getBytes(StandardCharsets.UTF_8).length <= Chunking.INLINE_REPLY_LIMIT) {
                sendReplyJson(id, reply);
            } else {
                sendResult(id, J.obj("path", norm, "size", data.length, "sha256", sha, "mime", mime, "encoding", "base64", "inline", false));
                sendDataReply(id, data);
            }
        }
    }

    private static boolean isUtf8Text(byte[] data) {
        if (data == null) return true;
        for (byte b : data) {
            if (b == 0) return false;
        }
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

    private void sendResult(String id, JSONObject result) {
        sendReplyJson(id, J.obj("v", 1, "id", id, "kind", "reply", "ok", true, "result", result).toString());
    }

    private void sendError(String id, String code, String message) {
        if (!PathSafety.isSafeId(id)) return;
        sendReplyJson(id, J.obj(
                "v", 1, "id", id, "kind", "reply", "ok", false,
                "error", message == null ? "Storage Vault error." : message,
                "code", code == null ? "ERROR" : code).toString());
    }

    private void sendReplyJson(final String id, final String replyJson) {
        if (!PathSafety.isSafeId(id)) return;
        replyPool.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    byte[] bytes = replyJson.getBytes(StandardCharsets.UTF_8);
                    if (bytes.length <= Chunking.INLINE_REPLY_LIMIT) {
                        Ntfy.postMessage(Store.replyTopic(VaultService.this), replyJson);
                        return;
                    }
                    String sha = Chunking.sha256Hex(bytes);
                    String env = J.obj("v", 1, "id", id, "kind", "reply-attach", "size", bytes.length, "sha256", sha).toString();
                    if (Ntfy.putAttachment(Store.replyTopic(VaultService.this), env, "reply-" + id + ".json", bytes)) return;
                    for (String msg : Chunking.replyChunkMessages(id, replyJson)) {
                        Ntfy.postMessage(Store.replyTopic(VaultService.this), msg);
                    }
                } catch (Exception e) {
                    Store.setStatus(VaultService.this, "Could not send a reply: " + shortMsg(e));
                }
            }
        });
    }

    private void sendDataReply(final String id, final byte[] data) {
        replyPool.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    String sha = Chunking.sha256Hex(data);
                    String env = J.obj("v", 1, "id", id, "kind", "reply-data", "size", data.length, "sha256", sha).toString();
                    if (Ntfy.putAttachment(Store.replyTopic(VaultService.this), env, "data-" + id + ".bin", data)) return;
                    for (String msg : Chunking.replyDataChunkMessages(id, data)) {
                        Ntfy.postMessage(Store.replyTopic(VaultService.this), msg);
                    }
                } catch (Exception e) {
                    Store.setStatus(VaultService.this, "Could not send file data: " + shortMsg(e));
                }
            }
        });
    }

    private static String shortMsg(Throwable t) {
        String m = t == null ? "" : (t.getMessage() == null ? t.getClass().getSimpleName() : t.getMessage());
        return m.length() > 140 ? m.substring(0, 140) : m;
    }
}
