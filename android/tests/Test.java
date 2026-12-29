package app.homeledger;

import static app.homeledger.Ledger.*;

import java.time.*;
import java.util.*;
import org.json.*;

public class Test {
  public static void main(String[] args) throws Exception {
    String url = "http://127.0.0.1:" + args[0];
    String pw = System.getenv("ADMIN_PASSWORD");
    HomeApi api = new HomeApi(url);
    api.login("testHL", pw);
    String lid = api.ledgers.keySet().iterator().next();
    api.authorize(lid);
    YearMonth m = YearMonth.now();
    JSONObject b = api.load(m, null, true);
    System.out.println("login -> ledger -> Open API OK, accounts: " + list(b, "accounts").size());
    String a = id(list(b, "accounts").get(0)), z = id(list(b, "accounts").get(1));
    JSONObject orig = copy(b);
    String rowId = null;
    for (int i = 0; i < 14; i++) {
      JSONObject t =
          obj(
              "type",
              TYPES[i],
              "account_id",
              a,
              "to_account_id",
              dual(i) ? z : null,
              "amount_cents",
              i == 13 ? -500 : (i + 1) * 100,
              "txn_date",
              today(),
              "note",
              "test",
              "merchant",
              "item " + i);
      JSONObject result = api.api("transactions", t);
      if (i == 0) rowId = s(result, "id");
      add(orig, "transactions", t);
    }
    recalc(orig);
    JSONObject remote = api.load(m, b, false);
    for (JSONObject local : list(orig, "accounts"))
      if (n(local, "balance_cents") != n(get(remote, "accounts", id(local)), "balance_cents"))
        throw new Error("balance differs " + name(local));
    for (int d : new int[] {-1, 1})
      if (sum(list(orig, "transactions"), d) != sum(list(remote, "transactions"), d))
        throw new Error("flow");
    System.out.println("14 types: account and total match");
    api.api("transactions/" + rowId, obj("amount_cents", 666));
    if (amount(api.api("transactions/" + rowId, null).optJSONObject("transaction")) != 666)
      throw new Error();
    api.api("transactions/" + rowId + "/delete", obj());
    api.api("transactions/" + rowId + "/restore", obj());
    System.out.println("server update, delete, restore OK");
    String subId =
        s(
            api.api(
                "subscriptions",
                obj(
                    "account_id",
                    a,
                    "name",
                    "Monthly",
                    "amount_cents",
                    1234,
                    "cycle",
                    "monthly",
                    "status",
                    "active",
                    "next_charge_at",
                    LocalDate.now().plusMonths(1).toString(),
                    "auto_renew",
                    true)),
            "id");
    api.api("subscriptions/" + subId + "/charge", obj());
    api.api("subscriptions/" + subId + "/skip", obj());
    String ruleId =
        s(
            api.api(
                "recurring",
                obj(
                    "name",
                    "Weekly",
                    "amount_cents",
                    2050,
                    "account_id",
                    a,
                    "frequency",
                    "weekly",
                    "next_run_at",
                    LocalDate.now().plusWeeks(1).toString())),
            "id");
    api.api("recurring/" + ruleId + "/run", obj());
    String goalId = s(api.api("goals", obj("name", "Trip", "target_cents", 60000)), "id");
    api.api("goals/" + goalId + "/deposit", obj("amount_cents", 3000));
    String budId =
        s(
            api.api("budgets", obj("name", "Budget", "scope", "overall", "amount_cents", 125000)),
            "id");
    String tag = s(api.api("tags", obj("name", "Lunch")), "id");
    api.api(
        "debts",
        obj(
            "counterparty",
            "Jane",
            "direction",
            "receivable",
            "amount_cents",
            1000,
            "account_id",
            a,
            "create_txn",
            true));
    JSONObject plans = api.load(m, null, true);
    if (get(plans, "subscriptions", subId) == null
        || get(plans, "rules", ruleId) == null
        || n(get(plans, "goals", goalId), "saved_cents") != 3000
        || n(get(plans, "budgets", budId), "amount_cents") != 125000
        || get(plans, "tags", tag) == null) throw new Error("missing plans or tags");
    JSONObject loan =
        list(plans, "debts").stream()
            .filter(o -> s(o, "counterparty").equals("Jane"))
            .findFirst()
            .get();
    api.api("debts/" + id(loan) + "/settle", obj("amount_cents", 400, "account_id", a));
    // The server recreates automatic debt rows on every transaction, assigning fresh IDs.
    JSONObject remaining =
        list(api.api("debts", null), "debts").stream()
            .filter(
                o -> s(o, "counterparty").equals("Jane") && s(o, "direction").equals("receivable"))
            .findFirst()
            .get();
    if (n(remaining, "balance_cents") != 600) throw new Error("loan settlement");
    System.out.println(
        "Server subscriptions, recurring, savings, budgets, tags, loan and partial settlement"
            + " passed");
    JSONObject cfg =
        obj(
            "url",
            url + "/dav",
            "user",
            "test",
            "pwd",
            "testPass",
            "file",
            "Family",
            "pass",
            "test-encryption-123");
    Sync left = new Sync(cfg), right = new Sync(cfg);
    JSONObject base = createBook("test");
    left.read();
    left.write(base);
    right.read();
    left.read();
    JSONObject l = copy(base);
    put(l, "name", "mobile");
    add(l, "tags", obj("name", "left"));
    JSONObject r = copy(base);
    put(r, "name", "tablet");
    add(r, "tags", obj("name", "right"));
    right.write(r);
    try {
      left.write(l);
      throw new Error("ETag lost");
    } catch (java.io.IOException ok) {
    }
    left.read();
    JSONObject merged = left.merge(base, l, true);
    if (list(merged, "tags").size() != 2
        || left.conflicts.size() != 1
        || !name(merged).equals("tablet")) throw new Error();
    left.write(merged);
    right.read();
    if (!name(right.remote).equals("tablet")) throw new Error();
    try {
      Vault.openBook(Vault.sealBook(base, "right"), "bad");
      throw new Error("bad key accepted");
    } catch (java.security.GeneralSecurityException ok) {
    }
    System.out.println("DAV encrypted PUT/GET, 412 rejection, three-way merge, wrong key OK");
  }
}
