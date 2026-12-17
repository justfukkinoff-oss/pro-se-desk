package com.prosedesk.app;

import android.app.Activity;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;

import com.prosedesk.app.core.ApiException;
import com.prosedesk.app.core.CancelToken;
import com.prosedesk.app.core.ChatClient;
import com.prosedesk.app.core.Json;
import com.prosedesk.app.core.Provider;
import com.prosedesk.app.core.Skills;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;

/** Native chat screen for one case. Streams answers, cites saved passages, and can call MCP tools. */
public final class ChatTab {
  public final LinearLayout view;

  private final Activity activity;
  private final Repo repo;
  private final Prefs prefs;
  private final Map<String, Object> caseRec;
  private final String caseId;
  private final ExecutorService io;
  private final Runnable openSettings;

  private final LinearLayout chatLog;
  private final ScrollView chatScroll;
  private final EditText input;
  private final Button sendBtn;
  private final Button modelBtn;
  private final TextView statusView;
  private final Spinner skillSpinner;

  private final List<String> skillIds = new ArrayList<String>();
  private String selectedSkillId = "";
  private Provider provider;
  private ChatRun activeRun;
  private boolean busy = false;
  private boolean alive = true;

  private static final class ChatRun {
    CancelToken token;
    String userMsgId;
    String question;
    volatile boolean alive = true;
    TextView streamView;
    final StringBuilder streamText = new StringBuilder();
  }

