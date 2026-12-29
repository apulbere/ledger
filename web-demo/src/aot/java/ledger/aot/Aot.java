package ledger.aot;

import java.nio.file.Path;
import java.util.List;
import org.springframework.aot.generate.ClassNameGenerator;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.aot.ContextAotProcessor;
import org.springframework.context.support.GenericApplicationContext;
import org.springframework.javapoet.ClassName;

/** Build time: Spring writes the code that starts each service. */
public final class Aot extends ContextAotProcessor {

    private Aot(Class<?> application, Path output) {
        super(application, Settings.builder().sourceOutput(output.resolve("sources")).resourceOutput(output.resolve("resources"))
                .classOutput(output.resolve("classes")).groupId("ledger").artifactId(application.getSimpleName()).build());
    }

    public static void main(String[] args) throws ClassNotFoundException {
        for (String name : List.of("Journal", "Query")) {
            new Aot(Class.forName("ledger.webdemo." + name), Path.of(args[0], name)).process();
        }
    }

    @Override
    protected GenericApplicationContext prepareApplicationContext(Class<?> application) {
        var context = new AnnotationConfigApplicationContext();
        context.register(application);
        return context;
    }

    // Both services configure some of the same beans: without the prefix their generated classes would clash.
    @Override
    protected ClassNameGenerator createClassNameGenerator() {
        return new ClassNameGenerator(ClassName.get(getApplicationClass()), getApplicationClass().getSimpleName());
    }

    @Override
    protected List<String> getDefaultNativeImageArguments(String application) {
        return List.of();
    }
}
