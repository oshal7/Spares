package com.kharcha.app;

import android.app.Activity;
import android.app.Application;
import android.os.Bundle;

import com.kharcha.app.ui.Privacy;

/** Notices when the whole app goes to the background, so amounts can hide again. */
public class KharchaApp extends Application {

    private int started;

    @Override
    public void onCreate() {
        super.onCreate();
        registerActivityLifecycleCallbacks(new ActivityLifecycleCallbacks() {
            @Override
            public void onActivityStarted(Activity a) {
                started++;
            }

            @Override
            public void onActivityStopped(Activity a) {
                started--;
                if (started <= 0) {
                    started = 0;
                    Privacy.appLeft(a);
                }
            }

            @Override
            public void onActivityCreated(Activity a, Bundle b) {}

            @Override
            public void onActivityResumed(Activity a) {}

            @Override
            public void onActivityPaused(Activity a) {}

            @Override
            public void onActivitySaveInstanceState(Activity a, Bundle b) {}

            @Override
            public void onActivityDestroyed(Activity a) {}
        });
    }
}
