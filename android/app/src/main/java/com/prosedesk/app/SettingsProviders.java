package com.prosedesk.app;

import android.app.AlertDialog;
import android.content.DialogInterface;
import android.graphics.Color;
import android.text.InputType;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.Spinner;
import android.widget.TextView;

import com.prosedesk.app.core.ApiException;
import com.prosedesk.app.core.ChatClient;
import com.prosedesk.app.core.Provider;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Settings section for model providers: presets, keys, model lists, tests and default model. */
final class SettingsProviders {
  private final SettingsActivity host;

  SettingsProviders(SettingsActivity host) {
    this.host = host;
  }

  LinearLayout build(final List<Provider> providers) {
    LinearLayout card = Ui.card(host);
    card.addView(Ui.cardTitle(host, "Model providers"));

    LinearLayout addRow = Ui.row(host);
    final Spinner presetSpinner = new Spinner(host);
    List<String> presetNames = new ArrayList<String>();
    for (ChatClient.Preset p : ChatClient.PROVIDER_PRESETS) presetNames.add(p.name);
    ArrayAdapter<String> adapter = new ArrayAdapter<String>(host, android.R.layout.simple_spinner_item, presetNames);
    adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
    presetSpinner.setAdapter(adapter);
    addRow.addView(presetSpinner, Ui.weightWrap(1));
    addRow.addView(Ui.hgap(host, 8));
    Button addBtn = Ui.smallButton(host, "Add", true);
    addBtn.setOnClickListener(new View.OnClickListener() {
      @Override public void onClick(View v) {
        int pos = Math.max(0, Math.min(ChatClient.PROVIDER_PRESETS.length - 1, presetSpinner.getSelectedItemPosition()));
        ChatClient.Preset preset = ChatClient.PROVIDER_PRESETS[pos];
        Provider p = new Provider(Repo.newId(), preset.name.startsWith("Custom") ? "Custom provider" : preset.name, preset.baseUrl, "", Arrays.asList(preset.models));
        host.repo.put("provider", p.toMap());
        host.prefs.setProviderId(p.id);
        host.prefs.setModel(p.chatModels.isEmpty() ? "" : p.chatModels.get(0));
        Ui.toast(host, "Provider added. Paste your key, then tap Save or Fetch models.");
        host.render();
      }
    });
    addRow.addView(addBtn);
    card.addView(Ui.gap(host, 8));
    card.addView(addRow);
    card.addView(Ui.gap(host, 4));
    card.addView(Ui.hint(host, "Presets fill the base URL. You can edit every field."));

    if (providers.isEmpty()) {
      card.addView(Ui.gap(host, 8));
      card.addView(Ui.notice(host, "No provider yet. Pick OpenRouter, NVIDIA NIM, Groq, OpenAI or another OpenAI-compatible endpoint above, then tap Add. You bring the API key.", Ui.SOFT_BLUE, Ui.LIGHT_BLUE, Ui.INK2));
    } else {
      card.addView(Ui.gap(host, 8));
      Provider defaultProv = host.defaultProvider(providers);
      for (Provider p : providers) {
        card.addView(buildProviderBox(p, defaultProv != null && defaultProv.id.equals(p.id), defaultProv, providers));
      }
    }

    card.addView(Ui.gap(host, 4));
    Provider def = host.defaultProvider(providers);
    card.addView(Ui.label(host, "Default model"));
    final Provider defForPicker = def;
    Button modelBtn = Ui.smallButton(host, host.prefs.model().isEmpty() ? "Choose a model (search inside)" : host.prefs.model(), false);
    modelBtn.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(host, 44)));
    modelBtn.setGravity(android.view.Gravity.START | android.view.Gravity.CENTER_VERTICAL);
    modelBtn.setTextColor(Ui.INK);
    modelBtn.setBackgroundTintList(android.content.res.ColorStateList.valueOf(Color.WHITE));
    modelBtn.setBackground(Ui.round(Color.WHITE, 10, host, Ui.LINE, 1));
    modelBtn.setOnClickListener(new View.OnClickListener() {
      @Override public void onClick(View v) {
        if (defForPicker == null) {
          Ui.toast(host, "Add a provider first.");
          return;
        }
        ModelPickerDialog.show(host, defForPicker, host.prefs.model(), true, true, new ModelPickerDialog.Listener() {
          @Override public void onPicked(String model) {
            host.prefs.setModel(model);
            Provider fresh = host.findProvider(defForPicker.id);
            if (fresh != null && !fresh.chatModels.contains(model)) {
              fresh.chatModels.add(model);
              host.repo.put("provider", fresh.toMap());
            }
            host.render();
          }

          @Override public void onModelsFetched(List<String> models) {
            Provider fresh = host.findProvider(defForPicker.id);
            if (fresh != null) {
              fresh.chatModels = new ArrayList<String>(models);
              if (!models.isEmpty() && (host.prefs.model().isEmpty() || !models.contains(host.prefs.model()))) {
                host.prefs.setModel(models.get(0));
              }
              host.repo.put("provider", fresh.toMap());
            }
            host.render();
          }
        });
      }
    });
    card.addView(modelBtn);
    card.addView(Ui.gap(host, 4));
    card.addView(Ui.hint(host, def == null
        ? "Add a provider first."
        : "From " + def.name + ". Tap to open a searchable list. Fetch models or type a custom name."));

    card.addView(Ui.gap(host, 8));
    final TextView tempLabel = Ui.label(host, "Temperature — " + String.format(java.util.Locale.ROOT, "%.1f", host.prefs.temperature()));
    card.addView(tempLabel);
    SeekBar temp = new SeekBar(host);
    temp.setMax(10);
    temp.setProgress(Math.round(host.prefs.temperature() * 10f));
    temp.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
      @Override public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
        tempLabel.setText("Temperature — " + String.format(java.util.Locale.ROOT, "%.1f", progress / 10f));
        if (fromUser) host.prefs.setTemperature(progress / 10f);
      }
      @Override public void onStartTrackingTouch(SeekBar seekBar) {}
      @Override public void onStopTrackingTouch(SeekBar seekBar) { host.prefs.setTemperature(seekBar.getProgress() / 10f); }
    });
    card.addView(temp);
    card.addView(Ui.hint(host, "Keep this low for legal work."));
    return card;
  }

  private LinearLayout buildProviderBox(final Provider p, boolean isDefault, final Provider defaultProv, final List<Provider> allProviders) {
    final LinearLayout box = host.subCard();
    final Provider original = p.copy();

    LinearLayout top = Ui.row(host);
    final EditText name = Ui.input(host, "Provider name", p.name, InputType.TYPE_CLASS_TEXT);
    top.addView(name, Ui.weightWrap(1));
    if (isDefault) {
      top.addView(Ui.hgap(host, 6));
      TextView badge = Ui.text(host, "DEFAULT", 10.5f, Ui.OK, true);
      badge.setBackground(Ui.round(Ui.OK_BG, 20, host, Ui.OK_BG, 0));
      badge.setPadding(Ui.dp(host, 8), Ui.dp(host, 4), Ui.dp(host, 8), Ui.dp(host, 4));
      top.addView(badge);
    }
    box.addView(top);

    final EditText baseUrl = Ui.input(host, "https://api.example.com/v1", p.baseUrl, InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
    Ui.addField(box, host, "Base URL", baseUrl);
    final EditText apiKey = Ui.input(host, "sk-…", p.apiKey, InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
    Ui.addField(box, host, "API key", apiKey);
    box.addView(Ui.hint(host, "Stored on this phone only. It is sent only to this provider's endpoint."));
    box.addView(Ui.gap(host, 4));
    box.addView(Ui.hint(host, p.chatModels.isEmpty()
        ? "No model list yet. Tap Fetch models to load it from the endpoint."
        : p.chatModels.size() + " model" + (p.chatModels.size() == 1 ? "" : "s") + " loaded. Pick the default model in the picker below."));

    final TextView status = Ui.text(host, "", 12.5f, Ui.INK2, false);
    status.setVisibility(View.GONE);
    box.addView(status);
    box.addView(Ui.gap(host, 6));

    LinearLayout actionRow = Ui.row(host);
    final Button saveBtn = Ui.smallButton(host, "Save", true);
    final Button fetchBtn = Ui.smallButton(host, "Fetch models", false);
    final Button testBtn = Ui.smallButton(host, "Test", false);
    actionRow.addView(saveBtn);
    actionRow.addView(Ui.hgap(host, 6));
    actionRow.addView(fetchBtn);
    actionRow.addView(Ui.hgap(host, 6));
    actionRow.addView(testBtn);
    box.addView(actionRow);

    LinearLayout actionRow2 = Ui.row(host);
    actionRow2.setPadding(0, Ui.dp(host, 6), 0, 0);
    if (!isDefault) {
      Button makeDefault = Ui.smallButton(host, "Use as default", false);
      makeDefault.setOnClickListener(new View.OnClickListener() {
        @Override public void onClick(View v) {
          Provider draft = readProviderDraft(original, name, baseUrl, apiKey);
          host.repo.put("provider", draft.toMap());
          host.prefs.setProviderId(draft.id);
          if (host.prefs.model().isEmpty() || !draft.chatModels.contains(host.prefs.model())) {
            host.prefs.setModel(draft.chatModels.isEmpty() ? "" : draft.chatModels.get(0));
          }
          Ui.toast(host, "Default provider set.");
          host.render();
        }
      });
      actionRow2.addView(makeDefault);
      actionRow2.addView(Ui.hgap(host, 6));
    }
    Button deleteBtn = Ui.dangerButton(host, "Delete");
    deleteBtn.setOnClickListener(new View.OnClickListener() {
      @Override public void onClick(View v) {
        confirmDeleteProvider(original);
      }
    });
    actionRow2.addView(deleteBtn);
    box.addView(actionRow2);

    saveBtn.setOnClickListener(new View.OnClickListener() {
      @Override public void onClick(View v) {
        Provider draft = readProviderDraft(original, name, baseUrl, apiKey);
        if (draft.baseUrl.isEmpty()) {
          host.showStatus(status, "Add a base URL first. Example: https://openrouter.ai/api/v1", Ui.DANGER);
          baseUrl.requestFocus();
          return;
        }
        host.repo.put("provider", draft.toMap());
        Ui.toast(host, "Provider saved.");
        host.render();
      }
    });

    fetchBtn.setOnClickListener(new View.OnClickListener() {
      @Override public void onClick(View v) {
        final Provider draft = readProviderDraft(original, name, baseUrl, apiKey);
        try {
          ChatClient.validateBaseUrl(draft);
        } catch (ApiException e) {
          host.showStatus(status, e.getMessage(), Ui.DANGER);
          return;
        }
        fetchBtn.setEnabled(false);
        testBtn.setEnabled(false);
        host.showStatus(status, "Fetching models from " + (draft.name.isEmpty() ? "provider" : draft.name) + "…", Ui.INK2);
        host.io.execute(new Runnable() {
          @Override public void run() {
            try {
              final List<String> models = ChatClient.listModels(draft);
              host.runOnUiThread(new Runnable() {
                @Override public void run() {
                  if (host.isFinishing() || host.isDestroyed()) return;
                  Provider updated = readProviderDraft(original, name, baseUrl, apiKey);
                  updated.chatModels = new ArrayList<String>(models);
                  host.repo.put("provider", updated.toMap());
                  String defId = host.prefs.providerId();
                  if (updated.id.equals(defId) || defId.isEmpty()) {
                    host.prefs.setProviderId(updated.id);
                    if (!models.isEmpty() && (host.prefs.model().isEmpty() || !models.contains(host.prefs.model()))) {
                      host.prefs.setModel(models.get(0));
                    }
                  }
                  Ui.toast(host, models.isEmpty()
                      ? "The endpoint returned no model names. Type a model name in the picker below."
                      : "Found " + models.size() + " models. Pick the default model below.");
                  host.render();
                }
              });
            } catch (final ApiException e) {
              host.runOnUiThread(new Runnable() {
                @Override public void run() {
                  if (host.isFinishing() || host.isDestroyed()) return;
                  fetchBtn.setEnabled(true);
                  testBtn.setEnabled(true);
                  host.showStatus(status, e.getMessage(), Ui.DANGER);
                }
              });
            } catch (final RuntimeException e) {
              host.runOnUiThread(new Runnable() {
                @Override public void run() {
                  if (host.isFinishing() || host.isDestroyed()) return;
                  fetchBtn.setEnabled(true);
                  testBtn.setEnabled(true);
                  host.showStatus(status, "Could not list models: " + e.getMessage(), Ui.DANGER);
                }
              });
            }
          }
        });
      }
    });

    testBtn.setOnClickListener(new View.OnClickListener() {
      @Override public void onClick(View v) {
        final Provider draft = readProviderDraft(original, name, baseUrl, apiKey);
        String base;
        try {
          base = ChatClient.validateBaseUrl(draft);
        } catch (ApiException e) {
          host.showStatus(status, e.getMessage(), Ui.DANGER);
          return;
        }
        draft.baseUrl = base;
        String modelForTest = draft.id.equals(host.prefs.providerId()) && !host.prefs.model().isEmpty()
            ? host.prefs.model()
            : (draft.chatModels.isEmpty() ? "" : draft.chatModels.get(0));
        if (modelForTest.isEmpty()) {
          host.showStatus(status, "Choose a default model below first, or tap Fetch models to load a list.", Ui.DANGER);
          return;
        }
        fetchBtn.setEnabled(false);
        testBtn.setEnabled(false);
        host.showStatus(status, "Testing " + draft.name + " with " + modelForTest + "…", Ui.INK2);
        final String modelUsed = modelForTest;
        host.io.execute(new Runnable() {
          @Override public void run() {
            try {
              final String reply = ChatClient.testProvider(draft, modelUsed);
              host.runOnUiThread(new Runnable() {
                @Override public void run() {
                  if (host.isFinishing() || host.isDestroyed()) return;
                  fetchBtn.setEnabled(true);
                  testBtn.setEnabled(true);
                  host.showStatus(status, "Connected (" + modelUsed + "): " + reply, Ui.OK);
                  Ui.toast(host, "Test reply: " + reply);
                }
              });
            } catch (final ApiException e) {
              host.runOnUiThread(new Runnable() {
                @Override public void run() {
                  if (host.isFinishing() || host.isDestroyed()) return;
                  fetchBtn.setEnabled(true);
                  testBtn.setEnabled(true);
                  host.showStatus(status, e.getMessage(), Ui.DANGER);
                  Ui.toast(host, e.getMessage());
                }
              });
            } catch (final RuntimeException e) {
              host.runOnUiThread(new Runnable() {
                @Override public void run() {
                  if (host.isFinishing() || host.isDestroyed()) return;
                  fetchBtn.setEnabled(true);
                  testBtn.setEnabled(true);
                  host.showStatus(status, "Test failed: " + e.getMessage(), Ui.DANGER);
                }
              });
            }
          }
        });
      }
    });

    return box;
  }

  private Provider readProviderDraft(Provider original, EditText name, EditText baseUrl, EditText apiKey) {
    Provider p = original.copy();
    String n = name.getText().toString().trim();
    p.name = n.isEmpty() ? "Provider" : n;
    p.baseUrl = ChatClient.cleanBaseUrl(baseUrl.getText().toString());
    p.apiKey = apiKey.getText().toString().trim();
    return p;
  }

  private void confirmDeleteProvider(final Provider p) {
    new AlertDialog.Builder(host)
        .setTitle("Delete provider?")
        .setMessage("Delete " + p.name + " and its saved key from this phone?")
        .setPositiveButton("Delete", new DialogInterface.OnClickListener() {
          @Override public void onClick(DialogInterface dialog, int which) {
            host.repo.delete("provider", p.id);
            List<Provider> left = host.loadProviders();
            if (p.id.equals(host.prefs.providerId())) {
              if (left.isEmpty()) {
                host.prefs.setProviderId("");
                host.prefs.setModel("");
              } else {
                Provider next = left.get(0);
                host.prefs.setProviderId(next.id);
                host.prefs.setModel(next.chatModels.isEmpty() ? "" : next.chatModels.get(0));
              }
            }
            Ui.toast(host, "Provider deleted.");
            host.render();
          }
        })
        .setNegativeButton("Cancel", null)
        .show();
  }
}
