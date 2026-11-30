package dev.logcontext.starter;

import java.net.URL;
import java.net.URLClassLoader;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.LoggerContext;
import org.apache.logging.log4j.core.config.DefaultConfiguration;
import org.slf4j.LoggerFactory;

/** Executed only by the isolated provider process, without Logback or log4j-to-slf4j. */
public final class Log4j2ProviderFixture {
    private Log4j2ProviderFixture() { }

    public static void main(String[] args) throws Exception {
        require(LoggerFactory.getILoggerFactory().getClass().getName()
                .equals("org.apache.logging.slf4j.Log4jLoggerFactory"));
        try {
            Class.forName("ch.qos.logback.classic.LoggerContext");
            throw new AssertionError("Logback must be absent");
        } catch (ClassNotFoundException expected) { /* Optional adapter must not link Logback. */ }
        ClassLoader original = Thread.currentThread().getContextClassLoader();
        try (URLClassLoader application = new URLClassLoader(new URL[0], original)) {
            LoggerContext applicationContext = (LoggerContext) LogManager.getContext(application, false);
            LoggerContext libraryContext = (LoggerContext) LogManager.getContext(original, false);
            require(applicationContext != libraryContext);
            applicationContext.setConfiguration(quietConfiguration());
            libraryContext.setConfiguration(quietConfiguration());
            LogContextState state = new LogContextState("test", "dev.example", false);
            EventBuffer buffer = new EventBuffer(state.instanceId(), 10, 64 * 1024);
            // TCCL deliberately differs from the application's restart classloader.
            try (LogContextCapture capture = LogContextCaptureInstaller.install(buffer, state, "WARN", application)) {
                libraryContext.getLogger("dev.example.Service").error("wrong-context");
                applicationContext.getLogger("dev.example.Service").error("right-context");
                applicationContext.setConfiguration(quietConfiguration());
                applicationContext.getLogger("dev.example.Service").error("after-reconfiguration");
                var events = buffer.batch(state.applicationId(), 0, 25, state.instanceId()).events();
                require(events.size() == 2);
                require(events.get(0).message().equals("right-context"));
                require(events.get(1).message().equals("after-reconfiguration"));
            }
            require(applicationContext.getConfiguration().getAppender("logcontext-capture") == null);
            applicationContext.setConfiguration(quietConfiguration());
            require(applicationContext.getConfiguration().getAppender("logcontext-capture") == null);
            applicationContext.stop();
            libraryContext.stop();
        } finally {
            Thread.currentThread().setContextClassLoader(original);
        }
        System.out.println("LOG4J2_PROVIDER_OK");
    }

    private static DefaultConfiguration quietConfiguration() {
        DefaultConfiguration configuration = new DefaultConfiguration();
        for (String name : configuration.getRootLogger().getAppenders().keySet()) {
            configuration.getRootLogger().removeAppender(name);
        }
        return configuration;
    }

    private static void require(boolean value) {
        if (!value) throw new AssertionError("Isolated provider contract failed");
    }
}
