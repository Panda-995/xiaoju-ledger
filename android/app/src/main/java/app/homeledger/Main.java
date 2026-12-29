package app.homeledger;

import static android.view.Gravity.*;
import static android.view.ViewGroup.LayoutParams.*;
import static app.homeledger.Ledger.*;
import static java.nio.charset.StandardCharsets.UTF_8;

import android.animation.*;
import android.app.*;
import android.content.*;
import android.content.res.*;
import android.graphics.*;
import android.graphics.drawable.*;
import android.net.Uri;
import android.os.Bundle;
import android.text.*;
import android.view.*;
import android.view.animation.*;
import android.view.inputmethod.*;
import android.widget.*;
import java.io.*;
import java.math.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Consumer;
import java.util.regex.*;
import org.json.*;

public class Main extends Activity {
  static final int FULL = MATCH_PARENT, WRAP = WRAP_CONTENT;
  static final int COCOA = 0xff392b24, YELLOW = 0xffffd04d, MINT = 0xff79dcba, RED = 0xffc64636;
  int ink, paper, canvas, soft, muted, green, line, butter;
  boolean dusk, mask, busy, motion = true, offline;
  FrameLayout root, shade;
  ScrollView scroll, sheetScroll;
  LinearLayout body, sheet, sheetFrame, sheetHeader;
  Entry activeEntry;
  boolean imeOpen;
  View openSwipe;
  TextView toast;
  ImageView buddy;

  final ExecutorService io = Executors.newSingleThreadExecutor();
  Profiles vault;
  JSONObject profile, book;
  HomeApi api;
  SharedPreferences prefs;
  int tab, report, day;
  YearMonth month = YearMonth.now();
  LocalDate point = LocalDate.now();
  int offset;
  String[] tabs = {"流水", "洞察", "资产", "我的"}, tabArt = {"home", "stats", "wallet", "mine"};

  interface Task<T> {
    T run() throws Exception;
  }

  interface Edit {
    void change(JSONObject b) throws Exception;
  }

  boolean remote() {
    return api != null;
  }

  boolean readOnly() {
    return offline || yes(book, "readonly");
  }

  boolean animated() {
    return motion && ValueAnimator.areAnimatorsEnabled();
  }

  int dp(float n) {
    return Math.round(n * getResources().getDisplayMetrics().density);
  }

  int width() {
    return getResources().getConfiguration().screenWidthDp;
  }

  boolean compact() {
    Configuration cfg = getResources().getConfiguration();
    return cfg.screenHeightDp <= 650 || cfg.screenWidthDp < 350;
  }

  int scaled(float sp) {
    return Math.round(
        android.util.TypedValue.applyDimension(
            android.util.TypedValue.COMPLEX_UNIT_SP, sp, getResources().getDisplayMetrics()));
  }

  // Fit the complete amount, including the last cents, inside its actual column.
  TextView fit(TextView label, int minDp, int maxSp) {
    label.setMaxLines(1);
    label.setAutoSizeTextTypeUniformWithConfiguration(
        dp(minDp),
        Math.max(dp(minDp) + 1, scaled(maxSp)),
        1,
        android.util.TypedValue.COMPLEX_UNIT_PX);
    return label;
  }

  int sz(int n) {
    return n < 0 ? n : dp(n);
  }

  int cell(int i) {
    return width() < 365 ? Math.max(10, i - 2) : i;
  }

  String amt(long n) {
    return mask ? "••••" : cash(n);
  }

  String yuan(long n) {
    return mask ? "••••" : "¥" + cash(n);
  }

  String str(EditText e) {
    return e.getText().toString().trim();
  }

  String secret(EditText e) {
    return e.getText().toString();
  }

  String must(EditText e) {
    if (str(e).isEmpty()) throw new IllegalArgumentException("请填写" + e.getHint());
    return str(e);
  }

  long positive(EditText e) {
    long a = cents(must(e));
    if (a <= 0 || a > 99999999999L) throw new IllegalArgumentException("金额须大于零且不超过 999,999,999.99");
    return a;
  }

  void palette() {
    ink = dusk ? 0xfffff2dc : COCOA;
    paper = dusk ? 0xff272937 : 0xfffffefa;
    canvas = dusk ? 0xff1d1c29 : 0xfff8f4eb;
    soft = dusk ? 0xff363849 : 0xfff6f2e9;
    muted = dusk ? 0xffc8bfc5 : 0xff706151;
    green = dusk ? 0xff8be3bf : 0xff117863;
    line = dusk ? 0xff4b4751 : 0xffeae2d5;
    butter = dusk ? 0xff474669 : 0xffffdf7b;
    getWindow()
        .getDecorView()
        .setSystemUiVisibility(
            dusk
                ? 0
                : View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR | View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR);
    getWindow().setStatusBarColor(tab == 0 ? butter : canvas);
    getWindow().setNavigationBarColor(paper);
  }

  @Override
  public void onCreate(Bundle state) {
    super.onCreate(state);
    vault = new Profiles(this);
    prefs = getSharedPreferences("ui", MODE_PRIVATE);
    dusk = prefs.getBoolean("dark", (getResources().getConfiguration().uiMode & 48) == 32);
    mask = prefs.getBoolean("mask", false);
    motion = prefs.getBoolean("motion", true);
    palette();
    root = new FrameLayout(this);
    root.setBackgroundColor(butter);
    setContentView(root);
    if (android.os.Build.VERSION.SDK_INT >= 30) {
      getWindow().setDecorFitsSystemWindows(false);
      root.setOnApplyWindowInsetsListener(
          (v, w) -> {
            Insets in =
                w.getInsets(
                    WindowInsets.Type.systemBars()
                        | WindowInsets.Type.displayCutout()
                        | WindowInsets.Type.ime());
            imeOpen =
                w.getInsets(WindowInsets.Type.ime()).bottom
                    > w.getInsets(WindowInsets.Type.navigationBars()).bottom;
            v.setPadding(in.left, in.top, in.right, in.bottom);
            if (activeEntry != null) activeEntry.updateKeyboard();
            return WindowInsets.CONSUMED;
          });
    } else {
      root.addOnLayoutChangeListener(
          (v, l, t, r, b, ol, ot, or, ob) -> {
            boolean visible = b - t + dp(130) < getWindow().getDecorView().getHeight();
            if (imeOpen != visible) {
              imeOpen = visible;
              if (activeEntry != null) activeEntry.updateKeyboard();
            }
          });
    }
    start(false);
  }

  @Override
  public void onConfigurationChanged(Configuration cfg) {
    super.onConfigurationChanged(cfg);
    if (root == null) return;
    if (book != null && !busy && shade == null) {
      int y = scroll == null ? 0 : scroll.getScrollY();
      render();
      ScrollView current = scroll;
      current.post(
          () -> {
            if (current == scroll) current.scrollTo(0, y);
          });
    } else root.requestLayout();
  }

  @Override
  protected void onDestroy() {
    super.onDestroy();
    io.submit(
        () -> {
          vault.lock();
          vault.db.close();
        });
    io.shutdown();
  }

  @Override
  public void onBackPressed() {
    if (busy) return;
    if (shade != null) {
      if (openSwipe != null) {
        closeSwipe();
        return;
      }
      if (backPanel != null) backPanel.run();
      else dismissPanel();
      return;
    }
    if (openSwipe != null) {
      closeSwipe();
      return;
    }
    if (book != null && tab != 0) {
      navigate(0);
      return;
    }
    if (book != null && day != 0) {
      day = 0;
      render();
      return;
    }
    super.onBackPressed();
  }

  GradientDrawable bg(int color, float radius, int border) {
    GradientDrawable d = new GradientDrawable();
    d.setColor(color);
    d.setCornerRadius(dp(radius));
    if (border != 0) d.setStroke(dp(1.35f), border);
    return d;
  }

  void pad(View v, int x, int y) {
    v.setPadding(dp(x), dp(y), dp(x), dp(y));
  }

  void pad(View v, int a, int b, int c, int d) {
    v.setPadding(dp(a), dp(b), dp(c), dp(d));
  }

  LinearLayout box(boolean horizontal) {
    LinearLayout l = new LinearLayout(this);
    l.setOrientation(horizontal ? 0 : 1);
    l.setGravity(horizontal ? CENTER_VERTICAL : START);
    return l;
  }

  <T extends View> T addView(ViewGroup p, T v, int w, int h) {
    if (p instanceof FrameLayout) p.addView(v, new FrameLayout.LayoutParams(sz(w), sz(h)));
    else p.addView(v, new LinearLayout.LayoutParams(sz(w), sz(h)));
    return v;
  }

  <T extends View> T pin(FrameLayout p, T v, int w, int h, int gravity, int x, int y) {
    FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(sz(w), sz(h), gravity);
    if ((gravity & HORIZONTAL_GRAVITY_MASK) == RIGHT) lp.rightMargin = dp(x);
    else lp.leftMargin = dp(x);
    if ((gravity & VERTICAL_GRAVITY_MASK) == BOTTOM) lp.bottomMargin = dp(y);
    else lp.topMargin = dp(y);
    p.addView(v, lp);
    return v;
  }

