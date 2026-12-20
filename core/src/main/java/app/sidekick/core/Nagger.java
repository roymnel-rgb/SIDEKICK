package app.sidekick.core;

import java.time.ZonedDateTime;
import java.util.*;

/**
 * Keeps nagging until a reminder is acknowledged. Delays grow so it is persistent
 * without being unbearable. Acknowledging on ANY device changes the reminder's due time
 * or status, which stops the nagging everywhere.
 */
public final class Nagger {
    private Nagger() {}

    /** Seconds to wait before nag number n (0 = first repeat after the initial alert). */
    private static final int[] DELAYS = new int[26];
    static {
        int[] start = {120, 300, 600, 600, 900, 900, 1800, 1800};
        for (int i = 0; i < DELAYS.length; i++) DELAYS[i] = i < start.length ? start[i] : 1800;   // then every 30 min, ~11 hours in all
    }

    public static final int MAX_NAGS = DELAYS.length;

    public static int delaySeconds(int n) {
        return DELAYS[Math.max(0, Math.min(n, DELAYS.length - 1))];
    }

    /** Tracks which reminders have been alerted (used by the Linux daemon; Android uses AlarmManager). */
    public static final class Tracker {
        private static final class S {
            int sent;
            ZonedDateTime next;
        }

        private final Map<String, S> state = new HashMap<>();

        /** Returns the reminders that should alert right now (first alert or a nag). */
        public List<Reminder> poll(Collection<Reminder> reminders, ZonedDateTime now) {
            List<Reminder> out = new ArrayList<>();
            Set<String> live = new HashSet<>();
            for (Reminder r : reminders) {
                if (r.status != Reminder.Status.ACTIVE) continue;
                ZonedDateTime f = r.fireAt();
                if (f == null || f.isAfter(now)) continue;
                String key = r.id + "@" + f.toInstant();
                live.add(key);
                S s = state.get(key);
                if (s == null) {
                    s = new S();
                    state.put(key, s);
                    s.sent = 1;
                    s.next = now.plusSeconds(delaySeconds(0));
                    out.add(r);
                } else if (s.sent <= MAX_NAGS && !s.next.isAfter(now)) {
                    s.sent++;
                    s.next = now.plusSeconds(delaySeconds(s.sent - 1));
                    out.add(r);
                }
            }
            state.keySet().retainAll(live);
            return out;
        }
    }
}
