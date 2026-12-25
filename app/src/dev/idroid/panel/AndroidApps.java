// SPDX-License-Identifier: GPL-3.0-or-later

package dev.idroid.panel;

import android.app.Activity;
import android.app.ActivityOptions;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.drawable.AdaptiveIconDrawable;
import android.graphics.drawable.Drawable;
import android.os.FileObserver;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.util.Log;
import android.widget.ArrayAdapter;
import android.widget.ListView;
import android.widget.Toast;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * Android apps on iOS's Home Screen. Each is a small iOS app with the Android app's name and
 * icon (tools/androidapp), installed as an IPA is. Opened, it writes a file named after the
 * package into /private/var/mobile/Media/iDroidOpen, and the panel, while it is on screen,
 * opens that package. Only packages the user added here are opened.
 */
final class AndroidApps extends FileObserver {
    private static final String TAG = "iDroid", PREFS = "android-apps", ADDED = "added";
    private static final String PROGRAM = "assets/androidapp/";

    private final Activity activity;
    private final File dir;

    private AndroidApps(Activity activity, File dir) {
        super(dir.getPath(), CLOSE_WRITE);
        this.activity = activity;
        this.dir = dir;
    }

    /** Watches for icons opened in iOS until stopWatching(); null where there is no iOS. */
    static AndroidApps watch(Activity activity) {
        Device device = Device.current(activity);
        File media = new File(device.home(activity), "root/private/var/mobile/Media");
        if (!device.installed(activity) || !media.isDirectory()) return null;
        File dir = new File(media, "iDroidOpen");
        if (!dir.isDirectory() && !dir.mkdir()) return null;
        AndroidApps watcher = new AndroidApps(activity, dir);
        watcher.startWatching();
        return watcher;
    }

    @Override
    public void onEvent(int event, String name) {
        if (name == null) return;
        new File(dir, name).delete();
        activity.runOnUiThread(() -> open(name));
    }

    private void open(String name) {
        if (activity.isFinishing() || activity.isDestroyed() || !added(activity).contains(name)) return;
        Intent intent = activity.getPackageManager().getLaunchIntentForPackage(name);
        if (intent == null) {
            Toast.makeText(activity, R.string.android_apps_missing, Toast.LENGTH_SHORT).show();
            return;
        }
        try {
            activity.startActivity(intent, ActivityOptions.makeCustomAnimation(
                    activity, android.R.anim.fade_in, android.R.anim.fade_out).toBundle());
        } catch (RuntimeException e) {
            Log.w(TAG, "cannot open " + name, e);
        }
    }

    private static Set<String> added(Context c) {
        SharedPreferences p = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        return new HashSet<>(p.getStringSet(ADDED, Collections.emptySet()));
    }

