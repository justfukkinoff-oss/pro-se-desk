package com.prosedesk.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.graphics.Color;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.CompoundButton;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.prosedesk.app.core.Json;
import com.prosedesk.app.core.McpServer;
import com.prosedesk.app.core.Provider;
import com.prosedesk.app.core.Skills;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Settings screen: model providers, default model picker, MCP servers, skills and data controls. */
public class SettingsActivity extends Activity {
  Repo repo;
  Prefs prefs;
  private LinearLayout content;
  final ExecutorService io = Executors.newSingleThreadExecutor();

  @Override protected void onCreate(Bundle savedInstanceState) {
    super.onCreate(savedInstanceState);
    repo = Repo.get(this);
    prefs = new Prefs(this);
    LinearLayout root = Ui.col(this);
    root.setBackgroundColor(Ui.BG);
    root.addView(Ui.topBar(this, "Settings", "Providers, tools and data", new Runnable() {
      @Override public void run() { finish(); }
    }, null, null));
    ScrollView scroll = Ui.scroll(this);
    content = Ui.page(this);
    scroll.addView(content);
    root.addView(scroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
    setContentView(root);
  }

  @Override protected void onResume() {
    super.onResume();
    render();
  }

  @Override protected void onDestroy() {
    io.shutdownNow();
    super.onDestroy();
  }

  void render() {
    content.removeAllViews();
    List<Provider> providers = loadProviders();
    List<McpServer> servers = loadServers();

    if (!providers.isEmpty()) {
      Provider def = defaultProvider(providers);
      if (def != null) {
        if (!def.id.equals(prefs.providerId())) prefs.setProviderId(def.id);
        if (prefs.model().isEmpty() || (!def.chatModels.isEmpty() && !def.chatModels.contains(prefs.model()))) {
          prefs.setModel(def.chatModels.isEmpty() ? "" : def.chatModels.get(0));
        }
      }
    }

    content.addView(Ui.hint(this, "Everything stays on this phone in a private database. No browser, no web cache. Keys go only to the endpoint you name."));
    content.addView(Ui.gap(this, 10));

    content.addView(new SettingsProviders(this).build(providers));
    content.addView(new SettingsServers(this).build(servers));
    content.addView(buildChatOptionsCard());
    content.addView(buildSkillsCard());
    content.addView(buildDataCard());
    content.addView(buildAboutCard());
  }

  LinearLayout subCard() {
    LinearLayout box = Ui.col(this);
    box.setBackground(Ui.round(Color.parseColor("#F8FAFC"), 12, this, Ui.LINE, 1));
    box.setPadding(Ui.dp(this, 12), Ui.dp(this, 8), Ui.dp(this, 12), Ui.dp(this, 12));
    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    lp.bottomMargin = Ui.dp(this, 10);
    box.setLayoutParams(lp);
    return box;
  }

  void showStatus(TextView status, String text, int color) {
    status.setVisibility(View.VISIBLE);
    status.setText(text);
    status.setTextColor(color);
  }

  /* ------------------------- chat options & skills ------------------------- */

  private LinearLayout buildChatOptionsCard() {
    LinearLayout card = Ui.card(this);
    card.addView(Ui.cardTitle(this, "Chat options"));
    CheckBox memories = new CheckBox(this);
    memories.setText("Send saved case memory in chat");
    memories.setTextSize(13.5f);
    memories.setTextColor(Ui.INK2);
    memories.setChecked(prefs.includeMemories());
    memories.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
      @Override public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
        prefs.setIncludeMemories(isChecked);
      }
    });
    card.addView(memories);

    CheckBox tools = new CheckBox(this);
    tools.setText("Use MCP tools in chat");
    tools.setTextSize(13.5f);
    tools.setTextColor(Ui.INK2);
    tools.setChecked(prefs.useMcp());
    tools.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
      @Override public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
        prefs.setUseMcp(isChecked);
      }
    });
    card.addView(tools);
    card.addView(Ui.hint(this, "If a provider rejects tool calls, the app retries without tools instead of failing the chat."));
    return card;
  }

  private LinearLayout buildSkillsCard() {
    LinearLayout card = Ui.card(this);
    card.addView(Ui.cardTitle(this, "Skills"));
    card.addView(Ui.gap(this, 4));
    card.addView(Ui.hint(this, "A skill is a saved set of instructions you attach to a chat. Choose the skill in the Assistant tab."));
    final Map<String, CheckBox> boxes = new LinkedHashMap<String, CheckBox>();
    final Set<String> enabled = prefs.enabledSkills();
    for (Skills.Skill skill : Skills.ALL) {
      CheckBox cb = new CheckBox(this);
      cb.setText(skill.name + " — " + skill.description);
      cb.setTextSize(13f);
      cb.setTextColor(Ui.INK2);
      cb.setChecked(enabled.contains(skill.id));
      final String id = skill.id;
      cb.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
        @Override public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
          Set<String> next = new LinkedHashSet<String>();
          for (Map.Entry<String, CheckBox> e : boxes.entrySet()) {
            if (e.getValue().isChecked()) next.add(e.getKey());
          }
          prefs.setEnabledSkills(next);
        }
      });
      boxes.put(id, cb);
      card.addView(cb);
    }
    return card;
  }

  /* ------------------------- data & about ------------------------- */

  private LinearLayout buildDataCard() {
    LinearLayout card = Ui.card(this);
    card.addView(Ui.cardTitle(this, "Your data"));
    card.addView(Ui.gap(this, 4));
    card.addView(Ui.hint(this, "Cases, documents, chat history, memories, providers and MCP servers are stored in the app's private database. They are not in a browser cache, and they are not uploaded to any server except the endpoints you configure."));
    card.addView(Ui.gap(this, 10));
    Button wipe = Ui.dangerButton(this, "Delete all data");
    wipe.setOnClickListener(new View.OnClickListener() {
      @Override public void onClick(View v) {
        new AlertDialog.Builder(SettingsActivity.this)
            .setTitle("Delete all data?")
            .setMessage("This removes every case, document, chat, memory, provider and MCP server from this phone. It cannot be undone.")
            .setPositiveButton("Continue", new DialogInterface.OnClickListener() {
              @Override public void onClick(DialogInterface dialog, int which) {
                new AlertDialog.Builder(SettingsActivity.this)
                    .setTitle("Are you sure?")
                    .setMessage("Delete everything now?")
                    .setPositiveButton("Delete everything", new DialogInterface.OnClickListener() {
                      @Override public void onClick(DialogInterface d2, int w2) {
                        repo.clearAll();
                        prefs.clear();
                        McpTools.clearCache();
                        Ui.toast(SettingsActivity.this, "All local data deleted.");
                        render();
                      }
                    })
                    .setNegativeButton("Cancel", null)
                    .show();
              }
            })
            .setNegativeButton("Cancel", null)
            .show();
      }
    });
    card.addView(wipe);
    return card;
  }

  private LinearLayout buildAboutCard() {
    LinearLayout card = Ui.card(this);
    card.addView(Ui.cardTitle(this, "About"));
    card.addView(Ui.gap(this, 4));
    card.addView(Ui.text(this, "Pro Se Desk keeps your case file on your phone. There is no account and no server. Your text leaves the device only when you call a model or an MCP tool, and then it goes to the endpoint you chose.", 13, Ui.INK2, false));
    card.addView(Ui.gap(this, 6));
    card.addView(Ui.text(this, "This is a native Android app. It uses no WebView and no browser engine. The file is about 0.1 MB, not gigabytes of cache.", 13, Ui.INK2, false));
    card.addView(Ui.gap(this, 6));
    card.addView(Ui.text(this, "Documents: paste text or import .txt and .md files. PDF and image OCR are not in this version.", 13, Ui.INK2, false));
    card.addView(Ui.gap(this, 6));
    card.addView(Ui.hint(this, "Version 1.0.0 · native Android · " + Prompts.NOT_LEGAL_ADVICE));
    return card;
  }

  /* ------------------------- helpers ------------------------- */

  List<Provider> loadProviders() {
    List<Provider> out = new ArrayList<Provider>();
    for (Map<String, Object> m : repo.list("provider")) out.add(Provider.fromMap(m));
    return out;
  }

  Provider findProvider(String id) {
    for (Provider p : loadProviders()) if (p.id.equals(id)) return p;
    return null;
  }

  Provider defaultProvider(List<Provider> providers) {
    if (providers == null || providers.isEmpty()) return null;
    String id = prefs.providerId();
    for (Provider p : providers) if (p.id.equals(id)) return p;
    return providers.get(0);
  }

  List<McpServer> loadServers() {
    List<McpServer> out = new ArrayList<McpServer>();
    for (Map<String, Object> m : repo.list("server")) out.add(McpServer.fromMap(m));
    return out;
  }

  McpServer loadServer(String id) {
    for (McpServer s : loadServers()) if (s.id.equals(id)) return s;
    return null;
  }
}
