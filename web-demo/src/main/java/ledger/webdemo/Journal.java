package ledger.webdemo;

import ledger.journal.JournalJson;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import tools.jackson.databind.json.JsonMapper;

/** The journal without Spring Boot: its components and its JSON settings. */
@Configuration(proxyBeanMethods = false)
@Import(Database.class)
@ComponentScan(basePackages = "ledger.journal", excludeFilters = @ComponentScan.Filter(SpringBootApplication.class))
public class Journal {

    @Bean
    public JsonMapper json() {
        return JournalJson.mapper(Main.JSON);
    }
}
