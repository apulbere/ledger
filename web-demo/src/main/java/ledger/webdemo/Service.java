package ledger.webdemo;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import org.springframework.context.aot.AotApplicationContextInitializer;
import org.springframework.context.support.GenericApplicationContext;
import org.springframework.http.HttpMethod;
import org.springframework.http.converter.json.JacksonJsonHttpMessageConverter;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.stereotype.Controller;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.ControllerAdvice;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** One service: started by the code Spring AOT wrote at build time, and Spring MVC routes to its controllers, without a server. */
final class Service {

    final GenericApplicationContext beans = new GenericApplicationContext();
    private final MockMvc mvc;

    Service(Class<?> configuration) {
        AotApplicationContextInitializer.forInitializerClasses(
                configuration.getName() + "__" + configuration.getSimpleName() + "ApplicationContextInitializer").initialize(beans);
        beans.refresh();
        mvc = MockMvcBuilders.standaloneSetup(beans.getBeansWithAnnotation(Controller.class).values().toArray())
                .setControllerAdvice(beans.getBeansWithAnnotation(ControllerAdvice.class).values().toArray())
                .setMessageConverters(new JacksonJsonHttpMessageConverter(beans.getBean(JsonMapper.class)))
                .build();
    }

    MockHttpServletResponse send(String method, String uri, JsonNode headers, String body) {
        var request = MockMvcRequestBuilders.request(HttpMethod.valueOf(method), URI.create(uri))
                .content(body.getBytes(StandardCharsets.UTF_8));
        headers.properties().forEach(header -> request.header(header.getKey(), header.getValue().asString()));
        try {
            return mvc.perform(request).andReturn().getResponse();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
