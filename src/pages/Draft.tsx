import { useEffect, useState } from 'react';
import type { CaseRecord } from '../types';
import type { CaseBundle } from '../lib/hooks';
import { Button, Card, Field, Icon, useToast } from '../components/ui';
import { buildDraftDocx, downloadBlob } from '../lib/docxExport';

const DEFAULT_BODY = `I. INTRODUCTION

1. State what this document is and what you ask the court to do.

II. BACKGROUND

2. Set out the dates and the record. Cite each document and page.

III. ARGUMENT

A. First point.

3. Give the reason. Quote the record where it helps.

IV. PRAYER FOR RELIEF

WHEREFORE, Petitioner asks the Court to grant the relief requested above.`;

export default function Draft({
  caseRec,
  bundle,
}: {
  caseRec: CaseRecord;
  bundle: CaseBundle;
}) {
  const toast = useToast();
  const storageKey = `draft:${caseRec.id}`;
  const [title, setTitle] = useState('PETITION FOR WRIT OF HABEAS CORPUS');
  const [body, setBody] = useState(DEFAULT_BODY);
  const [signerName, setSignerName] = useState(caseRec.parties[0]?.name || '');
  const [signerAddress, setSignerAddress] = useState('Street address\nCity, State ZIP\nPhone / email');
  const [serviceList, setServiceList] = useState('');
  const [certificate, setCertificate] = useState(true);
  const [withExhibits, setWithExhibits] = useState(true);
  const [busy, setBusy] = useState(false);

  useEffect(() => {
    const raw = localStorage.getItem(storageKey);
    if (!raw) return;
    try {
      const saved = JSON.parse(raw);
      if (saved.title) setTitle(saved.title);
      if (saved.body) setBody(saved.body);
      if (saved.signerName) setSignerName(saved.signerName);
      if (saved.signerAddress) setSignerAddress(saved.signerAddress);
      if (saved.serviceList) setServiceList(saved.serviceList);
    } catch {
      /* ignore a corrupt draft */
    }
  }, [storageKey]);

  useEffect(() => {
    const id = window.setTimeout(() => {
      localStorage.setItem(storageKey, JSON.stringify({ title, body, signerName, signerAddress, serviceList }));
    }, 500);
    return () => window.clearTimeout(id);
  }, [title, body, signerName, signerAddress, serviceList, storageKey]);

  function useLastAnswer() {
    const last = [...bundle.messages].reverse().find((m) => m.role === 'assistant');
    if (!last) {
      toast.push('No assistant answer yet. Ask in the Assistant tab first.');
      return;
    }
    setBody(last.content);
    toast.push('Loaded the last answer into the body. Edit before you file.');
  }

  async function exportDocx() {
    setBusy(true);
    try {
      const blob = await buildDraftDocx({
        court: caseRec.court,
        parties: caseRec.parties,
        caseNumber: caseRec.caseNumber,
        title,
        body,
        signerName,
        signerAddress,
        certificateOfService: certificate,
        serviceList,
        exhibits: withExhibits ? bundle.exhibits : undefined,
      });
      const safe = title.toLowerCase().replace(/[^a-z0-9]+/g, '-').slice(0, 60) || 'filing';
      downloadBlob(blob, `${safe}.docx`);
      toast.push('Word file built.');
    } catch (err) {
      toast.push(err instanceof Error ? err.message : 'Could not build the file.');
    } finally {
      setBusy(false);
    }
  }

  return (
    <div className="grid cols-3" style={{ alignItems: 'start' }}>
      <div style={{ gridColumn: 'span 2' }} className="stack">
        <Card
          title="Draft"
          action={
            <div className="row">
              <Button variant="ghost" size="small" onClick={useLastAnswer}>
                Use last answer
              </Button>
              <Button size="small" onClick={exportDocx} loading={busy}>
                <Icon name="download" /> Word file
              </Button>
            </div>
          }
        >
          <div className="stack">
            <Field label="Title">
              <input className="input" value={title} onChange={(e) => setTitle(e.target.value)} />
            </Field>
            <Field label="Body" hint="Blank line between paragraphs. Start a paragraph with 1. to get a legal numbering style.">
              <textarea
                className="textarea"
                style={{ minHeight: 420, fontFamily: 'var(--serif)', fontSize: 14.5, lineHeight: 1.6 }}
                value={body}
                onChange={(e) => setBody(e.target.value)}
              />
            </Field>
          </div>
        </Card>

        <Card title="Preview">
          <div className="doc-text" style={{ maxHeight: 420 }}>
            <div style={{ textAlign: 'center', fontWeight: 700, marginBottom: 18 }}>{caseRec.court.toUpperCase()}</div>
            <div style={{ marginBottom: 16 }}>
              <b>{caseRec.parties[0]?.name || 'Petitioner'}</b>, Petitioner,
              <div>v.</div>
              <b>{caseRec.parties[1]?.name || 'Respondent'}</b>, Respondent.
              <div style={{ textAlign: 'right', marginTop: 6 }}>Case No. {caseRec.caseNumber || '________'}</div>
            </div>
            <div style={{ textAlign: 'center', fontWeight: 700, textDecoration: 'underline', marginBottom: 18 }}>{title}</div>
            {body.split(/\n{2,}/).map((p, i) => (
              <p key={i} style={{ textIndent: /^\d+\./.test(p) ? 0 : 28, margin: '0 0 12px' }}>
                {p}
              </p>
            ))}
          </div>
        </Card>
      </div>

      <div className="stack">
        <Card title="Signature and service">
          <div className="stack">
            <Field label="Your name">
              <input className="input" value={signerName} onChange={(e) => setSignerName(e.target.value)} />
            </Field>
            <Field label="Block under signature">
              <textarea className="textarea" value={signerAddress} onChange={(e) => setSignerAddress(e.target.value)} />
            </Field>
            <label className="row" style={{ gap: 7, fontSize: 13 }}>
              <input type="checkbox" checked={certificate} onChange={(e) => setCertificate(e.target.checked)} />
              Add a certificate of service
            </label>
            {certificate ? (
              <Field label="Service list">
                <textarea
                  className="textarea"
                  value={serviceList}
                  onChange={(e) => setServiceList(e.target.value)}
                  placeholder="Jane Doe, Assistant Attorney General\nAddress\nBy CM/ECF and first-class mail"
                />
              </Field>
            ) : null}
            <label className="row" style={{ gap: 7, fontSize: 13 }}>
              <input type="checkbox" checked={withExhibits} onChange={(e) => setWithExhibits(e.target.checked)} />
              Add the index of exhibits ({bundle.exhibits.length})
            </label>
          </div>
        </Card>

        <Card title="Check before you file">
          <ul style={{ margin: 0, paddingLeft: 18, fontSize: 13, color: 'var(--ink-2)', lineHeight: 1.65 }}>
            <li>Every case citation is real and says what you claim.</li>
            <li>Every date comes from an order or a rule you have read.</li>
            <li>The caption matches the court’s format.</li>
            <li>You served every party the rules require.</li>
            <li>You checked the page limit and the local rule.</li>
          </ul>
        </Card>
      </div>
    </div>
  );
}
