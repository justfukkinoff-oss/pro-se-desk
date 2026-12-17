import {
  AlignmentType,
  Document,
  Footer,
  PageNumber,
  Packer,
  Paragraph,
  TextRun,
} from 'docx';
import type { ExhibitRecord, Party } from '../types';
import { formatDate, todayISO } from './legal';

export interface DraftInput {
  court: string;
  parties: Party[];
  caseNumber: string;
  title: string;
  body: string;
  signerName: string;
  signerAddress?: string;
  certificateOfService?: boolean;
  serviceList?: string;
  exhibits?: ExhibitRecord[];
}

function blank(size = 12): Paragraph {
  return new Paragraph({ children: [new TextRun({ text: '', size: size * 2 })] });
}

export async function buildDraftDocx(input: DraftInput): Promise<Blob> {
  const children: Paragraph[] = [];

  if (input.court) {
    children.push(
      new Paragraph({
        alignment: AlignmentType.CENTER,
        spacing: { after: 200 },
        children: [new TextRun({ text: input.court.toUpperCase(), bold: true, size: 24 })],
      })
    );
  }

  const parties = input.parties || [];
  const petitioner = parties[0]?.name || 'Petitioner';
  const respondent = parties[1]?.name || 'Respondent';

  children.push(
    new Paragraph({
      alignment: AlignmentType.CENTER,
      spacing: { after: 60 },
      children: [new TextRun({ text: ' ' , size: 22 })],
    }),
    new Paragraph({
      spacing: { after: 80 },
      children: [new TextRun({ text: petitioner.toUpperCase(), bold: true, size: 24 })],
    }),
    new Paragraph({
      spacing: { after: 80 },
      children: [new TextRun({ text: 'Petitioner,', size: 24 })],
    }),
    new Paragraph({
      spacing: { after: 80 },
      children: [new TextRun({ text: 'v.', size: 24 })],
    }),
    new Paragraph({
      spacing: { after: 80 },
      children: [new TextRun({ text: respondent.toUpperCase(), bold: true, size: 24 })],
    }),
    new Paragraph({
      alignment: AlignmentType.RIGHT,
      spacing: { after: 80 },
      children: [new TextRun({ text: 'Respondent.', size: 24 })],
    }),
    new Paragraph({
      alignment: AlignmentType.RIGHT,
      spacing: { after: 240 },
      children: [new TextRun({ text: `Case No. ${input.caseNumber || '________'}`, size: 24 })],
    }),
    new Paragraph({
      alignment: AlignmentType.CENTER,
      spacing: { after: 260 },
      children: [new TextRun({ text: input.title.toUpperCase(), bold: true, size: 26, underline: {} })],
    })
  );

  const paragraphs = input.body.split(/\n{2,}/).map((p) => p.trim()).filter(Boolean);
  for (const p of paragraphs) {
    const isNumbered = /^\d{1,3}\.\s/.test(p);
    const isHeading = p.length < 90 && (p === p.toUpperCase() || /^[IVXLC]+\.\s/.test(p));
    children.push(
      new Paragraph({
        alignment: isHeading ? AlignmentType.CENTER : AlignmentType.JUSTIFIED,
        spacing: { after: 160, line: 360 },
        indent: isNumbered ? undefined : { firstLine: 720 },
        children: [
          new TextRun({ text: p, bold: isHeading, size: 24, allCaps: false }),
        ],
      })
    );
  }

  children.push(
    blank(12),
    new Paragraph({
      spacing: { after: 160, line: 360 },
      children: [new TextRun({ text: 'Respectfully submitted,', size: 24 })],
    }),
    new Paragraph({
      spacing: { after: 40 },
      children: [new TextRun({ text: '/s/ ' + (input.signerName || 'Your name'), size: 24 })],
    })
  );

  if (input.signerAddress) {
    for (const line of input.signerAddress.split('\n').filter(Boolean)) {
      children.push(
        new Paragraph({ spacing: { after: 20 }, children: [new TextRun({ text: line, size: 22 })] })
      );
    }
  }

  if (input.exhibits?.length) {
    children.push(
      blank(12),
      new Paragraph({
        alignment: AlignmentType.CENTER,
        spacing: { after: 160 },
        children: [new TextRun({ text: 'INDEX OF EXHIBITS', bold: true, size: 24 })],
      })
    );
    input.exhibits.forEach((ex) => {
      children.push(
        new Paragraph({
          spacing: { after: 80 },
          children: [
            new TextRun({ text: `${ex.label}. `, bold: true, size: 22 }),
            new TextRun({ text: `${ex.description}${ex.bates ? ` (${ex.bates})` : ''}`, size: 22 }),
          ],
        })
      );
    });
  }

  if (input.certificateOfService) {
    children.push(
      blank(12),
      new Paragraph({
        alignment: AlignmentType.CENTER,
        spacing: { after: 160 },
        children: [new TextRun({ text: 'CERTIFICATE OF SERVICE', bold: true, size: 24 })],
      }),
      new Paragraph({
        alignment: AlignmentType.JUSTIFIED,
        spacing: { after: 160, line: 360 },
        indent: { firstLine: 720 },
        children: [
          new TextRun({
            text:
              `I certify that on ${formatDate(todayISO())}, I served a copy of this document on the following ` +
              `by the method stated, in accordance with the applicable rules:\n\n${
                input.serviceList?.trim() ||
                '(Add each party, address and service method here.)'
              }`,
            size: 24,
          }),
        ],
      }),
      blank(12),
      new Paragraph({
        spacing: { after: 20 },
        children: [new TextRun({ text: '/s/ ' + (input.signerName || 'Your name'), size: 24 })],
      }),
      new Paragraph({
        spacing: { after: 20 },
        children: [new TextRun({ text: `Dated: ${formatDate(todayISO())}`, size: 22 })],
      })
    );
  }

  const doc = new Document({
    creator: 'Pro Se Desk',
    title: input.title,
    sections: [
      {
        properties: {
          page: { margin: { top: 1440, bottom: 1440, left: 1440, right: 1440 } },
        },
        footers: {
          default: new Footer({
            children: [
              new Paragraph({
                alignment: AlignmentType.CENTER,
                children: [
                  new TextRun({ children: [PageNumber.CURRENT], size: 20 }),
                  new TextRun({ text: ' of ', size: 20 }),
                  new TextRun({ children: [PageNumber.TOTAL_PAGES], size: 20 }),
                ],
              }),
            ],
          }),
        },
        children,
      },
    ],
  });

  return Packer.toBlob(doc);
}

export function downloadBlob(blob: Blob, filename: string): void {
  const url = URL.createObjectURL(blob);
  const a = document.createElement('a');
  a.href = url;
  a.download = filename;
  document.body.appendChild(a);
  a.click();
  a.remove();
  setTimeout(() => URL.revokeObjectURL(url), 4000);
}
