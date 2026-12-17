package com.prosedesk.app;

import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.database.Cursor;
import android.graphics.Color;
import android.net.Uri;
import android.provider.OpenableColumns;
import android.text.InputType;
import android.text.TextUtils;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.prosedesk.app.core.Json;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Documents tab: paste text, import .txt/.md files, view and delete documents. */
final class DocumentsTab {
  private final CaseActivity host;
  private final Repo repo;
  private final String caseId;
  private static final int REQ_IMPORT_TEXT = 501;

  DocumentsTab(CaseActivity host) {
    this.host = host;
    this.repo = host.repo;
    this.caseId = host.caseId;
  }

  ScrollView build() {
    LinearLayout page = Ui.page(host);
    LinearLayout intro = Ui.card(host);
    intro.addView(Ui.cardTitle(host, "Documents"));
    intro.addView(Ui.gap(host, 4));
    intro.addView(Ui.hint(host, "Add a document by pasting text or importing a .txt or .md file. The app splits it into passages with page numbers for citations. PDF and image OCR are not in this version."));
    intro.addView(Ui.gap(host, 10));
    LinearLayout buttons = Ui.row(host);
    Button importBtn = Ui.smallButton(host, "Import text file", true);
    importBtn.setOnClickListener(new View.OnClickListener() {
      @Override public void onClick(View v) { openTextPicker(); }
    });
    Button pasteBtn = Ui.smallButton(host, "Paste text", false);
    pasteBtn.setOnClickListener(new View.OnClickListener() {
      @Override public void onClick(View v) { showPasteDialog(); }
    });
    buttons.addView(importBtn);
    buttons.addView(Ui.hgap(host, 8));
    buttons.addView(pasteBtn);
    intro.addView(buttons);
    page.addView(intro);

    List<Map<String, Object>> docs = repo.listByCase("document", caseId);
    Collections.sort(docs, new Comparator<Map<String, Object>>() {
      @Override public int compare(Map<String, Object> a, Map<String, Object> b) {
        return Long.compare(Json.lng(b, "createdAt", 0), Json.lng(a, "createdAt", 0));
      }
    });
    Map<String, Integer> chunkCounts = new HashMap<String, Integer>();
    for (Map<String, Object> ch : repo.listByCase("chunk", caseId)) {
      String docId = Json.str(ch, "docId");
      Integer count = chunkCounts.get(docId);
      chunkCounts.put(docId, Integer.valueOf(count == null ? 1 : count.intValue() + 1));
    }

    LinearLayout listCard = Ui.card(host);
    listCard.addView(Ui.cardTitle(host, "In this case (" + docs.size() + ")"));
    listCard.addView(Ui.gap(host, 6));
    if (docs.isEmpty()) {
      listCard.addView(Ui.hint(host, "No documents yet. Paste a filing, order or letter, or import a text file. You can also use the demo case to see how citations work."));
    } else {
      for (final Map<String, Object> doc : docs) {
        LinearLayout box = host.itemBox();
        LinearLayout row = Ui.row(host);
        LinearLayout textCol = Ui.col(host);
        TextView name = Ui.text(host, Json.str(doc, "name", "Document"), 14.5f, Ui.INK, true);
        name.setMaxLines(2);
        name.setEllipsize(TextUtils.TruncateAt.END);
        textCol.addView(name);
        int chars = Json.str(doc, "text").length();
        Integer count = chunkCounts.get(Json.str(doc, "id"));
        textCol.addView(Ui.hint(host, chars + " characters · " + (count == null ? 0 : count.intValue()) + " passages"));
        row.addView(textCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        Button viewBtn = Ui.smallButton(host, "View", false);
        viewBtn.setOnClickListener(new View.OnClickListener() {
          @Override public void onClick(View v) { host.showDocumentViewer(doc); }
        });
        row.addView(viewBtn);
        row.addView(Ui.hgap(host, 6));
        Button delBtn = Ui.smallButton(host, "Delete", false);
        delBtn.setBackgroundTintList(android.content.res.ColorStateList.valueOf(Color.parseColor("#FEE2E2")));
        delBtn.setTextColor(Ui.DANGER);
        delBtn.setOnClickListener(new View.OnClickListener() {
          @Override public void onClick(View v) {
            host.confirm("Delete document?", "Delete \"" + Json.str(doc, "name", "this document") + "\" and its passages from this case?", new Runnable() {
              @Override public void run() { deleteDocument(doc); }
            });
          }
        });
        row.addView(delBtn);
        box.setOnClickListener(new View.OnClickListener() {
          @Override public void onClick(View v) { host.showDocumentViewer(doc); }
        });
        viewBtn.setFocusable(false);
        row.setFocusable(false);
        box.addView(row);
        listCard.addView(box);
      }
    }
    page.addView(listCard);
    return host.scrollPage(page);
  }

  private void showPasteDialog() {
    final LinearLayout box = Ui.col(host);
    box.setPadding(Ui.dp(host, 20), Ui.dp(host, 4), Ui.dp(host, 20), Ui.dp(host, 4));
    final EditText name = Ui.input(host, "e.g. Order denying motion", "", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
    final EditText body = Ui.multiInput(host, "Paste the document text here…", "", 8);
    Ui.addField(box, host, "Document name", name);
    Ui.addField(box, host, "Text", body);
    ScrollView sv = new ScrollView(host);
    sv.addView(box);
    final AlertDialog dialog = new AlertDialog.Builder(host)
        .setTitle("Paste text")
        .setView(sv)
        .setPositiveButton("Add document", null)
        .setNegativeButton("Cancel", null)
        .create();
    dialog.show();
    dialog.getButton(DialogInterface.BUTTON_POSITIVE).setOnClickListener(new View.OnClickListener() {
      @Override public void onClick(View v) {
        String text = body.getText().toString().trim();
        if (text.isEmpty()) {
          body.setError("Paste the document text first.");
          body.requestFocus();
          return;
        }
        String n = name.getText().toString().trim();
        if (n.isEmpty()) n = "Pasted document";
        int count = addDocumentInternal(n, text);
        dialog.dismiss();
        Ui.toast(host, "Added " + count + " passage" + (count == 1 ? "" : "s") + " from " + n + ".");
        if (host.currentTab.equals("documents")) host.selectTab("documents");
      }
    });
  }

  private void openTextPicker() {
    Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
    intent.addCategory(Intent.CATEGORY_OPENABLE);
    intent.setType("*/*");
    try {
      host.startActivityForResult(intent, REQ_IMPORT_TEXT);
    } catch (Exception e) {
      Ui.toast(host, "No file picker found on this device.");
    }
  }

  void onActivityResult(int requestCode, int resultCode, Intent data) {
    if (requestCode != REQ_IMPORT_TEXT || resultCode != CaseActivity.RESULT_OK || data == null || data.getData() == null) return;
    importTextUri(data.getData());
  }

  private void importTextUri(final Uri uri) {
    String name = "Imported document";
    String mime = "";
    Cursor cursor = null;
    try {
      mime = host.getContentResolver().getType(uri);
      if (mime == null) mime = "";
      cursor = host.getContentResolver().query(uri, new String[] {OpenableColumns.DISPLAY_NAME}, null, null, null);
      if (cursor != null && cursor.moveToFirst()) {
        int idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME);
        if (idx >= 0) {
          String found = cursor.getString(idx);
          if (found != null && !found.trim().isEmpty()) name = found.trim();
        }
      }
    } catch (Exception ignored) {
      // Fall back to the default name.
    } finally {
      if (cursor != null) cursor.close();
    }
    String lower = name.toLowerCase(Locale.ROOT);
    boolean allowed = mime.startsWith("text/")
        || lower.endsWith(".txt") || lower.endsWith(".md") || lower.endsWith(".markdown") || lower.endsWith(".text");
    if (!allowed) {
      Ui.toast(host, "Choose a .txt or .md file. PDF and images are not supported in this build.");
      return;
    }
    final String fileName = name;
    Ui.toast(host, "Reading " + fileName + "…");
    host.io.execute(new Runnable() {
      @Override public void run() {
        try {
          InputStream is = host.getContentResolver().openInputStream(uri);
          if (is == null) throw new IllegalStateException("Could not open the file.");
          ByteArrayOutputStream bos = new ByteArrayOutputStream();
          byte[] buf = new byte[8192];
          int n;
          int total = 0;
          while ((n = is.read(buf)) != -1) {
            total += n;
            if (total > 2000000) {
              is.close();
              throw new IllegalStateException("The file is larger than 2 MB.");
            }
            bos.write(buf, 0, n);
          }
          is.close();
          final String text = new String(bos.toByteArray(), StandardCharsets.UTF_8).trim();
          if (text.isEmpty()) throw new IllegalStateException("The file has no text.");
          final int count = addDocumentInternal(fileName, text);
          host.main.post(new Runnable() {
            @Override public void run() {
              if (host.isFinishing() || host.isDestroyed()) return;
              Ui.toast(host, "Added " + count + " passage" + (count == 1 ? "" : "s") + " from " + fileName + ".");
              if (host.currentTab.equals("documents")) host.selectTab("documents");
            }
          });
        } catch (final Exception e) {
          host.main.post(new Runnable() {
            @Override public void run() {
              if (host.isFinishing() || host.isDestroyed()) return;
              Ui.toast(host, e.getMessage() == null ? "Could not read the file." : e.getMessage());
            }
          });
        }
      }
    });
  }

  private int addDocumentInternal(String name, String text) {
    Map<String, Object> doc = new LinkedHashMap<String, Object>();
    doc.put("caseId", caseId);
    doc.put("name", name);
    doc.put("text", text);
    doc.put("charCount", Integer.valueOf(text.length()));
    Map<String, Object> saved = repo.put("document", doc);
    String docId = Json.str(saved, "id");
    List<TextIndex.Piece> pieces = TextIndex.chunk(text);
    int ord = 0;
    for (TextIndex.Piece piece : pieces) {
      Map<String, Object> chunk = new LinkedHashMap<String, Object>();
      chunk.put("caseId", caseId);
      chunk.put("docId", docId);
      chunk.put("docName", name);
      chunk.put("page", Integer.valueOf(piece.page));
      chunk.put("ord", Integer.valueOf(ord++));
      chunk.put("text", piece.text);
      repo.put("chunk", chunk);
    }
    return pieces.size();
  }

  private void deleteDocument(Map<String, Object> doc) {
    String docId = Json.str(doc, "id");
    for (Map<String, Object> ch : repo.listByCase("chunk", caseId)) {
      if (Json.str(ch, "docId").equals(docId)) repo.delete("chunk", Json.str(ch, "id"));
    }
    repo.delete("document", docId);
    Ui.toast(host, "Document deleted.");
    if (host.currentTab.equals("documents")) host.selectTab("documents");
  }
}
