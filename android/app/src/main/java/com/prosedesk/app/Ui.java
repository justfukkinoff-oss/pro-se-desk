package com.prosedesk.app;

import android.app.Activity;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.InputType;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

/** Small helpers for building the native screens in code. No XML layouts, no WebView. */
public final class Ui {
  private Ui() {}

  public static final int BLUE = Color.parseColor("#2563EB");
  public static final int BLUE_DARK = Color.parseColor("#1D4ED8");
  public static final int SLATE = Color.parseColor("#0F172A");
  public static final int INK = Color.parseColor("#0F172A");
  public static final int INK2 = Color.parseColor("#334155");
  public static final int MUTED = Color.parseColor("#64748B");
  public static final int BG = Color.parseColor("#F3F5F8");
  public static final int CARD = Color.parseColor("#FFFFFF");
  public static final int LINE = Color.parseColor("#E2E8F0");
  public static final int DANGER = Color.parseColor("#DC2626");
  public static final int DANGER_BG = Color.parseColor("#FEF2F2");
  public static final int DANGER_LINE = Color.parseColor("#FECACA");
  public static final int OK = Color.parseColor("#047857");
  public static final int OK_BG = Color.parseColor("#ECFDF5");
  public static final int WARN = Color.parseColor("#B45309");
  public static final int WARN_BG = Color.parseColor("#FFFBEB");
  public static final int SOFT_BLUE = Color.parseColor("#EFF6FF");
  public static final int LIGHT_BLUE = Color.parseColor("#BFDBFE");
  public static final int PALE_BLUE = Color.parseColor("#93C5FD");
  public static final int CHIP = Color.parseColor("#E2E8F0");
  public static final int USER_BUBBLE = Color.parseColor("#2563EB");

  public static int dp(Context c, int value) {
    return Math.round(value * c.getResources().getDisplayMetrics().density);
  }

  public static GradientDrawable round(int fill, int radiusDp, Context c, int strokeColor, int strokeDp) {
    GradientDrawable g = new GradientDrawable();
    g.setShape(GradientDrawable.RECTANGLE);
    g.setColor(fill);
    g.setCornerRadius(dp(c, radiusDp));
    if (strokeDp > 0) g.setStroke(dp(c, strokeDp), strokeColor);
    return g;
  }

  public static LinearLayout col(Context c) {
    LinearLayout l = new LinearLayout(c);
    l.setOrientation(LinearLayout.VERTICAL);
    return l;
  }

  public static LinearLayout row(Context c) {
    LinearLayout l = new LinearLayout(c);
    l.setOrientation(LinearLayout.HORIZONTAL);
    l.setGravity(Gravity.CENTER_VERTICAL);
    return l;
  }

  public static View gap(Context c, int heightDp) {
    View v = new View(c);
    v.setLayoutParams(new LinearLayout.LayoutParams(1, dp(c, heightDp)));
    return v;
  }

  public static View hgap(Context c, int widthDp) {
    View v = new View(c);
    v.setLayoutParams(new LinearLayout.LayoutParams(dp(c, widthDp), 1));
    return v;
  }

