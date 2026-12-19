package app.sidekick.core;

import java.time.DayOfWeek;
import java.time.ZonedDateTime;
import java.util.*;

/** How a reminder repeats. WEEK with a non-empty day set means "on these weekdays". */
public final class Recurrence {
    public enum Unit { NONE, MINUTE, HOUR, DAY, WEEK, MONTH }

    public static final Recurrence NONE = new Recurrence(Unit.NONE, 1, EnumSet.noneOf(DayOfWeek.class));

    public final Unit unit;
    public final int interval;
    public final Set<DayOfWeek> days;

    public Recurrence(Unit unit, int interval, Set<DayOfWeek> days) {
        this.unit = unit;
        this.interval = Math.max(1, interval);
        this.days = days.isEmpty() ? EnumSet.noneOf(DayOfWeek.class) : EnumSet.copyOf(days);
    }

    public static Recurrence daily() {
        return new Recurrence(Unit.DAY, 1, EnumSet.noneOf(DayOfWeek.class));
    }

    public boolean isRepeating() { return unit != Unit.NONE; }

    /** First occurrence strictly after both {@code due} and {@code now}. */
    public ZonedDateTime next(ZonedDateTime due, ZonedDateTime now) {
        if (!isRepeating()) throw new IllegalStateException("Not a repeating reminder");
        ZonedDateTime n = due;
        for (int guard = 0; guard < 2_000_000; guard++) {
            n = step(n);
            if (n.isAfter(now) && n.isAfter(due)) return n;
        }
        throw new IllegalStateException("Could not compute next occurrence");
    }

    private ZonedDateTime step(ZonedDateTime n) {
        switch (unit) {
            case MINUTE: return n.plusMinutes(interval);
            case HOUR: return n.plusHours(interval);
            case DAY: return n.plusDays(interval);
            case MONTH: return n.plusMonths(interval);
            case WEEK:
                if (days.isEmpty()) return n.plusWeeks(interval);
                ZonedDateTime x = n;
                for (int i = 0; i < 7; i++) {
                    x = x.plusDays(1);
                    if (days.contains(x.getDayOfWeek())) return x;
                }
                return n.plusWeeks(1);
            default:
                throw new IllegalStateException();
        }
    }

    public Map<String, Object> toMap() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("unit", unit.name());
        m.put("interval", interval);
        List<String> d = new ArrayList<>();
        for (DayOfWeek x : days) d.add(x.name());
        m.put("days", d);
        return m;
    }

    @SuppressWarnings("unchecked")
    public static Recurrence fromMap(Map<String, Object> m) {
        if (m == null) return NONE;
        Unit u = Unit.valueOf((String) m.get("unit"));
        int iv = ((Number) m.get("interval")).intValue();
        Set<DayOfWeek> d = EnumSet.noneOf(DayOfWeek.class);
        for (Object o : (List<Object>) m.get("days")) d.add(DayOfWeek.valueOf((String) o));
        return u == Unit.NONE ? NONE : new Recurrence(u, iv, d);
    }

    @Override
    public String toString() {
        return unit == Unit.NONE ? "once" : "every " + interval + " " + unit + (days.isEmpty() ? "" : " on " + days);
    }
}