  public ChatTab(Activity activity, Repo repo, Prefs prefs, Map<String, Object> caseRec, ExecutorService io, Runnable openSettings) {
    this.activity = activity;
    this.repo = repo;
    this.prefs = prefs;
    this.caseRec = caseRec;
    this.caseId = Json.str(caseRec, "id");
    this.io = io;
    this.openSettings = openSettings;

    provider = defaultProvider();
    String model = prefs.model();
    if (provider != null && model.trim().isEmpty() && !provider.chatModels.isEmpty()) {
      model = provider.chatModels.get(0);
      prefs.setModel(model);
    }

    view = Ui.col(activity);
    view.setBackgroundColor(Ui.BG);
    view.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
    view.setPadding(Ui.dp(activity, 12), Ui.dp(activity, 8), Ui.dp(activity, 12), Ui.dp(activity, 6));

    // Row 1: model picker + settings.
    LinearLayout modelRow = Ui.row(activity);
    modelBtn = Ui.smallButton(activity, modelButtonText(), false);
    modelBtn.setSingleLine(true);
    modelBtn.setEllipsize(TextUtils.TruncateAt.MIDDLE);
    modelBtn.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
    modelBtn.setTextSize(13);
    modelBtn.setBackground(Ui.round(Color.WHITE, 10, activity, Ui.LINE, 1));
    modelBtn.setBackgroundTintList(null);
    modelBtn.setTextColor(Ui.INK);
    modelBtn.setLayoutParams(new LinearLayout.LayoutParams(0, Ui.dp(activity, 42), 1f));
    modelBtn.setOnClickListener(new View.OnClickListener() {
      @Override public void onClick(View v) {
        openModelPicker();
      }
    });
    modelRow.addView(modelBtn);
    modelRow.addView(Ui.hgap(activity, 6));
    Button setup = Ui.smallButton(activity, "Settings", true);
    setup.setOnClickListener(new View.OnClickListener() {
      @Override public void onClick(View v) {
        if (openSettings != null) openSettings.run();
      }
    });
    modelRow.addView(setup);
    view.addView(modelRow);

    view.addView(Ui.gap(activity, 4));

    // Row 2: provider status + skill picker.
    LinearLayout metaRow = Ui.row(activity);
    statusView = Ui.hint(activity, providerStatus());
    statusView.setSingleLine(true);
    statusView.setEllipsize(TextUtils.TruncateAt.END);
    metaRow.addView(statusView, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

    List<String> enabled = prefs.enabledSkillList();
    List<String> skillLabels = new ArrayList<String>();
    skillIds.add("");
    skillLabels.add("No skill");
    for (String id : enabled) {
      Skills.Skill s = Skills.find(id);
      if (s != null) {
        skillIds.add(s.id);
        skillLabels.add(s.name);
      }
    }
    skillSpinner = new Spinner(activity);
    ArrayAdapter<String> skillAdapter = new ArrayAdapter<String>(activity, android.R.layout.simple_spinner_item, skillLabels);
    skillAdapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
    skillSpinner.setAdapter(skillAdapter);
    if (skillIds.size() > 1) {
      selectedSkillId = skillIds.get(1);
      skillSpinner.setSelection(1, false);
    }
    skillSpinner.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener() {
      @Override public void onItemSelected(android.widget.AdapterView<?> parent, View v, int position, long id) {
        selectedSkillId = position >= 0 && position < skillIds.size() ? skillIds.get(position) : "";
      }
      @Override public void onNothingSelected(android.widget.AdapterView<?> parent) {
        selectedSkillId = "";
      }
    });
    if (skillIds.size() > 1) {
      metaRow.addView(Ui.hgap(activity, 6));
      metaRow.addView(skillSpinner, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
    }
    view.addView(metaRow);

    if (provider == null) {
      view.addView(Ui.gap(activity, 6));
      TextView notice = Ui.notice(activity, "No model provider yet. Tap Settings, add a provider and key, then pick a model.", Ui.SOFT_BLUE, Ui.LIGHT_BLUE, Ui.INK2);
      notice.setOnClickListener(new View.OnClickListener() {
        @Override public void onClick(View v) { if (openSettings != null) openSettings.run(); }
      });
      view.addView(notice, Ui.matchWrap());
    } else if (prefs.model().trim().isEmpty()) {
      view.addView(Ui.gap(activity, 6));
      view.addView(Ui.notice(activity, "No model selected. Tap the model button above to choose one.", Ui.WARN_BG, Color.parseColor("#FDE68A"), Ui.WARN), Ui.matchWrap());
    }

    chatScroll = new ScrollView(activity);
    chatScroll.setFillViewport(true);
    chatScroll.setBackgroundColor(Ui.BG);
    chatLog = Ui.col(activity);
    chatLog.setPadding(0, Ui.dp(activity, 6), 0, Ui.dp(activity, 6));
    chatScroll.addView(chatLog);
    view.addView(chatScroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

    LinearLayout inputRow = Ui.row(activity);
    inputRow.setGravity(Gravity.BOTTOM);
    input = Ui.multiInput(activity, "Ask about this case…", "", 1);
    input.setMinLines(1);
    input.setMaxLines(4);
    input.setTextSize(14.5f);
    inputRow.addView(input, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
    inputRow.addView(Ui.hgap(activity, 6));
    sendBtn = Ui.button(activity, "Send", true);
    sendBtn.setOnClickListener(new View.OnClickListener() {
      @Override public void onClick(View v) {
        onSendOrStop();
      }
    });
    inputRow.addView(sendBtn);
    view.addView(inputRow);

    renderMessages(null);
  }

  public void cancelOnLeave() {
    alive = false;
    ChatRun run = activeRun;
    activeRun = null;
    if (run != null) {
      run.alive = false;
      run.token.cancel();
    }
  }

  private String modelButtonText() {
    String m = prefs.model();
    return m == null || m.trim().isEmpty() ? "Choose a model ▾" : "Model: " + m + " ▾";
  }

  private void updateModelButton() {
    if (modelBtn != null) modelBtn.setText(modelButtonText());
  }

  private String providerStatus() {
    if (provider == null) return "No provider";
    StringBuilder sb = new StringBuilder();
    sb.append(provider.name);
    boolean keyMissing = provider.apiKey == null || provider.apiKey.trim().isEmpty();
    if (keyMissing) sb.append(" · no key");
    sb.append(prefs.useMcp() ? " · MCP on" : " · MCP off");
    return sb.toString();
  }

  private Provider defaultProvider() {
    List<Provider> providers = new ArrayList<Provider>();
    for (Map<String, Object> m : repo.list("provider")) providers.add(Provider.fromMap(m));
    if (providers.isEmpty()) return null;
    String id = prefs.providerId();
    for (Provider p : providers) if (p.id.equals(id)) return p;
    return providers.get(0);
  }

  private Provider findProvider(String id) {
    for (Map<String, Object> m : repo.list("provider")) {
      Provider p = Provider.fromMap(m);
      if (p.id.equals(id)) return p;
    }
    return null;
  }

  private List<Map<String, Object>> sortedMessages() {
    List<Map<String, Object>> messages = repo.listByCase("message", caseId);
    Collections.sort(messages, new Comparator<Map<String, Object>>() {
      @Override public int compare(Map<String, Object> a, Map<String, Object> b) {
        int c = Long.compare(Json.lng(a, "createdAt", 0), Json.lng(b, "createdAt", 0));
        if (c != 0) return c;
        return Long.compare(Json.lng(a, "updatedAt", 0), Json.lng(b, "updatedAt", 0));
      }
    });
    return messages;
  }

  private void openModelPicker() {
    provider = defaultProvider();
    if (provider == null) {
      Ui.toast(activity, "Add a model provider in Settings first.");
      if (openSettings != null) openSettings.run();
      return;
    }
    final Provider baseProvider = provider;
    ModelPickerDialog.show(activity, baseProvider, prefs.model(), true, true, new ModelPickerDialog.Listener() {
      @Override public void onPicked(String model) {
        prefs.setModel(model);
        Provider fresh = findProvider(baseProvider.id);
        if (fresh != null && !fresh.chatModels.contains(model)) {
          fresh.chatModels.add(model);
          repo.put("provider", fresh.toMap());
        }
        provider = fresh == null ? baseProvider : fresh;
        updateModelButton();
        statusView.setText(providerStatus());
      }

      @Override public void onModelsFetched(List<String> models) {
        Provider fresh = findProvider(baseProvider.id);
        if (fresh != null) {
          fresh.chatModels = new ArrayList<String>(models);
          if (!models.isEmpty() && (prefs.model().trim().isEmpty() || !models.contains(prefs.model()))) {
            prefs.setModel(models.get(0));
          }
          repo.put("provider", fresh.toMap());
          provider = fresh;
        }
        updateModelButton();
        statusView.setText(providerStatus());
      }
    });
  }

  private void onSendOrStop() {
    if (activeRun != null) {
      activeRun.token.cancel();
      sendBtn.setEnabled(false);
      sendBtn.setText("Stopping…");
      return;
    }
    startSend(input.getText().toString().trim());
  }

  private void setBusyUi(boolean isBusy) {
    busy = isBusy;
    sendBtn.setEnabled(true);
    if (isBusy) {
      sendBtn.setText("Stop");
      sendBtn.setBackgroundTintList(ColorStateList.valueOf(Ui.DANGER));
    } else {
      sendBtn.setText("Send");
      sendBtn.setBackgroundTintList(ColorStateList.valueOf(Ui.BLUE));
    }
  }

  private void startSend(final String q) {
    if (q.isEmpty() || busy) return;
    provider = defaultProvider();
    if (provider == null) {
      input.setText(q);
      renderMessages("Add a model provider in Settings first.");
      return;
    }
    String model = prefs.model();
    if (model.trim().isEmpty() && !provider.chatModels.isEmpty()) {
      model = provider.chatModels.get(0);
      prefs.setModel(model);
      updateModelButton();
    }
    if (model.trim().isEmpty()) {
      input.setText(q);
      renderMessages("Pick a model first. Tap the model button above, or add a model in Settings.");
      return;
    }
    try {
      ChatClient.validateBaseUrl(provider);
    } catch (ApiException e) {
      input.setText(q);
      renderMessages(e.getMessage());
      return;
    }

    final Provider providerUsed = provider;
    final String modelUsed = model.trim();
    final Skills.Skill skill = Skills.find(selectedSkillId);
    final List<Map<String, Object>> history = sortedMessages();

    Map<String, Object> userRec = new LinkedHashMap<String, Object>();
    userRec.put("caseId", caseId);
    userRec.put("role", "user");
    userRec.put("content", q);
    userRec.put("createdAt", Long.valueOf(System.currentTimeMillis()));
    Map<String, Object> savedUser = repo.put("message", userRec);

    final ChatRun run = new ChatRun();
    run.token = new CancelToken();
    run.userMsgId = Json.str(savedUser, "id");
    run.question = q;
    activeRun = run;

    input.setText("");
    renderMessages(null);
    setBusyUi(true);
    addPendingBubble(run);

    io.execute(new Runnable() {
      @Override public void run() {
        executeChat(run, providerUsed, modelUsed, q, history, skill);
      }
    });
  }

  private void executeChat(
      final ChatRun run,
      final Provider providerUsed,
      final String modelUsed,
      final String q,
      final List<Map<String, Object>> history,
      final Skills.Skill skill) {
    try {
      ChatEngine.Outcome outcome = ChatEngine.run(
          repo,
          prefs,
          caseRec,
          providerUsed,
          modelUsed,
          q,
          history,
          skill,
          run.token,
          new ChatClient.DeltaListener() {
            @Override public void onDelta(final String delta) {
              if (!run.alive) return;
              activity.runOnUiThread(new Runnable() {
                @Override public void run() {
                  if (!run.alive) return;
                  run.streamText.append(delta);
                  if (run.streamView != null) {
                    run.streamView.setText(run.streamText.toString());
                    chatScroll.post(new Runnable() {
                      @Override public void run() { chatScroll.fullScroll(View.FOCUS_DOWN); }
                    });
                  }
                }
              });
            }
          });

      Map<String, Object> rec = new LinkedHashMap<String, Object>();
      rec.put("caseId", caseId);
      rec.put("role", "assistant");
      rec.put("content", outcome.answer);
      rec.put("createdAt", Long.valueOf(System.currentTimeMillis()));
      rec.put("sources", outcome.sources);
      if (!outcome.trace.isEmpty()) rec.put("toolTrace", outcome.trace);
      repo.put("message", rec);

      activity.runOnUiThread(new Runnable() {
        @Override public void run() {
          if (!run.alive) return;
          if (activeRun == run) activeRun = null;
          setBusyUi(false);
          renderMessages(null);
        }
      });
    } catch (ApiException e) {
      if (e.cancelled) handleFailure(run, null);
      else handleFailure(run, e.getMessage());
    } catch (Exception e) {
      handleFailure(run, e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage());
    }
  }

  private void handleFailure(final ChatRun run, final String message) {
    try {
      repo.delete("message", run.userMsgId);
    } catch (Exception ignored) {
      // Keep the original error visible.
    }
    activity.runOnUiThread(new Runnable() {
      @Override public void run() {
        if (!run.alive) return;
        if (activeRun == run) activeRun = null;
        setBusyUi(false);
        input.setText(run.question);
        input.setSelection(input.getText().length());
        if (message == null) {
          renderMessages(null);
          Ui.toast(activity, "Stopped. Your question is back in the box.");
        } else {
          renderMessages(message + "\n\nYour question was put back in the box. Check the setting and tap Send again.");
        }
      }
    });
  }

  private void addPendingBubble(ChatRun run) {
    LinearLayout row = Ui.row(activity);
    LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    rowLp.bottomMargin = Ui.dp(activity, 8);
    row.setLayoutParams(rowLp);
    row.setGravity(Gravity.START);
    LinearLayout bubble = Ui.col(activity);
    bubble.setBackground(Ui.round(Ui.CARD, 14, activity, Ui.LINE, 1));
    bubble.setPadding(Ui.dp(activity, 12), Ui.dp(activity, 9), Ui.dp(activity, 12), Ui.dp(activity, 9));
    TextView tv = Ui.text(activity, "Reading the record…", 14.5f, Ui.MUTED, false);
    bubble.addView(tv);
    row.addView(bubble);
    chatLog.addView(row);
    run.streamView = tv;
    scrollToBottom();
  }

  private void scrollToBottom() {
    chatScroll.post(new Runnable() {
      @Override public void run() { chatScroll.fullScroll(View.FOCUS_DOWN); }
    });
  }

  private void renderMessages(String transientError) {
    chatLog.removeAllViews();
    List<Map<String, Object>> messages = sortedMessages();
    if (messages.isEmpty() && transientError == null) {
      chatLog.addView(
          Ui.notice(
              activity,
              "Ask about your case. Answers use your documents and cite the page. Add documents in the Documents tab to give the model more to work with.",
              Ui.SOFT_BLUE,
              Ui.LIGHT_BLUE,
              Ui.INK2),
          Ui.matchWrap());
      return;
    }
    int maxTextWidth = (int) (activity.getResources().getDisplayMetrics().widthPixels * 0.84f) - Ui.dp(activity, 26);
    for (Map<String, Object> m : messages) {
      addBubble(Json.str(m, "role").equals("user"), Json.str(m, "content"), Json.str(m, "toolTrace"), sourcesLine(m.get("sources")), maxTextWidth);
    }
    if (transientError != null && !transientError.isEmpty()) {
      LinearLayout row = Ui.row(activity);
      LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
      rowLp.bottomMargin = Ui.dp(activity, 8);
      row.setLayoutParams(rowLp);
      row.setGravity(Gravity.START);
      TextView bubble = Ui.text(activity, "⚠ " + transientError, 13.5f, Ui.DANGER, false);
      bubble.setBackground(Ui.round(Ui.DANGER_BG, 14, activity, Ui.DANGER_LINE, 1));
      bubble.setPadding(Ui.dp(activity, 12), Ui.dp(activity, 10), Ui.dp(activity, 12), Ui.dp(activity, 10));
      bubble.setMaxWidth((int) (activity.getResources().getDisplayMetrics().widthPixels * 0.9f));
      bubble.setTextIsSelectable(true);
      row.addView(bubble);
      chatLog.addView(row);
    }
    scrollToBottom();
  }

  private void addBubble(boolean user, String content, String toolTrace, String sources, int maxTextWidth) {
    LinearLayout row = Ui.row(activity);
    LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    rowLp.bottomMargin = Ui.dp(activity, 8);
    row.setLayoutParams(rowLp);
    row.setGravity(user ? Gravity.END : Gravity.START);

    LinearLayout bubble = Ui.col(activity);
    bubble.setBackground(Ui.round(user ? Ui.USER_BUBBLE : Ui.CARD, 14, activity, user ? Ui.USER_BUBBLE : Ui.LINE, user ? 0 : 1));
    bubble.setPadding(Ui.dp(activity, 12), Ui.dp(activity, 9), Ui.dp(activity, 12), Ui.dp(activity, 9));

    TextView tv = Ui.text(activity, content == null ? "" : content, 14.5f, user ? Color.WHITE : Ui.INK, false);
    tv.setTextIsSelectable(true);
    tv.setMaxWidth(maxTextWidth);
    bubble.addView(tv);

    if (!user) {
      if (toolTrace != null && !toolTrace.trim().isEmpty()) {
        TextView tr = Ui.text(activity, toolTrace.trim(), 11.5f, Ui.MUTED, false);
        tr.setPadding(0, Ui.dp(activity, 6), 0, 0);
        tr.setMaxWidth(maxTextWidth);
        bubble.addView(tr);
      }
      if (sources != null && !sources.isEmpty()) {
        TextView src = Ui.text(activity, sources, 11.5f, Ui.MUTED, false);
        src.setPadding(0, Ui.dp(activity, 6), 0, 0);
        src.setMaxWidth(maxTextWidth);
        bubble.addView(src);
      }
    }
    row.addView(bubble);
    chatLog.addView(row);
  }

  private String sourcesLine(Object sourcesObj) {
    List<Object> list = Json.arr(sourcesObj);
    if (list.isEmpty()) return "";
    StringBuilder sb = new StringBuilder("Sources: ");
    Set<String> seen = new LinkedHashSet<String>();
    for (Object item : list) {
      Map<String, Object> s = Json.obj(item);
      String label = Json.str(s, "docName", "Document") + " p. " + Json.integer(s, "page", 1);
      if (!seen.add(label)) continue;
      if (sb.length() > "Sources: ".length()) sb.append(" · ");
      sb.append(label);
      if (seen.size() >= 4) break;
    }
    return sb.length() > "Sources: ".length() ? sb.toString() : "";
  }
}
