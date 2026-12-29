package app.homeledger;

import static app.homeledger.Ledger.*;

import android.app.job.*;
import android.content.*;
import android.database.Cursor;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;
import org.json.*;

// Only opted-in books are mirrored here. The login password and the full profile key never enter
// the queue.
final class DavQueue {
  static final int ANY = 21010, FREE = 21011;
  static final AtomicInteger visible = new AtomicInteger();
  final Profiles store;

  DavQueue(Profiles store) {
    this.store = store;
  }

  static String digest(String text) throws Exception {
    return Base64.getUrlEncoder()
        .withoutPadding()
        .encodeToString(
            MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8)));
  }

  static String slot(JSONObject p, JSONObject b) throws Exception {
    return "@dav-" + digest(s(p, "user") + "\n" + id(b));
  }

  String meta(String key, String col) {
    try (Cursor r =
        store.db.rawQuery("SELECT " + col + " FROM dav_queue WHERE slot=?", new String[] {key})) {
      return r.moveToFirst() ? r.getString(0) : "";
    }
  }

  void remove(String key) {
    store.db.delete("dav_queue", "slot=?", new String[] {key});
    store.db.delete("profiles", "name=?", new String[] {key});
  }

  void saveState(String key, JSONObject snapshot) throws Exception {
    String wrapped = Vault.encrypt(snapshot.toString(), store.deviceKey(), new byte[0], key);
    store.db.execSQL(
        "INSERT OR REPLACE INTO profiles(name,encrypted) VALUES(?,?)", new Object[] {key, wrapped});
  }

  JSONObject readState(String key) throws Exception {
    String data = store.read(key);
    if (data == null) throw new IOException("后台同步已关闭");
    return json(Vault.decrypt(json(data), store.deviceKey(), key));
  }

  // Called in the same transaction as the encrypted foreground profile.
  void stage(JSONObject p) throws Exception {
    for (JSONObject b : list(p, "books")) {
      String key = slot(p, b);
      JSONObject cfg = p.optJSONObject("sync-" + id(b));
      if (!yes(cfg, "background")) {
        if (!meta(key, "rev").isEmpty()) remove(key);
        continue;
      }
      if (cfg.optJSONObject("base") == null) throw new IOException("请先完成首次同步");
      String stamp = digest(b.toString() + "\n" + cfg.toString());
      if (stamp.equals(meta(key, "stamp"))) continue;
      try {
        saveState(key, obj("book", b, "cfg", cfg));
      } catch (java.security.GeneralSecurityException failure) {
        if (meta(key, "rev").isEmpty()) throw new IOException("后台密钥不可用，暂时无法开启自动同步");
        remove(key);
        put(cfg, "background", false);
        put(cfg, "keyLost", true);
        continue;
      }
      store.db.execSQL(
          "INSERT OR REPLACE INTO dav_queue(slot,rev,stamp,unmetered,state) VALUES(?,?,?,?,?)",
          new Object[] {key, uuid(), stamp, yes(cfg, "unmetered") ? 1 : 0, "queued"});
    }
  }

  // A foreground edit that raced a running job changes its revision. Never apply a superseded
  // snapshot.
  boolean collect(JSONObject p) throws Exception {
    boolean changed = false;
    for (JSONObject b : list(p, "books")) {
      JSONObject cfg = p.optJSONObject("sync-" + id(b));
      if (!yes(cfg, "background")) continue;
      String key = slot(p, b);
      if (!"ready".equals(meta(key, "state"))) continue;
      if (!digest(b.toString() + "\n" + cfg.toString()).equals(meta(key, "stamp"))) continue;
      try {
        JSONObject data = readState(key),
            book = data.getJSONObject("book"),
            next = data.getJSONObject("cfg");
        valid(book);
        if (!id(book).equals(id(b))) throw new IOException("账本不匹配");
        upsert(p, "books", book);
        put(p, "sync-" + id(b), next);
        changed = true;
      } catch (Exception e) {
        mark(key, meta(key, "rev"), "key");
      }
    }
    return changed;
  }

  void mark(String key, String rev, String state) {
    store.db.execSQL(
        "UPDATE dav_queue SET state=? WHERE slot=? AND rev=?", new Object[] {state, key, rev});
  }

  static String label(String state) {
    switch (state) {
      case "ready":
        return "后台同步已完成";
      case "conflict":
        return "发现冲突，请手动同步并选择版本";
      case "key":
        return "系统密钥不可用，请重新开启后台同步";
      case "auth":
        return "请检查 WebDAV 账号和口令";
      case "retry":
        return "上次未成功，将在下次调度时重试";
      default:
        return "等待系统调度";
    }
  }

  String status(JSONObject p, JSONObject book) {
    try {
      return label(meta(slot(p, book), "state"));
    } catch (Exception ex) {
      return "请重新检查同步配置";
    }
  }

  boolean run(boolean unmetered, BooleanSupplier cancelled) {
    List<String[]> tasks = new ArrayList<>();
    try (Cursor c =
        store.db.rawQuery(
            "SELECT slot,rev FROM dav_queue WHERE unmetered=?",
            new String[] {unmetered ? "1" : "0"})) {
      while (c.moveToNext()) tasks.add(new String[] {c.getString(0), c.getString(1)});
    }
    boolean retry = false;
    for (String[] task : tasks) {
      if (cancelled.getAsBoolean()) return true;
      String key = task[0], rev = task[1];
      if ("conflict".equals(meta(key, "state"))) continue;
      JSONObject snap;
      try {
        snap = readState(key);
      } catch (Exception e) {
        mark(key, rev, "key");
        continue;
      }
      try {
        JSONObject cfg = snap.getJSONObject("cfg"),
            b = snap.getJSONObject("book"),
            base = cfg.getJSONObject("base");
        if (!yes(cfg, "background")) continue;
        Sync s = new Sync(cfg);
        s.read();
        if (cancelled.getAsBoolean() || !rev.equals(meta(key, "rev"))) continue;
        JSONObject merged = s.merge(base, b, false);
        if (!s.conflicts.isEmpty()) {
          mark(key, rev, "conflict");
          continue;
        }
        due(merged);
        recalc(merged);
        valid(merged);
        if (!Sync.canonical(merged).equals(Sync.canonical(s.remote))) {
          if (cancelled.getAsBoolean() || !rev.equals(meta(key, "rev"))) continue;
          s.write(merged);
        }
        put(cfg, "base", copy(merged));
        put(cfg, "completion", uuid());
        put(cfg, "dirty", false);
        put(cfg, "last", today() + " " + now().substring(0, 5));
        store.db.beginTransaction();
        try {
          if (rev.equals(meta(key, "rev"))) {
            saveState(key, obj("book", merged, "cfg", cfg));
            mark(key, rev, "ready");
            store.db.setTransactionSuccessful();
          }
        } finally {
          store.db.endTransaction();
        }
      } catch (Http.Denied | javax.crypto.AEADBadTagException ex) {
        mark(key, rev, "auth");
      } catch (Exception e) {
        mark(key, rev, "retry");
        retry = true;
      }
    }
    return retry;
  }

  void schedule(Context ctx) {
    JobScheduler jobs = ctx.getSystemService(JobScheduler.class);
    if (jobs == null) throw new IllegalStateException("系统任务服务不可用");
    for (int i = 0; i < 2; i++) {
      boolean needed;
      try (Cursor c =
          store.db.rawQuery(
              "SELECT 1 FROM dav_queue WHERE unmetered=? LIMIT 1",
              new String[] {String.valueOf(i)})) {
        needed = c.moveToFirst();
      }
      int job = ANY + i;
      if (!needed) {
        if (jobs.getPendingJob(job) != null) jobs.cancel(job);
        continue;
      }
      if (jobs.getPendingJob(job) == null) {
        JobInfo info =
            new JobInfo.Builder(job, new ComponentName(ctx, DavJob.class))
                .setPersisted(true)
                .setRequiredNetworkType(
                    i == 1 ? JobInfo.NETWORK_TYPE_UNMETERED : JobInfo.NETWORK_TYPE_ANY)
                .setPeriodic(30 * 60_000L, 10 * 60_000L)
                .build();
        if (jobs.schedule(info) != JobScheduler.RESULT_SUCCESS)
          throw new IllegalStateException("系统未允许后台调度，请检查电池设置");
      }
    }
  }
}
