package com.gl.installer;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInstaller;

public final class InstallReceiver extends BroadcastReceiver {
    static final String ACTION = "com.gl.installer.INSTALL_STATUS";

    @Override public void onReceive(Context context, Intent intent) {
        if (!ACTION.equals(intent.getAction())) return;
        int id = InstallJobs.activeSession(context);
        if (id < 0 || id != intent.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, -1)) return;
        int status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE);
        SharedPreferences state = InstallJobs.state(context);
        if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            InstallJobs.confirmation = intent.getParcelableExtra(Intent.EXTRA_INTENT);
            state.edit().putString("status", "Ожидается подтверждение Android.").apply();
        } else {
            InstallJobs.confirmation = null;
            SharedPreferences.Editor result = state.edit().remove("session").remove("obb");
            if (status == PackageInstaller.STATUS_SUCCESS) {
                String message = "Приложение установлено.";
                if (state.getBoolean("obb", false)) message += "\nФайлы OBB из комплекта не копировались.";
                result.putString("status", message)
                        .putString("installed", intent.getStringExtra(PackageInstaller.EXTRA_PACKAGE_NAME));
            } else {
                String detail = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE);
                String message = messageForStatus(status);
                if (detail != null && !detail.isEmpty()) message += "\n" + detail;
                result.putString("status", message).remove("installed");
            }
            result.apply();
        }
        InstallJobs.changed();
    }

    private static String messageForStatus(int status) {
        switch (status) {
            case PackageInstaller.STATUS_FAILURE_ABORTED: return "Установка отменена.";
            case PackageInstaller.STATUS_FAILURE_BLOCKED: return "Установка заблокирована системой или политикой устройства.";
            case PackageInstaller.STATUS_FAILURE_CONFLICT: return "Конфликт с уже установленным приложением. Проверь подпись APK.";
            case PackageInstaller.STATUS_FAILURE_INCOMPATIBLE: return "APK несовместим с этим устройством или Android.";
            case PackageInstaller.STATUS_FAILURE_INVALID: return "Некорректный или повреждённый установочный пакет.";
            case PackageInstaller.STATUS_FAILURE_STORAGE: return "Недостаточно свободного места для установки.";
            default: return "Android отклонил установку.";
        }
    }
}
