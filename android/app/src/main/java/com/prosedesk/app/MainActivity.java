package com.prosedesk.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.os.Bundle;
import android.text.InputType;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;

import com.prosedesk.app.core.Json;
import com.prosedesk.app.core.Provider;

import java.time.LocalDate;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Home screen: case list, new case, demo case and the next deadlines across all cases. */
public class MainActivity extends Activity {
  private Repo repo;
  private Prefs prefs;
  private LinearLayout content;

  @Override protected void onCreate(Bundle savedInstanceState) {
    super.onCreate(savedInstanceState);
    repo = Repo.get(this);
    prefs = new Prefs(this);
    LinearLayout root = Ui.col(this);
    root.setBackgroundColor(Ui.BG);
    root.addView(Ui.topBar(this, "Pro Se Desk", "Native Android case file", null, "Settings", new Runnable() {
      @Override public void run() {
        startActivity(new Intent(MainActivity.this, SettingsActivity.class));
      }
    }));
    ScrollView scroll = Ui.scroll(this);
    content = Ui.page(this);
    scroll.addView(content);
    root.addView(scroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
    setContentView(root);
  }

  @Override protected void onResume() {
    super.onResume();
    render();
  }

  private void render() {
    content.removeAllViews();
    List<Provider> providers = new ArrayList<Provider>();
    for (Map<String, Object> m : repo.list("provider")) providers.add(Provider.fromMap(m));
    List<Map<String, Object>> cases = repo.list("case");
    Collections.sort(cases, new Comparator<Map<String, Object>>() {
      @Override public int compare(Map<String, Object> a, Map<String, Object> b) {
        return Long.compare(Json.lng(b, "updatedAt", 0), Json.lng(a, "updatedAt", 0));
      }
    });
    List<Map<String, Object>> deadlines = openDeadlines();

    if (providers.isEmpty()) {
      LinearLayout setup = Ui.card(this);
      setup.setBackground(Ui.round(Ui.SOFT_BLUE, 14, this, Ui.LIGHT_BLUE, 1));
      setup.addView(Ui.cardTitle(this, "First: connect a model"));
      setup.addView(Ui.gap(this, 4));
      setup.addView(Ui.text(this, "Add a provider and API key in Settings, then pick a model. Chat works without any browser.", 13, Ui.INK2, false));
      setup.addView(Ui.gap(this, 10));
      setup.addView(Ui.button(this, "Open Settings", true), Ui.matchWrap());
      final SettingsOrHome openSettings = new SettingsOrHome(this);
      setup.getChildAt(setup.getChildCount() - 1).setOnClickListener(new View.OnClickListener() {
        @Override public void onClick(View v) { openSettings.open(); }
      });
      content.addView(setup);
    }

    LinearLayout head = Ui.row(this);
    head.setPadding(0, Ui.dp(this, 2), 0, Ui.dp(this, 8));
    TextView h = Ui.title(this, "Your cases");
    head.addView(h, Ui.weightWrap(1));
    LinearLayout headButtons = Ui.row(this);
    android.widget.Button demo = Ui.smallButton(this, "Demo", false);
    demo.setOnClickListener(new View.OnClickListener() {
      @Override public void onClick(View v) { openDemoCase(); }
    });
    android.widget.Button add = Ui.smallButton(this, "New case", true);
    add.setOnClickListener(new View.OnClickListener() {
      @Override public void onClick(View v) { showNewCaseDialog(); }
    });
    headButtons.addView(demo);
    headButtons.addView(Ui.hgap(this, 6));
    headButtons.addView(add);
    head.addView(headButtons);
    content.addView(head);

    if (cases.isEmpty()) {
      LinearLayout start = Ui.card(this);
      start.addView(Ui.cardTitle(this, "Start here"));
      start.addView(Ui.gap(this, 6));
      start.addView(Ui.text(this, "Make a case, then add the filings, orders and letters you have. The app reads them, finds the text, and keeps a searchable record on this phone.", 13.5f, Ui.INK2, false));
      start.addView(Ui.gap(this, 12));
      LinearLayout buttons = Ui.row(this);
      android.widget.Button newBtn = Ui.button(this, "New case", true);
      newBtn.setOnClickListener(new View.OnClickListener() {
        @Override public void onClick(View v) { showNewCaseDialog(); }
      });
      android.widget.Button demoBtn = Ui.button(this, "Open demo case", false);
      demoBtn.setOnClickListener(new View.OnClickListener() {
        @Override public void onClick(View v) { openDemoCase(); }
      });
      buttons.addView(newBtn);
      buttons.addView(Ui.hgap(this, 8));
      buttons.addView(demoBtn);
      start.addView(buttons);
      content.addView(start);
    } else {
      for (final Map<String, Object> c : cases) {
        content.addView(caseCard(c, deadlines));
      }
    }

    if (!deadlines.isEmpty()) {
      LinearLayout due = Ui.card(this);
      due.addView(Ui.cardTitle(this, "Next deadlines"));
      due.addView(Ui.gap(this, 4));
      int shown = 0;
      for (final Map<String, Object> d : deadlines) {
        if (shown >= 6) break;
        shown++;
        LinearLayout row = Ui.row(this);
        row.setPadding(0, Ui.dp(this, 7), 0, Ui.dp(this, 7));
        LinearLayout main = Ui.col(this);
        TextView t = Ui.text(this, Json.str(d, "title", "Deadline"), 13.5f, Ui.INK, true);
        main.addView(t);
        String caseTitle = Json.str(repo.get("case", Json.str(d, "caseId")), "title", "Case");
        main.addView(Ui.hint(this, caseTitle));
        row.addView(main, Ui.weightWrap(1));
        LocalDate date = parseDate(Json.str(d, "dueDate"));
        row.addView(statusPill(dueText(date), date != null && daysUntil(date) < 0 ? Ui.DANGER : Ui.WARN, date != null && daysUntil(date) < 0 ? Ui.DANGER_BG : Ui.WARN_BG));
        row.setOnClickListener(new View.OnClickListener() {
          @Override public void onClick(View v) {
            openCase(Json.str(d, "caseId"), "deadlines");
          }
        });
        due.addView(row);
      }
      content.addView(due);
    }

    LinearLayout note = Ui.card(this);
    note.addView(Ui.cardTitle(this, "How this app works"));
    note.addView(Ui.gap(this, 5));
    note.addView(Ui.text(this, "All records stay in a private database on this phone. Text goes out only to the model endpoint and MCP servers you add. There is no account, no server and no WebView.", 13, Ui.INK2, false));
    content.addView(note);

    content.addView(Ui.hint(this, Prompts.NOT_LEGAL_ADVICE));
  }

  private static final class SettingsOrHome {
    private final Activity activity;
    SettingsOrHome(Activity activity) { this.activity = activity; }
    void open() { activity.startActivity(new Intent(activity, SettingsActivity.class)); }
  }

  private View caseCard(final Map<String, Object> c, List<Map<String, Object>> deadlines) {
    LinearLayout card = Ui.card(this);
    card.setClickable(true);
    card.setFocusable(true);
    card.setOnClickListener(new View.OnClickListener() {
      @Override public void onClick(View v) {
        openCase(Json.str(c, "id"), "overview");
      }
    });
    LinearLayout top = Ui.row(this);
    String status = Json.str(c, "status", "active");
    top.addView(statusPill(status, "active".equals(status) ? Ui.OK : Ui.INK2, "active".equals(status) ? Ui.OK_BG : Ui.CHIP));
    String next = "";
    for (Map<String, Object> d : deadlines) {
      if (Json.str(d, "caseId").equals(Json.str(c, "id"))) {
        LocalDate date = parseDate(Json.str(d, "dueDate"));
        next = "Next: " + Json.str(d, "title", "Deadline") + (date == null ? "" : " · " + date);
        break;
      }
    }
    if (next.isEmpty()) next = "No open deadlines";
    TextView nextView = Ui.hint(this, next);
    top.addView(nextView, Ui.weightWrap(1));
    TextView arrow = Ui.text(this, "›", 22, Ui.MUTED, false);
    top.addView(arrow);
    card.addView(top);
    card.addView(Ui.gap(this, 5));
    TextView title = Ui.text(this, Json.str(c, "title", "Untitled case"), 17, Ui.INK, true);
    card.addView(title);
    String court = Json.str(c, "court");
    if (!court.isEmpty()) card.addView(Ui.text(this, court, 13, Ui.INK2, false));
    String number = Json.str(c, "caseNumber");
    if (!number.isEmpty()) card.addView(Ui.text(this, "No. " + number, 12.5f, Ui.MUTED, false));
    return card;
  }

  private TextView statusPill(String text, int fg, int bg) {
    TextView v = Ui.text(this, text, 11, fg, true);
    v.setBackground(Ui.round(bg, 20, this, bg, 0));
    v.setPadding(Ui.dp(this, 8), Ui.dp(this, 3), Ui.dp(this, 8), Ui.dp(this, 3));
    v.setAllCaps(false);
    return v;
  }

  private List<Map<String, Object>> openDeadlines() {
    List<Map<String, Object>> out = new ArrayList<Map<String, Object>>();
    for (Map<String, Object> d : repo.list("deadline")) {
      if (!Json.bool(d, "done", false)) out.add(d);
    }
    Collections.sort(out, new Comparator<Map<String, Object>>() {
      @Override public int compare(Map<String, Object> a, Map<String, Object> b) {
        return Json.str(a, "dueDate").compareTo(Json.str(b, "dueDate"));
      }
    });
    return out;
  }

  private void openCase(String caseId, String tab) {
    if (caseId == null || caseId.isEmpty()) return;
    Intent i = new Intent(this, CaseActivity.class);
    i.putExtra(CaseActivity.EXTRA_CASE_ID, caseId);
    i.putExtra(CaseActivity.EXTRA_TAB, tab);
    startActivity(i);
  }

  private void showNewCaseDialog() {
    final LinearLayout box = Ui.col(this);
    box.setPadding(Ui.dp(this, 20), Ui.dp(this, 4), Ui.dp(this, 20), Ui.dp(this, 4));
    final EditText title = Ui.input(this, "Smith v. Warden", "", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
    final EditText court = Ui.input(this, "U.S. District Court, N.D. Ga.", "", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
    final EditText number = Ui.input(this, "1:24-cv-01234", "", InputType.TYPE_CLASS_TEXT);
    final Spinner type = new Spinner(this);
    List<String> labels = new ArrayList<String>();
    for (String value : Ui.CASE_TYPES) labels.add(Ui.caseTypeLabel(value));
    ArrayAdapter<String> adapter = new ArrayAdapter<String>(this, android.R.layout.simple_spinner_item, labels);
    adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
    type.setAdapter(adapter);
    final EditText petitioner = Ui.input(this, "Your name", "", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS);
    final EditText respondent = Ui.input(this, "Warden / State / United States", "", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS);
    final EditText judge = Ui.input(this, "Judge (optional)", "", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS);
    final EditText custody = Ui.input(this, "Facility, or release status", "", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
    final EditText summary = Ui.multiInput(this, "What this case is about, in your own words.", "", 3);

    Ui.addField(box, this, "Case title", title);
    Ui.addField(box, this, "Court", court);
    Ui.addField(box, this, "Case number", number);
    box.addView(Ui.label(this, "Case type"));
    box.addView(type, Ui.matchWrap());
    Ui.addField(box, this, "You (petitioner)", petitioner);
    Ui.addField(box, this, "Respondent", respondent);
    Ui.addField(box, this, "Judge", judge);
    Ui.addField(box, this, "Custody", custody);
    Ui.addField(box, this, "Short summary", summary);

    ScrollView scroll = new ScrollView(this);
    scroll.addView(box);

    final AlertDialog dialog = new AlertDialog.Builder(this)
        .setTitle("New case")
        .setView(scroll)
        .setPositiveButton("Create case", null)
        .setNegativeButton("Cancel", null)
        .create();
    dialog.show();
    dialog.getButton(DialogInterface.BUTTON_POSITIVE).setOnClickListener(new View.OnClickListener() {
      @Override public void onClick(View v) {
        String t = title.getText().toString().trim();
        if (t.isEmpty()) {
          title.setError("Give the case a title.");
          title.requestFocus();
          return;
        }
        Map<String, Object> c = new LinkedHashMap<String, Object>();
        c.put("title", t);
        c.put("court", court.getText().toString().trim());
        c.put("caseNumber", number.getText().toString().trim());
        c.put("judge", judge.getText().toString().trim());
        c.put("caseType", Ui.CASE_TYPES[Math.max(0, type.getSelectedItemPosition())]);
        c.put("status", "active");
        c.put("custody", custody.getText().toString().trim());
        c.put("summary", summary.getText().toString().trim());
        List<Object> parties = new ArrayList<Object>();
        String p = petitioner.getText().toString().trim();
        String r = respondent.getText().toString().trim();
        if (!p.isEmpty()) parties.add(Json.map("role", "Petitioner", "name", p));
        if (!r.isEmpty()) parties.add(Json.map("role", "Respondent", "name", r));
        c.put("parties", parties);
        Map<String, Object> saved = repo.put("case", c);
        dialog.dismiss();
        openCase(Json.str(saved, "id"), "overview");
      }
    });
  }

  private void openDemoCase() {
    for (Map<String, Object> existing : repo.list("case")) {
      if (Json.str(existing, "title").startsWith("Sample v. Warden")) {
        openCase(Json.str(existing, "id"), "overview");
        return;
      }
    }
    Map<String, Object> c = new LinkedHashMap<String, Object>();
    c.put("title", "Sample v. Warden — § 2254 petition");
    c.put("court", "United States District Court, Northern District of Georgia, Atlanta Division");
    c.put("caseNumber", "1:24-cv-01234-ABC");
    c.put("judge", "Hon. Ada Bennett");
    c.put("caseType", "habeas-2254");
    c.put("status", "active");
    c.put("custody", "State custody — Georgia State Prison");
    c.put("summary", "Demo file. Two grounds: an unrecorded custodial statement and ineffective assistance of trial counsel. Respondent moved to dismiss on a timeliness theory.");
    List<Object> parties = new ArrayList<Object>();
    parties.add(Json.map("role", "Petitioner", "name", "John Q. Sample"));
    parties.add(Json.map("role", "Respondent", "name", "Warden, Georgia Department of Corrections"));
    c.put("parties", parties);
    Map<String, Object> savedCase = repo.put("case", c);
    String caseId = Json.str(savedCase, "id");

    String docName = "Petition for Writ of Habeas Corpus.txt";
    Map<String, Object> doc = new LinkedHashMap<String, Object>();
    doc.put("caseId", caseId);
    doc.put("name", docName);
    doc.put("text", DEMO_TEXT);
    doc.put("charCount", Integer.valueOf(DEMO_TEXT.length()));
    Map<String, Object> savedDoc = repo.put("document", doc);
    String docId = Json.str(savedDoc, "id");
    int ord = 0;
    for (TextIndex.Piece piece : TextIndex.chunk(DEMO_TEXT)) {
      Map<String, Object> chunk = new LinkedHashMap<String, Object>();
      chunk.put("caseId", caseId);
      chunk.put("docId", docId);
      chunk.put("docName", docName);
      chunk.put("page", Integer.valueOf(piece.page));
      chunk.put("ord", Integer.valueOf(ord++));
      chunk.put("text", piece.text);
      repo.put("chunk", chunk);
    }

    Map<String, Object> deadline = new LinkedHashMap<String, Object>();
    deadline.put("caseId", caseId);
    deadline.put("title", "Response to motion to dismiss");
    deadline.put("dueDate", LocalDate.now().plusDays(7).toString());
    deadline.put("notes", "Demo entry. Confirm the date in the order and the local rule.");
    deadline.put("kind", "court");
    deadline.put("done", Boolean.FALSE);
    repo.put("deadline", deadline);

    Map<String, Object> memory = new LinkedHashMap<String, Object>();
    memory.put("caseId", caseId);
    memory.put("text", "State habeas petition filed 2022-09-14 and still pending, so the AEDPA clock is tolled while it is pending (28 U.S.C. § 2244(d)(2)).");
    memory.put("kind", "holding");
    memory.put("importance", Integer.valueOf(5));
    repo.put("memory", memory);

    openCase(caseId, "overview");
  }

  static LocalDate parseDate(String iso) {
    if (iso == null) return null;
    try { return LocalDate.parse(iso.trim()); } catch (Exception e) { return null; }
  }

  static long daysUntil(LocalDate date) {
    if (date == null) return 0;
    return java.time.temporal.ChronoUnit.DAYS.between(LocalDate.now(), date);
  }

  static String dueText(LocalDate date) {
    if (date == null) return "No date";
    long days = daysUntil(date);
    if (days < 0) return Math.abs(days) + "d overdue";
    if (days == 0) return "due today";
    if (days == 1) return "due tomorrow";
    return "in " + days + "d";
  }

  private static final String DEMO_TEXT =
      "IN THE UNITED STATES DISTRICT COURT\n"
          + "FOR THE NORTHERN DISTRICT OF GEORGIA\n"
          + "ATLANTA DIVISION\n\n"
          + "JOHN Q. SAMPLE,\nPetitioner,\nv.\nWARDEN, GEORGIA DEPARTMENT OF CORRECTIONS,\nRespondent.\n\n"
          + "Case No. 1:24-cv-01234-ABC\n\n"
          + "PETITION FOR WRIT OF HABEAS CORPUS UNDER 28 U.S.C. § 2254\n\n"
          + "I. INTRODUCTION\n\n"
          + "1. Petitioner John Q. Sample is a state prisoner in custody at the Georgia State Prison. He was convicted after a jury trial in the Superior Court of Fulton County on March 3, 2019. He challenges his conviction on two grounds: the trial court admitted an unrecorded custodial statement, and his trial counsel failed to call an alibi witness.\n\n"
          + "II. BACKGROUND\n\n"
          + "2. The conviction and sentence were entered on March 3, 2019. The Superior Court denied Petitioner's motion for a new trial on June 12, 2021. The Georgia Court of Appeals affirmed on February 8, 2022. The Supreme Court of Georgia denied certiorari on May 2, 2022.\n\n"
          + "3. On September 14, 2022, Petitioner filed a state habeas petition in the Superior Court of Butts County. That petition remains pending.\n\n"
          + "4. Respondent served an answer and a motion to dismiss on October 4, 2024. Respondent argues that the petition is time-barred under 28 U.S.C. § 2244(d).\n\f"
          + "III. ARGUMENT\n\n"
          + "A. The one-year period was tolled.\n\n"
          + "5. Under 28 U.S.C. § 2244(d)(2), time does not count while a properly filed state post-conviction application is pending. Petitioner's state habeas petition was filed on September 14, 2022, well within one year of the May 2, 2022 state certiorari denial.\n\n"
          + "B. Claim two was not exhausted.\n\n"
          + "6. Petitioner did not raise the ineffective assistance of counsel claim in the state habeas petition. The record at Doc 3, page 4 shows that the claim appears only in the motion for a new trial.\n\n"
          + "IV. PRAYER FOR RELIEF\n\n"
          + "WHEREFORE, Petitioner asks the Court to grant the petition, vacate the conviction, or in the alternative stay these proceedings during exhaustion.\n\n"
          + "Respectfully submitted,\n/s/ John Q. Sample\nJohn Q. Sample, pro se\nID #123456\nGeorgia State Prison";
}
