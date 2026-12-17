import { useRef, useState } from 'react';
import type { DocumentRecord, PageRecord, Settings } from '../types';
import { Badge, Button, Card, EmptyState, Field, Icon, Modal, Progress, useToast } from '../components/ui';
import { byCase, get, put, remove } from '../lib/db';
import { ingest } from '../lib/ingest/pipeline';
import { resolveEmbedConfig } from '../lib/embed';
import { formatDate } from '../lib/legal';
import { invalidateCase } from '../lib/search';

interface Entry {
  key: string;
  name: string;
  pct: number;
  stage: string;
  message: string;
  docId?: string;
}

export default function Documents({
  caseId,
  docs,
  settings,
  focusDocId,
  onClearFocus,
  reload,
}: {
  caseId: string;
  docs: DocumentRecord[];
  settings: Settings;
  focusDocId?: string;
  onClearFocus: () => void;
  reload: () => void;
}) {
  const toast = useToast();
  const fileRef = useRef<HTMLInputElement>(null);
  const [over, setOver] = useState(false);
  const [entries, setEntries] = useState<Entry[]>([]);
  const [pasting, setPasting] = useState(false);
  const [pasteName, setPasteName] = useState('');
  const [pasteText, setPasteText] = useState('');
  const selected = docs.find((d) => d.id === focusDocId);

  async function runFiles(files: File[]) {
    const embed = await resolveEmbedConfig(settings);
    for (const file of files) {
      const key = file.name + ':' + Math.random().toString(36).slice(2);
      setEntries((prev) => [...prev, { key, name: file.name, pct: 0, stage: 'queued', message: 'Queued' }]);
      try {
        await ingest({
          caseId,
          file,
          embed,
          onProgress: (p) =>
            setEntries((prev) =>
              prev.map((e) =>
                e.key === key ? { ...e, pct: p.pct, stage: p.stage, message: p.message, docId: p.docId } : e
              )
            )
        });
      } catch (err) {
        setEntries((prev) =>
          prev.map((e) =>
            e.key === key ? { ...e, stage: 'error', message: err instanceof Error ? err.message : 'Failed' } : e
          )
        );
      }
    }
    setEntries((prev) => prev.filter((e) => e.stage !== 'ready'));
    reload();
    toast.push('Ingestion finished.');
  }

  async function runPaste() {
    if (!pasteText.trim()) return;
    setPasting(false);
    const embed = await resolveEmbedConfig(settings);
    const key = 'paste:' + Math.random().toString(36).slice(2);
    setEntries((prev) => [...prev, { key, name: pasteName || 'Pasted text', pct: 0, stage: 'queued', message: 'Queued' }]);
    await ingest({
      caseId,
      pasteText,
      name: pasteName || 'Pasted text',
      embed,
      onProgress: (p) =>
        setEntries((prev) => prev.map((e) => (e.key === key ? { ...e, pct: p.pct, stage: p.stage, message: p.message } : e))),
    });
    setEntries((prev) => prev.filter((e) => e.stage !== 'ready'));
    setPasteText('');
    setPasteName('');
    reload();
  }

  return (
    <>
      <div className="grid cols-3">
        <div style={{ gridColumn: 'span 2' }} className="stack">
          <Card
            title="Documents"
            action={
              <div className="row">
                <Button variant="ghost" size="small" onClick={() => setPasting(true)}>
                  Paste text
                </Button>
                <Button size="small" onClick={() => fileRef.current?.click()}>
                  <Icon name="plus" /> Add files
                </Button>
              </div>
            }
          >
            <div
              className={'drop' + (over ? ' over' : '')}
              onDragOver={(e) => {
                e.preventDefault();
                setOver(true);
              }}
              onDragLeave={() => setOver(false)}
              onDrop={(e) => {
                e.preventDefault();
                setOver(false);
                const files = Array.from(e.dataTransfer.files || []);
                if (files.length) void runFiles(files);
              }}
              onClick={() => fileRef.current?.click()}
            >
              <Icon name="folder" size={22} />
              <div style={{ fontWeight: 600, marginTop: 6 }}>Drop files here, or tap to choose</div>
              <div className="hint" style={{ marginTop: 3 }}>
                PDF, DOCX, TXT, MD, HTML, JPG, PNG, WEBP. Scans without a text layer go through OCR.
              </div>
            </div>
            <input
              ref={fileRef}
              type="file"
              multiple
              hidden
              accept=".pdf,.docx,.txt,.md,.markdown,.html,.htm,.rtf,image/*"
              onChange={(e) => {
                const files = Array.from(e.target.files || []);
                e.target.value = '';
                if (files.length) void runFiles(files);
              }}
            />

            {entries.length ? (
              <div className="stack" style={{ marginTop: 14 }}>
                {entries.map((e) => (
                  <div key={e.key}>
                    <div className="row between" style={{ fontSize: 12.5, marginBottom: 4 }}>
                      <span style={{ fontWeight: 600 }}>{e.name}</span>
                      <span className="hint">
                        {e.stage} · {e.message}
                      </span>
                    </div>
                    <Progress value={e.pct} />
                  </div>
                ))}
              </div>
            ) : null}

            <div className="list" style={{ marginTop: 16 }}>
              {docs.length === 0 ? (
                <EmptyState title="No documents yet">
                  Add the petition, the state court orders, the answer, and any letters. One file at a time is fine.
                </EmptyState>
              ) : (
                docs.map((doc) => (
                  <DocRow
                    key={doc.id}
                    doc={doc}
                    open={() => {
                      window.location.hash = `#/case/${caseId}/documents/${doc.id}`;
                    }}
                    reload={reload}
                    caseId={caseId}
                  />
                ))
              )}
            </div>
          </Card>
        </div>

        <div className="stack">
          <Card title="Pipeline">
            <ol style={{ margin: 0, paddingLeft: 18, fontSize: 13, color: 'var(--ink-2)', lineHeight: 1.7 }}>
              <li>Read the file, page by page.</li>
              <li>Detect a missing text layer.</li>
              <li>OCR at about 300 DPI.</li>
              <li>Clean line breaks, headers and page numbers.</li>
              <li>Split into chunks by caption, heading and paragraph.</li>
              <li>Embed and store for search.</li>
            </ol>
            <hr className="divider" />
            <p className="hint" style={{ margin: 0 }}>
              OCR downloads its engine from a CDN the first time. After that the browser caches it.
            </p>
          </Card>
          <Card title="Archive">
            {docs.length === 0 ? (
              <p className="hint" style={{ margin: 0 }}>
                Nothing archived yet.
              </p>
            ) : (
              <div className="stack" style={{ gap: 6, fontSize: 13 }}>
                <div className="row between">
                  <span>Documents</span>
                  <b>{docs.length}</b>
                </div>
                <div className="row between">
                  <span>Pages read</span>
                  <b>{docs.reduce((n, d) => n + d.pageCount, 0)}</b>
                </div>
                <div className="row between">
                  <span>Pages with OCR</span>
                  <b>{docs.reduce((n, d) => n + d.ocrPages, 0)}</b>
                </div>
                <div className="row between">
                  <span>Low-confidence pages</span>
                  <b style={{ color: docs.some((d) => d.lowConfidencePages.length) ? 'var(--danger)' : undefined }}>
                    {docs.reduce((n, d) => n + d.lowConfidencePages.length, 0)}
                  </b>
                </div>
                <div className="row between">
                  <span>Indexed text</span>
                  <b>{Math.round(docs.reduce((n, d) => n + d.charCount, 0) / 1000)}k chars</b>
                </div>
              </div>
            )}
          </Card>
        </div>
      </div>

      {selected ? (
        <DocViewer
          doc={selected}
          onClose={() => {
            onClearFocus();
            window.location.hash = `#/case/${caseId}/documents`;
          }}
          reload={reload}
        />
      ) : null}

      {pasting ? (
        <Modal
          title="Paste text"
          onClose={() => setPasting(false)}
          footer={
            <>
              <Button variant="ghost" onClick={() => setPasting(false)}>
                Cancel
              </Button>
              <Button onClick={runPaste}>Add to case</Button>
            </>
          }
        >
          <div className="stack">
            <Field label="Name">
              <input className="input" value={pasteName} onChange={(e) => setPasteName(e.target.value)} placeholder="Handwritten note, typed 2026-04-12" />
            </Field>
            <Field label="Text">
              <textarea className="textarea" style={{ minHeight: 220 }} value={pasteText} onChange={(e) => setPasteText(e.target.value)} />
            </Field>
          </div>
        </Modal>
      ) : null}
    </>
  );
}

