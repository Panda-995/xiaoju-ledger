package app.homeledger;

import java.io.*;
import java.math.*;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.*;
import org.json.*;

final class Ledger {
  static final String[] TYPES = {
    "expense",
    "income",
    "transfer",
    "lend",
    "borrow",
    "repay_receive",
    "repay_pay",
    "reimburse",
    "refund",
    "fee",
    "interest",
    "invest_buy",
    "invest_sell",
    "adjust"
  };
  static final String[] LABELS = {
    "支出", "收入", "转账", "借出", "借入", "收回借款", "偿还借款", "报销入账", "退款", "手续费", "利息收入", "投资买入", "投资卖出",
    "余额调整"
  };
  static final String[] TABLES = {
    "accounts",
    "categories",
    "transactions",
    "tags",
    "budgets",
    "goals",
    "subscriptions",
    "rules",
    "debts"
  };
  static final String[] CURRENCIES = {
    "CNY", "USD", "EUR", "HKD", "JPY", "GBP", "KRW", "SGD", "AUD", "CAD", "TWD"
  };
  static final String[] CATEGORY = {
    "餐饮", "交通", "购物", "咖啡", "居家", "娱乐", "健康", "其他", "工资", "奖金", "退款", "其他"
  };
  static final String[] ICONS = {
    "meal", "train", "bag", "tea", "house", "fun", "heart", "wallet", "coin", "coin", "swap",
    "wallet"
  };
  static final String[] DEFAULT_ACCOUNTS = {"微信钱包", "储蓄卡", "支付宝", "现金"};

  static JSONObject obj(Object... pairs) {
    JSONObject o = new JSONObject();
    for (int i = 0; i < pairs.length; i += 2) put(o, pairs[i].toString(), pairs[i + 1]);
    return o;
  }

  static void put(JSONObject o, String k, Object v) {
    try {
      o.put(k, v);
    } catch (JSONException e) {
      throw new IllegalArgumentException(e);
    }
  }

  static JSONObject json(String s) {
    try {
      return new JSONObject(s);
    } catch (Exception e) {
      throw new IllegalArgumentException("数据格式无法识别", e);
    }
  }

  static JSONObject copy(JSONObject o) {
    return json(o.toString());
  }

  static String s(JSONObject o, String key) {
    return o == null || o.isNull(key) ? "" : o.optString(key, "");
  }

  static long n(JSONObject o, String k) {
    return o == null ? 0 : o.optLong(k);
  }

  static boolean yes(JSONObject o, String k) {
    return o != null && (o.optBoolean(k) || o.optInt(k) == 1);
  }

  static String id(JSONObject o) {
    return s(o, "id");
  }

  static String uuid() {
    return UUID.randomUUID().toString();
  }

  static String name(JSONObject o) {
    return s(o, "name");
  }

  static String first(String... vals) {
    for (String v : vals) if (v != null && !v.trim().isEmpty()) return v;
    return "";
  }

  static List<JSONObject> list(JSONObject book, String table) {
    List<JSONObject> rows = new ArrayList<>();
    JSONArray a = book.optJSONArray(table);
    if (a != null)
      for (int i = 0; i < a.length(); i++) {
        JSONObject x = a.optJSONObject(i);
        if (x != null) rows.add(x);
      }
    return rows;
  }

  static void add(JSONObject b, String t, JSONObject row) {
    JSONArray a = b.optJSONArray(t);
    if (a == null) {
      a = new JSONArray();
      put(b, t, a);
    }
    if (id(row).isEmpty()) put(row, "id", uuid());
    a.put(row);
  }

  static JSONObject get(JSONObject b, String t, String row) {
    if (row.isEmpty()) return null;
    for (JSONObject x : list(b, t)) if (row.equals(id(x))) return x;
    return null;
  }

  static void remove(JSONObject b, String t, String row) {
    JSONArray a = b.optJSONArray(t);
    if (a == null) return;
    for (int i = a.length() - 1; i >= 0; i--) if (row.equals(id(a.optJSONObject(i)))) a.remove(i);
  }

  static void upsert(JSONObject b, String t, JSONObject row) {
    remove(b, t, id(row));
    add(b, t, row);
  }

  static String today() {
    return LocalDate.now().toString();
  }

  static JSONObject createBook(String title) {
    JSONObject b = obj("id", uuid(), "name", title, "currency", "CNY", "schema", 1);
    for (String t : TABLES) put(b, t, new JSONArray());
    for (int i = 0; i < 4; i++)
      add(
          b,
          "accounts",
          obj(
              "name",
              DEFAULT_ACCOUNTS[i],
              "id",
              "a" + i,
              "type",
              new String[] {"virtual", "debit", "virtual", "cash"}[i],
              "initial_cents",
              0,
              "currency",
              "CNY"));
    for (int i = 0; i < CATEGORY.length; i++)
      add(
          b,
          "categories",
          obj(
              "name",
              CATEGORY[i],
              "id",
              "c" + i,
              "kind",
              i < 8 ? "expense" : "income",
              "art",
              ICONS[i]));
    return b;
  }

