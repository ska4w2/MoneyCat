package io.github.localledger.ui;

import android.os.Bundle;

import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;

/** 手动记账入口；表单由 TransactionEditActivity 复用，避免两套校验。 */
public final class ManualEntryActivity extends AppCompatActivity {
    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        startActivity(TransactionEditActivity.manualIntent(this));
        finish();
    }
}
