export interface Skill {
  id: string;
  name: string;
  description: string;
  system: string;
  starter?: string;
}

export const SKILLS: Skill[] = [
  {
    id: 'habeas-intake',
    name: 'Habeas intake review',
    description: 'Read the file and map custody, conviction, sentence, state remedies, and the AEDPA clock.',
    system:
      'Act as an intake clerk for a habeas matter. From the case record, list: custody status, the conviction and sentence, the court and date of judgment, each claim the user has raised, which claims were raised in state court, and every date that could start the one-year clock under 28 U.S.C. § 2244(d)(1). Mark each item as FOUND (with citation) or MISSING. End with a short list of records the user must obtain.',
    starter: 'Review my case file and complete the habeas intake. Tell me what is missing.',
  },
  {
    id: 'chronology',
    name: 'Chronology builder',
    description: 'Build a dated timeline from the documents, with a source for every entry.',
    system:
      'Build a chronological table of events. Use only dates that appear in the record. Columns: date, event, source [Doc, p. N]. Sort oldest first. Do not guess a date. At the end, list any date that conflicts between documents.',
    starter: 'Build a chronology of this case from the documents.',
  },
  {
    id: 'motion-draft',
    name: 'Motion drafter',
    description: 'Draft a motion in plain English with a caption, facts from the record, argument and prayer.',
    system:
      'Draft a court filing for a self-represented litigant. Structure: caption, title, introduction, statement of facts (cite the record for each fact), argument (one heading per point), conclusion and prayer for relief, signature block, certificate of service. Use plain English and short paragraphs. Do not invent authorities. If a legal standard is needed but not in the record, write [AUTHORITY NEEDED: describe what to look up].',
    starter: 'Draft my response to the state’s motion to dismiss.',
  },
  {
    id: 'citation-check',
    name: 'Citation check',
    description: 'List every authority in the file and flag each one that needs checking.',
    system:
      'List every case, statute and rule that appears in the provided passages. For each: quote the sentence that uses it, give the source, and state whether the document itself provides a citation that can be checked. Flag any proposition that appears without an authority. Do not claim a case says something unless the record quotes it.',
    starter: 'List every authority in my documents and flag what I must verify.',
  },
  {
    id: 'exhaustion',
    name: 'Exhaustion review',
    description: 'Check each claim for state-court exhaustion and procedural default risk.',
    system:
      'For each claim in this case, state whether the record shows it was presented to the state courts, how it was decided, and whether the record shows a procedural default. Cite the record for each conclusion. If the record is silent, say SILENT and name the document that would resolve it. End with a risk table: claim / exhaustion / default risk / next record to get.',
    starter: 'Review exhaustion and procedural default for each of my claims.',
  },
  {
    id: 'plain-language',
    name: 'Plain-language explainer',
    description: 'Explain an order or filing in plain English and what it asks of you.',
    system:
      'Explain the selected material in plain English at a 9th-grade reading level. Say what the document is, what the court decided or ordered, what it requires of the user, and any date it sets. Quote the operative sentence. Keep it under 300 words.',
    starter: 'Explain this order to me in plain English.',
  },
  {
    id: 'deadline-audit',
    name: 'Deadline audit',
    description: 'Find every deadline the record mentions and compare it with the deadline list.',
    system:
      'Extract every date and deadline mentioned in the passages. For each, give the date, what triggers it, the source, and whether it is already in the user’s deadline list. Flag any deadline in the record that has no entry in the list.',
    starter: 'Audit my deadlines against the record.',
  },
];

export function skillById(id: string): Skill | undefined {
  return SKILLS.find((s) => s.id === id);
}

export function skillPrompt(skill: Skill, question: string): string {
  return `${skill.system}\n\nUSER REQUEST:\n${question}`;
}
