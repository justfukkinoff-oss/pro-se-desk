package com.prosedesk.app;

import android.app.AlertDialog;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;

import com.prosedesk.app.core.ApiException;
import com.prosedesk.app.core.ChatClient;
import com.prosedesk.app.core.Provider;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Searchable model drop-down. Loads the model list from the provider and lets the user type a custom model. */
public final class ModelPickerDialog {
  private ModelPickerDialog() {}

  public interface Listener {
    void onPicked(String model);
    void onModelsFetched(List<String> models);
  }

  public static void show(
      final Context context,
      final Provider provider,
      String current,
      final boolean allowCustom,
      boolean autoFetch,
      final Listener listener) {
    if (provider == null) {
      Ui.toast(context, "Add a model provider in Settings first.");
      return;
    }
    final List<String> all = new ArrayList<String>();
    Set<String> unique = new LinkedHashSet<String>();
    if (current != null && !current.trim().isEmpty()) unique.add(current.trim());
    for (String m : provider.chatModels) if (m != null && !m.trim().isEmpty()) unique.add(m.trim());
    all.addAll(unique);
    sortModels(all);

    LinearLayout box = Ui.col(context);
    box.setPadding(Ui.dp(context, 20), Ui.dp(context, 6), Ui.dp(context, 20), Ui.dp(context, 4));
    final EditText search = Ui.input(context, "Search models…", "", InputType.TYPE_CLASS_TEXT);
    box.addView(search, Ui.matchWrap());
    box.addView(Ui.gap(context, 6));
    final TextView status = Ui.hint(context, "");
    box.addView(status, Ui.matchWrap());
    box.addView(Ui.gap(context, 4));

    final ArrayAdapter<String> adapter = new ArrayAdapter<String>(context, android.R.layout.simple_list_item_1, new ArrayList<String>());
    final ListView list = new ListView(context);
    list.setAdapter(adapter);
    list.setDivider(null);
    list.setDividerHeight(0);
    box.addView(list, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(context, 290)));

    box.addView(Ui.gap(context, 6));
    final LinearLayout actions = Ui.row(context);
    final Button fetch = Ui.smallButton(context, "Fetch models", false);
    final Button useTyped = Ui.smallButton(context, "Use typed model", true);
    actions.addView(fetch);
    actions.addView(Ui.hgap(context, 8));
    actions.addView(useTyped);
    box.addView(actions, Ui.matchWrap());

    final AlertDialog dialog = new AlertDialog.Builder(context)
        .setTitle("Choose a model")
        .setView(box)
        .setNegativeButton("Close", null)
        .create();

    final Handler main = new Handler(Looper.getMainLooper());
    final ExecutorService io = Executors.newSingleThreadExecutor();

    final Runnable refresh = new Runnable() {
      @Override public void run() {
        String query = search.getText().toString().trim();
        String q = query.toLowerCase(Locale.ROOT);
        adapter.clear();
        for (String m : all) {
          if (q.isEmpty() || m.toLowerCase(Locale.ROOT).contains(q)) adapter.add(m);
        }
        adapter.notifyDataSetChanged();
        boolean showTyped = allowCustom && !query.isEmpty();
        useTyped.setVisibility(showTyped ? View.VISIBLE : View.GONE);
        if (showTyped) useTyped.setText("Use \"" + query + "\"");
        if (q.isEmpty()) {
          String cur = current == null ? "" : current.trim();
          if (cur.isEmpty()) {
            status.setText(all.isEmpty() ? "No models loaded yet. Tap Fetch models, or type a model name." : all.size() + " models");
          } else {
            status.setText("Current: " + cur + (all.size() > 1 ? " · " + all.size() + " models" : ""));
          }
        } else if (adapter.getCount() == 0) {
          status.setText(all.isEmpty() ? "Tap Fetch models, or type a model name." : "No model matches \"" + query + "\".");
        } else {
          status.setText(adapter.getCount() + " match" + (adapter.getCount() == 1 ? "" : "es"));
        }
      }
    };

