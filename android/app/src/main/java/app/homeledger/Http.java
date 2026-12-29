package app.homeledger;

import static app.homeledger.Ledger.*;
import static java.nio.charset.StandardCharsets.UTF_8;

import java.io.*;
import java.math.*;
import java.net.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import org.json.*;

final class Http {
  static final int LIMIT = 24 * 1024 * 1024;
  final String base;
  String cookie = "", auth = "";

  Http(String url) throws Exception {
    URI u = new URI(url.trim());
    String h = u.getHost();
    boolean secure = "https".equalsIgnoreCase(u.getScheme());
    if (h == null || u.getRawUserInfo() != null || u.getFragment() != null || u.getQuery() != null)
      throw new IOException("请填写完整的服务地址，不要包含账号、参数或片段");
    if (!secure
        && !("http".equalsIgnoreCase(u.getScheme())
            && h.matches(
                "(?i)(localhost|127[.]0[.]0[.]1|10[.]\\d+[.]\\d+[.]\\d+|192[.]168[.]\\d+[.]\\d+|172[.](1[6-9]|2[0-9]|3[01])[.]\\d+[.]\\d+)")))
      throw new IOException("公网地址必须使用 HTTPS。明文 HTTP 仅支持私有 IPv4 或 localhost");
    base = u.toASCIIString().replaceAll("/+$", "");
  }

  static String enc(String text) throws Exception {
    return URLEncoder.encode(text, "UTF-8");
  }

  static byte[] read(InputStream in, int limit) throws Exception {
    if (in == null) return new byte[0];
    try (InputStream src = in;
        ByteArrayOutputStream out = new ByteArrayOutputStream()) {
      byte[] buf = new byte[16384];
      int len;
      while ((len = src.read(buf)) != -1) {
        if (out.size() + len > limit) throw new IOException("文件过大，请分批处理");
        out.write(buf, 0, len);
      }
      return out.toByteArray();
    }
  }

  static class Denied extends IOException {
    Denied(String msg) {
      super(msg);
    }
  }

  static class Result {
    int code;
    String body, etag;

    String check() throws Exception {
      if (code == 401 || code == 403) throw new Denied("登录失效、密码错误或无操作权限 (" + code + ")");
      if (code == 429) throw new IOException("请求频繁，请稍后刷新");
      if (code == 412 || code == 409) throw new IOException("云端已变化或文件夹不存在，请检查目录后重新同步");
      if (code < 200 || code >= 300) {
        String detail = "";
        if (body.trim().startsWith("{")) detail = s(json(body), "error");
        throw new IOException("请求失败 HTTP " + code + " " + (detail.length() < 160 ? detail : ""));
      }
      return body;
    }
  }

  Result request(String path, String method, String body, String mime, String condition)
      throws Exception {
    HttpURLConnection c = (HttpURLConnection) new URL(base + path).openConnection();
    c.setInstanceFollowRedirects(false);
    c.setConnectTimeout(12000);
    c.setReadTimeout(path.contains("/ai/") ? 120000 : 35000);
    c.setUseCaches(false);
    c.setRequestMethod(method);
    c.setRequestProperty("User-Agent", "HomeLedger-Android/0.1");
    if ("application/json".equals(mime)) c.setRequestProperty("Accept", "application/json");
    if (!auth.isEmpty()) c.setRequestProperty("Authorization", auth);
    else if (!cookie.isEmpty()) c.setRequestProperty("Cookie", cookie);
    if (condition != null)
      c.setRequestProperty(condition.equals("*") ? "If-None-Match" : "If-Match", condition);
    try {
      if (body != null) {
        byte[] raw = body.getBytes(UTF_8);
        if (raw.length > LIMIT) throw new IOException("单次发送超过 24 MB");
        c.setDoOutput(true);
        c.setRequestProperty("Content-Type", mime);
        c.setFixedLengthStreamingMode(raw.length);
        try (OutputStream out = c.getOutputStream()) {
          out.write(raw);
        }
      }
      Result r = new Result();
      r.code = c.getResponseCode();
      r.etag = c.getHeaderField("ETag");
      String set = c.getHeaderField("Set-Cookie");
      if (set != null && set.startsWith("hl.sid=")) cookie = set.split(";", 2)[0];
      r.body =
          new String(read(r.code >= 400 ? c.getErrorStream() : c.getInputStream(), LIMIT), UTF_8);
      return r;
    } finally {
      c.disconnect();
    }
  }

  byte[] download(String path) throws Exception {
    HttpURLConnection c = (HttpURLConnection) new URL(base + path).openConnection();
    c.setConnectTimeout(12000);
    c.setReadTimeout(60000);
    c.setInstanceFollowRedirects(false);
    c.setUseCaches(false);
    c.setRequestProperty("Cookie", cookie);
    try {
      if (c.getResponseCode() != 200 || c.getHeaderField("Content-Disposition") == null)
        throw new IOException("无法下载，请检查登录状态");
      return read(c.getInputStream(), LIMIT);
    } finally {
      c.disconnect();
    }
  }

  String fetch(String path) throws Exception {
    return request(path, "GET", null, null, null).check();
  }

  void form(String path, String data) throws Exception {
    Result r = request(path, "POST", data, "application/x-www-form-urlencoded", null);
    if (r.code != 302 && r.code != 303) {
      r.check();
      throw new IOException("登录未完成，请检查服务器版本与账号");
    }
  }
}
