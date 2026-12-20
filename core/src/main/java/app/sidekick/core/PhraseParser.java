package app.sidekick.core;

import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.regex.*;

/**
 * Offline, free, no-AI parser for spoken reminders such as
 * "remind me to take my pills after dinner" or "call the pharmacy at 4".
 *
 * Design rules for a forgetful speaker:
 *  - never lose the words: if no time can be found the reminder is still captured (due == null, "inbox");
 *  - "at 4" with no am/pm means the next 4 o'clock that is still ahead;
 *  - times the parser had to pick itself are flagged (timeAssumed) so the app can say so.
 */
public final class PhraseParser {

    public static final class Result {
        public final String text;
        public final ZonedDateTime due;
        public final Recurrence recurrence;
        public final boolean timeAssumed;

        Result(String text, ZonedDateTime due, Recurrence recurrence, boolean timeAssumed) {
            this.text = text;
            this.due = due;
            this.recurrence = recurrence;
            this.timeAssumed = timeAssumed;
        }

        public boolean needsTime() { return due == null; }

        @Override
        public String toString() {
            return "Result{text='" + text + "', due=" + due + ", " + recurrence + ", assumed=" + timeAssumed + "}";
        }
    }

    // ---- default times for vague phrases (change here to taste) ----
    static final LocalTime MORNING = LocalTime.of(8, 0);
    static final LocalTime AFTERNOON = LocalTime.of(15, 0);
    static final LocalTime EVENING = LocalTime.of(18, 0);
    static final LocalTime NIGHT = LocalTime.of(21, 0);
    static final LocalTime BREAKFAST = LocalTime.of(9, 0);
    static final LocalTime LUNCH = LocalTime.of(13, 0);
    static final LocalTime DINNER = LocalTime.of(19, 0);
    static final LocalTime BEDTIME = LocalTime.of(22, 0);
    static final LocalTime NO_TIME_GIVEN = LocalTime.of(9, 0);

    private static final int CI = Pattern.CASE_INSENSITIVE;
    private static final String DAY = "(?:monday|tuesday|wednesday|thursday|friday|saturday|sunday)";
    private static final String AP = "(a\\.?m\\.?|p\\.?m\\.?)";

