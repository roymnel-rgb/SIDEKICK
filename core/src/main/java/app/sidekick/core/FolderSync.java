package app.sidekick.core;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;

/**
 * Serverless sync through a shared folder (kept in step by Syncthing, or any file-sync tool).
 *
 * Every device writes ONLY its own file, reminders-&lt;deviceId&gt;.json, containing everything it knows,
 * and reads everyone else's. Because no two devices ever write the same file, the sync tool can
 * never produce conflicting copies; the merge rule (newest version wins) does the rest.
 */
public final class FolderSync {
    private FolderSync() {}

    public static String fileName(String deviceId) { return "reminders-" + deviceId + ".json"; }

    /** Reads every device's file into the store, then writes this device's file. Returns changed record count. */
    public static int sync(Path dir, String deviceId, ReminderStore store) throws IOException {
        Files.createDirectories(dir);
        int changed = 0;
        try (DirectoryStream<Path> ds = Files.newDirectoryStream(dir, "reminders-*.json")) {
            for (Path p : ds) {
                try {
                    changed += store.merge(ReminderStore.decode(Files.readString(p, StandardCharsets.UTF_8)));
                } catch (RuntimeException | IOException e) {
                    // A file that is mid-transfer or corrupt is skipped; it will be fine next round.
                }
            }
        }
        Path own = dir.resolve(fileName(deviceId));
        String json = store.toJson();
        if (!Files.exists(own) || !Files.readString(own, StandardCharsets.UTF_8).equals(json)) {
            Path tmp = dir.resolve(fileName(deviceId) + ".tmp");
            Files.writeString(tmp, json, StandardCharsets.UTF_8);
            try {
                Files.move(tmp, own, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(tmp, own, StandardCopyOption.REPLACE_EXISTING);
            }
        }
        return changed;
    }
}
