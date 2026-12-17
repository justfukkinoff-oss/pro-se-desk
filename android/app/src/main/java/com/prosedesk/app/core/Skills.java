package com.prosedesk.app.core;

import java.util.ArrayList;
import java.util.List;

/** Built-in instructions that the user can attach to a chat. */
public final class Skills {
  private Skills() {}

  public static class Skill {
    public final String id;
    public final String name;
    public final String description;
    public final String system;
    public final String starter;

    Skill(String id, String name, String description, String system, String starter) {
      this.id = id;
      this.name = name;
      this.description = description;
      this.system = system;
      this.starter = starter;
    }
  }

  public static final List<Skill> ALL = new ArrayList<Skill>();
  public static final String[] DEFAULT_ENABLED = new String[] {"habeas-intake"};

  static {
    ALL.add(new Skill(
        "habeas-intake",
        "Habeas intake review",
        "Read the file and map custody, conviction, sentence, state remedies, and the AEDPA clock.",
        "Act as an intake clerk for a habeas matter. From the case record, list: custody status, the conviction and sentence, the court and date of judgment, each claim the user has raised, which claims were raised in state court, and every date that could start the one-year clock under 28 U.S.C. § 2244(d)(1). Mark each item as FOUND (with citation) or MISSING. End with a short list of records the user must obtain.",
        "Review my case file and complete the habeas intake. Tell me what is missing."));
    ALL.add(new Skill(
        "chronology",
        "Chronology builder",
        "Build a dated timeline from the documents, with a source for every entry.",
        "Build a chronological table of events. Use only dates that appear in the record. Columns: date, event, source [Doc, p. N]. Sort oldest first. Do not guess a date. At the end, list any date that conflicts between documents.",
        "Build a chronology of this case from the documents."));
    ALL.add(new Skill(
        "motion-draft",
        "Motion drafter",
        "Draft a motion in plain English with a caption, facts from the record, argument and prayer.",
        "Draft a court filing for a self-represented litigant. Structure: caption, title, introduction, statement of facts (cite the record for each fact), argument (one heading per point), conclusion and prayer for relief, signature block, certificate of service. Use plain English and short paragraphs. Do not invent authorities. If a legal standard is needed but not in the record, write [AUTHORITY NEEDED: describe what to look up].",
        "Draft my response to the state's motion to dismiss."));
    ALL.add(new Skill(
        "citation-check",
        "Citation check",
        "List every authority in the file and flag each one that needs checking.",
        "List every case, statute and rule that appears in the provided passages. For each: quote the sentence that uses it, give the source, and state whether the document itself provides a citation that can be checked. Flag any proposition that appears without an authority. Do not claim a case says something unless the record quotes it.",
        "List every authority in my documents and flag what I must verify."));
    ALL.add(new Skill(
        "exhaustion",
        "Exhaustion review",
        "Check each claim for state-court exhaustion and procedural default risk.",
        "For each claim in this case, state whether the record shows it was presented to the state courts, how it was decided, and whether the record shows a procedural default. Cite the record for each conclusion. If the record is silent, say SILENT and name the document that would resolve it. End with a risk table: claim / exhaustion / default risk / next record to get.",
        "Review exhaustion and procedural default for each of my claims."));
    ALL.add(new Skill(
        "plain-language",
        "Plain-language explainer",
        "Explain an order or filing in plain English and what it asks of you.",
        "Explain the selected material in plain English at a 9th-grade reading level. Say what the document is, what the court decided or ordered, what it requires of the user, and any date it sets. Quote the operative sentence. Keep it under 300 words.",
        "Explain this order to me in plain English."));
    ALL.add(new Skill(
        "deadline-audit",
        "Deadline audit",
        "Find every deadline the record mentions and compare it with the deadline list.",
        "Extract every date and deadline mentioned in the passages. For each, give the date, what triggers it, the source, and whether it is already in the user's deadline list. Flag any deadline in the record that has no entry in the list.",
        "Audit my deadlines against the record."));
  }

  public static Skill find(String id) {
    if (id == null) return null;
    for (Skill s : ALL) if (s.id.equals(id)) return s;
    return null;
  }
}
