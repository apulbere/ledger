import groovy.json.JsonSlurper
import org.yaml.snakeyaml.Yaml

buildscript {
    repositories {
        mavenCentral()
    }
    dependencies {
        classpath("org.yaml:snakeyaml:2.5")
    }
}

plugins {
    java
}

val libs = extensions.getByType<VersionCatalogsExtension>().named("libs")
val journal = file("../services/journal/journal-app/src/main")
val journalEvents = file("../services/journal/journal-events/src/main/avro")
val query = file("../services/query/query-app/src/main")

java {
    toolchain {
        // GraalVM's JDK: the services themselves target 27.
        languageVersion = JavaLanguageVersion.of(25)
    }
}

dependencies {
    implementation(platform("org.springframework.boot:spring-boot-dependencies:${libs.findVersion("spring-boot").get()}"))
    implementation("org.springframework.boot:spring-boot-autoconfigure")
    implementation("org.springframework.boot:spring-boot-jackson")
    implementation("org.springframework:spring-jdbc")
    implementation("org.springframework:spring-webmvc")
    // MockMvc: Spring MVC without a server.
    implementation("org.springframework:spring-test")
    implementation("jakarta.servlet:jakarta.servlet-api")
    implementation("org.postgresql:postgresql")
    // Only ConsumerRecord and @KafkaListener, which query's listeners are written against.
    implementation("org.apache.kafka:kafka-clients")
    compileOnly("org.springframework.kafka:spring-kafka")
    // Kafka's classes log through SLF4J, which complains on the console when it finds no provider.
    runtimeOnly("org.slf4j:slf4j-nop")
}

// The one shared class that needs an API newer than GraalVM's JDK.
val patchedSources = tasks.register<Sync>("patchedSources") {
    from(journal.resolve("java")) { include("**/PostingRepository.java") }
    into(layout.buildDirectory.dir("generated/sources/patched"))
    filteringCharset = "UTF-8"
    filter { line: String -> line.replace("UUID.ofEpochMillis(", "ledger.webdemo.UuidV7.ofEpochMillis(") }
}

// The event classes query's listeners use, from the Avro contract but on JSON: no Avro in the download.
val eventClasses = tasks.register("eventClasses") {
    val contract = journalEvents
    val output = layout.buildDirectory.dir("generated/sources/events")
    inputs.dir(contract).withPathSensitivity(PathSensitivity.RELATIVE)
    outputs.dir(output)
    doLast {
        contract.listFiles()!!.filter { !it.name.endsWith("Key.avsc") }.forEach { file ->
            val schema = JsonSlurper().parse(file) as Map<*, *>
            val getters = (schema["fields"] as List<*>).joinToString("\n") { field ->
                val name = (field as Map<*, *>)["name"] as String
                val getter = "get" + name.split("_").joinToString("") { it.replaceFirstChar(Char::uppercase) }
                when (val type = field["type"]) {
                    "string" -> "    public String $getter() { return value.required(\"$name\").asString(); }"
                    "long" -> "    public long $getter() { return value.required(\"$name\").asLong(); }"
                    listOf("null", "string") ->
                        "    public String $getter() { return value.required(\"$name\").asStringOpt().orElse(null); }"
                    else -> error("${file.name}: no JSON mapping for $name of type $type")
                }
            }
            output.get().file("${(schema["namespace"] as String).replace('.', '/')}/${schema["name"]}.java").asFile
                .apply { parentFile.mkdirs() }
                .writeText("""
                    |package ${schema["namespace"]};
                    |
                    |public record ${schema["name"]}(tools.jackson.databind.JsonNode value) {
                    |
                    |    public static java.util.function.Function<tools.jackson.databind.JsonNode, ${schema["name"]}> getClassSchema() {
                    |        return ${schema["name"]}::new;
                    |    }
                    |
                    |$getters
                    |}
                    |""".trimMargin())
        }
    }
}

// spring.jackson.* of the journal, whose request parsing is strict.
val jacksonSettings = tasks.register("jacksonSettings") {
    val config = journal.resolve("resources/application.yaml")
    val output = layout.buildDirectory.dir("generated/resources/jackson")
    inputs.file(config).withPathSensitivity(PathSensitivity.RELATIVE)
    outputs.dir(output)
    doLast {
        val spring = Yaml().load<Map<String, Map<String, Any>>>(config.readText()).getValue("spring")
        val groups = spring.getValue("jackson") as Map<*, *>
        output.get().file("journal-jackson.properties").asFile.writeText(groups.entries.joinToString("") { (group, settings) ->
            (settings as Map<*, *>).entries.joinToString("") { (name, value) -> "$group.$name=$value\n" }
        })
    }
}