    private static final Pattern LEAD = Pattern.compile(
            "^\\s*(?:please\\s+)?(?:remind me(?:\\s+(?:to|that|about))?|remember to|don'?t let me forget(?:\\s+to)?"
                    + "|i (?:need|have|got|must) to|make sure (?:i|to))\\s+", CI);
    private static final Pattern EVERY_N = Pattern.compile(
            "\\bevery\\s+(\\d+)\\s*(minute|min|hour|hr|day|week|month)s?\\b", CI);
    private static final Pattern EVERY_DAYS = Pattern.compile(
            "\\bevery\\s+(" + DAY + "(?:\\s*(?:,|and|&)\\s*" + DAY + ")*)\\b", CI);
    private static final Pattern EVERY_WORD = Pattern.compile(
            "\\bevery\\s+(day|night|morning|afternoon|evening|weekday|weekend|week|month|hour)\\b"
                    + "|\\b(daily|nightly|weekly|monthly|hourly)\\b", CI);
    private static final Pattern REL = Pattern.compile(
            "\\bin\\s+(\\d+|half an|half a|an?|one|two|three|four|five|ten|fifteen|twenty|thirty|"
                    + "(?:a\\s+)?couple of|a few|several)\\s*"
                    + "(minute|min|hour|hr|day|week|month)s?\\b", CI);
    private static final Pattern NEXT_WEEK = Pattern.compile("\\bnext\\s+week\\b", CI);
    private static final Pattern WEEKEND = Pattern.compile(
            "\\b(?:(this|next)\\s+weekend|(?:over\\s+)?the\\s+weekend)\\b", CI);
    private static final Pattern NEXT_MONTH = Pattern.compile("\\bnext\\s+month\\b", CI);
    private static final Pattern END_OF = Pattern.compile(
            "\\b(?:by\\s+)?(?:the\\s+)?end\\s+of\\s+(?:the\\s+|this\\s+)?(week|month)\\b", CI);
    private static final String MON = "(jan(?:uary)?|feb(?:ruary)?|mar(?:ch)?|apr(?:il)?|may|june?|july?|aug(?:ust)?"
            + "|sep(?:t(?:ember)?)?|oct(?:ober)?|nov(?:ember)?|dec(?:ember)?)";
    private static final Pattern MONTH_DAY = Pattern.compile(
            "\\b(?:on\\s+)?" + MON + "\\.?\\s+(\\d{1,2})(?:st|nd|rd|th)?\\b(?!:)", CI);
    private static final Pattern DAY_MONTH = Pattern.compile(
            "\\b(?:on\\s+)?(?:the\\s+)?(\\d{1,2})(?:st|nd|rd|th)?\\s+(?:of\\s+)?" + MON + "\\b", CI);
    private static final Pattern NUMERIC_DATE = Pattern.compile(
            "\\b(on|by|before|until|due|for)?\\s*(\\d{1,2})/(\\d{1,2})(?:/(\\d{4}|\\d{2}))?(?![\\d/:])", CI);
    private static final Pattern ISO_DATE = Pattern.compile("\\b(\\d{4})-(\\d{2})-(\\d{2})\\b");
    private static final Pattern ORDINAL = Pattern.compile(
            "\\b(?:on\\s+)?the\\s+(\\d{1,2})(?:st|nd|rd|th)\\b", CI);
    private static final Pattern DAYREF = Pattern.compile(
            "\\b(day after tomorrow|tomorrow|today|tonight)\\b", CI);
    private static final Pattern DOW = Pattern.compile(
            "\\b(?:(next|on|this)\\s+)?(" + DAY + ")\\b(?!['\u2019]s)", CI);
    private static final Pattern NOON = Pattern.compile("\\b(?:at\\s+)?(noon|midday|midnight)\\b", CI);
    private static final Pattern TIME_AT = Pattern.compile(
            "(?:\\bat|@)\\s*(\\d{1,2})(?::(\\d{2}))?(?:\\s*" + AP + ")?(?:\\s*o'?clock)?(?![\\w:])", CI);
    private static final Pattern TIME_COLON = Pattern.compile(
            "\\b(\\d{1,2}):(\\d{2})(?:\\s*" + AP + ")?(?![\\w:])", CI);
    private static final Pattern TIME_AMPM = Pattern.compile("\\b(\\d{1,2})\\s*" + AP + "(?!\\w)", CI);
    private static final Pattern MEAL = Pattern.compile(
            "\\b(after|with|at|before)\\s+(breakfast|lunch|dinner|supper|bedtime|bed)\\b", CI);
    private static final Pattern AT_NIGHT = Pattern.compile("\\bat\\s+night\\b", CI);
    private static final Pattern DAYPART = Pattern.compile(
            "\\b(?:in\\s+the|this)\\s+(morning|afternoon|evening)\\b", CI);
    private static final Pattern DAYPART_BARE = Pattern.compile("\\b(morning|afternoon|evening)\\b", CI);
    private static final Pattern DAY_FIND = Pattern.compile(DAY, CI);

    private final ZonedDateTime now;
    private final ZoneId zone;
    private String w;
    private Matcher mm;

    private Boolean pm;          // am/pm hint from the phrase (null = unknown)
    private LocalTime time;      // concrete time of day
    private int ambH = -1;       // ambiguous hour 1..12 waiting for am/pm resolution
    private int ambM = 0;
    private boolean explicit;    // true when the speaker gave a clock time

    private PhraseParser(ZonedDateTime now) {
        this.now = now.truncatedTo(ChronoUnit.MINUTES);
        this.zone = now.getZone();
    }

    public static Result parse(String input, ZonedDateTime now) {
        return new PhraseParser(now).run(input);
    }

    private boolean take(Pattern p) {
        Matcher m = p.matcher(w);
        if (!m.find()) return false;
        w = w.substring(0, m.start()) + " " + w.substring(m.end());
        mm = m;
        return true;
    }

