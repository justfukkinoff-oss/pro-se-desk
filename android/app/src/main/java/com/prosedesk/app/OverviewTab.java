package com.prosedesk.app;

import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;

import com.prosedesk.app.core.Json;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Overview tab: case details, counts, quick actions, tasks and case deletion. */
final class OverviewTab {
  private final CaseActivity host;
  private final Repo repo;
  private final String caseId;

  OverviewTab(CaseActivity host) {
    this.host = host;
    this.repo = host.repo;
    this.caseId = host.caseId;
  }

  ScrollView build() {
    LinearLayout page = Ui.page(host);
    Map<String, Object> caseRec = host.caseRec;
    List<Map<String, Object>> docs = repo.listByCase("document", caseId);
    List<Map<String, Object>> chunks = repo.listByCase("chunk", caseId);
    List<Map<String, Object>> memories = repo.listByCase("memory", caseId);
    int openDeadlines = 0;
    for (Map<String, Object> d : repo.listByCase("deadline", caseId)) if (!Json.bool(d, "done", false)) openDeadlines++;

    LinearLayout card = Ui.card(host);
    LinearLayout head = Ui.row(host);
    head.addView(Ui.cardTitle(host, "Case details"), Ui.weightWrap(1));
    Button save = Ui.smallButton(host, "Save", true);
    head.addView(save);
    card.addView(head);
    card.addView(Ui.gap(host, 4));

    final EditText title = Ui.input(host, "Case title", Json.str(caseRec, "title"), InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
    final EditText court = Ui.input(host, "Court", Json.str(caseRec, "court"), InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
    final EditText number = Ui.input(host, "Case number", Json.str(caseRec, "caseNumber"), InputType.TYPE_CLASS_TEXT);
    final EditText judge = Ui.input(host, "Judge", Json.str(caseRec, "judge"), InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS);
    final EditText custody = Ui.input(host, "Facility, or release status", Json.str(caseRec, "custody"), InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
    final EditText petitioner = Ui.input(host, "Your name", host.partyName(caseRec, "petition"), InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS);
    final EditText respondent = Ui.input(host, "Warden / State / United States", host.partyName(caseRec, "respondent"), InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS);

    final Spinner caseType = new Spinner(host);
    List<String> typeLabels = new ArrayList<String>();
    for (String value : Ui.CASE_TYPES) typeLabels.add(Ui.caseTypeLabel(value));
    ArrayAdapter<String> typeAdapter = new ArrayAdapter<String>(host, android.R.layout.simple_spinner_item, typeLabels);
    typeAdapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
    caseType.setAdapter(typeAdapter);
    caseType.setSelection(Math.max(0, Arrays.asList(Ui.CASE_TYPES).indexOf(Json.str(caseRec, "caseType", "other"))));

    final Spinner status = new Spinner(host);
    ArrayAdapter<String> statusAdapter = new ArrayAdapter<String>(host, android.R.layout.simple_spinner_item, new String[] {"Active", "Stayed", "Closed"});
    statusAdapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
    status.setAdapter(statusAdapter);
    String st = Json.str(caseRec, "status", "active");
    status.setSelection(st.equals("stayed") ? 1 : (st.equals("closed") ? 2 : 0));

    final EditText summary = Ui.multiInput(host, "One paragraph: what happened, what you ask for, and where the case stands.", Json.str(caseRec, "summary"), 3);

    Ui.addField(card, host, "Title", title);
    Ui.addField(card, host, "Court", court);
    Ui.addField(card, host, "Case number", number);
    card.addView(Ui.label(host, "Case type"));
    card.addView(caseType, Ui.matchWrap());
    card.addView(Ui.label(host, "Status"));
    card.addView(status, Ui.matchWrap());
    card.addView(Ui.label(host, "You (petitioner)"));
    card.addView(petitioner, Ui.matchWrap());
    card.addView(Ui.label(host, "Respondent"));
    card.addView(respondent, Ui.matchWrap());
    Ui.addField(card, host, "Judge", judge);
    Ui.addField(card, host, "Custody", custody);
    Ui.addField(card, host, "Summary", summary);

    save.setOnClickListener(new View.OnClickListener() {
      @Override public void onClick(View v) {
        String t = title.getText().toString().trim();
        if (t.isEmpty()) {
          title.setError("Give the case a title.");
          title.requestFocus();
          return;
        }
        Map<String, Object> updated = new LinkedHashMap<String, Object>(host.caseRec);
        updated.put("title", t);
        updated.put("court", court.getText().toString().trim());
        updated.put("caseNumber", number.getText().toString().trim());
        updated.put("judge", judge.getText().toString().trim());
        updated.put("custody", custody.getText().toString().trim());
        updated.put("caseType", Ui.CASE_TYPES[Math.max(0, caseType.getSelectedItemPosition())]);
        String[] statusValues = {"active", "stayed", "closed"};
        updated.put("status", statusValues[Math.max(0, Math.min(2, status.getSelectedItemPosition()))]);
        updated.put("summary", summary.getText().toString().trim());
        List<Object> parties = new ArrayList<Object>();
        for (Object item : Json.arr(host.caseRec.get("parties"))) {
          Map<String, Object> party = Json.obj(item);
          String role = Json.str(party, "role").toLowerCase(Locale.ROOT);
          if (role.startsWith("petition") || role.startsWith("respondent")) continue;
          parties.add(party);
        }
        String p = petitioner.getText().toString().trim();
        String r = respondent.getText().toString().trim();
        if (!p.isEmpty()) parties.add(Json.map("role", "Petitioner", "name", p));
        if (!r.isEmpty()) parties.add(Json.map("role", "Respondent", "name", r));
        updated.put("parties", parties);
        host.caseRec = repo.put("case", updated);
        host.updateCaseBar();
        Ui.toast(host, "Case saved.");
        host.selectTab("overview");
      }
    });
    page.addView(card);

    LinearLayout glance = Ui.card(host);
    glance.addView(Ui.cardTitle(host, "At a glance"));
    glance.addView(Ui.gap(host, 6));
    LinearLayout statsRow = Ui.row(host);
    statsRow.addView(statBox(String.valueOf(docs.size()), "Documents"), Ui.weightWrap(1));
    statsRow.addView(statBox(String.valueOf(chunks.size()), "Passages"), Ui.weightWrap(1));
    glance.addView(statsRow);
    glance.addView(Ui.gap(host, 8));
    LinearLayout statsRow2 = Ui.row(host);
    statsRow2.addView(statBox(String.valueOf(memories.size()), "Memories"), Ui.weightWrap(1));
    statsRow2.addView(statBox(String.valueOf(openDeadlines), "Open dates"), Ui.weightWrap(1));
    glance.addView(statsRow2);
    glance.addView(Ui.gap(host, 10));
    LinearLayout quick = Ui.row(host);
    Button chatBtn = Ui.smallButton(host, "Open chat", true);
    chatBtn.setOnClickListener(new View.OnClickListener() {
      @Override public void onClick(View v) { host.selectTab("assistant"); }
    });
    Button docsBtn = Ui.smallButton(host, "Add documents", false);
    docsBtn.setOnClickListener(new View.OnClickListener() {
      @Override public void onClick(View v) { host.selectTab("documents"); }
    });
    Button datesBtn = Ui.smallButton(host, "Deadlines", false);
    datesBtn.setOnClickListener(new View.OnClickListener() {
      @Override public void onClick(View v) { host.selectTab("deadlines"); }
    });
    quick.addView(chatBtn);
    quick.addView(Ui.hgap(host, 6));
    quick.addView(docsBtn);
    quick.addView(Ui.hgap(host, 6));
    quick.addView(datesBtn);
    glance.addView(quick);
    page.addView(glance);

    page.addView(buildTasksCard());
    page.addView(buildDangerCard());
    page.addView(Ui.hint(host, Prompts.NOT_LEGAL_ADVICE));
    return host.scrollPage(page);
  }

  private LinearLayout statBox(String value, String label) {
    LinearLayout box = Ui.col(host);
    box.addView(Ui.text(host, value, 22, Ui.INK, true));
    box.addView(Ui.hint(host, label));
    return box;
  }

  private LinearLayout buildTasksCard() {
    LinearLayout card = Ui.card(host);
    card.addView(Ui.cardTitle(host, "Tasks"));
    card.addView(Ui.gap(host, 6));
    LinearLayout addRow = Ui.row(host);
    final EditText newTask = Ui.input(host, "Add a task…", "", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
    addRow.addView(newTask, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
    addRow.addView(Ui.hgap(host, 6));
    Button addBtn = Ui.smallButton(host, "Add", true);
    addRow.addView(addBtn);
    card.addView(addRow);
    card.addView(Ui.gap(host, 6));

    List<Map<String, Object>> tasks = repo.listByCase("task", caseId);
    Collections.sort(tasks, new Comparator<Map<String, Object>>() {
      @Override public int compare(Map<String, Object> a, Map<String, Object> b) {
        boolean da = Json.bool(a, "done", false);
        boolean db = Json.bool(b, "done", false);
        if (da != db) return da ? 1 : -1;
        return Long.compare(Json.lng(a, "createdAt", 0), Json.lng(b, "createdAt", 0));
      }
    });
    if (tasks.isEmpty()) {
      card.addView(Ui.hint(host, "No tasks yet. Add the next thing you need to do."));
    } else {
      for (final Map<String, Object> t : tasks) {
        final String taskId = Json.str(t, "id");
        LinearLayout row = Ui.row(host);
        row.setPadding(0, Ui.dp(host, 2), 0, Ui.dp(host, 2));
        final CheckBox cb = new CheckBox(host);
        cb.setText(Json.str(t, "title", "Task"));
        cb.setTextSize(13.5f);
        cb.setTextColor(Ui.INK2);
        cb.setChecked(Json.bool(t, "done", false));
        cb.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
          @Override public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
            Map<String, Object> fresh = repo.get("task", taskId);
            if (fresh != null) {
              fresh.put("done", Boolean.valueOf(isChecked));
              repo.put("task", fresh);
              buttonView.setTextColor(isChecked ? Ui.MUTED : Ui.INK2);
            }
          }
        });
        if (Json.bool(t, "done", false)) cb.setTextColor(Ui.MUTED);
        row.addView(cb, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView del = Ui.text(host, "✕", 16, Ui.MUTED, false);
        del.setPadding(Ui.dp(host, 10), Ui.dp(host, 6), Ui.dp(host, 4), Ui.dp(host, 6));
        del.setOnClickListener(new View.OnClickListener() {
          @Override public void onClick(View v) {
            host.confirm("Delete task?", Json.str(t, "title", "This task"), new Runnable() {
              @Override public void run() {
                repo.delete("task", taskId);
                host.selectTab("overview");
              }
            });
          }
        });
        row.addView(del);
        card.addView(row);
      }
    }

    addBtn.setOnClickListener(new View.OnClickListener() {
      @Override public void onClick(View v) {
        String text = newTask.getText().toString().trim();
        if (text.isEmpty()) {
          newTask.setError("Type a task first.");
          return;
        }
        Map<String, Object> rec = new LinkedHashMap<String, Object>();
        rec.put("caseId", caseId);
        rec.put("title", text);
        rec.put("done", Boolean.FALSE);
        rec.put("priority", "normal");
        repo.put("task", rec);
        host.selectTab("overview");
      }
    });
    return card;
  }

  private LinearLayout buildDangerCard() {
    LinearLayout card = Ui.card(host);
    card.addView(Ui.cardTitle(host, "Danger zone"));
    card.addView(Ui.gap(host, 4));
    card.addView(Ui.hint(host, "Deleting a case removes its documents, passages, chats, memories, deadlines and draft from this phone."));
    card.addView(Ui.gap(host, 8));
    Button del = Ui.dangerButton(host, "Delete case");
    del.setOnClickListener(new View.OnClickListener() {
      @Override public void onClick(View v) {
        host.confirm("Delete case?", "Delete \"" + Json.str(host.caseRec, "title", "this case") + "\" and all of its records? This cannot be undone.", new Runnable() {
          @Override public void run() {
            repo.deleteCase(caseId);
            Ui.toast(host, "Case deleted.");
            host.finish();
          }
        });
      }
    });
    card.addView(del);
    return card;
  }
}
