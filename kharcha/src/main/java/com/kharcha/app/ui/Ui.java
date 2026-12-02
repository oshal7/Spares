package com.kharcha.app.ui;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.DatePickerDialog;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.util.Log;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Toast;

import java.util.Calendar;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Background work + small dialog helpers. */
public final class Ui {

    private static final ExecutorService BG = Executors.newSingleThreadExecutor();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    public interface Load<T> {
        T load();
    }

    public interface Bind<T> {
        void bind(T value);
    }

    public interface TextResult {
        void done(String text);
    }

    private Ui() {}

    /** Runs load() off the main thread, then bind() on it (skipped if the activity is gone). */
    public static <T> void async(final Activity owner, final Load<T> load, final Bind<T> bind) {
        BG.execute(new Runnable() {
            @Override
            public void run() {
                T value = null;
                boolean ok = true;
                try {
                    value = load.load();
                } catch (Throwable t) {
                    ok = false;
                    Log.e("KharchaUi", "load failed", t);
                }
                if (!ok) return;
                final T result = value;
                MAIN.post(new Runnable() {
                    @Override
                    public void run() {
                        if (owner != null && (owner.isFinishing() || owner.isDestroyed())) return;
                        if (bind != null) bind.bind(result);
                    }
                });
            }
        });
    }

    /** e.g. "v1.1.0 (build 12)" */
    public static String version(Context ctx) {
        try {
            return "v" + ctx.getPackageManager().getPackageInfo(ctx.getPackageName(), 0).versionName;
        } catch (Exception e) {
            return "";
        }
    }

    public static int dp(Context ctx, float v) {
        return Math.round(v * ctx.getResources().getDisplayMetrics().density);
    }

    public static void toast(Context ctx, String msg) {
        Toast.makeText(ctx, msg, Toast.LENGTH_SHORT).show();
    }

    public static EditText input(Context ctx, String hint, String value, boolean number) {
        EditText e = new EditText(ctx);
        e.setHint(hint);
        e.setSingleLine(true);
        if (value != null) {
            e.setText(value);
            e.setSelection(value.length());
        }
        e.setInputType(number
            ? InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL
            : InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS);
        return e;
    }

    /** A dialog with one text field. */
    public static void askText(Context ctx, String title, String hint, String value, final TextResult result) {
        final EditText e = input(ctx, hint, value, false);
        LinearLayout box = new LinearLayout(ctx);
        int pad = dp(ctx, 20);
        box.setPadding(pad, dp(ctx, 8), pad, 0);
        box.addView(e, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        new AlertDialog.Builder(ctx)
            .setTitle(title)
            .setView(box)
            .setPositiveButton("Save", (d, w) -> {
                String s = e.getText().toString().trim();
                if (!s.isEmpty()) result.done(s);
            })
            .setNegativeButton("Cancel", null)
            .show();
    }

    /** Date picker. Returns noon of the chosen day (so dayStart/dayEnd land on the right date). */
    public static void pickDate(Context ctx, long initial, final Bind<Long> picked) {
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(initial);
        new DatePickerDialog(ctx, (view, year, month, day) -> {
            Calendar out = Calendar.getInstance();
            out.set(year, month, day, 12, 0, 0);
            out.set(Calendar.MILLISECOND, 0);
            picked.bind(out.getTimeInMillis());
        }, c.get(Calendar.YEAR), c.get(Calendar.MONTH), c.get(Calendar.DAY_OF_MONTH)).show();
    }

    public static void confirm(Context ctx, String title, String message, String yes, final Runnable onYes) {
        new AlertDialog.Builder(ctx)
            .setTitle(title)
            .setMessage(message)
            .setPositiveButton(yes, (d, w) -> onYes.run())
            .setNegativeButton("Cancel", null)
            .show();
    }
}
