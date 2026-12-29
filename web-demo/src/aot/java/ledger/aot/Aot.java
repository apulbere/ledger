package ledger.aot;

import java.nio.file.Path;
import java.util.List;
import ledger.journal.Journal;
import ledger.webdemo.Query;
import org.springframework.aot.generate.ClassNameGenerator;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.aot.ContextAotProcessor;
import org.springframework.context.support.GenericApplicationContext;
import org.springframework.javapoet.ClassName;

public final class Aot extends ContextAotProcessor {

    private Aot(Class<?> application, Path output) {
        super(application, Settings.builder().sourceOutput(output.resolve("sources")).resourceOutput(output.resolve("resources"))
                .classOutput(output.resolve("classes")).groupId("ledger").artifactId(application.getSimpleName()).build());
    }

    public static void main(String[] args) {
        for (Class<?> service : List.of(Journal.class, Query.class)) {
            new Aot(service, Path.of(args[0], service.getSimpleName())).process();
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