    search.addTextChangedListener(new TextWatcher() {
      @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
      @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
      @Override public void afterTextChanged(Editable s) { refresh.run(); }
    });

    search.setOnEditorActionListener(new TextView.OnEditorActionListener() {
      @Override public boolean onEditorAction(TextView v, int actionId, android.view.KeyEvent event) {
        if (actionId == EditorInfo.IME_ACTION_DONE || actionId == EditorInfo.IME_ACTION_GO || actionId == EditorInfo.IME_ACTION_SEARCH) {
          String query = search.getText().toString().trim();
          if (adapter.getCount() > 0) {
            String picked = adapter.getItem(0);
            dialog.dismiss();
            listener.onPicked(picked);
          } else if (allowCustom && !query.isEmpty()) {
            dialog.dismiss();
            listener.onPicked(query);
          }
          return true;
        }
        return false;
      }
    });

    list.setOnItemClickListener(new android.widget.AdapterView.OnItemClickListener() {
      @Override public void onItemClick(android.widget.AdapterView<?> parent, View view, int position, long id) {
        String picked = adapter.getItem(position);
        if (picked == null) return;
        dialog.dismiss();
        listener.onPicked(picked);
      }
    });

    useTyped.setOnClickListener(new View.OnClickListener() {
      @Override public void onClick(View v) {
        String query = search.getText().toString().trim();
        if (query.isEmpty()) {
          Ui.toast(context, "Type a model name first.");
          return;
        }
        dialog.dismiss();
        listener.onPicked(query);
      }
    });

    fetch.setOnClickListener(new View.OnClickListener() {
      @Override public void onClick(View v) {
        fetch.setEnabled(false);
        status.setText("Loading models from " + (provider.name.isEmpty() ? "the provider" : provider.name) + "…");
        io.execute(new Runnable() {
          @Override public void run() {
            try {
              final List<String> fetched = ChatClient.listModels(provider);
              main.post(new Runnable() {
                @Override public void run() {
                  if (!dialog.isShowing()) return;
                  all.clear();
                  all.addAll(fetched);
                  sortModels(all);
                  if (allowCustom && current != null && !current.trim().isEmpty() && !all.contains(current.trim())) all.add(current.trim());
                  listener.onModelsFetched(fetched);
                  refresh.run();
                  status.setText(fetched.isEmpty() ? "The endpoint returned no model names. Type one and tap Use." : "Loaded " + fetched.size() + " model" + (fetched.size() == 1 ? "" : "s") + ".");
                  fetch.setEnabled(true);
                }
              });
            } catch (final ApiException e) {
              main.post(new Runnable() {
                @Override public void run() {
                  if (!dialog.isShowing()) return;
                  status.setText("Could not load models: " + e.getMessage());
                  fetch.setEnabled(true);
                  Ui.toast(context, e.getMessage());
                }
              });
            } catch (final RuntimeException e) {
              main.post(new Runnable() {
                @Override public void run() {
                  if (!dialog.isShowing()) return;
                  status.setText("Could not load models: " + e.getMessage());
                  fetch.setEnabled(true);
                }
              });
            }
          }
        });
      }
    });

    dialog.setOnDismissListener(new android.content.DialogInterface.OnDismissListener() {
      @Override public void onDismiss(android.content.DialogInterface d) {
        io.shutdownNow();
      }
    });

    dialog.show();
    refresh.run();
    if (autoFetch && all.isEmpty()) {
      fetch.post(new Runnable() {
        @Override public void run() { fetch.performClick(); }
      });
    }
  }

  private static void sortModels(List<String> models) {
    Collections.sort(models, new Comparator<String>() {
      @Override public int compare(String a, String b) {
        return a.compareToIgnoreCase(b);
      }
    });
  }
}