    private Result run(String input) {
        w = " " + input.trim() + " ";
        take(LEAD);

        // ---- recurrence ----
        Recurrence rec = Recurrence.NONE;
        LocalTime recTime = null;
        if (take(EVERY_N)) {
            rec = new Recurrence(unitOf(mm.group(2)), Integer.parseInt(mm.group(1)), EnumSet.noneOf(DayOfWeek.class));
        } else if (take(EVERY_DAYS)) {
            rec = new Recurrence(Recurrence.Unit.WEEK, 1, daysIn(mm.group(1)));
        } else if (take(EVERY_WORD)) {
            String k = (mm.group(1) != null ? mm.group(1) : mm.group(2)).toLowerCase(Locale.ROOT);
            switch (k) {
                case "day", "daily" -> rec = Recurrence.daily();
                case "night", "nightly" -> { rec = Recurrence.daily(); recTime = NIGHT; pm = true; }
                case "morning" -> { rec = Recurrence.daily(); recTime = MORNING; pm = false; }
                case "afternoon" -> { rec = Recurrence.daily(); recTime = AFTERNOON; pm = true; }
                case "evening" -> { rec = Recurrence.daily(); recTime = EVENING; pm = true; }
                case "weekday" -> rec = new Recurrence(Recurrence.Unit.WEEK, 1,
                        EnumSet.range(DayOfWeek.MONDAY, DayOfWeek.FRIDAY));
                case "weekend" -> rec = new Recurrence(Recurrence.Unit.WEEK, 1,
                        EnumSet.of(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY));
                case "week", "weekly" -> rec = new Recurrence(Recurrence.Unit.WEEK, 1, EnumSet.noneOf(DayOfWeek.class));
                case "month", "monthly" -> rec = new Recurrence(Recurrence.Unit.MONTH, 1, EnumSet.noneOf(DayOfWeek.class));
                case "hour", "hourly" -> rec = new Recurrence(Recurrence.Unit.HOUR, 1, EnumSet.noneOf(DayOfWeek.class));
                default -> { }
            }
        }

        // ---- relative: "in 20 minutes" ----
        if (take(REL)) {
            double n = amount(mm.group(1).toLowerCase(Locale.ROOT));
            String unit = mm.group(2).toLowerCase(Locale.ROOT);
            ZonedDateTime due;
            if (unit.equals("month")) {
                due = now.plusMonths(Math.max(1, Math.round(n)));
            } else {
                long unitMin = switch (unit) {
                    case "minute", "min" -> 1;
                    case "hour", "hr" -> 60;
                    case "day" -> 1440;
                    default -> 10080;
                };
                due = now.plusMinutes(Math.round(n * unitMin));
            }
            return new Result(cleanText(input), due, rec, false);
        }

        // ---- day ----
        LocalDate today = now.toLocalDate();
        LocalDate date = null;
        DayOfWeek dow = null;
        boolean nextMod = false;
        LocalTime defaultTime = null;
        if (take(NEXT_WEEK)) {
            date = today.with(java.time.temporal.TemporalAdjusters.next(DayOfWeek.MONDAY));
        } else if (take(WEEKEND)) {
            boolean nextWk = "next".equalsIgnoreCase(mm.group(1));
            LocalDate sat = today.with(java.time.temporal.TemporalAdjusters.nextOrSame(DayOfWeek.SATURDAY));
            if (nextWk) {
                date = today.with(java.time.temporal.TemporalAdjusters.next(DayOfWeek.MONDAY))
                        .with(java.time.temporal.TemporalAdjusters.nextOrSame(DayOfWeek.SATURDAY));
            } else if (today.getDayOfWeek() == DayOfWeek.SATURDAY) {
                date = now.toLocalTime().isBefore(NO_TIME_GIVEN) ? today : today.plusDays(1);
            } else if (today.getDayOfWeek() == DayOfWeek.SUNDAY) {
                date = now.toLocalTime().isBefore(NO_TIME_GIVEN) ? today : sat;
            } else {
                date = sat;
            }
        } else if (take(NEXT_MONTH)) {
            date = today.plusMonths(1).withDayOfMonth(1);
        } else if (take(END_OF)) {
            date = mm.group(1).equalsIgnoreCase("week")
                    ? today.with(java.time.temporal.TemporalAdjusters.nextOrSame(DayOfWeek.FRIDAY))
                    : today.with(java.time.temporal.TemporalAdjusters.lastDayOfMonth());
        } else if ((date = takeNumericDate(today)) != null) {
            // 12/23/2026, 12/23, 2026-12-23 (month first, as in the US)
        } else if (take(MONTH_DAY)) {
            date = monthDay(today, mm.group(1), Integer.parseInt(mm.group(2)));
        } else if (take(DAY_MONTH)) {
            date = monthDay(today, mm.group(2), Integer.parseInt(mm.group(1)));
        } else if (take(ORDINAL)) {
            int n = Integer.parseInt(mm.group(1));
            if (n >= 1 && n <= 31) {
                LocalDate d = today.withDayOfMonth(Math.min(n, today.lengthOfMonth()));
                if (d.isBefore(today)) {
                    LocalDate nm = today.plusMonths(1).withDayOfMonth(1);
                    d = nm.withDayOfMonth(Math.min(n, nm.lengthOfMonth()));
                }
                date = d;
            }
        } else if (take(DAYREF)) {
            switch (mm.group(1).toLowerCase(Locale.ROOT)) {
                case "tomorrow" -> date = today.plusDays(1);
                case "today" -> date = today;
                case "day after tomorrow" -> date = today.plusDays(2);
                default -> { date = today; pm = true; defaultTime = NIGHT; } // tonight
            }
        } else if (take(DOW)) {
            dow = DayOfWeek.valueOf(mm.group(2).toUpperCase(Locale.ROOT));
            nextMod = "next".equalsIgnoreCase(mm.group(1));
        }

        // ---- clock time ----
        if (take(NOON)) {
            time = mm.group(1).equalsIgnoreCase("midnight") ? LocalTime.MIDNIGHT : LocalTime.NOON;
            explicit = true;
        } else if (take(TIME_AT)) {
            setClock(mm.group(1), mm.group(2), mm.group(3));
        } else if (take(TIME_COLON)) {
            setClock(mm.group(1), mm.group(2), mm.group(3));
        } else if (take(TIME_AMPM)) {
            setClock(mm.group(1), null, mm.group(2));
        } else if (take(MEAL)) {
            LocalTime base = switch (mm.group(2).toLowerCase(Locale.ROOT)) {
                case "breakfast" -> BREAKFAST;
                case "lunch" -> LUNCH;
                case "dinner", "supper" -> DINNER;
                default -> BEDTIME;
            };
            time = mm.group(1).equalsIgnoreCase("before") ? base.minusMinutes(30) : base;
        } else if (take(AT_NIGHT)) {
            time = NIGHT;
            pm = true;
        }

        // ---- part of day ("this evening", "friday morning") ----
        if (take(DAYPART) || ((date != null || dow != null) && take(DAYPART_BARE))) {
            String part = mm.group(1).toLowerCase(Locale.ROOT);
            pm = !part.equals("morning");
            if (time == null && ambH < 0) {
                time = part.equals("morning") ? MORNING : part.equals("afternoon") ? AFTERNOON : EVENING;
            }
        }

        // resolve "at 9" using any am/pm hint we picked up
        if (ambH >= 0 && pm != null) {
            time = LocalTime.of(pm ? (ambH == 12 ? 12 : ambH + 12) : (ambH == 12 ? 0 : ambH), ambM);
            ambH = -1;
        }
        if (time == null && ambH < 0 && recTime != null) time = recTime;
        if (time == null && ambH < 0 && defaultTime != null) time = defaultTime;

        String text = cleanText(input);

        // ---- decide whether we can make a due time at all ----
        boolean weekdaySet = rec.unit == Recurrence.Unit.WEEK && !rec.days.isEmpty();
        boolean wantsDue = date != null || dow != null || weekdaySet || time != null || ambH >= 0 || rec.isRepeating();
        if (!wantsDue) return new Result(text, null, rec, false);

        // "every 2 hours" with no start time: first one is one interval from now
        if ((rec.unit == Recurrence.Unit.MINUTE || rec.unit == Recurrence.Unit.HOUR)
                && time == null && ambH < 0 && date == null && dow == null) {
            ZonedDateTime due = rec.unit == Recurrence.Unit.MINUTE
                    ? now.plusMinutes(rec.interval) : now.plusHours(rec.interval);
            return new Result(text, due, rec, false);
        }

        if (time == null && ambH < 0) {
            time = NO_TIME_GIVEN;
            explicit = false;
        }

        ZonedDateTime due = resolve(today, date, dow, nextMod, weekdaySet ? rec.days : null);
        return new Result(text, due, rec, !explicit);
    }

