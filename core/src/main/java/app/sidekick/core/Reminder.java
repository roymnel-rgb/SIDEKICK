package app.sidekick.core;

import java.time.ZonedDateTime;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * One reminder. Immutable: every change produces a new version with a higher updatedAt.
 * Devices merge by "newest version wins" (ties broken by deviceId), so edits never conflict.
 */
public final class Reminder {
    public enum Status { ACTIVE, DONE, DELETED }

    public final String id;
    public final String text;
    /** Current occurrence time; null means "inbox": captured but still needs a time. */
    public final ZonedDateTime due;
    public final Recurrence recurrence;
    public final Status status;
    public final ZonedDateTime snoozeUntil;
    /** True when the app picked the time itself (e.g. "after dinner" -> 7 PM), so the UI can say so. */
    public final boolean timeAssumed;
    public final long createdAt;
    public final long updatedAt;
    public final String deviceId;

    public Reminder(String id, String text, ZonedDateTime due, Recurrence recurrence, Status status,
                    ZonedDateTime snoozeUntil, boolean timeAssumed, long createdAt, long updatedAt, String deviceId) {
        this.id = id;
        this.text = text;
        this.due = due;
        this.recurrence = recurrence == null ? Recurrence.NONE : recurrence;
        this.status = status;
        this.snoozeUntil = snoozeUntil;
        this.timeAssumed = timeAssumed;
        this.createdAt = createdAt;
        this.updatedAt = updatedAt;
        this.deviceId = deviceId;
    }

    /** When this reminder should next alert: the snooze time if snoozed, otherwise the due time. */
    public ZonedDateTime fireAt() { return snoozeUntil != null ? snoozeUntil : due; }

    public boolean isNewerThan(Reminder o) {
        if (updatedAt != o.updatedAt) return updatedAt > o.updatedAt;
        return deviceId.compareTo(o.deviceId) > 0;
    }

    public Reminder with(String newText, ZonedDateTime newDue, Status newStatus, ZonedDateTime newSnooze,
                         boolean assumed, long newUpdatedAt, String newDeviceId) {
        return new Reminder(id, newText, newDue, recurrence, newStatus, newSnooze, assumed,
                createdAt, newUpdatedAt, newDeviceId);
    }

    public Map<String, Object> toMap() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", id);
        m.put("text", text);
        m.put("due", due == null ? null : due.toString());
        m.put("recurrence", recurrence.toMap());
        m.put("status", status.name());
        m.put("snoozeUntil", snoozeUntil == null ? null : snoozeUntil.toString());
        m.put("timeAssumed", timeAssumed);
        m.put("createdAt", createdAt);
        m.put("updatedAt", updatedAt);
        m.put("deviceId", deviceId);
        return m;
    }

    @SuppressWarnings("unchecked")
    public static Reminder fromMap(Map<String, Object> m) {
        return new Reminder(
                (String) m.get("id"),
                (String) m.get("text"),
                m.get("due") == null ? null : ZonedDateTime.parse((String) m.get("due")),
                Recurrence.fromMap((Map<String, Object>) m.get("recurrence")),
                Status.valueOf((String) m.get("status")),
                m.get("snoozeUntil") == null ? null : ZonedDateTime.parse((String) m.get("snoozeUntil")),
                Boolean.TRUE.equals(m.get("timeAssumed")),
                ((Number) m.get("createdAt")).longValue(),
                ((Number) m.get("updatedAt")).longValue(),
                (String) m.get("deviceId"));
    }

    @Override
    public String toString() {
        return text + " @ " + due + " [" + recurrence + ", " + status + "]";
    }
}
