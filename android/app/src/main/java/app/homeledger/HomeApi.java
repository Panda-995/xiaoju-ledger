package app.homeledger;

import static app.homeledger.Ledger.*;

import java.io.*;
import java.math.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.regex.*;
import org.json.*;

final class HomeApi {
  final Http client;
  final JSONObject creds;
  final Map<String, String> ledgers = new LinkedHashMap<>();
  String csrf = "", tokenId = "";
  Http session; // Only available during a password login. No session cookies on disk.

  HomeApi(String url) throws Exception {
    client = new Http(url);
    creds = obj("base", client.base);
  }

  HomeApi(JSONObject saved) throws Exception {
    this(s(saved, "base"));
    use(s(saved, "token"), s(saved, "name"));
    put(creds, "lid", s(saved, "lid"));
  }

  static String extract(String text, String pattern) throws IOException {
    Matcher m = Pattern.compile(pattern).matcher(text);
    if (!m.find()) throw new IOException("此服务与 小橘记账登录格式不兼容，可改用开放 API 令牌");
    return m.group(1);
  }

  static String csrf(String html) throws IOException {
    return extract(html, "name=\"_csrf\" value=\"([^\"]+)\"");
  }

  void login(String username, String password) throws Exception {
    String token = csrf(client.fetch("/login"));
    client.form(
        "/login",
        "_csrf="
            + Http.enc(token)
            + "&username="
            + Http.enc(username)
            + "&password="
            + Http.enc(password));
    parseLedgers(client.fetch("/settings"));
  }

  void parseLedgers(String html) throws Exception {
    ledgers.clear();
    csrf = csrf(html);
    String menu = extract(html, "(?s)<select[^>]*name=\"ledger_id\"[^>]*>(.*?)</select>");
    Matcher m = Pattern.compile("<option value=\"([0-9]+)\"[^>]*>([^<]+)</option>").matcher(menu);
    while (m.find()) ledgers.put(m.group(1), m.group(2).replace("&amp;", "&").trim());
    if (ledgers.isEmpty()) throw new IOException("账号没有可用账本");
  }

  void authorize(String ledgerId) throws Exception {
    if (!ledgers.containsKey(ledgerId)) throw new IOException("未选择有效账本");
    client.form("/ledgers/switch", "ledger_id=" + ledgerId + "&_csrf=" + Http.enc(csrf));
    String html = client.fetch("/settings");
    csrf = csrf(html);
    if (!html.contains("value=\"" + ledgerId + "\" selected")) throw new IOException("账本切换未成功");
    String label = "Android-" + uuid().substring(0, 8);
    client.form("/settings/api-tokens", "name=" + label + "&_csrf=" + Http.enc(csrf));
    String result = client.fetch("/settings");
    String key = extract(result, "id=\"new-token-value\"[^>]+data-token=\"(hl_[a-zA-Z0-9_-]+)\"");
    Matcher token =
        Pattern.compile(
                "(?s)<tr[^>]*>(?:(?!</tr>).)*?"
                    + label
                    + "(?:(?!</tr>).)*?/settings/api-tokens/([0-9]+)/revoke")
            .matcher(result);
    if (token.find()) tokenId = token.group(1);
    session = new Http(client.base);
    session.cookie = client.cookie;
    client.cookie = "";
    use(key, ledgers.get(ledgerId));
    put(creds, "lid", ledgerId);
  }

  void use(String key, String label) throws Exception {
    if (!key.matches("hl_[A-Za-z0-9_-]{15,}")) throw new IOException("请输入小橘记账开放 API 令牌");
    client.auth = "Bearer " + key;
    put(creds, "token", key);
    put(creds, "name", label);
  }

  String page(String path) throws Exception {
    if (session == null) throw new IOException("请使用账号密码登录后重试");
    Http.Result result = session.request(path, "GET", null, null, null);
    if (result.code >= 300 && result.code < 400) throw new IOException("管理会话已过期，请重新用密码登录");
    String html = result.check();
    String menu = extract(html, "(?s)<select[^>]*name=\"ledger_id\"[^>]*>(.*?)</select>");
    if (!menu.contains("value=\"" + s(creds, "lid") + "\" selected"))
      throw new IOException("当前账本已变化，请重新登录");
    csrf = csrf(html);
    return html;
  }

  String postForm(String path, String body, String back) throws Exception {
    page(back);
    session.form(path, "_csrf=" + Http.enc(csrf) + "&" + body);
    return page(back);
  }

  String post(String path, String form, String page) throws Exception {
    String html = postForm(path, form, page);
    if (html.contains("class=\"flash error\"")) throw new IOException("服务端未接受修改，请检查输入与操作权限");
    return html;
  }

