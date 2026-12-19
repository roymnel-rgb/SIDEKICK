package app.sidekick.core;

import java.time.ZonedDateTime;
import java.util.*;

/**
 * All reminders known to one device, plus the operations the UIs need.
 * Every mutation creates a newer version of a reminder; {@link #merge} keeps the newest per id.
 */
public final class ReminderStore {
    /** Finished/deleted reminders are kept this long so other devices hear about them before pruning. */
    private static final long KEEP_MS = 60L * 24 * 3600 * 1000;

    private final String deviceId;
    private final Map<String, Reminder> byId = new TreeMap<>();

    public ReminderStore(String deviceId) { this.deviceId = deviceId; }

    public String deviceId() { return deviceId; }

    // ---------------- creating and changing ----------------

    /** Voice/typed capture: never fails, never loses the words. */
    public Reminder addFromPhrase(String phrase, ZonedDateTime now) {
        PhraseParser.Result r = PhraseParser.parse(phrase, now);
        long t = now.toInstant().toEpochMilli();
        Reminder rem = new Reminder(UUID.randomUUID().toString(), r.text, r.due, r.recurrence,
                Reminder.Status.ACTIVE, null, r.timeAssumed, t, t, deviceId);
        byId.put(rem.id, rem);
        return rem;
    }

    /** Mark done. One-off reminders finish; repeating ones move to their next occurrence. */
    public Reminder complete(String id, ZonedDateTime now) {
        Reminder r = require(id);
        if (r.recurrence.isRepeating() && r.due != null) {
            ZonedDateTime base = r.due;
            ZonedDateTime next = r.recurrence.next(base, now);
            return put(r.with(r.text, next, Reminder.Status.ACTIVE, null, r.timeAssumed, stamp(r, now), deviceId));
        }
        return put(r.with(r.text, r.due, Reminder.Status.DONE, null, r.timeAssumed, stamp(r, now), deviceId));
    }

    public Reminder snooze(String id, int minutes, ZonedDateTime now) {
        Reminder r = require(id);
        return put(r.with(r.text, r.due, r.status, now.plusMinutes(minutes), r.timeAssumed, stamp(r, now), deviceId));
    }

    /** Give an inbox item (or any reminder) a new due time. */
    public Reminder setDue(String id, ZonedDateTime due, ZonedDateTime now) {
        Reminder r = require(id);
        return put(r.with(r.text, due, Reminder.Status.ACTIVE, null, false, stamp(r, now), deviceId));
    }

    public Reminder delete(String id, ZonedDateTime now) {
        Reminder r = require(id);
        return put(r.with(r.text, r.due, Reminder.Status.DELETED, null, r.timeAssumed, stamp(r, now), deviceId));
    }

    // ---------------- queries ----------------

    public Reminder get(String id) { return byId.get(id); }

    public Collection<Reminder> all() { return Collections.unmodifiableCollection(byId.values()); }

    /** Active reminders in display order: timed ones by time, then the inbox (no time yet). */
    public List<Reminder> active() {
        List<Reminder> l = new ArrayList<>();
        for (Reminder r : byId.values()) if (r.status == Reminder.Status.ACTIVE) l.add(r);
        l.sort(Comparator
                .comparing((Reminder r) -> r.fireAt() == null)
                .thenComparing(r -> r.fireAt() == null ? null : r.fireAt().toInstant(),
                        Comparator.nullsFirst(Comparator.naturalOrder()))
                .thenComparingLong(r -> r.createdAt));
        return l;
    }

    public List<Reminder> inbox() {
        List<Reminder> l = new ArrayList<>();
        for (Reminder r : active()) if (r.due == null) l.add(r);
        return l;
    }

    public List<Reminder> dueBy(ZonedDateTime now) {
        List<Reminder> l = new ArrayList<>();
        for (Reminder r : active()) if (r.fireAt() != null && !r.fireAt().isAfter(now)) l.add(r);
        return l;
    }

    // ---------------- syncing ----------------

    /** Keep the newest version of each reminder. Returns how many records changed locally. */
    public int merge(Collection<Reminder> remote) {
        int changed = 0;
        for (Reminder in : remote) {
            Reminder cur = byId.get(in.id);
            if (cur == null || in.isNewerThan(cur)) {
                byId.put(in.id, in);
                changed++;
            }
        }
        return changed;
    }

    /** Drop old finished/deleted records. Safe once every device has had 60 days to sync. */
    public int prune(ZonedDateTime now) {
        long cutoff = now.toInstant().toEpochMilli() - KEEP_MS;
        int before = byId.size();
        byId.values().removeIf(r -> r.status != Reminder.Status.ACTIVE && r.updatedAt < cutoff);
        return before - byId.size();
    }

    public String toJson() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("version", 1);
        m.put("deviceId", deviceId);
        List<Object> list = new ArrayList<>();
        for (Reminder r : byId.values()) list.add(r.toMap());
        m.put("reminders", list);
        return Json.write(m);
    }

    @SuppressWarnings("unchecked")
    public static List<Reminder> decode(String json) {
        Map<String, Object> m = (Map<String, Object>) Json.parse(json);
        List<Reminder> out = new ArrayList<>();
        for (Object o : (List<Object>) m.get("reminders")) out.add(Reminder.fromMap((Map<String, Object>) o));
        return out;
    }

    // ---------------- helpers ----------------

    private Reminder require(String id) {
        Reminder r = byId.get(id);
        if (r == null) throw new NoSuchElementException("No reminder " + id);
        return r;
    }

    private Reminder put(Reminder r) {
        byId.put(r.id, r);
        return r;
    }

    /** New version stamp: the clock, but always strictly newer than the version it replaces. */
    private static long stamp(Reminder old, ZonedDateTime now) {
        return Math.max(now.toInstant().toEpochMilli(), old.updatedAt + 1);
    }
}
