/// <reference types="vite/client" />

declare module 'mammoth' {
  export function extractRawText(input: { arrayBuffer: ArrayBuffer }): Promise<{
    value: string;
    messages: { type: string; message: string }[];
  }>;
  export function convertToHtml(input: { arrayBuffer: ArrayBuffer }): Promise<{
    value: string;
    messages: { type: string; message: string }[];
  }>;
  const mammoth: { extractRawText: typeof extractRawText; convertToHtml: typeof convertToHtml };
  export default mammoth;
}
