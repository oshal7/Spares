package com.kharcha.app.ui;

import android.app.Activity;
import android.app.AlertDialog;

import com.kharcha.app.data.Models.Group;
import com.kharcha.app.data.Models.Tag;
import com.kharcha.app.data.Repo;

import java.util.List;

/** Small "choose one" dialogs shared by several screens. */
final class Pickers {

    interface Picked {
        void picked(long id);
    }

    private Pickers() {}

    /** All tags plus "New tag…". */
    static void tag(final Activity a, final String title, final Picked done) {
        Ui.async(a, () -> Repo.get(a).tags(), tags -> {
            final List<Tag> list = tags;
            String[] names = new String[list.size() + 1];
            for (int i = 0; i < list.size(); i++) names[i] = list.get(i).label();
            names[list.size()] = "+ New tag…";
            new AlertDialog.Builder(a)
                .setTitle(title)
                .setItems(names, (d, which) -> {
                    if (which < list.size()) {
                        done.picked(list.get(which).id);
                    } else {
                        Ui.askText(a, "New tag", "e.g. Petrol, Chai, Gym", null, name ->
                            Ui.async(a, () -> Repo.get(a).addTag(name, ""), done::picked));
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
        });
    }

    /** All groups plus "New group…" (starts a hand-picked group). */
    static void group(final Activity a, final String title, final Picked done) {
        Ui.async(a, () -> Repo.get(a).groups(), groups -> {
            final List<Group> list = groups;
            String[] names = new String[list.size() + 1];
            for (int i = 0; i < list.size(); i++) names[i] = list.get(i).name;
            names[list.size()] = "+ New group…";
            new AlertDialog.Builder(a)
                .setTitle(title)
                .setItems(names, (d, which) -> {
                    if (which < list.size()) {
                        done.picked(list.get(which).id);
                    } else {
                        Ui.askText(a, "New group", "e.g. Gokarna, Office chai", null, name ->
                            Ui.async(a, () -> {
                                Group g = new Group();
                                g.name = name;
                                g.useDates = false;
                                return Repo.get(a).saveGroup(g);
                            }, done::picked));
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
        });
    }
}
