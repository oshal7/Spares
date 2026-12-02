package com.kharcha.app.ui;

import android.os.Handler;
import android.os.Looper;

import java.util.ArrayList;
import java.util.List;

/** Tells open screens that data changed (new SMS, tagged from notification...). */
public final class DataBus {

    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final List<Runnable> LISTENERS = new ArrayList<>();

    private DataBus() {}

    public static void add(Runnable r) {
        synchronized (LISTENERS) {
            if (!LISTENERS.contains(r)) LISTENERS.add(r);
        }
    }

    public static void remove(Runnable r) {
        synchronized (LISTENERS) {
            LISTENERS.remove(r);
        }
    }

    public static void post() {
        MAIN.post(new Runnable() {
            @Override
            public void run() {
                List<Runnable> copy;
                synchronized (LISTENERS) {
                    copy = new ArrayList<>(LISTENERS);
                }
                for (Runnable r : copy) r.run();
            }
        });
    }
}
