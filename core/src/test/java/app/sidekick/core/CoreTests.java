package app.sidekick.core;

import java.nio.file.*;
import java.time.*;
import java.util.*;

/** Dependency-free tests: run with build.sh. Exits non-zero on any failure. */
public final class CoreTests {
    static int passed, failed;
    static final ZoneId Z = ZoneId.of("America/New_York");
    /** Saturday 19 Dec 2026, 10:00 */
    static final ZonedDateTime NOW = ZonedDateTime.of(2026, 12, 19, 10, 0, 0, 0, Z);

    static ZonedDateTime at(int mo, int d, int h, int mi) { return ZonedDateTime.of(2026, mo, d, h, mi, 0, 0, Z); }

    static void eq(String name, Object expected, Object actual) {
        if (Objects.equals(expected, actual)) { passed++; return; }
        failed++;
        System.out.println("FAIL " + name + "\n   expected: " + expected + "\n   actual:   " + actual);
    }

    static void parse(String phrase, String text, ZonedDateTime due) { parse(phrase, NOW, text, due); }

    static void parse(String phrase, ZonedDateTime now, String text, ZonedDateTime due) {
        PhraseParser.Result r = PhraseParser.parse(phrase, now);
        eq("text  <- " + phrase, text, r.text);
        eq("due   <- " + phrase, due, r.due);
    }