  JSONObject sessionJson(String page, String path, JSONObject data) throws Exception {
    page(page);
    put(data, "_csrf", csrf);
    JSONObject r =
        json(session.request(path, "POST", data.toString(), "application/json", null).check());
    if (!yes(r, "ok")) throw new IOException(first(s(r, "error"), s(r, "message"), "服务端操作失败"));
    return r;
  }

  void unlock(String pw, String user) throws Exception {
    HomeApi next = new HomeApi(client.base);
    next.login(user, pw);
    String lid = s(creds, "lid");
    if (!next.ledgers.containsKey(lid)) throw new IOException("此账号无权访问当前账本");
    next.client.form("/ledgers/switch", "ledger_id=" + lid + "&_csrf=" + Http.enc(next.csrf));
    session = next.client;
    try {
      parseLedgers(page("/settings"));
      put(creds, "name", ledgers.get(lid));
    } catch (Exception e) {
      session = null;
      throw e;
    }
  }

  JSONObject importData(String action, JSONObject req) throws Exception {
    page("/import");
    put(req, "_csrf", csrf);
    String json =
        session
            .request("/api/import/" + action, "POST", req.toString(), "application/json", null)
            .check();
    JSONObject out = json(json);
    if (!yes(out, "ok")) throw new IOException("操作失败，请检查导入文件");
    return out;
  }

  JSONObject preview(byte[] contents) throws Exception {
    if (contents.length == 0) throw new IOException("文件为空");
    return importData(
        "preview",
        obj(
            "fileName",
            "Android.csv",
            "dataUrl",
            "data:text/csv;base64," + Base64.getEncoder().encodeToString(contents)));
  }

  JSONObject api(String path, JSONObject command) throws Exception {
    String resp =
        client
            .request(
                "/api/open/" + path,
                command == null ? "GET" : "POST",
                command == null ? null : command.toString(),
                "application/json",
                null)
            .check();
    JSONObject result = json(resp);
    if (!result.optBoolean("ok")) throw new IOException("服务没有返回成功结果");
    return result;
  }

  JSONObject load(YearMonth month, JSONObject cache, boolean full) throws Exception {
    return load(month, cache, full ? "*" : "");
  }

  // A normal save reloads the affected lists, leaving room for more entries under the Open API
  // quota.
  JSONObject load(YearMonth month, JSONObject cache, String changed) throws Exception {
    boolean full = changed.equals("*") || cache == null;
    JSONObject b = full ? obj() : copy(cache);
    if (full) {
      JSONObject ping = api("ping", null);
      String lid = s(ping, "ledger_id");
      if (!s(creds, "lid").isEmpty() && !s(creds, "lid").equals(lid))
        throw new IOException("令牌所绑定的账本已变更");
      put(creds, "lid", lid);
      put(b, "id", lid);
      put(b, "name", first(name(creds), "远程账本 " + lid));
      put(b, "user", s(ping, "user"));
      put(b, "role", s(ping, "role"));
      put(b, "readonly", !Arrays.asList("admin", "owner", "member").contains(s(ping, "role")));
      put(b, "site_admin", yes(ping, "site_admin"));
    }
    boolean tx = changed.startsWith("transactions");
    for (String t :
        new String[] {
          "categories", "tags", "budgets", "goals", "subscriptions", "recurring", "debts"
        }) {
      String key = t.equals("recurring") ? "rules" : t;
      if (full
          || changed.equals(t)
          || changed.startsWith(t + "/")
          || tx && t.equals("tags")
          || (!changed.isEmpty() && t.equals("debts"))
          || (!changed.isEmpty() && t.equals("budgets") && !list(b, "budgets").isEmpty())) {
        put(b, key, api(t, null).optJSONArray(key));
      }
    }
    JSONObject assets = api("accounts", null);
    put(b, "accounts", assets.optJSONArray("accounts"));
    put(b, "net", assets.optLong("net"));
    fetchRows(b, month.minusMonths(1).atDay(1), month.atEndOfMonth());
    return b;
  }

  void fetchRows(JSONObject b, LocalDate start, LocalDate end) throws Exception {
    put(b, "transactions", new JSONArray());
    int page = 1, pages = 1;
    Set<String> unique = new HashSet<>();
    do {
      JSONObject response =
          api("transactions?from=" + start + "&to=" + end + "&page_size=200&page=" + page, null);
      pages = response.optInt("pages", 1);
      if (pages > 44) throw new IOException("所选期间超过 8800 笔，请缩小日期范围");
      for (JSONObject r : list(response, "transactions")) {
        if (!unique.add(id(r))) throw new IOException("数据在读取期间发生变化，请刷新");
        for (JSONObject acc : list(b, "accounts")) {
          if (name(acc).equals(s(r, "account"))) put(r, "account_id", id(acc));
          if (name(acc).equals(s(r, "to_account"))) put(r, "to_account_id", id(acc));
        }
        add(b, "transactions", r);
      }
      page++;
    } while (page <= pages);
  }
}