function statusTone(doc: DocumentRecord): 'ok' | 'warn' | 'danger' | 'blue' | 'plain' {
  if (doc.status === 'ready') return doc.lowConfidencePages.length || doc.error ? 'warn' : 'ok';
  if (doc.status === 'error') return 'danger';
  return 'blue';
}

function DocRow({ doc, open, reload, caseId }: { doc: DocumentRecord; open: () => void; reload: () => void; caseId: string }) {
  const [deleting, setDeleting] = useState(false);
  return (
    <div className="item">
      <Icon name="doc" />
      <button
        className="item-main"
        style={{ background: 'none', border: 0, textAlign: 'left', cursor: 'pointer', padding: 0 }}
        onClick={open}
      >
        <div className="item-title">{doc.name}</div>
        <div className="item-sub">
          {doc.docType} · {doc.pageCount} p. · {Math.round(doc.charCount / 1000)}k chars
          {doc.ocrPages ? ` · ${doc.ocrPages} OCR` : ''}
          {doc.lowConfidencePages.length ? ` · ${doc.lowConfidencePages.length} check` : ''}
        </div>
      </button>
      <Badge tone={statusTone(doc)}>{doc.status}</Badge>
      <button
        className="icon-btn"
        aria-label="Delete document"
        disabled={deleting}
        onClick={async () => {
          if (!confirm(`Delete "${doc.name}" and its index?`)) return;
          setDeleting(true);
          const assets = await byCase<{ id: string; docId: string }>('assets', caseId);
          for (const asset of assets.filter((a) => a.docId === doc.id)) await remove('assets', asset.id);
          for (const chunk of await byCase<{ id: string; docId: string }>('chunks', caseId)) {
            if (chunk.docId === doc.id) await remove('chunks', chunk.id);
          }
          await remove('documents', doc.id);
          invalidateCase(caseId);
          setDeleting(false);
          reload();
        }}
      >
        <Icon name="trash" />
      </button>
    </div>
  );
}