    public static void main(String[] args) throws Exception {
        // ---- the phrases that matter most ----
        parse("remind me to call the pharmacy at 4", "Call the pharmacy", at(12, 19, 16, 0));
        parse("Remind me to take my pills after dinner", "Take my pills", at(12, 19, 19, 0));
        parse("take pills every night at 9", "Take pills", at(12, 19, 21, 0));
        parse("remind me to buy milk tomorrow", "Buy milk", at(12, 20, 9, 0));
        parse("water the plants in 20 minutes", "Water the plants", at(12, 19, 10, 20));
        parse("call mom in an hour", "Call mom", at(12, 19, 11, 0));
        parse("call the dentist in half an hour", "Call the dentist", at(12, 19, 10, 30));
        parse("dentist appointment on monday at 2:30pm", "Dentist appointment", at(12, 21, 14, 30));
        parse("take out the trash every tuesday and friday at 7am", "Take out the trash", at(12, 22, 7, 0));
        parse("every weekday at 8:30 take vitamins", "Take vitamins", at(12, 21, 8, 30));
        parse("stretch every 2 hours", "Stretch", at(12, 19, 12, 0));
        parse("call mom friday at 6pm", "Call mom", at(12, 25, 18, 0));
        parse("take the bins out tonight", "Take the bins out", at(12, 19, 21, 0));
        parse("feed the cat at noon", "Feed the cat", at(12, 19, 12, 0));
        parse("take 2 pills at 8", "Take 2 pills", at(12, 19, 20, 0));
        parse("stand up at 16:45", "Stand up", at(12, 19, 16, 45));
        parse("call work tomorrow morning at 8", "Call work", at(12, 20, 8, 0));
        parse("call work tomorrow at 3", "Call work", at(12, 20, 15, 0));
        parse("call work tomorrow at 7", "Call work", at(12, 20, 7, 0));
        parse("take pills at bedtime", "Take pills", at(12, 19, 22, 0));

        // ambiguous hours always pick the next one still ahead
        parse("at 9 check the oven", at(12, 19, 20, 0), "Check the oven", at(12, 19, 21, 0));
        parse("at 7 take medicine", "Take medicine", at(12, 19, 19, 0));
        parse("at 7 take medicine", at(12, 19, 5, 0), "Take medicine", at(12, 19, 7, 0));

        // nothing is ever lost: no time -> inbox
        PhraseParser.Result inbox = PhraseParser.parse("call the bank", NOW);
        eq("inbox needsTime", true, inbox.needsTime());
        eq("inbox text", "Call the bank", inbox.text);
        PhraseParser.Result weird = PhraseParser.parse("remind me", NOW);
        eq("empty-ish phrase keeps words", false, weird.text.isEmpty());

        // assumed-time flag
        // vague dates (NOW = Sat 19 Dec 2026 10:00)
        parse("Please remind me to buy new tires for my car NEXT WEEK", "Buy new tires for my car", at(12, 21, 9, 0));
        parse("renew passport next week at 3", "Renew passport", at(12, 21, 15, 0));
        parse("clean the garage this weekend", "Clean the garage", at(12, 20, 9, 0));
        parse("go hiking next weekend", "Go hiking", at(12, 26, 9, 0));
        parse("pay rent next month", "Pay rent", at(1, 1, 9, 0).withYear(2027));
        parse("finish report by the end of the month", "Finish report", at(12, 31, 9, 0));
        parse("send invoice by the end of the week", "Send invoice", at(12, 25, 9, 0));
        parse("check the oil in a couple of days", "Check the oil", at(12, 21, 10, 0));
        parse("book dentist in 2 months", "Book dentist", at(2, 19, 10, 0).withYear(2027));
        parse("pay the bill on the 25th", "Pay the bill", at(12, 25, 9, 0));
        parse("pay the bill on the 5th", "Pay the bill", at(1, 5, 9, 0).withYear(2027));
        parse("dentist on March 3rd at 2pm", "Dentist", at(3, 3, 14, 0).withYear(2027));
        parse("mum's birthday 24 December", "Mum's birthday", at(12, 24, 9, 0));
        // numeric dates (US month/day order)
        parse("Cancel MuseScore Premium 12/23/2026", "Cancel MuseScore Premium", at(12, 23, 9, 0));
        parse("Work full day 12/22/2026", "Work full day", at(12, 22, 9, 0));
        parse("pay rent on 1/5", "Pay rent", at(1, 5, 9, 0).withYear(2027));
        parse("dentist 12/30 at 2pm", "Dentist", at(12, 30, 14, 0));
        parse("call mum 2026-12-28", "Call mum", at(12, 28, 9, 0));
        parse("renew licence 3/4/27", "Renew licence", at(3, 4, 9, 0).withYear(2027));
        eq("1/2 cup is not a date", true, PhraseParser.parse("buy 1/2 cup of sugar", NOW).due == null);
        eq("2/31 is not a date", true, PhraseParser.parse("on 2/31 call bank", NOW).due == null);
        eq("vague date is flagged assumed", true, PhraseParser.parse("tires next week", NOW).timeAssumed);
        eq("assumed (after dinner)", true, PhraseParser.parse("pills after dinner", NOW).timeAssumed);
        eq("not assumed (at 4)", false, PhraseParser.parse("pills at 4", NOW).timeAssumed);
        eq("assumed (tomorrow, no time)", true, PhraseParser.parse("buy milk tomorrow", NOW).timeAssumed);

        // recurrence objects
        eq("daily recurrence", Recurrence.Unit.DAY, PhraseParser.parse("take pills every night at 9", NOW).recurrence.unit);
        eq("weekday set", EnumSet.range(DayOfWeek.MONDAY, DayOfWeek.FRIDAY),
                PhraseParser.parse("every weekday at 8 stretch", NOW).recurrence.days);

        // ---- recurrence stepping ----
        Recurrence daily = Recurrence.daily();
        eq("daily next", at(12, 20, 21, 0), daily.next(at(12, 19, 21, 0), at(12, 19, 21, 5)));
        eq("daily skips missed days", at(12, 23, 21, 0), daily.next(at(12, 19, 21, 0), at(12, 22, 22, 0)));
        Recurrence tf = new Recurrence(Recurrence.Unit.WEEK, 1, EnumSet.of(DayOfWeek.TUESDAY, DayOfWeek.FRIDAY));
        eq("Tue -> Fri", at(12, 25, 7, 0), tf.next(at(12, 22, 7, 0), at(12, 22, 7, 5)));
        eq("Fri -> Tue", at(12, 29, 7, 0), tf.next(at(12, 25, 7, 0), at(12, 25, 7, 5)));
        // DST: 7:00 stays 7:00 local across the November 2026 change
        eq("DST keeps local time", ZonedDateTime.of(2026, 11, 2, 7, 0, 0, 0, Z),
                daily.next(ZonedDateTime.of(2026, 11, 1, 7, 0, 0, 0, Z), ZonedDateTime.of(2026, 11, 1, 7, 5, 0, 0, Z)));

        // ---- store behaviour ----
        ReminderStore watch = new ReminderStore("watch");
        Reminder pills = watch.addFromPhrase("take pills every night at 9", NOW);
        Reminder bank = watch.addFromPhrase("call the bank", NOW);
        eq("inbox lists untimed", List.of(bank.id), ids(watch.inbox()));
        eq("active order: timed first", List.of(pills.id, bank.id), ids(watch.active()));
        eq("nothing due yet", 0, watch.dueBy(NOW).size());
        eq("due after 9pm", 1, watch.dueBy(at(12, 19, 21, 1)).size());

        Reminder done = watch.complete(pills.id, at(12, 19, 21, 2));
        eq("recurring advances", at(12, 20, 21, 0), done.due);
        eq("recurring stays active", Reminder.Status.ACTIVE, done.status);
        Reminder once = watch.addFromPhrase("buy milk tomorrow", NOW);
        eq("one-off finishes", Reminder.Status.DONE, watch.complete(once.id, NOW.plusMinutes(1)).status);
        Reminder sn = watch.snooze(bank.id, 10, NOW);
        eq("snooze moves fireAt", NOW.plusMinutes(10), sn.fireAt());
        Reminder timed = watch.setDue(bank.id, at(12, 21, 9, 0), NOW.plusMinutes(2));
        eq("setDue clears snooze, leaves inbox", null, timed.snoozeUntil);
        eq("inbox now empty", 0, watch.inbox().size());

        // ---- merge: newest wins, both directions, no conflicts ----
        ReminderStore phone = new ReminderStore("phone");
        eq("phone learns reminders", watch.all().size(), phone.merge(watch.all()));
        phone.complete(pills.id, at(12, 20, 21, 3));              // acked on phone
        watch.snooze(bank.id, 5, at(12, 20, 9, 0));               // edited on watch
        phone.merge(watch.all());
        watch.merge(phone.all());
        eq("both converge (pills)", phone.get(pills.id).due, watch.get(pills.id).due);
        eq("pills advanced to Dec 21", at(12, 21, 21, 0), watch.get(pills.id).due);
        eq("both converge (bank)", phone.get(bank.id).snoozeUntil, watch.get(bank.id).snoozeUntil);
        eq("merge idempotent", 0, watch.merge(phone.all()));

        // delete wins over older edits (tombstone)
        phone.delete(bank.id, at(12, 21, 8, 0));
        watch.merge(phone.all());
        eq("delete propagates", Reminder.Status.DELETED, watch.get(bank.id).status);
        eq("deleted not active", false, ids(watch.active()).contains(bank.id));

        // json round trip
        ReminderStore copy = new ReminderStore("copy");
        copy.merge(ReminderStore.decode(watch.toJson()));
        ReminderStore x1 = new ReminderStore("x"), x2 = new ReminderStore("x");
        x1.merge(watch.all());
        x2.merge(copy.all());
        eq("json round trip", x1.toJson(), x2.toJson());
        Reminder tricky = watch.addFromPhrase("say \"hi\" to Dad\nand call Mum at 5", NOW);
        eq("quotes/newlines survive", tricky.text, ReminderStore.decode(watch.toJson()).stream()
                .filter(r -> r.id.equals(tricky.id)).findFirst().get().text);

        // pruning keeps recent tombstones, drops old ones
        eq("prune keeps recent", 0, watch.prune(at(12, 22, 0, 0)));
        eq("prune drops old", true, watch.prune(at(12, 22, 0, 0).plusDays(90)) > 0);

        // ---- folder sync between three "devices" (no server) ----
        Path dir = Files.createTempDirectory("sidekick-sync");
        ReminderStore a = new ReminderStore("laptop"), b = new ReminderStore("phone2"), c = new ReminderStore("watch2");
        Reminder r1 = a.addFromPhrase("take pills after dinner", NOW);
        FolderSync.sync(dir, "laptop", a);
        FolderSync.sync(dir, "phone2", b);
        eq("phone got laptop's reminder", true, b.get(r1.id) != null);
        b.complete(r1.id, at(12, 19, 19, 5));
        FolderSync.sync(dir, "phone2", b);
        FolderSync.sync(dir, "watch2", c);
        FolderSync.sync(dir, "laptop", a);
        eq("ack on phone reaches laptop", b.get(r1.id).due, a.get(r1.id).due);
        eq("ack on phone reaches watch", b.get(r1.id).due, c.get(r1.id).due);
        eq("each device owns one file", 3L, Files.list(dir).filter(p -> p.toString().endsWith(".json")).count());
        long m1 = Files.getLastModifiedTime(dir.resolve("reminders-laptop.json")).toMillis();
        FolderSync.sync(dir, "laptop", a);
        eq("unchanged state does not rewrite file", m1,
                Files.getLastModifiedTime(dir.resolve("reminders-laptop.json")).toMillis());
        Files.writeString(dir.resolve("reminders-broken.json"), "{not json");
        FolderSync.sync(dir, "laptop", a);
        eq("corrupt peer file is ignored", true, a.get(r1.id) != null);

        // ---- nagging ----
        Nagger.Tracker nag = new Nagger.Tracker();
        ReminderStore ns = new ReminderStore("n");
        Reminder nr = ns.addFromPhrase("take meds at 11", NOW);   // 11:00
        ZonedDateTime t0 = at(12, 19, 11, 0);
        eq("not due yet", 0, nag.poll(ns.active(), t0.minusMinutes(1)).size());
        eq("first alert on time", 1, nag.poll(ns.active(), t0).size());
        eq("quiet right after", 0, nag.poll(ns.active(), t0.plusSeconds(30)).size());
        eq("nag after 2 min", 1, nag.poll(ns.active(), t0.plusSeconds(121)).size());
        eq("then 5 min gap", 0, nag.poll(ns.active(), t0.plusSeconds(121 + 200)).size());
        eq("nag after 5 min", 1, nag.poll(ns.active(), t0.plusSeconds(121 + 301)).size());
        ns.complete(nr.id, t0.plusMinutes(8));
        eq("ack stops nagging", 0, nag.poll(ns.active(), t0.plusHours(1)).size());
        eq("nag cap (about 11 hours of nagging)", 26, Nagger.MAX_NAGS);
        scaleTests();

        System.out.println(passed + " passed, " + failed + " failed");
        if (failed > 0) System.exit(1);
    }

