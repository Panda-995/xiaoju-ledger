package app.homeledger;

import static app.homeledger.Ledger.*;
import static java.nio.charset.StandardCharsets.UTF_8;

import java.io.*;
import java.math.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import org.json.*;

final class Sync {
  final Http client;
  final String pass, path;
  String etag;
  JSONObject remote;
  final ArrayList<String> conflicts = new ArrayList<>();

  Sync(JSONObject settings) throws Exception {
    client = new Http(s(settings, "url"));
    pass = s(settings, "pass");
    String file = s(settings, "file");
    if (!file.matches("[a-zA-Z0-9_-]{1,50}")) throw new IOException("同步文件名请使用字母、数字、下划线或短横线");
    if (pass.length() < 8) throw new IOException("请设置至少 8 位的独立同步口令");
    path = "/" + file + ".hlvault";
    client.auth =
        "Basic "
            + Base64.getEncoder()
                .encodeToString((s(settings, "user") + ":" + s(settings, "pwd")).getBytes(UTF_8));
  }

  void read() throws Exception {
    Http.Result response = client.request(path, "GET", null, null, null);
    if (response.code == 404) {
      etag = "*";
      remote = null;
      return;
    }
    remote = Vault.openBook(response.check(), pass);
    etag = response.etag;
  }

  void write(JSONObject b) throws Exception {
    valid(b);
    if (etag == null || etag.startsWith("W/") || etag.isEmpty())
      throw new IOException("服务器未提供强 ETag，已停止写入，避免覆盖其他设备");
    String sealed = Vault.sealBook(b, pass);
    client.request(path, "PUT", sealed, "application/octet-stream", etag).check();
  }

  static String canonical(Object raw) {
    if (raw instanceof JSONObject) {
      JSONObject o = (JSONObject) raw;
      TreeSet<String> keys = new TreeSet<>();
      Iterator<String> it = o.keys();
      while (it.hasNext()) keys.add(it.next());
      StringBuilder sb = new StringBuilder("{");
      for (String k : keys)
        sb.append(JSONObject.quote(k)).append(':').append(canonical(o.opt(k))).append(',');
      return sb.append('}').toString();
    }
    if (raw instanceof JSONArray) {
      JSONArray a = (JSONArray) raw;
      StringBuilder sb = new StringBuilder("[");
      for (int i = 0; i < a.length(); i++) sb.append(canonical(a.opt(i))).append(',');
      return sb.append(']').toString();
    }
    return raw instanceof String ? JSONObject.quote((String) raw) : String.valueOf(raw);
  }

  static Map<String, JSONObject> indexRows(JSONObject b, String t) {
    Map<String, JSONObject> result = new LinkedHashMap<>();
    if (b != null)
      for (JSONObject r : list(b, t)) {
        JSONObject item = copy(r);
        if (t.equals("accounts")) item.remove("balance_cents");
        result.put(id(r), item);
      }
    return result;
  }

  JSONObject pick(JSONObject a, JSONObject b, JSONObject c, boolean cloud, String key) {
    String base = canonical(a), left = canonical(b), right = canonical(c);
    if (left.equals(right) || base.equals(right)) return b;
    if (base.equals(left)) return c;
    conflicts.add(key + "　" + brief(b) + " / " + brief(c));
    return cloud ? c : b;
  }

  String brief(JSONObject r) {
    if (r == null || yes(r, "deleted")) return "已删除";
    return first(name(r), title(r)) + (r.has("amount_cents") ? " ¥" + cash(amount(r)) : "");
  }

  JSONObject merge(JSONObject base, JSONObject local, boolean preferRemote) throws Exception {
    conflicts.clear();
    if (remote == null) {
      if (base != null) throw new IOException("云端文件不见了，已暂停。请确认目录或改用新文件名");
      return copy(local);
    }
    if (!id(local).equals(id(remote))) throw new IOException("云端为另一本账，请选择「恢复为新账本」，或更换同步文件名");
    JSONObject merged = copy(local);
    JSONObject nm =
        pick(
            base == null ? null : obj("name", name(base)),
            obj("name", name(local)),
            obj("name", name(remote)),
            preferRemote,
            "账本名称");
    put(merged, "name", name(nm));
    for (String t : TABLES) {
      if (t.equals("debts"))
        continue; // Local loan balances are reconstructed from merged transactions.
      Map<String, JSONObject> a = indexRows(base, t),
          l = indexRows(local, t),
          r = indexRows(remote, t);
      Set<String> keys = new LinkedHashSet<>(l.keySet());
      keys.addAll(r.keySet());
      put(merged, t, new JSONArray());
      for (String k : keys) {
        JSONObject next = pick(a.get(k), l.get(k), r.get(k), preferRemote, t);
        if (next != null) add(merged, t, next);
      }
    }
    recalc(merged);
    valid(merged);
    return merged;
  }
}
