package com.xingmu.tv;

import android.content.Context;
import android.graphics.Typeface;
import android.os.Bundle;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.xingmu.tv.data.Models;
import com.xingmu.tv.data.Repo;
import com.xingmu.tv.data.SearchIntelligence;
import com.xingmu.tv.ui.BaseFragment;
import com.xingmu.tv.ui.PosterAdapter;
import com.xingmu.tv.ui.Ui;

import java.util.ArrayList;
import java.util.List;

/**
 * Aggregated search across the searchable sites of the current line.
 * Remote-first input: system IME (Chinese pinyin on most TV boxes), optional on-screen keypad,
 * and one-click hot / history chips so searching rarely requires typing.
 */
public class SearchFragment extends BaseFragment implements View.OnClickListener {

    private EditText input;
    private TextView searchButton;
    private TextView keyboardToggle;
    private TextView sourceMeta;
    private TextView status;
    private LinearLayout suggestContainer;
    private LinearLayout historyRow;
    private LinearLayout historyChips;
    private LinearLayout hotRow;
    private LinearLayout hotChips;
    private LinearLayout keyboard;
    private TextView stateTitle;
    private TextView stateText;
    private ProgressBar progress;
    private LinearLayout stateView;
    private RecyclerView results;

    private PosterAdapter adapter;
    private boolean keyboardVisible = false;
    private int searchSeq = 0;
    private boolean searching = false;
    private boolean showingResults = false;
    private String lastChipSignature = "";
    private View firstKey;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_search, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        input = view.findViewById(R.id.search_input);
        searchButton = view.findViewById(R.id.search_button);
        keyboardToggle = view.findViewById(R.id.search_keyboard_toggle);
        sourceMeta = view.findViewById(R.id.search_source_meta);
        status = view.findViewById(R.id.search_status);
        suggestContainer = view.findViewById(R.id.search_suggest_container);
        historyRow = view.findViewById(R.id.search_history_row);
        historyChips = view.findViewById(R.id.search_history_chips);
        hotRow = view.findViewById(R.id.search_hot_row);
        hotChips = view.findViewById(R.id.search_hot_chips);
        keyboard = view.findViewById(R.id.search_keyboard);
        stateTitle = view.findViewById(R.id.search_state_title);
        stateText = view.findViewById(R.id.search_state_text);
        progress = view.findViewById(R.id.search_progress);
        stateView = view.findViewById(R.id.search_state);
        results = view.findViewById(R.id.search_results);

        Ui.focusScale(searchButton, 1.05f);
        Ui.focusScale(keyboardToggle, 1.05f);
        searchButton.setOnClickListener(this);
        keyboardToggle.setOnClickListener(this);

        GridLayoutManager glm = new GridLayoutManager(requireContext(), getResources().getInteger(R.integer.search_columns));
        results.setLayoutManager(glm);
        int halfGap = getResources().getDimensionPixelSize(R.dimen.card_gap) / 2;
        results.setPadding(halfGap, 0, halfGap, 0);
        results.setClipToPadding(false);
        results.setItemAnimator(null);
        results.setHasFixedSize(false);
        adapter = new PosterAdapter(requireContext(), true, new PosterAdapter.Listener() {
            @Override
            public void onItemClick(int position, PosterAdapter.PosterItem item) {
                if (item.payload instanceof Models.Video) {
                    Models.Video v = (Models.Video) item.payload;
                    DetailActivity.start(requireContext(), v.siteApi, v.siteKey, v.siteName, v.id, v.name,
                            v.pic, v.remarks, v.year, v.typeName, false);
                }
            }
        });
        results.setAdapter(adapter);

