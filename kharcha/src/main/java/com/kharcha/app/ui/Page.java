package com.kharcha.app.ui;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

/** One tab of the main screen. */
abstract class Page {

    protected final MainActivity a;
    View root;

    Page(MainActivity a) {
        this.a = a;
    }

    final View view(ViewGroup parent) {
        if (root == null) root = create(LayoutInflater.from(a), parent);
        return root;
    }

    protected abstract View create(LayoutInflater inf, ViewGroup parent);

    abstract void refresh();

    boolean isReady() {
        return root != null;
    }
}
