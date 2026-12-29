package ledger.webdemo;

import java.util.UUID;

/** Stands in for {@code UUID.ofEpochMillis}, which GraalVM's JDK 25 does not have yet. */
public final class UuidV7 {

    private UuidV7() {
    }

    public static UUID ofEpochMillis(long timestamp) {
        UUID random = UUID.randomUUID();
        long high = timestamp << 16 | 0x7000 | random.getMostSignificantBits() & 0x0FFF;
        return new UUID(high, random.getLeastSignificantBits());
    }
}
