package app.homeledger;

import static app.homeledger.Ledger.*;

import java.io.*;
import java.math.*;
import java.nio.charset.StandardCharsets;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.*;
import org.json.*;

final class Csv {
  static final String HEAD = "编号,日期,类型,金额,币种,本币金额,账户,转入或投资账户,分类,商家,备注,标签,状态,待报销";

  static String cell(String val) {
    String safe = val.replace("\r", " ").replace("\n", " ");
    if (safe.matches("^[=+@\\-\\t].*")) safe = "'" + safe;
    return "\"" + safe.replace("\"", "\"\"") + "\"";
  }

  static byte[] encode(JSONObject b, String month) {
    StringBuilder csv = new StringBuilder("\ufeff" + HEAD + "\r\n");
    for (JSONObject t : transactions(b, month, false)) {
      String[] arr = {
        id(t),
        s(t, "txn_date"),
        LABELS[kind(t)],
        price(n(t, "amount_cents")),
        first(s(t, "currency"), "CNY"),
        price(amount(t)),
        account(b, t),
        first(s(t, "to_account"), name(get(b, "accounts", s(t, "to_account_id")))),
        first(name(get(b, "categories", s(t, "category_id"))), s(t, "category")),
        s(t, "merchant"),
        s(t, "note"),
        s(t, "tags"),
        s(t, "status"),
        yes(t, "is_reimbursable") ? "1" : "0"
      };
      for (int j = 0; j < arr.length; j++) {
        if (j > 0) csv.append(',');
        csv.append(j == 3 || j == 5 ? arr[j] : cell(arr[j]));
      }
      csv.append("\r\n");
    }
    return csv.toString().getBytes(StandardCharsets.UTF_8);
  }

  static List<String> fields(String line) {
    boolean quote = false;
    List<String> tokens = new ArrayList<>();
    StringBuilder word = new StringBuilder();
    for (int i = 0; i < line.length(); i++) {
      char ch = line.charAt(i);
      if (ch == '"') {
        if (quote && i + 1 < line.length() && line.charAt(i + 1) == '"') {
          word.append('"');
          i++;
        } else quote = !quote;
      } else if (ch == ',' && !quote) {
        tokens.add(word.toString());
        word.setLength(0);
      } else word.append(ch);
    }
    if (quote) throw new IllegalArgumentException("CSV 引号未闭合");
    tokens.add(word.toString());
    return tokens;
  }

  static String ref(JSONObject b, String key, String name, String cat) {
    for (JSONObject item : list(b, key))
      if (name(item).equals(name) && (cat == null || s(item, "kind").equals(cat))) return id(item);
    return "";
  }

  static List<JSONObject> parse(JSONObject b, String text) {
    String[] lines = text.replace("\ufeff", "").split("\\r?\\n");
    if (!lines[0].equals(HEAD)) throw new IllegalArgumentException("请选择 App 导出格式的 CSV");
    Set<String> seen = new HashSet<>();
    for (JSONObject t : list(b, "transactions")) seen.add(id(t));
    List<JSONObject> result = new ArrayList<>();
    for (int i = 1; i < lines.length; i++) {
      if (lines[i].trim().isEmpty()) continue;
      List<String> f = fields(lines[i]);
      if (f.size() != 14 || f.get(0).isEmpty() || !Arrays.asList(LABELS).contains(f.get(2)))
        throw new IllegalArgumentException("第 " + (i + 1) + " 行格式不正确");
      if (!seen.add(f.get(0))) continue;
      int k = index(LABELS, f.get(2));
      String acc = ref(b, "accounts", f.get(6), null), to = ref(b, "accounts", f.get(7), null);
      if (acc.isEmpty() || dual(k) && (to.isEmpty() || to.equals(acc)))
        throw new IllegalArgumentException("第 " + (i + 1) + " 行账户未匹配，请先建立同名账户");
      String cat = ref(b, "categories", f.get(8), direction(k) > 0 ? "income" : "expense");
      long n = cents(f.get(3)), base = cents(f.get(5));
      if (k != 13 && (n <= 0 || base <= 0)) throw new IllegalArgumentException("金额错误");
      result.add(
          obj(
              "id",
              f.get(0),
              "txn_date",
              LocalDate.parse(f.get(1)).toString(),
              "type",
              TYPES[k],
              "amount_cents",
              n,
              "currency",
              f.get(4),
              "amount_base_cents",
              base,
              "account_id",
              acc,
              "to_account_id",
              to,
              "category_id",
              cat,
              "category",
              f.get(8),
              "merchant",
              f.get(9),
              "note",
              f.get(10),
              "tags",
              f.get(11),
              "status",
              f.get(12),
              "is_reimbursable",
              f.get(13).equals("1")));
    }
    return result;
  }

  static final class Preview {
    final List<JSONObject> rows = new ArrayList<>();
    int skipped, duplicates, unmapped;
  }

  static String column(List<String> data, List<String> headers, String... keys) {
    for (String key : keys) {
      int i = headers.indexOf(key);
      if (i >= 0 && i < data.size()) return data.get(i).trim();
    }
    return "";
  }

