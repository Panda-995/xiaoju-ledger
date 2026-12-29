package app.homeledger;

import static app.homeledger.Ledger.*;
import static java.nio.charset.StandardCharsets.UTF_8;

import java.io.*;
import java.math.*;
import java.security.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import javax.crypto.*;
import javax.crypto.spec.*;
import org.json.*;

final class Vault {
  private static final SecureRandom RNG = new SecureRandom();
  private static final Base64.Encoder EN = Base64.getEncoder();
  private static final Base64.Decoder DE = Base64.getDecoder();

  static byte[] random(int size) {
    byte[] b = new byte[size];
    RNG.nextBytes(b);
    return b;
  }

  static SecretKey key(String secret, byte[] salt) throws Exception {
    PBEKeySpec spec = new PBEKeySpec(secret.toCharArray(), salt, 310000, 256);
    try {
      return new SecretKeySpec(
          SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded(),
          "AES");
    } finally {
      spec.clearPassword();
    }
  }

  static String encrypt(String data, SecretKey key, byte[] salt, String scope) throws Exception {
    Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
    c.init(Cipher.ENCRYPT_MODE, key);
    c.updateAAD(("homeledger/1/" + scope).getBytes(UTF_8));
    return obj(
            "version",
            1,
            "salt",
            EN.encodeToString(salt),
            "iv",
            EN.encodeToString(c.getIV()),
            "ciphertext",
            EN.encodeToString(c.doFinal(data.getBytes(UTF_8))))
        .toString();
  }

  static String decrypt(JSONObject sealed, SecretKey key, String scope) throws Exception {
    if (sealed.optInt("version") != 1) throw new IOException("不支持的备份版本");
    Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
    c.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(128, DE.decode(s(sealed, "iv"))));
    c.updateAAD(("homeledger/1/" + scope).getBytes(UTF_8));
    return new String(c.doFinal(DE.decode(s(sealed, "ciphertext"))), UTF_8);
  }

  static byte[] salt(JSONObject o) {
    return DE.decode(s(o, "salt"));
  }

  static String sealBook(JSONObject b, String pw) throws Exception {
    byte[] salt = random(16);
    return encrypt(b.toString(), key(pw, salt), salt, "book");
  }

  static JSONObject openBook(String data, String pw) throws Exception {
    JSONObject o = json(data);
    JSONObject b = json(decrypt(o, key(pw, salt(o)), "book"));
    valid(b);
    return b;
  }
}