        input.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (keyboardVisible) hideOnScreenKeyboard(false);
                showIme();
            }
        });
        input.setOnEditorActionListener(new TextView.OnEditorActionListener() {
            @Override
            public boolean onEditorAction(TextView v, int actionId, KeyEvent event) {
                boolean enter = event != null && event.getKeyCode() == KeyEvent.KEYCODE_ENTER
                        && event.getAction() == KeyEvent.ACTION_DOWN;
                if (actionId == EditorInfo.IME_ACTION_SEARCH || actionId == EditorInfo.IME_ACTION_DONE
                        || actionId == EditorInfo.IME_ACTION_GO || enter) {
                    submitFromInput();
                    return true;
                }
                return false;
            }
        });

        buildOnScreenKeyboard();
        updateSourceMeta();
        refreshChips(true);
        showIdleState();
    }

    private boolean isPageVisible() {
        return isAdded() && !isHidden() && getView() != null && getView().getWindowToken() != null;
    }

    @Override
    public void onPageShown() {
        super.onPageShown();
        refreshChipsIfChanged();
        updateSourceMeta();
    }

    public void onSourceChanged() {
        clearLastFocused();
        searchSeq++;
        searching = false;
        showingResults = false;
        if (input != null) input.setText("");
        if (adapter != null) adapter.setItems(new ArrayList<PosterAdapter.PosterItem>());
        if (status != null) status.setText("");
        if (keyboardVisible) hideOnScreenKeyboard(false);
        updateSourceMeta();
        refreshChipsIfChanged();
        showIdleState();
    }

    @Override
    public void focusDefault() {
        if (input == null || !isPageVisible()) return;
        input.requestFocus();
    }

    // ---------------------------------------------------------------------------------------------
    // Input + on-screen keypad
    // ---------------------------------------------------------------------------------------------

    private void showIme() {
        try {
            InputMethodManager imm = (InputMethodManager) requireContext().getSystemService(Context.INPUT_METHOD_SERVICE);
            if (imm != null) imm.showSoftInput(input, InputMethodManager.SHOW_IMPLICIT);
        } catch (Exception ignored) {
        }
    }

    private void hideIme() {
        try {
            InputMethodManager imm = (InputMethodManager) requireContext().getSystemService(Context.INPUT_METHOD_SERVICE);
            if (imm != null) imm.hideSoftInputFromWindow(input.getWindowToken(), 0);
        } catch (Exception ignored) {
        }
    }

    private void buildOnScreenKeyboard() {
        final Context ctx = requireContext();
        keyboard.removeAllViews();
        String[] rows = {
                "1 2 3 4 5 6 7 8 9 0",
                "Q W E R T Y U I O P",
                "A S D F G H J K L 删除",
                "Z X C V B N M 清空 搜索"
        };
        int keyHeight = getResources().getDimensionPixelSize(R.dimen.key_height);
        int keyGap = getResources().getDimensionPixelSize(R.dimen.key_gap);
        float keyTextSize = getResources().getDimension(R.dimen.key_text);
        for (String rowTokens : rows) {
            LinearLayout row = new LinearLayout(ctx);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            String[] tokens = rowTokens.split(" ");
            for (final String token : tokens) {
                TextView key = new TextView(ctx);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, keyHeight, 1f);
                lp.setMargins(keyGap / 2, keyGap / 2, keyGap / 2, keyGap / 2);
                key.setLayoutParams(lp);
                key.setText(token);
                key.setGravity(Gravity.CENTER);
                key.setSingleLine(true);
                key.setIncludeFontPadding(false);
                key.setBackgroundResource(R.drawable.bg_key);
                key.setTextColor(getResources().getColorStateList(R.color.btn_secondary_text));
                key.setTextSize(TypedValue.COMPLEX_UNIT_PX, keyTextSize);
                key.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
                key.setFocusable(true);
                key.setClickable(true);
                key.setContentDescription(token);
                Ui.focusScale(key, 1.05f);
                key.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        handleKey(token);
                    }
                });
                row.addView(key);
                if (firstKey == null) firstKey = key;
                if ("搜索".equals(token)) {
                    key.setTextColor(getResources().getColorStateList(R.color.chip_text));
                }
            }
            keyboard.addView(row);
        }
    }

    private static boolean isChineseLabel(String token) {
        return token != null && ("删除".equals(token) || "清空".equals(token) || "搜索".equals(token));
    }

    private void handleKey(String token) {
        if ("删除".equals(token)) {
            String s = input.getText().toString();
            if (!s.isEmpty()) {
                // API 19 safe: strip a trailing surrogate pair when present, otherwise one char.
                int cut = s.length() - 1;
                if (cut > 0 && Character.isLowSurrogate(s.charAt(cut))
                        && Character.isHighSurrogate(s.charAt(cut - 1))) {
                    cut--;
                }
                String next = s.substring(0, cut);
                input.setText(next);
                input.setSelection(next.length());
            }
        } else if ("清空".equals(token)) {
            input.setText("");
            input.setSelection(0);
        } else if ("搜索".equals(token)) {
            submitFromInput();
        } else {
            String s = input.getText().toString() + token;
            input.setText(s);
            input.setSelection(s.length());
        }
    }

    private void showOnScreenKeyboard() {
        hideIme();
        keyboardVisible = true;
        keyboard.animate().cancel();
        keyboard.setVisibility(View.VISIBLE);
        Ui.riseIn(keyboard, 10f, 180);
        keyboardToggle.setText(R.string.search_keyboard_hide);
        keyboard.post(new Runnable() {
            @Override
            public void run() {
                if (firstKey != null && keyboardVisible && isPageVisible()) firstKey.requestFocus();
            }
        });
    }

    private void hideOnScreenKeyboard(boolean focusInput) {
        keyboardVisible = false;
        if (keyboard != null && keyboard.getVisibility() == View.VISIBLE) {
            keyboard.animate().cancel();
            keyboard.animate()
                    .alpha(0f)
                    .translationY(Ui.dp(requireContext(), 10))
                    .setDuration(130)
                    .withEndAction(new Runnable() {
                        @Override
                        public void run() {
                            if (!keyboardVisible) {
                                keyboard.setVisibility(View.GONE);
                                keyboard.setAlpha(1f);
                                keyboard.setTranslationY(0f);
                            }
                        }
                    })
                    .start();
        }
        if (keyboardToggle != null) keyboardToggle.setText(R.string.search_keyboard_show);
        if (focusInput && input != null && isPageVisible()) input.requestFocus();
    }

    private void submitFromInput() {
        String k = input.getText().toString().trim();
        hideIme();
        if (k.isEmpty()) {
            Toast.makeText(requireContext().getApplicationContext(), R.string.search_empty_keyword, Toast.LENGTH_SHORT).show();
            return;
        }
        hideOnScreenKeyboard(false);
        performSearch(k);
    }

    // ---------------------------------------------------------------------------------------------
    // Chips
    // ---------------------------------------------------------------------------------------------

    private void refreshChips(boolean force) {
        if (hotChips == null) return;
        Repo repo = App.repo();
        List<String> history = repo.getSearchHistory();
        List<String> hot = repo.getHotKeywords();
        String sig = history.toString() + "|" + hot.toString();
        if (!force && sig.equals(lastChipSignature)) return;
        lastChipSignature = sig;

        historyChips.removeAllViews();
        for (String k : history) historyChips.addView(makeChip(k));
        historyRow.setVisibility(history.isEmpty() ? View.GONE : View.VISIBLE);

        hotChips.removeAllViews();
        List<String> shown = new ArrayList<>();
        for (String k : hot) {
            if (k != null && !k.trim().isEmpty() && !shown.contains(k)) shown.add(k);
            if (shown.size() >= 8) break;
        }
        for (String k : shown) hotChips.addView(makeChip(k));
        hotRow.setVisibility(shown.isEmpty() ? View.GONE : View.VISIBLE);
        suggestContainer.setVisibility((history.isEmpty() && shown.isEmpty()) ? View.GONE : View.VISIBLE);
    }

    private void refreshChipsIfChanged() {
        refreshChips(false);
    }

    private TextView makeChip(final String text) {
        Context ctx = requireContext();
        TextView chip = new TextView(ctx);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, getResources().getDimensionPixelSize(R.dimen.chip_height));
        lp.setMarginEnd(getResources().getDimensionPixelSize(R.dimen.chip_gap));
        chip.setLayoutParams(lp);
        int pad = getResources().getDimensionPixelSize(R.dimen.chip_pad_h);
        chip.setPadding(pad, 0, pad, 0);
        chip.setGravity(Gravity.CENTER);
        chip.setSingleLine(true);
        chip.setIncludeFontPadding(false);
        chip.setText(text);
        chip.setBackgroundResource(R.drawable.bg_chip);
        chip.setTextColor(getResources().getColorStateList(R.color.chip_text));
        chip.setTextSize(TypedValue.COMPLEX_UNIT_PX, getResources().getDimension(R.dimen.chip_text));
        chip.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        chip.setFocusable(true);
        chip.setClickable(true);
        Ui.focusScale(chip, 1.05f);
        chip.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                input.setText(text);
                input.setSelection(text.length());
                hideIme();
                hideOnScreenKeyboard(false);
                performSearch(text);
            }
        });
        return chip;
    }

    // ---------------------------------------------------------------------------------------------
    // Search
    // ---------------------------------------------------------------------------------------------

    private int countSearchSites() {
        Models.Line line = App.repo().getCurrentLine();
        Models.Site cur = App.repo().getCurrentSite();
        int count = 0;
        if (cur != null && cur.searchable) count++;
        if (line != null && line.sites != null) {
            for (Models.Site s : line.sites) {
                if (count >= 8) break;
                if (!s.searchable) continue;
                if (cur != null && s.api != null && s.api.equals(cur.api)) continue;
                count++;
            }
        }
        return count;
    }

    private void updateSourceMeta() {
        if (sourceMeta == null) return;
        Models.Site cur = App.repo().getCurrentSite();
        int count = countSearchSites();
        sourceMeta.setText(getString(R.string.search_source_meta, count, cur == null ? "—" : cur.name));
    }

    private void showIdleState() {
        if (stateView == null) return;
        showingResults = false;
        stateView.animate().cancel();
        results.animate().cancel();
        stateView.setAlpha(1f);
        stateView.setVisibility(View.VISIBLE);
        progress.setVisibility(View.GONE);
        stateTitle.setVisibility(View.VISIBLE);
        stateText.setVisibility(View.VISIBLE);
        stateTitle.setText(R.string.search_idle_title);
        stateText.setText(R.string.search_idle_text);
        results.setAlpha(1f);
        results.setVisibility(View.INVISIBLE);
    }

    private void performSearch(final String keyword) {
        final int seq = ++searchSeq;
        searching = true;
        input.setText(keyword);
        input.setSelection(keyword.length());
        App.repo().addSearchHistory(keyword);
        refreshChipsIfChanged();
        updateSourceMeta();

        int count = countSearchSites();
        showingResults = false;
        adapter.setItems(new ArrayList<PosterAdapter.PosterItem>());
        stateView.animate().cancel();
        results.animate().cancel();
        stateView.setAlpha(1f);
        results.setAlpha(1f);
        results.setVisibility(View.VISIBLE);
        stateView.setVisibility(View.VISIBLE);
        progress.setVisibility(View.VISIBLE);
        stateTitle.setVisibility(View.VISIBLE);
        stateText.setVisibility(View.VISIBLE);
        stateTitle.setText(getString(R.string.search_loading_title));
        stateText.setText(getString(R.string.search_loading_hint));
        status.setText(getString(R.string.search_searching, count));

        App.repo().search(keyword, new Repo.SearchListener() {
            @Override
            public void onPartial(List<Models.SearchHit> hits, int done, int total) {
                if (!isAdded() || seq != searchSeq) return;
                bindResults(keyword, hits, false, done, total, 0);
            }

            @Override
            public void onFinished(List<Models.SearchHit> hits, int total, int failed) {
                if (!isAdded() || seq != searchSeq) return;
                searching = false;
                bindResults(keyword, hits, true, total, total, failed);
                if (isPageVisible() && !hasOwnFocus()) focusFirstResult();
            }
        });
    }

    private void bindResults(String keyword, List<Models.SearchHit> hits, boolean finished,
                             int done, int total, int failed) {
        List<PosterAdapter.PosterItem> items = new ArrayList<>();
        if (hits != null) {
            for (Models.SearchHit h : hits) {
                Models.Video v = h.video;
                PosterAdapter.PosterItem pi = new PosterAdapter.PosterItem(
                        v.name, v.pic, v.remarks, v);
                pi.subtitle = v.siteName;
                items.add(pi);
            }
        }
        adapter.setItems(items);
        if (!items.isEmpty()) {
            boolean firstReveal = !showingResults;
            showingResults = true;
            stateView.animate().cancel();
            stateView.setVisibility(View.GONE);
            results.setVisibility(View.VISIBLE);
            if (firstReveal) {
                Ui.fadeIn(results, 200);
            } else {
                results.setAlpha(1f);
            }
            if (finished) {
                String s = getString(R.string.search_result_fmt, keyword, items.size());
                if (failed > 0) s += getString(R.string.search_result_failed_suffix, failed);
                status.setText(withRelated(s, keyword));
            } else {
                status.setText(withRelated(getString(R.string.search_result_partial_fmt, keyword, items.size(), done, total), keyword));
            }
            if (finished) results.scrollToPosition(0);
            return;
        }
        // No hits yet
        if (showingResults) {
            showingResults = false;
            results.animate().cancel();
            results.setAlpha(1f);
            results.setVisibility(View.INVISIBLE);
            stateView.setVisibility(View.VISIBLE);
            Ui.fadeIn(stateView, 160);
        } else {
            results.setVisibility(View.INVISIBLE);
            stateView.setVisibility(View.VISIBLE);
            if (stateView.getAlpha() < 1f) {
                stateView.animate().cancel();
                stateView.setAlpha(1f);
            }
        }
        if (!finished) {
            progress.setVisibility(View.VISIBLE);
            stateTitle.setVisibility(View.VISIBLE);
            stateText.setVisibility(View.VISIBLE);
            stateTitle.setText(R.string.search_loading_title);
            stateText.setText(R.string.search_loading_hint);
            if (total > 0) status.setText(done > 0
                    ? withRelated(getString(R.string.search_result_partial_fmt, keyword, 0, done, total), keyword)
                    : getString(R.string.search_searching, total));
        } else {
            progress.setVisibility(View.GONE);
            if (total == 0) {
                stateTitle.setText(R.string.search_empty_title);
                stateText.setText(R.string.search_no_sites);
                status.setText("");
            } else if (failed == total) {
                stateTitle.setText(R.string.search_empty_title);
                stateText.setText(R.string.search_all_failed);
                status.setText(withRelated(getString(R.string.search_result_fmt, keyword, 0)
                        + getString(R.string.search_result_failed_suffix, failed), keyword));
            } else {
                stateTitle.setText(R.string.search_empty_title);
                stateText.setText(R.string.search_empty_text);
                status.setText(withRelated(getString(R.string.search_result_fmt, keyword, 0), keyword));
            }
        }
    }

    /** Appends "· 关联 xxx" when the query was expanded through the English/Chinese dictionary. */
    private String withRelated(String base, String keyword) {
        if (base == null) base = "";
        String related = SearchIntelligence.relatedLabel(keyword);
        if (related == null || related.isEmpty()) return base;
        return base + getString(R.string.search_related_suffix, related);
    }

    private void focusFirstResult() {
        if (results == null || adapter == null || adapter.getItemCount() == 0) return;
        RecyclerView.LayoutManager lm = results.getLayoutManager();
        if (lm instanceof GridLayoutManager) {
            ((GridLayoutManager) lm).scrollToPositionWithOffset(0, 0);
        }
        results.post(new Runnable() {
            @Override
            public void run() {
                if (!isPageVisible()) return;
                RecyclerView.ViewHolder vh = results.findViewHolderForAdapterPosition(0);
                if (vh != null && vh.itemView.requestFocus()) return;
                // Layout may not have completed yet; one more attempt on the next frame.
                results.post(new Runnable() {
                    @Override
                    public void run() {
                        if (!isPageVisible()) return;
                        RecyclerView.ViewHolder vh2 = results.findViewHolderForAdapterPosition(0);
                        if (vh2 != null) vh2.itemView.requestFocus();
                    }
                });
            }
        });
    }

    @Override
    public void onClick(View v) {
        int id = v.getId();
        if (id == R.id.search_button) {
            submitFromInput();
        } else if (id == R.id.search_keyboard_toggle) {
            if (keyboardVisible) hideOnScreenKeyboard(true);
            else showOnScreenKeyboard();
        }
    }
}