    private ZonedDateTime resolve(LocalDate today, LocalDate date, DayOfWeek dow, boolean nextMod, Set<DayOfWeek> set) {
        Set<DayOfWeek> days = dow != null ? EnumSet.of(dow) : set;
        if (date != null) {
            ZonedDateTime t = pick(date, today);
            return t != null ? t : (time != null ? date.atTime(time).atZone(zone) : date.plusDays(1).atTime(NO_TIME_GIVEN).atZone(zone));
        }
        if (days != null && !days.isEmpty()) {
            for (int off = 0; off <= 14; off++) {
                if (off == 0 && nextMod) continue;
                LocalDate d = today.plusDays(off);
                if (!days.contains(d.getDayOfWeek())) continue;
                ZonedDateTime t = pick(d, today);
                if (t != null) return t;
            }
        }
        for (int off = 0; off <= 2; off++) {
            ZonedDateTime t = pick(today.plusDays(off), today);
            if (t != null) return t;
        }
        throw new IllegalStateException("No due time found");
    }

    /** Time on date d that is after now; for an ambiguous hour picks the sensible am/pm. Null if none. */
    private ZonedDateTime pick(LocalDate d, LocalDate today) {
        if (ambH < 0) {
            ZonedDateTime t = d.atTime(time).atZone(zone);
            return t.isAfter(now) ? t : null;
        }
        LocalTime am = LocalTime.of(ambH == 12 ? 0 : ambH, ambM);
        LocalTime pmT = LocalTime.of(ambH == 12 ? 12 : ambH + 12, ambM);
        if (d.equals(today)) {
            for (LocalTime c : new LocalTime[]{am, pmT}) {
                ZonedDateTime t = d.atTime(c).atZone(zone);
                if (t.isAfter(now)) return t;
            }
            return null;
        }
        boolean usePm = ambH == 12 || ambH <= 6;   // "at 3" -> 3 PM, "at 8" -> 8 AM
        return d.atTime(usePm ? pmT : am).atZone(zone);
    }