    static List<String> ids(Collection<Reminder> l) {
        List<String> o = new ArrayList<>();
        for (Reminder r : l) o.add(r.id);
        return o;
    }

    // ---- thousands of reminders ----
    static final class MapState implements AlertPlanner.State {
        final java.util.Map<String, int[]> m = new java.util.HashMap<>();
        final java.util.Map<String, Long> n = new java.util.HashMap<>();
        public int sent(String k) { return m.containsKey(k) ? m.get(k)[0] : 0; }
        public long next(String k) { return n.getOrDefault(k, 0L); }
        public void put(String k, int s, long nx) { m.put(k, new int[]{s}); n.put(k, nx); }
    }

    static void scaleTests() {
        long t0 = System.nanoTime();
        ReminderStore big = new ReminderStore("big");
        for (int i = 0; i < 5000; i++) big.addFromPhrase("little thing " + i + " tomorrow at " + (1 + i % 12) + (i % 2 == 0 ? "pm" : "am"), NOW);
        eq("5000 reminders stored", 5000, big.active().size());
        String json = big.toJson();
        ReminderStore back = new ReminderStore("big2");
        back.merge(ReminderStore.decode(json));
        eq("5000 survive save+load", 5000, back.active().size());
        long ms = (System.nanoTime() - t0) / 1_000_000;
        System.out.println("  [5000 reminders: build + save + load in " + ms + " ms, " + json.length() / 1024 + " KB json]");
        eq("5000 reminders handled in under 10 s", true, ms < 10_000);

        // 10,000 due at the same moment: every one alerts exactly once, then goes quiet, then nags.
        ReminderStore ten = new ReminderStore("ten");
        for (int i = 0; i < 10_000; i++) ten.addFromPhrase("thing " + i + " tomorrow at 9am", NOW);
        ZonedDateTime due = at(12, 20, 9, 0);
        long dueMs = due.toInstant().toEpochMilli();
        MapState st = new MapState();
        long s0 = System.nanoTime();
        eq("planner: first wake is the due time", dueMs, AlertPlanner.nextWake(ten.active(), st, NOW.toInstant().toEpochMilli()));
        eq("planner: nothing due yet", 0, AlertPlanner.due(ten.active(), st, dueMs - 60_000).size());
        eq("planner: all 10000 alert on time", 10_000, AlertPlanner.due(ten.active(), st, dueMs).size());
        eq("planner: quiet right after", 0, AlertPlanner.due(ten.active(), st, dueMs + 30_000).size());
        eq("planner: next wake is the 2 min nag", dueMs + 120_000, AlertPlanner.nextWake(ten.active(), st, dueMs + 30_000));
        eq("planner: all 10000 nag after 2 min", 10_000, AlertPlanner.due(ten.active(), st, dueMs + 121_000).size());
        // Phone was off for hours: everything alerts when it comes back, nothing is skipped.
        MapState st2 = new MapState();
        eq("planner: overdue after phone was off", 10_000, AlertPlanner.due(ten.active(), st2, dueMs + 6 * 3600_000L).size());
        eq("planner: overdue wakes almost immediately", dueMs + 6 * 3600_000L + 1_000,
                AlertPlanner.nextWake(ten.active(), new MapState(), dueMs + 6 * 3600_000L));
        long pms = (System.nanoTime() - s0) / 1_000_000;
        System.out.println("  [planner over 10000 reminders, 7 passes: " + pms + " ms]");
        eq("planner is fast", true, pms < 5_000);

        // Nagging continues for hours, then stops (reminder stays in the list).
        ReminderStore one = new ReminderStore("one");
        Reminder r = one.addFromPhrase("take insulin at 9am tomorrow", NOW);
        MapState s1 = new MapState();
        long now = r.fireAt().toInstant().toEpochMilli();
        int alerts = 0;
        for (int i = 0; i < 200; i++) {
            alerts += AlertPlanner.due(one.active(), s1, now).size();
            long w = AlertPlanner.nextWake(one.active(), s1, now);
            if (w == Long.MAX_VALUE) break;
            now = w;
        }
        eq("keeps alerting ~27 times (first alert + 26 nags)", 27, alerts);
        eq("then stops waking", Long.MAX_VALUE, AlertPlanner.nextWake(one.active(), s1, now + 1000));

        // Done on any device stops it; a recurring reminder starts fresh each day.
        ReminderStore rec = new ReminderStore("rec");
        Reminder daily = rec.addFromPhrase("pills every day at 8pm", NOW);
        MapState s3 = new MapState();
        long d1 = daily.fireAt().toInstant().toEpochMilli();
        eq("daily alerts today", 1, AlertPlanner.due(rec.active(), s3, d1).size());
        rec.complete(daily.id, ZonedDateTime.ofInstant(java.time.Instant.ofEpochMilli(d1), Z));
        eq("done: no more nags today", 0, AlertPlanner.due(rec.active(), s3, d1 + 130_000).size());
        eq("recurring: fresh alert next day", 1, AlertPlanner.due(rec.active(), s3, d1 + 24 * 3600_000L).size());
        Reminder gone = rec.addFromPhrase("water plants at 5pm tomorrow", NOW);
        rec.delete(gone.id, NOW);
        eq("deleted never alerts", 0, AlertPlanner.due(rec.active(), new MapState(), Long.MAX_VALUE / 2).stream().filter(x -> x.id.equals(gone.id)).count() > 0 ? 1 : 0);
    }
}
