package app.homeledger;

import static app.homeledger.Ledger.*;
import static org.junit.Assert.*;

import android.graphics.*;
import android.os.*;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.time.*;
import org.json.JSONObject;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, qualifiers = "zh-rCN-w390dp-h844dp-normal-notlong-notround-port-notnight-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@LooperMode(LooperMode.Mode.PAUSED)
public class AppQA {
  Main a;

  void idle() throws Exception {
    for (int i = 0; i < 500; i++) {
      Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(6));
      if (!a.busy) break;
      Thread.sleep(20);
    }
    assertFalse("busy", a.busy);
    Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(950));
  }

  void shot(String file) throws Exception {
    idle();
    int w = a.dp(a.width()), h = a.dp(a.getResources().getConfiguration().screenHeightDp);
    View root = a.root;
    root.measure(
        View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
        View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY));
    root.layout(0, 0, w, h);
    Bitmap bit = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
    Canvas c = new Canvas(bit);
    root.draw(c);
    try (FileOutputStream o = new FileOutputStream(file + ".png")) {
      bit.compress(Bitmap.CompressFormat.PNG, 100, o);
    }
    bit.recycle();
  }

  View find(View view, String text) {
    if (view.getVisibility() != View.VISIBLE) return null;
    if (view instanceof TextView) {
      TextView t = (TextView) view;
      if (text.equals(String.valueOf(t.getText())) || text.equals(String.valueOf(t.getHint())))
        return t;
    }
    if (view instanceof ViewGroup) {
      ViewGroup g = (ViewGroup) view;
      for (int i = 0; i < g.getChildCount(); i++) {
        View v = find(g.getChildAt(i), text);
        if (v != null) return v;
      }
    }
    return null;
  }

  void tap(String text) throws Exception {
    View v = find(a.sheet == null ? a.root : a.sheet, text);
    assertNotNull(text, v);
    while (!v.isClickable()) v = (View) v.getParent();
    v.performClick();
    idle();
  }

  void input(String hint, String value) {
    EditText v = (EditText) find(a.root, hint);
    assertNotNull(hint, v);
    v.setText(value);
  }

  @Test
  public void local() throws Exception {
    ActivityController<Main> controller = Robolectric.buildActivity(Main.class).setup();
    a = controller.get();
    assertTrue(a.res("kitty") != 0);
    shot("login");
    tap("注册本机账号");
    input("本机用户名", "Orchid");
    input("密码（至少 8 位）", "qualityPass9");
    input("再次输入密码", "qualityPass9");
    tap("注册并进入账本");
    assertNotNull(a.book);
    shot("empty");
    tap("记一笔");
    tap("咖啡");
    for (char c : "26.80".toCharArray()) tap("" + c);
    input("商家或备注", "街角咖啡");
    shot("entry");
    tap("✓\n保存");
    assertEquals(2680, sum(list(a.book, "transactions"), -1));
    shot("home");
    tap("洞察");
    shot("trend");
    tap("资产");
    shot("assets");
    tap("我的");
    shot("mine");
    tap("设置与关于");
    tap("关于小橘记账");
    assertNotNull(find(a.sheet, "Android · " + a.appVersion()));
    assertNotNull(find(a.sheet, "版本记录"));
    assertNotNull(find(a.sheet, "v" + a.appVersion() + "   ·   " + new org.json.JSONArray(
        new String(Http.read(a.getAssets().open("releases.json"), 512 * 1024), "UTF-8"))
        .getJSONObject(0).getString("date")));
    assertNotNull(find(a.sheet, "v0.1.0-test   ·   2026-12-28"));
    shot("about");
    a.close();
    a.logout();
    idle();
    input("密码（至少 8 位）", "wrong-pw");
    tap("登录");
    assertNull(a.book);
    input("密码（至少 8 位）", "qualityPass9");
    tap("登录");
    assertEquals(2680, sum(list(a.book, "transactions"), -1));
    a.vault.rekey("qualityPass9", "correctedPass", a.profile);
    a.logout();
    idle();
    input("密码（至少 8 位）", "correctedPass");
    tap("登录");
    assertEquals(2680, sum(list(a.book, "transactions"), -1));
    a.calendar();
    idle();
    a.search();
    idle();
    a.dav();
    idle();
    a.serverForm();
    idle();
    a.close();
    a.start(true);
    input("本机用户名", "Other");
    input("密码（至少 8 位）", "another-pw");
    input("再次输入密码", "another-pw");
    tap("注册并进入账本");
    assertEquals(0, list(a.book, "transactions").size());
    controller.pause().stop().destroy();
  }

  @Test
  public void phoneNetwork() throws Exception {
    ActivityController<Main> controller = Robolectric.buildActivity(Main.class).setup();
    a = controller.get();
    String url = System.getenv("QA_URL");
    assertNotNull("Missing QA_URL test host", url);
    a.start(true);
    input("本机用户名", "Phone");
    input("密码（至少 8 位）", "qualityPass9");
    input("再次输入密码", "qualityPass9");
    tap("注册并进入账本");
    tap("记一笔");
    tap("8");
    tap("✓\n保存");
    assertEquals(800, sum(list(a.book, "transactions"), -1));
    a.dav();
    idle();
    input("https://nas.example.com/dav/账本", url + "/dav");
    input("WebDAV 用户名", "test");
    input("WebDAV 应用密码", "testPass");
    input("独立同步口令（至少 8 位）", "syncPass9");
    tap("登录本机账号后同步当前账本");
    tap("立即双向同步");
    assertNotNull("sync failed " + (a.toast == null ? "" : a.toast.getText()), a.settings());
    a.start(true);
    input("本机用户名", "Tablet");
    input("密码（至少 8 位）", "qualityPass9");
    input("再次输入密码", "qualityPass9");
    tap("注册并进入账本");
    assertTrue(list(a.book, "transactions").isEmpty());
    JSONObject cfg =
        obj(
            "url",
            url + "/dav",
            "user",
            "test",
            "pwd",
            "testPass",
            "file",
            "HomeLedger",
            "pass",
            "syncPass9");
    a.sync(cfg, true);
    idle();
    android.app.AlertDialog confirm =
        org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog();
    confirm.getButton(-1).performClick();
    idle();
    assertEquals(800, sum(list(a.book, "transactions"), -1));
    tap("记一笔");
    tap("收入");
    tap("9");
    tap("✓\n保存");
    a.sync(a.settings(), false);
    idle();
    assertFalse(yes(a.settings(), "dirty"));
    a.logout();
    input("本机用户名", "Phone");
    input("密码（至少 8 位）", "qualityPass9");
    tap("登录");
    assertEquals(900, sum(list(a.book, "transactions"), 1));
    System.out.println("Two-account encrypted DAV restore and bidirectional sync passed");
    a.logout();
    tap("连接自部署服务");
    input("https://ledger.example.com", url);
    input("服务端用户名", "testHL");
    input("服务端密码", System.getenv("ADMIN_PASSWORD"));
    tap("使用系统密钥保存设备令牌");
    tap("登录并选择账本");
    tap("授权此设备并进入");
    assertTrue("Server login " + (a.toast == null ? "" : a.toast.getText()), a.remote());
    tap("记一笔");
    tap("2");
    tap("4");
    tap("✓\n保存");
    assertEquals(2400, sum(list(a.book, "transactions"), -1));
    JSONObject row = list(a.book, "transactions").get(0);
    a.editRow(row);
    idle();
    View del = find(a.root, "⌫");
    del.performLongClick();
    tap("5");
    tap("✓\n保存");
    assertEquals(500, sum(list(a.book, "transactions"), -1));
    a.erase(id(row), false);
    idle();
    assertEquals(0, list(a.book, "transactions").size());
    a.restore(id(row));
    idle();
    assertEquals(500, sum(list(a.book, "transactions"), -1));
    System.out.println("Native login, select ledger, save, edit, delete, restore passed");
    String management = a.api.page("/members");
    a.showMembers(management);
    idle();
    assertNotNull(find(a.root, "创建 7 天有效邀请"));
    String invited = a.api.postForm("/members/invite", "role=viewer&days=7", "/members");
    a.showMembers(invited);
    idle();
    assertNull(find(a.root, "暂无有效邀请"));
    String inv = a.plain(invited, "action=\"/members/invites/([0-9]+)/revoke\"");
    assertFalse(inv.isEmpty());
    a.showMembers(a.api.postForm("/members/invites/" + inv + "/revoke", "", "/members"));
    idle();
    assertNotNull(find(a.root, "暂无有效邀请"));
    a.showMessages(a.api.postForm("/notifications/read-all", "", "/notifications"));
    idle();
    assertNotNull(find(a.root, "服务端消息"));
    JSONObject preview =
        a.api.preview(
            ("日期,类型,金额,分类,商家,备注\n" + today() + ",支出,11.80,餐饮,咖啡店,午餐\n").getBytes("UTF-8"));
    assertEquals(1, preview.optInt("count"));
    a.showPreview(preview);
    idle();
    tap("确认导入当前账本");
    assertEquals(1680, sum(list(a.book, "transactions"), -1));
    System.out.println(
        "Members, create and revoke invite, read notifications, preview and import server CSV"
            + " passed");
    String account = id(list(a.book, "accounts").get(0));
    a.api.api(
        "transactions",
        obj(
            "type",
            "expense",
            "amount_cents",
            3350,
            "account_id",
            account,
            "txn_date",
            YearMonth.now().minusMonths(4).atDay(12).toString(),
            "merchant",
            "早春茶社"));
    a.search();
    idle();
    tap("跨月搜索服务端流水");
    input("商家、备注、分类或账户", "早春茶社");
    tap("查询");
    assertNotNull(find(a.root, "早春茶社"));
    a.close();
    LocalDate first = YearMonth.now().minusMonths(5).atDay(1);
    JSONObject data = a.buildRange(first, LocalDate.now());
    assertEquals(5030, sum(list(data, "transactions"), -1));
    a.rangeReport(first, LocalDate.now(), data, 0);
    idle();
    tap("星期");
    tap("成员");
    tap("分类");
    assertNotNull(find(a.root, "导出本期 CSV"));
    a.close();
    a.navigate(3);
    idle();
    shot("remoteMine");
    tap("资料管理");
    tap("票据与附件");
    assertNotNull(find(a.root, "服务端票据"));
    a.close();
    a.identity();
    idle();
    tap("个人资料");
    assertNotNull(find(a.root, "保存个人资料"));
    a.close();
    a.tokens();
    idle();
    assertNotNull(find(a.root, "为当前账本创建令牌"));
    a.close();
    a.serverBooks();
    idle();
    assertNotNull(find(a.root, "新建服务端账本"));
    a.close();
    a.administration();
    idle();
    tap("站点设置");
    assertNotNull(find(a.root, "保存站点设置"));
    a.close();
    a.administration();
    idle();
    tap("AI 服务");
    assertNotNull(find(a.root, "保存 AI 设置"));
    input("模型服务地址", url + "/test-models");
    tap("选择可用模型");
    android.app.AlertDialog models =
        org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog();
    assertNotNull(models);
    assertTrue(models.isShowing());
    org.robolectric.Shadows.shadowOf(models).clickOnItem(0);
    idle();
    assertNotNull(find(a.sheet, "local-fixture"));
    a.close();
    assertTrue(a.api.session.download("/backup/db").length > 500);
    assertEquals(
        id(a.book),
        id(
            json(new String(a.api.session.download("/export/json"), "UTF-8"))
                .getJSONObject("ledger")));
    a.serverBooks();
    idle();
    tap("新建服务端账本");
    input("账本名称", "旅行开销");
    tap("保存账本");
    assertTrue(
        a.api.ledgers.values().toString(),
        a.api.ledgers.values().stream().anyMatch(x -> x.contains("旅行开销")));
    a.close();
    assertNotNull(a.api.page("/members"));
    JSONObject scanned = a.api.sessionJson("/ai", "/api/ai/scan", obj("text", "午餐 12.50 元"));
    assertFalse(list(scanned, "items").isEmpty());
    a.drafts(scanned);
    idle();
    assertNotNull(find(a.root, "保存所选并关联票据"));
    a.close();
    String tagId = s(a.api.api("tags", obj("name", "原标签")), "id");
    a.api.post("/tags/" + tagId, a.formData("name", "已更新", "color", "#ff9e50"), "/tags");
    assertEquals("已更新", name(get(a.api.api("tags", null), "tags", tagId)));
    System.out.println(
        "Native management menus, book creation, AI rule preview, tag rename and test-site backups"
            + " passed");
    HomeApi online = a.api;
    a.api = new HomeApi(url + "/offline");
    a.api.use(s(online.creds, "token"), "断网测试");
    a.refresh(true, null);
    idle();
    assertTrue(a.readOnly());
    assertEquals(1680, sum(list(a.book, "transactions"), -1));
    a.api = online;
    a.refresh(false, null);
    idle();
    assertFalse(a.readOnly());
    System.out.println("Dropped connection and read-only recovery passed");
    assertFalse(a.api.tokenId.isEmpty());
    a.api.postForm("/settings/api-tokens/" + a.api.tokenId + "/revoke", "", "/settings");
    a.refresh(true, null);
    idle();
    assertTrue(a.readOnly());
    assertNotNull(find(a.root, "只读"));
    assertEquals(1680, sum(list(a.book, "transactions"), -1));
    System.out.println("Cross-month search and read-only fallback after revocation passed");
    controller.pause().stop().destroy();
  }

  @Test
  public void backgroundDav() throws Exception {
    ActivityController<Main> ctrl = Robolectric.buildActivity(Main.class).setup();
    a = ctrl.get();
    // The host has no hardware keystore. Only the wrapping key provider is replaced.
    final javax.crypto.SecretKey localKey =
        new javax.crypto.spec.SecretKeySpec(Vault.random(32), "AES");
    class Db extends Profiles {
      Db() {
        super(a);
      }

      @Override
      javax.crypto.SecretKey deviceKey() {
        return localKey;
      }
    }
    a.vault.db.close();
    a.vault = new Db();
    JSONObject p = a.vault.open("后台账号", "testcase123", true), b = list(p, "books").get(0);
    add(p, "books", createBook("不参与同步"));
    JSONObject cfg =
        obj(
            "url",
            System.getenv("QA_URL") + "/dav",
            "user",
            "test",
            "pwd",
            "testPass",
            "file",
            "BgTest",
            "pass",
            "syncPass9",
            "base",
            copy(b));
    Sync peer = new Sync(cfg);
    peer.read();
    peer.write(b);
    put(p, "sync-" + id(b), cfg);
    a.vault.save(p);
    a.openLocal(p);
    a.dav();
    idle();
    tap("自动同步");
    tap("允许后台双向同步");
    tap("保存同步偏好");
    android.app.job.JobScheduler jobs = a.getSystemService(android.app.job.JobScheduler.class);
    android.app.job.JobInfo job = jobs.getPendingJob(DavQueue.FREE);
    assertNotNull(job);
    assertTrue(job.isPeriodic());
    assertTrue(job.isPersisted());
    assertEquals(1800000L, job.getIntervalMillis());
    tap("记一笔");
    tap("6");
    tap("✓\n保存");
    String slot = DavQueue.slot(a.profile, a.book);
    assertFalse(a.vault.read(slot).contains("testPass"));
    assertNull(a.vault.read(DavQueue.slot(a.profile, list(a.profile, "books").get(1))));
    a.dav();
    idle();
    tap("自动同步");
    shot("syncOptions");
    a.close();
    a.logout();
    ctrl.pause().stop();
    Db worker = new Db();
    assertFalse(worker.queue.run(true, () -> false));
    peer.read();
    assertEquals(600, sum(list(peer.remote, "transactions"), -1));
    add(peer.remote, "tags", obj("name", "云端新增"));
    peer.write(peer.remote);
    assertFalse(worker.queue.run(true, () -> false));
    ctrl.restart().start().resume();
    idle();
    input("本机用户名", "后台账号");
    input("密码（至少 8 位）", "testcase123");
    tap("登录");
    assertNotNull(a.book);
    assertEquals(1, list(a.book, "tags").size());
    a.commit("", null, x -> put(x, "name", "本地名称"), null);
    idle();
    peer.read();
    put(peer.remote, "name", "远端名称");
    peer.write(peer.remote);
    assertFalse(worker.queue.run(true, () -> false));
    assertEquals("conflict", worker.queue.meta(slot, "state"));
    peer.read();
    assertEquals("远端名称", name(peer.remote));
    assertEquals("本地名称", name(a.book));
    a.dav();
    idle();
    tap("自动同步");
    tap("允许后台双向同步");
    tap("保存同步偏好");
    assertNull(jobs.getPendingJob(DavQueue.FREE));
    assertNull(worker.read(slot));
    worker.db.close();
    ctrl.pause().stop().destroy();
    System.out.println(
        "Background DAV enqueue, encrypted staging, signed-out upload, download, conflict stop and"
            + " cancellation passed");
  }

  @Test
  public void importAndPlans() throws Exception {
    ActivityController<Main> controller = Robolectric.buildActivity(Main.class).setup();
    a = controller.get();
    a.openLocal(a.vault.open("映射测试", "test-pass-66", true));
    String wechat =
        "微信记录\n交易时间,收/支,金额(元),支付方式,当前状态,交易单号,交易对方\n"
            + today()
            + " 14:00,支出,¥18.00,零钱,已支付,abc1,茶饮\n"
            + today()
            + ",支出,¥168,零钱,交易关闭,abc2,撤销\n";
    Csv.Preview bill = Csv.readTable(a.book, wechat.getBytes("GB18030"));
    assertEquals(1, bill.skipped);
    assertEquals(0, bill.unmapped);
    a.importPreview(bill);
    idle();
    tap("确认导入 1 笔");
    assertEquals(1800, sum(list(a.book, "transactions"), -1));
    assertEquals(1, Csv.readTable(a.book, wechat.getBytes("UTF-8")).duplicates);
    String exported =
        "日期,类型,金额,币种,折算金额,分类,账户,转入账户,成员,商家,备注,标签,来源,状态,备注2,type_key\n"
            + today()
            + ",收入,128.00,CNY,128.00,工资,储蓄卡,,小夏,商户,\"薪水,补贴\",,app,cleared,,income\n";
    Csv.Preview web = Csv.readTable(a.book, exported.getBytes("UTF-8"));
    assertEquals(12800, sum(web.rows, 1));
    Csv.Preview bad =
        Csv.readTable(
            a.book,
            (exported + "2025-02-31,收入,18,CNY,18\n" + today() + ",收入,abc,CNY,20\n")
                .getBytes("UTF-8"));
    assertEquals(2, bad.skipped);
    assertEquals(1, bad.rows.size());
    assertEquals("薪水,补贴", s(web.rows.get(0), "note"));
    a.navigate(3);
    tap("资料管理");
    shot("library");
    tap("票据与附件");
    a.onBackPressed();
    idle();
    a.planForm("budgets", null);
    idle();
    input("名称", "家庭日常");
    input("金额", "300");
    tap("保存");
    assertEquals(1800, a.budgetUsed(list(a.book, "budgets").get(0)));
    a.navigate(0);
    tap("记一笔");
    tap("选项");
    input("AA 分账成员，用空格分隔", "A B C");
    tap("返回金额键盘");
    tap("1");
    tap("0");
    tap("✓\n保存");
    assertEquals(
        "AA transaction persisted " + (a.toast == null ? "" : ((TextView) a.toast).getText()),
        2,
        list(a.book, "transactions").size());
    assertEquals(334, n(list(list(a.book, "transactions").get(1), "splits").get(0), "share_cents"));
    a.navigate(2);
    a.planForm("goals", null);
    idle();
    input("名称", "小旅行");
    input("目标金额", "45");
    tap("保存");
    assertEquals(4500, n(list(a.book, "goals").get(0), "target_cents"));
    controller.pause().stop().destroy();
    System.out.println("Local CSV, duplicate and failed-row handling, budget, AA and goal passed");
  }

  @Test
  public void scheduleAndBackup() throws Exception {
    JSONObject sub =
        obj("frequency", "monthly", "cycle", "monthly", "next_charge_at", "2024-01-31");
    advance(sub);
    assertEquals("2024-02-29", s(sub, "next_charge_at"));
    advance(sub);
    assertEquals("2024-03-31", s(sub, "next_charge_at"));
    JSONObject b = createBook("测试");
    add(
        b,
        "subscriptions",
        obj(
            "name",
            "视频",
            "amount_cents",
            1380,
            "account_id",
            "a0",
            "cycle",
            "monthly",
            "next_charge_at",
            today(),
            "auto_renew",
            true,
            "status",
            "active"));
    add(
        b,
        "rules",
        obj(
            "name",
            "早餐",
            "amount_cents",
            900,
            "account_id",
            "a0",
            "frequency",
            "daily",
            "next_run_at",
            today(),
            "auto_post",
            true,
            "is_active",
            true));
    assertEquals(2, due(b));
    assertEquals(0, due(b));
    recalc(b);
    assertEquals(-2280, n(get(b, "accounts", "a0"), "balance_cents"));
    Bitmap image = Bitmap.createBitmap(96, 132, Bitmap.Config.ARGB_8888);
    image.eraseColor(Color.YELLOW);
    ByteArrayOutputStream picture = new ByteArrayOutputStream();
    image.compress(Bitmap.CompressFormat.PNG, 100, picture);
    image.recycle();
    String receipt = Main.encodeReceipt(picture.toByteArray());
    put(list(b, "transactions").get(0), "receipt", receipt);
    String csv = new String(Csv.encode(b, ""), "UTF-8");
    assertEquals(0, Csv.parse(b, csv).size());
    assertEquals(2, Csv.parse(createBook("导入"), csv).size());
    JSONObject backup =
        Vault.openBook(Vault.sealBook(b, "test backup phrase"), "test backup phrase");
    assertEquals(2280, sum(transactions(backup, "", false), -1));
    String stored = s(list(backup, "transactions").get(0), "receipt");
    assertEquals(receipt, stored);
    Bitmap decoded = Main.receiptBitmap(java.util.Base64.getDecoder().decode(stored));
    assertEquals(132, decoded.getHeight());
    decoded.recycle();
    System.out.println(
        "Receipt round-trip, month end, auto-post idempotence, CSV de-duplication and encrypted"
            + " backup passed");
  }

  @Test
  @Config(qualifiers = "zh-rCN-w320dp-h600dp-normal-notlong-notround-port-night-xhdpi")
  public void compactDark() throws Exception {
    ActivityController<Main> controller = Robolectric.buildActivity(Main.class).setup();
    a = controller.get();
    assertEquals(320, a.width());
    a.dusk = true;
    a.motion = false;
    a.openLocal(a.vault.open("Compact", "sample-compact", true));
    shot("compactHome");
    tap("记一笔");
    tap("9");
    tap("9");
    tap("0");
    tap(".");
    tap("8");
    shot("compactEntry");
    View save = find(a.root, "✓\n保存");
    assertNotNull(save);
    assertTrue(save.getWidth() > 0);
    tap("✓\n保存");
    assertEquals(99080, sum(list(a.book, "transactions"), -1));
    tap("洞察");
    shot("compactStats");
    tap("区间报表");
    tap("全年");
    tap("生成报表");
    assertNotNull(find(a.root, "导出本期 CSV"));
    a.close();
    tap("资产");
    tap("订阅扣费");
    tap("＋ 新增订阅");
    input("名称", "测试订阅");
    input("金额", "6.80");
    tap("保存");
    assertEquals(680, n(list(a.book, "subscriptions").get(0), "amount_cents"));
    a.planDetail("subscriptions", list(a.book, "subscriptions").get(0));
    idle();
    tap("跳过一次");
    assertEquals(1, list(a.book, "transactions").size());
    controller.pause().stop().destroy();
    System.out.println(
        "Small dark screen, reduced motion, annual report and subscription skip passed");
  }

  @Test
  public void previewAndLargeBook() throws Exception {
    ActivityController<Main> controller = Robolectric.buildActivity(Main.class).setup();
    a = controller.get();
    JSONObject p = a.vault.open("小夏", "testcase123", true);
    JSONObject b = list(p, "books").get(0);
    String[] shops = {"街角咖啡", "番茄牛腩饭", "地铁通勤", "日用补给", "周末电影", "小橘的猫粮", "超市采购", "房屋租金", "月薪到账"};
    int[] prices = {2680, 3800, 450, 7380, 6400, 12900, 20680, 138000, 865000},
        cats = {3, 0, 1, 2, 5, 2, 0, 4, 8},
        days = {0, 0, 0, 1, 2, 3, 5, 8, 10};
    for (int i = 0; i < shops.length; i++) {
      String cat = "c" + cats[i];
      add(
          b,
          "transactions",
          obj(
              "account_id",
              "a" + (i % 3),
              "category_id",
              cat,
              "category",
              name(get(b, "categories", cat)),
              "merchant",
              shops[i],
              "amount_cents",
              prices[i],
              "type",
              i == 8 ? "income" : "expense",
              "txn_date",
              LocalDate.now().minusDays(days[i]).toString(),
              "time",
              new String[] {"15:26", "12:23", "08:40"}[i % 3]));
    }
    add(
        b,
        "budgets",
        obj("is_active", true, "scope", "overall", "name", "月度预算", "amount_cents", 360000));
    recalc(b);
    a.openLocal(p);
    shot("nativeHome");
    a.navigate(1);
    shot("nativeTrend");
    a.navigate(2);
    shot("nativeAssets");
    a.navigate(3);
    shot("nativeMine");
    a.navigate(0);
    tap("记一笔");
    tap("购物");
    tap("6");
    tap("8");
    input("商家或备注", "超市采购");
    shot("nativeEntry");
    char[] text = new char[2100000];
    java.util.Arrays.fill(text, 'A');
    put(b, "testdata", new String(text));
    a.vault.save(p);
    a.vault.lock();
    JSONObject decrypted = a.vault.open("小夏", "testcase123", false);
    assertEquals(text.length, s(list(decrypted, "books").get(0), "testdata").length());
    System.out.println("Large encrypted profile reopened");
    controller.pause().stop().destroy();
  }

  void assertVisible(View v) {
    assertNotNull(v);
    Rect bounds = new Rect();
    assertTrue("visible: " + v, v.getGlobalVisibleRect(bounds));
    assertEquals("height: " + v, v.getHeight(), bounds.height());
    assertEquals("width: " + v, v.getWidth(), bounds.width());
  }

  void fits(View parent, String content) {
    TextView label = (TextView) find(parent, content);
    assertNotNull(content, label);
    android.text.Layout layout = label.getLayout();
    assertEquals(content, 1, layout.getLineCount());
    assertEquals(content, 0, layout.getEllipsisCount(0));
    assertEquals(content, content.length(), layout.getLineEnd(0));
    assertTrue(
        content,
        layout.getLineWidth(0)
            <= label.getWidth()
                - label.getCompoundPaddingLeft()
                - label.getCompoundPaddingRight()
                + 2);
  }

  void touch(View item, int action, int x, int y) {
    long now = SystemClock.uptimeMillis();
    MotionEvent event = MotionEvent.obtain(now, now, action, a.dp(x), a.dp(y), 0);
    try {
      item.dispatchTouchEvent(event);
    } finally {
      event.recycle();
    }
  }

  void insets(int ime) {
    WindowInsets win =
        new WindowInsets.Builder()
            .setInsets(
                WindowInsets.Type.statusBars(), android.graphics.Insets.of(0, a.dp(26), 0, 0))
            .setInsets(
                WindowInsets.Type.navigationBars(), android.graphics.Insets.of(0, 0, 0, a.dp(24)))
            .setInsets(WindowInsets.Type.ime(), android.graphics.Insets.of(0, 0, 0, a.dp(ime)))
            .build();
    a.root.dispatchApplyWindowInsets(win);
  }

  void largeText() {
    android.content.res.Resources res = a.getResources();
    android.content.res.Configuration cfg =
        new android.content.res.Configuration(res.getConfiguration());
    cfg.fontScale = 1.35f;
    res.updateConfiguration(cfg, res.getDisplayMetrics());
  }

  @Test
  @Config(qualifiers = "zh-rCN-w320dp-h568dp-normal-notlong-notround-port-notnight-xhdpi")
  public void smallScreenLayout() throws Exception {
    ActivityController<Main> controller = Robolectric.buildActivity(Main.class).setup();
    a = controller.get();
    try {
      largeText();
      a.motion = false;
      JSONObject p = a.vault.open("小夏", "uiaudit-test", true), b = list(p, "books").get(0);
      put(b, "name", "小夏和小橘的家庭日常开销");
      put(list(b, "accounts").get(0), "name", "工商银行家庭共同储蓄账户");
      for (int i = 0; i < 95; i++)
        add(
            b,
            "transactions",
            obj(
                "account_id",
                "a0",
                "category_id",
                "c0",
                "merchant",
                "周末全家聚餐和购物 " + i,
                "amount_cents",
                i == 0 ? 12345678901L : 1600L,
                "type",
                i == 1 ? "income" : "expense",
                "txn_date",
                today(),
                "time",
                "12:00"));
      add(
          b,
          "budgets",
          obj("is_active", true, "scope", "overall", "name", "月度预算", "amount_cents", 3600000L));
      recalc(b);
      a.openLocal(p);
      insets(0);
      shot("auditHome");
      fits(a.body, "-123,458,261.01");
      fits(a.root, "记一笔");
      assertTrue(a.scroll.getBottom() <= a.root.getHeight() - a.root.getPaddingBottom() - a.dp(63));
      assertTrue(a.dayRows.getChildCount() < 45);
      tap("再看更多");
      tap("再看更多");
      assertNull(find(a.dayRows, "再看更多"));
      a.scroll.scrollTo(0, Integer.MAX_VALUE / 4);
      shot("auditList");
      assertVisible(find(a.dayRows, "周末全家聚餐和购物 94"));
      a.navigate(1);
      insets(0);
      shot("auditStats");
      fits(a.body, "-123,458,261.01");
      fits(a.body, "123,458,277.01");
      a.navigate(2);
      insets(0);
      shot("auditWallet");
      fits(a.body, "123,458,261.01");
      a.navigate(0);
      a.snack("✓  已记入" + name(b), () -> {});
      tap("记一笔");
      assertNull(a.toast);
      for (char ch : "12345678.90".toCharArray()) tap("" + ch);
      insets(0);
      shot("auditEntry");
      assertVisible(find(a.sheet, "00"));
      assertVisible(find(a.sheet, "✓\n保存"));
      fits(a.sheet, "¥ 12345678.90");
      EditText memo = a.activeEntry.memo;
      memo.requestFocus();
      insets(232);
      shot("auditMemo");
      assertVisible(memo);
      assertEquals(View.GONE, a.activeEntry.keyboard.getVisibility());
      memo.clearFocus();
      insets(0);
      shot("auditReturn");
      assertVisible(find(a.sheet, "✓\n保存"));
      tap("选项");
      insets(0);
      shot("auditOptions");
      EditText aa = (EditText) find(a.sheet, "AA 分账成员，用空格分隔");
      aa.requestFocus();
      insets(232);
      shot("auditIME");
      assertVisible(aa);
      assertVisible(a.sheetHeader);
      a.sheetScroll.fullScroll(View.FOCUS_DOWN);
      insets(232);
      shot("auditBottom");
      assertVisible(a.sheetHeader);
      assertVisible(find(a.sheet, "返回金额键盘"));
      a.onBackPressed();
      insets(0);
      shot("auditAgain");
      assertVisible(find(a.sheet, "00"));
      assertEquals("12345678.90", a.activeEntry.amount);
      a.onBackPressed();
      android.app.AlertDialog warning =
          org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog();
      assertNotNull(warning);
      assertTrue(warning.isShowing());
      warning.getButton(-2).performClick();
      idle();
      assertEquals("12345678.90", a.activeEntry.amount);
      a.onBackPressed();
      warning = org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog();
      warning.getButton(-1).performClick();
      idle();
      assertNull(a.sheet);
      System.out.println(
          "Inset and font stress, amount fit, sticky controls, IME and discard protection passed");
    } finally {
      controller.pause().stop().destroy();
    }
  }

  @Test
  public void gestures() throws Exception {
    ActivityController<Main> c = Robolectric.buildActivity(Main.class).setup();
    a = c.get();
    try {
      a.motion = false;
      JSONObject p = a.vault.open("手势", "tap-test-2", true), b = list(p, "books").get(0);
      for (int i = 0; i < 3; i++)
        add(
            b,
            "transactions",
            obj(
                "account_id",
                "a0",
                "merchant",
                "午饭" + i,
                "type",
                "expense",
                "amount_cents",
                2800,
                "txn_date",
                today(),
                "time",
                "12:00"));
      a.openLocal(p);
      shot("gestureHome");
      View first = ((FrameLayout) a.dayRows.getChildAt(1)).getChildAt(0),
          second = ((FrameLayout) a.dayRows.getChildAt(2)).getChildAt(0);
      touch(first, 0, 170, 30);
      touch(first, 2, 95, 120);
      touch(first, 1, 95, 120);
      assertNull(a.openSwipe);
      assertNull(a.sheet);
      touch(first, 0, 170, 30);
      touch(first, 2, 40, 31);
      touch(first, 3, 40, 31);
      assertNull(a.openSwipe);
      touch(first, 0, 170, 30);
      touch(first, 2, 40, 31);
      touch(first, 1, 40, 31);
      assertSame(first, a.openSwipe);
      touch(second, 0, 170, 30);
      touch(second, 2, 40, 31);
      touch(second, 1, 40, 31);
      assertSame(second, a.openSwipe);
      assertEquals(0f, first.getTranslationX(), 0f);
      shot("gestureReveal");
      assertVisible(find(second, "午饭1"));
      assertVisible(find((View) second.getParent(), "删除"));
      a.onBackPressed();
      assertNull(a.openSwipe);
      assertEquals(0f, second.getTranslationX(), 0f);
      a.day = LocalDate.now().getDayOfMonth();
      a.render();
      tap("记一笔");
      tap("8");
      tap("✓\n保存");
      assertEquals(LocalDate.now().getDayOfMonth(), a.day);
      assertEquals(4, list(a.book, "transactions").size());
      a.search();
      idle();
      EditText query = (EditText) find(a.sheet, "商家、备注、标签或成员");
      query.setText("午饭");
      query.onEditorAction(android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH);
      idle();
      shot("gestureSearch");
      assertNull(find(a.sheet, "餐饮"));
      tap("午饭1");
      assertNotNull(find(a.sheet, "编辑账单"));
      a.onBackPressed();
      idle();
      assertSame(query, find(a.sheet, "商家、备注、标签或成员"));
      assertEquals("午饭", query.getText().toString());
      a.onBackPressed();
      assertNull(a.sheet);
      System.out.println("Swipe axis, cancel, single-open row and date filter after saving passed");
    } finally {
      c.pause().stop().destroy();
    }
  }

  @Test
  @Config(qualifiers = "zh-rCN-w780dp-h360dp-normal-notlong-notround-land-notnight-xhdpi")
  public void landscapeEntry() throws Exception {
    ActivityController<Main> c = Robolectric.buildActivity(Main.class).setup();
    a = c.get();
    try {
      a.openLocal(a.vault.open("小夏", "rotate-test-a", true));
      insets(0);
      tap("记一笔");
      tap("咖啡");
      tap("2");
      tap("6");
      tap(".");
      tap("8");
      tap("0");
      input("商家或备注", "街角咖啡");
      insets(0);
      shot("wideEntry");
      assertVisible(find(a.sheet, "00"));
      assertVisible(find(a.sheet, "✓\n保存"));
      assertVisible(find(a.sheet, "咖啡"));
      assertTrue(a.activeEntry.keyboard.getLeft() > a.dp(240));
      assertEquals("26.80", a.activeEntry.amount);
      tap("选项");
      insets(0);
      shot("wideExtra");
      assertVisible(a.sheetHeader);
      a.onBackPressed();
      insets(0);
      shot("wideReturn");
      assertVisible(find(a.sheet, "✓\n保存"));
      tap("✓\n保存");
      assertEquals(2680, sum(list(a.book, "transactions"), -1));
      System.out.println("Landscape keypad, options, return and saved draft passed");
    } finally {
      c.pause().stop().destroy();
    }
  }
}
