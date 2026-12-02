package com.kharcha.app.ui;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.TextView;

import com.kharcha.app.R;
import com.kharcha.app.sms.InboxScanner;

import java.util.ArrayList;
import java.util.List;

public class MainActivity extends Activity {

    private static final int REQ_PERMS = 7;

    long monthStart;

    private Page[] pages;
    private SpendsPage spends;
    private TextView[] tabs;
    private int current = -1;
    private FrameLayout container;
    private boolean syncing;

    private final Runnable onData = new Runnable() {
        @Override
        public void run() {
            refreshCurrent();
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);
        monthStart = Dates.monthStart(System.currentTimeMillis());
        container = findViewById(R.id.pages);

        spends = new SpendsPage(this);
        pages = new Page[]{spends, new GroupsPage(this), new FlowPage(this), new TagsPage(this)};
        tabs = new TextView[]{
            findViewById(R.id.tab_spends),
            findViewById(R.id.tab_groups),
            findViewById(R.id.tab_flow),
            findViewById(R.id.tab_tags)
        };
        for (int i = 0; i < tabs.length; i++) {
            final int idx = i;
            tabs[i].setOnClickListener(v -> show(idx));
        }
        show(0);

        if (!hasSms()) {
            askSmsPermission();
        } else {
            askNotificationsOnce();
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        DataBus.add(onData);
        refreshCurrent();
        if (hasSms()) syncInbox(false);
    }

    @Override
    protected void onPause() {
        super.onPause();
        DataBus.remove(onData);
    }

    @Override
    public void onBackPressed() {
        if (spends != null && spends.isSelecting()) {
            spends.clearSelection();
        } else if (current > 0) {
            show(0);
        } else {
            super.onBackPressed();
        }
    }

    private void show(int i) {
        if (i != 0 && spends != null && spends.isSelecting()) spends.clearSelection();
        if (i == current) {
            pages[i].refresh();
            return;
        }
        current = i;
        for (int j = 0; j < pages.length; j++) {
            if (j == i) {
                View pv = pages[j].view(container);
                if (pv.getParent() == null) container.addView(pv);
                pv.setVisibility(View.VISIBLE);
            } else if (pages[j].root != null) {
                pages[j].root.setVisibility(View.GONE);
            }
            tabs[j].setSelected(j == i);
        }
        pages[i].refresh();
    }

    void refreshCurrent() {
        if (current >= 0) pages[current].refresh();
    }

    void shiftMonth(int n) {
        monthStart = Dates.addMonths(monthStart, n);
        refreshCurrent();
    }

    boolean hasSms() {
        return checkSelfPermission(Manifest.permission.READ_SMS) == PackageManager.PERMISSION_GRANTED
            && checkSelfPermission(Manifest.permission.RECEIVE_SMS) == PackageManager.PERMISSION_GRANTED;
    }

    String syncLabel() {
        long last = InboxScanner.lastScan(this);
        if (!hasSms()) return "SMS access needed";
        if (last == 0) return "Not synced yet";
        return "Synced " + Dates.shortWhen(last).toLowerCase() + "  ·  live on new SMS";
    }

    void askSmsPermission() {
        new AlertDialog.Builder(this)
            .setTitle("Read bank SMS?")
            .setMessage("Kharcha reads bank, card and UPI SMS on this phone to log what you spend and receive. "
                + "Everything stays on your phone.\n\nIt also asks to show a notification after each spend so you can tag it in one tap.")
            .setPositiveButton("Allow", (d, w) -> requestPerms())
            .setNegativeButton("Not now", null)
            .show();
    }

    private void requestPerms() {
        List<String> perms = new ArrayList<>();
        perms.add(Manifest.permission.RECEIVE_SMS);
        perms.add(Manifest.permission.READ_SMS);
        if (Build.VERSION.SDK_INT >= 33) perms.add(Manifest.permission.POST_NOTIFICATIONS);
        requestPermissions(perms.toArray(new String[0]), REQ_PERMS);
    }

    private void askNotificationsOnce() {
        if (Build.VERSION.SDK_INT < 33) return;
        if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) return;
        SharedPreferences p = getSharedPreferences("kharcha", MODE_PRIVATE);
        if (p.getBoolean("asked_notif", false)) return;
        p.edit().putBoolean("asked_notif", true).apply();
        requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, REQ_PERMS + 1);
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_PERMS && hasSms()) syncInbox(true);
        refreshCurrent();
    }

    /** Reads the SMS inbox for anything not saved yet. */
    void syncInbox(final boolean manual) {
        if (!hasSms()) {
            if (manual) askSmsPermission();
            return;
        }
        if (syncing) return;
        syncing = true;
        if (manual) Ui.toast(this, InboxScanner.lastScan(this) == 0 ? "Reading the last 90 days of SMS…" : "Checking SMS…");
        Ui.async(this, () -> InboxScanner.scanRecent(this), n -> {
            syncing = false;
            if (manual) Ui.toast(this, n == 0 ? "Up to date" : "Found " + n + " new");
            refreshCurrent();
        });
    }
}
