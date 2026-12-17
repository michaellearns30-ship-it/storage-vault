package com.buffy.storagevault;

import android.app.Activity;
import android.os.Bundle;
import android.text.method.LinkMovementMethod;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/** Plain help screen, including the two simpler routes Mike can use later. */
public class HelpActivity extends Activity {
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(0xFF0F141A);
        int pad = Math.round(getResources().getDisplayMetrics().density * 18);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(pad, pad, pad, pad);

        TextView heading = new TextView(this);
        heading.setText("Storage Vault help");
        heading.setTextColor(0xFFF2F5F8);
        heading.setTextSize(24);
        heading.setPadding(0, 0, 0, pad / 2);
        box.addView(heading);

        TextView body = new TextView(this);
        body.setText(HELP);
        body.setTextColor(0xFFDDE4EB);
        body.setTextSize(15);
        body.setLineSpacing(6f, 1.15f);
        body.setMovementMethod(LinkMovementMethod.getInstance());
        body.setTextIsSelectable(true);
        box.addView(body, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        scroll.addView(box);
        setContentView(scroll);
    }

    private static final String HELP =
            "SET UP ONCE\n" +
            "1. Tap Pick folder and choose one folder. Storage Vault keeps only that folder's permission.\n" +
            "2. Allow notifications when Android asks.\n" +
            "3. Tap Allow battery unrestricted (or open Settings > Apps > Storage Vault > Battery > Unrestricted, and turn on Auto-launch if your phone has it).\n" +
            "4. Leave the listener on. The notification says \"Listening for Buffy jobs\".\n\n" +
            "TEST IT\n" +
            "Ask Buffy to run storage_info, then storage_save with a short text file, then storage_save_image with an image. The file and image show under Files in your vault. Tap an image to open it.\n\n" +
            "WHAT BUFFY CAN DO\n" +
            "List, read, save text, save an image, delete a file, stat and info. Every job runs only inside the picked folder. Paths with .., a leading /, a backslash, a colon or control characters are rejected. Files over about 1.9 MB cannot move through ntfy.\n\n" +
            "HOW IT TALKS (FOR REFERENCE)\n" +
            "The vault server posts a small JSON job to the phone topic on ntfy.sh. The app answers on the reply topic. Small JSON fits in one ntfy message. File bytes travel as one ntfy attachment, with a chunked fallback with SHA-256 checks. The default topics are set under Connection. Keep topic names private.\n\n" +
            "ROUTE 1 (TASKER) — SIMPLER, NOT BUILT\n" +
            "Tasker already catches ntfy messages from the vault. Later, a Tasker task can write a text file into a folder Tasker is allowed to use, and send a reply message back. Images and outside folders are harder in Tasker.\n\n" +
            "ROUTE 2 (TERMUX) — SIMPLER, NOT BUILT\n" +
            "Termux can run a small script that reads files from shared storage folders it can reach (with termux-setup-storage, usually Download and Documents). It is free and needs no root, but it is a terminal app and needs typing commands.\n\n" +
            "WHY THIS APP\n" +
            "This app uses Android's folder picker, so it gets one folder only and asks for no storage permission. That keeps the boundary in Android itself.\n\n" +
            "PRIVACY\n" +
            "No account, no ads, no analytics. The app talks only to ntfy.sh. Folder contents never go anywhere else.\n";

    @Override
    protected void onStart() {
        super.onStart();
    }
}
