package com.newsrater.management;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.newsrater.config.FeatureFlags;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.time.Instant;
import java.util.concurrent.atomic.AtomicInteger;
import javax.sql.DataSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.BeansException;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DelegatingDataSource;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * The Stories list and the Political coverage list read one in-memory index built from a fixed set of
 * queries, so a page costs the same whether the site has ten stories or a hundred. A statement counter
 * around the data source proves it: the same request against ten times the data runs the same number
 * of statements.
 */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:management-query-count;DB_CLOSE_DELAY=-1",
        "spring.task.scheduling.enabled=false",
        "news-rater.flags.image-backfill=false",
        "news-rater.flags.ingest=false",
        "news-rater.flags.cluster=false",
        "news-rater.flags.office=false",
        "news-rater.flags.office-seed=false",
        "news-rater.flags.management-writes=false",
        "news-rater.flags.monitoring=false",
        "news-rater.admin.emails=admin@example.test",
        "server.port=0"
})
@AutoConfigureMockMvc
class ManagementQueryCountTest {

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private FeatureFlags flags;

    @Autowired
    private ManagementIndex index;

    private final ObjectMapper json = new ObjectMapper();

    private ManagementFixtures fixtures;

    @BeforeEach
    void setUp() {
        fixtures = new ManagementFixtures(jdbc);
        fixtures.clean();
        index.changed();
        flags.setCluster(false);
        flags.setManagementWrites(false);
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void theStoriesAndCoverageListsDoNotQueryPerStory() throws Exception {
        MockHttpSession admin = ManagementFixtures.signup(mvc, "admin@example.test");
        long outlet = fixtures.outlet("counted.example", "Counted Desk", "CENTER");

        seed(0, 10, outlet);
        int smallStories = statements(() -> page("/api/management/stories", admin, 10));
        int smallCoverage = statements(() -> page("/api/management/coverage", admin, 10));

        seed(10, 100, outlet);
        int largeStories = statements(() -> page("/api/management/stories", admin, 10));
        int largeCoverage = statements(() -> page("/api/management/coverage", admin, 10));

        assertThat(largeStories).as("stories list is not N+1").isEqualTo(smallStories);
        assertThat(largeCoverage).as("coverage list is not N+1").isEqualTo(smallCoverage);
        assertThat(largeStories).as("a page is a handful of set-based queries").isLessThan(30);
        assertThat(largeCoverage).isLessThan(30);
    }

    /** One page of {@code size} rows out of the whole list, with a freshly built index. */
    private void page(String path, MockHttpSession admin, int size) {
        try {
            index.changed();
            JsonNode body = json.readTree(mvc.perform(get(path)
                            .param("size", Integer.toString(size)).session(admin))
                    .andExpect(status().isOk())
                    .andReturn().getResponse().getContentAsString());
            assertThat(body.get("items").size()).isEqualTo(size);
        } catch (Exception ex) {
            throw new IllegalStateException(ex);
        }
    }

    private void seed(int from, int to, long outlet) {
        Instant start = Instant.parse("2026-12-10T08:00:00Z");
        for (int i = from; i < to; i++) {
            long story = fixtures.manualStory("Story " + i, start.plusSeconds(i));
            fixtures.publicArticle(story, "https://counted.example/" + i, "counted.example", outlet, "Story " + i);
            fixtures.publicArticle(story, "https://unrated.example/" + i, "unrated.example", null, "Story " + i);
        }
        index.changed();
    }

    private static int statements(Runnable work) {
        Counter.ENABLED.set(true);
        Counter.COUNT.set(0);
        try {
            work.run();
            return Counter.COUNT.get();
        } finally {
            Counter.ENABLED.set(false);
        }
    }

    /** Counts statements prepared on the real connection while a request runs. */
    static final class Counter {
        static final AtomicInteger COUNT = new AtomicInteger();
        static final ThreadLocal<Boolean> ENABLED = ThreadLocal.withInitial(() -> false);

        private Counter() {
        }
    }

    @TestConfiguration
    static class CountingDataSourceConfig {

        @Bean
        BeanPostProcessor countingDataSource() {
            return new BeanPostProcessor() {
                @Override
                public Object postProcessAfterInitialization(Object bean, String name) throws BeansException {
                    if (!(bean instanceof DataSource source) || bean instanceof CountingDataSource) {
                        return bean;
                    }
                    return new CountingDataSource(source);
                }
            };
        }
    }

    static final class CountingDataSource extends DelegatingDataSource {

        CountingDataSource(DataSource target) {
            super(target);
        }

        @Override
        public Connection getConnection() throws java.sql.SQLException {
            return wrap(super.getConnection());
        }

        @Override
        public Connection getConnection(String username, String password) throws java.sql.SQLException {
            return wrap(super.getConnection(username, password));
        }

        private static Connection wrap(Connection connection) {
            InvocationHandler handler = (proxy, method, args) -> {
                if (Counter.ENABLED.get()
                        && ("prepareStatement".equals(method.getName()) || "createStatement".equals(method.getName()))) {
                    Counter.COUNT.incrementAndGet();
                }
                try {
                    return method.invoke(connection, args);
                } catch (InvocationTargetException ex) {
                    throw ex.getCause();
                }
            };
            return (Connection) Proxy.newProxyInstance(
                    ManagementQueryCountTest.class.getClassLoader(), new Class<?>[] {Connection.class}, handler);
        }
    }
}