    private void setClock(String hS, String mS, String ap) {
        int h = Integer.parseInt(hS);
        int m = mS == null ? 0 : Integer.parseInt(mS);
        if (m > 59) return;
        if (ap != null) {
            if (h < 1 || h > 12) return;
            boolean p = ap.toLowerCase(Locale.ROOT).startsWith("p");
            pm = p;
            time = LocalTime.of(h % 12 + (p ? 12 : 0), m);
            explicit = true;
        } else if (h > 12 || h == 0) {
            if (h > 23) return;
            time = LocalTime.of(h, m);
            explicit = true;
        } else {
            ambH = h;
            ambM = m;
            explicit = true;
        }
    }

    /**
     * Finds and removes a numeric date from the phrase. A bare "1/2" is left alone unless a word like
     * "on" or "by" comes first, or the day is above 12, so "1/2 cup of sugar" is not read as January 2nd.
     */
    private LocalDate takeNumericDate(LocalDate today) {
        Matcher iso = ISO_DATE.matcher(w);
        if (iso.find()) {
            try {
                LocalDate d = LocalDate.of(Integer.parseInt(iso.group(1)), Integer.parseInt(iso.group(2)), Integer.parseInt(iso.group(3)));
                w = w.substring(0, iso.start()) + " " + w.substring(iso.end());
                return d;
            } catch (DateTimeException ignored) { }
        }
        Matcher m = NUMERIC_DATE.matcher(w);
        while (m.find()) {
            int mo = Integer.parseInt(m.group(2)), da = Integer.parseInt(m.group(3));
            String yr = m.group(4);
            if (mo < 1 || mo > 12 || da < 1 || da > 31) continue;
            if (yr == null && m.group(1) == null && da <= 12) continue;
            try {
                LocalDate d;
                if (yr != null) {
                    int y = Integer.parseInt(yr);
                    d = LocalDate.of(y < 100 ? 2000 + y : y, mo, da);
                } else {
                    d = LocalDate.of(today.getYear(), mo, da);
                    if (d.isBefore(today)) d = d.plusYears(1);
                }
                w = w.substring(0, m.start()) + " " + w.substring(m.end());
                return d;
            } catch (DateTimeException e) { /* e.g. 2/31: not a date, keep looking */ }
        }
        return null;
    }

