package com.kharcha.app.notify;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.drawable.Icon;
import android.os.Build;

import com.kharcha.app.R;
import com.kharcha.app.data.Models.Tag;
import com.kharcha.app.data.Models.Group;
import com.kharcha.app.data.Models.Txn;
import com.kharcha.app.data.Repo;
import com.kharcha.app.ui.Money;
import com.kharcha.app.ui.QuickTagActivity;

import java.util.ArrayList;
import java.util.List;

/** "₹25 at Tea Stall — tag it" notification with one-tap tag buttons. */
public final class Notifier {

    // High importance so it pops up with the tag buttons visible, even when other notifications are above it.
    private static final String CHANNEL = "spend_alerts";
    private static final String OLD_CHANNEL = "spends";

    private Notifier() {}

    public static int notificationId(long txnId) {
        return (int) (1000 + txnId);
    }

    public static void cancel(Context ctx, long txnId) {
        NotificationManager nm = ctx.getSystemService(NotificationManager.class);
        if (nm != null) nm.cancel(notificationId(txnId));
    }

    private static void ensureChannel(NotificationManager nm) {
        if (nm.getNotificationChannel(OLD_CHANNEL) != null) nm.deleteNotificationChannel(OLD_CHANNEL);
        if (nm.getNotificationChannel(CHANNEL) == null) {
            NotificationChannel ch = new NotificationChannel(CHANNEL, "New spends", NotificationManager.IMPORTANCE_HIGH);
            ch.setDescription("Tag a spend right after you pay");
            ch.setShowBadge(true);
            nm.createNotificationChannel(ch);
        }
    }

    public static void promptTag(Context ctx, Txn t) {
        if (Build.VERSION.SDK_INT >= 33
            && ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            return;
        }
        NotificationManager nm = ctx.getSystemService(NotificationManager.class);
        if (nm == null) return;
        ensureChannel(nm);

        Repo repo = Repo.get(ctx);
        List<Tag> picks = suggestions(repo, t, 2);

        String title = Money.fmt(t.amount) + " spent \u00b7 " + (t.merchant == null ? "Unknown" : t.merchant);
        String text = "Tap a tag, or open for more";
        if (t.tagId > 0) {
            Tag current = repo.tag(t.tagId);
            if (current != null) text = "Tagged " + current.label() + " like last time \u00b7 tap to change";
        }
        List<Group> groups = repo.groupsFor(t);
        if (!groups.isEmpty()) text = "In " + groups.get(0).name + " \u00b7 " + text;

        PendingIntent open = QuickTagActivity.pending(ctx, t.id, false);
        Notification.Builder b = new Notification.Builder(ctx, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(open)
            .setAutoCancel(true)
            .setWhen(t.ts)
            .setShowWhen(true);

        Icon icon = Icon.createWithResource(ctx, R.drawable.ic_stat);
        for (int i = 0; i < picks.size(); i++) {
            Tag tag = picks.get(i);
            Intent act = new Intent(ctx, TagActionReceiver.class);
            act.putExtra(TagActionReceiver.EXTRA_TXN, t.id);
            act.putExtra(TagActionReceiver.EXTRA_TAG, tag.id);
            PendingIntent pi = PendingIntent.getBroadcast(ctx, (int) (t.id * 10 + i), act,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            b.addAction(new Notification.Action.Builder(icon, tag.label(), pi).build());
        }
        b.addAction(new Notification.Action.Builder(icon, "More…", open).build());

        // On the lock screen show only "New spend", not the amount or shop
        Notification publicVersion = new Notification.Builder(ctx, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle("New spend")
            .setContentText("Unlock to tag it")
            .build();
        b.setVisibility(Notification.VISIBILITY_PRIVATE).setPublicVersion(publicVersion);

        nm.notify(notificationId(t.id), b.build());
    }

    /** Last tag used at this shop first (unless it's already applied), then the most used tags. */
    public static List<Tag> suggestions(Repo repo, Txn t, int max) {
        List<Tag> all = repo.tags();
        List<Tag> out = new ArrayList<>();
        long remembered = repo.lastTagForMerchant(t.merchant);
        if (remembered > 0 && remembered != t.tagId) {
            for (Tag tag : all) {
                if (tag.id == remembered) {
                    out.add(tag);
                    break;
                }
            }
        }
        for (Tag tag : all) {
            if (out.size() >= max) break;
            if (tag.id != remembered && tag.id != t.tagId) out.add(tag);
        }
        return out;
    }
}