  static final String[] ART_KEYS = {
    "meal", "train", "bag", "tea", "house", "fun", "heart", "wallet", "coin", "swap"
  };
  static final String[] SYMBOLS = {"🍜", "🚇", "🛍️", "☕", "🏡", "🎮", "❤️", "👛", "🪙", "🔄"};

  static String remoteIcon(String key) {
    return SYMBOLS[index(ART_KEYS, key)];
  }

  static String icon(JSONObject cat) {
    if (!s(cat, "art").isEmpty()) return s(cat, "art");
    for (int i = 0; i < SYMBOLS.length; i++)
      if (SYMBOLS[i].equals(s(cat, "icon"))) return ART_KEYS[i];
    String text = name(cat) + s(cat, "path");
    for (int i = 0; i < CATEGORY.length; i++) if (text.contains(CATEGORY[i])) return ICONS[i];
    if (text.matches(".*(餐|饭|食|饮|菜|吃).*")) return "meal";
    if (text.matches(".*(打车|公交|地铁|行车|油费).*")) return "train";
    if (text.matches(".*(医|药|病).*")) return "heart";
    if (text.matches(".*(家|房|水电).*")) return "house";
    return "income".equals(s(cat, "kind")) ? "coin" : "bag";
  }

  static int index(String[] vals, String key) {
    return Math.max(0, Arrays.asList(vals).indexOf(key));
  }

  static int kind(JSONObject row) {
    return index(TYPES, s(row, "type"));
  }

  static boolean dual(int k) {
    return k == 2 || k == 11 || k == 12;
  }

  static int direction(int k) {
    return k == 0 || k == 9 ? -1 : k == 1 || k == 7 || k == 8 || k == 10 ? 1 : 0;
  }

  static int effect(int k) {
    return k == 0 || k == 3 || k == 6 || k == 9 || k == 2 || k == 11 ? -1 : 1;
  }

  static long cents(String v) {
    try {
      return new BigDecimal(v.trim().replace(",", ""))
          .movePointRight(2)
          .setScale(0, RoundingMode.HALF_UP)
          .longValueExact();
    } catch (Exception e) {
      throw new IllegalArgumentException("请检查金额");
    }
  }

  static String price(long a) {
    return BigDecimal.valueOf(a, 2).toPlainString();
  }

  static String cash(long a) {
    return String.format(Locale.US, "%,.2f", BigDecimal.valueOf(a, 2));
  }

  static long amount(JSONObject t) {
    return t.optLong("amount_base_cents", n(t, "amount_cents"));
  }

  static String title(JSONObject r) {
    return first(s(r, "merchant"), s(r, "note"), s(r, "category"), LABELS[kind(r)]);
  }

  static String account(JSONObject b, JSONObject r) {
    return first(name(get(b, "accounts", s(r, "account_id"))), s(r, "account"), "未指定账户");
  }

  static void rebuildLoans(JSONObject b) {
    Map<String, JSONObject> loans = new LinkedHashMap<>();
    for (JSONObject r : list(b, "transactions")) {
      int k = kind(r);
      if (yes(r, "deleted") || k < 3 || k > 6) continue;
      String who = first(s(r, "merchant"), s(r, "note"), "其他"),
          side = k == 3 || k == 5 ? "receivable" : "payable",
          key = side + "-" + who;
      JSONObject d =
          loans.computeIfAbsent(key, x -> obj("id", key, "counterparty", who, "direction", side));
      put(d, "balance_cents", n(d, "balance_cents") + (k <= 4 ? amount(r) : -amount(r)));
      put(d, "account_id", s(r, "account_id"));
      if (!s(r, "due_date").isEmpty()) put(d, "due_date", s(r, "due_date"));
    }
    put(b, "debts", new JSONArray());
    for (JSONObject d : loans.values()) {
      put(d, "balance_cents", Math.max(0L, n(d, "balance_cents")));
      put(d, "status", n(d, "balance_cents") > 0 ? "open" : "closed");
      add(b, "debts", d);
    }
  }

  static void recalc(JSONObject b) {
    rebuildLoans(b);
    Map<String, String> paid = new HashMap<>();
    for (JSONObject t : list(b, "transactions")) {
      JSONArray ids = t.optJSONArray("reimburses");
      if (ids == null) continue;
      for (int j = 0; j < ids.length(); j++) {
        String ref = ids.optString(j);
        if (yes(t, "deleted")) {
          if (!paid.containsKey(ref)) paid.put(ref, "");
        } else if (!first(paid.get(ref)).isEmpty())
          throw new IllegalArgumentException("同一笔支出不能重复报销");
        else paid.put(ref, s(t, "txn_date"));
      }
    }
    for (JSONObject t : list(b, "transactions"))
      if (paid.containsKey(id(t))) put(t, "reimbursed_at", paid.get(id(t)));
    Map<String, Long> map = new HashMap<>();
    for (JSONObject a : list(b, "accounts")) map.put(id(a), n(a, "initial_cents"));
    for (JSONObject t : list(b, "transactions")) {
      if (yes(t, "deleted")) continue;
      int k = kind(t);
      String a = s(t, "account_id"), to = s(t, "to_account_id");
      long d = effect(k) * amount(t);
      if (map.containsKey(a)) map.put(a, map.get(a) + d);
      if (dual(k) && map.containsKey(to)) map.put(to, map.get(to) - d);
    }
    for (JSONObject a : list(b, "accounts")) put(a, "balance_cents", map.get(id(a)));
  }

