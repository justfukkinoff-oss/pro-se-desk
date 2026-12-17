import * as pdfjs from 'pdfjs-dist';
import workerUrl from 'pdfjs-dist/build/pdf.worker.min.mjs?url';
import { createWorker } from 'tesseract.js';

pdfjs.GlobalWorkerOptions.workerSrc = workerUrl;

type TesseractWorker = Awaited<ReturnType<typeof createWorker>>;

let tesseract: Promise<TesseractWorker> | null = null;

function getWorker(onProgress?: (pct: number) => void): Promise<TesseractWorker> {
  if (!tesseract) {
    tesseract = createWorker('eng', 1, {
      logger: (m) => {
        if (m.status === 'recognizing text') onProgress?.(Math.round(m.progress * 100));
      },
    }).catch((err) => {
      tesseract = null;
      throw err;
    });
  }
  return tesseract;
}

export async function ocrBlob(
  source: Blob | HTMLCanvasElement | string,
  onProgress?: (pct: number) => void
): Promise<{ text: string; confidence: number }> {
  const worker = await getWorker(onProgress);
  const result = await worker.recognize(source);
  const confidence = typeof result.data.confidence === 'number' ? result.data.confidence : 0;
  return { text: result.data.text.trim(), confidence };
}

/** Render one PDF page to a canvas at roughly 300 DPI for the page width. */
export async function renderPdfPage(buf: ArrayBuffer, pageNumber: number): Promise<HTMLCanvasElement> {
  const doc = await pdfjs.getDocument({ data: new Uint8Array(buf.slice(0)), isEvalSupported: false }).promise;
  const page = await doc.getPage(pageNumber);
  const base = page.getViewport({ scale: 1 });
  const scale = Math.min(3.2, Math.max(1.8, 2200 / base.width));
  const viewport = page.getViewport({ scale });
  const canvas = document.createElement('canvas');
  canvas.width = Math.floor(viewport.width);
  canvas.height = Math.floor(viewport.height);
  const ctx = canvas.getContext('2d');
  if (!ctx) throw new Error('Canvas is not available in this browser.');
  ctx.fillStyle = '#ffffff';
  ctx.fillRect(0, 0, canvas.width, canvas.height);
  await page.render({ canvasContext: ctx, viewport }).promise;
  await doc.destroy();
  return canvas;
}

export async function pageImageBlob(canvas: HTMLCanvasElement): Promise<Blob> {
  return new Promise((resolve, reject) => {
    canvas.toBlob((blob) => (blob ? resolve(blob) : reject(new Error('Could not read page image.'))), 'image/png');
  });
}

export async function ocrPdfPages(
  buf: ArrayBuffer,
  pages: number[],
  onPage: (page: number, text: string, confidence: number, image: Blob) => Promise<void> | void,
  onProgress?: (done: number, total: number, pct: number) => void
): Promise<void> {
  let done = 0;
  for (const pageNumber of pages) {
    onProgress?.(done, pages.length, 0);
    const canvas = await renderPdfPage(buf, pageNumber);
    const { text, confidence } = await ocrBlob(canvas, (pct) => onProgress?.(done, pages.length, pct));
    const image = await pageImageBlob(canvas);
    await onPage(pageNumber, text, confidence, image);
    canvas.width = 0;
    canvas.height = 0;
    done++;
    onProgress?.(done, pages.length, 100);
  }
}