    /** The Android apps that can be added; those added already are marked and can be added again. */
    static void choose(Activity activity) {
        PackageManager pm = activity.getPackageManager();
        Set<String> have = added(activity);
        TreeMap<String, String> found = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        for (ResolveInfo r : pm.queryIntentActivities(
                new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)) {
            String name = r.activityInfo.packageName;
            if (name.equals(activity.getPackageName()) || found.containsValue(name)) continue;
            String label = r.activityInfo.applicationInfo.loadLabel(pm).toString();
            found.put(found.containsKey(label) ? label + " (" + name + ")" : label, name);
        }
        List<String> labels = new ArrayList<>(found.keySet()), shown = new ArrayList<>();
        for (String label : labels) shown.add(have.contains(found.get(label)) ? "✓ " + label : label);
        ListView list = new ListView(activity);
        list.setAdapter(new ArrayAdapter<>(activity, android.R.layout.simple_list_item_multiple_choice, shown));
        list.setChoiceMode(ListView.CHOICE_MODE_MULTIPLE);
        new android.app.AlertDialog.Builder(activity)
                .setTitle(R.string.android_apps)
                .setView(list)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.android_apps_add, (d, w) -> {
                    TreeMap<String, String> picked = new TreeMap<>();
                    for (int i = 0; i < labels.size(); ++i)
                        if (list.isItemChecked(i)) picked.put(found.get(labels.get(i)), labels.get(i));
                    if (!picked.isEmpty()) add(activity, picked);
                }).show();
    }

    private static void add(Activity activity, Map<String, String> picked) {
        Context c = activity.getApplicationContext();
        File home = Device.current(activity).home(activity);
        Toast.makeText(c, c.getString(R.string.android_apps_adding, picked.size()), Toast.LENGTH_LONG).show();
        Installer.enqueue(() -> {
            if (!new File(home, "root/sbin/launchd").exists()) return;
            File inbox = new InstallJobs(home).inbox;
            Set<String> have = added(c);
            boolean failed = false;
            for (Map.Entry<String, String> app : picked.entrySet()) {
                File entry = new File(inbox, InstallJobs.newId()), stage = new File(entry + ".part");
                try {
                    write(c, app.getKey(), app.getValue(), new File(stage, "Payload/App.app"));
                    if (!stage.renameTo(entry)) throw new IOException("Cannot publish " + app.getKey());
                    have.add(app.getKey());
                } catch (IOException | RuntimeException | PackageManager.NameNotFoundException e) {
                    Log.w(TAG, "cannot add " + app.getKey(), e);
                    InstallJobs.deletePart(stage);
                    failed = true;
                }
            }
            c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putStringSet(ADDED, have).apply();
            Installer.wake(new File(inbox, ".wake"));
            if (failed) new Handler(Looper.getMainLooper()).post(
                    () -> Toast.makeText(c, R.string.android_apps_failed, Toast.LENGTH_LONG).show());
        });
    }

    private static void write(Context c, String name, String label, File app)
            throws IOException, PackageManager.NameNotFoundException {
        if (!app.mkdirs()) throw new IOException("Cannot create " + app);
        if (GuestFiles.copy(c, PROGRAM, app) != 1 || !new File(app, "AndroidApp").renameTo(new File(app, name)))
            throw new IOException("This build has no program for Android apps");
        Drawable icon = c.getPackageManager().getApplicationIcon(name);
        icon(icon, 120, new File(app, "AppIcon60x60@2x.png"));
        icon(icon, 180, new File(app, "AppIcon60x60@3x.png"));
        icon(icon, 152, new File(app, "AppIcon76x76@2x~ipad.png"));
        try (OutputStream out = new FileOutputStream(new File(app, "Info.plist"))) {
            out.write(plist(name, label).getBytes(StandardCharsets.UTF_8));
        }
    }

    /** A full square: iOS rounds the corners itself. */
    private static void icon(Drawable icon, int size, File to) throws IOException {
        Bitmap bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        canvas.drawColor(Color.WHITE);
        if (icon instanceof AdaptiveIconDrawable) {
            // The layers are 108 dp, of which a mask shows the middle 72.
            int over = size / 4;
            AdaptiveIconDrawable layers = (AdaptiveIconDrawable) icon;
            for (Drawable layer : new Drawable[]{layers.getBackground(), layers.getForeground()}) {
                if (layer == null) continue;
                layer.setBounds(-over, -over, size + over, size + over);
                layer.draw(canvas);
            }
        } else {
            int in = size / 10;
            icon.setBounds(in, in, size - in, size - in);
            icon.draw(canvas);
        }
        try (OutputStream out = new FileOutputStream(to)) {
            if (!bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)) throw new IOException("Cannot write " + to);
        }
        bitmap.recycle();
    }

    private static String plist(String name, String label) {
        String icons = "<dict><key>CFBundlePrimaryIcon</key><dict><key>CFBundleIconFiles</key><array>"
                + "<string>AppIcon60x60</string><string>AppIcon76x76</string></array></dict></dict>";
        String text = TextUtils.htmlEncode(label);
        return "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<plist version=\"1.0\"><dict>"
                + "<key>CFBundleIdentifier</key><string>dev.idroid.android." + name.replace('_', '-') + "</string>"
                + "<key>CFBundleExecutable</key><string>" + name + "</string>"
                + "<key>CFBundleName</key><string>" + text + "</string>"
                + "<key>CFBundleDisplayName</key><string>" + text + "</string>"
                + "<key>CFBundlePackageType</key><string>APPL</string>"
                + "<key>CFBundleVersion</key><string>1</string>"
                + "<key>CFBundleShortVersionString</key><string>1.0</string>"
                + "<key>CFBundleSupportedPlatforms</key><array><string>iPhoneOS</string></array>"
                + "<key>UIDeviceFamily</key><array><integer>1</integer><integer>2</integer></array>"
                + "<key>MinimumOSVersion</key><string>16.0</string>"
                + "<key>LSRequiresIPhoneOS</key><true/><key>UILaunchScreen</key><dict/>"
                + "<key>CFBundleIcons</key>" + icons + "<key>CFBundleIcons~ipad</key>" + icons
                + "</dict></plist>\n";
    }
}
