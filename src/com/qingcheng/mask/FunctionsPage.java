package com.qingcheng.mask;

import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Page 3: function tools. Hosts the one-tap hide pipeline and the environment self-check.
 */
final class FunctionsPage implements MainActivity.Page {

    private final MainActivity a;
    private final HidePage hidePage;
    private final CheckPage checkPage;

    private LinearLayout root;
    private FrameLayout content;
    private TextView hideTab;
    private TextView checkTab;
    private View hideView;
    private View checkView;
    private int current = -1;

    FunctionsPage(MainActivity a) {
        this.a = a;
        this.hidePage = new HidePage(a);
        this.checkPage = new CheckPage(a);
    }

    @Override
    public View build() {
        // MainActivity caches the built page view; build() runs once per page instance so the
        // selected sub-tab survives leaving and returning to the 功能 page.
        root = new LinearLayout(a);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(0, AppUi.dp(a, 14), 0, 0);

        LinearLayout header = AppUi.row(a);
        header.setPadding(AppUi.dp(a, 18), AppUi.dp(a, 4),
                AppUi.dp(a, 18), AppUi.dp(a, 12));
        LinearLayout titles = AppUi.column(a);
        titles.addView(AppUi.title(a, "功能"));
        TextView sub = AppUi.text(a, "ONE-TAP HIDE · ENVIRONMENT CHECK", 9f, AppUi.ACCENT_DEEP, true);
        sub.setLetterSpacing(0.08f);
        titles.addView(sub, AppUi.margins(LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT, 0, AppUi.dp(a, 4), 0, 0));
        titles.addView(AppUi.sassyText(a, "哼，这些可是本小姐精心挑的，才不是怕你搞不定。", 10f, AppUi.MUTED),
                AppUi.margins(LinearLayout.LayoutParams.WRAP_CONTENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT, 0, AppUi.dp(a, 3), 0, 0));
        header.addView(titles, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        TextView verPill = AppUi.pill(a, "v" + UpdateManager.VERSION, AppUi.ACCENT_DEEP, AppUi.ACCENT_TINT);
        verPill.setMaxWidth(AppUi.dp(a, 96));
        header.addView(verPill);
        root.addView(header, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        LinearLayout tabs = AppUi.row(a);
        tabs.setPadding(AppUi.dp(a, 4), AppUi.dp(a, 4), AppUi.dp(a, 4), AppUi.dp(a, 4));
        tabs.setBackground(AppUi.solid(a, AppUi.SURFACE, 16, AppUi.LINE));
        hideTab = tab("哼，一键隐藏", 0);
        hideTab.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                select(0);
            }
        });
        tabs.addView(hideTab, new LinearLayout.LayoutParams(0,
                AppUi.dp(a, 38), 1f));
        checkTab = tab("哼，环境自查", 1);
        checkTab.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                select(1);
            }
        });
        tabs.addView(checkTab, new LinearLayout.LayoutParams(0,
                AppUi.dp(a, 38), 1f));
        root.addView(tabs, AppUi.margins(LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT, AppUi.dp(a, 14), 0, AppUi.dp(a, 14), 0));

        content = new FrameLayout(a);
        root.addView(content, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        select(0);
        return root;
    }

    private TextView tab(String label, final int index) {
        TextView t = AppUi.text(a, label, 12f,
                current == index ? AppUi.ACCENT : AppUi.MUTED, true);
        t.setGravity(Gravity.CENTER);
        if (current == index) t.setBackground(AppUi.solid(a, AppUi.ACCENT_TINT, 12, 0));
        t.setClickable(true);
        t.setFocusable(true);
        return t;
    }

    /** Used by the mask page to open a specific sub-tab without rebuilding it. */
    void focus(int index) {
        if (content == null || (index != 0 && index != 1)) return;
        if (current != index) select(index);
    }

    /** Used by the mask page to trigger the existing one-tap hide pipeline directly. */
    void runHide() {
        if (content == null) return;
        focus(0);
        hidePage.runAll();
    }

    private void select(int index) {
        if (content == null || (index != 0 && index != 1)) return;
        boolean first = current < 0;
        current = index;
        updateTabs();

        View view;
        MainActivity.Page page;
        if (index == 0) {
            page = hidePage;
            if (hideView == null) hideView = hidePage.build();
            view = hideView;
        } else {
            page = checkPage;
            if (checkView == null) checkView = checkPage.build();
            view = checkView;
        }
        android.view.ViewParent oldParent = view.getParent();
        if (oldParent instanceof android.view.ViewGroup) {
            ((android.view.ViewGroup) oldParent).removeView(view);
        }
        content.removeAllViews();
        content.addView(view, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        if (!first) page.refresh();
    }

    private void updateTabs() {
        if (hideTab == null || checkTab == null) return;
        styleTab(hideTab, current == 0);
        styleTab(checkTab, current == 1);
    }

    private void styleTab(TextView t, boolean selected) {
        t.setTextColor(selected ? AppUi.ACCENT : AppUi.MUTED);
        t.setBackground(selected ? AppUi.solid(a, AppUi.ACCENT_TINT, 12, 0) : null);
    }

    @Override
    public void refresh() {
        if (content == null) return;
        if (current == 0) hidePage.refresh();
        else if (current == 1) checkPage.refresh();
    }
}