  static List<JSONObject> transactions(JSONObject book, String prefix, boolean trash) {
    List<JSONObject> rows = list(book, "transactions");
    rows.removeIf(t -> !s(t, "txn_date").startsWith(prefix) || yes(t, "deleted") != trash);
    rows.sort(
        (a, b) -> (s(b, "txn_date") + s(b, "time")).compareTo(s(a, "txn_date") + s(a, "time")));
    return rows;
  }

  static long sum(List<JSONObject> rows, int direction) {
    long r = 0;
    for (JSONObject x : rows) if (direction(kind(x)) == direction) r += amount(x);
    return r;
  }

  static String now() {
    return LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm:ss.SSS"));
  }

  static void valid(JSONObject b) {
    if (b.optInt("schema") != 1 || id(b).isEmpty() || name(b).isEmpty())
      throw new IllegalArgumentException("不支持的账本格式");
    for (String table : TABLES) {
      JSONArray a = b.optJSONArray(table);
      if (a == null) throw new IllegalArgumentException("账本缺少 " + table);
      Set<String> seen = new HashSet<>();
      for (int i = 0; i < a.length(); i++) {
        JSONObject r = a.optJSONObject(i);
        if (r == null || id(r).isEmpty() || !seen.add(id(r)))
          throw new IllegalArgumentException("账本记录不完整或重复");
      }
    }
    for (JSONObject t : list(b, "transactions")) {
      LocalDate.parse(s(t, "txn_date"));
      if (!Arrays.asList(TYPES).contains(s(t, "type")))
        throw new IllegalArgumentException("未知账单类型");
    }
  }

  static void advance(JSONObject row) {
    boolean rule = !s(row, "next_run_at").isEmpty();
    String key = rule ? "next_run_at" : "next_charge_at";
    LocalDate d = LocalDate.parse(s(row, key));
    String cycle = s(row, rule ? "frequency" : "cycle");
    int step = Math.max(1, row.optInt(rule ? "interval_n" : "cycle_n", 1));
    int anchor = row.optInt("anchor_day", row.optInt("day_of_month", d.getDayOfMonth()));
    if (!row.has("anchor_day")) put(row, "anchor_day", anchor);
    switch (cycle) {
      case "daily":
        d = d.plusDays(step);
        break;
      case "weekly":
        d = d.plusWeeks(step);
        break;
      default:
        d =
            d.plusMonths(
                step
                    * (cycle.equals("yearly")
                        ? 12
                        : cycle.equals("quarterly") ? 3 : cycle.equals("half_yearly") ? 6 : 1));
        d = d.withDayOfMonth(Math.min(Math.max(anchor, 1), d.lengthOfMonth()));
    }
    put(row, key, d.toString());
  }

  static int due(JSONObject b) {
    int count = 0;
    for (String table : new String[] {"rules", "subscriptions"})
      for (JSONObject r : list(b, table)) {
        boolean recurring = table.equals("rules");
        if (recurring
            ? !yes(r, "is_active") || !yes(r, "auto_post")
            : !s(r, "status").matches("active|trial") || !yes(r, "auto_renew")) continue;
        if (get(b, "accounts", s(r, "account_id")) == null) continue;
        String field = recurring ? "next_run_at" : "next_charge_at";
        for (int i = 0;
            i < 60 && !s(r, field).isEmpty() && s(r, field).compareTo(today()) <= 0;
            i++) {
          String date = s(r, field), tid = "auto-" + id(r) + "-" + date;
          if (get(b, "transactions", tid) == null) {
            add(
                b,
                "transactions",
                obj(
                    "id",
                    tid,
                    "type",
                    first(s(r, "type"), "expense"),
                    "note",
                    name(r),
                    "txn_date",
                    date,
                    "time",
                    "00:00",
                    "amount_cents",
                    n(r, "amount_cents"),
                    "category_id",
                    s(r, "category_id"),
                    "account_id",
                    s(r, "account_id"),
                    "currency",
                    "CNY",
                    "source",
                    "automatic"));
            count++;
          }
          if (!recurring && "trial".equals(s(r, "status"))) put(r, "status", "active");
          advance(r);
        }
      }
    return count;
  }
}
