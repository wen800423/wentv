package com.xingmu.tv;

import android.content.Context;
import android.content.DialogInterface;
import android.content.pm.PackageInfo;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;

import com.bumptech.glide.Glide;
import com.xingmu.tv.data.Models;
import com.xingmu.tv.data.Repo;
import com.xingmu.tv.ui.BaseFragment;
import com.xingmu.tv.ui.Ui;

public class SettingsFragment extends BaseFragment implements View.OnClickListener {

    private TextView lineValue;
    private TextView siteValue;
    private TextView versionValue;
    private View clearImage;
    private View clearHistory;
    private View clearRecent;
    private View clearFavorites;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_settings, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        lineValue = view.findViewById(R.id.settings_line_value);
        siteValue = view.findViewById(R.id.settings_site_value);
        versionValue = view.findViewById(R.id.settings_version);
        clearImage = view.findViewById(R.id.settings_clear_image);
        clearHistory = view.findViewById(R.id.settings_clear_history);
        clearRecent = view.findViewById(R.id.settings_clear_recent);
        clearFavorites = view.findViewById(R.id.settings_clear_favorites);

        View[] buttons = {clearImage, clearHistory, clearRecent, clearFavorites};
        for (View b : buttons) {
            Ui.focusScale(b, 1.05f);
            b.setOnClickListener(this);
        }
        versionValue.setText(getString(R.string.settings_version_fmt, versionName()));
        updateInfo();
    }

    @Override
    public void onPageShown() {
        updateInfo();
        super.onPageShown();
    }

    public void updateInfo() {
        if (lineValue == null) return;
        Repo repo = App.repo();
        Models.Line line = repo.getCurrentLine();
        Models.Site site = repo.getCurrentSite();
        lineValue.setText(line == null ? "—" : line.name);
        siteValue.setText(site == null ? "—" : site.name + (site.host().isEmpty() ? "" : "  ·  " + site.host()));
    }

    private String versionName() {
        try {
            PackageInfo info = requireContext().getPackageManager().getPackageInfo(requireContext().getPackageName(), 0);
            return info.versionName == null ? "1.0.0" : info.versionName;
        } catch (Exception e) {
            return "1.0.0";
        }
    }

    @Override
    public void focusDefault() {
        if (clearImage != null && isAdded() && !isHidden()) clearImage.requestFocus();
    }

    @Override
    public void onClick(View v) {
        int id = v.getId();
        if (id == R.id.settings_clear_image) {
            clearImageCache();
        } else if (id == R.id.settings_clear_history) {
            confirm(getString(R.string.settings_clear_history), getString(R.string.settings_confirm_clear_history),
                    new Runnable() {
                        @Override
                        public void run() {
                            App.repo().clearSearchHistory();
                            toast(getString(R.string.settings_cleared_history));
                        }
                    });
        } else if (id == R.id.settings_clear_recent) {
            confirm(getString(R.string.settings_clear_recent), getString(R.string.settings_confirm_clear_recent),
                    new Runnable() {
                        @Override
                        public void run() {
                            App.repo().clearRecent();
                            refreshHomeLocal();
                            toast(getString(R.string.settings_cleared_recent));
                        }
                    });
        } else if (id == R.id.settings_clear_favorites) {
            confirm(getString(R.string.settings_clear_favorites), getString(R.string.settings_confirm_clear_favorites),
                    new Runnable() {
                        @Override
                        public void run() {
                            App.repo().clearFavorites();
                            refreshHomeLocal();
                            toast(getString(R.string.settings_cleared_favorites));
                        }
                    });
        }
    }

    private void confirm(String title, String message, final Runnable onConfirm) {
        if (!isAdded()) return;
        new AlertDialog.Builder(requireContext())
                .setTitle(title)
                .setMessage(message)
                .setPositiveButton(R.string.settings_dialog_confirm, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        onConfirm.run();
                    }
                })
                .setNegativeButton(R.string.settings_dialog_cancel, null)
                .show();
    }

    private void refreshHomeLocal() {
        if (getActivity() instanceof MainActivity) {
            ((MainActivity) getActivity()).refreshHomeLocal();
        }
    }

    private void toast(String msg) {
        if (isAdded()) Toast.makeText(requireContext().getApplicationContext(), msg, Toast.LENGTH_SHORT).show();
    }

    private void clearImageCache() {
        try {
            final Context ctx = requireContext().getApplicationContext();
            final android.os.Handler main = new android.os.Handler(android.os.Looper.getMainLooper());
            final String doneText = getString(R.string.settings_cleared_image);
            Glide.get(ctx).clearMemory();
            new Thread(new Runnable() {
                @Override
                public void run() {
                    try {
                        Glide.get(ctx).clearDiskCache();
                    } catch (Exception ignored) {
                    }
                    main.post(new Runnable() {
                        @Override
                        public void run() {
                            Toast.makeText(ctx, doneText, Toast.LENGTH_SHORT).show();
                        }
                    });
                }
            }, "xingmu-cache-clear").start();
        } catch (Exception e) {
            toast(getString(R.string.settings_cleared_image));
        }
    }
}
