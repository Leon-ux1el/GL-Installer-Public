package com.gl.installer;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.database.Cursor;
import android.graphics.Color;
import android.graphics.Insets;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.InsetDrawable;
import android.graphics.drawable.RippleDrawable;
import android.graphics.drawable.StateListDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.OpenableColumns;
import android.provider.Settings;
import android.text.TextUtils;
import android.text.format.Formatter;
import android.view.Gravity;
import android.view.View;
import android.view.WindowInsets;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

public final class MainActivity extends Activity {
    private static final int PICK = 1, SOURCE = 2;
    private static final int TEXT = 0xffeff5fc;
    private static final int MUTED = 0xff9eacbd;
    private static final int ACCENT = 0xff8fc2ff;
    private Uri selected;
    private String filename;
    private long size = -1;
    private boolean resumeInstall;
    private boolean resumed;
    private TextView selection, fileSize, status;
    private Button choose, install, permissions, cancel;

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        if (saved != null) {
            selected = saved.getParcelable("file");
            filename = saved.getString("name");
            size = saved.getLong("size", -1);
            resumeInstall = saved.getBoolean("continue");
        }
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(Color.BLACK);
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(20), dp(24), dp(20), dp(20));
        scroll.addView(content);
        setContentView(scroll);
        scroll.setOnApplyWindowInsetsListener((view, insets) -> {
            applyInsets(view, insets);
            return insets;
        });
        scroll.requestApplyInsets();

        TextView title = label("GL Installer", 26, TEXT);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        content.addView(title);
        TextView formats = label("APK · APKS · APKM · XAPK · ZIP", 12, MUTED);
        formats.setLetterSpacing(.025f);
        addSection(content, formats, 4);

        LinearLayout fileCard = new LinearLayout(this);
        fileCard.setGravity(Gravity.CENTER_VERTICAL);
        fileCard.setPadding(dp(12), dp(12), dp(12), dp(12));
        fileCard.setBackground(shape(0xff101318, 14, 0xff28313b));
        ImageView icon = new ImageView(this);
        icon.setImageResource(R.drawable.ic_package);
        fileCard.addView(icon, new LinearLayout.LayoutParams(dp(24), dp(24)));

        LinearLayout fileLabels = new LinearLayout(this);
        fileLabels.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams fileParams = new LinearLayout.LayoutParams(0, -2, 1);
        fileParams.setMarginStart(dp(12));
        fileCard.addView(fileLabels, fileParams);
        selection = label("", 14, TEXT);
        selection.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        selection.setMaxLines(3);
        selection.setEllipsize(TextUtils.TruncateAt.END);
        fileLabels.addView(selection);
        fileSize = label("", 12, MUTED);
        addSection(fileLabels, fileSize, 2);
        addSection(content, fileCard, 18);

        LinearLayout actions = new LinearLayout(this);
        Configuration config = getResources().getConfiguration();
        boolean stack = config.fontScale >= 1.35f || config.screenWidthDp < 300;
        actions.setOrientation(stack ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL);
        choose = button(actions, "Выбрать файл", R.drawable.ic_folder, false, this::pick);
        install = button(actions, "Установить", R.drawable.ic_install, true, this::requestInstall);
        if (!stack) {
            LinearLayout.LayoutParams params = (LinearLayout.LayoutParams) install.getLayoutParams();
            params.setMarginStart(dp(8));
            install.setLayoutParams(params);
        }
        addSection(content, actions, 5);

        status = label("", 13, MUTED);
        status.setLineSpacing(dp(3), 1);
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        addSection(content, status, 8);
        permissions = button(content, "Разрешения", 0, false, this::openPermissions);
        permissions.setContentDescription("Разрешения установленного приложения");
        cancel = button(content, "Отменить сеанс", 0, false, () -> InstallJobs.cancel(this));
        TextView credits = label("GANS + LEON", 11, 0xff8291a1);
        credits.setLetterSpacing(.08f);
        addSection(content, credits, 18);
        update();
        if (saved == null) acceptIncoming(getIntent());
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        acceptIncoming(intent);
    }

    @SuppressWarnings("deprecation")
    private void applyInsets(View view, WindowInsets insets) {
        if (Build.VERSION.SDK_INT >= 30) {
            Insets bars = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom);
        } else {
            view.setPadding(insets.getSystemWindowInsetLeft(), insets.getSystemWindowInsetTop(),
                    insets.getSystemWindowInsetRight(), insets.getSystemWindowInsetBottom());
        }
    }

    @Override protected void onStart() {
        super.onStart();
        InstallJobs.observe(this::update);
    }

    @Override protected void onResume() {
        super.onResume();
        resumed = true;
        update();
    }

    @Override protected void onPause() {
        resumed = false;
        super.onPause();
    }

    @Override protected void onStop() {
        InstallJobs.observe(null);
        super.onStop();
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        state.putParcelable("file", selected);
        state.putString("name", filename);
        state.putLong("size", size);
        state.putBoolean("continue", resumeInstall);
    }

    private void pick() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*")
                .addCategory(Intent.CATEGORY_OPENABLE);
        try {
            startActivityForResult(intent, PICK);
        } catch (ActivityNotFoundException error) {
            notice("Системный выбор файлов недоступен.");
        }
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request == SOURCE && resumeInstall) {
            resumeInstall = false;
            if (selected != null && getPackageManager().canRequestPackageInstalls()) {
                InstallJobs.start(this, selected, filename, size);
            }
            return;
        }
        if (request != PICK || result != RESULT_OK || data == null || data.getData() == null) return;
        selectFile(data.getData(), data.getType(), true, data.getFlags());
    }

    // Compatible with GL Files' "Open with" action, Android DocumentsUI and other content providers.
    // No path or storage-wide access is requested: only the granted content:// stream is opened.
    @SuppressWarnings("deprecation")
    private void acceptIncoming(Intent intent) {
        if (intent == null) return;
        String action = intent.getAction();
        if (!Intent.ACTION_VIEW.equals(action) && !Intent.ACTION_INSTALL_PACKAGE.equals(action)
                && !Intent.ACTION_SEND.equals(action)
                && !"com.gl.installer.INSTALL_FILE".equals(action)) return;
        if (InstallJobs.isWriting() || InstallJobs.activeSession(this) >= 0) {
            notice("Сначала заверши текущую установку.");
            return;
        }
        Uri incoming = intent.getData();
        if (incoming == null && Intent.ACTION_SEND.equals(action)) {
            incoming = intent.getParcelableExtra(Intent.EXTRA_STREAM);
        }
        if (incoming == null && intent.getClipData() != null
                && intent.getClipData().getItemCount() == 1) {
            incoming = intent.getClipData().getItemAt(0).getUri();
        }
        if (incoming == null || !"content".equalsIgnoreCase(incoming.getScheme())) {
            notice("Передай файл через системное меню «Открыть с помощью».");
            return;
        }
        selectFile(incoming, intent.getType(), false, intent.getFlags());
    }

    private void selectFile(Uri uri, String requestedMime, boolean persistGrant, int flags) {
        String name = null;
        long length = -1;
        try (Cursor cursor = getContentResolver().query(uri,
                new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE}, null, null, null)) {
            if (cursor != null && cursor.moveToFirst()) {
                name = cursor.getString(0);
                if (!cursor.isNull(1)) length = cursor.getLong(1);
            }
        } catch (RuntimeException ignored) {}
        if (name == null) name = uri.getLastPathSegment();
        String mime = requestedMime;
        if (mime == null) {
            try { mime = getContentResolver().getType(uri); } catch (RuntimeException ignored) {}
        }
        name = PackageSet.nameFromMime(name, mime);
        if (name == null) {
            notice("Выбери APK, APKS, APKM, XAPK или ZIP с установочными APK.");
            return;
        }
        if (persistGrant && (flags & Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION) != 0) {
            try {
                getContentResolver().takePersistableUriPermission(uri,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION);
            } catch (SecurityException ignored) {
                // The short-lived read grant is enough for this operation.
            }
        }
        selected = uri;
        filename = name;
        size = length;
        InstallJobs.state(this).edit().remove("status").remove("installed").apply();
        update();
    }

    private void requestInstall() {
        if (selected == null) return;
        if (getPackageManager().canRequestPackageInstalls()) {
            InstallJobs.start(this, selected, filename, size);
            return;
        }
        new android.app.AlertDialog.Builder(this).setTitle("Разрешение на установку")
                .setMessage("Включи «Разрешить из этого источника» для GL Installer. После возврата откроется подтверждение Android.")
                .setNegativeButton("Отмена", null)
                .setPositiveButton("Настройки", (dialog, which) -> {
                    resumeInstall = true;
                    Intent intent = new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                            Uri.fromParts("package", getPackageName(), null));
                    try {
                        startActivityForResult(intent, SOURCE);
                    } catch (ActivityNotFoundException | SecurityException error) {
                        resumeInstall = false;
                        notice("Системные настройки разрешения недоступны.");
                    }
                }).show();
    }

    private void update() {
        boolean writing = InstallJobs.isWriting();
        boolean active = InstallJobs.activeSession(this) >= 0;
        boolean busy = writing || active;
        choose.setEnabled(!busy);
        install.setEnabled(!busy && selected != null);
        selection.setText(filename == null ? "Файл не выбран" : filename);
        fileSize.setText(filename == null ? "Выбери пакет для установки"
                : size >= 0 ? Formatter.formatShortFileSize(this, size) : "");
        fileSize.setVisibility(fileSize.length() == 0 ? View.GONE : View.VISIBLE);
        String note = InstallJobs.state(this).getString("status", null);
        if (note == null) {
            note = "Android попросит подтвердить установку.";
            if (filename != null && !PackageSet.isApk(filename)) {
                note += "\nБудут установлены APK из одного комплекта. Файлы OBB не копируются.";
            }
        }
        status.setText(note);
        boolean installed = InstallJobs.state(this).getString("installed", null) != null;
        permissions.setVisibility(installed ? View.VISIBLE : View.GONE);
        cancel.setVisibility(active && !writing ? View.VISIBLE : View.GONE);

        Intent confirmation = InstallJobs.confirmation;
        if (resumed && !isFinishing() && confirmation != null) {
            InstallJobs.confirmation = null;
            try {
                startActivity(confirmation);
            } catch (ActivityNotFoundException | SecurityException error) {
                notice("Не удалось открыть системное подтверждение установки.");
            }
        }
    }

    private void openPermissions() {
        String installed = InstallJobs.state(this).getString("installed", null);
        if (installed == null) return;
        Intent settings = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.fromParts("package", installed, null));
        try {
            startActivity(settings);
        } catch (ActivityNotFoundException error) {
            notice("Настройки установленного приложения недоступны.");
        }
    }

    private void notice(String message) {
        new android.app.AlertDialog.Builder(this).setMessage(message)
                .setPositiveButton("OK", null).show();
    }

    private Button button(LinearLayout parent, String title, int icon, boolean primary, Runnable action) {
        Button button = new Button(this);
        button.setText(title);
        button.setAllCaps(false);
        button.setTextSize(13);
        button.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        button.setLetterSpacing(0);
        button.setMinWidth(0);
        button.setMinimumWidth(dp(48));
        button.setMinHeight(dp(48));
        button.setMinimumHeight(dp(48));

        int[] disabled = {-android.R.attr.state_enabled};
        StateListDrawable surfaces = new StateListDrawable();
        surfaces.addState(disabled, shape(0xff101318, 10, 0xff222a34));
        surfaces.addState(new int[0], primary ? shape(ACCENT, 10, 0) : shape(0xff131820, 10, 0xff364458));
        RippleDrawable ripple = new RippleDrawable(ColorStateList.valueOf(primary ? 0x22000000 : 0x338fc2ff),
                surfaces, null);
        // The visible surface is 34 dp at the default text size. The full view receives taps.
        button.setBackground(new InsetDrawable(ripple, 0, dp(7), 0, dp(7)));
        button.setBackgroundTintList(null);
        button.setStateListAnimator(null);
        button.setPaddingRelative(dp(12), dp(12), dp(12), dp(12));
        ColorStateList colors = new ColorStateList(new int[][]{disabled, new int[0]},
                new int[]{0xff8795a6, primary ? 0xff0b1829 : TEXT});
        button.setTextColor(colors);
        if (icon != 0) {
            button.setCompoundDrawablesRelativeWithIntrinsicBounds(icon, 0, 0, 0);
            button.setCompoundDrawablePadding(dp(6));
            button.setCompoundDrawableTintList(colors);
        }
        button.setOnClickListener(view -> action.run());
        parent.addView(button, new LinearLayout.LayoutParams(-2, -2));
        return button;
    }

    private GradientDrawable shape(int color, int radius, int stroke) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(color);
        shape.setCornerRadius(dp(radius));
        if (stroke != 0) shape.setStroke(dp(1), stroke);
        return shape;
    }

    private void addSection(LinearLayout parent, View view, int top) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.topMargin = dp(top);
        parent.addView(view, params);
    }

    private TextView label(String value, int size, int color) {
        TextView label = new TextView(this);
        label.setText(value);
        label.setTextColor(color);
        label.setTextSize(size);
        return label;
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
