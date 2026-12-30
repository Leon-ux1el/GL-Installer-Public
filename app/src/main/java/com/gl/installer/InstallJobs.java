package com.gl.installer;

import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInstaller;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import java.io.*;
import java.nio.file.Files;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

final class InstallJobs {
    private static final Executor WORKER = Executors.newSingleThreadExecutor();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final String STATE = "install_state";
    private static volatile boolean writing;
    private static Runnable listener;
    static Intent confirmation;

    private InstallJobs() {}

    static SharedPreferences state(Context context) {
        return context.getSharedPreferences(STATE, Context.MODE_PRIVATE);
    }

    static void observe(Runnable callback) {
        listener = callback;
    }

    static void changed() {
        if (listener != null) listener.run();
    }

    static boolean isWriting() {
        return writing;
    }

    static int activeSession(Context context) {
        return state(context).getInt("session", -1);
    }

    static void start(Context context, Uri file, String name, long size) {
        Context app = context.getApplicationContext();
        if (writing || activeSession(app) >= 0) return;
        writing = true;
        state(app).edit().putString("status", "Подготовка установки…").remove("installed").apply();
        changed();
        WORKER.execute(() -> prepare(app, file, name, size));
    }

    private static void prepare(Context app, Uri file, String name, long size) {
        File archive = null;
        PackageInstaller installer = app.getPackageManager().getPackageInstaller();
        int id = -1;
        boolean committed = false;
        try {
            if (!app.getPackageManager().canRequestPackageInstalls()) {
                throw new IOException("Для GL Installer нужно разрешить установку из этого источника.");
            }
            if (PackageSet.isApk(name)) {
                id = create(installer, size);
                remember(app, id, false);
                try (PackageInstaller.Session session = installer.openSession(id);
                     InputStream in = open(app, file)) {
                    write(session, "base.apk", in, size);
                    commit(app, session, id);
                    committed = true;
                }
            } else {
                archive = File.createTempFile("package-set-", ".zip", app.getCacheDir());
                try (InputStream in = open(app, file); OutputStream out = new FileOutputStream(archive)) {
                    copy(in, out, PackageSet.MAX_BYTES);
                }
                try (ZipFile zip = new ZipFile(archive)) {
                    PackageSet plan = PackageSet.read(zip, Build.SUPPORTED_ABIS);
                    id = create(installer, plan.bytes);
                    remember(app, id, plan.hasObb);
                    try (PackageInstaller.Session session = installer.openSession(id)) {
                        int index = 0;
                        for (ZipEntry apk : plan.apks) {
                            String nameInSession = index == 0 ? "base.apk" : "split_" + index + ".apk";
                            try (InputStream in = zip.getInputStream(apk)) {
                                write(session, nameInSession, in, apk.getSize());
                            }
                            index++;
                        }
                        commit(app, session, id);
                        committed = true;
                    }
                }
            }
        } catch (Exception error) {
            if (!committed) {
                abandon(installer, id);
                String detail = error.getLocalizedMessage();
                state(app).edit().remove("session").remove("obb")
                        .putString("status", "Установка не началась.\n" +
                                (detail == null ? error.getClass().getSimpleName() : detail)).commit();
            }
        } finally {
            if (archive != null) {
                try { Files.deleteIfExists(archive.toPath()); } catch (IOException ignored) {}
            }
            MAIN.post(() -> {
                writing = false;
                changed();
            });
        }
    }

    private static InputStream open(Context context, Uri uri) throws IOException {
        InputStream input = context.getContentResolver().openInputStream(uri);
        if (input == null) throw new IOException("Выбранный файл недоступен.");
        return input;
    }

    private static int create(PackageInstaller installer, long size) throws IOException {
        if (size == 0 || size > PackageSet.MAX_BYTES) throw new IOException("Пустой или слишком большой APK.");
        PackageInstaller.SessionParams params = new PackageInstaller.SessionParams(
                PackageInstaller.SessionParams.MODE_FULL_INSTALL);
        if (size > 0) params.setSize(size);
        if (Build.VERSION.SDK_INT >= 33) {
            params.setPackageSource(PackageInstaller.PACKAGE_SOURCE_LOCAL_FILE);
        }
        if (Build.VERSION.SDK_INT >= 31) params.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_REQUIRED);
        return installer.createSession(params);
    }

    private static void remember(Context app, int id, boolean hasObb) throws IOException {
        if (!state(app).edit().putInt("session", id).putBoolean("obb", hasObb).commit()) {
            throw new IOException("Не удалось сохранить состояние установки.");
        }
    }

    private static void write(PackageInstaller.Session session, String filename, InputStream in,
                              long size) throws IOException {
        try (OutputStream out = session.openWrite(filename, 0, size)) {
            long count = copy(in, out, size > 0 ? size : PackageSet.MAX_BYTES);
            if (count == 0 || (size > 0 && count != size)) {
                throw new IOException("APK пуст или его размер изменился при чтении.");
            }
            session.fsync(out);
        }
    }

    private static long copy(InputStream in, OutputStream out, long limit) throws IOException {
        byte[] buffer = new byte[128 * 1024];
        long total = 0;
        for (int count; (count = in.read(buffer)) != -1;) {
            if (count > limit - total) throw new IOException("Превышен допустимый размер данных.");
            out.write(buffer, 0, count);
            total += count;
        }
        return total;
    }

    private static void commit(Context app, PackageInstaller.Session session, int id) {
        Intent callback = new Intent(app, InstallReceiver.class).setAction(InstallReceiver.ACTION);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= 31) flags |= PendingIntent.FLAG_MUTABLE;
        session.commit(PendingIntent.getBroadcast(app, id, callback, flags).getIntentSender());
    }

    static void cancel(Context context) {
        if (writing) return;
        int id = activeSession(context);
        if (id < 0) return;
        abandon(context.getPackageManager().getPackageInstaller(), id);
        confirmation = null;
        state(context).edit().remove("session").remove("obb")
                .putString("status", "Сеанс установки закрыт.").apply();
        changed();
    }

    private static void abandon(PackageInstaller installer, int id) {
        if (id < 0) return;
        try { installer.abandonSession(id); } catch (IllegalArgumentException | SecurityException ignored) {}
    }
}