function PageImage({ docId, page }: { docId: string; page: number }) {
  const [url, setUrl] = useState<string | null>(null);
  const [loading, setLoading] = useState(false);

  async function load() {
    setLoading(true);
    const rows = await import('../lib/db').then((m) => m.all<{ id: string; docId: string; kind: string; page?: number; blob: Blob }>('assets'));
    const match =
      rows.find((a) => a.docId === docId && a.kind === 'page' && a.page === page) ||
      rows.find((a) => a.docId === docId && a.kind === 'original');
    if (match) setUrl(URL.createObjectURL(match.blob));
    setLoading(false);
  }

  if (url) {
    return <img src={url} alt={`Page ${page}`} style={{ width: '100%', borderRadius: 8, border: '1px solid var(--line)', marginTop: 8 }} />;
  }
  return (
    <Button variant="ghost" size="small" onClick={load} loading={loading} style={{ marginTop: 8 }}>
      Show page image
    </Button>
  );
}

function DocViewer({ doc, onClose, reload }: { doc: DocumentRecord; onClose: () => void; reload: () => void }) {
  const [pageView, setPageView] = useState<PageRecord | null>(null);

  return (
    <Modal title={doc.name} onClose={onClose}>
      <div className="row" style={{ marginBottom: 10 }}>
        <Badge tone={statusTone(doc)}>{doc.status}</Badge>
        <Badge tone="plain">{doc.docType}</Badge>
        {doc.docDate ? <Badge tone="plain">{doc.docDate}</Badge> : null}
        <span className="hint">
          {doc.pageCount} {doc.pageCount === 1 ? 'page' : 'pages'} · {doc.charCount.toLocaleString()} chars · added {formatDate(new Date(doc.addedAt).toISOString().slice(0, 10))}
        </span>
      </div>

      {doc.error ? <div className="notice warn" style={{ marginBottom: 10 }}>{doc.error}</div> : null}
      {doc.lowConfidencePages.length ? (
        <div className="notice danger" style={{ marginBottom: 10 }}>
          OCR confidence is low on page{doc.lowConfidencePages.length > 1 ? 's' : ''}{' '}
          {doc.lowConfidencePages.join(', ')}. Compare with the page image before you rely on the text.
        </div>
      ) : null}

      <div className="grid cols-2" style={{ alignItems: 'start' }}>
        <div>
          <h3 style={{ fontSize: 14, marginBottom: 6 }}>Pages</h3>
          <div className="list" style={{ maxHeight: '46vh', overflow: 'auto' }}>
            {doc.pages.map((p) => (
              <button
                key={p.page}
                className="item"
                style={{ textAlign: 'left', background: 'none', cursor: 'pointer', padding: '8px 10px' }}
                onClick={() => setPageView(pageView?.page === p.page ? null : p)}
              >
                <span className="mono" style={{ width: 26 }}>
                  {p.page}
                </span>
                <div className="item-main">
                  <div className="item-sub" style={{ whiteSpace: 'normal' }}>
                    {p.text.slice(0, 90).replace(/\s+/g, ' ') || '(no text)'}
                  </div>
                </div>
                <Badge tone={p.source === 'text' ? 'ok' : p.lowConfidence ? 'danger' : 'warn'}>
                  {p.source === 'text' ? 'text' : p.source === 'ocr' ? `ocr ${Math.round(p.confidence || 0)}%` : 'none'}
                </Badge>
              </button>
            ))}
          </div>
        </div>
        <div>
          <h3 style={{ fontSize: 14, marginBottom: 6 }}>
            {pageView ? `Page ${pageView.page} text` : 'Full text'}
          </h3>
          <div className="doc-text">{pageView ? pageView.text || '(no text on this page)' : doc.text.slice(0, 20000)}</div>
          {pageView ? <PageImage docId={doc.id} page={pageView.page} /> : null}
        </div>
      </div>

      <hr className="divider" />
      <div className="row between">
        <span className="hint">
          {doc.pages.filter((p) => p.source === 'none').length} pages without text · {doc.ocrPages} pages from OCR
        </span>
        <Button
          variant="ghost"
          size="small"
          onClick={async () => {
            await put('documents', { ...doc, status: 'ready', error: undefined });
            reload();
          }}
        >
          Mark reviewed
        </Button>
      </div>
    </Modal>
  );
}