  <T extends View> T grow(T v) {
    LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) v.getLayoutParams();
    lp.width = 0;
    lp.weight = 1;
    v.setLayoutParams(lp);
    return v;
  }

  LinearLayout col(ViewGroup p) {
    return addView(p, box(false), FULL, WRAP);
  }

  LinearLayout row(ViewGroup p) {
    return addView(p, box(true), FULL, WRAP);
  }

  LinearLayout card(ViewGroup p) {
    LinearLayout v = col(p);
    v.setBackground(bg(paper, 21, 0));
    pad(v, 15, 13);
    space(p, 12);
    return v;
  }

  void space(ViewGroup p, int n) {
    boolean h = p instanceof LinearLayout && ((LinearLayout) p).getOrientation() == 0;
    addView(p, new Space(this), h ? n : 1, h ? 1 : n);
  }

  TextView text(ViewGroup p, String s, int size, int color, boolean bold) {
    TextView t = new TextView(this);
    t.setText(s);
    t.setTextColor(color);
    t.setTextSize(size);
    t.setIncludeFontPadding(false);
    t.setTypeface(
        Typeface.create(
            bold ? "sans-serif-medium" : "sans-serif", bold ? Typeface.BOLD : Typeface.NORMAL));
    t.setGravity(CENTER_VERTICAL);
    if (p != null) addView(p, t, WRAP, WRAP);
    return t;
  }

  TextView lineText(TextView t) {
    t.setSingleLine();
    t.setEllipsize(TextUtils.TruncateAt.END);
    return t;
  }

  TextView note(ViewGroup p, String msg) {
    TextView v = text(p, msg, 13, muted, false);
    pad(v, 0, 6);
    v.setLineSpacing(dp(3), 1);
    return v;
  }

  TextView heading(ViewGroup p, String s) {
    TextView t = text(p, s, 17, ink, true);
    pad(t, 0, 6);
    return t;
  }

  int res(String name) {
    return getResources().getIdentifier(name, "drawable", getPackageName());
  }

  ImageView image(String name) {
    ImageView v = new ImageView(this);
    int id = res(name);
    v.setImageResource(id == 0 ? R.drawable.book : id);
    v.setScaleType(ImageView.ScaleType.FIT_CENTER);
    if (name.startsWith("i_")) v.setColorFilter(ink);
    return v;
  }

  ImageView icon(ViewGroup p, String name, int size) {
    return addView(p, image(name), size, size);
  }

  void pulse(View v) {
    if (!animated() || v == null) return;
    float pressed = v.getWidth() > dp(150) ? .98f : .91f;
    v.setScaleX(pressed);
    v.setScaleY(pressed);
    v.animate()
        .scaleX(1)
        .scaleY(1)
        .setDuration(175)
        .setInterpolator(new OvershootInterpolator(1.2f))
        .start();
  }

  void runSafe(Runnable action) {
    try {
      action.run();
    } catch (RuntimeException ex) {
      error(ex);
    }
  }

  void click(View v, Runnable action) {
    v.setOnClickListener(
        x -> {
          if (!busy) {
            pulse(v);
            runSafe(action);
          }
        });
  }

  ImageView tool(ViewGroup p, String art, String desc, Runnable action) {
    ImageView v = icon(p, art, 44);
    int inset = art.startsWith("i_") ? 11 : 8;
    pad(v, inset, inset);
    v.setContentDescription(desc);
    click(v, action);
    return v;
  }

  TextView button(ViewGroup p, String label, int color, int fg, Runnable action) {
    TextView t = text(null, label, 15, fg, true);
    t.setGravity(CENTER);
    t.setMinHeight(dp(47));
    pad(t, 10, 8);
    t.setBackground(bg(color, 15, 0));
    addView(p, t, FULL, WRAP);
    click(t, action);
    return t;
  }

  TextView primary(ViewGroup p, String msg, Runnable action) {
    space(p, 10);
    return button(p, msg, MINT, COCOA, action);
  }

  TextView secondary(ViewGroup p, String msg, Runnable action) {
    space(p, 9);
    return button(p, msg, soft, green, action);
  }

  TextView link(ViewGroup p, String s, Runnable action) {
    TextView v = text(p, s, 13, green, true);
    pad(v, 6, 9);
    click(v, action);
    return v;
  }

  TextView chip(ViewGroup p, String s, boolean selected, Runnable action) {
    TextView v = text(p, s, 13, selected ? COCOA : ink, selected);
    v.setGravity(CENTER);
    pad(v, 10, 8);
    v.setMinHeight(dp(36));
    v.setBackground(bg(selected ? YELLOW : soft, 13, 0));
    click(v, action);
    return v;
  }

  LinearLayout strip(LinearLayout p) {
    HorizontalScrollView h = addView(p, new HorizontalScrollView(this), FULL, WRAP);
    h.setHorizontalScrollBarEnabled(false);
    return addView(h, box(true), WRAP, WRAP);
  }

  LinearLayout option(ViewGroup p, String art, String name, String desc, Runnable action) {
    LinearLayout r = row(p);
    r.setMinimumHeight(dp(58));
    pad(r, 0, 6);
    icon(r, art, 35);
    space(r, 11);
    LinearLayout c = grow(col(r));
    text(c, name, 15, ink, true);
    if (!desc.isEmpty()) {
      space(c, 3);
      text(c, desc, 12, muted, false);
    }
    if (action != null) {
      icon(r, "i_right", 17);
      click(r, action);
    }
    return r;
  }

  EditText edit(ViewGroup p, String hint, String value, int type) {
    EditText e = new EditText(this);
    e.setHint(hint);
    e.setTextColor(ink);
    e.setHintTextColor(muted);
    e.setSingleLine();
    e.setContentDescription(hint);
    e.setTextSize(15);
    e.setBackground(bg(soft, 14, 0));
    e.setInputType(type);
    e.setImeOptions(EditorInfo.IME_ACTION_DONE | EditorInfo.IME_FLAG_NO_EXTRACT_UI);
    e.setText(value);
    e.setSelection(value.length());
    e.setMinHeight(dp(48));
    pad(e, 13, 9);
    e.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
    addView(p, e, FULL, WRAP);
    return e;
  }

  EditText field(ViewGroup p, String title, String value) {
    space(p, 8);
    return edit(p, title, value, InputType.TYPE_CLASS_TEXT);
  }

  EditText number(ViewGroup p, String label, String def) {
    space(p, 8);
    return edit(
        p,
        label,
        def,
        InputType.TYPE_CLASS_NUMBER
            | InputType.TYPE_NUMBER_FLAG_DECIMAL
            | InputType.TYPE_NUMBER_FLAG_SIGNED);
  }

  EditText password(ViewGroup p, String label) {
    space(p, 8);
    return edit(p, label, "", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
  }

  // Use the platform's checkable state, keyboard actions and TalkBack support.
  final class Toggle extends CheckBox {
    final Paint brush = new Paint(Paint.ANTI_ALIAS_FLAG);
    ValueAnimator slide;
    float position;

    Toggle(String label, boolean on) {
      super(Main.this);
      setButtonDrawable((Drawable) null);
      setTextColor(ink);
      setTextSize(14);
      setText(label);
      setMinHeight(dp(48));
      setGravity(START | CENTER_VERTICAL);
      setPaddingRelative(dp(2), dp(6), dp(58), dp(6));
      setChecked(on);
      position = on ? 1 : 0;
    }

    @Override
    public CharSequence getAccessibilityClassName() {
      return Switch.class.getName();
    }

    @Override
    public void setChecked(boolean on) {
      boolean changed = on != isChecked();
      super.setChecked(on);
      if (!changed) return;
      if (slide != null) slide.cancel();
      if (isAttachedToWindow() && animated()) {
        slide = ValueAnimator.ofFloat(position, on ? 1 : 0);
        slide.setDuration(155);
        slide.addUpdateListener(
            a -> {
              position = (float) a.getAnimatedValue();
              invalidate();
            });
        slide.start();
      } else {
        position = on ? 1 : 0;
        invalidate();
      }
    }

    @Override
    protected void onDraw(Canvas c) {
      super.onDraw(c);
      float left = getLayoutDirection() == LAYOUT_DIRECTION_RTL ? dp(2) : getWidth() - dp(46),
          y = getHeight() / 2f;
      float x = left + dp(13) + position * dp(18);
      brush.setStyle(Paint.Style.FILL);
      brush.setColor(isChecked() ? green : (dusk ? 0xff625d6b : 0xffc1b6a6));
      c.drawRoundRect(left, y - dp(13), left + dp(44), y + dp(13), dp(13), dp(13), brush);
      brush.setColor(paper);
      c.drawCircle(x, y, dp(10), brush);
      if (isChecked()) {
        brush.setStyle(Paint.Style.STROKE);
        brush.setStrokeWidth(dp(2));
        brush.setStrokeCap(Paint.Cap.ROUND);
        brush.setColor(green);
        c.drawLine(x - dp(4), y, x - dp(1), y + dp(3), brush);
        c.drawLine(x - dp(1), y + dp(3), x + dp(4), y - dp(3), brush);
      }
    }
  }

  CheckBox check(ViewGroup p, String label, boolean enabled) {
    return addView(p, new Toggle(label, enabled), FULL, WRAP);
  }

  void hideKeys() {
    ((InputMethodManager) getSystemService(INPUT_METHOD_SERVICE))
        .hideSoftInputFromWindow(root.getWindowToken(), 0);
  }

  Runnable backPanel;

  void withParent(Runnable parent, Runnable child) {
    LinearLayout oldSheet = sheet;
    child.run();
    if (sheet == null || sheet == oldSheet) return;
    returnLink(parent);
  }

  void returnLink(Runnable parent) {
    backPanel = parent;
    LinearLayout top = sheetHeader;
    TextView arrow = text(null, "‹", 28, ink, true);
    arrow.setGravity(CENTER);
    arrow.setContentDescription("返回上一级");
    top.addView(arrow, 0, new LinearLayout.LayoutParams(dp(40), dp(44)));
    click(arrow, parent);
  }

  void dismissPanel() {
    if (busy) return;
    if (activeEntry != null && activeEntry.changed()) {
      prompt("放弃本次编辑？", "已填写的账单内容还没有保存。", "放弃", this::close);
    } else close();
  }

  void clearToast() {
    if (toast != null && toast.getParent() instanceof ViewGroup)
      ((ViewGroup) toast.getParent()).removeView(toast);
    toast = null;
  }

  void close() {
    backPanel = null;
    activeEntry = null;
    if (sheetFrame != null) {
      sheetFrame.animate().cancel();
      sheetFrame = null;
      sheetHeader = null;
    }
    clearToast();
    receiptOwner = null;
    backupPass = null;
    if (activePaw != null) {
      activePaw.animate().cancel();
      root.removeView(activePaw);
      activePaw = null;
    }
    hideKeys();
    FrameLayout prev = shade;
    shade = null;
    sheet = null;
    sheetScroll = null;
    if (prev == null) return;
    root.removeView(prev);
    if (scroll != null) scroll.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_AUTO);
  }

  LinearLayout panel(String title) {
    close();
    closeSwipe();
    shade = pin(root, new FrameLayout(this), FULL, FULL, CENTER, 0, 0);
    shade.setBackgroundColor(0x70281b14);
    shade.setElevation(dp(20));
    shade.setOnClickListener(v -> dismissPanel());
    if (scroll != null)
      scroll.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
    final LinearLayout frame =
        sheetFrame =
            pin(
                shade,
                new LinearLayout(this) {
                  @Override
                  protected void onMeasure(int w, int h) {
                    int max = MeasureSpec.getSize(h),
                        gap = dp(max < dp(400) ? 4 : max < dp(620) ? 12 : 36);
                    int limit = Math.min(dp(720), Math.max(0, max - gap));
                    super.onMeasure(
                        MeasureSpec.makeMeasureSpec(
                            Math.min(MeasureSpec.getSize(w), dp(560)), MeasureSpec.EXACTLY),
                        MeasureSpec.makeMeasureSpec(limit, MeasureSpec.AT_MOST));
                  }
                },
                FULL,
                WRAP,
                BOTTOM | CENTER_HORIZONTAL,
                0,
                0);
    frame.setOrientation(LinearLayout.VERTICAL);
    frame.setClickable(true);
    frame.setAccessibilityPaneTitle(title);
    GradientDrawable sheetBg = bg(paper, 24, 0);
    float corner = dp(24);
    sheetBg.setCornerRadii(new float[] {corner, corner, corner, corner, 0, 0, 0, 0});
    frame.setBackground(sheetBg);
    int edge = compact() ? 14 : 18;
    FrameLayout grab = addView(frame, new FrameLayout(this), FULL, compact() ? 13 : 18);
    pin(grab, new View(this), 42, 5, CENTER, 0, 1).setBackground(bg(line, 8, 0));
    View.OnTouchListener drag =
        new View.OnTouchListener() {
          float start;

          public boolean onTouch(View v, MotionEvent e) {
            switch (e.getActionMasked()) {
              case MotionEvent.ACTION_DOWN:
                start = e.getRawY();
                frame.animate().cancel();
                frame.setAlpha(1);
                frame.setTranslationY(0);
                break;
              case MotionEvent.ACTION_MOVE:
                frame.setTranslationY(Math.max(0, e.getRawY() - start));
                break;
              case MotionEvent.ACTION_UP:
              case MotionEvent.ACTION_CANCEL:
                boolean leave =
                    e.getActionMasked() == MotionEvent.ACTION_UP
                        && frame.getTranslationY() > Math.min(dp(75), frame.getHeight() / 3);
                if (animated() && !leave)
                  frame
                      .animate()
                      .translationY(0)
                      .setDuration(155)
                      .setInterpolator(new DecelerateInterpolator())
                      .start();
                else frame.setTranslationY(0);
                if (leave) dismissPanel();
                break;
            }
            return true;
          }
        };
    grab.setOnTouchListener(drag);
    LinearLayout top = sheetHeader = row(frame);
    top.setOnTouchListener(drag);
    pad(top, edge, 0, edge - 5, 0);
    grow(lineText(text(top, title, compact() ? 18 : 20, ink, true)));
    tool(top, "i_close", "关闭", this::dismissPanel);
    sheetScroll = addView(frame, new ScrollView(this), FULL, WRAP);
    sheetScroll.setVerticalScrollBarEnabled(true);
    sheetScroll.setScrollBarStyle(View.SCROLLBARS_INSIDE_OVERLAY);
    sheetScroll.setOverScrollMode(View.OVER_SCROLL_IF_CONTENT_SCROLLS);
    sheetScroll.setOnScrollChangeListener(
        (v, x, y, oldX, oldY) -> {
          if ((y > 0) != (oldY > 0)) top.setBackgroundColor(y > 0 ? soft : Color.TRANSPARENT);
        });
    sheet = col(sheetScroll);
    pad(sheet, edge, compact() ? 2 : 6, edge, compact() ? 10 : 16);
    if (animated()) {
      frame.setTranslationY(dp(74));
      frame.setAlpha(.65f);
      frame
          .animate()
          .translationY(0)
          .alpha(1)
          .setDuration(235)
          .setInterpolator(new DecelerateInterpolator(1.7f))
          .start();
    }
    return sheet;
  }

  int dialogTheme() {
    return dusk
        ? android.R.style.Theme_Material_Dialog_Alert
        : android.R.style.Theme_Material_Light_Dialog_Alert;
  }

  void prompt(String title, String msg, String ok, Runnable action) {
    new AlertDialog.Builder(this, dialogTheme())
        .setTitle(title)
        .setMessage(msg)
        .setNegativeButton("取消", null)
        .setPositiveButton(ok, (d, w) -> runSafe(action))
        .show();
  }

  void say(String msg) {
    snack(msg, null);
  }

  void snack(String msg, Runnable undo) {
    clearToast();
    TextView v = text(null, msg + (undo == null ? "" : "     撤销"), 13, 0xffffffff, true);
    toast = v;
    v.setBackground(bg(0xff42332c, 18, 0));
    pad(v, 18, 13);
    v.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
    if (sheetFrame != null) {
      v.setMaxLines(3);
      v.setEllipsize(TextUtils.TruncateAt.END);
      pad(v, 12, 7);
      v.setGravity(CENTER);
      sheetFrame.addView(v, 2, new LinearLayout.LayoutParams(FULL, WRAP));
    } else {
      v.setMaxWidth(dp(width() - 32));
      pin(root, v, WRAP, WRAP, BOTTOM | CENTER_HORIZONTAL, 0, book == null ? 22 : 82);
    }
    v.setElevation(dp(30));
    if (undo != null)
      click(
          v,
          () -> {
            root.removeView(v);
            undo.run();
          });
    v.postDelayed(
        () -> {
          if (toast == v) clearToast();
        },
        undo == null ? 3000 : 5200);
  }

  void error(Throwable e) {
    String msg =
        e instanceof javax.crypto.AEADBadTagException
            ? "口令不正确，或文件已损坏"
            : e instanceof java.net.SocketTimeoutException
                ? "网络超时，请刷新核对写入结果"
                : e instanceof java.net.UnknownHostException
                    ? "无法解析地址，请检查网络与域名"
                    : first(e.getMessage(), "操作未完成");
    say(msg.substring(0, Math.min(140, msg.length())));
  }

  <T> void task(String label, Task<T> op, Consumer<T> done) {
    task(label, op, done, this::error);
  }

  <T> void task(String label, Task<T> op, Consumer<T> done, Consumer<Exception> failed) {
    if (busy) return;
    busy = true;
    FrameLayout cover = pin(root, new FrameLayout(this), FULL, FULL, CENTER, 0, 0);
    cover.setClickable(true);
    cover.setElevation(dp(35));
    cover.postDelayed(
        () -> {
          if (cover.getParent() == null) return;
          cover.setBackgroundColor(0x55291e18);
          TextView v = pin(cover, text(null, label + "…", 15, ink, true), WRAP, WRAP, CENTER, 0, 0);
          pad(v, 20, 16);
          v.setBackground(bg(paper, 17, 0));
        },
        270);
    io.submit(
        () -> {
          try {
            T result = op.run();
            runOnUiThread(
                () -> {
                  busy = false;
                  root.removeView(cover);
                  if (!isDestroyed()) runSafe(() -> done.accept(result));
                });
          } catch (Exception e) {
            runOnUiThread(
                () -> {
                  busy = false;
                  root.removeView(cover);
                  if (!isDestroyed()) runSafe(() -> failed.accept(e));
                });
          }
        });
  }

  void resetRoot() {
    close();
    openSwipe = null;
    root.removeAllViews();
    buddy = null;
    toast = null;
    palette();
    root.setBackgroundColor(book == null || tab == 0 ? butter : canvas);
  }

  void start(boolean create) {
    book = null;
    api = null;
    profile = null;
    offline = false;
    output = null;
    backupPass = null;
    selection.clear();
    lastRemoteId = "";
    countFrom = Long.MIN_VALUE;
    vault.lock();
    tab = 0;
    report = 0;
    day = 0;
    month = YearMonth.now();
    point = LocalDate.now();
    resetRoot();
    ScrollView sw = addView(root, new ScrollView(this), FULL, FULL);
    sw.setFillViewport(true);
    LinearLayout wrap = col(sw);
    wrap.setGravity(CENTER);
    pad(wrap, 22, 24);
    ImageView cat = addView(wrap, image("kitty"), 158, 146);
    click(cat, () -> wave(cat));
    text(wrap, "小橘记账", 29, ink, true);
    space(wrap, 5);
    text(wrap, "你的账本，你来保管", 13, ink, false);
    space(wrap, 20);
    LinearLayout c = card(wrap);
    heading(c, create ? "创建本机账号" : "登录本机账号");
    EditText user = field(c, "本机用户名", prefs.getString("lastUser", "")),
        pw = password(c, "密码（至少 8 位）");
    EditText again = create ? password(c, "再次输入密码") : null;
    if (create) note(c, "数据保存在这台设备。密码无法找回，卸载前请导出备份或完成同步。");
    primary(
        c,
        create ? "注册并进入账本" : "登录",
        () -> {
          String u = must(user), pass = secret(pw);
          if (create && !secret(again).equals(pass)) {
            say("两次密码不一致");
            return;
          }
          hideKeys();
          task(
              create ? "正在创建加密账本" : "正在解锁",
              () -> {
                JSONObject p = vault.open(u, pass, create);
                vault.queue.collect(p);
                for (JSONObject b : list(p, "books")) {
                  if (due(b) > 0 && p.has("sync-" + id(b)))
                    put(p.optJSONObject("sync-" + id(b)), "dirty", true);
                  recalc(b);
                }
                vault.save(p);
                return p;
              },
              p -> {
                prefs.edit().putString("lastUser", u).apply();
                openLocal(p);
                if (yes(settings(), "auto")) sync(settings(), false);
              });
        });
    secondary(c, create ? "已有账号，去登录" : "注册本机账号", () -> start(!create));
    option(wrap, "server", "连接自部署服务", "网址与账号密码，或开放 API 令牌", this::serverForm);
    if (prefs.getBoolean("remembered", false))
      secondary(
          wrap,
          "继续上次的服务端会话",
          () -> task("解锁会话", () -> new HomeApi(vault.remembered()), a -> connect(a, true)));
  }

  void openLocal(JSONObject p) {
    bindLocal(p);
    render();
  }

  void bindLocal(JSONObject p) {
    api = null;
    offline = false;
    profile = p;
    book = get(p, "books", s(p, "active"));
    if (book == null) throw new IllegalStateException("账本不存在");
  }

  void persist(JSONObject p, Runnable then) {
    task(
        "保存中",
        () -> {
          vault.save(p);
          return p;
        },
        v -> {
          openLocal(v);
          if (then != null) then.run();
        });
  }

  void commit(String path, JSONObject payload, Edit edit, Runnable then) {
    commit(path, payload, edit, then, null);
  }

  // A saved entry must render only once, with its actual month and highlight.
  void commit(String path, JSONObject payload, Edit edit, Runnable then, YearMonth entryMonth) {
    if (readOnly()) {
      say("当前只读，请恢复连接或检查账本权限");
      return;
    }
    if (remote()) {
      task(
          "提交到服务端",
          () -> api.api(path, payload),
          result -> {
            if (path.equals("transactions")) lastRemoteId = s(result, "id");
            reloadAfter(path, then, entryMonth);
          },
          e -> {
            error(e);
            if (e instanceof Http.Denied) {
              offline = true;
              render();
              error(e);
            } else if (e instanceof java.net.SocketTimeoutException
                || e instanceof java.net.SocketException
                || e instanceof EOFException) {
              offline = true;
              render();
              say("提交结果待核对，请先下拉刷新");
            }
          });
    } else if (entryMonth != null) {
      JSONObject snapshot = profile;
      String key = id(book);
      task(
          "保存账单",
          () -> {
            JSONObject next = copy(snapshot), b = get(next, "books", key);
            edit.change(b);
            recalc(b);
            valid(b);
            JSONObject cfg = next.optJSONObject("sync-" + key);
            if (cfg != null) put(cfg, "dirty", true);
            vault.save(next);
            return next;
          },
          next -> {
            bindLocal(next);
            then.run();
          });
    } else {
      JSONObject next = copy(profile), b = get(next, "books", id(book));
      try {
        edit.change(b);
        recalc(b);
        valid(b);
        JSONObject cfg = next.optJSONObject("sync-" + id(b));
        if (cfg != null) put(cfg, "dirty", true);
      } catch (Exception ex) {
        error(ex);
        return;
      }
      persist(next, then);
    }
  }

  void refresh(boolean full, Runnable after) {
    if (!remote()) {
      if (settings() != null) sync(settings(), false);
      else say("本机加密保存中，未启用同步");
      return;
    }
    reloadAfter(full ? "*" : "", after);
  }

  void reloadAfter(String changed, Runnable after) {
    reloadAfter(changed, after, null);
  }

  void reloadAfter(String changed, Runnable after, YearMonth entryMonth) {
    task(
        "读取服务端",
        () -> api.load(entryMonth == null ? month : entryMonth, book, changed),
        result -> {
          book = result;
          offline = false;
          if (entryMonth == null) render();
          if (after != null) after.run();
        },
        ex -> {
          offline = true;
          render();
          say(
              (!changed.equals("*") && !changed.isEmpty() ? "已提交，刷新失败，请勿重复提交。" : "")
                  + "只读缓存 · "
                  + first(ex.getMessage(), "网络异常"));
        });
  }

  void serverForm() {
    serverForm(prefs.getString("host", ""));
  }

  void serverForm(String host) {
    LinearLayout c = panel("连接自部署服务");
    note(c, "输入 小橘记账 的根地址。仅首页 URL，无需加 /api。推荐 HTTPS，局域网 HTTP 会明文传输密码。");
    EditText url = field(c, "https://ledger.example.com", host);
    EditText user = field(c, "服务端用户名", ""), pw = password(c, "服务端密码");
    CheckBox remember = check(c, "使用系统密钥保存设备令牌", true);
    primary(
        c,
        "登录并选择账本",
        () -> {
          String u = must(url), who = must(user), pass = secret(pw);
          if (pass.isEmpty()) {
            say("请填写密码");
            return;
          }
          task(
              "正在登录",
              () -> {
                HomeApi a = new HomeApi(u);
                a.login(who, pass);
                return a;
              },
              a -> {
                LinearLayout l = panel("选择服务端账本");
                note(l, "选择后会在服务端创建仅绑定该账本的 Android 开放 API 令牌。密码不保存，可在网页端「设置 → 开放 API」吊销令牌。");
                for (Map.Entry<String, String> e : a.ledgers.entrySet())
                  option(
                      l,
                      "book",
                      e.getValue(),
                      "授权此设备并进入",
                      () ->
                          task(
                              "授权设备",
                              () -> {
                                a.authorize(e.getKey());
                                return a;
                              },
                              client -> connect(client, remember.isChecked())));
              });
        });
    LinearLayout more = row(c);
    grow(secondary(more, "用令牌连接", () -> tokenForm(must(url), remember.isChecked())));
    space(more, 7);
    grow(secondary(more, "注册服务端账号", () -> registerServer(must(url))));
  }

  void tokenForm(String u, boolean remember) {
    LinearLayout p = panel("使用已有令牌");
    note(p, u);
    EditText key = password(p, "hl_ 开头的令牌");
    primary(
        p,
        "连接账本",
        () -> {
          String k = secret(key).trim();
          task(
              "验证令牌",
              () -> {
                HomeApi a = new HomeApi(u);
                a.use(k, "");
                return a;
              },
              a -> connect(a, remember));
        });
  }

  void connect(HomeApi a, boolean remember) {
    YearMonth current = YearMonth.now();
    task(
        "加载账本",
        () -> {
          JSONObject b = a.load(current, null, true);
          try {
            vault.device(remember ? a.creds : null);
          } catch (Exception error) {
            vault.device(null);
            put(b, "deviceFailed", true);
          }
          return b;
        },
        b -> {
          prefs
              .edit()
              .putString("host", a.client.base)
              .putBoolean("remembered", remember && !yes(b, "deviceFailed"))
              .apply();
          vault.lock();
          profile = null;
          api = a;
          book = b;
          offline = false;
          tab = 0;
          day = 0;
          month = current;
          point = LocalDate.now();
          render();
          if (yes(b, "deviceFailed")) say("系统密钥不可用，仅本次登录有效");
        });
  }

  void logout() {
    if (remote())
      task(
          "移除会话",
          () -> {
            vault.device(null);
            return true;
          },
          ok -> {
            prefs.edit().putBoolean("remembered", false).apply();
            start(false);
            say("已清除设备会话，服务端令牌可在网页设置吊销");
          });
    else start(false);
  }

  void books() {
    LinearLayout c = panel("我的账本");
    if (remote()) {
      option(c, "server", name(book), s(book, "user") + " · " + s(book, "role"), null);
      if (session()) {
        primary(c, "切换服务端账本", this::chooseServerBook);
        secondary(c, "新建或管理账本", this::serverBooks);
      } else primary(c, "登录以管理账本", this::unlockSession);
    } else {
      for (JSONObject item : list(profile, "books"))
        option(
            c,
            "book",
            name(item) + (id(item).equals(id(book)) ? "  ✓" : ""),
            list(item, "transactions").size() + " 笔记录",
            () -> {
              JSONObject p = copy(profile);
              put(p, "active", id(item));
              day = 0;
              tab = 0;
              persist(p, null);
            });
      EditText name = field(c, "新账本名称", "");
      primary(
          c,
          "新建本机账本",
          () -> {
            JSONObject p = copy(profile), b = createBook(must(name));
            add(p, "books", b);
            put(p, "active", id(b));
            day = 0;
            tab = 0;
            persist(p, null);
          });
      secondary(
          c,
          "重命名当前账本",
          () -> {
            String next = must(name);
            commit("", null, b -> put(b, "name", next), null);
          });
    }
    if (!remote()) secondary(c, "连接自部署服务", this::serverForm);
  }

  JSONObject settings() {
    return remote() || profile == null ? null : profile.optJSONObject("sync-" + id(book));
  }

  void dav() {
    if (settings() == null) {
      davForm();
      return;
    }
    JSONObject cfg = settings();
    LinearLayout p = panel("WebDAV 同步");
    heading(p, name(book));
    note(p, yes(cfg, "dirty") ? "本机有修改待上传" : "上次同步  " + s(cfg, "last"));
    if (yes(cfg, "background")) note(p, vault.queue.status(profile, book));
    else if (yes(cfg, "keyLost")) note(p, "系统密钥不可用，后台已关闭。请重新启用。");
    primary(p, "立即双向同步", () -> sync(cfg, false));
    option(
        p,
        "clock",
        "自动同步",
        yes(cfg, "background")
            ? (yes(cfg, "unmetered") ? "后台 · 非计费网络" : "后台 · 任意网络")
            : yes(cfg, "auto") ? "登录时" : "已关闭",
        () -> withParent(this::dav, this::davOptions));
    option(
        p,
        "server",
        "连接与恢复",
        s(cfg, "file") + ".hlvault",
        () -> withParent(this::dav, this::davForm));
    secondary(
        p,
        "断开同步",
        () ->
            prompt(
                "停止同步",
                "将清除当前账本的同步凭据与后台副本，保留本机账本和云端文件。",
                "断开",
                () -> {
                  JSONObject next = copy(profile);
                  next.remove("sync-" + id(book));
                  persist(next, () -> say("已断开同步"));
                }));
  }

  void davOptions() {
    JSONObject cfg = settings();
    LinearLayout p = panel("自动同步");
    CheckBox login = check(p, "登录后同步当前账本", yes(cfg, "auto"));
    CheckBox background = check(p, "允许后台双向同步", yes(cfg, "background"));
    CheckBox free = check(p, "仅使用非计费网络", !cfg.has("unmetered") || yes(cfg, "unmetered"));
    free.setVisibility(background.isChecked() ? View.VISIBLE : View.GONE);
    background.setOnCheckedChangeListener(
        (v, on) -> free.setVisibility(on ? View.VISIBLE : View.GONE));
    note(p, "开启后，退出本机账号仍会同步。账本副本和凭据由设备密钥加密，关闭后移除后台副本。");
    note(p, "约每 30 分钟一次，受省电和网络影响。遇到冲突时暂停写入，请手动同步并选择版本。");
    primary(
        p,
        "保存同步偏好",
        () -> {
          JSONObject next = copy(profile), c = next.optJSONObject("sync-" + id(book));
          put(c, "auto", login.isChecked());
          put(c, "background", background.isChecked());
          put(c, "unmetered", free.isChecked());
          c.remove("keyLost");
          put(c, "settingsId", uuid());
          persist(next, () -> say("同步偏好已更新"));
        });
  }

  void davForm() {
    if (remote()) {
      say("WebDAV 仅用于本机账本");
      return;
    }
    JSONObject old = settings();
    LinearLayout c = panel("WebDAV 同步");
    note(c, "当前账本 · " + name(book) + "。填写已创建的文件夹，其他设备使用相同文件名和同步口令即可恢复。每次同步都会双向合并。");
    if (old == null) note(c, "首次完成后，在「自动同步」里开启后台任务。");
    EditText url = field(c, "https://nas.example.com/dav/账本", s(old, "url")),
        file = field(c, "同步文件名（英文或数字）", first(s(old, "file"), "HomeLedger")),
        user = field(c, "WebDAV 用户名", s(old, "user"));
    EditText pwd = password(c, "WebDAV 应用密码"), pass = password(c, "独立同步口令（至少 8 位）");
    if (old != null) {
      pwd.setText(s(old, "pwd"));
      pass.setText(s(old, "pass"));
    }
    CheckBox auto = check(c, "登录本机账号后同步当前账本", yes(old, "auto"));
    note(c, "数据加密后上传。请单独保管同步口令，忘记将无法恢复。推荐使用 HTTPS。");
    String[] verifiedTarget = {""};
    Consumer<Boolean> submit =
        restore -> {
          String target = must(url), who = must(user), fileName = must(file);
          boolean moved =
              old != null && (!target.equals(s(old, "url")) || !who.equals(s(old, "user")));
          String destination = target + "\n" + who;
          if (moved
              && !verifiedTarget[0].equals(destination)
              && secret(pwd).equals(s(old, "pwd"))) {
            verifiedTarget[0] = destination;
            pwd.setText("");
            say("地址或账号变化，请重新输入 WebDAV 密码");
            return;
          }
          if (secret(pwd).isEmpty()) throw new IllegalArgumentException("请输入 WebDAV 密码");
          JSONObject cfg =
              obj(
                  "url",
                  target,
                  "file",
                  fileName,
                  "user",
                  who,
                  "pwd",
                  secret(pwd),
                  "pass",
                  secret(pass),
                  "auto",
                  auto.isChecked());
          if (!restore && old != null && !moved && fileName.equals(s(old, "file"))) {
            put(cfg, "base", old.optJSONObject("base"));
            put(cfg, "background", yes(old, "background"));
            put(cfg, "unmetered", yes(old, "unmetered"));
          }
          sync(cfg, restore);
        };
    primary(c, "立即双向同步", () -> submit.accept(false));
    secondary(c, "从 WebDAV 恢复为新账本", () -> submit.accept(true));
    if (old != null) note(c, "换用新目录、账号或同步文件后，请重新开启后台同步。");
  }

  void sync(JSONObject config, boolean restore) {
    JSONObject cfg = copy(config), base = cfg.optJSONObject("base");
    task(
        "正在读取云端",
        () -> {
          Sync s = new Sync(cfg);
          s.read();
          return s;
        },
        client -> {
          if (restore) {
            if (client.remote == null) {
              say("未找到同步文件");
              return;
            }
            if (get(profile, "books", id(client.remote)) != null) {
              say("已有同一账本，请切换至该账本再同步");
              return;
            }
            prompt(
                "恢复「" + name(client.remote) + "」",
                list(client.remote, "transactions").size() + " 条记录，将作为独立账本加入。",
                "恢复",
                () -> saveSynced(client.remote, cfg));
            return;
          }
          try {
            JSONObject merged = client.merge(base, book, false);
            if (client.conflicts.isEmpty()) {
              push(client, merged, cfg);
              return;
            }
            int count = client.conflicts.size();
            StringBuilder details = new StringBuilder("仅下列冲突项需要选择。其他新增和修改都会保留。\n左侧本机 / 右侧云端\n");
            for (String conflict : client.conflicts) details.append("\n").append(conflict);
            JSONObject theirs = client.merge(base, book, true);
            LinearLayout p = panel(count + " 项冲突");
            note(p, details.toString());
            primary(p, "冲突项保留本机", () -> push(client, merged, cfg));
            secondary(p, "冲突项保留云端", () -> push(client, theirs, cfg));
            secondary(p, "稍后处理", this::close);
          } catch (Exception e) {
            error(e);
          }
        });
  }

  void push(Sync client, JSONObject merged, JSONObject cfg) {
    task(
        "安全写入中",
        () -> {
          if (client.remote == null
              || !Sync.canonical(client.remote).equals(Sync.canonical(merged)))
            client.write(merged);
          return merged;
        },
        v -> saveSynced(v, cfg));
  }

  void saveSynced(JSONObject next, JSONObject cfg) {
    JSONObject p = copy(profile);
    recalc(next);
    upsert(p, "books", next);
    put(p, "active", id(next));
    put(cfg, "base", copy(next));
    put(cfg, "dirty", false);
    put(cfg, "last", today() + " " + now().substring(0, 5));
    put(p, "sync-" + id(next), cfg);
    persist(p, () -> say("同步完成 · " + name(next)));
  }

  void navigate(int t) {
    int prev = tab;
    if (prev == t && shade == null && scroll != null) {
      if (animated()) scroll.smoothScrollTo(0, 0);
      else scroll.scrollTo(0, 0);
      return;
    }
    tab = t;
    report = 0;
    render();
    if (animated() && prev != t) {
      body.setTranslationX(dp(t > prev ? 44 : -44));
      body.setAlpha(.28f);
      body.animate()
          .translationX(0)
          .alpha(1)
          .setDuration(295)
          .setInterpolator(new DecelerateInterpolator(2))
          .start();
    }
  }

  void render() {
    resetRoot();
    scroll = addView(root, new ScrollView(this), FULL, FULL);
    ((FrameLayout.LayoutParams) scroll.getLayoutParams()).bottomMargin = dp(63);
    scroll.setVerticalScrollBarEnabled(false);
    scroll.setClipToPadding(false);
    root.setBackground(
        new GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            new int[] {tab == 0 ? butter : canvas, paper}));
    scroll.setBackgroundColor(tab == 0 ? paper : canvas);
    pad(scroll, 0, 0, 0, 18);
    body = col(scroll);
    if (tab == 0) home();
    else {
      pad(body, cell(17), 10);
      LinearLayout top = row(body);
      icon(top, tabArt[tab], 33);
      space(top, 8);
      fit(grow(text(top, new String[] {"", "洞察", "资产与计划", "我的"}[tab], 24, ink, true)), 15, 24);
      if (tab == 1) {
        link(top, "区间报表", this::rangeForm);
        space(top, 8);
        chip(top, month + "  ▾", false, this::pickMonth);
      }
      if (tab == 3) {
        LinearLayout toggle = addView(top, box(true), 61, 34);
        toggle.setGravity((dusk ? RIGHT : LEFT) | CENTER_VERTICAL);
        pad(toggle, 4, 0);
        toggle.setBackground(bg(dusk ? 0xff696597 : 0xffabdef9, 18, COCOA));
        ImageView sun = icon(toggle, dusk ? "i_moon" : "i_sun", 24);
        sun.setColorFilter(COCOA);
        sun.setBackground(bg(dusk ? 0xffffecca : YELLOW, 15, COCOA));
        pad(sun, 3, 3);
        toggle.setContentDescription("切换昼夜主题");
        click(
            toggle,
            () -> {
              Runnable flip =
                  () -> {
                    if (!toggle.isAttachedToWindow() || shade != null) {
                      toggle.setEnabled(true);
                      sun.setTranslationX(0);
                      sun.setRotation(0);
                      return;
                    }
                    dusk = !dusk;
                    prefs.edit().putBoolean("dark", dusk).apply();
                    if (book != null) render();
                  };
              if (animated()) {
                toggle.setEnabled(false);
                sun.animate()
                    .translationX(dp(dusk ? -29 : 29))
                    .rotation(145)
                    .setDuration(240)
                    .withEndAction(flip)
                    .start();
              } else flip.run();
            });
      }
      if (tab != 1) tool(top, "bell", "通知中心", this::notifications);
      space(body, 14);
      if (tab == 1) insights();
      if (tab == 2) wallet();
      if (tab == 3) mine();
    }
    LinearLayout dock = pin(root, box(true), FULL, 63, BOTTOM, 0, 0);
    dock.setBackgroundColor(paper);
    dock.setElevation(dp(6));
    pad(dock, 4, 2);
    for (int i = 0; i < 4; i++) {
      if (i == 2) space(dock, 66);
      int j = i;
      LinearLayout slot = grow(addView(dock, box(false), 0, FULL));
      slot.setGravity(CENTER);
      LinearLayout tile =
          addView(slot, box(false), Math.min(51, Math.max(42, (width() - 76) / 4)), 54);
      tile.setGravity(CENTER);
      if (i == tab)
        tile.setBackground(
            bg(new int[] {0xffffe493, 0xffb6efd8, 0xffffcaa9, 0xffdfceff}[j], 15, 0));
      ImageView art = icon(tile, tabArt[j], i == tab ? 28 : 24);
      fit(text(tile, tabs[j], 11, i == tab ? COCOA : muted, true), 10, 11).setMaxHeight(dp(21));
      slot.setSelected(i == tab);
      slot.setContentDescription(tabs[j]);
      if (i == tab && animated()) {
        tile.setTranslationY(-dp(16));
        art.setRotation(-14);
        tile.animate()
            .translationY(0)
            .setInterpolator(new OvershootInterpolator(1.8f))
            .setDuration(350)
            .start();
        art.animate().rotation(0).setDuration(390).start();
      }
      click(slot, () -> navigate(j));
    }
    LinearLayout plus = pin(root, box(false), 57, 57, BOTTOM | CENTER_HORIZONTAL, 0, 15);
    plus.setGravity(CENTER);
    plus.setElevation(dp(8));
    plus.setBackground(bg(readOnly() ? 0xffe8dacb : YELLOW, 33, COCOA));
    TextView sign = addView(plus, text(null, readOnly() ? "⌁" : "＋", 22, COCOA, true), FULL, 25);
    sign.setGravity(CENTER);
    fit(sign, 16, 22);
    TextView action = addView(plus, text(null, readOnly() ? "只读" : "记一笔", 11, COCOA, true), 43, 17);
    action.setGravity(CENTER);
    fit(action, 10, 11);
    plus.setContentDescription(readOnly() ? "只读，轻触刷新" : "记一笔");
    click(
        plus,
        () -> {
          if (readOnly()) refresh(true, null);
          else entry(null, null);
        });
  }

  void wave(ImageView v) {
    if (!animated()) return;
    v.setImageResource(R.drawable.happy);
    v.postDelayed(() -> v.setImageResource(R.drawable.kitty), 645);
    v.setPivotY(v.getHeight() * .83f);
    ObjectAnimator a = ObjectAnimator.ofFloat(v, "rotation", 0, -9, 8, -6, 4, 0);
    a.setDuration(645);
    a.start();
    ObjectAnimator b = ObjectAnimator.ofFloat(v, "translationY", 0, -dp(13), 0, -dp(6), 0);
    b.setDuration(615);
    b.start();
    for (int i = 0; i < 5; i++) {
      int[] loc = new int[2], base = new int[2];
      v.getLocationOnScreen(loc);
      root.getLocationOnScreen(base);
      int x = loc[0] - base[0] + v.getWidth() / 2, y = loc[1] - base[1] + v.getHeight() / 2;
      ImageView star = pin(root, image("spark"), 21, 21, TOP | LEFT, 0, 0);
      star.setElevation(dp(16));
      star.setTranslationX(x - root.getPaddingLeft());
      star.setTranslationY(y - root.getPaddingTop());
      float dx = (i - 2) * v.getWidth() * .29f,
          dy = -v.getHeight() * (.88f - Math.abs(i - 2) * .2f);
      star.animate()
          .translationXBy(dx)
          .translationYBy(dy)
          .rotation(135)
          .alpha(0)
          .setStartDelay(38 * i)
          .setDuration(580)
          .withEndAction(() -> root.removeView(star))
          .start();
    }
  }

  void celebrate() {
    if (!animated() || buddy == null) return;
    ImageView target = buddy;
    target.post(
        () -> {
          if (shade != null || target != buddy || !target.isAttachedToWindow()) return;
          int[] end = new int[2], bounds = new int[2];
          target.getLocationOnScreen(end);
          root.getLocationOnScreen(bounds);
          float tx = end[0] - bounds[0] - root.getPaddingLeft() + target.getWidth() * .45f,
              ty = end[1] - bounds[1] - root.getPaddingTop() + target.getHeight() * .65f;
          float
              start =
                  (root.getWidth() - root.getPaddingLeft() - root.getPaddingRight()) * .5f - dp(21),
              y = root.getHeight() - root.getPaddingBottom() - root.getPaddingTop() - dp(116);
          ImageView coin = pin(root, image("coin"), 42, 42, TOP | LEFT, 0, 0);
          coin.setElevation(dp(16));
          coin.setX(start);
          coin.setY(y);
          ValueAnimator a = ValueAnimator.ofFloat(0, 1);
          a.setDuration(680);
          a.addUpdateListener(
              v -> {
                float f = (float) v.getAnimatedValue();
                coin.setX(start + (tx - start) * f - dp(93) * (float) Math.sin(Math.PI * f));
                coin.setY(y + (ty - y) * f - dp(146) * (float) Math.sin(Math.PI * f));
                coin.setRotation(f * 405);
              });
          a.addListener(
              new AnimatorListenerAdapter() {
                public void onAnimationEnd(Animator a) {
                  root.removeView(coin);
                  if (target == buddy && shade == null) wave(target);
                }
              });
          a.start();
        });
  }

  void changeMonth(YearMonth next) {
    if (next.getYear() < 1900 || next.getYear() > 2200) return;
    YearMonth prior = month;
    LocalDate old = point;
    int oldDay = day;
    if (next.equals(prior)) {
      close();
      return;
    }
    month = next;
    day = 0;
    point = next.equals(YearMonth.now()) ? LocalDate.now() : month.atEndOfMonth();
    if (remote())
      task(
          "切换月份",
          () -> api.load(next, book, false),
          b -> {
            book = b;
            offline = false;
            render();
          },
          e -> {
            month = prior;
            day = oldDay;
            point = old;
            offline = true;
            render();
            error(e);
          });
    else render();
  }

  void pickMonth() {
    LinearLayout c = panel("选择月份");
    LinearLayout r = row(c);
    grow(secondary(r, "‹ 上个月", () -> changeMonth(month.minusMonths(1))));
    space(r, 12);
    grow(secondary(r, "下个月 ›", () -> changeMonth(month.plusMonths(1))));
    EditText value = field(c, "年-月，例如 2026-12", month.toString());
    primary(c, "前往该月", () -> changeMonth(YearMonth.parse(str(value))));
    secondary(c, "回到本月", () -> changeMonth(YearMonth.now()));
  }

  String origin() {
    return offline
        ? "离线只读"
        : remote()
            ? readOnly() ? "只读" : "服务端"
            : settings() == null ? "仅本机" : yes(settings(), "dirty") ? "待同步" : "WebDAV";
  }

  void privacy() {
    mask = !mask;
    prefs.edit().putBoolean("mask", mask).apply();
    render();
  }

  int weekFirst() {
    return Math.max(
        1,
        Math.min(
            month.lengthOfMonth() - 6,
            point.getDayOfMonth() - point.getDayOfWeek().getValue() + 1));
  }

  LinearLayout dayRows;
  String highlight = "";
  long countFrom = Long.MIN_VALUE, currentOut;

  void home() {
    List<JSONObject> all = transactions(book, month.toString(), false);
    long out = sum(all, -1), inc = sum(all, 1);
    currentOut = out;
    boolean small = compact();
    FrameLayout hero = addView(body, new FrameLayout(this), FULL, small ? 178 : 201);
    hero.setBackgroundColor(butter);
    pin(
        hero,
        new View(this) {
          protected void onDraw(Canvas c) {
            Paint paint = new Paint(1);
            paint.setColor(dusk ? 0x28ffffff : 0x66fffce1);
            for (int x = getWidth() / 2; x < getWidth(); x += dp(12))
              for (int y = dp(65); y < getHeight(); y += dp(12))
                c.drawCircle(x, y, dp(1.3f), paint);
            paint.setColor(paper);
            for (int i = 0; i < getWidth() + dp(10); i += dp(16))
              c.drawCircle(i, getHeight() + dp(3), dp(9), paint);
          }
        },
        FULL,
        FULL,
        TOP,
        0,
        0);
    LinearLayout header = pin(hero, box(true), FULL, 50, TOP, 0, 0);
    pad(header, cell(15), 0);
    LinearLayout bookName = grow(row(header));
    icon(bookName, "book", 29);
    space(bookName, 5);
    grow(lineText(text(bookName, name(book) + " ▾", cell(17), ink, true)));
    click(bookName, this::books);
    tool(header, "search", "搜索流水", this::search);
    if (!readOnly()) tool(header, "camera", "智能记账", this::ai);
    TextView source = chip(header, origin(), false, remote() ? this::books : this::dav);
    source.setMaxWidth(dp(width() / 4));
    lineText(source);
    int artSize = Math.min(small ? 120 : 145, (int) (width() * .365));
    buddy = pin(hero, image("kitty"), artSize, Math.round(artSize * .94f), BOTTOM | RIGHT, 6, 5);
    click(buddy, () -> wave(buddy));
    LinearLayout summary = pin(hero, box(false), FULL, WRAP, TOP | LEFT, cell(18), 50);
    ((FrameLayout.LayoutParams) summary.getLayoutParams()).rightMargin = dp(artSize + 8);
    LinearLayout m = row(summary);
    if (small) m.getLayoutParams().height = dp(34);
    TextView label = fit(text(m, month.getMonthValue() + " 月支出  ▾", 14, ink, true), 11, 14);
    click(label, this::pickMonth);
    tool(m, mask ? "i_hide" : "i_eye", "显示或隐藏金额", this::privacy);
    TextView total = fit(text(summary, yuan(out), cell(34), ink, true), 13, cell(35));
    total.setMaxHeight(dp(small ? 36 : 44));
    total.setMinHeight(dp(small ? 34 : 40));
    total.setLetterSpacing(-.045f);
    if (!mask && animated() && countFrom != Long.MIN_VALUE && countFrom != out) {
      long start = countFrom;
      ValueAnimator roll = ValueAnimator.ofFloat(0, 1);
      roll.setDuration(520);
      roll.setInterpolator(new DecelerateInterpolator(2));
      roll.addUpdateListener(
          a -> {
            double f = (float) a.getAnimatedValue();
            total.setText(yuan(start + Math.round((out - start) * f)));
          });
      roll.start();
    }
    countFrom = Long.MIN_VALUE;
    space(summary, small ? 1 : 5);
    LinearLayout sums = row(summary);
    metric(sums, "月收入", inc);
    metric(sums, "月结余", inc - out);
    ImageView fish = pin(hero, image("fishing"), 115, 62, TOP | CENTER_HORIZONTAL, 0, 3);
    fish.setTranslationY(-dp(84));
    View.OnTouchListener pull =
        new View.OnTouchListener() {
          float x, y;
          boolean pulling;

          public boolean onTouch(View v, MotionEvent e) {
            float dx = e.getRawX() - x, dy = e.getRawY() - y;
            switch (e.getActionMasked()) {
              case 0:
                x = e.getRawX();
                y = e.getRawY();
                pulling = false;
                if (scroll.getScrollY() == 0)
                  v.getParent().requestDisallowInterceptTouchEvent(true);
                return true;
              case 2:
                if (dy < -dp(9) && Math.abs(dy) > Math.abs(dx))
                  v.getParent().requestDisallowInterceptTouchEvent(false);
                pulling = dy > dp(76);
                fish.setTranslationY(Math.min(dp(7), dy - dp(79)));
                return true;
              case 1:
              case 3:
                if (v == buddy
                    && Math.abs(dx) < dp(8)
                    && Math.abs(dy) < dp(8)
                    && e.getAction() == 1) v.performClick();
                fish.animate()
                    .translationY(-dp(84))
                    .setDuration(255)
                    .setStartDelay(pulling ? 280 : 0)
                    .start();
                if (e.getAction() == 1) {
                  if (Math.abs(dx) > dp(62) && Math.abs(dx) > Math.abs(dy))
                    changeMonth(month.plusMonths(dx > 0 ? -1 : 1));
                  else if (pulling) refresh(true, null);
                }
                return true;
            }
            return false;
          }
        };
    hero.setOnTouchListener(pull);
    buddy.setOnTouchListener(pull);
    LinearLayout page = col(body);
    pad(page, cell(18), small ? 6 : 10);
    LinearLayout budget = row(page);
    budget.setBackground(bg(soft, 16, 0));
    pad(budget, 10, 7);
    icon(budget, "goal", 22);
    space(budget, 6);
    long cap = 0;
    for (JSONObject b : list(book, "budgets"))
      if (yes(b, "is_active")
          && s(b, "scope").equals("overall")
          && first(s(b, "period"), "monthly").equals("monthly")
          && !s(b, "trigger_type").equals("income")) {
        cap = n(b, "amount_cents");
        break;
      }
    if (cap == 0) grow(text(budget, "设置月度预算", 13, ink, true));
    else {
      TextView remaining =
          fit(
              text(
                  budget,
                  (out > cap ? "超出 " : "预算剩余 ") + yuan(Math.abs(cap - out)),
                  cell(13),
                  ink,
                  true),
              10,
              cell(13));
      remaining.setMaxWidth(dp((int) (width() * .46)));
      space(budget, 8);
      grow(bar(budget, out, cap, green));
      space(budget, 7);
      TextView pct =
          fit(
              text(
                  budget,
                  mask ? "••" : String.format(Locale.ROOT, "%.0f%%", 100.0 * out / cap),
                  12,
                  muted,
                  false),
              9,
              12);
      pct.setMaxWidth(dp(51));
    }
    icon(budget, "i_right", 15);
    click(budget, () -> plans("budgets"));
    space(page, small ? 4 : 9);
    LinearLayout week = row(page);
    int first = weekFirst();
    Map<String, List<JSONObject>> daily = new HashMap<>();
    for (JSONObject row : all)
      daily.computeIfAbsent(s(row, "txn_date"), k -> new ArrayList<>()).add(row);
    for (int i = 0; i < 7; i++) {
      int d = first + i;
      LocalDate date = month.atDay(d);
      LinearLayout cell = grow(addView(week, box(false), 0, 54));
      cell.setGravity(CENTER);
      boolean pick = day == d, now = date.equals(LocalDate.now());
      if (pick || now) cell.setBackground(bg(pick ? YELLOW : soft, 14, pick ? COCOA : line));
      text(
          cell,
          "一二三四五六日".substring(date.getDayOfWeek().getValue() - 1, date.getDayOfWeek().getValue()),
          12,
          pick ? COCOA : muted,
          false);
      fit(text(cell, "" + d, 17, pick ? COCOA : ink, true), 12, 17).setMaxHeight(dp(25));
      space(cell, 3);
      if (daily.containsKey(date.toString()))
        addView(cell, new View(this), 4, 4).setBackground(bg(pick ? COCOA : green, 2, 0));
    }
    week.setOnTouchListener(
        new View.OnTouchListener() {
          int index = -1;
          TextView peek;

          public boolean onTouch(View view, MotionEvent e) {
            int i = Math.min(6, Math.max(0, (int) (7 * e.getX() / view.getWidth())));
            int d = first + i;
            if (e.getAction() == 0) {
              peek =
                  pin(
                      root,
                      text(null, "", 12, Color.WHITE, true),
                      WRAP,
                      WRAP,
                      TOP | CENTER_HORIZONTAL,
                      0,
                      179);
              peek.setBackground(bg(COCOA, 12, 0));
              pad(peek, 12, 6);
            }
            if (i != index) {
              if (index >= 0) week.getChildAt(index).setTranslationY(0);
              index = i;
              week.getChildAt(i).setTranslationY(-dp(6));
              List<JSONObject> which =
                  daily.getOrDefault(month.atDay(d).toString(), Collections.emptyList());
              peek.setText(d + " 日  收 " + yuan(sum(which, 1)) + "   支 " + yuan(sum(which, -1)));
            }
            if (e.getAction() == 1 || e.getAction() == 3) {
              root.removeView(peek);
              week.getChildAt(i).setTranslationY(0);
              index = -1;
              if (e.getAction() == 1) {
                day = d == day ? 0 : d;
                point = month.atDay(d);
                render();
              }
            }
            return true;
          }
        });
    space(page, small ? 5 : 10);
    addView(page, new View(this), FULL, 1).setBackgroundColor(line);
    LinearLayout tools = row(page);
    LinearLayout cal = grow(row(tools));
    icon(cal, "calendar", 24);
    space(cal, 4);
    text(cal, "账单日历 ▾", 16, ink, true);
    pad(cal, 0, small ? 7 : 11);
    click(cal, this::calendar);
    if (day > 0)
      link(
          tools,
          "整月 ×",
          () -> {
            day = 0;
            render();
          });
    chip(tools, "筛选", false, this::search);
    dayRows = col(page);
    group(
        dayRows,
        day == 0 ? all : daily.getOrDefault(month.atDay(day).toString(), Collections.emptyList()),
        0);
  }

  void metric(LinearLayout p, String label, long value) {
    LinearLayout col = grow(col(p));
    String number = amt(value);
    ((LinearLayout.LayoutParams) col.getLayoutParams()).weight = Math.max(9, number.length());
    if (p.getChildCount() > 1) col.setPadding(dp(5), 0, 0, 0);
    fit(text(col, label, 12, ink, false), 10, 12).setMaxHeight(dp(19));
    space(col, compact() ? 2 : 4);
    TextView t = fit(text(col, number, 15, ink, true), 9, 15);
    t.setMinHeight(dp(18));
    t.setMaxHeight(dp(21));
    t.setLetterSpacing(-.025f);
  }

  View bar(LinearLayout p, long v, long max, int color) {
    View view =
        new View(this) {
          protected void onDraw(Canvas c) {
            Paint paint = new Paint(1);
            paint.setColor(line);
            c.drawRoundRect(0, 0, getWidth(), getHeight(), dp(7), dp(7), paint);
            paint.setColor(color);
            c.drawRoundRect(
                0,
                0,
                getWidth() * Math.min(1, Math.max(0, v / (float) Math.max(1, max))),
                getHeight(),
                dp(7),
                dp(7),
                paint);
          }
        };
    addView(p, view, FULL, 8);
    if (animated()) {
      view.setPivotX(0);
      view.setScaleX(.03f);
      view.animate().scaleX(1).setDuration(400).start();
    }
    return view;
  }

  void group(LinearLayout p, List<JSONObject> list, int start) {
    if (list.isEmpty()) {
      note(p, "还没有流水。" + (readOnly() ? "" : "点下方「记一笔」开始。"));
      return;
    }
    String current = start > 0 ? s(list.get(start - 1), "txn_date") : "";
    int end = Math.min(start + 36, list.size());
    for (int j = start; j < end; j++) {
      JSONObject r = list.get(j);
      String date = s(r, "txn_date");
      if (!current.equals(date)) {
        current = date;
        LocalDate d = LocalDate.parse(date);
        String label =
            d.equals(LocalDate.now())
                ? "今天  "
                : d.equals(LocalDate.now().minusDays(1)) ? "昨天  " : "";
        LinearLayout head = row(p);
        pad(head, 0, compact() ? 6 : 9);
        addView(head, new View(this), 4, 15).setBackground(bg(YELLOW, 4, 0));
        space(head, 6);
        int until = j + 1;
        while (until < list.size() && date.equals(s(list.get(until), "txn_date"))) until++;
        List<JSONObject> sub = list.subList(j, until);
        long out = sum(sub, -1), inc = sum(sub, 1);
        String totals = (out != 0 ? "支 " + amt(out) : "") + (inc != 0 ? "  收 " + amt(inc) : "");
        String stamp = label + d.getMonthValue() + " 月 " + d.getDayOfMonth() + " 日";
        if (!label.isEmpty() && compact()) stamp = label.trim();
        boolean stacked =
            totals.length() > 23
                && (width() < 380 || getResources().getConfiguration().fontScale > 1.1f);
        if (stacked) {
          LinearLayout dates = grow(col(head));
          text(dates, stamp, 14, ink, true);
          fit(text(dates, totals.trim(), 11, muted, false), 10, 11);
        } else {
          fit(grow(text(head, stamp, 14, ink, true)), 10, 14);
          TextView sums = fit(text(head, totals, 11, muted, false), 9, 11);
          sums.setMaxWidth(dp(!label.isEmpty() && compact() ? width() - 113 : width() / 2));
        }
      }
      transaction(p, r);
    }
    if (end < list.size()) {
      TextView more = secondary(p, "再看更多", () -> {});
      click(
          more,
          () -> {
            p.removeView(more);
            group(p, list, end);
          });
    }
  }

  String txArt(JSONObject r) {
    return dual(kind(r)) ? "swap" : Ledger.icon(get(book, "categories", s(r, "category_id")));
  }

  void settleSwipe(LinearLayout item, boolean reveal, boolean animate) {
    FrameLayout wrap = (FrameLayout) item.getParent();
    View actions = wrap.getChildAt(1);
    actions.animate().cancel();
    item.setPadding(0, 0, reveal ? dp(134) : 0, 0);
    item.getChildAt(item.getChildCount() - 1).setVisibility(reveal ? View.GONE : View.VISIBLE);
    float end = reveal ? 0 : dp(134);
    if (animate && animated() && actions.getVisibility() == View.VISIBLE) {
      actions
          .animate()
          .translationX(end)
          .setDuration(165)
          .setInterpolator(new DecelerateInterpolator())
          .withEndAction(
              () -> {
                if (!reveal) actions.setVisibility(View.INVISIBLE);
              })
          .start();
    } else {
      actions.setTranslationX(end);
      actions.setVisibility(reveal ? View.VISIBLE : View.INVISIBLE);
    }
  }

  void closeSwipe() {
    if (openSwipe == null) return;
    settleSwipe((LinearLayout) openSwipe, false, false);
    openSwipe = null;
  }

  void transaction(LinearLayout p, JSONObject r) {
    FrameLayout wrap =
        addView(
            p,
            new FrameLayout(this),
            FULL,
            Math.max(61, Math.round(36 * getResources().getConfiguration().fontScale + 13)));
    LinearLayout item = addView(wrap, box(true), FULL, FULL);
    if (!readOnly()) {
      LinearLayout actions = pin(wrap, box(true), 134, FULL, RIGHT | CENTER_VERTICAL, 0, 0);
      actions.setTranslationX(dp(134));
      actions.setVisibility(View.INVISIBLE);
      actions.setBackgroundColor(paper);
      pad(actions, 4, 0);
      TextView edit = grow(button(actions, "编辑", MINT, COCOA, () -> editRow(r)));
      space(actions, 6);
      TextView remove = grow(button(actions, "删除", RED, Color.WHITE, () -> trash(r)));
      fit(edit, 12, 15);
      fit(remove, 12, 15);
    }
    item.setBackgroundColor(paper);
    icon(item, txArt(r), 37);
    space(item, 11);
    if (animated() && id(r).equals(highlight)) {
      ObjectAnimator flash =
          ObjectAnimator.ofArgb(item, "backgroundColor", dusk ? 0xff625137 : 0xffffe6a4, paper);
      flash.setDuration(1100);
      flash.start();
      item.setTranslationY(-dp(11));
      item.animate()
          .translationY(0)
          .setInterpolator(new OvershootInterpolator())
          .setDuration(380)
          .start();
    }
    LinearLayout mid = grow(col(item));
    lineText(text(mid, title(r), 15, ink, true));
    space(mid, 4);
    String time = s(r, "time");
    String extra =
        yes(r, "is_reimbursable") && s(r, "reimbursed_at").isEmpty()
            ? " · 待报销"
            : "pending".equals(s(r, "status"))
                ? " · 待确认"
                : time.length() >= 5 ? " · " + time.substring(0, 5) : "";
    lineText(text(mid, account(book, r) + extra, 12, muted, false));
    int dir = direction(kind(r));
    TextView displayed =
        fit(
            text(
                item,
                (dir < 0 ? "−" : dir > 0 ? "+" : "") + amt(amount(r)),
                cell(17),
                dir > 0 ? green : ink,
                true),
            10,
            cell(17));
    displayed.setMaxWidth(dp((int) (width() * .43f)));
    click(item, () -> detail(r));
    if (!readOnly())
      item.setOnTouchListener(
          new View.OnTouchListener() {
            float start, top, base;
            boolean drag, vertical;

            public boolean onTouch(View v, MotionEvent e) {
              float dx = e.getRawX() - start, dy = e.getRawY() - top;
              switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                  if (openSwipe != v) closeSwipe();
                  wrap.getChildAt(1).animate().cancel();
                  start = e.getRawX();
                  top = e.getRawY();
                  base = openSwipe == v ? -dp(134) : 0;
                  drag = vertical = false;
                  return true;
                case MotionEvent.ACTION_MOVE:
                  if (!drag && !vertical && Math.max(Math.abs(dx), Math.abs(dy)) > dp(8)) {
                    drag = Math.abs(dx) > Math.abs(dy) * 1.25f;
                    vertical = !drag;
                    if (drag) v.getParent().requestDisallowInterceptTouchEvent(true);
                  }
                  if (drag) {
                    View actions = wrap.getChildAt(1);
                    actions.setVisibility(View.VISIBLE);
                    actions.setTranslationX(Math.max(0, Math.min(dp(134), dp(134) + base + dx)));
                  }
                  return true;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                  boolean up = e.getActionMasked() == MotionEvent.ACTION_UP;
                  boolean tap =
                      up && !drag && !vertical && Math.abs(dx) < dp(9) && Math.abs(dy) < dp(9);
                  boolean reveal = up && drag && base + dx < -dp(54);
                  openSwipe = reveal ? v : null;
                  settleSwipe(item, reveal, up);
                  if (tap && base == 0) v.performClick();
                  return true;
              }
              return false;
            }
          });
  }

  String lastRemoteId = "";

  void choose(String title, String[] opts, Consumer<Integer> pick) {
    new AlertDialog.Builder(this, dialogTheme())
        .setTitle(title)
        .setItems(opts, (d, i) -> runSafe(() -> pick.accept(i)))
        .show();
  }

  void chooseRow(String table, String title, Consumer<JSONObject> pick) {
    List<JSONObject> l = list(book, table);
    l.removeIf(t -> yes(t, "is_archived"));
    if (l.isEmpty()) {
      say("请先添加" + title);
      return;
    }
    String[] items = new String[l.size()];
    for (int i = 0; i < l.size(); i++) items[i] = first(s(l.get(i), "path"), name(l.get(i)));
    choose(title, items, i -> pick.accept(l.get(i)));
  }

  void datePicker(String value, Consumer<String> pick) {
    LocalDate d = LocalDate.parse(first(value, today()));
    new DatePickerDialog(
            this,
            dialogTheme(),
            (picker, y, m, k) -> pick.accept(LocalDate.of(y, m + 1, k).toString()),
            d.getYear(),
            d.getMonthValue() - 1,
            d.getDayOfMonth())
        .show();
  }

  LinearLayout segment(LinearLayout p, String[] names, int selected, Consumer<Integer> tap) {
    LinearLayout r = row(p);
    pad(r, 4, 4);
    r.setBackground(bg(soft, 16, 0));
    for (int i = 0; i < names.length; i++) {
      int j = i;
      TextView t = grow(chip(r, names[i], i == selected, () -> tap.accept(j)));
      pad(t, 1, 6);
      fit(t, 10, cell(14));
    }
    return r;
  }

  void editRow(JSONObject r) {
    if (remote())
      task(
          "读取原账单",
          () -> api.api("transactions/" + id(r), null).optJSONObject("transaction"),
          t -> entry(t, null));
    else entry(r, null);
  }

  void entry(JSONObject existing, JSONObject seed) {
    if (readOnly()) {
      say("当前账本只读");
      return;
    }
    List<JSONObject> accounts = list(book, "accounts");
    accounts.removeIf(a -> yes(a, "is_archived"));
    if (accounts.isEmpty()) {
      accountForm(null);
      return;
    }
    new Entry(existing, seed, accounts).show();
  }

  Entry receiptOwner;
  ImageView activePaw;

  final class Entry {
    JSONObject old, tx;
    String amount = "", cat = "", acc = "", to = "", date = "", currency = "CNY";
    int k;
    boolean minus;
    TextView backToKeys, entryTitle;
    LinearLayout keyboard;
    LinearLayout cats, seg, extra;
    TextView digits, from, more;
    ImageView face;
    EditText memo, tags, aa, rate, merchant;
    CheckBox pending, reim;
    String splitNames, receipt;
    TextView receiptButton;
    List<Object> initial;

    List<Object> state() {
      return Arrays.asList(
          amount,
          k,
          cat,
          acc,
          to,
          date,
          currency,
          minus,
          str(memo),
          str(tags),
          str(aa),
          str(rate),
          str(merchant),
          pending.isChecked(),
          reim.isChecked(),
          receipt);
    }

    boolean changed() {
      return initial != null && !initial.equals(state());
    }

    void updateKeyboard() {
      if (keyboard == null) return;
      boolean open = extra.getVisibility() == View.VISIBLE;
      keyboard.setVisibility(open || imeOpen ? View.GONE : View.VISIBLE);
      seg.setVisibility(imeOpen && open ? View.GONE : View.VISIBLE);
      ((View) digits.getParent()).setVisibility(imeOpen && open ? View.GONE : View.VISIBLE);
      if (!imeOpen && !open) sheetScroll.scrollTo(0, 0);
    }

    void setReceipt(String encoded) {
      receipt = encoded;
      receiptButton.setText(encoded.isEmpty() ? "添加票据照片" : "移除已选票据照片");
    }

    Entry(JSONObject existing, JSONObject seed, List<JSONObject> accounts) {
      old = existing;
      tx = existing != null ? copy(existing) : seed != null ? copy(seed) : obj();
      k = kind(tx);
      minus = n(tx, "amount_cents") < 0;
      if (tx.has("amount_cents")) amount = price(Math.abs(n(tx, "amount_cents")));
      acc = first(s(tx, "account_id"), id(accounts.get(0)));
      for (JSONObject a : accounts)
        if (!id(a).equals(acc)) {
          to = id(a);
          break;
        }
      to = first(s(tx, "to_account_id"), to);
      currency = first(s(tx, "currency"), "CNY");
      date =
          first(
              s(tx, "txn_date"),
              day > 0
                  ? month.atDay(day).toString()
                  : month.equals(YearMonth.now()) ? today() : month.atEndOfMonth().toString());
      cat = s(tx, "category_id");
    }

    void show() {
      LinearLayout contents = panel(old == null ? "记一笔" : "修改账单");
      // Keep the same EditText instances and draft when the available width changes.
      LinearLayout columns =
          addView(
              contents,
              new LinearLayout(Main.this) {
                @Override
                protected void onMeasure(int widthSpec, int heightSpec) {
                  boolean split =
                      MeasureSpec.getSize(widthSpec) >= dp(516)
                          && keyboard != null
                          && keyboard.getVisibility() == View.VISIBLE;
                  int axis = split ? HORIZONTAL : VERTICAL;
                  if (getOrientation() != axis) {
                    setOrientation(axis);
                    for (int i = 0; i < getChildCount(); i++) {
                      LayoutParams lp = (LayoutParams) getChildAt(i).getLayoutParams();
                      lp.width = split ? 0 : FULL;
                      lp.weight = split ? 1 : 0;
                      lp.leftMargin = split && i == 1 ? dp(14) : 0;
                    }
                    from.setMaxWidth(dp(split ? 95 : Math.min(125, width() / 3)));
                  }
                  super.onMeasure(widthSpec, heightSpec);
                }
              },
              FULL,
              WRAP);
      columns.setOrientation(LinearLayout.VERTICAL);
      columns.setGravity(CENTER_VERTICAL);
      LinearLayout p = col(columns);
      LinearLayout top = sheetHeader;
      top.addView(
          face = image("face"), 1, new LinearLayout.LayoutParams(dp(50), dp(compact() ? 32 : 38)));
      top.setGravity(CENTER_VERTICAL);
      entryTitle = (TextView) top.getChildAt(0);
      LinearLayout.LayoutParams titleParams =
          (LinearLayout.LayoutParams) entryTitle.getLayoutParams();
      titleParams.weight = 1;
      titleParams.width = 0;
      top.addView(new Space(Main.this), 2, new LinearLayout.LayoutParams(0, 1, 1));
      ((LinearLayout.LayoutParams) top.getChildAt(2).getLayoutParams()).weight = .67f;
      fit(entryTitle, 14, compact() ? 18 : 20);
      backToKeys = text(null, "‹", 28, ink, true);
      backToKeys.setGravity(CENTER);
      backToKeys.setContentDescription("返回金额键盘");
      top.addView(backToKeys, 0, new LinearLayout.LayoutParams(dp(39), dp(44)));
      click(backToKeys, () -> showMore(false));
      backToKeys.setVisibility(View.GONE);
      seg =
          segment(
              p,
              new String[] {"支出", "收入", "转账", "更多 ▾"},
              Math.min(3, k),
              i -> {
                if (i == 3)
                  choose("交易类型", Arrays.copyOfRange(LABELS, 3, LABELS.length), j -> type(j + 3));
                else type(i);
              });
      LinearLayout m = row(p);
      pad(m, 0, compact() ? 2 : 5);
      digits = grow(text(m, "", 32, ink, true));
      digits.setMinHeight(dp(compact() ? 44 : 47));
      fit(digits, 12, 36);
      space(m, 5);
      from =
          chip(
              m,
              "",
              false,
              () ->
                  chooseRow(
                      "accounts",
                      "付款或入账账户",
                      a -> {
                        String orig = acc;
                        acc = id(a);
                        if (to.equals(acc)) to = orig;
                        draw();
                      }));
      from.setMaxWidth(dp(Math.min(125, width() / 3)));
      lineText(from);
      cats = col(p);
      LinearLayout r = row(p);
      pad(r, 0, compact() ? 4 : 7);
      memo = grow(edit(r, "商家或备注", s(tx, "note"), InputType.TYPE_CLASS_TEXT));
      space(r, 6);
      TextView d = chip(r, date.substring(5).replace("-", "/"), false, () -> {});
      click(
          d,
          () ->
              datePicker(
                  date,
                  val -> {
                    date = val;
                    d.setText(val.substring(5).replace("-", "/"));
                  }));
      space(r, 6);
      more = chip(r, "选项", false, () -> showMore(extra.getVisibility() != View.VISIBLE));
      if (compact()) {
        pad(more, 7, 7);
        pad(d, 7, 7);
      }
      memo.setImeOptions(EditorInfo.IME_ACTION_DONE | EditorInfo.IME_FLAG_NO_EXTRACT_UI);
      memo.setOnEditorActionListener(
          (v, action, event) -> {
            if (action != EditorInfo.IME_ACTION_DONE) return false;
            memo.clearFocus();
            hideKeys();
            sheetScroll.scrollTo(0, 0);
            return true;
          });
      extra = col(contents);
      extra.setVisibility(View.GONE);
      merchant = field(extra, "商家名称", s(tx, "merchant"));
      tags = field(extra, "标签，用空格分隔", first(s(tx, "tags"), s(tx, "tag_names")));
      LinearLayout tg = strip(extra);
      for (JSONObject t : list(book, "tags")) {
        space(tg, 4);
        String tagName = name(t);
        TextView tag = chip(tg, "#" + tagName, false, () -> {});
        Runnable mark =
            () -> {
              boolean picked = Arrays.asList(str(tags).split("[\\s,，]+")).contains(tagName);
              tag.setSelected(picked);
              tag.setTextColor(picked ? COCOA : ink);
              tag.setBackground(bg(picked ? YELLOW : soft, 13, 0));
            };
        mark.run();
        click(
            tag,
            () -> {
              Set<String> names = new LinkedHashSet<>(Arrays.asList(str(tags).split("[\\s,，]+")));
              names.remove("");
              if (!names.remove(tagName)) names.add(tagName);
              tags.setText(String.join(" ", names));
              tags.setSelection(tags.length());
              mark.run();
            });
      }
      String people = "";
      for (JSONObject split : list(tx, "splits")) people += s(split, "member_name") + " ";
      splitNames = people.trim();
      aa = field(extra, "AA 分账成员，用空格分隔", splitNames);
      pending = check(extra, "待确认", s(tx, "status").equals("pending"));
      reim = check(extra, "待报销", yes(tx, "is_reimbursable"));
      TextView cu = chip(extra, "币种  " + currency + " ▾", false, () -> {});
      click(
          cu,
          () ->
              choose(
                  "币种",
                  CURRENCIES,
                  i -> {
                    currency = CURRENCIES[i];
                    cu.setText("币种  " + currency + " ▾");
                    if (!remote())
                      rate.setVisibility(currency.equals("CNY") ? View.GONE : View.VISIBLE);
                    drawAmount();
                  }));
      String oldRate = s(tx, "fx");
      if (oldRate.isEmpty() && n(tx, "amount_cents") != 0)
        oldRate =
            BigDecimal.valueOf(amount(tx))
                .divide(BigDecimal.valueOf(n(tx, "amount_cents")), 14, RoundingMode.HALF_UP)
                .abs()
                .stripTrailingZeros()
                .toPlainString();
      rate = number(extra, "折算人民币的汇率", first(oldRate, "1"));
      if (remote() || currency.equals("CNY")) rate.setVisibility(View.GONE);
      if (remote()) note(extra, "汇率按服务器设置计算");
      if (!remote()) {
        receiptButton =
            secondary(
                extra,
                "添加票据照片",
                () -> {
                  if (receipt.isEmpty()) {
                    receiptOwner = this;
                    pickFile("image/*", 26);
                  } else setReceipt("");
                });
        setReceipt(s(tx, "receipt"));
        note(extra, "每笔可附一张压缩图片，随账本一起加密备份与同步。");
      }
      primary(extra, "返回金额键盘", () -> showMore(false));
      LinearLayout pad = col(columns);
      keyboard = pad;
      space(pad, 4);
      int h =
          Math.max(44, Math.min(54, (getResources().getConfiguration().screenHeightDp - 406) / 4));
      LinearLayout keys = row(pad), left = grow(col(keys));
      space(keys, 7);
      LinearLayout right = grow(addView(keys, box(false), 0, WRAP));
      ((LinearLayout.LayoutParams) left.getLayoutParams()).weight = 3;
      String[] nums = {"1", "2", "3", "4", "5", "6", "7", "8", "9", ".", "0", "00"};
      for (int i = 0; i < 4; i++) {
        LinearLayout rr = row(left);
        for (int j = 0; j < 3; j++) {
          if (j > 0) space(rr, 7);
          String key = nums[i * 3 + j];
          grow(key(rr, key, h));
        }
        if (i < 3) space(left, 8);
      }
      TextView del = key(right, "⌫", h);
      del.setTextColor(COCOA);
      del.setBackground(bg(0xffffdda0, 14, 0));
      del.setContentDescription("退格");
      del.setOnLongClickListener(
          v -> {
            amount = "";
            drawAmount();
            return true;
          });
      space(right, 8);
      TextView save = button(right, "✓\n保存", MINT, COCOA, () -> save());
      save.setTextSize(18);
      save.setLineSpacing(dp(7), 1);
      save.getLayoutParams().height = dp(h * 3 + 16);
      save.setElevation(dp(2));
      save.setContentDescription("保存账单");
      draw();
      initial = state();
      activeEntry = this;
      updateKeyboard();
    }

    void showMore(boolean open) {
      hideKeys();
      if (sheet.findFocus() != null) sheet.findFocus().clearFocus();
      clearToast();
      cats.setVisibility(open ? View.GONE : View.VISIBLE);
      extra.setVisibility(open ? View.VISIBLE : View.GONE);
      updateKeyboard();
      backToKeys.setVisibility(open ? View.VISIBLE : View.GONE);
      face.setVisibility(open ? View.GONE : View.VISIBLE);
      entryTitle.setText(open ? "账单选项" : old == null ? "记一笔" : "修改账单");
      more.setText(open ? "收起" : "选项");
      more.setSelected(open);
      more.setBackground(bg(open ? YELLOW : soft, 13, 0));
      more.setTextColor(open ? COCOA : ink);
      backPanel = open ? () -> showMore(false) : null;
      sheetScroll.scrollTo(0, 0);
    }

    TextView key(LinearLayout p, String ch, int h) {
      TextView v = text(null, ch, 23, ink, true);
      v.setBackground(bg(soft, 14, line));
      v.setGravity(CENTER);
      v.setElevation(dp(2));
      addView(p, v, FULL, h);
      click(
          v,
          () -> {
            if (ch.equals("⌫")) {
              if (!amount.isEmpty()) amount = amount.substring(0, amount.length() - 1);
            } else {
              String next =
                  (amount + (ch.equals(".") && amount.isEmpty() ? "0." : ch))
                      .replaceFirst("^0+(?=[0-9])", "");
              if (next.matches("[0-9]{0,8}([.][0-9]{0,2})?")) amount = next;
            }
            drawAmount();
            if (animated()) tapPaw(v);
          });
      return v;
    }

    void tapPaw(View key) {
      int[] pos = new int[2], origin = new int[2];
      root.getLocationOnScreen(origin);
      key.getLocationOnScreen(pos);
      int x = pos[0] - origin[0] + key.getWidth() / 2, y = pos[1] - origin[1] + key.getHeight() / 2;
      float sign = x > root.getWidth() / 2 ? 1 : -1;
      face.setImageResource(sign > 0 ? R.drawable.face_r : R.drawable.face_l);
      face.setRotation(sign * 13);
      face.animate().rotation(0).setDuration(260).start();
      if (activePaw != null) {
        activePaw.animate().cancel();
        root.removeView(activePaw);
      }
      ImageView paw = pin(root, image("paw"), 36, 48, TOP | LEFT, 0, 0);
      activePaw = paw;
      paw.setElevation(dp(24));
      // Screen coordinates include the system bar padding on edge-to-edge displays.
      paw.setTranslationX(x - root.getPaddingLeft() - dp(18));
      float tip = y - root.getPaddingTop() + dp(2);
      paw.setTranslationY(tip + dp(18));
      paw.setRotation(-sign * 12);
      paw.animate()
          .translationY(tip)
          .setDuration(85)
          .withEndAction(
              () -> {
                if (activePaw != paw) return;
                paw.animate()
                    .translationY(tip + dp(15))
                    .alpha(0)
                    .setDuration(125)
                    .withEndAction(
                        () -> {
                          root.removeView(paw);
                          if (activePaw == paw) activePaw = null;
                        })
                    .start();
              })
          .start();
    }

    void drawAmount() {
      digits.setText(
          (k == 13 && minus ? "−" : "")
              + (currency.equals("CNY") ? "¥ " : currency + " ")
              + (amount.isEmpty() ? "0.00" : amount));
      if (animated() && digits.isLaidOut()) {
        digits.animate().cancel();
        digits.setTranslationY(dp(4));
        digits
            .animate()
            .translationY(0)
            .setDuration(220)
            .setInterpolator(new OvershootInterpolator())
            .start();
      }
    }

    void type(int next) {
      k = next;
      cat = "";
      minus = false;
      draw();
    }

    void draw() {
      drawAmount();
      from.setText(first(name(get(book, "accounts", acc)), "选择账户") + " ▾");
      for (int i = 0; i < 4; i++) {
        TextView v = (TextView) seg.getChildAt(i);
        boolean active = i == Math.min(k, 3);
        v.setBackground(bg(active ? YELLOW : soft, 12, 0));
        v.setTextColor(active ? COCOA : muted);
        if (i == 3) v.setText(k < 3 ? "更多 ▾" : LABELS[k] + " ▾");
      }
      cats.removeAllViews();
      if (dual(k)) {
        note(cats, k == 12 ? "上方为收款账户，下方为投资账户" : "从上方账户转到");
        secondary(
            cats,
            first(name(get(book, "accounts", to)), "选择另一账户") + "  ▾",
            () ->
                chooseRow(
                    "accounts",
                    "另一账户",
                    a -> {
                      to = id(a);
                      draw();
                    }));
      } else if (k >= 2) {
        heading(cats, LABELS[k]);
        if (k == 13)
          secondary(
              cats,
              minus ? "调减余额  ⇄" : "调增余额  ⇄",
              () -> {
                minus = !minus;
                draw();
              });
        else note(cats, k >= 3 && k <= 6 ? "在商家栏填写借贷对方，对应账本将记录收付。" : "按所选账户入账。");
      } else {
        List<JSONObject> choices = list(book, "categories");
        choices.removeIf(c -> !s(c, "kind").equals(k == 1 ? "income" : "expense"));
        if (cat.isEmpty() && !choices.isEmpty() && old == null) cat = id(choices.get(0));
        int selected = -1;
        for (int i = 0; i < choices.size(); i++) if (id(choices.get(i)).equals(cat)) selected = i;
        if (selected >= 4) Collections.swap(choices, 0, selected);
        LinearLayout rr = null;
        for (int i = 0; i < Math.min(4, choices.size()); i++) {
          if (i % 4 == 0) rr = row(cats);
          JSONObject c = choices.get(i);
          boolean active = id(c).equals(cat);
          LinearLayout cell = grow(addView(rr, box(false), 0, 64));
          cell.setGravity(CENTER);
          ImageView art = addView(cell, image(Ledger.icon(c)), 47, 39);
          pad(art, 5, 3);
          if (active) art.setBackground(bg(0xffffeaab, 14, COCOA));
          space(cell, 3);
          lineText(text(cell, name(c), 12, ink, active));
          click(
              cell,
              () -> {
                cat = id(c);
                draw();
              });
          if (active && animated()) {
            pulse(art);
            art.setRotation(-9);
            art.animate().rotation(0).setDuration(295).start();
          }
          if (i == choices.size() - 1)
            for (int j = i % 4; j < 3; j++) grow(addView(rr, new Space(Main.this), 0, 1));
        }
        if (choices.size() > 4) {
          LinearLayout all = grow(addView(rr, box(false), 0, 64));
          all.setGravity(CENTER);
          icon(all, "dash", 34);
          space(all, 5);
          text(all, "全部", 12, green, true);
          click(
              all,
              () -> {
                String[] names = new String[choices.size()];
                for (int i = 0; i < names.length; i++)
                  names[i] = first(s(choices.get(i), "path"), name(choices.get(i)));
                choose(
                    "选择分类",
                    names,
                    n -> {
                      cat = id(choices.get(n));
                      draw();
                    });
              });
        }
      }
    }

    void save() {
      long raw = cents(amount);
      if (raw < 1) {
        say("请输入金额");
        return;
      }
      if (dual(k) && (to.equals(acc) || to.isEmpty())) {
        say("需要两个不同的账户");
        return;
      }
      String counterpart = str(merchant);
      if (k >= 3 && k <= 6) {
        counterpart = first(counterpart, str(memo));
        if (counterpart.isEmpty()) {
          showMore(true);
          say("请填写借贷对方");
          return;
        }
      }
      long signed = k == 13 && minus ? -raw : raw;
      long base = signed;
      String fx = "1";
      if (!remote() && !currency.equals("CNY")) {
        fx = must(rate);
        BigDecimal q = new BigDecimal(fx);
        if (q.signum() <= 0 || q.doubleValue() > 100000) throw new IllegalArgumentException("汇率无效");
        base =
            q.multiply(BigDecimal.valueOf(signed))
                .setScale(0, RoundingMode.HALF_UP)
                .longValueExact();
      }
      if (base == 0) throw new IllegalArgumentException("换算后金额不足一分");
      JSONArray split = new JSONArray();
      if (old != null
          && old.optJSONArray("splits") != null
          && str(aa).equals(splitNames)
          && raw == Math.abs(n(old, "amount_cents"))
          && (remote() || Math.abs(base) == Math.abs(amount(old))))
        split = old.optJSONArray("splits");
      else if (!str(aa).isEmpty()) {
        String[] names = str(aa).split("[\\s,，]+");
        long splitAmount = remote() ? Math.abs(signed) : Math.abs(base);
        if (names.length > splitAmount || names.length > 100)
          throw new IllegalArgumentException("请检查分摊人数");
        for (int i = 0; i < names.length; i++)
          split.put(
              obj(
                  "member_name",
                  names[i],
                  "share_cents",
                  splitAmount / names.length + (i < splitAmount % names.length ? 1 : 0)));
      }
      JSONObject r =
          obj(
              "type",
              TYPES[k],
              "amount_cents",
              signed,
              "amount_base_cents",
              base,
              "fx",
              fx,
              "currency",
              currency,
              "txn_date",
              date,
              "merchant",
              counterpart,
              "note",
              str(memo),
              "account_id",
              acc,
              "to_account_id",
              dual(k) ? to : "",
              "category_id",
              cat,
              "category",
              name(get(book, "categories", cat)),
              "tags",
              str(tags),
              "status",
              pending.isChecked() ? "pending" : "cleared",
              "is_reimbursable",
              reim.isChecked(),
              "splits",
              split);
      if (!remote()) {
        if (!receipt.isEmpty()) {
          long size = receipt.length();
          for (JSONObject row : list(book, "transactions"))
            if (!id(row).equals(id(old))) size += s(row, "receipt").length();
          if (size > 4 * 1024 * 1024) throw new IllegalArgumentException("本账本票据已达测试版容量上限，请先移除部分照片");
          put(r, "receipt", receipt);
        }
        put(r, "id", old == null ? uuid() : id(old));
        put(r, "time", first(s(old, "time"), now()));
        if (old != null)
          for (String key :
              new String[] {"reimbursed_at", "reimburses", "source", "debt_id", "link", "due_date"})
            if (old.has(key)) put(r, key, old.opt(key));
      }
      YearMonth target = YearMonth.from(LocalDate.parse(date));
      long previous = month.equals(target) && tab == 0 ? currentOut : Long.MIN_VALUE;
      boolean keepDay =
          day != 0 && target.equals(month) && day == LocalDate.parse(date).getDayOfMonth();
      String path = "transactions" + (old != null ? "/" + id(old) : "");
      commit(
          path,
          r,
          b -> {
            upsert(b, "transactions", r);
            for (String t : s(r, "tags").split("[\\s,，]+"))
              if (!t.isEmpty() && list(b, "tags").stream().noneMatch(z -> name(z).equals(t)))
                add(b, "tags", obj("name", t));
            rebuildLoans(b);
          },
          () -> {
            tab = 0;
            if (!keepDay) day = 0;
            point = LocalDate.parse(date);
            month = target;
            String tid = remote() ? lastRemoteId : id(r);
            countFrom = previous;
            highlight = tid;
            render();
            highlight = "";
            celebrate();
            snack(
                old == null ? "✓  已记入" + name(book) : "✓  已保存修改",
                old == null && !tid.isEmpty() ? () -> erase(tid, true) : null);
          },
          target);
    }
  }

  void trash(JSONObject r) {
    prompt("移到回收站？", title(r) + "  " + yuan(amount(r)), "移入", () -> erase(id(r), false));
  }

  void erase(String tid, boolean undo) {
    commit(
        "transactions/" + tid + "/delete",
        obj(),
        b -> {
          put(get(b, "transactions", tid), "deleted", true);
          rebuildLoans(b);
        },
        () -> snack(undo ? "已撤销" : "已删除", undo ? null : () -> restore(tid)));
  }

  void restore(String tid) {
    commit(
        "transactions/" + tid + "/restore",
        obj(),
        b -> {
          put(get(b, "transactions", tid), "deleted", false);
          rebuildLoans(b);
        },
        () -> say("已恢复"));
  }

  void detail(JSONObject r) {
    if (remote())
      task(
          "读取详情",
          () -> api.api("transactions/" + id(r), null).optJSONObject("transaction"),
          this::info);
    else info(r);
  }

  // Retain the existing search or report when opening a read-only drill-down.
  // On a write or account change render() discards the whole transient stack.
  Runnable priorList() {
    if (shade == null || activeEntry != null) return null;
    FrameLayout surface = shade;
    LinearLayout fields = sheet, frame = sheetFrame, header = sheetHeader;
    ScrollView scroller = sheetScroll;
    int y = scroller.getScrollY();
    Runnable parent = backPanel;
    return () -> {
      close();
      shade = surface;
      sheet = fields;
      sheetFrame = frame;
      sheetHeader = header;
      sheetScroll = scroller;
      backPanel = parent;
      frame.setTranslationY(0);
      frame.setAlpha(1);
      root.addView(surface);
      if (scroll != null)
        scroll.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
      scroller.post(
          () -> {
            if (sheetScroll == scroller) scroller.scrollTo(0, y);
          });
    };
  }

  void info(JSONObject r) {
    if (r == null) {
      say("账单不存在，请刷新后重试");
      return;
    }
    Runnable previous = priorList();
    LinearLayout c = panel("账单详情");
    if (previous != null) returnLink(previous);
    option(c, txArt(r), title(r), s(r, "txn_date") + "  " + LABELS[kind(r)], null);
    fit(text(c, yuan(amount(r)), 32, ink, true), 13, 32);
    if (!"CNY".equals(first(s(r, "currency"), "CNY")))
      note(c, s(r, "currency") + " " + amt(n(r, "amount_cents")));
    note(
        c,
        "账户   "
            + account(book, r)
            + (dual(kind(r))
                ? " ⇄ "
                    + first(name(get(book, "accounts", s(r, "to_account_id"))), s(r, "to_account"))
                : ""));
    Set<String> shown = new HashSet<>();
    shown.add(title(r));
    String[] keys = {"merchant", "note", "category", "member_name", "member", "tag_names", "tags"};
    String[] labels = {"商家", "备注", "分类", "成员", "成员", "标签", "标签"};
    for (int i = 0; i < keys.length; i++) {
      String value = s(r, keys[i]);
      if (!value.isEmpty() && shown.add(value)) note(c, labels[i] + "   " + value);
    }
    for (JSONObject part : list(r, "splits"))
      note(c, s(part, "member_name") + "   " + yuan(n(part, "share_cents")));
    if (!remote() && !s(r, "receipt").isEmpty())
      secondary(
          c,
          "查看票据照片",
          () ->
              task(
                  "读取票据",
                  () -> receiptBitmap(Base64.getDecoder().decode(s(r, "receipt"))),
                  bitmap -> {
                    ImageView photo = addView(panel("票据照片"), new ImageView(this), FULL, WRAP);
                    photo.setAdjustViewBounds(true);
                    photo.setImageBitmap(bitmap);
                  }));
    for (JSONObject img : list(r, "images")) secondary(c, "查看账单附件", () -> showAttachment(id(img)));
    if (!readOnly()) {
      primary(c, "编辑账单", () -> entry(r, null));
      if (yes(r, "is_reimbursable") && s(r, "reimbursed_at").isEmpty())
        secondary(c, "登记报销入账", () -> reimburse(Collections.singletonList(r)));
      secondary(c, "移到回收站", () -> trash(r));
    }
  }

  void calendar() {
    LinearLayout c = panel(month + "  记账日历");
    LinearLayout head = row(c);
    for (String d : new String[] {"一", "二", "三", "四", "五", "六", "日"})
      grow(text(head, d, 13, muted, true)).setGravity(CENTER);
    int start = month.atDay(1).getDayOfWeek().getValue() - 1;
    List<JSONObject> all = transactions(book, month.toString(), false);
    long[] amounts = new long[32];
    long top = 0;
    for (JSONObject t : all)
      if (direction(kind(t)) < 0) {
        int d = LocalDate.parse(s(t, "txn_date")).getDayOfMonth();
        amounts[d] += amount(t);
        top = Math.max(top, amounts[d]);
      }
    for (int i = 0; i < start + month.lengthOfMonth(); i += 7) {
      space(c, 7);
      LinearLayout row = row(c);
      for (int j = 0; j < 7; j++) {
        int dayOf = i + j - start + 1;
        if (dayOf < 1 || dayOf > month.lengthOfMonth()) {
          grow(addView(row, new Space(this), 0, 1));
          continue;
        }
        long amount = amounts[dayOf];
        TextView v =
            grow(
                addView(
                    row,
                    text(
                        null,
                        ""
                            + dayOf
                            + (amount > 0
                                ? "\n"
                                    + (mask
                                        ? "••"
                                        : amount >= 10000000000L
                                            ? String.format(
                                                Locale.ROOT, "%.1f亿", amount / 10000000000.0)
                                            : amount >= 1000000L
                                                ? String.format(
                                                    Locale.ROOT, "%.0f万", amount / 1000000.0)
                                                : amount < 100 ? "<1" : Long.toString(amount / 100))
                                : ""),
                        12,
                        ink,
                        true),
                    0,
                    53));
        v.setGravity(CENTER);
        v.setMaxLines(2);
        v.setAutoSizeTextTypeUniformWithConfiguration(
            dp(8), Math.max(dp(9), scaled(12)), 1, android.util.TypedValue.COMPLEX_UNIT_PX);
        v.setBackground(
            bg(
                amount == 0
                    ? soft
                    : Color.argb((int) (60 + 160 * amount / Math.max(1, top)), 51, 171, 136),
                12,
                0));
        click(
            v,
            () -> {
              day = dayOf;
              point = month.atDay(day);
              tab = 0;
              render();
            });
      }
    }
    note(c, "颜色越深，支出越多。大额支出按万或亿简写，点日期查看准确金额或补记。");
    secondary(c, "切换月份", this::pickMonth);
  }

  final Set<String> selection = new HashSet<>();

  void search() {
    LinearLayout p = panel("搜索与批量操作");
    selection.clear();
    EditText q = field(p, "商家、备注、标签或成员", "");
    HorizontalScrollView sc = addView(p, new HorizontalScrollView(this), FULL, WRAP);
    LinearLayout filter = addView(sc, box(true), WRAP, WRAP);
    pad(filter, 0, 9);
    String[] pick = {"", "", "", ""};
    boolean[] largest = {false}, allTime = {false};
    TextView kind = chip(filter, "所有类型", false, () -> {});
    space(filter, 6);
    TextView acc = chip(filter, "全部账户", false, () -> {});
    space(filter, 6);
    TextView cat = chip(filter, "全部分类", false, () -> {});
    space(filter, 6);
    TextView sort = chip(filter, "按日期", false, () -> {});
    click(
        kind,
        () ->
            choose(
                "筛选类型",
                LABELS,
                i -> {
                  pick[0] = TYPES[i];
                  kind.setText(LABELS[i]);
                }));
    click(
        acc,
        () ->
            chooseRow(
                "accounts",
                "筛选账户",
                a -> {
                  pick[1] = id(a);
                  acc.setText(name(a));
                }));
    click(
        cat,
        () ->
            chooseRow(
                "categories",
                "筛选分类",
                a -> {
                  pick[2] = id(a);
                  cat.setText(name(a));
                }));
    click(
        sort,
        () -> {
          largest[0] = !largest[0];
          sort.setText(largest[0] ? "金额从高到低" : "按日期");
        });
    CheckBox across = check(p, remote() ? "跨月搜索服务端流水" : "跨月查询全部本地记录", false);
    across.setEnabled(!offline);
    across.setOnCheckedChangeListener(
        (v, on) -> {
          allTime[0] = on;
          q.setHint(remote() && on ? "商家、备注、分类或账户" : "商家、备注、标签或成员");
        });
    CheckBox reimb = check(p, "仅待报销", false);
    List<JSONObject> result = new ArrayList<>();
    LinearLayout ops = row(p);
    TextView submit = grow(button(ops, "查询", MINT, COCOA, () -> {}));
    space(ops, 8);
    grow(button(ops, "清空", soft, green, this::search));
    if (!readOnly()) {
      space(ops, 8);
      grow(button(ops, "批量", soft, green, () -> bulk(result)));
    }
    LinearLayout out = col(p);
    Runnable query =
        () -> {
          hideKeys();
          out.removeAllViews();
          result.clear();
          selection.clear();
          String value = str(q).toLowerCase(Locale.ROOT);
          if (remote() && allTime[0]) {
            String params =
                "q="
                    + Uri.encode(str(q))
                    + "&type="
                    + Uri.encode(pick[0])
                    + "&account_id="
                    + Uri.encode(pick[1])
                    + "&category_id="
                    + Uri.encode(pick[2])
                    + "&reimbursable="
                    + (reimb.isChecked() ? "yes" : "")
                    + "&sort="
                    + (largest[0] ? "amount_desc" : "date_desc");
            remoteSearch(out, result, params, 1);
            return;
          }
          for (JSONObject t : transactions(book, allTime[0] ? "" : month.toString(), false)) {
            String hay =
                title(t)
                    + " "
                    + s(t, "tags")
                    + " "
                    + s(t, "member")
                    + " "
                    + s(t, "category")
                    + " "
                    + s(t, "note")
                    + " "
                    + account(book, t);
            if (!hay.toLowerCase(Locale.ROOT).contains(value)) continue;
            if (!pick[0].isEmpty() && !s(t, "type").equals(pick[0])) continue;
            if (!pick[1].isEmpty()
                && !s(t, "account_id").equals(pick[1])
                && !s(t, "to_account_id").equals(pick[1])) continue;
            if (!pick[2].isEmpty() && !s(t, "category_id").equals(pick[2])) continue;
            if (reimb.isChecked()
                && (!yes(t, "is_reimbursable") || !s(t, "reimbursed_at").isEmpty())) continue;
            result.add(t);
          }
          if (largest[0]) result.sort((a, b) -> Long.compare(amount(b), amount(a)));
          note(
              out,
              result.size() + " 笔   收 " + yuan(sum(result, 1)) + "   支 " + yuan(sum(result, -1)));
          searchPage(out, result, 0);
        };
    click(submit, query);
    q.setImeOptions(EditorInfo.IME_ACTION_SEARCH | EditorInfo.IME_FLAG_NO_EXTRACT_UI);
    q.setOnEditorActionListener(
        (v, action, e) -> {
          if (action != EditorInfo.IME_ACTION_SEARCH) return false;
          if (!busy) runSafe(query);
          return true;
        });
    query.run();
  }

  void remoteSearch(LinearLayout out, List<JSONObject> result, String params, int page) {
    task(
        "查询全部月份",
        () -> api.api("transactions?" + params + "&page_size=60&page=" + page, null),
        resp -> {
          JSONObject totals = resp.optJSONObject("sum");
          selection.clear();
          out.removeAllViews();
          result.clear();
          result.addAll(list(resp, "transactions"));
          int pages = Math.max(1, resp.optInt("pages"));
          note(
              out,
              "共 "
                  + n(resp, "total")
                  + " 笔   收 "
                  + yuan(n(totals, "income"))
                  + "   支 "
                  + yuan(n(totals, "expense")));
          if (pages > 1) {
            LinearLayout nav = row(out);
            if (page > 1)
              grow(secondary(nav, "上一页", () -> remoteSearch(out, result, params, page - 1)));
            grow(text(nav, page + " / " + pages, 13, ink, true)).setGravity(CENTER);
            if (page < pages)
              grow(secondary(nav, "下一页", () -> remoteSearch(out, result, params, page + 1)));
            note(out, "批量操作仅适用于本页已勾选的流水。");
          }
          searchPage(out, result, 0);
          sheetScroll.scrollTo(0, 0);
        });
  }

  void searchPage(LinearLayout out, List<JSONObject> result, int start) {
    int end = Math.min(result.size(), start + 60);
    for (int i = start; i < end; i++) {
      JSONObject t = result.get(i);
      LinearLayout r = row(out);
      if (!readOnly()) {
        CheckBox cb = addView(r, new CheckBox(this), 40, 48);
        cb.setButtonTintList(ColorStateList.valueOf(green));
        cb.setContentDescription("选择" + title(t));
        cb.setOnCheckedChangeListener(
            (v, b) -> {
              if (b) selection.add(id(t));
              else selection.remove(id(t));
            });
      }
      grow(
          option(
              r,
              txArt(t),
              title(t),
              s(t, "txn_date") + "  ·  " + LABELS[kind(t)] + " " + yuan(amount(t)),
              () -> detail(t)));
    }
    if (end < result.size()) {
      TextView m = secondary(out, "更多结果", () -> {});
      click(
          m,
          () -> {
            out.removeView(m);
            searchPage(out, result, end);
          });
    }
  }

  JSONArray ids(List<JSONObject> rows) {
    JSONArray a = new JSONArray();
    for (JSONObject t : rows) a.put(id(t));
    return a;
  }

  void bulk(List<JSONObject> results) {
    List<JSONObject> selected = new ArrayList<>();
    for (JSONObject t : results) if (selection.contains(id(t))) selected.add(t);
    if (selected.isEmpty()) {
      say("请先勾选要操作的记录");
      return;
    }
    JSONObject req = obj("ids", ids(selected));
    LinearLayout p = panel("已选 " + selected.size() + " 笔");
    EditText label = field(p, "输入新标签", "");
    primary(
        p,
        "添加标签",
        () -> {
          String tag = must(label);
          put(req, "tag", tag);
          commit(
              "transactions/bulk-tag",
              req,
              b -> {
                if (list(b, "tags").stream().noneMatch(t -> name(t).equals(tag)))
                  add(b, "tags", obj("name", tag));
                for (JSONObject t : selected)
                  put(get(b, "transactions", id(t)), "tags", (s(t, "tags") + " " + tag).trim());
              },
              null);
        });
    secondary(
        p,
        "修改分类",
        () ->
            chooseRow(
                "categories",
                "分类",
                c -> {
                  put(req, "category_id", id(c));
                  commit(
                      "transactions/bulk-category",
                      req,
                      b -> {
                        for (JSONObject x : selected) {
                          JSONObject t = get(b, "transactions", id(x));
                          put(t, "category_id", id(c));
                          put(t, "category", name(c));
                        }
                      },
                      null);
                }));
    secondary(p, "报销入账", () -> reimburse(selected));
    secondary(
        p,
        "移到回收站",
        () ->
            prompt(
                "批量删除",
                "确认移到回收站？",
                "移入",
                () ->
                    commit(
                        "transactions/bulk-delete",
                        req,
                        b -> {
                          for (JSONObject x : selected)
                            put(get(b, "transactions", id(x)), "deleted", true);
                          rebuildLoans(b);
                        },
                        null)));
  }

  void reimburse(List<JSONObject> rows) {
    List<JSONObject> selected = new ArrayList<>();
    for (JSONObject t : rows)
      if (yes(t, "is_reimbursable") && s(t, "reimbursed_at").isEmpty() && direction(kind(t)) < 0)
        selected.add(t);
    if (selected.isEmpty()) {
      say("没有未报销的支出");
      return;
    }
    chooseRow(
        "accounts",
        "选择报销入账账户",
        a ->
            commit(
                "transactions/bulk-reimburse",
                obj("ids", ids(selected), "account_id", id(a)),
                b -> {
                  long total = 0;
                  for (JSONObject t : selected) {
                    put(get(b, "transactions", id(t)), "reimbursed_at", today());
                    total += amount(t);
                  }
                  add(
                      b,
                      "transactions",
                      obj(
                          "type",
                          "reimburse",
                          "account_id",
                          id(a),
                          "amount_cents",
                          total,
                          "txn_date",
                          today(),
                          "time",
                          now(),
                          "note",
                          "报销入账",
                          "reimburses",
                          ids(selected)));
                },
                () -> say("已完成报销")));
  }

  void rangeForm() {
    LinearLayout p = panel("区间报表");
    LocalDate[] range = {month.atDay(1), month.atEndOfMonth()};
    TextView from = secondary(p, "从  " + range[0], () -> {}),
        end = secondary(p, "到  " + range[1], () -> {});
    Runnable labels =
        () -> {
          from.setText("从  " + range[0]);
          end.setText("到  " + range[1]);
        };
    click(
        from,
        () ->
            datePicker(
                range[0].toString(),
                s -> {
                  range[0] = LocalDate.parse(s);
                  labels.run();
                }));
    click(
        end,
        () ->
            datePicker(
                range[1].toString(),
                s -> {
                  range[1] = LocalDate.parse(s);
                  labels.run();
                }));
    LinearLayout quick = row(p);
    String[] options = {"整月", "季度", "全年"};
    for (int i = 0; i < options.length; i++) {
      int months = new int[] {1, 3, 12}[i];
      if (i > 0) space(quick, 7);
      grow(
          chip(
              quick,
              options[i],
              false,
              () -> {
                YearMonth first = month.minusMonths((month.getMonthValue() - 1) % months);
                range[0] = first.atDay(1);
                range[1] = first.plusMonths(months - 1).atEndOfMonth();
                labels.run();
              }));
    }
    note(p, "选择起止日期，可按月份、星期、成员及分类查看明细。");
    primary(
        p,
        "生成报表",
        () -> {
          if (offline) {
            say("需要重新连接服务端");
            return;
          }
          LocalDate a = range[0], b = range[1];
          if (a.isAfter(b)) {
            say("结束日期不能早于开始日期");
            return;
          }
          task("汇总账单", () -> buildRange(a, b), data -> rangeReport(a, b, data, 0));
        });
  }

  JSONObject buildRange(LocalDate a, LocalDate b) throws Exception {
    JSONObject data =
        obj(
            "accounts",
            book.optJSONArray("accounts"),
            "categories",
            book.optJSONArray("categories"));
    if (remote()) {
      api.fetchRows(data, a, b);
      put(
          data,
          "prior",
          api.api("summary?from=" + a.minusYears(1) + "&to=" + b.minusYears(1), null));
    } else {
      List<JSONObject> prior = new ArrayList<>();
      put(data, "transactions", new JSONArray());
      String start = a.toString(),
          end = b.toString(),
          previous = a.minusYears(1).toString(),
          last = b.minusYears(1).toString();
      for (JSONObject t : transactions(book, "", false)) {
        String d = s(t, "txn_date");
        if (d.compareTo(start) >= 0 && d.compareTo(end) <= 0) add(data, "transactions", t);
        if (d.compareTo(previous) >= 0 && d.compareTo(last) <= 0) prior.add(t);
      }
      put(data, "prior", obj("income", sum(prior, 1), "expense", sum(prior, -1)));
    }
    return data;
  }

  void rangeReport(LocalDate a, LocalDate b, JSONObject data, int mode) {
    LinearLayout p = panel("区间报表");
    List<JSONObject> all = list(data, "transactions");
    note(p, a + " 至 " + b + "   ·   " + all.size() + " 笔");
    LinearLayout totals = row(p);
    long income = sum(all, 1), expense = sum(all, -1);
    metric(totals, "收入", income);
    metric(totals, "支出", expense);
    metric(totals, "结余", income - expense);
    JSONObject prev = data.optJSONObject("prior");
    note(p, "去年同期   收 " + yuan(n(prev, "income")) + "    支 " + yuan(n(prev, "expense")));
    segment(p, new String[] {"月份", "星期", "成员", "分类"}, mode, k -> rangeReport(a, b, data, k));
    Map<String, List<JSONObject>> groups = new TreeMap<>();
    for (JSONObject t : all) {
      String date = s(t, "txn_date");
      String key =
          mode == 0
              ? date.substring(0, 7)
              : mode == 1
                  ? "" + LocalDate.parse(date).getDayOfWeek().getValue()
                  : mode == 2
                      ? first(s(t, "member"), s(profile, "user"), "未指定")
                      : first(
                          name(get(book, "categories", s(t, "category_id"))),
                          s(t, "category"),
                          "未分类");
      groups.computeIfAbsent(key, k -> new ArrayList<>()).add(t);
    }
    for (Map.Entry<String, List<JSONObject>> item : groups.entrySet()) {
      String label =
          mode == 1 ? "星期" + "一二三四五六日".charAt(Integer.parseInt(item.getKey()) - 1) : item.getKey();
      List<JSONObject> rows = item.getValue();
      option(
          p,
          mode == 2 ? "mine" : mode == 3 ? "dash" : "calendar",
          label + "  ·  " + rows.size() + " 笔",
          "收 " + yuan(sum(rows, 1)) + "    支 " + yuan(sum(rows, -1)),
          () -> group(panel(label), rows, 0));
      bar(p, sum(rows, -1), expense, green);
    }
    if (!all.isEmpty())
      secondary(
          p,
          "导出本期 CSV",
          () ->
              prompt(
                  "导出明文 CSV",
                  "文件含商家、备注与金额，请妥善保存。",
                  "导出",
                  () -> export("HomeLedger-" + a + "-" + b + ".csv", Csv.encode(data, ""))));
    secondary(p, "更改日期范围", this::rangeForm);
  }

  void insights() {
    segment(
        body,
        new String[] {"支出", "收入", "对比", "净资产"},
        report,
        i -> {
          report = i;
          render();
        });
    List<JSONObject> rows = transactions(book, month.toString(), false);
    space(body, 8);
    LinearLayout totals = card(body);
    LinearLayout sum = row(totals);
    long income = sum(rows, 1), expense = sum(rows, -1);
    metric(sum, "支出", expense);
    metric(sum, "收入", income);
    metric(sum, "结余", income - expense);
    if (report == 2) {
      List<JSONObject> prev = transactions(book, month.minusMonths(1).toString(), false);
      LinearLayout p = card(body);
      heading(p, "与上个月对比");
      for (int i : new int[] {-1, 1}) {
        long a = sum(prev, i), b = sum(rows, i);
        space(p, 8);
        text(p, (i < 0 ? "支出" : "收入") + "变化   " + yuan(b - a), 16, ink, true);
        note(p, "上月  " + yuan(a));
        bar(p, a, Math.max(a, b), 0xffdf9548);
        note(p, "本月  " + yuan(b));
        bar(p, b, Math.max(a, b), green);
      }
      return;
    }
    if (report == 3) {
      accountSummary(body);
      return;
    }
    int dir = report == 0 ? -1 : 1;
    LinearLayout p = card(body);
    LinearLayout top = row(p);
    TextView label = fit(grow(text(top, "", 16, ink, true)), 11, 16);
    link(
        top,
        "查看明细  ›",
        () -> {
          LinearLayout q = panel(point.toString());
          List<JSONObject> data = transactions(book, point.toString(), false);
          data.removeIf(x -> direction(kind(x)) != dir);
          group(q, data, 0);
        });
    TextView value = fit(text(p, "", 25, ink, true), 12, 25);
    value.setMaxHeight(dp(36));
    int first = weekFirst();
    long[] values = new long[7];
    for (JSONObject r : rows) {
      int i = LocalDate.parse(s(r, "txn_date")).getDayOfMonth() - first;
      if (i >= 0 && i < 7 && direction(kind(r)) == dir) values[i] += amount(r);
    }
    LinearLayout labels = box(true);
    class Trend extends View {
      final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
      int chosen = point.getDayOfMonth() - first;
      final Drawable cat = getDrawable(R.drawable.mine);

      Trend() {
        super(Main.this);
      }

      void select(int index) {
        if (chosen == index && label.length() > 0) return;
        chosen = index;
        point = month.atDay(first + index);
        label.setText(
            point.getMonthValue() + " 月 " + point.getDayOfMonth() + " 日" + (dir < 0 ? "支出" : "收入"));
        value.setText(yuan(values[index]));
        for (int i = 0; i < 7; i++) {
          TextView t = (TextView) labels.getChildAt(i);
          t.setBackground(bg(i == chosen ? YELLOW : 0, 13, 0));
          t.setTextColor(i == chosen ? COCOA : muted);
        }
        invalidate();
        pulse(value);
      }

      float startX, startY;
      boolean dragging, vertical;

      @Override
      public boolean onTouchEvent(MotionEvent event) {
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_CANCEL) return true;
        if (action == MotionEvent.ACTION_DOWN) {
          startX = event.getX();
          startY = event.getY();
          dragging = vertical = false;
          return true;
        }
        float dx = Math.abs(event.getX() - startX), dy = Math.abs(event.getY() - startY);
        if (!dragging && !vertical && Math.max(dx, dy) > dp(7)) {
          dragging = dx > dy;
          vertical = !dragging;
          if (dragging) getParent().requestDisallowInterceptTouchEvent(true);
        }
        if (!vertical && (dragging || action == MotionEvent.ACTION_UP))
          select(Math.max(0, Math.min(6, (int) (event.getX() * 7 / Math.max(1, getWidth())))));
        return true;
      }

      @Override
      protected void onDraw(Canvas c) {
        float dx = getWidth() / 7f;
        long peak = 1;
        for (long a : values) peak = Math.max(peak, a);
        float[] y = new float[7];
        Path path = new Path();
        for (int j = 0; j < 7; j++) {
          float x = dx * (j + .5f);
          y[j] = getHeight() - dp(13) - (getHeight() - dp(58)) * values[j] / peak;
          if (j == 0) path.moveTo(x, y[j]);
          else path.cubicTo(x - dx / 2, y[j - 1], x - dx / 2, y[j], x, y[j]);
        }
        paint.setColor(green);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(dp(2.6f));
        c.drawPath(path, paint);
        path.lineTo(6.5f * dx, getHeight());
        path.lineTo(.5f * dx, getHeight());
        path.close();
        paint.setStyle(Paint.Style.FILL);
        paint.setShader(
            new LinearGradient(
                0, 0, 0, getHeight(), 0x705fcea8, 0x005fcea8, Shader.TileMode.CLAMP));
        c.drawPath(path, paint);
        paint.setShader(null);
        for (int i = 0; i < 7; i++) {
          float x = (i + .5f) * dx;
          paint.setColor(green);
          c.drawCircle(x, y[i], dp(chosen == i ? 6 : 5), paint);
          if (i != chosen) {
            paint.setColor(paper);
            c.drawCircle(x, y[i], dp(3), paint);
          }
        }
        int x = (int) ((chosen + .5f) * dx), cy = (int) y[chosen];
        cat.setBounds(x - dp(14), cy - dp(35), x + dp(14), cy - dp(7));
        cat.draw(c);
      }
    }
    Trend plot = addView(p, new Trend(), FULL, compact() ? 110 : 147);
    addView(p, labels, FULL, WRAP);
    for (int i = 0; i < 7; i++) {
      int j = i;
      TextView d = grow(chip(labels, (first + i) + "日", false, () -> plot.select(j)));
      pad(d, 1, 5);
      fit(d, 10, 13);
    }
    plot.select(point.getDayOfMonth() - first);
    if (animated()) {
      plot.setPivotY(dp(compact() ? 105 : 142));
      plot.setScaleY(.22f);
      plot.animate()
          .scaleY(1)
          .setDuration(480)
          .setInterpolator(new OvershootInterpolator(.5f))
          .start();
    }
    LinearLayout parts = card(body);
    heading(parts, dir < 0 ? "支出构成" : "收入构成");
    Map<String, List<JSONObject>> groups = new LinkedHashMap<>();
    for (JSONObject t : rows)
      if (direction(kind(t)) == dir)
        groups.computeIfAbsent(s(t, "category_id"), x -> new ArrayList<>()).add(t);
    List<String> keys = new ArrayList<>(groups.keySet());
    keys.sort((a, b) -> Long.compare(sum(groups.get(b), dir), sum(groups.get(a), dir)));
    final long total = dir < 0 ? expense : income;
    if (total == 0) {
      note(parts, "这月暂无记录");
      return;
    }
    int[] colors = {0xff47b99a, 0xffffae61, 0xff987bd7, 0xffff8282, 0xff86c7e9, 0xffffcf54};
    LinearLayout ring = row(parts);
    space(parts, 10);
    addView(
        ring,
        new View(this) {
          protected void onDraw(Canvas c) {
            Paint paint = new Paint(1);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(dp(14));
            float start = -90;
            int i = 0;
            for (String key : keys) {
              float arc = sum(groups.get(key), dir) * 360f / total;
              paint.setColor(colors[i++ % colors.length]);
              c.drawArc(
                  dp(9), dp(9), getWidth() - dp(9), getHeight() - dp(9), start, arc, false, paint);
              start += arc;
            }
            paint.setColor(ink);
            paint.setTextSize(dp(17));
            paint.setTextAlign(Paint.Align.CENTER);
            paint.setStyle(Paint.Style.FILL);
            paint.setFakeBoldText(true);
            c.drawText(
                String.format(
                    Locale.US, "%.1f%%", sum(groups.get(keys.get(0)), dir) * 100.0 / total),
                getWidth() / 2f,
                getHeight() / 2f + dp(6),
                paint);
          }
        },
        108,
        108);
    space(ring, 16);
    LinearLayout legend = grow(col(ring));
    for (int j = 0; j < keys.size(); j++) {
      String key = keys.get(j);
      JSONObject cat = get(book, "categories", key);
      String name = first(name(cat), "未分类");
      List<JSONObject> tx = groups.get(key);
      Runnable open = () -> group(panel(name), tx, 0);
      long amount = sum(tx, dir);
      if (j < 4) {
        LinearLayout r = row(legend);
        addView(r, new View(this), 9, 9).setBackground(bg(colors[j], 5, 0));
        space(r, 6);
        grow(lineText(text(r, name, 13, ink, false)));
        pad(r, 0, 4);
        text(r, String.format(Locale.US, "%.1f%%", 100.0 * amount / total), 12, ink, true);
        click(r, open);
      }
      option(parts, Ledger.icon(cat), name, yuan(amount), open);
    }
  }

  void grid(LinearLayout p, String[] art, String[] labels, Runnable... actions) {
    LinearLayout r = null;
    for (int i = 0; i < art.length; i++) {
      if (i % 4 == 0) r = row(p);
      LinearLayout c = grow(addView(r, box(false), 0, 76));
      c.setGravity(CENTER);
      icon(c, art[i], 37);
      space(c, 5);
      fit(text(c, labels[i], cell(12), ink, true), 10, cell(12));
      click(c, actions[i]);
    }
  }

  void wallet() {
    long assets = 0, debt = 0, netValue = 0;
    for (JSONObject a : list(book, "accounts")) {
      if (yes(a, "is_archived")) continue;
      long n = n(a, "balance_cents");
      if (!a.has("include_in_net") || yes(a, "include_in_net")) netValue += n;
      if (n >= 0) assets += n;
      else debt -= n;
    }
    FrameLayout hero = addView(body, new FrameLayout(this), FULL, 141);
    hero.setBackground(bg(dusk ? butter : 0xffa4ead0, 22, 0));
    pin(hero, image("kitty"), Math.min(124, (int) (width() * .285f)), 100, BOTTOM | RIGHT, 8, 1);
    LinearLayout data = pin(hero, box(false), FULL, FULL, TOP, 0, 0);
    ((FrameLayout.LayoutParams) data.getLayoutParams()).rightMargin =
        dp(Math.min(124, (int) (width() * .285f)) + 6);
    pad(data, 13, 4, 4, 4);
    LinearLayout l = row(data);
    text(l, "当前净资产", 14, ink, true);
    tool(l, mask ? "i_hide" : "i_eye", "隐藏金额", this::privacy);
    TextView total = text(data, yuan(remote() ? n(book, "net") : netValue), 30, ink, true);
    fit(total, 11, 30);
    total.setMaxHeight(dp(39));
    total.setMinHeight(dp(36));
    space(data, 3);
    LinearLayout r = row(data);
    metric(r, "总资产", assets);
    metric(r, "总负债", debt);
    space(body, 12);
    grid(
        card(body),
        new String[] {"goal", "calendar", "clock", "swap"},
        new String[] {"预算管理", "订阅扣费", "周期账单", "借贷台账"},
        () -> plans("budgets"),
        () -> plans("subscriptions"),
        () -> plans("rules"),
        () -> plans("debts"));
    LinearLayout goals = card(body);
    LinearLayout title = row(goals);
    grow(heading(title, "储蓄目标"));
    link(title, "管理  ›", () -> plans("goals"));
    List<JSONObject> items = list(book, "goals");
    if (items.isEmpty()) note(goals, "为下一次旅行定个目标。");
    else {
      JSONObject g = items.get(0);
      note(goals, name(g) + "   " + yuan(n(g, "saved_cents")) + " / " + yuan(n(g, "target_cents")));
      bar(goals, n(g, "saved_cents"), n(g, "target_cents"), green);
      click(goals, () -> planDetail("goals", g));
    }
    accountSummary(body);
  }

  void accountSummary(LinearLayout p) {
    LinearLayout card = card(p);
    LinearLayout title = row(card);
    grow(heading(title, "我的账户"));
    if (!readOnly()) link(title, "＋ 添加", () -> accountForm(null));
    int i = 0;
    for (JSONObject a : list(book, "accounts")) {
      LinearLayout r = row(card);
      pad(r, 0, 10);
      icon(r, new String[] {"wallet", "server", "coin", "bag"}[i++ % 4], 33);
      space(r, 8);
      grow(lineText(text(r, name(a) + (yes(a, "is_archived") ? " (归档)" : ""), 14, ink, true)));
      TextView bal = fit(text(r, yuan(n(a, "balance_cents")), 16, ink, true), 10, 16);
      bal.setMaxWidth(dp((int) (width() * .43f)));
      icon(r, "i_right", 17);
      click(
          r,
          () -> {
            LinearLayout c = panel(name(a));
            heading(c, yuan(n(a, "balance_cents")));
            if (n(a, "credit_limit") > 0) note(c, "信用额度 " + yuan(n(a, "credit_limit")));
            if (n(a, "bill_day") > 0 || n(a, "due_day") > 0)
              note(
                  c,
                  "账单日 " + first(s(a, "bill_day"), "—") + "    还款日 " + first(s(a, "due_day"), "—"));
            if (!readOnly()) {
              secondary(c, "编辑账户与调整余额", () -> accountForm(a));
              secondary(
                  c,
                  yes(a, "is_archived") ? "恢复账户" : "归档账户",
                  () ->
                      commit(
                          "accounts/" + id(a) + "/archive",
                          obj(),
                          b ->
                              put(get(b, "accounts", id(a)), "is_archived", !yes(a, "is_archived")),
                          null));
            }
            List<JSONObject> tx = transactions(book, month.toString(), false);
            tx.removeIf(
                t -> !s(t, "account_id").equals(id(a)) && !s(t, "to_account_id").equals(id(a)));
            group(c, tx, 0);
          });
    }
    if (remote() && !readOnly()) {
      if (api.session == null) secondary(card, "在网页端恢复归档账户", () -> external("/accounts"));
      else
        secondary(
            card,
            "查看已归档账户",
            () -> task("读取归档账户", () -> api.page("/accounts"), this::archivedAccounts));
    }
  }

  void archivedAccounts(String html) {
    LinearLayout c = panel("已归档账户");
    Matcher m =
        Pattern.compile(
                "<span class=\"chip\">([^<]+)\\s*<form method=\"post\""
                    + " action=\"/accounts/([0-9]+)/archive\"[^>]*>[^<]*<input[^>]*>\\s*<button[^>]*>恢复</button>")
            .matcher(html);
    int count = 0;
    while (m.find()) {
      String label = Html.fromHtml(m.group(1), Html.FROM_HTML_MODE_COMPACT).toString().trim(),
          accountId = m.group(2);
      count++;
      option(
          c,
          "wallet",
          label,
          "恢复账户",
          () ->
              prompt(
                  "恢复账户",
                  label,
                  "恢复",
                  () ->
                      task(
                          "核对归档状态",
                          () -> api.api("accounts", null),
                          current -> {
                            if (get(current, "accounts", accountId) != null) {
                              refresh(true, null);
                              return;
                            }
                            commit("accounts/" + accountId + "/archive", obj(), b -> {}, null);
                          })));
    }
    if (count == 0) note(c, "未读取到可恢复的账户。");
    secondary(c, "打开网页账户管理", () -> external("/accounts"));
  }

  void accountForm(JSONObject a) {
    LinearLayout c = panel(a == null ? "添加账户" : "编辑账户");
    EditText title = field(c, "账户名称", name(a));
    note(c, "初始余额");
    EditText initial = number(c, "初始余额", price(n(a, "initial_cents")));
    String[] type = {first(s(a, "type"), "debit")};
    String[]
        keys =
            {
              "cash",
              "debit",
              "credit",
              "virtual",
              "prepaid",
              "investment",
              "other",
              "receivable",
              "payable",
              "loan"
            },
        names = {"现金", "储蓄卡", "信用卡", "虚拟账户", "储值卡", "投资账户", "其他", "应收", "应付", "贷款"};
    TextView kind = secondary(c, names[index(keys, type[0])] + "  ▾", () -> {});
    click(
        kind,
        () ->
            choose(
                "账户类型",
                names,
                i -> {
                  type[0] = keys[i];
                  kind.setText(names[i]);
                }));
    LinearLayout more = fold(c, "信用额度、账单日与备注");
    EditText
        limit = number(more, "额度（元）", n(a, "credit_limit") == 0 ? "" : price(n(a, "credit_limit"))),
        bill = number(more, "账单日（1–31）", s(a, "bill_day")),
        dueDay = number(more, "还款日（1–31）", s(a, "due_day"));
    EditText description = field(more, remote() ? "新备注（留空保留）" : "备注", s(a, "note"));
    CheckBox net =
        check(more, "计入净资产", a == null || !a.has("include_in_net") || yes(a, "include_in_net"));
    if (remote() && a != null) net.setVisibility(View.GONE);
    primary(
        c,
        "保存账户",
        () -> {
          String t = must(title);
          JSONObject data = a == null ? obj() : copy(a);
          put(data, "name", t);
          put(data, "type", type[0]);
          put(data, "initial_cents", cents(must(initial)));
          if (a == null) put(data, "currency", "CNY");
          if (!str(limit).isEmpty() && cents(str(limit)) < 0)
            throw new IllegalArgumentException("额度不能为负");
          if (!remote() || a == null) put(data, "include_in_net", net.isChecked());
          if (!remote() || !str(description).isEmpty()) put(data, "note", str(description));
          put(
              data,
              "credit_limit",
              remote() ? str(limit) : str(limit).isEmpty() ? 0 : cents(str(limit)));
          put(data, "bill_day", str(bill).isEmpty() ? "" : bounded(bill, 1, 31));
          put(data, "due_day", str(dueDay).isEmpty() ? "" : bounded(dueDay, 1, 31));
          for (JSONObject other : list(book, "accounts"))
            if (!id(other).equals(id(a)) && name(other).equals(t))
              throw new IllegalArgumentException("已有同名账户");
          commit(
              "accounts" + (a == null ? "" : "/" + id(a)),
              data,
              b -> upsert(b, "accounts", data),
              null);
        });
    if (a != null) {
      secondary(
          more,
          "删除未使用的账户",
          () ->
              prompt(
                  "删除账户",
                  name(a) + " 将被移除。有记录的账户建议归档。",
                  "确认删除",
                  () ->
                      commit(
                          "accounts/" + id(a) + "/delete",
                          obj(),
                          b -> {
                            for (String key :
                                new String[] {
                                  "transactions", "subscriptions", "rules", "budgets", "goals"
                                })
                              for (JSONObject t : list(b, key))
                                if (id(a).equals(s(t, "account_id"))
                                    || id(a).equals(s(t, "to_account_id")))
                                  throw new IOException("此账户仍有关联记录，请改用归档");
                            remove(b, "accounts", id(a));
                          },
                          null)));
      space(c, 14);
      heading(c, "按实际余额校准");
      EditText amount = number(c, "当前实际余额", price(n(a, "balance_cents")));
      secondary(
          c,
          "生成余额调整记录",
          () -> {
            long value = cents(must(amount)), diff = value - n(a, "balance_cents");
            if (diff == 0) {
              say("余额未变动");
              return;
            }
            commit(
                "accounts/" + id(a) + "/adjust",
                obj("actual_cents", value),
                b ->
                    add(
                        b,
                        "transactions",
                        obj(
                            "account_id",
                            id(a),
                            "amount_cents",
                            diff,
                            "type",
                            "adjust",
                            "note",
                            "余额调整",
                            "txn_date",
                            today(),
                            "time",
                            now())),
                null);
          });
    }
  }

  int bounded(EditText field, int lo, int hi) {
    try {
      int val = Integer.parseInt(str(field));
      if (val >= lo && val <= hi) return val;
    } catch (NumberFormatException ignored) {
    }
    throw new IllegalArgumentException(field.getHint() + " 请输入 " + lo + "–" + hi);
  }

  LinearLayout fold(LinearLayout parent, String title) {
    TextView show = secondary(parent, title + "  ▾", () -> {});
    LinearLayout p = col(parent);
    p.setVisibility(View.GONE);
    click(
        show,
        () -> {
          boolean open = p.getVisibility() == View.GONE;
          p.setVisibility(open ? View.VISIBLE : View.GONE);
          show.setText(title + (open ? "  ▴" : "  ▾"));
        });
    return p;
  }

  String planName(String t) {
    return t.equals("rules")
        ? "周期账单"
        : t.equals("budgets")
            ? "预算"
            : t.equals("subscriptions") ? "订阅" : t.equals("debts") ? "借贷" : "储蓄目标";
  }

  String route(String t) {
    return t.equals("rules") ? "recurring" : t;
  }

  long budgetUsed(JSONObject plan) {
    if (remote()) return n(plan, "used");
    LocalDate today = LocalDate.now();
    YearMonth current = YearMonth.now();
    String from = current.atDay(1).toString(), to = current.atEndOfMonth().toString();
    switch (s(plan, "period")) {
      case "weekly":
        LocalDate mon = today.minusDays(today.getDayOfWeek().getValue() - 1);
        from = mon.toString();
        to = mon.plusDays(6).toString();
        break;
      case "yearly":
        from = today.getYear() + "-01-01";
        to = today.getYear() + "-12-31";
        break;
      case "custom":
        from = s(plan, "start_date");
        to = s(plan, "end_date");
        break;
    }
    long total = 0;
    boolean income = "income".equals(s(plan, "trigger_type"));
    for (JSONObject r : list(book, "transactions")) {
      String date = s(r, "txn_date");
      if (yes(r, "deleted")
          || date.compareTo(from) < 0
          || date.compareTo(to) > 0
          || (income ? kind(r) != 1 : direction(kind(r)) != -1)) continue;
      String key = s(plan, "scope") + "_id";
      if (!s(plan, "scope").equals("overall")
          && !s(plan, key).equals(s(r, key))
          && !(key.equals("category_id")
              && s(plan, key).equals(s(get(book, "categories", s(r, key)), "parent_id")))) continue;
      total += amount(r);
    }
    return total;
  }

  String planDesc(String t, JSONObject item) {
    switch (t) {
      case "goals":
        return yuan(n(item, "saved_cents")) + " / " + yuan(n(item, "target_cents"));
      case "debts":
        return (s(item, "direction").equals("receivable") ? "应收 " : "应还 ")
            + yuan(n(item, "balance_cents"))
            + "  "
            + s(item, "due_date");
      case "budgets":
        return (yes(item, "is_active") ? "已用 " : "暂停 ")
            + yuan(budgetUsed(item))
            + " / "
            + yuan(n(item, "amount_cents"));
      default:
        long amount = n(item, "amount_cents");
        for (JSONObject r : list(item, "items")) amount += n(r, "amount_cents");
        return yuan(amount)
            + " · "
            + (activePlan(t, item)
                ? first(s(item, "next_charge_at"), s(item, "next_run_at"))
                : "已暂停");
    }
  }

  boolean activePlan(String t, JSONObject r) {
    return t.equals("subscriptions") ? s(r, "status").matches("active|trial") : yes(r, "is_active");
  }

  void plans(String table) {
    LinearLayout c = panel(planName(table));
    if (!readOnly()) primary(c, "＋ 新增" + planName(table), () -> planForm(table, null));
    List<JSONObject> rows = list(book, table);
    if (rows.isEmpty()) note(c, "还没有" + planName(table) + "。");
    for (JSONObject plan : rows)
      option(
          c,
          table.equals("goals") ? "goal" : table.equals("debts") ? "swap" : "calendar",
          first(name(plan), s(plan, "counterparty")),
          planDesc(table, plan),
          () -> planDetail(table, plan));
  }

  void planForm(String t, JSONObject original) {
    boolean goal = t.equals("goals"),
        debt = t.equals("debts"),
        budget = t.equals("budgets"),
        sub = t.equals("subscriptions"),
        rule = t.equals("rules");
    LinearLayout c = panel((original == null ? "添加" : "编辑") + planName(t));
    JSONObject draft =
        original == null
            ? obj(
                "currency",
                "CNY",
                "status",
                "active",
                "scope",
                "overall",
                "direction",
                "receivable",
                "cycle",
                "monthly",
                "frequency",
                "monthly",
                "is_active",
                true,
                "auto_renew",
                true,
                "auto_post",
                true,
                "type",
                "expense")
            : copy(original);
    if (sub) draft.remove("frequency");
    if (rule) draft.remove("cycle");
    EditText title =
        field(c, debt ? "对方姓名" : "名称", first(name(original), s(original, "counterparty")));
    EditText amount =
        number(c, goal ? "目标金额" : "金额", original != null ? price(n(original, "amount_cents")) : "");
    if (budget) {
      String[] scopes = {"overall", "account", "category"}, names = {"总预算", "账户预算", "分类预算"};
      TextView scope = secondary(c, names[index(scopes, s(draft, "scope"))] + "  ▾", () -> {});
      click(
          scope,
          () ->
              choose(
                  "预算范围",
                  names,
                  i -> {
                    if (i == 0) {
                      put(draft, "scope", scopes[i]);
                      scope.setText(names[i]);
                    } else
                      chooseRow(
                          i == 1 ? "accounts" : "categories",
                          names[i],
                          a -> {
                            put(draft, "scope", scopes[i]);
                            put(draft, scopes[i] + "_id", id(a));
                            scope.setText(names[i] + " · " + name(a));
                          });
                  }));
    }
    if (!budget) {
      List<JSONObject> acc = list(book, "accounts");
      acc.removeIf(a -> yes(a, "is_archived"));
      if (!goal && s(draft, "account_id").isEmpty() && !acc.isEmpty())
        put(draft, "account_id", id(acc.get(0)));
      TextView pay =
          secondary(
              c,
              "关联账户 · " + first(name(get(book, "accounts", s(draft, "account_id"))), "可选") + " ▾",
              () -> {});
      click(
          pay,
          () ->
              chooseRow(
                  "accounts",
                  "账户",
                  a -> {
                    put(draft, "account_id", id(a));
                    pay.setText(name(a));
                  }));
    }
    if (debt) {
      TextView mode = secondary(c, "借出 ▾", () -> {});
      click(
          mode,
          () ->
              choose(
                  "类型",
                  new String[] {"借出", "借入"},
                  i -> {
                    put(draft, "direction", i == 0 ? "receivable" : "payable");
                    mode.setText(i == 0 ? "借出" : "借入");
                  }));
      put(draft, "create_txn", true);
    }
    if (sub || rule) {
      String key = sub ? "cycle" : "frequency";
      String[] cycles =
          sub
              ? new String[] {"monthly", "weekly", "quarterly", "half_yearly", "yearly"}
              : new String[] {"monthly", "weekly", "daily", "yearly"};
      String[] labels =
          sub
              ? new String[] {"每月", "每周", "每季度", "每半年", "每年"}
              : new String[] {"每月", "每周", "每天", "每年"};
      TextView freq = secondary(c, labels[index(cycles, s(draft, key))] + "  ▾", () -> {});
      click(
          freq,
          () ->
              choose(
                  "周期",
                  labels,
                  i -> {
                    freq.setText(labels[i]);
                    put(draft, key, cycles[i]);
                  }));
      if (rule) {
        TextView type =
            secondary(c, (s(draft, "type").equals("income") ? "收入" : "支出") + "  ▾", () -> {});
        click(
            type,
            () ->
                choose(
                    "收支类型",
                    new String[] {"支出", "收入"},
                    i -> {
                      put(draft, "type", TYPES[i]);
                      type.setText(LABELS[i]);
                    }));
      }
      TextView cat = secondary(c, "设置分类  ▾", () -> {});
      click(
          cat,
          () ->
              chooseRow(
                  "categories",
                  "分类",
                  a -> {
                    put(draft, "category_id", id(a));
                    cat.setText(name(a));
                  }));
      note(c, remote() ? "由服务器按计划执行。" : "本机在登录和回到前台时补记已到期项目，暂停后可手动执行。");
    }
    CheckBox auto =
        (sub || rule)
            ? check(c, sub ? "开启自动续费" : "开启自动入账", yes(draft, sub ? "auto_renew" : "auto_post"))
            : null;
    if (!budget) {
      String key =
          goal ? "target_date" : debt ? "due_date" : sub ? "next_charge_at" : "next_run_at";
      if (s(draft, key).isEmpty() && !goal && !debt)
        put(draft, key, LocalDate.now().plusMonths(1).toString());
      TextView date =
          secondary(c, (goal || debt ? "到期日（可选） " : "首次执行日 ") + s(draft, key), () -> {});
      click(
          date,
          () ->
              datePicker(
                  s(draft, key),
                  value -> {
                    date.setText(value);
                    put(draft, key, value);
                    put(draft, "anchor_day", LocalDate.parse(value).getDayOfMonth());
                  }));
    }
    LinearLayout more =
        (budget || sub || rule) ? fold(c, budget ? "周期与预警" : sub ? "试用、提醒与续费间隔" : "执行间隔") : null;
    EditText step =
        (rule || sub)
            ? number(more, "间隔期数", first(s(draft, rule ? "interval_n" : "cycle_n"), "1"))
            : null;
    EditText remind = sub ? number(more, "提前提醒天数", first(s(draft, "reminder_days"), "3")) : null;
    CheckBox trial = sub ? check(more, "首次执行日为试用结束日", "trial".equals(s(draft, "status"))) : null;
    EditText subscriptionPlan = sub ? field(more, "套餐名称", s(draft, "plan")) : null;
    EditText vendor = sub ? field(more, "服务网址", s(draft, "vendor_url")) : null;
    if (budget) {
      String[] periods = {"monthly", "weekly", "yearly", "custom"},
          labels = {"按月", "按周", "按年", "自选日期"};
      TextView period =
          secondary(more, labels[index(periods, s(draft, "period"))] + " ▾", () -> {});
      LinearLayout dates = col(more);
      dates.setVisibility("custom".equals(s(draft, "period")) ? View.VISIBLE : View.GONE);
      click(
          period,
          () ->
              choose(
                  "预算周期",
                  labels,
                  i -> {
                    put(draft, "period", periods[i]);
                    period.setText(labels[i]);
                    dates.setVisibility(i == 3 ? View.VISIBLE : View.GONE);
                  }));
      for (String field : new String[] {"start_date", "end_date"}) {
        String prefix = field.equals("start_date") ? "开始日 " : "结束日 ";
        TextView label = secondary(dates, prefix + s(draft, field), () -> {});
        click(
            label,
            () ->
                datePicker(
                    s(draft, field),
                    v -> {
                      put(draft, field, v);
                      label.setText(prefix + v);
                    }));
      }
    }
    CheckBox income =
        budget ? check(more, "使用收入作为预算指标", "income".equals(s(draft, "trigger_type"))) : null;
    EditText alert = budget ? number(more, "预警百分比", first(s(draft, "alert_pct"), "80")) : null;
    if (more != null) note(more, budget ? "预警按百分比计算。" : "间隔 1 表示每期执行。");
    primary(
        c,
        "保存",
        () -> {
          String label = must(title);
          long v = positive(amount);
          if (step != null)
            put(draft, rule ? "interval_n" : "cycle_n", bounded(step, 1, sub ? 12 : 365));
          if (sub) {
            put(draft, "reminder_days", bounded(remind, 0, 60));
            put(draft, "plan", str(subscriptionPlan));
            put(draft, "vendor_url", str(vendor));
            if (trial.isChecked()) {
              put(draft, "status", "trial");
              put(draft, "trial_ends_on", s(draft, "next_charge_at"));
            } else if (s(draft, "status").equals("trial")) {
              put(draft, "status", "active");
              put(draft, "trial_ends_on", "");
            }
          }
          if (budget) {
            put(draft, "trigger_type", income.isChecked() ? "income" : "expense");
            put(draft, "alert_pct", bounded(alert, 1, 100));
            if ("custom".equals(s(draft, "period"))
                && (s(draft, "start_date").isEmpty()
                    || s(draft, "end_date").compareTo(s(draft, "start_date")) < 0))
              throw new IllegalArgumentException("请检查预算起止日期");
          }
          put(draft, "name", label);
          put(draft, goal ? "target_cents" : "amount_cents", v);
          if (!budget && !goal && s(draft, "account_id").isEmpty()) {
            say("请选择账户");
            return;
          }
          if (debt) put(draft, "counterparty", label);
          if (auto != null) put(draft, sub ? "auto_renew" : "auto_post", auto.isChecked());
          if (rule)
            put(draft, "day_of_month", LocalDate.parse(s(draft, "next_run_at")).getDayOfMonth());
          commit(
              route(t) + (original == null ? "" : "/" + id(original)),
              draft,
              b -> {
                if (debt) {
                  add(
                      b,
                      "transactions",
                      obj(
                          "type",
                          "receivable".equals(s(draft, "direction")) ? "lend" : "borrow",
                          "txn_date",
                          today(),
                          "time",
                          now(),
                          "merchant",
                          label,
                          "amount_cents",
                          v,
                          "account_id",
                          s(draft, "account_id"),
                          "due_date",
                          s(draft, "due_date")));
                  rebuildLoans(b);
                } else upsert(b, t, draft);
              },
              () -> say("已保存" + planName(t)));
        });
  }

  void planDetail(String t, JSONObject r) {
    LinearLayout c = panel(first(name(r), s(r, "counterparty")));
    note(c, planDesc(t, r));
    if (readOnly()) return;
    String path = route(t) + "/" + id(r);
    if (t.equals("goals") || t.equals("debts")) {
      boolean goal = t.equals("goals");
      if (!goal && n(r, "balance_cents") <= 0) {
        note(c, "已结清");
        return;
      }
      EditText a =
          number(c, goal ? "存入金额，负数为取出" : "还款金额", goal ? "" : price(n(r, "balance_cents")));
      boolean linked = goal && !s(r, "account_id").isEmpty();
      CheckBox record = linked ? check(c, "同时记录关联账户流水", false) : null;
      primary(
          c,
          goal ? "更新储蓄进度" : "登记还款",
          () -> {
            long v = goal ? cents(must(a)) : positive(a);
            if (!goal && v > n(r, "balance_cents") || goal && v + n(r, "saved_cents") < 0)
              throw new IllegalArgumentException("金额超出可操作范围");
            boolean make = linked && record.isChecked();
            if (v == 0) throw new IllegalArgumentException("请输入非零金额");
            commit(
                path + (goal ? "/deposit" : "/settle"),
                obj("amount_cents", v, "account_id", s(r, "account_id"), "create_txn", make),
                b -> {
                  if (goal) {
                    JSONObject item = get(b, t, id(r));
                    put(item, "saved_cents", n(r, "saved_cents") + v);
                    put(
                        item,
                        "status",
                        n(item, "saved_cents") >= n(item, "target_cents") ? "done" : "active");
                    if (make)
                      add(
                          b,
                          "transactions",
                          obj(
                              "type",
                              v > 0 ? "expense" : "income",
                              "note",
                              name(r),
                              "account_id",
                              s(r, "account_id"),
                              "amount_cents",
                              Math.abs(v),
                              "txn_date",
                              today(),
                              "time",
                              now()));
                  } else {
                    add(
                        b,
                        "transactions",
                        obj(
                            "type",
                            s(r, "direction").equals("receivable") ? "repay_receive" : "repay_pay",
                            "merchant",
                            s(r, "counterparty"),
                            "account_id",
                            s(r, "account_id"),
                            "amount_cents",
                            v,
                            "txn_date",
                            today(),
                            "time",
                            now()));
                    rebuildLoans(b);
                  }
                },
                null);
          });
    } else {
      if (!t.equals("rules") || !remote()) secondary(c, "编辑计划", () -> planForm(t, r));
      if (!t.equals("budgets")) {
        primary(
            c,
            "立即执行一次",
            () ->
                prompt(
                    "执行一次",
                    planDesc(t, r),
                    "确认入账",
                    () ->
                        commit(
                            path + (t.equals("rules") ? "/run" : "/charge"),
                            obj(),
                            b -> {
                              JSONObject item = get(b, t, id(r));
                              String
                                  stamp = first(s(item, "next_charge_at"), s(item, "next_run_at")),
                                  tid = "auto-" + id(item) + "-" + stamp;
                              if (get(b, "transactions", tid) != null)
                                throw new IOException("该期已执行");
                              add(
                                  b,
                                  "transactions",
                                  obj(
                                      "id",
                                      tid,
                                      "type",
                                      first(s(r, "type"), "expense"),
                                      "amount_cents",
                                      n(r, "amount_cents"),
                                      "account_id",
                                      s(r, "account_id"),
                                      "category_id",
                                      s(r, "category_id"),
                                      "note",
                                      name(r),
                                      "txn_date",
                                      today(),
                                      "time",
                                      now()));
                              advance(item);
                            },
                            null)));
        if (!remote() || t.equals("subscriptions"))
          secondary(
              c, "跳过一次", () -> commit(path + "/skip", obj(), b -> advance(get(b, t, id(r))), null));
      }
      secondary(
          c,
          activePlan(t, r) ? "暂停" : "启用",
          () ->
              commit(
                  path + "/toggle",
                  obj(),
                  b -> {
                    JSONObject item = get(b, t, id(r));
                    if (t.equals("subscriptions"))
                      put(item, "status", activePlan(t, r) ? "paused" : "active");
                    else put(item, "is_active", !activePlan(t, r));
                  },
                  null));
    }
    if (t.equals("subscriptions") && !s(r, "status").equals("canceled"))
      secondary(
          c,
          "取消订阅",
          () ->
              prompt(
                  "取消订阅",
                  "停止未来扣费并保留历史。",
                  "确认",
                  () ->
                      commit(
                          path + "/cancel",
                          obj(),
                          b -> put(get(b, t, id(r)), "status", "canceled"),
                          null)));
    if (t.equals("debts") && remote() && !s(r, "note").equals("系统自动汇总"))
      secondary(
          c,
          "删除台账",
          () ->
              prompt(
                  "删除台账",
                  "将移除这条手工台账。",
                  "删除",
                  () -> commit(path + "/delete", obj(), b -> {}, null)));
    if (!t.equals("debts"))
      secondary(
          c,
          "删除计划",
          () ->
              prompt(
                  "删除计划",
                  "已入账的记录会保留。",
                  "删除",
                  () -> commit(path + "/delete", obj(), b -> remove(b, t, id(r)), null)));
  }

  boolean session() {
    return remote() && api.session != null;
  }

  boolean siteAdmin() {
    return remote() && yes(book, "site_admin");
  }

  String syncSummary() {
    JSONObject cfg = settings();
    if (cfg == null) return "未配置";
    if (yes(cfg, "keyLost")) return "请重新开启后台同步";
    if (yes(cfg, "background")) {
      String state = vault.queue.status(profile, book);
      if (!state.equals(DavQueue.label("queued"))) return state;
      return yes(cfg, "dirty") ? "后台已开启 · 待上传" : "后台已开启 · " + s(cfg, "last");
    }
    return yes(cfg, "dirty") ? "待同步" : s(cfg, "last");
  }

  void mine() {
    LinearLayout hero = card(body);
    hero.setBackground(bg(butter, 22, 0));
    LinearLayout r = row(hero);
    LinearLayout user = grow(col(r));
    text(user, origin() + (readOnly() ? " · 只读" : " · 可读写"), 12, ink, false);
    space(user, 5);
    lineText(text(user, s(remote() ? book : profile, "user"), 21, ink, true));
    lineText(text(user, name(book) + "  ▾", 14, ink, true));
    addView(r, image("kitty"), 87, 76);
    click(hero, this::books);
    LinearLayout tools = card(body);
    pad(tools, 16, 5);
    option(tools, "book", "账本与成员", "", this::bookHub);
    option(tools, "tag", "分类与标签", "", this::labelsHub);
    option(tools, "arrow", "资料管理", "票据、导入导出与回收站", this::library);
    LinearLayout settings = card(body);
    pad(settings, 16, 5);
    if (!remote()) option(settings, "cloud", "WebDAV 同步", syncSummary(), this::dav);
    else
      option(
          settings,
          "sync",
          "刷新服务端数据",
          offline ? "连接已中断，点击重试" : s(api.creds, "base"),
          () -> refresh(true, () -> say("已刷新")));
    option(settings, "device", "账号与连接", "", this::identity);
    if (siteAdmin()) option(settings, "server", "站点管理", "", this::administration);
    option(settings, "filter", "设置与关于", "", this::preferences);
  }

  void labelsHub() {
    LinearLayout q = panel("分类与标签");
    option(
        q,
        "dash",
        "分类管理",
        list(book, "categories").size() + " 个分类",
        () -> withParent(this::labelsHub, () -> dict("categories")));
    option(
        q,
        "tag",
        "标签管理",
        list(book, "tags").size() + " 个标签",
        () -> withParent(this::labelsHub, () -> dict("tags")));
  }

  void bookHub() {
    LinearLayout p = panel("账本与成员");
    option(p, "book", "账本管理", name(book), () -> withParent(this::bookHub, this::books));
    option(
        p,
        "mine",
        "成员权限",
        remote() ? s(book, "role") : "本机独立使用",
        () -> withParent(this::bookHub, this::members));
    if (session())
      option(p, "plus", "加入共享账本", "填写邀请链接或邀请码", () -> withParent(this::bookHub, this::join));
  }

  void library() {
    LinearLayout p = panel("资料管理");
    option(p, "camera", "票据与附件", "", this::attachments);
    if (!readOnly())
      option(p, "arrow", "导入账单", "", () -> withParent(this::library, this::importMenu));
    option(p, "server", "导出备份", "", () -> withParent(this::library, this::exportMenu));
    option(p, "trash", "回收站", "", () -> withParent(this::library, this::bin));
  }

  void identity() {
    LinearLayout p = panel("账号与连接");
    heading(p, s(remote() ? book : profile, "user"));
    if (session()) {
      option(
          p,
          "mine",
          "个人资料",
          "昵称、头像与邮箱",
          () -> task("读取资料", () -> api.page("/settings"), this::editProfile));
      option(p, "i_lock", "修改服务端密码", "", () -> withParent(this::identity, this::changePassword));
      option(p, "device", "开放 API 令牌", "", this::tokens);
    } else if (!remote())
      option(p, "i_lock", "修改本机密码", "", () -> withParent(this::identity, this::changePassword));
    else option(p, "mine", "解锁账号管理", "账号密码验证，不创建新令牌", this::unlockSession);
    option(p, "server", remote() ? "连接其他服务" : "连接自部署服务", "", this::serverForm);
    if (session() && !api.tokenId.isEmpty())
      secondary(
          p,
          "吊销当前设备令牌并退出",
          () ->
              prompt(
                  "吊销令牌",
                  "将使此设备当前的服务端令牌失效。",
                  "吊销并退出",
                  () ->
                      task(
                          "吊销中",
                          () ->
                              api.postForm(
                                  "/settings/api-tokens/" + api.tokenId + "/revoke",
                                  "",
                                  "/settings"),
                          ok -> logout())));
    secondary(
        p,
        remote() ? "退出并清除本机令牌" : "切换本机账号或退出",
        () ->
            prompt(
                "退出登录",
                remote() ? "将清除保存在本机的设备令牌。" : "本机账本会保留，已开启的后台同步将继续运行。",
                "退出",
                this::logout));
  }

  String appVersion() {
    try {
      return getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
    } catch (android.content.pm.PackageManager.NameNotFoundException ignored) {
      return "测试版";
    }
  }

  void about() {
    LinearLayout p = panel("小橘记账");
    addView(p, image("kitty"), 104, 96);
    heading(p, "Android · " + appVersion());
    note(p, "本机账号可离线记账，也可用 WebDAV 同步。连接自部署服务后，直接读写服务器上的账本。");
    heading(p, "版本记录");
    try {
      byte[] content = Http.read(getAssets().open("releases.json"), 512 * 1024);
      JSONArray releases = new JSONArray(new String(content, UTF_8));
      for (int i = 0; i < releases.length(); i++) {
        JSONObject release = releases.getJSONObject(i);
        text(p, "v" + release.getString("version") + "   ·   " + release.getString("date"), 14, ink, true);
        JSONArray items = release.getJSONArray("items");
        StringBuilder details = new StringBuilder();
        for (int j = 0; j < items.length(); j++) {
          if (j > 0) details.append('\n');
          details.append(items.getString(j));
        }
        note(p, details.toString());
      }
    } catch (Exception e) {
      note(p, "未能读取应用内的版本记录。");
    }
    heading(p, "关于项目");
    note(p, "由 Panda-995 重构与维护。图标与插画源自小橘记账 V3，交互参考夏夏动效库。");
    note(p, "本机密码无法找回，请定期导出加密备份。");
  }

  void preferences() {
    LinearLayout p = panel("设置与关于");
    CheckBox m = check(p, "开启动效", motion), d = check(p, "夜间模式", dusk), h = check(p, "隐藏金额", mask);
    note(p, "隐藏金额用于概览页，编辑与导出仍显示原始数据。系统关闭动画时自动减少动态效果。");
    primary(
        p,
        "保存偏好",
        () -> {
          motion = m.isChecked();
          dusk = d.isChecked();
          mask = h.isChecked();
          prefs
              .edit()
              .putBoolean("motion", motion)
              .putBoolean("dark", dusk)
              .putBoolean("mask", mask)
              .apply();
          render();
        });
    if (!remote() && prefs.getBoolean("remembered", false))
      secondary(
          p,
          "清除记住的服务端会话",
          () ->
              task(
                  "清除",
                  () -> {
                    vault.device(null);
                    return true;
                  },
                  ok -> {
                    prefs.edit().remove("remembered").apply();
                    close();
                    say("会话已移除");
                  }));
    option(p, "face", "关于小橘记账", appVersion(), () -> withParent(this::preferences, this::about));
  }

  void members() {
    LinearLayout p = panel("成员权限");
    option(
        p,
        "mine",
        s(remote() ? book : profile, "user"),
        remote() ? "账本角色 · " + s(book, "role") : "本机账本所有者",
        null);
    if (remote()) {
      Set<String> users = new LinkedHashSet<>();
      for (JSONObject t : list(book, "transactions"))
        if (!s(t, "member").isEmpty()) users.add(s(t, "member"));
      if (!users.isEmpty()) note(p, "近期记账人  " + TextUtils.join("、", users));
      if (api.session != null)
        primary(p, "查看成员与邀请", () -> task("读取成员", () -> api.page("/members"), this::showMembers));
      else note(p, "设备令牌仅能访问开放接口。使用账号密码登录后可在应用内邀请和管理成员。");
      secondary(p, "网页版成员管理", () -> external("/members"));
    } else note(p, "本机账号相互隔离。WebDAV 同步使用加密文件。需要分配个人权限时，请连接自部署的家庭账本。");
  }

  void external(String sub) {
    startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(api.client.base + sub)));
  }

  void notifications() {
    LinearLayout p = panel("通知中心");
    String cutoff = LocalDate.now().plusDays(7).toString();
    int count = 0;
    for (String table : new String[] {"rules", "subscriptions", "debts", "budgets"})
      for (JSONObject a : list(book, table)) {
        String next = first(s(a, "next_run_at"), s(a, "next_charge_at"), s(a, "due_date"));
        if (table.equals("budgets")
            ? yes(a, "is_active")
                && budgetUsed(a) * 100 >= a.optInt("alert_pct", 80) * n(a, "amount_cents")
            : !next.isEmpty()
                && next.compareTo(cutoff) <= 0
                && (table.equals("debts") ? n(a, "balance_cents") > 0 : activePlan(table, a))) {
          option(
              p,
              "bell",
              first(name(a), s(a, "counterparty")),
              planDesc(table, a),
              () -> planDetail(table, a));
          count++;
        }
      }
    if (settings() != null && yes(settings(), "dirty")) {
      option(p, "cloud", "本机有未同步的更改", "点击同步", () -> sync(settings(), false));
      count++;
    }
    if (count == 0) note(p, "暂无近期到期或预算提醒。");
    if (remote() && api.session != null)
      primary(
          p, "查看服务端消息", () -> task("读取通知", () -> api.page("/notifications"), this::showMessages));
    if (remote()) secondary(p, "网页版消息中心", () -> external("/notifications"));
  }

  void bin() {
    LinearLayout p = panel("账单回收站");
    if (remote()) {
      note(p, "开放 API 支持按编号恢复。请输入网页端记录的账单 ID。");
      EditText tid = number(p, "账单 ID", "");
      primary(
          p,
          "恢复账单",
          () -> {
            if (!must(tid).matches("[0-9]+")) throw new IllegalArgumentException("请输入数字 ID");
            restore(str(tid));
          });
      return;
    }
    List<JSONObject> trash = transactions(book, "", true);
    if (trash.isEmpty()) note(p, "回收站为空");
    for (JSONObject t : trash)
      option(
          p,
          txArt(t),
          title(t),
          s(t, "txn_date") + " · " + yuan(amount(t)) + "  点击恢复",
          () -> restore(id(t)));
  }

  void dict(String table) {
    boolean cats = table.equals("categories");
    LinearLayout p = panel(cats ? "分类管理" : "标签管理");
    if (!readOnly()) primary(p, cats ? "新增分类" : "新增标签", () -> dictForm(table, null));
    for (JSONObject a : list(book, table)) {
      String parent = name(get(book, "categories", s(a, "parent_id")));
      String label = first(s(a, "path"), (parent.isEmpty() ? "" : parent + " / ") + name(a));
      option(
          p,
          cats ? Ledger.icon(a) : "tag",
          label,
          cats
              ? (s(a, "kind").equals("income") ? "收入" : "支出") + (yes(a, "is_system") ? " · 系统" : "")
              : "查看关联账单",
          () -> {
            LinearLayout c = panel(label);
            if (!readOnly() && !yes(a, "is_system")) {
              if (cats || !remote() || session()) secondary(c, "编辑", () -> dictForm(table, a));
              secondary(
                  c,
                  "删除",
                  () ->
                      prompt(
                          "删除 " + name(a),
                          "仅移除项目，保留账单记录。",
                          "确认",
                          () ->
                              commit(
                                  table + "/" + id(a) + "/delete",
                                  obj(),
                                  b -> {
                                    if (cats)
                                      for (JSONObject child : list(b, "categories"))
                                        if (id(a).equals(s(child, "parent_id")))
                                          throw new IOException("请先移除子分类");
                                    if (cats)
                                      for (JSONObject t : list(b, "transactions"))
                                        if (s(t, "category_id").equals(id(a)))
                                          throw new IOException("已有流水使用此分类，请先改分类");
                                    remove(b, table, id(a));
                                    if (!cats) renameTag(b, name(a), "");
                                  },
                                  null)));
            }
            List<JSONObject> rows = transactions(book, remote() ? month.toString() : "", false);
            rows.removeIf(
                x ->
                    cats
                        ? !s(x, "category_id").equals(id(a))
                        : !Arrays.asList(s(x, "tags").split("[ ,，]+")).contains(name(a)));
            group(c, rows, 0);
          });
    }
  }

  void renameTag(JSONObject b, String from, String to) {
    for (JSONObject t : list(b, "transactions")) {
      List<String> labels = new ArrayList<>(Arrays.asList(s(t, "tags").split("[ ,，]+")));
      if (labels.remove(from)) {
        if (!to.isEmpty()) labels.add(to);
        put(t, "tags", TextUtils.join(" ", labels));
      }
    }
  }

  void dictForm(String table, JSONObject old) {
    boolean cats = table.equals("categories");
    LinearLayout p = panel(cats ? "分类" : "标签");
    EditText label = field(p, "名称", name(old));
    CheckBox income = check(p, "收入分类", s(old, "kind").equals("income"));
    if (!cats) income.setVisibility(View.GONE);
    String[] art = {old == null ? "bag" : Ledger.icon(old)}, parent = {s(old, "parent_id")};
    if (cats && old != null) income.setEnabled(false);
    if (cats && old == null) {
      TextView select = secondary(p, "一级分类  ▾", () -> {});
      click(
          select,
          () -> {
            List<JSONObject> choices = list(book, "categories");
            choices.removeIf(
                o ->
                    !s(o, "parent_id").isEmpty()
                        || yes(o, "is_system")
                        || !s(o, "kind").equals(income.isChecked() ? "income" : "expense"));
            String[] labels = new String[choices.size() + 1];
            labels[0] = "一级分类";
            for (int i = 0; i < choices.size(); i++) labels[i + 1] = name(choices.get(i));
            choose(
                "选择上级分类",
                labels,
                i -> {
                  parent[0] = i == 0 ? "" : id(choices.get(i - 1));
                  select.setText(i == 0 ? labels[0] : "上级 · " + labels[i]);
                });
          });
      income.setOnCheckedChangeListener(
          (v, on) -> {
            parent[0] = "";
            select.setText("一级分类  ▾");
          });
    }
    String[] colors = {"#49ad90", "#ff9e50", "#ec7080", "#5e92df", "#9680de", "#80716b"};
    String[] color = {first(s(old, "color"), colors[0])};
    LinearLayout palette = row(p);
    pad(palette, 0, 10);
    for (String key : colors) {
      TextView dot =
          grow(
              addView(
                  palette, text(null, key.equals(color[0]) ? "✓" : "", 16, COCOA, true), 0, 40));
      dot.setGravity(CENTER);
      dot.setContentDescription("颜色 " + key);
      dot.setBackground(bg(Color.parseColor(key), 20, 0));
      click(
          dot,
          () -> {
            color[0] = key;
            for (int j = 0; j < palette.getChildCount(); j++)
              if (palette.getChildAt(j) instanceof TextView)
                ((TextView) palette.getChildAt(j)).setText("");
            dot.setText("✓");
          });
      space(palette, 8);
    }
    if (cats) {
      LinearLayout icons = strip(p);
      for (String k : ART_KEYS)
        tool(
            icons,
            k,
            "选择图标",
            () -> {
              art[0] = k;
              say("已选图标");
            });
    }
    primary(
        p,
        "保存",
        () -> {
          String title = must(label);
          JSONObject value = old == null ? obj() : copy(old);
          put(value, "name", title);
          put(value, "color", color[0]);
          if (cats) {
            put(value, "kind", income.isChecked() ? "income" : "expense");
            put(value, "art", art[0]);
            put(value, "parent_id", parent[0]);
            if (remote() && (old == null || !art[0].equals(Ledger.icon(old))))
              put(value, "icon", Ledger.remoteIcon(art[0]));
          } else if (remote() && old != null) {
            task(
                "保存标签",
                () ->
                    api.post(
                        "/tags/" + id(old), formData("name", title, "color", color[0]), "/tags"),
                ok -> reloadAfter("tags", null));
            return;
          }
          commit(
              table + (old == null ? "" : "/" + id(old)),
              value,
              b -> {
                for (JSONObject t : list(b, table))
                  if (!id(t).equals(id(old))
                      && name(t).equals(title)
                      && s(t, "kind").equals(s(value, "kind"))) throw new IOException("名称已存在");
                upsert(b, table, value);
                if (old != null) {
                  if (!cats) renameTag(b, name(old), title);
                  else
                    for (JSONObject r : list(b, "transactions"))
                      if (id(old).equals(s(r, "category_id"))) put(r, "category", title);
                }
              },
              null);
        });
  }

  void ai() {
    if (readOnly()) {
      say("当前账本只读");
      return;
    }
    LinearLayout p = panel(remote() ? "智能记账" : "文字记账");
    EditText text = field(p, "例如  午餐 38.50", "");
    if (remote()) {
      note(p, "发送到已连接的 小橘记账。若服务端启用第三方模型，图片和文字将交由该模型处理。预览后由你确认入账。");
      primary(p, "发送文字生成草稿", () -> analysis(must(text), null));
      secondary(p, "选择并发送账单图片", () -> pickFile("image/*", 21));
      if (session()) {
        note(p, "图片会保存到服务端票据库。一次最多 6 张，确认后入账。");
        secondary(
            p,
            "文字直接入账",
            () -> {
              String input = must(text);
              prompt(
                  "直接入账",
                  "服务端会立即保存识别出的流水，跳过草稿核对。",
                  "发送并入账",
                  () ->
                      task(
                          "识别记账",
                          () -> api.sessionJson("/ai", "/api/ai/chat", obj("text", input)),
                          result ->
                              reloadAfter(
                                  "transactions",
                                  () -> say("已记入 " + n(result, "created") + " 笔"))));
            });
      }
    } else {
      note(p, "仅在本机提取金额和备注，不上传内容。使用截图识别需连接已配置视觉模型的自部署服务。");
      primary(
          p,
          "提取金额",
          () -> {
            String line = must(text);
            Matcher m = Pattern.compile("([0-9]+(?:[.][0-9]{1,2})?)").matcher(line);
            if (!m.find()) {
              say("未找到金额");
              return;
            }
            long parsed = cents(m.group());
            entry(
                null,
                obj(
                    "type",
                    line.matches(".*(收入|工资|入账).*") ? "income" : "expense",
                    "note",
                    m.replaceFirst("").trim(),
                    "amount_cents",
                    parsed));
          });
    }
  }

  void analysis(String text, Uri image) {
    task(
        "识别中",
        () -> {
          JSONObject req = obj("text", text, "confirm", false);
          if (image != null) {
            byte[] data = Http.read(getContentResolver().openInputStream(image), 8 * 1024 * 1024);
            String type = getContentResolver().getType(image);
            if (type == null || !type.matches("image/(jpeg|png|webp)"))
              throw new IOException("请使用 JPG、PNG、WebP 图片");
            put(
                req,
                "images",
                new JSONArray()
                    .put("data:" + type + ";base64," + Base64.getEncoder().encodeToString(data)));
          }
          return api.api("ai/bill", req);
        },
        result -> {
          LinearLayout p = panel("核对识别结果");
          List<JSONObject> rows = list(result, "drafts");
          if (rows.isEmpty()) note(p, "未识别到有效金额，请尝试手动记账。");
          for (JSONObject t : rows)
            option(
                p,
                "spark",
                title(t),
                s(t, "txn_date") + "  " + yuan(amount(t)),
                () -> entry(null, t));
        });
  }

  void drafts(JSONObject scanned) {
    LinearLayout p = panel("核对票据");
    List<JSONObject> rows = list(scanned, "items"), accounts = list(book, "accounts");
    if (rows.isEmpty()) {
      note(p, "未识别出有效金额，图片可在票据库查看。");
      return;
    }
    List<CheckBox> boxes = new ArrayList<>();
    for (JSONObject r : rows) {
      if (s(r, "account_id").isEmpty() && !accounts.isEmpty())
        put(r, "account_id", id(accounts.get(0)));
      boxes.add(check(p, title(r) + "  ·  " + yuan(n(r, "amount_cents")), true));
      note(p, first(s(r, "txn_date"), today()) + "   " + first(s(r, "category_path"), "未分类"));
      TextView acct = secondary(p, "账户 · " + account(book, r), () -> {});
      click(
          acct,
          () ->
              chooseRow(
                  "accounts",
                  "选择账户",
                  a -> {
                    put(r, "account_id", id(a));
                    acct.setText("账户 · " + name(a));
                  }));
    }
    primary(
        p,
        "保存所选并关联票据",
        () -> {
          JSONArray selected = new JSONArray();
          for (int i = 0; i < rows.size(); i++)
            if (boxes.get(i).isChecked()) selected.put(rows.get(i));
          if (selected.length() == 0) throw new IllegalArgumentException("请至少选择一条");
          JSONObject req = obj("items", selected, "image_ids", ids(list(scanned, "images")));
          task(
              "确认入账",
              () -> api.sessionJson("/ai", "/api/ai/confirm", req),
              resp ->
                  reloadAfter(
                      "transactions",
                      () -> say("已保存 " + n(resp, "created") + " / " + selected.length() + " 笔")));
        });
  }

  void showAttachment(String id) {
    if (!id.matches("[0-9]+") || !remote()) return;
    task(
        "读取附件",
        () -> {
          java.net.HttpURLConnection c =
              (java.net.HttpURLConnection)
                  new java.net.URL(api.client.base + "/api/open/attachments/" + id)
                      .openConnection();
          c.setInstanceFollowRedirects(false);
          c.setConnectTimeout(12000);
          c.setReadTimeout(25000);
          c.setRequestProperty("Authorization", api.client.auth);
          try {
            if (c.getResponseCode() != 200) throw new IOException("附件不可访问");
            byte[] data = Http.read(c.getInputStream(), 10 * 1024 * 1024);
            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(data, 0, data.length, opts);
            while (opts.outWidth / Math.max(opts.inSampleSize, 1) > 1600
                || opts.outHeight / Math.max(opts.inSampleSize, 1) > 1800)
              opts.inSampleSize = Math.max(opts.inSampleSize, 1) * 2;
            opts.inJustDecodeBounds = false;
            return BitmapFactory.decodeByteArray(data, 0, data.length, opts);
          } finally {
            c.disconnect();
          }
        },
        bitmap -> {
          ImageView im = addView(panel("附件"), new ImageView(this), FULL, WRAP);
          im.setAdjustViewBounds(true);
          im.setImageBitmap(bitmap);
        });
  }

  // Read only the specific fields offered in the current server's management forms.
  String plain(String chunk, String pattern) {
    Matcher m = Pattern.compile(pattern, Pattern.DOTALL).matcher(chunk);
    return m.find() ? Html.fromHtml(m.group(1), Html.FROM_HTML_MODE_COMPACT).toString().trim() : "";
  }

  void showMessages(String html) {
    LinearLayout p = panel("服务端消息");
    String[] rows = html.split("padding:11px 0;border-bottom:1px dashed var\\(--border\\);");
    if (rows.length == 1) {
      note(p, html.contains("还没有通知") ? "还没有通知。" : "服务端页面有变化，请打开网页版查看。");
    } else
      secondary(
          p,
          "全部标为已读",
          () ->
              task(
                  "更新消息",
                  () -> api.postForm("/notifications/read-all", "", "/notifications"),
                  this::showMessages));
    for (int i = 1; i < rows.length; i++) {
      String r = rows[i], subject = plain(r, "<b>([^<]+)</b>");
      if (subject.isEmpty()) continue;
      LinearLayout c = card(p);
      text(c, (r.startsWith("opacity") ? "" : "●  ") + subject, 16, ink, true);
      String msg = plain(r, "class=\"small muted mt8\">([^<]*)");
      if (!msg.isEmpty()) note(c, msg);
      note(
          c,
          plain(r, "class=\"tiny muted mt8\">([^<]*)") + "  " + plain(r, "class=\"chip\">([^<]+)"));
    }
  }

  final String[] accessKeys = {"viewer", "member", "admin"}, accessNames = {"只读", "成员", "管理员"};

  void memberPost(String path, String args) {
    task("正在更新成员", () -> api.postForm(path, args, "/members"), this::showMembers);
  }

  void showMembers(String html) {
    LinearLayout p = panel("成员与邀请");
    String[] users = html.split("border-bottom:1px dashed var\\(--border\\);padding:11px 0");
    if (users.length == 1) {
      note(p, "无法识别当前服务的成员列表。");
      secondary(p, "网页版成员管理", () -> external("/members"));
      return;
    }
    for (int i = 1; i < users.length; i++) {
      String r = users[i],
          label = plain(r, "<b>([^<]+)</b>"),
          role = plain(r, "class=\"chip[^\"]*\">([^<]+)"),
          uid = plain(r, "action=\"/members/([0-9]+)\"");
      String user = plain(r, "class=\"tiny muted mt8\">\\s*(@[^\\s<]+)");
      boolean edit = !uid.isEmpty() && !readOnly();
      option(
          p,
          "mine",
          label + "   " + role,
          user + (edit ? "  ·  管理权限" : ""),
          edit
              ? () -> {
                LinearLayout q = panel(label + " · " + role);
                EditText nickname =
                    field(q, "账本内昵称", plain(r, "name=\"nickname\" value=\"([^\"]*)\""));
                primary(
                    q,
                    "选择角色并保存",
                    () ->
                        choose(
                            "选择角色",
                            accessNames,
                            k -> {
                              String nick = str(nickname);
                              prompt(
                                  "修改成员权限",
                                  label + " 将变更为" + accessNames[k],
                                  "确认",
                                  () ->
                                      task(
                                          "保存权限",
                                          () ->
                                              api.postForm(
                                                  "/members/" + uid,
                                                  "role="
                                                      + accessKeys[k]
                                                      + "&nickname="
                                                      + Http.enc(nick),
                                                  "/members"),
                                          this::showMembers));
                            }));
                secondary(
                    q,
                    "移出账本",
                    () ->
                        prompt(
                            "移出账本",
                            label + " 将失去此账本的访问权。",
                            "移出",
                            () -> memberPost("/members/" + uid + "/remove", "")));
              }
              : null);
    }
    if (!readOnly() && html.contains("action=\"/members/invite\"")) {
      primary(
          p,
          "创建 7 天有效邀请",
          () ->
              choose(
                  "新成员角色",
                  accessNames,
                  k ->
                      prompt(
                          "创建邀请",
                          "持有链接的人可作为" + accessNames[k] + "加入此账本。",
                          "创建",
                          () ->
                              memberPost("/members/invite", "role=" + accessKeys[k] + "&days=7"))));
      heading(p, "可用邀请");
      int count = 0;
      for (String r : html.split("border-bottom:1px dashed var\\(--border\\);padding:8px 0")) {
        String code = plain(r, "class=\"mono tiny\">/join/([a-zA-Z0-9_-]+)<"),
            id = plain(r, "action=\"/members/invites/([0-9]+)/revoke\"");
        if (code.isEmpty() || id.isEmpty()) continue;
        count++;
        String invite = api.client.base + "/join/" + code,
            role = plain(r, "class=\"chip\">([^<]+)");
        option(
            p,
            "book",
            role + " · " + code.substring(0, Math.min(6, code.length())) + "…",
            plain(r, "(有效期至 [0-9-]+)") + "   查看链接",
            () -> {
              LinearLayout q = panel(role + "邀请");
              note(q, invite);
              primary(
                  q,
                  "复制邀请链接",
                  () -> {
                    android.content.ClipboardManager manager =
                        (android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
                    ClipData clip = ClipData.newPlainText("小橘记账 邀请", invite);
                    if (android.os.Build.VERSION.SDK_INT >= 33) {
                      android.os.PersistableBundle extras = new android.os.PersistableBundle();
                      extras.putBoolean("android.content.extra.IS_SENSITIVE", true);
                      clip.getDescription().setExtras(extras);
                    }
                    manager.setPrimaryClip(clip);
                    say("已复制，请仅分享给受邀人");
                  });
              secondary(
                  q,
                  "吊销链接",
                  () ->
                      prompt(
                          "吊销邀请",
                          "此链接将立即失效。",
                          "吊销",
                          () -> memberPost("/members/invites/" + id + "/revoke", "")));
            });
      }
      if (count == 0) note(p, "暂无有效邀请");
    }
  }

  static Bitmap receiptBitmap(byte[] raw) throws IOException {
    BitmapFactory.Options opts = new BitmapFactory.Options();
    opts.inJustDecodeBounds = true;
    BitmapFactory.decodeByteArray(raw, 0, raw.length, opts);
    if (opts.outWidth < 1 || opts.outHeight < 1) throw new IOException("无法识别图片");
    opts.inJustDecodeBounds = false;
    opts.inSampleSize = 1;
    while (Math.max(opts.outWidth, opts.outHeight) / opts.inSampleSize > 1500)
      opts.inSampleSize *= 2;
    Bitmap bitmap = BitmapFactory.decodeByteArray(raw, 0, raw.length, opts);
    if (bitmap == null) throw new IOException("无法解码图片");
    return bitmap;
  }

  static String encodeReceipt(byte[] data) throws IOException {
    Bitmap bitmap = receiptBitmap(data);
    try {
      ByteArrayOutputStream out = new ByteArrayOutputStream();
      if (!bitmap.compress(Bitmap.CompressFormat.JPEG, 78, out)) throw new IOException("压缩图片失败");
      if (out.size() > 768 * 1024) throw new IOException("照片过大，请裁切票据后重试");
      return Base64.getEncoder().encodeToString(out.toByteArray());
    } finally {
      bitmap.recycle();
    }
  }

  byte[] output;

  void pickFile(String type, int code) {
    Intent pick = new Intent(Intent.ACTION_OPEN_DOCUMENT);
    pick.setType(type);
    if (code == 21 && session()) pick.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
    pick.addCategory(Intent.CATEGORY_OPENABLE);
    startActivityForResult(pick, code);
  }

  void export(String filename, byte[] data) {
    output = data;
    Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
    i.addCategory(Intent.CATEGORY_OPENABLE);
    i.setType(
        filename.endsWith(".csv")
            ? "text/csv"
            : filename.endsWith(".json") ? "application/json" : "application/octet-stream");
    i.putExtra(Intent.EXTRA_TITLE, filename);
    startActivityForResult(i, 22);
  }

  void exportMenu() {
    LinearLayout p = panel("导出与备份");
    note(p, "CSV 为明文，包含金额及备注，请妥善保管。");
    primary(
        p,
        "导出 " + month + " 的 CSV",
        () -> export("HomeLedger-" + month + ".csv", Csv.encode(book, month.toString())));
    if (session()) {
      secondary(p, "导出整本账单 CSV", () -> downloadFile("/export/csv", ".csv"));
      secondary(p, "导出账本数据 JSON", () -> downloadFile("/export/json", ".json"));
      if (siteAdmin()) secondary(p, "站点数据库备份", this::backups);
    }
    if (!remote()) {
      secondary(p, "导出全部有效流水 CSV", () -> export("HomeLedger-all.csv", Csv.encode(book, "")));
      space(p, 14);
      heading(p, "加密备份当前账本");
      note(p, "包含账户、流水、分类、计划与回收站。不包含本机登录密码或 WebDAV 凭据。");
      EditText pass = password(p, "备份口令，至少 8 位");
      EditText confirm = password(p, "再次输入口令");
      primary(
          p,
          "选择备份位置",
          () -> {
            String pw = secret(pass);
            if (pw.length() < 8 || !pw.equals(secret(confirm)))
              throw new IllegalArgumentException("口令须一致且至少 8 位");
            task(
                "加密中",
                () -> Vault.sealBook(book, pw).getBytes(UTF_8),
                bytes -> export("HomeLedger-" + today() + ".hlvault", bytes));
          });
    }
  }

  EditText backupPass;

  void importMenu() {
    LinearLayout p = panel("导入账单");
    if (remote()) {
      if (readOnly()) {
        note(p, "当前账本为只读。");
        return;
      }
      if (api.session != null) {
        note(p, "支持微信、支付宝和通用 CSV。选中后将文件上传至「" + name(book) + "」所在服务器预览，确认后才会入账。");
        primary(p, "选择并上传账单", () -> pickFile("*/*", 25));
      } else note(p, "仅令牌会话可使用网页版导入。要在手机内导入，请使用账号密码重新登录。");
      secondary(p, "打开网页版导入", () -> external("/import"));
      return;
    }
    note(p, "支持手机、网页、微信和支付宝的常用 CSV。核对预览后导入。跨设备完整迁移请使用加密备份。");
    primary(p, "选择 CSV 文件", () -> pickFile("*/*", 23));
    space(p, 15);
    heading(p, "恢复加密账本");
    backupPass = password(p, "备份或 WebDAV 同步口令");
    secondary(
        p,
        "选择 .hlvault 文件",
        () -> {
          if (secret(backupPass).isEmpty()) throw new IllegalArgumentException("请输入口令");
          pickFile("*/*", 24);
        });
  }

  @Override
  protected void onActivityResult(int code, int status, Intent data) {
    super.onActivityResult(code, status, data);
    if (status == RESULT_OK && code == 21 && data != null && session()) {
      List<Uri> images = new ArrayList<>();
      ClipData clip = data.getClipData();
      if (clip != null) {
        for (int i = 0; i < clip.getItemCount(); i++) images.add(clip.getItemAt(i).getUri());
      } else if (data.getData() != null) images.add(data.getData());
      if (images.isEmpty() || images.size() > 6) {
        say("请选择 1–6 张图片");
        return;
      }
      task(
          "识别票据",
          () -> {
            JSONArray list = new JSONArray();
            for (Uri path : images) {
              if (path == null || !"content".equals(path.getScheme()))
                throw new IOException("图片地址无效");
              String photo =
                  encodeReceipt(
                      Http.read(getContentResolver().openInputStream(path), 12 * 1024 * 1024));
              list.put(obj("name", "receipt.jpg", "dataUrl", "data:image/jpeg;base64," + photo));
            }
            return api.sessionJson("/ai", "/api/ai/scan", obj("images", list));
          },
          this::drafts);
      return;
    }
    if (status != RESULT_OK || data == null || data.getData() == null) {
      output = null;
      return;
    }
    Uri uri = data.getData();
    if (!"content".equals(uri.getScheme()) || book == null) return;
    if (code == 26 && !remote() && receiptOwner != null) {
      Entry owner = receiptOwner;
      receiptOwner = null;
      task(
          "处理票据",
          () ->
              encodeReceipt(Http.read(getContentResolver().openInputStream(uri), 12 * 1024 * 1024)),
          encoded -> {
            owner.setReceipt(encoded);
            say("照片已选中，保存账单后生效");
          });
    }
    if (code == 31 && session()) {
      task(
          "上传头像",
          () ->
              api.sessionJson(
                  "/settings",
                  "/settings/avatar",
                  obj(
                      "dataUrl",
                      "data:image/jpeg;base64,"
                          + encodeReceipt(
                              Http.read(
                                  getContentResolver().openInputStream(uri), 10 * 1024 * 1024)))),
          r -> {
            close();
            say("头像已更新");
          });
    }
    if (code == 32 && session() && siteAdmin()) {
      task(
          "校验文件",
          () -> {
            byte[] sqlite = Http.read(getContentResolver().openInputStream(uri), 16 * 1024 * 1024);
            if (sqlite.length < 100 || !new String(sqlite, 0, 15, UTF_8).equals("SQLite format 3"))
              throw new IOException("请选择数据库备份");
            return sqlite;
          },
          bytes ->
              confirmName(
                  "恢复整个站点",
                  "恢复全部数据",
                  "将替换 " + api.client.base + " 上所有用户的账本和设置，并使登录失效。请先备份。",
                  () ->
                      task(
                          "恢复中",
                          () ->
                              api.sessionJson(
                                  "/export",
                                  "/backup/restore",
                                  obj(
                                      "dataUrl",
                                      "data:application/octet-stream;base64,"
                                          + Base64.getEncoder().encodeToString(bytes))),
                          ok -> logout())));
    }
    if (code == 21 && remote()) analysis("", uri);
    if (code == 22 && output != null) {
      byte[] contents = output;
      output = null;
      task(
          "写入文件",
          () -> {
            try (OutputStream os = getContentResolver().openOutputStream(uri, "wt")) {
              if (os == null) throw new IOException("无法写入");
              os.write(contents);
            }
            return true;
          },
          ok -> {
            close();
            say("导出完成");
          });
    }
    if (code == 25 && remote() && api.session != null && !readOnly()) {
      task(
          "上传并解析",
          () -> api.preview(Http.read(getContentResolver().openInputStream(uri), 8 * 1024 * 1024)),
          this::showPreview);
    }
    if (code == 23 && !remote()) {
      task(
          "读取账单",
          () ->
              Csv.readTable(
                  book, Http.read(getContentResolver().openInputStream(uri), 8 * 1024 * 1024)),
          this::importPreview);
    }
    if (code == 24 && backupPass != null && !remote()) {
      String pw = secret(backupPass);
      task(
          "校验备份",
          () ->
              Vault.openBook(
                  new String(
                      Http.read(getContentResolver().openInputStream(uri), Http.LIMIT), UTF_8),
                  pw),
          b -> {
            prompt(
                "恢复为新账本",
                name(b) + " · " + list(b, "transactions").size() + " 条。保留现有账本。",
                "恢复",
                () -> {
                  put(b, "id", uuid());
                  put(b, "name", name(b) + " · 恢复");
                  recalc(b);
                  JSONObject p = copy(profile);
                  add(p, "books", b);
                  put(p, "active", id(b));
                  persist(p, () -> say("已恢复为独立账本"));
                });
          });
    }
  }

  @Override
  protected void onStart() {
    super.onStart();
    DavQueue.visible.incrementAndGet();
  }

  @Override
  protected void onStop() {
    DavQueue.visible.decrementAndGet();
    super.onStop();
  }

  @Override
  protected void onResume() {
    super.onResume();
    if (book == null || busy || remote() || shade != null) return;
    boolean enabled = false;
    for (JSONObject item : list(profile, "books"))
      if (yes(profile.optJSONObject("sync-" + id(item)), "background")) enabled = true;
    if (enabled) {
      task(
          "检查后台同步",
          () -> {
            JSONObject next = copy(profile);
            return vault.queue.collect(next) ? next : null;
          },
          next -> resumeBook(next));
    } else resumeBook(null);
  }

  void resumeBook(JSONObject next) {
    JSONObject p = next == null ? copy(profile) : next, b = get(p, "books", id(book));
    int n = due(b);
    if (n > 0) {
      recalc(b);
      if (p.has("sync-" + id(b))) put(p.optJSONObject("sync-" + id(b)), "dirty", true);
    }
    if (next != null || n > 0) persist(p, () -> say(n > 0 ? "已补记 " + n + " 笔周期账单" : "后台账本已更新"));
  }

  void showPreview(JSONObject result) {
    LinearLayout p = panel("预览 · " + s(result, "sourceLabel"));
    JSONObject stat = result.optJSONObject("stat");
    note(p, name(book) + "  ·  " + s(result, "count") + " 笔，跳过 " + s(result, "skipped") + " 笔");
    note(
        p,
        "收入 "
            + yuan(n(stat, "income"))
            + "    支出 "
            + yuan(n(stat, "expense"))
            + "\n"
            + s(stat, "minDate")
            + " 至 "
            + s(stat, "maxDate"));
    CheckBox acc = check(p, "自动创建缺少的账户", true);
    CheckBox neutral = check(p, "计入中性转账（" + n(result, "neutralCount") + " 笔）", false);
    JSONObject overrides = obj();
    List<JSONObject> destinations = list(result, "myLedgers");
    String[] fallback = {""};
    TextView defaultAcc = secondary(p, "默认入账账户 · 自动识别", () -> {});
    click(
        defaultAcc,
        () ->
            chooseRow(
                "accounts",
                "选择默认账户",
                account -> {
                  fallback[0] = id(account);
                  defaultAcc.setText("默认账户 · " + name(account));
                }));
    TextView submit =
        primary(
            p,
            "确认导入当前账本",
            () -> {
              JSONObject req =
                  obj(
                      "token",
                      s(result, "token"),
                      "auto_create_account",
                      acc.isChecked(),
                      "include_neutral",
                      neutral.isChecked());
              put(req, "ledger_overrides", overrides);
              if (!fallback[0].isEmpty()) put(req, "default_account_id", fallback[0]);
              task(
                  "正在导入",
                  () -> api.importData("commit", req),
                  r -> refresh(true, () -> say("已导入 " + s(r, "imported") + " 笔")));
            });
    note(p, destinations.size() > 1 ? "点记录可更改入账账本，仅展示前 200 笔。" : "预览最多展示前 200 笔。");
    for (JSONObject t : list(result, "sample")) {
      String base = title(t) + " · " + yuan(amount(t));
      LinearLayout option =
          option(
              p,
              "book",
              base,
              s(t, "txn_date") + "   " + s(t, "guess_category") + "   " + s(t, "guess_account"),
              null);
      if (destinations.size() > 1)
        click(
            option,
            () -> {
              String[] labels = new String[destinations.size()];
              for (int i = 0; i < labels.length; i++) labels[i] = name(destinations.get(i));
              choose(
                  "入账账本",
                  labels,
                  i -> {
                    String key = s(t, "idx");
                    JSONObject dest = destinations.get(i);
                    if (id(dest).equals(id(book))) overrides.remove(key);
                    else put(overrides, key, id(dest));
                    ((TextView) ((LinearLayout) option.getChildAt(2)).getChildAt(0))
                        .setText(base + " → " + labels[i]);
                    submit.setText(
                        overrides.length() == 0
                            ? "确认导入当前账本"
                            : "确认导入（" + overrides.length() + " 笔到其他账本）");
                  });
            });
    }
  }

  String valueOfField(String html, String field) {
    return plain(html, "name=\"" + Pattern.quote(field) + "\"[^>]*?value=\"([^\"]*)\"");
  }

  String formData(String... pairs) throws Exception {
    StringBuilder data = new StringBuilder();
    for (int i = 0; i < pairs.length; i += 2) {
      if (i > 0) data.append('&');
      data.append(Http.enc(pairs[i])).append('=').append(Http.enc(pairs[i + 1]));
    }
    return data.toString();
  }

  void submitForm(String path, String back, String... pairs) {
    task(
        "保存中",
        () -> api.post(path, formData(pairs), back),
        html -> {
          close();
          say("已保存");
        });
  }

  void unlockSession() {
    LinearLayout p = panel("验证服务端账号");
    note(p, api.client.base + "\n" + s(book, "user"));
    EditText pass = password(p, "当前服务端密码");
    primary(
        p,
        "验证并继续",
        () -> {
          String pw = secret(pass);
          task(
              "正在验证",
              () -> {
                api.unlock(pw, s(book, "user"));
                return true;
              },
              ok -> {
                put(book, "name", name(api.creds));
                render();
                say("已启用本次账号管理权限");
              });
        });
  }

  void changePassword() {
    LinearLayout p = panel("修改密码");
    EditText old = password(p, "当前密码"),
        first = password(p, "新密码（至少 8 位）"),
        again = password(p, "确认新密码");
    primary(
        p,
        "保存新密码",
        () -> {
          String a = secret(old), b = secret(first);
          if (b.length() < 8 || !secret(again).equals(b))
            throw new IllegalArgumentException("新密码至少 8 位且两次需一致");
          if (remote())
            submitForm(
                "/settings/password",
                "/settings",
                "old_password",
                a,
                "new_password",
                b,
                "new_password2",
                b);
          else
            task(
                "重新加密",
                () -> {
                  vault.rekey(a, b, profile);
                  return true;
                },
                ok -> {
                  close();
                  say("本机密码已更新");
                });
        });
  }

  void editProfile(String html) {
    LinearLayout p = panel("个人资料");
    EditText display = field(p, "昵称", valueOfField(html, "display_name")),
        user = field(p, "用户名", valueOfField(html, "username")),
        email = field(p, "邮箱", valueOfField(html, "email"));
    primary(
        p,
        "保存个人资料",
        () -> {
          String who = must(user), nick = must(display), mail = str(email);
          task(
              "保存中",
              () ->
                  api.post(
                      "/settings/profile",
                      formData("display_name", nick, "username", who, "email", mail),
                      "/settings"),
              r -> {
                put(book, "user", who);
                render();
                say("资料已更新");
              });
        });
    secondary(p, "选择并上传头像", () -> pickFile("image/*", 31));
    secondary(
        p,
        "移除头像",
        () ->
            prompt(
                "清除头像",
                "恢复默认头像？",
                "清除",
                () ->
                    task(
                        "清除中",
                        () -> api.sessionJson("/settings", "/settings/avatar/clear", obj()),
                        r -> {
                          close();
                          say("头像已清除");
                        })));
  }

  void registerServer(String host) {
    LinearLayout p = panel("注册服务端账号");
    note(p, host + "\n由站点决定是否开放注册。");
    EditText user = field(p, "服务端用户名", ""),
        name = field(p, "昵称（可选）", ""),
        email = field(p, "邮箱（可选）", "");
    EditText pw = password(p, "设置服务端密码"), again = password(p, "再次输入服务端密码");
    primary(
        p,
        "提交注册",
        () -> {
          String a = must(user), b = str(name), c = str(email), d = secret(pw);
          if (d.length() < 6 || !secret(again).equals(d))
            throw new IllegalArgumentException("密码至少 6 位且两次需一致");
          task(
              "注册中",
              () -> {
                Http http = new Http(host);
                String page = http.fetch("/register");
                http.form(
                    "/register",
                    formData(
                        "_csrf",
                        HomeApi.csrf(page),
                        "username",
                        a,
                        "display_name",
                        b,
                        "email",
                        c,
                        "password",
                        d,
                        "password2",
                        d));
                return true;
              },
              ok -> {
                serverForm(host);
                say("已注册，请使用新账号登录");
              });
        });
  }

  void tokens() {
    task(
        "读取令牌",
        () -> api.page("/settings"),
        html -> {
          LinearLayout p = panel("开放 API 令牌");
          EditText label = field(p, "令牌名称", "");
          primary(
              p,
              "为当前账本创建令牌",
              () -> {
                String name = must(label);
                prompt(
                    "创建新令牌",
                    "持有者可按你的权限访问「" + name(book) + "」。",
                    "确认创建",
                    () ->
                        task(
                            "创建中",
                            () ->
                                api.post(
                                    "/settings/api-tokens", formData("name", name), "/settings"),
                            result -> {
                              String token =
                                  plain(
                                      result,
                                      "id=\"new-token-value\"[^>]*data-token=\"(hl_[a-zA-Z0-9_-]+)\"");
                              if (token.isEmpty()) {
                                say("未获取令牌，请在服务端核对");
                                return;
                              }
                              LinearLayout q = panel("仅显示一次");
                              note(q, "长按选择并复制，请妥善保管。");
                              TextView v = text(q, token, 15, ink, true);
                              v.setTextIsSelectable(true);
                              secondary(q, "完成", this::tokens);
                            }));
              });
          for (String row : html.split("<tr(?:\\s[^>]*)?>")) {
            String id = plain(row, "action=\"/settings/api-tokens/([0-9]+)/revoke\"");
            if (id.isEmpty()) continue;
            String title = plain(row, "<td>([^<]+)</td>"),
                suffix = plain(row, "<td class=\"mono\">([^<]+)</td>");
            option(
                p,
                "i_lock",
                first(title, "令牌") + "  " + suffix,
                id.equals(api.tokenId) ? "当前设备" : "点击吊销",
                () ->
                    prompt(
                        "吊销令牌",
                        title + "  " + suffix + " 将立即失效。",
                        "吊销",
                        () ->
                            task(
                                "正在吊销",
                                () ->
                                    api.post(
                                        "/settings/api-tokens/" + id + "/revoke", "", "/settings"),
                                r -> {
                                  if (id.equals(api.tokenId)) logout();
                                  else tokens();
                                })));
          }
        });
  }

  void chooseServerBook() {
    task(
        "加载账本",
        () -> {
          api.parseLedgers(api.page("/ledgers"));
          return new LinkedHashMap<>(api.ledgers);
        },
        books -> {
          LinearLayout p = panel("切换账本");
          note(p, "切换时会为目标账本创建新设备令牌。");
          for (Map.Entry<String, String> e : books.entrySet()) {
            boolean selected = e.getKey().equals(id(book));
            option(
                p,
                "book",
                e.getValue(),
                selected ? "当前使用" : "",
                selected
                    ? null
                    : () ->
                        prompt(
                            "授权并切换",
                            e.getValue(),
                            "切换",
                            () ->
                                task(
                                    "授权中",
                                    () -> {
                                      HomeApi next = new HomeApi(api.client.base);
                                      next.client.cookie = api.session.cookie;
                                      next.parseLedgers(next.client.fetch("/settings"));
                                      next.authorize(e.getKey());
                                      return next;
                                    },
                                    next -> connect(next, prefs.getBoolean("remembered", false)))));
          }
        });
  }

  void join() {
    LinearLayout p = panel("加入共享账本");
    EditText invite = field(p, "邀请码或邀请链接", "");
    primary(
        p,
        "查看邀请",
        () -> {
          String input = must(invite),
              code =
                  input.startsWith(api.client.base + "/join/")
                      ? input.substring((api.client.base + "/join/").length())
                      : input;
          if (!code.matches("[A-Za-z0-9_-]{5,120}"))
            throw new IllegalArgumentException("请检查邀请码及站点地址");
          task(
              "读取邀请",
              () -> api.session.fetch("/join/" + code),
              html -> {
                String title = plain(html, "<h[12][^>]*>([^<]+)");
                prompt(
                    "加入共享账本",
                    first(title, "请确认接受邀请") + " · " + code.substring(0, 5) + "…",
                    "加入",
                    () ->
                        task(
                            "正在加入",
                            () -> {
                              api.session.form(
                                  "/join/" + code, formData("_csrf", HomeApi.csrf(html)));
                              api.session.form(
                                  "/ledgers/switch",
                                  formData("_csrf", api.csrf, "ledger_id", id(book)));
                              return true;
                            },
                            r -> chooseServerBook()));
              });
        });
  }

  void serverBooks() {
    task(
        "读取账本",
        () -> api.page("/ledgers"),
        html -> {
          LinearLayout p = panel("管理服务端账本");
          primary(p, "新建服务端账本", () -> bookEdit("", "", "", false, false));
          for (String chunk : html.split("id=\"edit-")) {
            String key = plain(chunk, "^([0-9]+)\"");
            if (key.isEmpty()) continue;
            String title = valueOfField(chunk, "name"), memo = valueOfField(chunk, "note");
            boolean owner = chunk.contains("/ledgers/" + key + "/delete");
            String state =
                plain(
                    html,
                    "action=\"/ledgers/"
                        + key
                        + "/archive\"[^>]*>.*?<button[^>]*>([^<]*)</button>");
            option(
                p,
                "book",
                title,
                key.equals(id(book)) ? "当前账本" : state.contains("取消归档") ? "已归档" : "管理",
                () -> bookEdit(key, title, memo, owner, state.contains("取消归档")));
          }
        });
  }

  void bookEdit(String key, String title, String memo, boolean owner, boolean archived) {
    boolean create = key.isEmpty();
    LinearLayout p = panel(create ? "新建服务端账本" : "编辑账本");
    EditText label = field(p, "账本名称", title), note = field(p, "备注（可选）", memo);
    String[] kind = {create ? "personal" : ""},
        types = {"personal", "family", "travel", "business", "project"},
        names = {"个人", "家庭", "旅行", "生意", "项目"};
    TextView type = secondary(p, create ? "用途 · 个人" : "更改用途", () -> {});
    click(
        type,
        () ->
            choose(
                "账本用途",
                names,
                i -> {
                  kind[0] = types[i];
                  type.setText(names[i]);
                }));
    CheckBox defaults = create ? check(p, "添加默认账户", true) : null;
    primary(
        p,
        "保存账本",
        () -> {
          String text = must(label), remark = str(note);
          boolean init = create && defaults.isChecked();
          task(
              "保存账本",
              () -> {
                String args =
                    formData(
                        "name",
                        text,
                        "note",
                        remark,
                        "kind",
                        kind[0],
                        "with_default_accounts",
                        init ? "1" : "0");
                if (create) {
                  api.page("/ledgers");
                  api.session.form("/ledgers", "_csrf=" + Http.enc(api.csrf) + "&" + args);
                  api.session.form(
                      "/ledgers/switch", formData("_csrf", api.csrf, "ledger_id", id(book)));
                  api.page("/ledgers");
                } else api.post("/ledgers/" + key, args, "/ledgers");
                return true;
              },
              ok -> {
                if (create) chooseServerBook();
                else {
                  if (key.equals(id(book))) {
                    put(api.creds, "name", text);
                    put(book, "name", text);
                  }
                  render();
                  say("账本已更新");
                }
              });
        });
    if (create) return;
    if (id(book).equals(key)) {
      note(p, "请先切换到其他账本，再归档或删除本账本。");
      return;
    }
    String action = archived ? "恢复" : "归档";
    secondary(
        p,
        action + "账本",
        () ->
            prompt(
                action + "账本",
                title,
                action,
                () ->
                    task(
                        "处理中",
                        () -> api.post("/ledgers/" + key + "/archive", "", "/ledgers"),
                        x -> serverBooks())));
    if (owner)
      secondary(
          p,
          "永久删除账本",
          () ->
              confirmName(
                  "删除账本",
                  title,
                  "将永久删除该账本的全部记录、账户和附件。",
                  () -> submitForm("/ledgers/" + key + "/delete", "/ledgers", "confirm", title)));
  }

  void confirmName(String title, String expected, String warning, Runnable action) {
    LinearLayout p = panel(title);
    note(p, warning + "\n输入「" + expected + "」确认。");
    EditText name = field(p, "输入完整名称", "");
    primary(
        p,
        "继续",
        () -> {
          if (!must(name).equals(expected)) throw new IllegalArgumentException("名称不一致");
          prompt(title, warning, "确认", action);
        });
  }

  void administration() {
    LinearLayout p = panel("站点管理");
    if (!session()) {
      primary(p, "验证账号后管理", this::unlockSession);
      return;
    }
    if (readOnly()) {
      note(p, "当前连接只读。");
      return;
    }
    option(
        p,
        "server",
        "站点设置",
        "站点名称、注册与登录",
        () -> task("加载设置", () -> api.page("/settings"), this::siteForm));
    option(
        p,
        "spark",
        "AI 服务",
        "识别模型与连接测试",
        () -> task("读取配置", () -> api.api("settings", null).getJSONObject("ai"), this::modelForm));
    option(p, "mine", "用户管理", "", () -> task("读取用户", () -> api.page("/settings"), this::users));
    option(
        p,
        "clock",
        "立即执行计划任务",
        "同步检查全站到期项目",
        () ->
            prompt(
                "执行计划任务",
                "将执行站点已到期的周期任务。",
                "执行",
                () ->
                    task(
                        "执行中",
                        () -> api.post("/admin/run-scheduler", "", "/settings"),
                        r -> refresh(true, () -> say("计划任务已执行")))));
    option(
        p, "device", "数据库备份与恢复", "所有用户与账本", () -> withParent(this::administration, this::backups));
  }

  void backups() {
    if (!siteAdmin() || !session()) return;
    LinearLayout p = panel("站点数据库");
    note(p, "数据库含所有用户的账户与账务数据，不含外部上传文件。请保存到可信位置。");
    primary(p, "下载数据库备份", () -> downloadFile("/backup/db", ".db"));
    secondary(p, "从数据库文件恢复", () -> pickFile("*/*", 32));
    note(p, "本机下载上限 24 MiB，恢复上限 16 MiB。较大文件请在网页端处理。");
  }

  void downloadFile(String path, String ext) {
    task(
        "读取文件",
        () -> {
          api.page("/export");
          byte[] data = api.session.download(path);
          if (ext.equals(".json")
              && !id(json(new String(data, UTF_8)).optJSONObject("ledger")).equals(id(book)))
            throw new IOException("账本已变化");
          return data;
        },
        data -> export("HomeLedger-" + today() + ext, data));
  }

  void siteForm(String page) {
    LinearLayout p = panel("站点设置");
    EditText title = field(p, "站点名称", valueOfField(page, "site.name"));
    String code =
        plain(
            page,
            "name=\"site.currency\"[^>]*>(?:(?!</select>).)*?<option"
                + " value=\"([^\"]+)\"\\s+selected");
    String[] currency = {code};
    TextView choose = secondary(p, "默认币种  ·  " + first(code, "保持不变"), () -> {});
    click(
        choose,
        () ->
            choose(
                "默认币种",
                CURRENCIES,
                i -> {
                  currency[0] = CURRENCIES[i];
                  choose.setText("默认币种  ·  " + currency[0]);
                }));
    CheckBox register =
        check(
            p,
            "允许自行注册",
            Pattern.compile("name=\"site.allow_register\"[^>]*checked").matcher(page).find());
    note(p, "登录连续失败次数上限（3–50）");
    EditText limit = number(p, "失败上限", valueOfField(page, "security.login_max_fail"));
    primary(
        p,
        "保存站点设置",
        () -> {
          int value = Integer.parseInt(must(limit));
          if (value < 3 || value > 50) throw new IllegalArgumentException("请填写 3–50");
          JSONObject data =
              obj(
                  "site_name",
                  must(title),
                  "allow_register",
                  register.isChecked(),
                  "login_max_fail",
                  value);
          if (!currency[0].isEmpty()) put(data, "currency", currency[0]);
          prompt(
              "修改站点设置",
              "会影响本站所有用户。",
              "保存",
              () ->
                  task(
                      "保存中",
                      () -> api.api("settings/site", data),
                      r -> {
                        close();
                        say("站点设置已保存");
                      }));
        });
  }

  void modelForm(JSONObject ai) {
    LinearLayout p = panel("AI 服务");
    CheckBox enabled = check(p, "启用 AI", yes(ai, "enabled")),
        vision = check(p, "图片识别", yes(ai, "vision"));
    EditText url = field(p, "模型服务地址", s(ai, "base_url")), model = field(p, "模型名称", s(ai, "model"));
    EditText key = password(p, yes(ai, "api_key_set") ? "已配置密钥，留空保留" : "API 密钥");
    secondary(
        p,
        "选择可用模型",
        () -> {
          String base = must(url), token = secret(key);
          if (!base.equals(s(ai, "base_url")) && yes(ai, "api_key_set"))
            throw new IllegalArgumentException("请先保存新地址及密钥，再读取模型");
          JSONObject req = obj("base_url", base);
          if (!token.isEmpty()) put(req, "api_key", token);
          task(
              "读取模型",
              () -> api.sessionJson("/settings", "/api/ai/models", req),
              res -> {
                List<JSONObject> models = list(res, "models");
                if (models.isEmpty()) {
                  say("未返回模型，请手动填写");
                  return;
                }
                String[] names = new String[models.size()];
                for (int i = 0; i < names.length; i++)
                  names[i] = id(models.get(i)) + (yes(models.get(i), "vision") ? "  ·  图片" : "");
                choose("可用模型", names, i -> model.setText(id(models.get(i))));
              });
        });
    EditText timeout = number(p, "超时（毫秒）", first(s(ai, "timeout_ms"), "60000"));
    CheckBox auto = check(p, "网页端自动保存识别结果", yes(ai, "auto_save"));
    primary(
        p,
        "保存 AI 设置",
        () -> {
          String base = str(url), secret = secret(key);
          if (!base.equals(s(ai, "base_url")) && yes(ai, "api_key_set") && secret.isEmpty())
            throw new IllegalArgumentException("服务地址变化，请重新填写密钥");
          long ms = Long.parseLong(must(timeout));
          if (ms < 1000 || ms > 300000) throw new IllegalArgumentException("超时范围为 1000–300000 毫秒");
          JSONObject req =
              obj(
                  "base_url",
                  base,
                  "model",
                  str(model),
                  "enabled",
                  enabled.isChecked(),
                  "vision",
                  vision.isChecked(),
                  "timeout_ms",
                  ms,
                  "auto_save",
                  auto.isChecked());
          if (!secret.isEmpty()) put(req, "api_key", secret);
          prompt(
              "更新模型配置",
              "识别内容可能发送到 " + base + "。",
              "保存",
              () ->
                  task(
                      "保存中",
                      () -> api.api("settings/ai", req),
                      r -> {
                        close();
                        say("已保存模型配置");
                      }));
        });
    secondary(
        p,
        "测试已保存的连接",
        () ->
            task(
                "测试连接",
                () -> api.api("settings/ai/test", obj()),
                r -> say(first(s(r, "message"), "连接成功"))));
  }

  void users(String page) {
    LinearLayout p = panel("站点用户");
    for (String block : page.split("<tr(?:\\s[^>]*)?>")) {
      String username = plain(block, "class=\"tiny muted mono\">@([^<]+)"),
          key = plain(block, "action=\"/admin/users/([0-9]+)\"");
      if (username.isEmpty()) continue;
      String role = block.contains("value=\"demote\"") ? "取消管理员" : "设为管理员",
          status = block.contains("value=\"disable\"") ? "禁用" : "启用";
      option(
          p,
          "mine",
          username,
          key.isEmpty()
              ? "当前用户"
              : (role.equals("取消管理员") ? "管理员" : "普通用户")
                  + " · "
                  + (status.equals("禁用") ? "正常" : "已停用"),
          key.isEmpty()
              ? null
              : () -> {
                LinearLayout q = panel(username);
                for (String label : new String[] {role, status}) {
                  String act =
                      label.equals("取消管理员")
                          ? "demote"
                          : label.equals("设为管理员")
                              ? "promote"
                              : label.equals("禁用") ? "disable" : "enable";
                  secondary(
                      q,
                      label,
                      () ->
                          prompt(
                              "变更权限",
                              label + " · " + username,
                              "确认",
                              () -> submitForm("/admin/users/" + key, "/settings", "action", act)));
                }
                EditText pw = password(q, "临时密码（至少 8 位）");
                secondary(
                    q,
                    "重置密码",
                    () -> {
                      String value = secret(pw).trim();
                      if (value.length() < 8) throw new IllegalArgumentException("至少 8 位");
                      prompt(
                          "重置密码",
                          username + " 的所有会话将失效。",
                          "重置",
                          () ->
                              submitForm(
                                  "/admin/users/" + key,
                                  "/settings",
                                  "action",
                                  "reset",
                                  "new_password",
                                  value));
                    });
                secondary(
                    q,
                    "删除用户",
                    () ->
                        confirmName(
                            "删除用户",
                            username,
                            "这将移交或删除该用户拥有的账本，操作不可撤销。",
                            () ->
                                submitForm(
                                    "/admin/users/" + key, "/settings", "action", "delete")));
              });
    }
  }

  void attachments() {
    if (session()) {
      gallery(1);
      return;
    }
    LinearLayout p = panel("票据与附件");
    int count = 0;
    for (JSONObject t : transactions(book, "", false)) {
      if (s(t, "receipt").isEmpty() && list(t, "images").isEmpty()) continue;
      count++;
      option(p, txArt(t), title(t), s(t, "txn_date") + "   " + yuan(amount(t)), () -> detail(t));
    }
    if (count == 0) note(p, "暂无票据。");
    if (remote()) secondary(p, "验证账号后查看全部附件", this::unlockSession);
    else note(p, "在记账页点「更多」添加票据照片。");
  }

  void gallery(int page) {
    task(
        "读取附件",
        () -> api.page("/attachments?page=" + page),
        html -> {
          LinearLayout p = panel("服务端票据");
          int count = 0;
          for (String part : html.split("<figure>")) {
            String entry = part.split("</figure>", 2)[0];
            String id = plain(entry, "action=\"/attachments/([0-9]+)/delete\"");
            if (id.isEmpty()) continue;
            count++;
            String txn = plain(entry, "href=\"/transactions/([0-9]+)/edit\""),
                label = plain(entry, "<b>([^<]+)</b>"),
                desc = plain(entry, "class=\"tiny\">([^<]+)");
            option(
                p,
                "camera",
                label + "   " + plain(entry, "<div>([^<]+)</div>"),
                desc,
                () -> {
                  LinearLayout q = panel("账单截图");
                  primary(q, "查看图片", () -> showAttachment(id));
                  if (!txn.isEmpty()) secondary(q, "查看交易", () -> detail(obj("id", txn)));
                  if (!readOnly())
                    secondary(
                        q,
                        "删除图片",
                        () ->
                            prompt(
                                "删除截图",
                                "仅移除附件，保留已关联的账单。",
                                "删除",
                                () ->
                                    task(
                                        "删除中",
                                        () ->
                                            api.sessionJson(
                                                "/attachments",
                                                "/attachments/" + id + "/delete",
                                                obj("_json", "1")),
                                        ok -> gallery(page))));
                });
          }
          if (count == 0) note(p, "没有可显示的附件。");
          if (page > 1) secondary(p, "上一页", () -> gallery(page - 1));
          if (html.contains("/attachments?page=" + (page + 1) + "\""))
            secondary(p, "下一页", () -> gallery(page + 1));
        });
  }

  void importPreview(Csv.Preview preview) {
    List<JSONObject> rows = preview.rows;
    LinearLayout p = panel("本机导入预览");
    note(
        p,
        "可导入 "
            + rows.size()
            + " 笔   重复 "
            + preview.duplicates
            + " 笔   跳过 "
            + preview.skipped
            + " 笔");
    if (rows.isEmpty()) {
      note(p, "无新记录。中性收支、缺少转账账户或外币折算金额的行会跳过。");
      return;
    }
    heading(p, "收入 " + yuan(sum(rows, 1)) + "   支出 " + yuan(sum(rows, -1)));
    String[] fallback = {""};
    if (preview.unmapped > 0) {
      TextView pick = secondary(p, preview.unmapped + " 笔未匹配，请指定入账账户", () -> {});
      click(
          pick,
          () ->
              chooseRow(
                  "accounts",
                  "指定账户",
                  r -> {
                    fallback[0] = id(r);
                    pick.setText("未匹配账单 → " + name(r));
                  }));
    }
    primary(
        p,
        "确认导入 " + rows.size() + " 笔",
        () -> {
          if (preview.unmapped > 0 && fallback[0].isEmpty())
            throw new IllegalArgumentException("请先指定账户");
          commit(
              "",
              null,
              b -> {
                Set<String> names = new HashSet<>();
                for (JSONObject t : list(b, "tags")) names.add(name(t));
                for (JSONObject r : rows) {
                  if (s(r, "account_id").isEmpty()) put(r, "account_id", fallback[0]);
                  add(b, "transactions", r);
                  for (String tag : s(r, "tags").split("[\\s,，]+"))
                    if (!tag.isEmpty() && names.add(tag)) add(b, "tags", obj("name", tag));
                }
              },
              () -> say("已导入 " + rows.size() + " 笔"));
        });
    note(p, "按编号或相同行去重，预览前 30 笔。请检查金额和交易方向。");
    for (JSONObject r : rows.subList(0, Math.min(rows.size(), 30)))
      option(
          p,
          txArt(r),
          title(r),
          s(r, "txn_date") + " · " + LABELS[kind(r)] + " " + yuan(amount(r)),
          null);
  }
}
