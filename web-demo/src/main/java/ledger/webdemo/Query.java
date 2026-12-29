package ledger.webdemo;

import ledger.query.events.EventDecoder;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import tools.jackson.databind.json.JsonMapper;

/** Query without Spring Boot: its components, on JSON events. */
@Configuration(proxyBeanMethods = false)
@Import(Database.class)
@ComponentScan(basePackages = "ledger.query", excludeFilters = @ComponentScan.Filter(SpringBootApplication.class))
public class Query {

    @Bean
    public JsonMapper json() {
        return Main.JSON;
    }

    @Bean
    public EventDecoder eventDecoder(JsonMapper json) {
        return new EventDecoder(json);
    }
}
