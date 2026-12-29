package ledger.journal;

import ledger.webdemo.Database;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.jackson.autoconfigure.JsonMapperBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.PropertySource;

@Configuration(proxyBeanMethods = false)
@Import(Database.class)
@PropertySource("classpath:journal-jackson.properties")
@ComponentScan(excludeFilters = @ComponentScan.Filter(SpringBootApplication.class))
public class Journal {

    @Bean
    public JsonMapperBuilderCustomizer noScalarToTextCoercion() {
        return new JournalApplication().noScalarToTextCoercion();
    }
}
