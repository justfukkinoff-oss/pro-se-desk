package com.prosedesk.app;

import android.app.AlertDialog;
import android.content.DialogInterface;
import android.graphics.Color;
import android.text.InputType;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Spinner;
import android.widget.TextView;

import com.prosedesk.app.core.ApiException;
import com.prosedesk.app.core.Json;
import com.prosedesk.app.core.McpClient;
import com.prosedesk.app.core.McpServer;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Settings section for MCP servers: presets, transport, headers and connection tests. */
final class SettingsServers {
  private final SettingsActivity host;

  SettingsServers(SettingsActivity host) {
    this.host = host;
  }

  LinearLayout build(final List<McpServer> servers) {
    LinearLayout card = Ui.card(host);
    card.addView(Ui.cardTitle(host, "MCP servers"));
    card.addView(Ui.gap(host, 4));
    card.addView(Ui.hint(host, "Model Context Protocol lets the model call outside tools while it answers. Native Android has no browser CORS limits. Add a server, then tap Test connection."));

    LinearLayout addRow = Ui.row(host);
    final Spinner presetSpinner = new Spinner(host);
    List<String> names = new ArrayList<String>();
    for (McpClient.Preset p : McpClient.PRESETS) names.add(p.name);
    ArrayAdapter<String> adapter = new ArrayAdapter<String>(host, android.R.layout.simple_spinner_item, names);
    adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
    presetSpinner.setAdapter(adapter);
    addRow.addView(presetSpinner, Ui.weightWrap(1));
    addRow.addView(Ui.hgap(host, 8));
    Button addBtn = Ui.smallButton(host, "Add server", true);
    addBtn.setOnClickListener(new View.OnClickListener() {
      @Override public void onClick(View v) {
        int pos = Math.max(0, Math.min(McpClient.PRESETS.length - 1, presetSpinner.getSelectedItemPosition()));
        McpClient.Preset preset = McpClient.PRESETS[pos];
        McpServer s = new McpServer();
        s.id = Repo.newId();
        String stripped = preset.name.replaceAll("\\s*\\(.*\\)$", "");
        s.name = stripped.equals("Custom server") ? "New MCP server" : stripped;
        s.url = preset.url;
        s.enabled = !preset.url.isEmpty();
        s.transport = "auto";
        host.repo.put("server", s.toMap());
        if (!preset.url.isEmpty()) host.prefs.setUseMcp(true);
        McpTools.clearCache();
        Ui.toast(host, preset.url.isEmpty() ? "Server added. Fill in the URL and headers if needed." : "Server added. Tap Test connection.");
        host.render();
      }
    });
    addRow.addView(addBtn);
    card.addView(Ui.gap(host, 8));
    card.addView(addRow);

    if (servers.isEmpty()) {
      card.addView(Ui.gap(host, 8));
      card.addView(Ui.notice(host, "No MCP server yet. Pick a preset above and tap Add server. DeepWiki, GitMCP and Context7 need no key.", Ui.SOFT_BLUE, Ui.LIGHT_BLUE, Ui.INK2));
    } else {
      card.addView(Ui.gap(host, 8));
      for (McpServer s : servers) card.addView(buildServerBox(s));
    }
    return card;
  }