  static Preview readTable(JSONObject b, byte[] raw) {
    String source = new String(raw, StandardCharsets.UTF_8);
    if (source.indexOf('\ufffd') >= 0)
      source = new String(raw, java.nio.charset.Charset.forName("GB18030"));
    source = source.replace("\ufeff", "");
    Preview result = new Preview();
    if (source.startsWith(HEAD)) {
      result.rows.addAll(parse(b, source));
      return result;
    }
    List<String> columns = null;
    Set<String> seen = new HashSet<>();
    for (JSONObject row : list(b, "transactions")) seen.add(id(row));
    Map<String, Integer> repeat = new HashMap<>();
    for (String line : source.split("\\r?\\n")) {
      if (line.trim().isEmpty()) continue;
      if (columns == null) {
        String lower = line.toLowerCase(Locale.ROOT);
        if (!lower.contains("金额") && !lower.contains("amount")) continue;
        List<String> names = fields(lower);
        for (int j = 0; j < names.size(); j++)
          names.set(j, names.get(j).trim().replace("（", "(").replace("）", ")"));
        if (!Collections.disjoint(names, Arrays.asList("日期", "交易时间", "交易日期", "时间", "date"))
            && !Collections.disjoint(names, Arrays.asList("金额", "金额(元)", "amount")))
          columns = names;
        continue;
      }
      try {
        List<String> f = fields(line);
        String stamp = column(f, columns, "日期", "交易时间", "时间", "交易日期", "date").replace('/', '-');
        String key = column(f, columns, "type_key", "收/支", "收支类型", "类型", "type"),
            state = column(f, columns, "当前状态", "交易状态", "状态");
        String rawAmount =
            column(f, columns, "金额", "金额(元)", "amount").replace("¥", "").replace("￥", "").trim();
        int kind = Arrays.asList(TYPES).indexOf(key);
        if (kind < 0) kind = Arrays.asList(LABELS).indexOf(key);
        if (kind < 0
            || stamp.isEmpty()
            || rawAmount.isEmpty()
            || state.matches(".*(失败|关闭|已撤销|已取消|未支付).*")) {
          result.skipped++;
          continue;
        }
        String date =
            LocalDate.parse(
                    stamp.split("[ T]")[0],
                    DateTimeFormatter.ofPattern("uuuu-M-d")
                        .withResolverStyle(java.time.format.ResolverStyle.STRICT))
                .toString();
        String unique = column(f, columns, "交易单号", "交易号", "订单号", "编号", "id");
        int occurrence = repeat.getOrDefault(line, 0) + 1;
        repeat.put(line, occurrence);
        String id =
            "csv-"
                + UUID.nameUUIDFromBytes(
                    (unique.isEmpty() ? line + "#" + occurrence : unique)
                        .getBytes(StandardCharsets.UTF_8));
        String account = column(f, columns, "账户", "支付方式", "收/付款方式", "account"),
            a = ref(b, "accounts", account, null);
        if (a.isEmpty() && account.contains("零钱")) a = ref(b, "accounts", "微信钱包", null);
        String to = ref(b, "accounts", column(f, columns, "转入账户"), null);
        if (dual(kind) && (a.isEmpty() || to.isEmpty() || a.equals(to))) {
          result.skipped++;
          continue;
        }
        long value = cents(rawAmount);
        if (kind != 13) value = Math.abs(value);
        String curr = first(column(f, columns, "币种", "currency"), "CNY");
        String converted = column(f, columns, "折算金额", "本币金额");
        if ((converted.isEmpty() && !curr.equals("CNY")) || value == 0) {
          result.skipped++;
          continue;
        }
        long base = converted.isEmpty() ? value : cents(converted);
        if (kind != 13) base = Math.abs(base);
        String cat = column(f, columns, "分类", "交易分类", "交易类型", "category"),
            merchant = column(f, columns, "商家", "交易对方", "merchant");
        String category =
            ref(
                b,
                "categories",
                cat.substring(cat.lastIndexOf('/') + 1),
                direction(kind) > 0 ? "income" : "expense");
        if (base == 0
            || base == Long.MIN_VALUE
            || value == Long.MIN_VALUE
            || Long.signum(value) != Long.signum(base)) {
          result.skipped++;
          continue;
        }
        if (!seen.add(id)) {
          result.duplicates++;
          continue;
        }
        if (a.isEmpty()) result.unmapped++;
        result.rows.add(
            obj(
                "id",
                id,
                "type",
                TYPES[kind],
                "amount_cents",
                value,
                "currency",
                curr,
                "amount_base_cents",
                base,
                "txn_date",
                date,
                "time",
                stamp.length() >= 16 ? stamp.substring(11, 16) : "",
                "account_id",
                a,
                "to_account_id",
                to,
                "category",
                cat,
                "category_id",
                category,
                "member",
                column(f, columns, "成员"),
                "merchant",
                merchant,
                "note",
                first(column(f, columns, "备注", "note"), column(f, columns, "商品", "商品说明")),
                "tags",
                column(f, columns, "标签"),
                "status",
                "pending".equals(state) ? "pending" : "cleared",
                "source",
                "csv"));
      } catch (java.time.DateTimeException | IllegalArgumentException failure) {
        result.skipped++;
      }
    }
    if (columns == null) throw new IllegalArgumentException("未找到日期与金额列，请使用 CSV 格式");
    return result;
  }
}
