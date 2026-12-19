package app.sidekick.desktop;

import app.sidekick.core.*;

import java.io.IOException;
import java.nio.file.*;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;

/**
 * Linux command-line sidekick.
 *
 *   sidekick add "remind me to take my pills after dinner"
 *   sidekick list
 *   sidekick done 1        sidekick snooze 1 10      sidekick rm 1
 *   sidekick time 2 "tomorrow at 9"      (give an inbox item a time)
 *   sidekick daemon        (alerts + nags until you mark things done; run at login)
 *
 * Sync folder: $SIDEKICK_DIR, default ~/Sync/sidekick (point Syncthing at it).
 */
public final class Sidekick {
    static final DateTimeFormatter FMT = DateTimeFormatter.ofPattern("EEE d MMM HH:mm");

    public static void main(String[] args) throws Exception {
        if (args.length == 0 || args[0].equals("gui")) {
            if (java.awt.GraphicsEnvironment.isHeadless()) { usage(); return; }
            SidekickWindow.launch(); return;
        }
        if (args[0].equals("help")) { usage(); return; }
        Path dir = syncDir();
        String device = deviceId();
        ReminderStore store = new ReminderStore(device);
        ZoneId zone = ZoneId.systemDefault();

        FolderSync.sync(dir, device, store);   // load own + other devices' changes
        ZonedDateTime now = ZonedDateTime.now(zone);
        boolean changed = true;

        switch (args[0]) {
            case "add" -> {
                String phrase = String.join(" ", Arrays.copyOfRange(args, 1, args.length));
                if (phrase.isBlank()) { System.out.println("Say what to remind you about."); return; }
                Reminder r = store.addFromPhrase(phrase, now);
                System.out.println(r.due == null
                        ? "Saved to inbox (no time understood): " + r.text + "   -> give it one: sidekick time N \"at 5\""
                        : "Got it: " + r.text + " - " + r.due.format(FMT) + (r.recurrence.isRepeating() ? ", " + r.recurrence : "")
                        + (r.timeAssumed ? "   (time assumed; change with: sidekick time N \"at 5pm\")" : ""));
            }
            case "list" -> { print(store, now); changed = false; }
            case "done" -> { Reminder r = store.complete(pick(store, args), now);
                System.out.println(r.status == Reminder.Status.DONE ? "Done: " + r.text : "Done. Next: " + r.due.format(FMT)); }
            case "snooze" -> { int min = args.length > 2 ? Integer.parseInt(args[2]) : 10;
                Reminder r = store.snooze(pick(store, args), min, now); System.out.println("Snoozed until " + r.fireAt().format(FMT)); }
            case "rm" -> { Reminder r = store.delete(pick(store, args), now); System.out.println("Deleted: " + r.text); }
            case "time" -> {
                String id = pick(store, args);
                PhraseParser.Result t = PhraseParser.parse("x " + String.join(" ", Arrays.copyOfRange(args, 2, args.length)), now);
                if (t.due == null) { System.out.println("Couldn't find a time in that."); return; }
                System.out.println("Set: " + store.setDue(id, t.due, now).due.format(FMT));
            }
            case "daemon" -> { daemon(dir, device, store, zone); return; }
            default -> { usage(); changed = false; }
        }
        if (changed) { store.prune(now); FolderSync.sync(dir, device, store); }
    }

    private static void daemon(Path dir, String device, ReminderStore store, ZoneId zone) throws Exception {
        System.out.println("Sidekick daemon running. Sync folder: " + dir);
        Nagger.Tracker tracker = new Nagger.Tracker();
        while (true) {
            FolderSync.sync(dir, device, store);
            ZonedDateTime now = ZonedDateTime.now(zone);
            for (Reminder r : tracker.poll(store.active(), now)) alert(r);
            Thread.sleep(15_000);
        }
    }

    private static void alert(Reminder r) {
        System.out.println("\u0007REMINDER: " + r.text);
        run("notify-send", "-u", "critical", "-t", "0", "Reminder", r.text);
        run("spd-say", "Reminder. " + r.text);   // optional text-to-speech if installed
    }

    private static void run(String... cmd) {
        try { new ProcessBuilder(cmd).redirectErrorStream(true).start(); } catch (IOException ignored) { }
    }

    private static void print(ReminderStore store, ZonedDateTime now) {
        List<Reminder> list = store.active();
        if (list.isEmpty()) { System.out.println("Nothing to remember. Lovely."); return; }
        int i = 1;
        for (Reminder r : list) {
            String when = r.fireAt() == null ? "INBOX (needs a time)" : r.fireAt().format(FMT);
            String flags = (r.fireAt() != null && !r.fireAt().isAfter(now) ? "  <-- DUE" : "")
                    + (r.recurrence.isRepeating() ? "  [" + r.recurrence + "]" : "")
                    + (r.timeAssumed ? "  (assumed time)" : "");
            System.out.printf("%2d. %-22s %s%s%n", i++, when, r.text, flags);
        }
    }

    private static String pick(ReminderStore store, String[] args) {
        int n = Integer.parseInt(args[1]);
        List<Reminder> list = store.active();
        if (n < 1 || n > list.size()) throw new IllegalArgumentException("No reminder number " + n);
        return list.get(n - 1).id;
    }

    /** Stable per-machine id, kept next to the user's config. */
    /** Sync folder: $SIDEKICK_DIR, else the path in ~/.config/sidekick/sync-dir, else ~/Sync/sidekick. */
    static Path syncDir() {
        String env = System.getenv("SIDEKICK_DIR");
        if (env != null && !env.isBlank()) return Path.of(env);
        try {
            Path cfg = Path.of(System.getProperty("user.home"), ".config", "sidekick", "sync-dir");
            if (Files.exists(cfg)) {
                String v = Files.readString(cfg).trim();
                if (!v.isEmpty()) return Path.of(v.startsWith("~") ? System.getProperty("user.home") + v.substring(1) : v);
            }
        } catch (IOException ignored) { }
        return Path.of(System.getProperty("user.home") + "/Sync/sidekick");
    }

    static String deviceId() throws IOException {
        Path f = Path.of(System.getProperty("user.home"), ".config", "sidekick", "device-id");
        if (Files.exists(f)) return Files.readString(f).trim();
        Files.createDirectories(f.getParent());
        String id = "linux-" + UUID.randomUUID().toString().substring(0, 8);
        Files.writeString(f, id);
        return id;
    }

    private static void usage() {
        System.out.println("""
                sidekick add "<what to remember>"   e.g. add "take my pills after dinner"
                sidekick                            open the window (same as: sidekick gui)
                sidekick list
                sidekick done N | snooze N [minutes] | rm N
                sidekick time N "<when>"            give an inbox item a time
                sidekick daemon                     alert and keep nagging until done
                Sync folder: $SIDEKICK_DIR, or the path in ~/.config/sidekick/sync-dir (default ~/Sync/sidekick)""");
    }
}
