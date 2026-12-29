package ledger.journal.posting;

import java.util.UUID;

/** {@code UUID.ofEpochMillis} for the web demo too: GraalVM's JDK 25 does not have it. */
final class UuidGenerator {

    private UuidGenerator() {
    }

    static UUID generate() {
        UUID random = UUID.randomUUID();
        long high = System.currentTimeMillis() << 16 | 0x7000 | random.getMostSignificantBits() & 0x0FFF;
        return new UUID(high, random.getLeastSignificantBits());
    }
}