  public static void margins(View v, int left, int top, int right, int bottom) {
    ViewGroup.LayoutParams raw = v.getLayoutParams();
    if (raw instanceof LinearLayout.LayoutParams) {
      LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) raw;
      lp.setMargins(dp(v.getContext(), left), dp(v.getContext(), top), dp(v.getContext(), right), dp(v.getContext(), bottom));
      v.setLayoutParams(lp);
    }
  }

  public static TextView text(Context c, String s, float sp, int color, boolean bold) {
    TextView t = new TextView(c);
    t.setText(s == null ? "" : s);
    t.setTextSize(sp);
    t.setTextColor(color);
    if (bold) t.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
    t.setLineSpacing(0, 1.15f);
    return t;
  }

  public static TextView title(Context c, String s) {
    return text(c, s, 20, INK, true);
  }

  public static TextView cardTitle(Context c, String s) {
    return text(c, s, 16, INK, true);
  }

  public static TextView label(Context c, String s) {
    TextView t = text(c, s, 12, INK2, true);
    t.setPadding(0, dp(c, 8), 0, dp(c, 4));
    return t;
  }

  public static TextView hint(Context c, String s) {
    TextView t = text(c, s, 12.5f, MUTED, false);
    return t;
  }

  public static TextView notice(Context c, String message, int bg, int border, int ink) {
    TextView t = text(c, message, 13, ink, false);
    t.setBackground(round(bg, 10, c, border, 1));
    t.setPadding(dp(c, 12), dp(c, 10), dp(c, 12), dp(c, 10));
    t.setLineSpacing(0, 1.2f);
    return t;
  }

  public static LinearLayout card(Context c) {
    LinearLayout l = col(c);
    l.setBackground(round(CARD, 14, c, LINE, 1));
    l.setPadding(dp(c, 15), dp(c, 13), dp(c, 15), dp(c, 15));
    l.setElevation(dp(c, 1));
    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    lp.bottomMargin = dp(c, 12);
    l.setLayoutParams(lp);
    return l;
  }

  public static LinearLayout page(Context c) {
    LinearLayout l = col(c);
    l.setBackgroundColor(BG);
    l.setPadding(dp(c, 14), dp(c, 14), dp(c, 14), dp(c, 28));
    return l;
  }

  public static ScrollView scroll(Context c) {
    ScrollView sv = new ScrollView(c);
    sv.setBackgroundColor(BG);
    sv.setFillViewport(true);
    return sv;
  }

  public static Button button(Context c, String text, boolean primary) {
    return button(c, text, primary, 44, 14);
  }

  public static Button smallButton(Context c, String text, boolean primary) {
    return button(c, text, primary, 38, 13);
  }

  public static Button dangerButton(Context c, String text) {
    Button b = button(c, text, false, 42, 13.5f);
    b.setBackgroundTintList(ColorStateList.valueOf(Color.parseColor("#FEE2E2")));
    b.setTextColor(DANGER);
    return b;
  }

  private static Button button(Context c, String text, boolean primary, int heightDp, float textSp) {
    Button b = new Button(c);
    b.setAllCaps(false);
    b.setText(text);
    b.setTextSize(textSp);
    b.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
    b.setMinHeight(0);
    b.setMinimumHeight(dp(c, heightDp));
    b.setMinimumWidth(0);
    b.setPadding(dp(c, 12), dp(c, 6), dp(c, 12), dp(c, 6));
    if (primary) {
      b.setBackgroundTintList(ColorStateList.valueOf(BLUE));
      b.setTextColor(Color.WHITE);
    } else {
      b.setBackgroundTintList(ColorStateList.valueOf(CHIP));
      b.setTextColor(INK);
    }
    b.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(c, heightDp)));
    return b;
  }

  public static EditText input(Context c, String hint, String value, int inputType) {
    EditText e = new EditText(c);
    e.setText(value == null ? "" : value);
    e.setHint(hint == null ? "" : hint);
    e.setTextSize(14.5f);
    e.setTextColor(INK);
    e.setHintTextColor(Color.parseColor("#94A3B8"));
    e.setInputType(inputType);
    e.setBackground(round(Color.WHITE, 10, c, LINE, 1));
    e.setPadding(dp(c, 11), dp(c, 9), dp(c, 11), dp(c, 9));
    e.setMinHeight(dp(c, 46));
    e.setLineSpacing(0, 1.15f);
    return e;
  }

  public static EditText multiInput(Context c, String hint, String value, int lines) {
    EditText e = input(c, hint, value, InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
    e.setGravity(Gravity.TOP | Gravity.START);
    e.setSingleLine(false);
    e.setMinLines(lines);
    e.setMaxLines(Math.max(lines + 8, 12));
    e.setHorizontallyScrolling(false);
    e.setVerticalScrollBarEnabled(true);
    return e;
  }

  public static void addField(LinearLayout parent, Context c, String label, View field) {
    parent.addView(label(c, label));
    field.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
    parent.addView(field);
  }

  /** Dark slate top bar with optional back arrow, subtitle and a right action. */
  public static LinearLayout topBar(
      final Activity activity,
      String title,
      String subtitle,
      final Runnable onBack,
      String rightText,
      final Runnable onRight) {
    LinearLayout bar = row(activity);
    bar.setBackgroundColor(SLATE);
    bar.setMinimumHeight(dp(activity, 56));
    bar.setPadding(dp(activity, 8), dp(activity, 8), dp(activity, 8), dp(activity, 8));
    bar.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
    if (onBack != null) {
      TextView back = text(activity, "‹", 30, Color.WHITE, false);
      back.setPadding(dp(activity, 10), 0, dp(activity, 10), dp(activity, 3));
      back.setContentDescription("Back");
      back.setOnClickListener(new View.OnClickListener() {
        @Override public void onClick(View v) { onBack.run(); }
      });
      bar.addView(back);
    } else {
      bar.setPadding(dp(activity, 16), dp(activity, 8), dp(activity, 8), dp(activity, 8));
    }
    LinearLayout titles = col(activity);
    titles.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
    TextView t = text(activity, title, 17, Color.WHITE, true);
    t.setSingleLine(true);
    t.setEllipsize(TextUtils.TruncateAt.END);
    t.setTag("title");
    titles.addView(t);
    if (subtitle != null && !subtitle.isEmpty()) {
      TextView s = text(activity, subtitle, 11.5f, LIGHT_BLUE, false);
      s.setSingleLine(true);
      s.setEllipsize(TextUtils.TruncateAt.END);
      s.setTag("subtitle");
      titles.addView(s);
    }
    bar.addView(titles);
    if (rightText != null && !rightText.isEmpty()) {
      TextView r = text(activity, rightText, 13.5f, PALE_BLUE, true);
      r.setPadding(dp(activity, 12), dp(activity, 10), dp(activity, 8), dp(activity, 10));
      r.setOnClickListener(new View.OnClickListener() {
        @Override public void onClick(View v) { if (onRight != null) onRight.run(); }
      });
      bar.addView(r);
    }
    return bar;
  }

  public static void toast(Context c, String message) {
    Toast.makeText(c.getApplicationContext(), message == null ? "" : message, Toast.LENGTH_LONG).show();
  }

  public static LinearLayout.LayoutParams matchWrap() {
    return new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
  }

  public static LinearLayout.LayoutParams weightWrap(float weight) {
    return new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, weight);
  }

  /** Short label for a case status. */
  public static String caseTypeLabel(String value) {
    if ("habeas-2254".equals(value)) return "Habeas — 28 U.S.C. § 2254 (state custody)";
    if ("habeas-2241".equals(value)) return "Habeas — 28 U.S.C. § 2241 (federal custody)";
    if ("motion-2255".equals(value)) return "Motion to vacate — 28 U.S.C. § 2255";
    if ("criminal".equals(value)) return "Criminal trial court";
    if ("appeal".equals(value)) return "Direct appeal";
    if ("post-conviction".equals(value)) return "State post-conviction";
    if ("civil".equals(value)) return "Civil";
    if ("other".equals(value)) return "Other";
    return value == null ? "" : value;
  }

  public static final String[] CASE_TYPES = new String[] {
    "habeas-2254", "habeas-2241", "motion-2255", "criminal", "appeal", "post-conviction", "civil", "other"
  };
}
