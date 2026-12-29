package app.homeledger;

import static app.homeledger.Ledger.*;

import android.content.*;
import android.database.*;
import android.database.sqlite.*;
import android.security.keystore.*;
import java.io.*;
import java.math.*;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import javax.crypto.*;
import org.json.*;

class Profiles {
  final Context context;
  final DavQueue queue = new DavQueue(this);
  final SQLiteDatabase db;
  private SecretKey secret;
  private byte[] salt;
  String user;

  Profiles(Context context) {
    this.context = context.getApplicationContext();
    db = context.openOrCreateDatabase("accounts.db", 0, null);
    db.execSQL(
        "CREATE TABLE IF NOT EXISTS profiles (name TEXT PRIMARY KEY NOT NULL, encrypted TEXT NOT"
            + " NULL)");
    db.execSQL(
        "CREATE TABLE IF NOT EXISTS dav_queue(slot TEXT PRIMARY KEY,rev TEXT,stamp TEXT,unmetered"
            + " INTEGER,state TEXT)");
  }

  String read(String name) {
    // Keep each row below CursorWindow limits even when the encrypted history spans several MB.
    StringBuilder data = new StringBuilder();
    for (; ; ) {
      try (Cursor c =
          db.rawQuery(
              "SELECT substr(CAST(encrypted AS BLOB), ?, 262144) FROM profiles WHERE name=?",
              new String[] {String.valueOf(data.length() + 1), name})) {
        if (!c.moveToFirst()) return null;
        byte[] piece = c.getBlob(0);
        if (piece == null) break;
        data.append(new String(piece, StandardCharsets.US_ASCII));
        if (piece.length < 262144) break;
      }
    }
    return data.toString();
  }

  JSONObject open(String name, String password, boolean register) throws Exception {
    if (name.isEmpty() || name.length() > 40 || name.startsWith("@"))
      throw new IOException("请输入有效用户名");
    String old = read(name);
    if (register) {
      if (password.length() < 8) throw new IOException("密码至少 8 位，请妥善保管");
      if (old != null) throw new IOException("本机用户名已存在，请直接登录");
      byte[] fresh = Vault.random(16);
      SecretKey tmp = Vault.key(password, fresh);
      JSONObject b = createBook("日常账本"), p = obj("active", id(b), "user", name);
      add(p, "books", b);
      db.execSQL(
          "INSERT INTO profiles VALUES(?,?)",
          new Object[] {name, Vault.encrypt(p.toString(), tmp, fresh, name)});
      user = name;
      salt = fresh;
      secret = tmp;
      return p;
    }
    if (old == null) throw new IOException("用户名或密码不正确");
    JSONObject box = json(old);
    byte[] bytes = Vault.salt(box);
    SecretKey tmp = Vault.key(password, bytes);
    String data;
    try {
      data = Vault.decrypt(box, tmp, name);
    } catch (Exception e) {
      throw new IOException("密码错误或数据损坏");
    }
    JSONObject p = json(data);
    user = name;
    salt = bytes;
    secret = tmp;
    return p;
  }

  void save(JSONObject p) throws Exception {
    if (secret == null || !s(p, "user").equals(user)) throw new IOException("请重新登录");
    db.beginTransaction();
    try {
      queue.stage(p);
      db.execSQL(
          "UPDATE profiles SET encrypted=? WHERE name=?",
          new Object[] {Vault.encrypt(p.toString(), secret, salt, user), user});
      queue.schedule(context);
      db.setTransactionSuccessful();
    } finally {
      db.endTransaction();
    }
  }

  void rekey(String current, String updated, JSONObject p) throws Exception {
    if (updated.length() < 8) throw new IOException("新密码至少 8 位");
    if (!java.security.MessageDigest.isEqual(
        Vault.key(current, salt).getEncoded(), secret.getEncoded()))
      throw new IOException("当前密码错误");
    SecretKey old = secret;
    byte[] previous = salt;
    byte[] next = Vault.random(16);
    secret = Vault.key(updated, next);
    salt = next;
    try {
      save(p);
    } catch (Exception failure) {
      secret = old;
      salt = previous;
      throw failure;
    }
  }

  void lock() {
    secret = null;
    user = null;
    salt = null;
  }

  SecretKey deviceKey() throws Exception {
    KeyStore store = KeyStore.getInstance("AndroidKeyStore");
    store.load(null);
    String alias = "homeledger.device";
    if (store.containsAlias(alias)) return (SecretKey) store.getKey(alias, null);
    KeyGenerator gen = KeyGenerator.getInstance("AES", "AndroidKeyStore");
    gen.init(
        new KeyGenParameterSpec.Builder(
                alias, KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build());
    return gen.generateKey();
  }

  void device(JSONObject api) throws Exception {
    if (api == null) {
      db.execSQL("DELETE FROM profiles WHERE name='@remote'");
      return;
    }
    db.execSQL(
        "INSERT OR REPLACE INTO profiles VALUES('@remote',?)",
        new Object[] {Vault.encrypt(api.toString(), deviceKey(), new byte[0], "remote")});
  }

  JSONObject remembered() throws Exception {
    String old = read("@remote");
    return old == null ? null : json(Vault.decrypt(json(old), deviceKey(), "remote"));
  }
}
