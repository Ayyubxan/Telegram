package org.telegram.messenger.gmail;

import android.content.Context;
import android.text.TextUtils;

import com.google.firebase.FirebaseApp;
import com.google.firebase.FirebaseOptions;
import com.google.firebase.messaging.FirebaseMessaging;

import org.json.JSONObject;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.BuildConfig;
import org.telegram.messenger.FileLog;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Locale;

/**
 * FORK MOD (gmail): instant delivery. Gmail users.watch publishes every mailbox change to a Pub/Sub topic; a small
 * Cloud Function turns that into a high-priority FCM data message on topic {@link #fcmTopic}. FCM here runs on a
 * second, named FirebaseApp (our own Cloud project), so Telegram's own push token and sender are left untouched —
 * Firebase only calls onNewToken for the default app. The poll alarm stays as a fallback.
 */
public final class GmailPush {

    private static final String APP_NAME = "gmail";
    private static final String TOPIC_PREFIX = "gmail_";
    private static final long WATCH_EVERY = 24L * 60 * 60 * 1000; // watch() expires after 7 days; renew daily

    private static volatile FirebaseApp app;
    private static volatile String subscribedTopic;

    private GmailPush() {}

    public static boolean isConfigured() {
        return !TextUtils.isEmpty(appId()) && !TextUtils.isEmpty(BuildConfig.GMAIL_FCM_API_KEY)
            && !TextUtils.isEmpty(BuildConfig.GMAIL_FCM_SENDER_ID) && !TextUtils.isEmpty(BuildConfig.GMAIL_FCM_PROJECT_ID);
    }

    private static String appId() {
        Context ctx = ApplicationLoader.applicationContext;
        String pkg = ctx == null ? "" : ctx.getPackageName();
        return pkg.endsWith(".beta") ? BuildConfig.GMAIL_FCM_APP_ID_BETA : BuildConfig.GMAIL_FCM_APP_ID_WEB;
    }

    /** Pub/Sub topic Gmail publishes to */
    static String pubsubTopic() {
        return "projects/" + BuildConfig.GMAIL_FCM_PROJECT_ID + "/topics/gmail-push";
    }

    /** FCM topic for a mailbox; the Cloud Function derives the same name from the notification's emailAddress */
    public static String fcmTopic(String email) {
        try {
            byte[] h = MessageDigest.getInstance("SHA-256").digest(email.trim().toLowerCase(Locale.ROOT).getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(TOPIC_PREFIX);
            for (int i = 0; i < 16; i++) {
                sb.append(String.format(Locale.ROOT, "%02x", h[i]));
            }
            return sb.toString();
        } catch (Exception e) {
            return null;
        }
    }

    private static FirebaseMessaging messaging() {
        if (!isConfigured()) {
            return null;
        }
        try {
            if (app == null) {
                synchronized (GmailPush.class) {
                    if (app == null) {
                        FirebaseApp existing = null;
                        for (FirebaseApp a : FirebaseApp.getApps(ApplicationLoader.applicationContext)) {
                            if (APP_NAME.equals(a.getName())) existing = a;
                        }
                        app = existing != null ? existing : FirebaseApp.initializeApp(ApplicationLoader.applicationContext, new FirebaseOptions.Builder()
                            .setApplicationId(appId())
                            .setApiKey(BuildConfig.GMAIL_FCM_API_KEY)
                            .setGcmSenderId(BuildConfig.GMAIL_FCM_SENDER_ID)
                            .setProjectId(BuildConfig.GMAIL_FCM_PROJECT_ID)
                            .build(), APP_NAME);
                    }
                }
            }
            return app.get(FirebaseMessaging.class);
        } catch (Throwable e) {
            FileLog.e(e);
            return null;
        }
    }

    /** Subscribes this device to the mailbox's FCM topic (idempotent; cheap to call on every start) */
    public static void subscribe() {
        if (!GmailStore.isConnected() || !GmailStore.isEnabled()) {
            return;
        }
        final String topic = fcmTopic(GmailStore.email());
        if (topic == null || topic.equals(subscribedTopic)) {
            return;
        }
        FirebaseMessaging fm = messaging();
        if (fm == null) {
            return;
        }
        fm.subscribeToTopic(topic).addOnCompleteListener(t -> {
            if (t.isSuccessful()) {
                subscribedTopic = topic;
                GmailStore.setPushState("subscribed");
            } else {
                FileLog.e("gmail push: subscribe failed", t.getException());
                GmailStore.setPushState("FCM: " + (t.getException() == null ? "subscribe failed" : t.getException().getMessage()));
            }
        });
    }

    public static void unsubscribe(String email) {
        String topic = TextUtils.isEmpty(email) ? null : fcmTopic(email);
        FirebaseMessaging fm = topic == null ? null : messaging();
        if (fm != null) {
            fm.unsubscribeFromTopic(topic);
        }
        subscribedTopic = null;
        GmailStore.setWatchTime(0);
    }

    /** Renews users.watch when due; called from a sync that already holds a token. Never throws. */
    static void ensureWatch(String token) {
        if (!isConfigured() || System.currentTimeMillis() - GmailStore.watchTime() < WATCH_EVERY) {
            return;
        }
        try {
            JSONObject r = GmailApi.watch(token, pubsubTopic());
            GmailStore.setWatchTime(System.currentTimeMillis());
            if (subscribedTopic != null) {
                GmailStore.setPushState("on · watch until " + r.optString("expiration", "?"));
            }
        } catch (Throwable e) {
            FileLog.e(e);
            GmailStore.setPushState("watch: " + GmailSync.describe(e));
        }
    }

    /** From GcmPushListenerService: a push from our sender. Returns true when it was ours. */
    public static boolean onMessage(String from) {
        if (from == null || !from.startsWith("/topics/" + TOPIC_PREFIX)) {
            return false;
        }
        ApplicationLoader.postInitApplication();
        GmailSync.sync("push", null);
        return true;
    }
}
