package ledger.journal.posting;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.UUID;
import org.junit.jupiter.api.Test;

class UuidGeneratorTest {

    @Test
    void generatesVersion7WithTheCurrentTime() {
        long before = System.currentTimeMillis();
        UUID id = UuidGenerator.generate();

        assertThat(id.version()).isEqualTo(7);
        assertThat(id.variant()).isEqualTo(2);
        assertThat(id.getMostSignificantBits() >>> 16).isBetween(before, System.currentTimeMillis());
    }
}
