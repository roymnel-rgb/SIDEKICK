package app.sidekick.core;

import java.util.*;

/**
 * Decides which reminders must alert right now and when the phone/watch must next wake up.
 *
 * Android only allows ~500 alarms per app, so the apps arm exactly ONE alarm (the earliest of
 * everything pending). When it fires they call {@link #due}, alert, then arm the next wake.
 * That scales to any number of reminders. Pure Java, so it is unit-tested here with 10,000 reminders.
 */
public final class AlertPlanner {
    private AlertPlanner() {}

    /** Slack so an alarm that fires a few seconds early still counts as due. */
    static final long SLACK_MS = 5_000;

    /** Per-alert memory (kept in SharedPreferences on Android). Keyed by {@link #key}. */
    public interface State {
        int sent(String key);              // alerts already shown for this due time
        long next(String key);             // epoch ms of the next nag
        void put(String key, int sent, long nextMs);
    }

    /** One key per reminder per due time, so a recurring reminder starts fresh each occurrence. */
    public static String key(Reminder r) {
        return r.id + "@" + r.fireAt().toInstant().toEpochMilli();
    }

    public static Set<String> liveKeys(Collection<Reminder> active) {
        Set<String> out = new HashSet<>();
        for (Reminder r : active) if (r.status == Reminder.Status.ACTIVE && r.fireAt() != null) out.add(key(r));
        return out;
    }

    /** Reminders to alert now, earliest first. Records the alert and schedules its next nag. */
    public static List<Reminder> due(Collection<Reminder> active, State st, long nowMs) {
        List<Reminder> out = new ArrayList<>();
        for (Reminder r : active) {
            if (r.status != Reminder.Status.ACTIVE) continue;
            java.time.ZonedDateTime f = r.fireAt();
            if (f == null || f.toInstant().toEpochMilli() > nowMs + SLACK_MS) continue;
            String k = key(r);
            int sent = st.sent(k);
            if (sent == 0 || (sent <= Nagger.MAX_NAGS && st.next(k) <= nowMs + SLACK_MS)) {
                st.put(k, sent + 1, nowMs + Nagger.delaySeconds(sent) * 1000L);
                out.add(r);
            }
        }
        out.sort(Comparator.comparing(Reminder::fireAt));
        return out;
    }

    /** Epoch ms of the next moment the app must wake, or Long.MAX_VALUE if nothing is pending. */
    public static long nextWake(Collection<Reminder> active, State st, long nowMs) {
        long best = Long.MAX_VALUE;
        for (Reminder r : active) {
            if (r.status != Reminder.Status.ACTIVE) continue;
            java.time.ZonedDateTime f = r.fireAt();
            if (f == null) continue;
            long fireMs = f.toInstant().toEpochMilli();
            long at;
            if (fireMs > nowMs + SLACK_MS) {
                at = fireMs;
            } else {
                String k = key(r);
                int sent = st.sent(k);
                if (sent == 0) at = nowMs + 1_000;
                else if (sent <= Nagger.MAX_NAGS) at = Math.max(st.next(k), nowMs + 1_000);
                else continue;                                   // gave up after the last nag
            }
            if (at < best) best = at;
        }
        return best;
    }
}
