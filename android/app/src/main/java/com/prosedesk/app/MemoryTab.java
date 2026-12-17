package com.prosedesk.app;

import android.graphics.Color;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;

import com.prosedesk.app.core.Json;

import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Memory tab: save case facts, list them, and search the record. */
final class MemoryTab {
  private final CaseActivity host;
  private final Repo repo;
  private final String caseId;
  private static final String[] MEMORY_KINDS = {"fact", "holding", "deadline", "party", "strategy", "note"};

  MemoryTab(CaseActivity host) {
    this.host = host;
    this.repo = host.repo;
    this.caseId = host.caseId;
  }

  ScrollView build() {
    LinearLayout page = Ui.page(host);

    LinearLayout addCard = Ui.card(host);
    addCard.addView(Ui.cardTitle(host, "Add a memory"));
    addCard.addView(Ui.gap(host, 4));
    addCard.addView(Ui.hint(host, "Save dates, holdings, party details and strategy notes. The most important 40 go into every chat."));
    LinearLayout pickRow = Ui.row(host);
    final Spinner kind = new Spinner(host);
    ArrayAdapter<String> kindAdapter = new ArrayAdapter<String>(host, android.R.layout.simple_spinner_item, MEMORY_KINDS);
    kindAdapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
    kind.setAdapter(kindAdapter);
    final Spinner importance = new Spinner(host);
    ArrayAdapter<String> impAdapter = new ArrayAdapter<String>(host, android.R.layout.simple_spinner_item, new String[] {"1", "2", "3", "4", "5"});
    impAdapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
    importance.setAdapter(impAdapter);
    importance.setSelection(2);
    LinearLayout kCol = Ui.col(host);
    kCol.addView(Ui.label(host, "Kind"));
    kCol.addView(kind, Ui.matchWrap());
    LinearLayout iCol = Ui.col(host);
    iCol.addView(Ui.label(host, "Importance (1-5)"));
    iCol.addView(importance, Ui.matchWrap());
    pickRow.addView(kCol, Ui.weightWrap(1));
    pickRow.addView(Ui.hgap(host, 10));
    pickRow.addView(iCol, Ui.weightWrap(1));
    addCard.addView(pickRow);
    final EditText text = Ui.multiInput(host, "State habeas filed 2022-09-14; still pending.", "", 3);
    Ui.addField(addCard, host, "Fact", text);
    Button saveBtn = Ui.button(host, "Save memory", true);
    addCard.addView(Ui.gap(host, 8));
    saveBtn.setOnClickListener(new View.OnClickListener() {
      @Override public void onClick(View v) {
        String t = text.getText().toString().trim();
        if (t.isEmpty()) {
          text.setError("Write the fact first.");
          return;
        }
        Map<String, Object> rec = new LinkedHashMap<String, Object>();
        rec.put("caseId", caseId);
        rec.put("text", t);
        rec.put("kind", MEMORY_KINDS[Math.max(0, kind.getSelectedItemPosition())]);
        rec.put("importance", Integer.valueOf(Math.max(1, importance.getSelectedItemPosition() + 1)));
        rec.put("createdAt", Long.valueOf(System.currentTimeMillis()));
        repo.put("memory", rec);
        Ui.toast(host, "Memory saved.");
        host.selectTab("memory");
      }
    });
    addCard.addView(saveBtn);
    page.addView(addCard);

    List<Map<String, Object>> memories = repo.listByCase("memory", caseId);
    Collections.sort(memories, new Comparator<Map<String, Object>>() {
      @Override public int compare(Map<String, Object> a, Map<String, Object> b) {
        int ia = Json.integer(a, "importance", 3);
        int ib = Json.integer(b, "importance", 3);
        if (ia != ib) return ib - ia;
        return Long.compare(Json.lng(b, "createdAt", 0), Json.lng(a, "createdAt", 0));
      }
    });
    LinearLayout listCard = Ui.card(host);
    listCard.addView(Ui.cardTitle(host, "Cold memory (" + memories.size() + ")"));
    listCard.addView(Ui.gap(host, 6));
    if (memories.isEmpty()) {
      listCard.addView(Ui.hint(host, "No memories yet. Save facts here. Chat sees the most important ones."));
    } else {
      for (final Map<String, Object> m : memories) {
        LinearLayout row = Ui.row(host);
        row.setPadding(0, Ui.dp(host, 5), 0, Ui.dp(host, 5));
        row.setGravity(Gravity.TOP);
        row.addView(host.kindPill(Json.str(m, "kind", "fact"), Ui.BLUE_DARK, Ui.SOFT_BLUE));
        row.addView(Ui.hgap(host, 8));
        LinearLayout main = Ui.col(host);
        main.addView(Ui.text(host, Json.str(m, "text"), 13.5f, Ui.INK, false));
        main.addView(Ui.hint(host, Json.integer(m, "importance", 3) + "/5 importance"));
        row.addView(main, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView del = Ui.text(host, "✕", 16, Ui.MUTED, false);
        del.setPadding(Ui.dp(host, 8), Ui.dp(host, 2), Ui.dp(host, 2), Ui.dp(host, 2));
        del.setOnClickListener(new View.OnClickListener() {
          @Override public void onClick(View v) {
            host.confirm("Delete memory?", Json.str(m, "text", "This memory"), new Runnable() {
              @Override public void run() {
                repo.delete("memory", Json.str(m, "id"));
                host.selectTab("memory");
              }
            });
          }
        });
        row.addView(del);
        listCard.addView(row);
      }
    }
    page.addView(listCard);

    LinearLayout searchCard = Ui.card(host);
    searchCard.addView(Ui.cardTitle(host, "Search the record"));
    searchCard.addView(Ui.gap(host, 6));
    LinearLayout searchRow = Ui.row(host);
    final EditText query = Ui.input(host, "e.g. tolling while state habeas pending", "", InputType.TYPE_CLASS_TEXT);
    searchRow.addView(query, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
    searchRow.addView(Ui.hgap(host, 6));
    Button searchBtn = Ui.smallButton(host, "Search", true);
    searchRow.addView(searchBtn);
    searchCard.addView(searchRow);
    searchCard.addView(Ui.gap(host, 6));
    final LinearLayout results = Ui.col(host);
    searchCard.addView(results);
    searchBtn.setOnClickListener(new View.OnClickListener() {
      @Override public void onClick(View v) {
        results.removeAllViews();
        final String q = query.getText().toString().trim();
        if (q.isEmpty()) {
          Ui.toast(host, "Type a search first.");
          return;
        }
        List<Map<String, Object>> hits = TextIndex.search(repo.listByCase("chunk", caseId), q, 10);
        if (hits.isEmpty()) {
          results.addView(Ui.hint(host, "No matching passages found. Add documents first, or try other words."));
          return;
        }
        for (final Map<String, Object> h : hits) {
          LinearLayout row = Ui.col(host);
          row.setBackground(Ui.round(Color.parseColor("#F8FAFC"), 10, host, Ui.LINE, 1));
          row.setPadding(Ui.dp(host, 10), Ui.dp(host, 8), Ui.dp(host, 10), Ui.dp(host, 8));
          LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
          lp.bottomMargin = Ui.dp(host, 6);
          row.setLayoutParams(lp);
          row.addView(Ui.text(host, Json.str(h, "docName", "Document") + " · p. " + Json.integer(h, "page", 1), 12.5f, Ui.INK, true));
          row.addView(Ui.text(host, TextIndex.snippet(Json.str(h, "text"), q, 220), 12.5f, Ui.INK2, false));
          row.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
              Map<String, Object> doc = repo.get("document", Json.str(h, "docId"));
              if (doc != null) host.showDocumentViewer(doc);
            }
          });
          results.addView(row);
        }
      }
    });
    page.addView(searchCard);
    return host.scrollPage(page);
  }
}
