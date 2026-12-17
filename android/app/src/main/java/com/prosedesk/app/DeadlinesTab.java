package com.prosedesk.app;

import android.app.DatePickerDialog;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.CompoundButton;
import android.widget.DatePicker;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;

import com.prosedesk.app.core.Json;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Deadlines tab: add dated reminders, mark them done and delete them. */
final class DeadlinesTab {
  private final CaseActivity host;
  private final Repo repo;
  private final String caseId;
  private static final String[] DEADLINE_KINDS = {"court", "statute", "internal"};

  DeadlinesTab(CaseActivity host) {
    this.host = host;
    this.repo = host.repo;
    this.caseId = host.caseId;
  }

  static String humanDate(LocalDate date) {
    if (date == null) return "No date";
    return date.format(DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.US));
  }

  ScrollView build() {
    LinearLayout page = Ui.page(host);
    LinearLayout addCard = Ui.card(host);
    addCard.addView(Ui.cardTitle(host, "Add a deadline"));
    addCard.addView(Ui.gap(host, 4));
    addCard.addView(Ui.hint(host, "The court's rules and orders control the real date. This list is only a reminder."));
    final EditText title = Ui.input(host, "Response to motion to dismiss", "", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
    Ui.addField(addCard, host, "What is due", title);
    final LocalDate[] due = new LocalDate[] {LocalDate.now().plusDays(7)};
    final Button dateBtn = Ui.smallButton(host, "Due: " + humanDate(due[0]) + " (tap to change)", false);
    dateBtn.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(host, 42)));
    dateBtn.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
    dateBtn.setOnClickListener(new View.OnClickListener() {
      @Override public void onClick(View v) {
        LocalDate d = due[0];
        DatePickerDialog picker = new DatePickerDialog(host, new DatePickerDialog.OnDateSetListener() {
          @Override public void onDateSet(DatePicker view, int year, int month, int dayOfMonth) {
            due[0] = LocalDate.of(year, month + 1, dayOfMonth);
            dateBtn.setText("Due: " + humanDate(due[0]) + " (tap to change)");
          }
        }, d.getYear(), d.getMonthValue() - 1, d.getDayOfMonth());
        picker.show();
      }
    });
    addCard.addView(Ui.label(host, "Due date"));
    addCard.addView(dateBtn);
    final Spinner kind = new Spinner(host);
    ArrayAdapter<String> kindAdapter = new ArrayAdapter<String>(host, android.R.layout.simple_spinner_item, DEADLINE_KINDS);
    kindAdapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
    kind.setAdapter(kindAdapter);
    addCard.addView(Ui.label(host, "Kind"));
    addCard.addView(kind, Ui.matchWrap());
    final EditText notes = Ui.multiInput(host, "Trigger, rule, or where the date comes from (optional)", "", 2);
    Ui.addField(addCard, host, "Notes", notes);
    Button addBtn = Ui.button(host, "Add deadline", true);
    addCard.addView(Ui.gap(host, 8));
    addBtn.setOnClickListener(new View.OnClickListener() {
      @Override public void onClick(View v) {
        String t = title.getText().toString().trim();
        if (t.isEmpty()) {
          title.setError("Say what is due.");
          title.requestFocus();
          return;
        }
        Map<String, Object> rec = new LinkedHashMap<String, Object>();
        rec.put("caseId", caseId);
        rec.put("title", t);
        rec.put("dueDate", due[0].toString());
        rec.put("notes", notes.getText().toString().trim());
        rec.put("kind", DEADLINE_KINDS[Math.max(0, kind.getSelectedItemPosition())]);
        rec.put("done", Boolean.FALSE);
        repo.put("deadline", rec);
        Ui.toast(host, "Deadline added.");
        host.selectTab("deadlines");
      }
    });
    addCard.addView(addBtn);
    page.addView(addCard);

    List<Map<String, Object>> deadlines = repo.listByCase("deadline", caseId);
    Collections.sort(deadlines, new Comparator<Map<String, Object>>() {
      @Override public int compare(Map<String, Object> a, Map<String, Object> b) {
        boolean da = Json.bool(a, "done", false);
        boolean db = Json.bool(b, "done", false);
        if (da != db) return da ? 1 : -1;
        int c = Json.str(a, "dueDate").compareTo(Json.str(b, "dueDate"));
        if (c != 0) return c;
        return Long.compare(Json.lng(a, "createdAt", 0), Json.lng(b, "createdAt", 0));
      }
    });
    LinearLayout listCard = Ui.card(host);
    listCard.addView(Ui.cardTitle(host, "Deadlines (" + deadlines.size() + ")"));
    listCard.addView(Ui.gap(host, 6));
    if (deadlines.isEmpty()) {
      listCard.addView(Ui.hint(host, "No deadlines yet."));
    } else {
      for (final Map<String, Object> d : deadlines) {
        final String id = Json.str(d, "id");
        LinearLayout row = Ui.row(host);
        row.setPadding(0, Ui.dp(host, 4), 0, Ui.dp(host, 4));
        row.setGravity(Gravity.TOP);
        final CheckBox done = new CheckBox(host);
        done.setChecked(Json.bool(d, "done", false));
        done.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
          @Override public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
            Map<String, Object> fresh = repo.get("deadline", id);
            if (fresh != null) {
              fresh.put("done", Boolean.valueOf(isChecked));
              repo.put("deadline", fresh);
            }
          }
        });
        row.addView(done);
        LinearLayout main = Ui.col(host);
        boolean isDone = Json.bool(d, "done", false);
        main.addView(Ui.text(host, Json.str(d, "title", "Deadline"), 14, isDone ? Ui.MUTED : Ui.INK, true));
        LocalDate date = MainActivity.parseDate(Json.str(d, "dueDate"));
        String dueLine = date == null ? "No date" : "Due " + humanDate(date);
        long days = date == null ? 0 : MainActivity.daysUntil(date);
        TextView dueView = Ui.text(host, dueLine + (date == null || isDone ? "" : " · " + MainActivity.dueText(date)), 12.5f,
            isDone ? Ui.MUTED : (days < 0 ? Ui.DANGER : (days <= 7 ? Ui.WARN : Ui.INK2)), !isDone);
        main.addView(dueView);
        String noteText = Json.str(d, "notes");
        if (!noteText.isEmpty()) main.addView(Ui.hint(host, noteText));
        row.addView(main, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView del = Ui.text(host, "✕", 16, Ui.MUTED, false);
        del.setPadding(Ui.dp(host, 8), Ui.dp(host, 2), Ui.dp(host, 2), Ui.dp(host, 2));
        del.setOnClickListener(new View.OnClickListener() {
          @Override public void onClick(View v) {
            host.confirm("Delete deadline?", Json.str(d, "title", "This deadline"), new Runnable() {
              @Override public void run() {
                repo.delete("deadline", id);
                host.selectTab("deadlines");
              }
            });
          }
        });
        row.addView(del);
        listCard.addView(row);
      }
    }
    page.addView(listCard);
    page.addView(Ui.hint(host, Prompts.NOT_LEGAL_ADVICE));
    return host.scrollPage(page);
  }
}
