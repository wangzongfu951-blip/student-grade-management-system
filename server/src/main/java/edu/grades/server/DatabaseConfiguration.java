package edu.grades.server;

import com.zaxxer.hikari.HikariDataSource;
import org.springframework.boot.autoconfigure.jdbc.DataSourceProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
class DatabaseConfiguration {
    @Bean
    HikariDataSource dataSource(DataSourceProperties properties) {
        // 在连接前校验配置，避免落入 Spring 的内存库或隐式本地库默认值。
        if (missing(properties.getUrl()) || !properties.getUrl().startsWith("jdbc:mysql://")) {
            throw new IllegalStateException("DB_URL 必须指定 MySQL JDBC 地址");
        }
        if (missing(properties.getUsername()) || missing(properties.getPassword())) {
            throw new IllegalStateException("请通过 DB_USER 和 DB_PASSWORD 配置数据库账号");
        }
        HikariDataSource dataSource = properties.initializeDataSourceBuilder().type(HikariDataSource.class).build();
        // MySQL 的 DATETIME 默认值也按学校时区生成，与 JVM 和数据库主机时区无关。
        dataSource.setConnectionInitSql("SET time_zone = '+08:00'");
        return dataSource;
    }

    private boolean missing(String value) {
        return value == null || value.isBlank();
    }
}
