package com.prosedesk.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.graphics.Color;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.prosedesk.app.core.Json;

import java.util.Arrays;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** One case: tab navigation and shared helpers. Each tab lives in its own class. */
public class CaseActivity extends Activity {
  public static final String EXTRA_CASE_ID = "caseId";
  public static final String EXTRA_TAB = "tab";

  private static final String[] TAB_IDS = {"overview", "documents", "assistant", "memory", "deadlines", "draft"};
  private static final String[] TAB_LABELS = {"Overview", "Documents", "Assistant", "Memory", "Deadlines", "Draft"};

  Repo repo;
  Prefs prefs;
  ExecutorService io;
  Handler main;
  String caseId;
  Map<String, Object> caseRec;
  String currentTab = "overview";

  private boolean firstResume = true;
  private LinearLayout topBarView;
  private LinearLayout tabButtons;
  private FrameLayout contentFrame;
  private ChatTab chatTab;
  private DocumentsTab documentsTab;

  @Override protected void onCreate(Bundle savedInstanceState) {
    super.onCreate(savedInstanceState);
    caseId = getIntent() == null ? "" : getIntent().getStringExtra(EXTRA_CASE_ID);
    if (caseId == null || caseId.trim().isEmpty()) {
      finish();
      return;
    }
    repo = Repo.get(this);
    prefs = new Prefs(this);
    io = Executors.newSingleThreadExecutor();
    main = new Handler(Looper.getMainLooper());
    caseRec = repo.get("case", caseId);
    if (caseRec == null) {
      LinearLayout root = Ui.col(this);
      root.setBackgroundColor(Ui.BG);
      root.addView(Ui.topBar(this, "Case not found", null, new Runnable() {
        @Override public void run() { finish(); }
      }, null, null));
      LinearLayout body = Ui.page(this);
      body.addView(Ui.text(this, "This case is not in the app database. It may have been deleted.", 14, Ui.INK2, false));
      body.addView(Ui.gap(this, 12));
      Button back = Ui.button(this, "Back to cases", true);
      back.setOnClickListener(new View.OnClickListener() {
        @Override public void onClick(View v) { finish(); }
      });
      body.addView(back);
      root.addView(body);
      setContentView(root);
      return;
    }

    LinearLayout root = Ui.col(this);
    root.setBackgroundColor(Ui.BG);
    topBarView = Ui.topBar(this, Json.str(caseRec, "title", "Case"), "", new Runnable() {
      @Override public void run() { finish(); }
    }, "Settings", new Runnable() {
      @Override public void run() { startSettings(); }
    });
    root.addView(topBarView);

    HorizontalScrollView tabScroll = new HorizontalScrollView(this);
    tabScroll.setHorizontalScrollBarEnabled(false);
    tabScroll.setBackgroundColor(Color.WHITE);
    tabScroll.setElevation(Ui.dp(this, 2));
    tabButtons = Ui.row(this);
    tabButtons.setPadding(Ui.dp(this, 8), Ui.dp(this, 6), Ui.dp(this, 8), Ui.dp(this, 6));
    tabScroll.addView(tabButtons);
    root.addView(tabScroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

    contentFrame = new FrameLayout(this);
    contentFrame.setBackgroundColor(Ui.BG);
    root.addView(contentFrame, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
    setContentView(root);

    updateCaseBar();
    String requested = getIntent().getStringExtra(EXTRA_TAB);
    if (requested == null || !Arrays.asList(TAB_IDS).contains(requested)) requested = "overview";
    selectTab(requested);
  }

  @Override protected void onResume() {
    super.onResume();
    if (firstResume) {
      firstResume = false;
      return;
    }
    if (caseId == null || contentFrame == null) return;
    Map<String, Object> fresh = repo.get("case", caseId);
    if (fresh == null) {
      Ui.toast(this, "This case was deleted.");
      finish();
      return;
    }
    caseRec = fresh;
    updateCaseBar();
    selectTab(currentTab);
  }

  @Override protected void onDestroy() {
    if (chatTab != null) chatTab.cancelOnLeave();
    if (io != null) io.shutdownNow();
    super.onDestroy();
  }

  @Override protected void onActivityResult(int requestCode, int resultCode, Intent data) {
    super.onActivityResult(requestCode, resultCode, data);
    if (documentsTab != null) documentsTab.onActivityResult(requestCode, resultCode, data);
  }

  private void startSettings() {
    if (chatTab != null) {
      chatTab.cancelOnLeave();
      chatTab = null;
    }
    startActivity(new Intent(this, SettingsActivity.class));
  }

  void updateCaseBar() {
    if (topBarView == null || caseRec == null) return;
    View tv = topBarView.findViewWithTag("title");
    if (tv instanceof TextView) ((TextView) tv).setText(Json.str(caseRec, "title", "Case"));
    View sv = topBarView.findViewWithTag("subtitle");
    if (sv instanceof TextView) {
      String court = Json.str(caseRec, "court");
      String number = Json.str(caseRec, "caseNumber");
      String subtitle;
      if (!court.isEmpty() && !number.isEmpty()) subtitle = court + " · No. " + number;
      else if (!court.isEmpty()) subtitle = court;
      else if (!number.isEmpty()) subtitle = "No. " + number;
      else subtitle = "Case file";
      ((TextView) sv).setText(subtitle);
    }
  }

  private void renderTabs() {
    tabButtons.removeAllViews();
    for (int i = 0; i < TAB_IDS.length; i++) {
      final String id = TAB_IDS[i];
      boolean active = id.equals(currentTab);
      TextView b = Ui.text(this, TAB_LABELS[i], 13.5f, active ? Ui.BLUE : Ui.INK2, active);
      b.setSingleLine(true);
      b.setPadding(Ui.dp(this, 13), Ui.dp(this, 8), Ui.dp(this, 13), Ui.dp(this, 8));
      b.setBackground(Ui.round(active ? Ui.SOFT_BLUE : Color.TRANSPARENT, 20, this, active ? Ui.SOFT_BLUE : Color.TRANSPARENT, 0));
      LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
      lp.rightMargin = Ui.dp(this, 4);
      b.setLayoutParams(lp);
      b.setOnClickListener(new View.OnClickListener() {
        @Override public void onClick(View v) { selectTab(id); }
      });
      tabButtons.addView(b);
    }
  }

  void selectTab(String tab) {
    if (!Arrays.asList(TAB_IDS).contains(tab)) tab = "overview";
    if (chatTab != null) {
      chatTab.cancelOnLeave();
      chatTab = null;
    }
    documentsTab = null;
    currentTab = tab;
    renderTabs();
    contentFrame.removeAllViews();
    if (tab.equals("assistant")) {
      chatTab = new ChatTab(this, repo, prefs, caseRec, io, new Runnable() {
        @Override public void run() { startSettings(); }
      });
      contentFrame.addView(chatTab.view, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
      return;
    }
    View built;
    if (tab.equals("documents")) {
      documentsTab = new DocumentsTab(this);
      built = documentsTab.build();
    } else if (tab.equals("memory")) {
      built = new MemoryTab(this).build();
    } else if (tab.equals("deadlines")) {
      built = new DeadlinesTab(this).build();
    } else if (tab.equals("draft")) {
      built = new DraftTab(this).build();
    } else {
      built = new OverviewTab(this).build();
    }
    contentFrame.addView(built, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
  }

  ScrollView scrollPage(LinearLayout page) {
    ScrollView sv = Ui.scroll(this);
    sv.addView(page, new ScrollView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
    return sv;
  }

  LinearLayout itemBox() {
    LinearLayout box = Ui.col(this);
    box.setBackground(Ui.round(Ui.CARD, 12, this, Ui.LINE, 1));
    box.setPadding(Ui.dp(this, 12), Ui.dp(this, 10), Ui.dp(this, 12), Ui.dp(this, 12));
    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    lp.bottomMargin = Ui.dp(this, 8);
    box.setLayoutParams(lp);
    return box;
  }

  TextView kindPill(String text, int fg, int bg) {
    TextView v = Ui.text(this, text, 11, fg, true);
    v.setBackground(Ui.round(bg, 20, this, bg, 0));
    v.setPadding(Ui.dp(this, 8), Ui.dp(this, 3), Ui.dp(this, 8), Ui.dp(this, 3));
    return v;
  }

  String partyName(Map<String, Object> c, String prefix) {
    for (Object item : Json.arr(c == null ? null : c.get("parties"))) {
      Map<String, Object> party = Json.obj(item);
      if (Json.str(party, "role").toLowerCase(Locale.ROOT).startsWith(prefix)) return Json.str(party, "name");
    }
    return "";
  }

  void showDocumentViewer(Map<String, Object> doc) {
    TextView tv = Ui.text(this, Json.str(doc, "text", "(empty)"), 14, Ui.INK, false);
    tv.setTextIsSelectable(true);
    tv.setPadding(Ui.dp(this, 20), Ui.dp(this, 12), Ui.dp(this, 20), Ui.dp(this, 12));
    tv.setLineSpacing(0, 1.25f);
    ScrollView sv = new ScrollView(this);
    sv.addView(tv);
    new AlertDialog.Builder(this)
        .setTitle(Json.str(doc, "name", "Document"))
        .setView(sv)
        .setPositiveButton("Close", null)
        .show();
  }

  void confirm(String title, String message, final Runnable onYes) {
    new AlertDialog.Builder(this)
        .setTitle(title)
        .setMessage(message)
        .setPositiveButton("Delete", new DialogInterface.OnClickListener() {
          @Override public void onClick(DialogInterface dialog, int which) { onYes.run(); }
        })
        .setNegativeButton("Cancel", null)
        .show();
  }
}