sourceSets.main {
    java {
        srcDir(journal.resolve("java"))
        srcDir(query.resolve("java"))
        srcDir(patchedSources)
        srcDir(eventClasses)
        val original = journal.resolve("java/ledger/journal/posting/PostingRepository.java")
        val notInTheBrowser = listOf("QueryApplication.java", "events", "ingest/IngestionConfiguration.java")
            .map { query.resolve("java/ledger/query").resolve(it) }
        exclude { it.file == original || notInTheBrowser.any(it.file::startsWith) }
    }
    resources.srcDir(jacksonSettings)
}

tasks.compileJava {
    // Record component names for Jackson, argument names for @JS.
    options.compilerArgs.add("-parameters")
}

// Both services' migrations as one script, in changelog order.
val migrations = tasks.register("migrations") {
    val changelogs = listOf(journal, query).map { it.resolve("resources/db/changelog") }
    val output = layout.buildDirectory.file("migrations/migrations.sql")
    // A database saved in a browser is only good for the PGlite and the migrations that made it.
    val pglite = ((JsonSlurper().parse(file("package.json")) as Map<*, *>)["dependencies"] as Map<*, *>)["@electric-sql/pglite"]
    inputs.files(changelogs.map { fileTree(it) }).withPathSensitivity(PathSensitivity.RELATIVE)
    inputs.property("pglite", pglite)
    outputs.file(output)
    doLast {
        output.get().asFile.writeText("-- PGlite $pglite\n" + changelogs.joinToString("\n") { dir ->
            val master = Yaml().load<Map<String, List<Map<String, Map<String, Any>>>>>(
                dir.resolve("db.changelog-master.yaml").readText())
            master.getValue("databaseChangeLog")
                .joinToString("\n") { dir.resolve(it.getValue("include").getValue("file") as String).readText() }
        })
    }
}

// Spring AOT writes the code that starts each service: no class scanning and no generated proxies in the browser.
val aot = sourceSets.create("aot") {
    compileClasspath += sourceSets.main.get().output + configurations.runtimeClasspath.get()
    runtimeClasspath += compileClasspath
}
val aotOutput = layout.buildDirectory.dir("aot")
val aotProcess = tasks.register<JavaExec>("aotProcess") {
    classpath = aot.runtimeClasspath
    mainClass = "ledger.aot.Aot"
    args(aotOutput.get().asFile.path)
    outputs.dir(aotOutput)
}
val aotClasses = files(listOf("Journal", "Query").flatMap { service ->
    listOf("classes", "resources").map { kind -> aotOutput.map { it.dir("$service/$kind") } }
}).builtBy(aotProcess)
val compileAot = tasks.register<JavaCompile>("compileAot") {
    dependsOn(aotProcess)
    source(aotOutput.map { it.asFileTree.matching { include("*/sources/**") } })
    classpath = aot.compileClasspath + configurations.compileClasspath.get() + aotClasses
    destinationDirectory = layout.buildDirectory.dir("aot-compiled")
}

val wasm = tasks.register<Exec>("wasm") {
    val classpath = files(compileAot, aotClasses, tasks.jar, configurations.runtimeClasspath)
    val outputDir = layout.buildDirectory.dir("wasm")
    inputs.files(classpath).withNormalizer(ClasspathNormalizer::class)
    outputs.dir(outputDir)
    commandLine("native-image", "--tool:svm-wasm",
        // Spring and Jackson use the services' classes by reflection.
        "-H:Preserve=package=ledger.*",
        // Their atomic field updaters look up the caller on the stack, which Web Image cannot do at run time.
        "--initialize-at-build-time=org.postgresql.core.QueryExecutorCloseAction,org.postgresql.jdbc.PgStatement,java.sql.SQLException",
        "-cp", classpath.asPath,
        "-o", outputDir.get().file("ledger").asFile.path, "ledger.webdemo.Main")
}

tasks.register<Sync>("site") {
    into(layout.buildDirectory.dir("site"))
    includeEmptyDirs = false
    from("src/main/web")
    from(wasm) { include("ledger.js", "ledger.js.wasm") }
    from(migrations)
    from("/npm/node_modules") {
        include("@electric-sql/pglite/dist/index.js", "@electric-sql/pglite/dist/chunk-*.js",
            "@electric-sql/pglite/dist/pglite.wasm", "@electric-sql/pglite/dist/pglite.data",
            "@electric-sql/pglite/dist/initdb.wasm")
        eachFile { path = "pglite/$name" }
    }
    from("/npm/node_modules") {
        include("swagger-ui-dist/swagger-ui-bundle.js", "swagger-ui-dist/swagger-ui.css")
        eachFile { path = "swagger-ui/$name" }
    }
    listOf("journal" to journal, "query" to query).forEach { (service, main) ->
        from(main.resolve("openapi/openapi.yaml")) {
            into("openapi")
            rename { "$service.yaml" }
        }
    }
}