  private LinearLayout buildServerBox(final McpServer s) {
    final LinearLayout box = host.subCard();
    final McpServer original = s.copy();

    LinearLayout top = Ui.row(host);
    final EditText name = Ui.input(host, "Server name", s.name, InputType.TYPE_CLASS_TEXT);
    top.addView(name, Ui.weightWrap(1));
    final CheckBox enabled = new CheckBox(host);
    enabled.setText("on");
    enabled.setTextSize(12.5f);
    enabled.setTextColor(Ui.INK2);
    enabled.setChecked(s.enabled);
    enabled.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
      @Override public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
        McpServer fresh = host.loadServer(original.id);
        if (fresh != null) {
          fresh.enabled = isChecked;
          host.repo.put("server", fresh.toMap());
          McpTools.clearCache();
        }
      }
    });
    top.addView(Ui.hgap(host, 4));
    top.addView(enabled);
    box.addView(top);

    final EditText url = Ui.input(host, "https://mcp.example.com/mcp", s.url, InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
    Ui.addField(box, host, "Server URL", url);

    box.addView(Ui.label(host, "Transport"));
    final Spinner transport = new Spinner(host);
    ArrayAdapter<String> tAdapter = new ArrayAdapter<String>(host, android.R.layout.simple_spinner_item, new String[] {"Auto (HTTP, then SSE)", "Streamable HTTP", "Legacy HTTP+SSE"});
    tAdapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
    transport.setAdapter(tAdapter);
    if ("http".equals(s.transport)) transport.setSelection(1);
    else if ("sse".equals(s.transport)) transport.setSelection(2);
    else transport.setSelection(0);
    box.addView(transport, Ui.matchWrap());

    final EditText relay = Ui.input(host, "https://your-relay.example/?url={url}", s.proxyUrl, InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
    Ui.addField(box, host, "Relay URL (optional)", relay);
    box.addView(Ui.hint(host, "Only for servers that block direct access. Native Android normally connects directly."));

    String headersText = s.headers.isEmpty() ? "" : prettyHeaders(s.headers);
    final EditText headers = Ui.multiInput(host, "{\"Authorization\": \"Bearer …\"}", headersText, 2);
    Ui.addField(box, host, "Headers (JSON, optional)", headers);

    if (!s.lastError.isEmpty()) {
      box.addView(Ui.gap(host, 6));
      box.addView(Ui.notice(host, "Last test failed: " + s.lastError, Ui.DANGER_BG, Ui.DANGER_LINE, Ui.DANGER));
    } else if (!s.lastTools.isEmpty()) {
      box.addView(Ui.gap(host, 6));
      StringBuilder tools = new StringBuilder();
      tools.append(s.lastTools.size()).append(" tool").append(s.lastTools.size() == 1 ? "" : "s");
      if (!s.lastProtocol.isEmpty()) tools.append(" · ").append(s.lastProtocol);
      tools.append("\n").append(join(s.lastTools, ", "));
      box.addView(Ui.notice(host, tools.toString(), Ui.OK_BG, Color.parseColor("#A7F3D0"), Ui.OK));
    }

    final TextView status = Ui.text(host, "", 12.5f, Ui.INK2, false);
    status.setVisibility(View.GONE);
    box.addView(status);
    box.addView(Ui.gap(host, 6));

    LinearLayout actions = Ui.row(host);
    final Button saveBtn = Ui.smallButton(host, "Save", true);
    final Button testBtn = Ui.smallButton(host, "Test connection", false);
    Button deleteBtn = Ui.dangerButton(host, "Delete");
    actions.addView(saveBtn);
    actions.addView(Ui.hgap(host, 6));
    actions.addView(testBtn);
    actions.addView(Ui.hgap(host, 6));
    actions.addView(deleteBtn);
    box.addView(actions);

    saveBtn.setOnClickListener(new View.OnClickListener() {
      @Override public void onClick(View v) {
        McpServer draft = readServerDraft(original, name, url, transport, relay, headers, enabled, status);
        if (draft == null) return;
        draft.lastTools = original.lastTools;
        draft.lastError = original.lastError;
        draft.lastProtocol = original.lastProtocol;
        host.repo.put("server", draft.toMap());
        McpTools.clearCache();
        Ui.toast(host, "Server saved.");
        host.render();
      }
    });

    testBtn.setOnClickListener(new View.OnClickListener() {
      @Override public void onClick(View v) {
        final McpServer draft = readServerDraft(original, name, url, transport, relay, headers, enabled, status);
        if (draft == null) return;
        try {
          McpClient.validate(draft);
        } catch (ApiException e) {
          host.showStatus(status, e.getMessage(), Ui.DANGER);
          return;
        }
        saveBtn.setEnabled(false);
        testBtn.setEnabled(false);
        host.showStatus(status, "Testing connection to " + draft.name + "…", Ui.INK2);
        host.io.execute(new Runnable() {
          @Override public void run() {
            try {
              final McpClient.ConnectResult conn = McpClient.connect(draft);
              host.runOnUiThread(new Runnable() {
                @Override public void run() {
                  if (host.isFinishing() || host.isDestroyed()) return;
                  draft.lastTools = new ArrayList<String>();
                  for (com.prosedesk.app.core.ToolDef t : conn.tools) draft.lastTools.add(t.name);
                  draft.lastProtocol = conn.transport + " · " + conn.protocolVersion;
                  draft.lastError = "";
                  host.repo.put("server", draft.toMap());
                  McpTools.clearCache();
                  Ui.toast(host, "Connected. " + conn.tools.size() + " tool" + (conn.tools.size() == 1 ? "" : "s") + " available.");
                  host.render();
                }
              });
            } catch (final ApiException e) {
              host.runOnUiThread(new Runnable() {
                @Override public void run() {
                  if (host.isFinishing() || host.isDestroyed()) return;
                  draft.lastError = e.getMessage();
                  draft.lastTools = new ArrayList<String>();
                  draft.lastProtocol = "";
                  host.repo.put("server", draft.toMap());
                  McpTools.clearCache();
                  Ui.toast(host, e.getMessage());
                  host.render();
                }
              });
            } catch (final RuntimeException e) {
              host.runOnUiThread(new Runnable() {
                @Override public void run() {
                  if (host.isFinishing() || host.isDestroyed()) return;
                  draft.lastError = "Connection failed: " + e.getMessage();
                  host.repo.put("server", draft.toMap());
                  Ui.toast(host, draft.lastError);
                  host.render();
                }
              });
            }
          }
        });
      }
    });

    deleteBtn.setOnClickListener(new View.OnClickListener() {
      @Override public void onClick(View v) {
        new AlertDialog.Builder(host)
            .setTitle("Delete server?")
            .setMessage("Remove " + original.name + " from this phone?")
            .setPositiveButton("Delete", new DialogInterface.OnClickListener() {
              @Override public void onClick(DialogInterface dialog, int which) {
                host.repo.delete("server", original.id);
                McpTools.clearCache();
                Ui.toast(host, "Server deleted.");
                host.render();
              }
            })
            .setNegativeButton("Cancel", null)
            .show();
      }
    });
    return box;
  }

  private McpServer readServerDraft(McpServer original, EditText name, EditText url, Spinner transport, EditText relay, EditText headers, CheckBox enabled, TextView status) {
    McpServer s = original.copy();
    String n = name.getText().toString().trim();
    s.name = n.isEmpty() ? "MCP server" : n;
    s.url = url.getText().toString().trim();
    s.proxyUrl = relay.getText().toString().trim();
    s.enabled = enabled.isChecked();
    int pos = transport.getSelectedItemPosition();
    s.transport = pos == 1 ? "http" : (pos == 2 ? "sse" : "auto");
    String raw = headers.getText().toString().trim();
    if (raw.isEmpty()) {
      s.headers = new LinkedHashMap<String, String>();
    } else {
      try {
        Map<String, Object> obj = Json.parseObject(raw);
        Map<String, String> hs = new LinkedHashMap<String, String>();
        for (Map.Entry<String, Object> e : obj.entrySet()) {
          if (e.getValue() != null) hs.put(e.getKey(), String.valueOf(e.getValue()));
        }
        s.headers = hs;
      } catch (Exception e) {
        host.showStatus(status, "Headers must be JSON, for example {\"Authorization\": \"Bearer …\"}.", Ui.DANGER);
        return null;
      }
    }
    return s;
  }

  private static String prettyHeaders(Map<String, String> headers) {
    Map<String, Object> m = new LinkedHashMap<String, Object>();
    for (Map.Entry<String, String> e : headers.entrySet()) m.put(e.getKey(), e.getValue());
    return Json.stringify(m);
  }

  private static String join(List<String> items, String sep) {
    StringBuilder sb = new StringBuilder();
    for (String item : items) {
      if (sb.length() > 0) sb.append(sep);
      sb.append(item);
    }
    return sb.toString();
  }
}
