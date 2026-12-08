package com.example.fitnexus.ui.common;

import android.content.Context;
import android.text.InputType;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import com.example.fitnexus.R;
import com.example.fitnexus.data.Result;
import com.example.fitnexus.viewmodel.FitnexusViewModel;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.progressindicator.CircularProgressIndicator;

public final class UiStateHelper {

    private UiStateHelper() {}

    public static void showLoading(@NonNull View overlayRoot, @Nullable View contentView) {
        overlayRoot.setVisibility(View.VISIBLE);
        if (contentView != null) {
            contentView.setVisibility(View.GONE);
        }
        CircularProgressIndicator progress = overlayRoot.findViewById(R.id.stateProgress);
        TextView badge = overlayRoot.findViewById(R.id.stateBadge);
        TextView title = overlayRoot.findViewById(R.id.stateTitle);
        TextView message = overlayRoot.findViewById(R.id.stateMessage);
        View actions = overlayRoot.findViewById(R.id.stateActions);

        progress.setVisibility(View.VISIBLE);
        badge.setVisibility(View.GONE);
        title.setText(R.string.state_loading);
        message.setVisibility(View.GONE);
        actions.setVisibility(View.GONE);
    }

    public static void showError(
            @NonNull View overlayRoot,
            @Nullable View contentView,
            @NonNull Result.ErrorType errorType,
            @Nullable String errorCode,
            @Nullable String errorMessage,
            @NonNull Runnable onRetry,
            @Nullable Runnable onConfigureServer) {
        overlayRoot.setVisibility(View.VISIBLE);
        if (contentView != null) {
            contentView.setVisibility(View.GONE);
        }
        CircularProgressIndicator progress = overlayRoot.findViewById(R.id.stateProgress);
        TextView badge = overlayRoot.findViewById(R.id.stateBadge);
        TextView title = overlayRoot.findViewById(R.id.stateTitle);
        TextView message = overlayRoot.findViewById(R.id.stateMessage);
        View actions = overlayRoot.findViewById(R.id.stateActions);
        MaterialButton retryBtn = overlayRoot.findViewById(R.id.btnStateRetry);
        MaterialButton serverBtn = overlayRoot.findViewById(R.id.btnStateServerUrl);

        progress.setVisibility(View.GONE);
        badge.setVisibility(View.VISIBLE);
        boolean offline = errorType == Result.ErrorType.OFFLINE;
        badge.setText(offline ? "OFFLINE" : (errorCode != null ? errorCode : "ERROR"));
        badge.setTextColor(ContextCompat.getColor(overlayRoot.getContext(),
                offline ? R.color.status_warning : R.color.status_error));
        title.setText(offline ? R.string.state_offline_title : R.string.state_error_title);

        message.setVisibility(View.VISIBLE);
        message.setText(errorMessage != null && !errorMessage.isEmpty()
                ? errorMessage
                : "Please check backend connectivity and try again.");

        actions.setVisibility(View.VISIBLE);
        retryBtn.setOnClickListener(v -> onRetry.run());
        if (offline && onConfigureServer != null) {
            serverBtn.setVisibility(View.VISIBLE);
            serverBtn.setOnClickListener(v -> onConfigureServer.run());
        } else {
            serverBtn.setVisibility(View.GONE);
        }
    }

    public static void showEmpty(
            @NonNull View overlayRoot,
            @Nullable View contentView,
            @Nullable String customMessage,
            @NonNull Runnable onRetry) {
        overlayRoot.setVisibility(View.VISIBLE);
        if (contentView != null) {
            contentView.setVisibility(View.GONE);
        }
        CircularProgressIndicator progress = overlayRoot.findViewById(R.id.stateProgress);
        TextView badge = overlayRoot.findViewById(R.id.stateBadge);
        TextView title = overlayRoot.findViewById(R.id.stateTitle);
        TextView message = overlayRoot.findViewById(R.id.stateMessage);
        View actions = overlayRoot.findViewById(R.id.stateActions);
        MaterialButton retryBtn = overlayRoot.findViewById(R.id.btnStateRetry);
        MaterialButton serverBtn = overlayRoot.findViewById(R.id.btnStateServerUrl);

        progress.setVisibility(View.GONE);
        badge.setVisibility(View.VISIBLE);
        badge.setText("NO DATA");
        badge.setTextColor(ContextCompat.getColor(overlayRoot.getContext(), R.color.text_secondary));
        title.setText(R.string.state_empty_title);
        message.setVisibility(View.VISIBLE);
        message.setText(customMessage != null ? customMessage : overlayRoot.getContext().getString(R.string.state_empty_subtitle));
        actions.setVisibility(View.VISIBLE);
        retryBtn.setOnClickListener(v -> onRetry.run());
        serverBtn.setVisibility(View.GONE);
    }

    public static void showContent(@NonNull View overlayRoot, @NonNull View contentView) {
        overlayRoot.setVisibility(View.GONE);
        contentView.setVisibility(View.VISIBLE);
    }

    public static void showServerUrlDialog(
            @NonNull Context context,
            @NonNull FitnexusViewModel viewModel) {
        String current = viewModel.getServerBaseUrl().getValue();
        String defaultUrl = viewModel.getDefaultServerBaseUrl();

        LinearLayout wrapper = new LinearLayout(context);
        wrapper.setOrientation(LinearLayout.VERTICAL);
        int pad = (int) (20 * context.getResources().getDisplayMetrics().density);
        wrapper.setPadding(pad, pad / 2, pad, 0);

        EditText input = new EditText(context);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        input.setText(current != null ? current : defaultUrl);
        input.setHint(defaultUrl);
        wrapper.addView(input);

        TextView helper = new TextView(context);
        helper.setText("Emulator default: http://10.0.2.2:8080/\nPhysical device: http://<mac-lan-ip>:8080/");
        helper.setTextColor(ContextCompat.getColor(context, R.color.text_secondary));
        helper.setTextSize(12f);
        helper.setPadding(0, pad / 2, 0, 0);
        wrapper.addView(helper);

        new MaterialAlertDialogBuilder(context)
                .setTitle("Backend Server URL")
                .setView(wrapper)
                .setPositiveButton("Save & Reload", (dialog, which) ->
                        viewModel.updateServerBaseUrl(input.getText().toString()))
                .setNeutralButton("Reset Default", (dialog, which) ->
                        viewModel.resetServerBaseUrl())
                .setNegativeButton("Cancel", null)
                .show();
    }
}
