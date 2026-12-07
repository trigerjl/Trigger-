package com.triger.poc;

import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;

/** Единый диалог для fail-closed сценария недоступного Keystore. */
public final class SecureStorageDialog {
    private SecureStorageDialog() {
    }

    public static void showAndFinish(AppCompatActivity activity) {
        if (activity == null || activity.isFinishing()) {
            return;
        }
        new AlertDialog.Builder(activity)
                .setMessage(R.string.error_secure_storage_unavailable)
                .setCancelable(false)
                .setPositiveButton(android.R.string.ok,
                        (dialog, which) -> activity.finish())
                .show();
    }
}
