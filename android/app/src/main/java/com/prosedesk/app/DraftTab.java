package com.prosedesk.app;

import android.content.Intent;
import android.text.InputType;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.prosedesk.app.core.Json;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Draft tab: write a filing as text, load the last chat answer, save on device or share the text. */
final class DraftTab {
  private final CaseActivity host;
  private final Repo repo;
  private final String caseId;

  private static final String DEFAULT_DRAFT_BODY =
      "I. INTRODUCTION\n\n"
          + "1. State what this document is and what you ask the court to do.\n\n"
          + "II. BACKGROUND\n\n"
          + "2. Set out the dates and the record. Cite each document and page.\n\n"
          + "III. ARGUMENT\n\n"
          + "A. First point.\n\n"
          + "3. Give the reason. Quote the record where it helps.\n\n"
          + "IV. PRAYER FOR RELIEF\n\n"
          + "WHEREFORE, Petitioner asks the Court to grant the relief requested above.";

  DraftTab(CaseActivity host) {
    this.host = host;
    this.repo = host.repo;
    this.caseId = host.caseId;
  }

  ScrollView build() {
    LinearLayout page = Ui.page(host);
    final String draftId = "draft-" + caseId;
    Map<String, Object> draft = repo.get("draft", draftId);
    LinearLayout card = Ui.card(host);
    card.addView(Ui.cardTitle(host, "Draft"));
    card.addView(Ui.gap(host, 4));
    card.addView(Ui.hint(host, "Write or paste your own filing. Save it on this phone, load your last chat answer, or share the text with another app."));
    final EditText title = Ui.input(host, "Document title", draft == null ? "PETITION FOR WRIT OF HABEAS CORPUS" : Json.str(draft, "title", "PETITION FOR WRIT OF HABEAS CORPUS"), InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS);
    Ui.addField(card, host, "Title", title);
    final EditText body = Ui.multiInput(host, "Write the body here…", draft == null ? DEFAULT_DRAFT_BODY : Json.str(draft, "body", DEFAULT_DRAFT_BODY), 12);
    body.setMinLines(14);
    body.setMaxLines(40);
    body.setTextSize(14);
    body.setLineSpacing(0, 1.25f);
    Ui.addField(card, host, "Body", body);

    LinearLayout row1 = Ui.row(host);
    Button save = Ui.smallButton(host, "Save draft", true);
    Button last = Ui.smallButton(host, "Use last answer", false);
    row1.addView(save);
    row1.addView(Ui.hgap(host, 6));
    row1.addView(last);
    card.addView(Ui.gap(host, 10));
    card.addView(row1);
    card.addView(Ui.gap(host, 8));
    Button share = Ui.smallButton(host, "Share text", false);
    card.addView(share);

    save.setOnClickListener(new View.OnClickListener() {
      @Override public void onClick(View v) {
        Map<String, Object> rec = new LinkedHashMap<String, Object>();
        rec.put("id", draftId);
        rec.put("caseId", caseId);
        rec.put("title", title.getText().toString().trim());
        rec.put("body", body.getText().toString());
        repo.put("draft", rec);
        Ui.toast(host, "Draft saved on this phone.");
      }
    });
    last.setOnClickListener(new View.OnClickListener() {
      @Override public void onClick(View v) {
        Map<String, Object> assistant = lastAssistantMessage();
        if (assistant == null) {
          Ui.toast(host, "No assistant answer yet. Ask in the Assistant tab first.");
          return;
        }
        body.setText(Json.str(assistant, "content"));
        Ui.toast(host, "Last answer loaded. Edit it before you file.");
      }
    });
    share.setOnClickListener(new View.OnClickListener() {
      @Override public void onClick(View v) {
        StringBuilder sb = new StringBuilder();
        String court = Json.str(host.caseRec, "court");
        if (!court.isEmpty()) sb.append(court.toUpperCase(Locale.ROOT)).append("\n\n");
        String petitioner = host.partyName(host.caseRec, "petition");
        String respondent = host.partyName(host.caseRec, "respondent");
        if (!petitioner.isEmpty() || !respondent.isEmpty()) {
          sb.append(petitioner.isEmpty() ? "Petitioner" : petitioner).append(", Petitioner,\nv.\n")
              .append(respondent.isEmpty() ? "Respondent" : respondent).append(", Respondent.\n");
          String num = Json.str(host.caseRec, "caseNumber");
          if (!num.isEmpty()) sb.append("Case No. ").append(num).append("\n");
          sb.append('\n');
        }
        String docTitle = title.getText().toString().trim();
        if (!docTitle.isEmpty()) sb.append(docTitle).append("\n\n");
        sb.append(body.getText().toString());
        sb.append("\n\n").append(Prompts.NOT_LEGAL_ADVICE);
        Intent send = new Intent(Intent.ACTION_SEND);
        send.setType("text/plain");
        send.putExtra(Intent.EXTRA_SUBJECT, docTitle);
        send.putExtra(Intent.EXTRA_TEXT, sb.toString());
        try {
          host.startActivity(Intent.createChooser(send, "Share draft"));
        } catch (Exception e) {
          Ui.toast(host, "No app is available to share text.");
        }
      }
    });
    page.addView(card);

    LinearLayout check = Ui.card(host);
    check.addView(Ui.cardTitle(host, "Check before you file"));
    check.addView(Ui.gap(host, 4));
    String[] items = {
      "Every case citation is real and says what you claim.",
      "Every date comes from an order or a rule you have read.",
      "The caption matches the court's format.",
      "You served every party the rules require.",
      "You checked the page limit and the local rule."
    };
    for (String item : items) {
      TextView line = Ui.text(host, "•  " + item, 13, Ui.INK2, false);
      line.setPadding(0, Ui.dp(host, 3), 0, Ui.dp(host, 3));
      check.addView(line);
    }
    page.addView(check);
    page.addView(Ui.hint(host, Prompts.NOT_LEGAL_ADVICE));
    return host.scrollPage(page);
  }

  private Map<String, Object> lastAssistantMessage() {
    List<Map<String, Object>> messages = repo.listByCase("message", caseId);
    Map<String, Object> last = null;
    long lastAt = Long.MIN_VALUE;
    for (Map<String, Object> m : messages) {
      if (!"assistant".equals(Json.str(m, "role"))) continue;
      long at = Json.lng(m, "createdAt", 0);
      if (at >= lastAt) {
        last = m;
        lastAt = at;
      }
    }
    return last;
  }
}