    /** "March 3rd" -> the next March 3 that is today or later. Null if the date does not exist. */
    private static LocalDate monthDay(LocalDate today, String month, int day) {
        int m = switch (month.toLowerCase(Locale.ROOT).substring(0, 3)) {
            case "jan" -> 1; case "feb" -> 2; case "mar" -> 3; case "apr" -> 4; case "may" -> 5; case "jun" -> 6;
            case "jul" -> 7; case "aug" -> 8; case "sep" -> 9; case "oct" -> 10; case "nov" -> 11; default -> 12;
        };
        try {
            LocalDate d = LocalDate.of(today.getYear(), m, day);
            return d.isBefore(today) ? d.plusYears(1) : d;
        } catch (DateTimeException e) {
            return null;
        }
    }

    private static Recurrence.Unit unitOf(String s) {
        return switch (s.toLowerCase(Locale.ROOT)) {
            case "minute", "min" -> Recurrence.Unit.MINUTE;
            case "hour", "hr" -> Recurrence.Unit.HOUR;
            case "day" -> Recurrence.Unit.DAY;
            case "week" -> Recurrence.Unit.WEEK;
            default -> Recurrence.Unit.MONTH;
        };
    }

    private static Set<DayOfWeek> daysIn(String s) {
        Set<DayOfWeek> out = EnumSet.noneOf(DayOfWeek.class);
        Matcher m = DAY_FIND.matcher(s);
        while (m.find()) out.add(DayOfWeek.valueOf(m.group().toUpperCase(Locale.ROOT)));
        return out;
    }

    private static double amount(String s) {
        return switch (s) {
            case "a", "an", "one" -> 1;
            case "half an", "half a" -> 0.5;
            case "couple of", "a couple of" -> 2;
            case "a few", "several" -> 3;
            case "two" -> 2;
            case "three" -> 3;
            case "four" -> 4;
            case "five" -> 5;
            case "ten" -> 10;
            case "fifteen" -> 15;
            case "twenty" -> 20;
            case "thirty" -> 30;
            default -> Double.parseDouble(s);
        };
    }

    /** What is left of the sentence once time words are removed, tidied up. */
    private String cleanText(String original) {
        String t = w.replaceAll("\\s+", " ").trim();
        String prev;
        do {
            prev = t;
            t = t.replaceAll("(?i)^(?:to|that|and|at|on|in|the|for|by|,|\\.)(?:\\s+|$)", "");
            t = t.replaceAll("(?i)(?:^|\\s+)(?:at|on|in|to|and|for|by|,)$", "");
            t = t.replaceAll("[\\s,.;]+$", "");
        } while (!t.equals(prev));
        if (t.isEmpty()) t = original.trim();
        return Character.toUpperCase(t.charAt(0)) + t.substring(1);
    }
}
