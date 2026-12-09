package edu.grades;

import org.springframework.test.context.DynamicPropertyRegistry;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.utility.DockerImageName;

import java.net.URI;

/** 集成和验收共用一个 MySQL 测试实例。 */
public final class TestMySql {
    private TestMySql() {}

    public static void configure(DynamicPropertyRegistry properties) {
        String externalUrl = System.getenv("GRADE_TEST_DB_URL");
        if (externalUrl == null || externalUrl.isBlank()) {
            MySQLContainer<?> mysql = Container.INSTANCE;
            properties.add("spring.datasource.url", mysql::getJdbcUrl);
            properties.add("spring.datasource.username", mysql::getUsername);
            properties.add("spring.datasource.password", mysql::getPassword);
            return;
        }
        if (!externalUrl.startsWith("jdbc:mysql://")
                || !URI.create(externalUrl.substring("jdbc:".length())).getPath().endsWith("_test")) {
            throw new IllegalArgumentException("GRADE_TEST_DB_URL 必须指向以 _test 结尾的 MySQL 数据库");
        }
        properties.add("spring.datasource.url", () -> externalUrl);
        properties.add("spring.datasource.username", () -> required("GRADE_TEST_DB_USER"));
        properties.add("spring.datasource.password", () -> required("GRADE_TEST_DB_PASSWORD"));
    }

    private static String required(String key) {
        String value = System.getenv(key);
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("测试环境缺少 " + key);
        }
        return value;
    }

    private static final class Container {
        static final MySQLContainer<?> INSTANCE = start();

        private static MySQLContainer<?> start() {
            var mysql = new MySQLContainer<>(DockerImageName.parse("mysql:8.0.40")).withDatabaseName("grade_mgmt_test");
            mysql.start();
            return mysql;
        }
    }
}
