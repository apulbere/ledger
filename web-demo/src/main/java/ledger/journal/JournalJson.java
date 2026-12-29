package ledger.journal;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.Locale;
import java.util.Properties;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.MapperFeature;
import tools.jackson.databind.json.JsonMapper;

/** The journal's JsonMapper, built as Spring Boot does: the defaults, spring.jackson.*, then the app's customizer. */
public final class JournalJson {

    private JournalJson() {
    }

    public static JsonMapper mapper(JsonMapper defaults) {
        JsonMapper.Builder builder = defaults.rebuild();
        jacksonSettings().forEach((key, value) -> {
            String[] setting = key.toString().split("\\.");
            String feature = setting[1].toUpperCase(Locale.ROOT).replace('-', '_');
            boolean enabled = Boolean.parseBoolean(value.toString());
            switch (setting[0]) {
                case "deserialization" -> builder.configure(DeserializationFeature.valueOf(feature), enabled);
                case "mapper" -> builder.configure(MapperFeature.valueOf(feature), enabled);
                default -> throw new IllegalStateException("spring.jackson." + key + " is not supported by the demo");
            }
        });
        new JournalApplication().noScalarToTextCoercion().customize(builder);
        return builder.build();
    }

    /** The build takes them from the journal's application.yaml. */
    private static Properties jacksonSettings() {
        Properties settings = new Properties();
        try (InputStream in = JournalJson.class.getResourceAsStream("/journal-jackson.properties")) {
            settings.load(in);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return settings;
    }
}
