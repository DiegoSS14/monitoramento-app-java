package dev.logcontext.starter;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.assertThat;

class Log4j2ProviderProcessTest {
    @Test
    void executesRealFactoryWithoutLogbackOrBridgeAndUsesApplicationClassLoader() throws Exception {
        String classpath = Arrays.stream(System.getProperty("java.class.path").split(Pattern.quote(File.pathSeparator)))
                .filter(entry -> !Path.of(entry).getFileName().toString().startsWith("logback-"))
                .filter(entry -> !Path.of(entry).getFileName().toString().startsWith("log4j-to-slf4j-"))
                .collect(Collectors.joining(File.pathSeparator));
        String java = Path.of(System.getProperty("java.home"), "bin", "java").toString();
        Process process = new ProcessBuilder(java, "-cp", classpath, Log4j2ProviderFixture.class.getName())
                .redirectErrorStream(true).start();
        try {
            assertThat(process.waitFor(30, TimeUnit.SECONDS)).as("isolated provider completed").isTrue();
            String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            assertThat(process.exitValue()).as("isolated fixture output: %s", output).isZero();
            assertThat(output).contains("LOG4J2_PROVIDER_OK").doesNotContain("SLF4J providers");
        } finally {
            process.destroyForcibly();
        }
    }
}
